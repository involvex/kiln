package dev.involvex.kiln.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dev.involvex.kiln.core.database.RoomActivityLogStore
import dev.involvex.kiln.core.model.ActivityLogRecorder
import dev.involvex.kiln.core.model.ActivityLogRepository
import dev.involvex.kiln.core.model.ApkDownloadJanitor
import dev.involvex.kiln.core.model.ApkRollbackCache
import dev.involvex.kiln.core.model.AppUpdateRepository
import dev.involvex.kiln.core.model.AppearancePreferences
import dev.involvex.kiln.core.model.AutomationPreferences
import dev.involvex.kiln.core.model.BackgroundUpdatePreferences
import dev.involvex.kiln.core.model.BackgroundUpdateScheduler
import dev.involvex.kiln.core.model.BackupPreferences
import dev.involvex.kiln.core.model.DebugLogController
import dev.involvex.kiln.core.model.DevPreferences
import dev.involvex.kiln.core.model.ForgeTokenRepository
import dev.involvex.kiln.core.model.GitHubAuthHeaderProvider
import dev.involvex.kiln.core.model.GitHubTokenRepository
import dev.involvex.kiln.core.model.InstallQueue
import dev.involvex.kiln.core.model.InstalledAppsReader
import dev.involvex.kiln.core.model.InstallerPreferences
import dev.involvex.kiln.core.model.KilnAppCache
import dev.involvex.kiln.core.model.KilnConfigRepository
import dev.involvex.kiln.core.model.KilnTrashJanitor
import dev.involvex.kiln.core.model.MaintenancePreferences
import dev.involvex.kiln.core.model.MaintenanceRunStore
import dev.involvex.kiln.core.model.MaintenanceScheduler
import dev.involvex.kiln.core.model.NetworkProxyPreferences
import dev.involvex.kiln.core.model.StorageTreePreferences
import dev.involvex.kiln.core.model.TermuxPreferences
import dev.involvex.kiln.core.model.UpdateObservationStore
import dev.involvex.kiln.core.model.WatchlistRepository
import dev.involvex.kiln.core.model.WebDavSecretRepository
import dev.involvex.kiln.core.model.WidgetPreferences
import dev.involvex.kiln.core.model.WidgetUpdatePublisher
import dev.involvex.kiln.feature.apps.data.DefaultInstalledAppsReader
import dev.involvex.kiln.feature.apps.data.PackageInfoSource
import dev.involvex.kiln.feature.apps.data.PackageManagerPackageInfoSource
import dev.involvex.kiln.feature.backup.data.DataStoreBackupPreferences
import dev.involvex.kiln.feature.backup.data.WebDavCredentialsStore
import dev.involvex.kiln.feature.installer.DefaultInstallQueue
import dev.involvex.kiln.feature.installer.rollback.DefaultApkDownloadJanitor
import dev.involvex.kiln.feature.installer.rollback.FileApkRollbackCache
import dev.involvex.kiln.feature.maintenance.DefaultKilnAppCache
import dev.involvex.kiln.feature.maintenance.DefaultMaintenanceScheduler
import dev.involvex.kiln.feature.maintenance.FileMaintenanceRunStore
import dev.involvex.kiln.feature.settings.config.DefaultKilnConfigRepository
import dev.involvex.kiln.feature.settings.data.DataStoreAppearancePreferences
import dev.involvex.kiln.feature.settings.data.DataStoreAutomationPreferences
import dev.involvex.kiln.feature.settings.data.DataStoreBackgroundUpdatePreferences
import dev.involvex.kiln.feature.settings.data.DataStoreDevPreferences
import dev.involvex.kiln.feature.settings.data.DataStoreInstallerPreferences
import dev.involvex.kiln.feature.settings.data.DataStoreMaintenancePreferences
import dev.involvex.kiln.feature.settings.data.DataStoreNetworkProxyPreferences
import dev.involvex.kiln.feature.sources.DefaultAppUpdateRepository
import dev.involvex.kiln.feature.sources.forge.ForgeTokenStore
import dev.involvex.kiln.feature.sources.github.GitHubTokenStore
import dev.involvex.kiln.feature.sources.updatecheck.DefaultBackgroundUpdateScheduler
import dev.involvex.kiln.feature.sources.updatecheck.PrefsUpdateObservationStore
import dev.involvex.kiln.feature.storage.data.DataStoreStorageTreePreferences
import dev.involvex.kiln.feature.storage.data.KilnTrashRepository
import dev.involvex.kiln.feature.termux.data.DataStoreTermuxPreferences
import dev.involvex.kiln.feature.widgets.WidgetCountPublisher
import dev.involvex.kiln.feature.widgets.data.DataStoreWidgetPreferences
import dev.involvex.kiln.logging.TimberDebugLogController
import javax.inject.Singleton

/**
 * Cross-feature contracts from `:core:model` are bound here so `:app` owns the graph edges
 * between feature modules (features must not depend on each other).
 */
