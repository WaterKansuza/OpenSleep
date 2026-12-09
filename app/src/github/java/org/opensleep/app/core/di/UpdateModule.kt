package org.opensleep.app.core.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import org.opensleep.app.core.util.AppUpdateChecker
import org.opensleep.app.core.util.GitHubUpdateManager
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class UpdateModule {
    @Binds
    @Singleton
    abstract fun bindAppUpdateChecker(impl: GitHubUpdateManager): AppUpdateChecker
}
