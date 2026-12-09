package org.opensleep.app.core.util

import android.content.Intent
import kotlinx.coroutines.flow.Flow
import java.io.File

data class AppUpdateInfo(
    val currentVersion: String,
    val latestTag: String,
    val releaseTitle: String,
    val releaseNotes: String,
    val htmlUrl: String,
    val apkDownloadUrl: String?,
    val apkSizeBytes: Long,
    val isUpdateAvailable: Boolean
)

sealed interface DownloadUpdateState {
    data class Progress(val percent: Int, val downloadedMb: Float, val totalMb: Float) : DownloadUpdateState
    data class ReadyToInstall(val apkFile: File) : DownloadUpdateState
    data class Error(val message: String) : DownloadUpdateState
}

interface AppUpdateChecker {
    val isSupported: Boolean
    suspend fun checkLatestRelease(): Result<AppUpdateInfo>
    fun downloadApk(apkUrl: String, versionTag: String): Flow<DownloadUpdateState>
    fun canRequestPackageInstalls(): Boolean
    fun buildUnknownSourcePermissionIntent(): Intent
    fun buildInstallApkIntent(apkFile: File): Intent
}
