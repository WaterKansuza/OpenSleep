package org.opensleep.app.core.util

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.net.URI

@Serializable
data class GitHubAssetDto(
    val name: String,
    @SerialName("browser_download_url") val browserDownloadUrl: String,
    val size: Long = 0L
)

@Serializable
data class GitHubReleaseDto(
    @SerialName("tag_name") val tagName: String,
    val name: String? = null,
    val body: String? = null,
    @SerialName("html_url") val htmlUrl: String = "",
    val prerelease: Boolean = false,
    val draft: Boolean = false,
    val assets: List<GitHubAssetDto> = emptyList()
)

object UpdateUrlPolicy {
    const val LATEST_RELEASE_API =
        "https://api.github.com/repos/WaterKansuza/OpenSleep/releases/latest"

    val ALLOWED_GITHUB_HOSTS = setOf(
        "api.github.com",
        "github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com",
        "codeload.github.com"
    )

    fun isAllowedGitHubUrl(rawUrl: String): Boolean {
        return runCatching {
            val uri = URI(rawUrl)
            val host = uri.host?.lowercase() ?: return false
            uri.scheme.equals("https", ignoreCase = true) && host in ALLOWED_GITHUB_HOSTS
        }.getOrDefault(false)
    }

    fun selectApkAsset(assets: List<GitHubAssetDto>): GitHubAssetDto? {
        val apks = assets.filter { it.name.endsWith(".apk", ignoreCase = true) }
        return apks.firstOrNull { it.name.contains("github", ignoreCase = true) }
            ?: apks.firstOrNull { !it.name.contains("foss", ignoreCase = true) }
            ?: apks.firstOrNull()
    }

    fun evaluateRelease(release: GitHubReleaseDto, currentVersion: String): AppUpdateInfo {
        val apkAsset = selectApkAsset(release.assets)
        val isNewer = !release.draft && !release.prerelease &&
            isRemoteVersionNewer(release.tagName, currentVersion)

        return AppUpdateInfo(
            currentVersion = currentVersion,
            latestTag = release.tagName,
            releaseTitle = release.name ?: release.tagName,
            releaseNotes = release.body.orEmpty().trim(),
            htmlUrl = release.htmlUrl,
            apkDownloadUrl = apkAsset?.browserDownloadUrl,
            apkSizeBytes = apkAsset?.size ?: 0L,
            isUpdateAvailable = isNewer
        )
    }

    fun isRemoteVersionNewer(remoteTag: String, currentVersion: String): Boolean {
        val remoteParts = parseVersionParts(remoteTag)
        val currentParts = parseVersionParts(currentVersion)
        val maxLen = maxOf(remoteParts.size, currentParts.size)
        for (i in 0 until maxLen) {
            val r = remoteParts.getOrElse(i) { 0 }
            val c = currentParts.getOrElse(i) { 0 }
            if (r != c) return r > c
        }
        return false
    }

    private fun parseVersionParts(raw: String): List<Int> {
        return raw.trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore("-")
            .split(".")
            .map { it.toIntOrNull() ?: 0 }
    }
}
