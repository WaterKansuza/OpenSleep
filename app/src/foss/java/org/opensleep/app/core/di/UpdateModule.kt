package org.opensleep.app.core.di

import android.content.Intent
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import org.opensleep.app.core.util.AppUpdateChecker
import org.opensleep.app.core.util.AppUpdateInfo
import org.opensleep.app.core.util.DownloadUpdateState
import java.io.File
import javax.inject.Singleton

private class NoOpUpdateChecker : AppUpdateChecker {
    override val isSupported: Boolean = false

    override suspend fun checkLatestRelease(): Result<AppUpdateInfo> =
        Result.failure(UnsupportedOperationException("Self-updater is disabled in the FOSS flavor"))

    override fun downloadApk(apkUrl: String, versionTag: String): Flow<DownloadUpdateState> = emptyFlow()

    override fun canRequestPackageInstalls(): Boolean = false

    override fun buildUnknownSourcePermissionIntent(): Intent = Intent()

    override fun buildInstallApkIntent(apkFile: File): Intent = Intent()
}

@Module
@InstallIn(SingletonComponent::class)
object UpdateModule {
    @Provides
    @Singleton
    fun provideAppUpdateChecker(): AppUpdateChecker = NoOpUpdateChecker()
}
