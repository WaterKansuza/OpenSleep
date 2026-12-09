package org.opensleep.app.core.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateUrlPolicyTest {

    @Test
    fun `version comparison handles v prefix, multi-digit components, and equal versions`() {
        assertTrue(UpdateUrlPolicy.isRemoteVersionNewer("v0.5.1", "0.5.0"))
        assertTrue(UpdateUrlPolicy.isRemoteVersionNewer("v0.10.0", "0.5.0"))
        assertFalse(UpdateUrlPolicy.isRemoteVersionNewer("v0.5.0", "0.5.0"))
        assertFalse(UpdateUrlPolicy.isRemoteVersionNewer("v0.4.9", "0.5.0"))
    }

    @Test
    fun `host allowlist permits only HTTPS GitHub hosts and skips drafts or prereleases`() {
        assertTrue(UpdateUrlPolicy.isAllowedGitHubUrl("https://api.github.com/repos/WaterKansuza/OpenSleep/releases/latest"))
        assertTrue(UpdateUrlPolicy.isAllowedGitHubUrl("https://objects.githubusercontent.com/some/file.apk"))
        assertFalse(UpdateUrlPolicy.isAllowedGitHubUrl("http://github.com/WaterKansuza/OpenSleep"))
        assertFalse(UpdateUrlPolicy.isAllowedGitHubUrl("https://evil-mirror.example.com/OpenSleep.apk"))

        val draftRelease = GitHubReleaseDto(
            tagName = "v0.9.0",
            draft = true,
            assets = listOf(GitHubAssetDto("OpenSleep-github-v0.9.0.apk", "https://github.com/x.apk"))
        )
        assertFalse(UpdateUrlPolicy.evaluateRelease(draftRelease, "0.5.0").isUpdateAvailable)

        val prodRelease = GitHubReleaseDto(
            tagName = "v0.6.0",
            assets = listOf(
                GitHubAssetDto("OpenSleep-foss-v0.6.0.apk", "https://github.com/foss.apk"),
                GitHubAssetDto("OpenSleep-github-v0.6.0.apk", "https://github.com/github.apk")
            )
        )
        val info = UpdateUrlPolicy.evaluateRelease(prodRelease, "0.5.0")
        assertTrue(info.isUpdateAvailable)
        assertEquals("https://github.com/github.apk", info.apkDownloadUrl)
    }
}
