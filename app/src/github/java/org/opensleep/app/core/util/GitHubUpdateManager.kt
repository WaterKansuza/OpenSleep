package org.opensleep.app.core.util

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import org.opensleep.app.BuildConfig
import org.opensleep.app.R
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class GitHubUpdateManager @Inject constructor(
    @param:ApplicationContext private val context: Context
) : AppUpdateChecker {

    override val isSupported: Boolean = true
    private val json = Json { ignoreUnknownKeys = true }

    companion object {
        private const val TAG = "GitHubUpdateManager"
        private const val MAX_REDIRECTS = 5
    }

    override suspend fun checkLatestRelease(): Result<AppUpdateInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = openSafeConnection(
                UpdateUrlPolicy.LATEST_RELEASE_API,
                acceptHeader = "application/vnd.github+json"
            )
            try {
                val code = conn.responseCode
                if (code == HttpURLConnection.HTTP_NOT_FOUND) {
                    return@runCatching AppUpdateInfo(
                        currentVersion = BuildConfig.VERSION_NAME,
                        latestTag = "v${BuildConfig.VERSION_NAME}",
                        releaseTitle = context.getString(R.string.update_no_release_yet),
                        releaseNotes = "",
                        htmlUrl = "https://github.com/WaterKansuza/OpenSleep/releases",
                        apkDownloadUrl = null,
                        apkSizeBytes = 0L,
                        isUpdateAvailable = false
                    )
                }
                if (code !in 200..299) {
                    error("GitHub HTTP $code")
                }
                val raw = conn.inputStream.bufferedReader().use { it.readText() }
                val release = json.decodeFromString<GitHubReleaseDto>(raw)
                UpdateUrlPolicy.evaluateRelease(release, BuildConfig.VERSION_NAME)
            } finally {
                conn.disconnect()
            }
        }
    }

    override fun downloadApk(apkUrl: String, versionTag: String): Flow<DownloadUpdateState> = flow {
        try {
            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            updatesDir.listFiles()?.forEach { oldFile ->
                if (oldFile.isFile && oldFile.name.endsWith(".apk")) oldFile.delete()
            }

            val safeTag = versionTag.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val targetFile = File(updatesDir, "OpenSleep-$safeTag.apk")
            if (!targetFile.canonicalPath.startsWith(updatesDir.canonicalPath)) {
                error("Invalid update target path")
            }

            val conn = openSafeConnection(apkUrl, acceptHeader = "application/vnd.android.package-archive")
            try {
                if (conn.responseCode !in 200..299) {
                    error("HTTP ${conn.responseCode}")
                }
                val totalBytes = conn.contentLengthLong.coerceAtLeast(1L)
                var downloaded = 0L
                val buffer = ByteArray(16 * 1024)
                var lastEmitPct = -1

                conn.inputStream.use { input ->
                    FileOutputStream(targetFile).use { output ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            val pct = ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
                            if (pct != lastEmitPct) {
                                lastEmitPct = pct
                                emit(
                                    DownloadUpdateState.Progress(
                                        percent = pct,
                                        downloadedMb = downloaded / (1024f * 1024f),
                                        totalMb = totalBytes / (1024f * 1024f)
                                    )
                                )
                            }
                        }
                    }
                }

                if (!verifyApkMatchesInstalledSigner(targetFile)) {
                    targetFile.delete()
                    emit(DownloadUpdateState.Error(context.getString(R.string.update_signature_mismatch)))
                    return@flow
                }

                emit(DownloadUpdateState.ReadyToInstall(targetFile))
            } finally {
                conn.disconnect()
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to download update APK", t)
            emit(DownloadUpdateState.Error(t.message ?: context.getString(R.string.update_download_failed)))
        }
    }.flowOn(Dispatchers.IO)

    override fun canRequestPackageInstalls(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    override fun buildUnknownSourcePermissionIntent(): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } else {
            Intent(Settings.ACTION_SECURITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    override fun buildInstallApkIntent(apkFile: File): Intent {
        val contentUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(contentUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    @Suppress("DEPRECATION")
    internal fun verifyApkMatchesInstalledSigner(apkFile: File): Boolean {
        return runCatching {
            val pm = context.packageManager
            val installedDigests = getInstalledSigningDigests(pm)
            if (installedDigests.isEmpty()) return false

            val archiveFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageManager.GET_SIGNING_CERTIFICATES
            } else {
                PackageManager.GET_SIGNATURES
            }
            val archiveInfo = pm.getPackageArchiveInfo(apkFile.absolutePath, archiveFlags) ?: return false
            if (archiveInfo.packageName != context.packageName) return false
            val archiveDigests = extractSigningDigests(archiveInfo)
            archiveDigests.isNotEmpty() && archiveDigests.any { it in installedDigests }
        }.onFailure { err ->
            Log.e(TAG, "Error verifying APK signing certificate", err)
        }.getOrDefault(false)
    }

    @Suppress("DEPRECATION")
    private fun getInstalledSigningDigests(pm: PackageManager): Set<String> {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        val info = pm.getPackageInfo(context.packageName, flags)
        return extractSigningDigests(info)
    }

    @Suppress("DEPRECATION")
    private fun extractSigningDigests(pkgInfo: PackageInfo): Set<String> {
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pkgInfo.signingInfo?.apkContentsSigners
        } else {
            pkgInfo.signatures
        } ?: return emptySet()

        val md = MessageDigest.getInstance("SHA-256")
        return signatures.map { sig ->
            md.digest(sig.toByteArray()).joinToString("") { "%02x".format(it) }
        }.toSet()
    }

    private fun openSafeConnection(initialUrl: String, acceptHeader: String): HttpURLConnection {
        var currentUrl = initialUrl
        for (hop in 0..MAX_REDIRECTS) {
            require(UpdateUrlPolicy.isAllowedGitHubUrl(currentUrl)) {
                "Blocked non-GitHub URL: $currentUrl"
            }
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 12_000
                readTimeout = 25_000
                setRequestProperty("Accept", acceptHeader)
                setRequestProperty("User-Agent", "OpenSleep-Android/${BuildConfig.VERSION_NAME}")
            }
            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_MOVED_PERM ||
                code == HttpURLConnection.HTTP_MOVED_TEMP ||
                code == 307 ||
                code == 308
            ) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) error("Redirect missing Location header")
                currentUrl = URI(currentUrl).resolve(location).toString()
                continue
            }
            return conn
        }
        error("Too many HTTP redirects while checking/downloading update")
    }
}