@Module
@InstallIn(SingletonComponent::class)
@Suppress("TooManyFunctions") // Cross-feature @Binds grow with each milestone contract.
abstract class AppBindingsModule {
    @Binds
    @Singleton
    abstract fun bindInstalledAppsReader(impl: DefaultInstalledAppsReader): InstalledAppsReader

    /**
     * Bound in `:app` so [DefaultInstalledAppsReader] stays resolvable even when library-module
     * Hilt aggregation is flaky under parallel `lint` (seen on main after M30).
     */
    @Binds
    @Singleton
    abstract fun bindPackageInfoSource(impl: PackageManagerPackageInfoSource): PackageInfoSource

    @Binds
    @Singleton
    abstract fun bindAppUpdateRepository(impl: DefaultAppUpdateRepository): AppUpdateRepository

    @Binds
    @Singleton
    abstract fun bindWatchlistRepository(impl: DefaultAppUpdateRepository): WatchlistRepository

    @Binds
    @Singleton
    abstract fun bindInstallQueue(impl: DefaultInstallQueue): InstallQueue

    @Binds
    @Singleton
    abstract fun bindGitHubAuthHeaderProvider(impl: GitHubTokenStore): GitHubAuthHeaderProvider

    @Binds
    @Singleton
    abstract fun bindGitHubTokenRepository(impl: GitHubTokenStore): GitHubTokenRepository

    @Binds
    @Singleton
    abstract fun bindForgeTokenRepository(impl: ForgeTokenStore): ForgeTokenRepository

    @Binds
    @Singleton
    abstract fun bindBackgroundUpdatePreferences(impl: DataStoreBackgroundUpdatePreferences): BackgroundUpdatePreferences

    @Binds
    @Singleton
    abstract fun bindNetworkProxyPreferences(impl: DataStoreNetworkProxyPreferences): NetworkProxyPreferences

    @Binds
    @Singleton
    abstract fun bindAutomationPreferences(impl: DataStoreAutomationPreferences): AutomationPreferences

    @Binds
    @Singleton
    abstract fun bindMaintenancePreferences(impl: DataStoreMaintenancePreferences): MaintenancePreferences

    @Binds
    @Singleton
    abstract fun bindBackupPreferences(impl: DataStoreBackupPreferences): BackupPreferences

    @Binds
    @Singleton
    abstract fun bindWebDavSecretRepository(impl: WebDavCredentialsStore): WebDavSecretRepository

    @Binds
    @Singleton
    abstract fun bindKilnConfigRepository(impl: DefaultKilnConfigRepository): KilnConfigRepository

    @Binds
    @Singleton
    abstract fun bindBackgroundUpdateScheduler(impl: DefaultBackgroundUpdateScheduler): BackgroundUpdateScheduler

    @Binds
    @Singleton
    abstract fun bindMaintenanceScheduler(impl: DefaultMaintenanceScheduler): MaintenanceScheduler

    @Binds
    @Singleton
    abstract fun bindMaintenanceRunStore(impl: FileMaintenanceRunStore): MaintenanceRunStore

    @Binds
    @Singleton
    abstract fun bindActivityLogRecorder(impl: RoomActivityLogStore): ActivityLogRecorder

    @Binds
    @Singleton
    abstract fun bindActivityLogRepository(impl: RoomActivityLogStore): ActivityLogRepository

    @Binds
    @Singleton
    abstract fun bindApkRollbackCache(impl: FileApkRollbackCache): ApkRollbackCache

    @Binds
    @Singleton
    abstract fun bindApkDownloadJanitor(impl: DefaultApkDownloadJanitor): ApkDownloadJanitor

    @Binds
    @Singleton
    abstract fun bindKilnAppCache(impl: DefaultKilnAppCache): KilnAppCache

    @Binds
    @Singleton
    abstract fun bindStorageTreePreferences(impl: DataStoreStorageTreePreferences): StorageTreePreferences

    @Binds
    @Singleton
    abstract fun bindKilnTrashJanitor(impl: KilnTrashRepository): KilnTrashJanitor

    @Binds
    @Singleton
    abstract fun bindUpdateObservationStore(impl: PrefsUpdateObservationStore): UpdateObservationStore

    @Binds
    @Singleton
    abstract fun bindAppearancePreferences(impl: DataStoreAppearancePreferences): AppearancePreferences

    @Binds
    @Singleton
    abstract fun bindInstallerPreferences(impl: DataStoreInstallerPreferences): InstallerPreferences

    @Binds
    @Singleton
    abstract fun bindDevPreferences(impl: DataStoreDevPreferences): DevPreferences

    @Binds
    @Singleton
    abstract fun bindTermuxPreferences(impl: DataStoreTermuxPreferences): TermuxPreferences

    @Binds
    @Singleton
    abstract fun bindDebugLogController(impl: TimberDebugLogController): DebugLogController

    @Binds
    @Singleton
    abstract fun bindWidgetPreferences(impl: DataStoreWidgetPreferences): WidgetPreferences

    @Binds
    @Singleton
    abstract fun bindWidgetUpdatePublisher(impl: WidgetCountPublisher): WidgetUpdatePublisher
}
