package dev.involvex.kiln.feature.sources

import dev.involvex.kiln.core.common.Result
import dev.involvex.kiln.core.database.IndexDao
import dev.involvex.kiln.core.database.IndexedReleaseEntity
import dev.involvex.kiln.core.database.ManagedAppDao
import dev.involvex.kiln.core.database.ManagedAppEntity
import dev.involvex.kiln.core.database.RepoDao
import dev.involvex.kiln.core.database.RepoEntity
import dev.involvex.kiln.core.model.GitHubReleaseChannel
import dev.involvex.kiln.core.model.InstalledAppMatchInput
import dev.involvex.kiln.core.model.InstalledAppsReader
import dev.involvex.kiln.core.model.MatchConfidence
import dev.involvex.kiln.core.model.SourceKind
import dev.involvex.kiln.feature.sources.fdroid.FDroidRepoSync
import dev.involvex.kiln.feature.sources.github.GitHubActionsClient
import dev.involvex.kiln.feature.sources.github.GitHubReleasePick
import dev.involvex.kiln.feature.sources.github.GitHubReleasesClient
import dev.involvex.kiln.feature.sources.github.GitHubTokenStore
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class DefaultAppUpdateRepositoryRefreshTest {
    private lateinit var managedAppDao: ManagedAppDao
    private lateinit var indexDao: IndexDao
    private lateinit var repoDao: RepoDao
    private lateinit var installedAppsReader: InstalledAppsReader
    private lateinit var gitHubReleasesClient: GitHubReleasesClient
    private lateinit var gitHubActionsClient: GitHubActionsClient
    private lateinit var gitHubTokenStore: GitHubTokenStore
    private lateinit var fdroidRepoSync: FDroidRepoSync
    private lateinit var repository: DefaultAppUpdateRepository

    @BeforeEach
    fun setUp() {
        managedAppDao = mockk(relaxed = true)
        indexDao = mockk(relaxed = true)
        repoDao = mockk(relaxed = true)
        installedAppsReader = mockk()
        gitHubReleasesClient = mockk()
        gitHubActionsClient = mockk(relaxed = true)
        gitHubTokenStore = mockk(relaxed = true)
        fdroidRepoSync = mockk(relaxed = true)
        repository = DefaultAppUpdateRepository(
            managedAppDao = managedAppDao,
            indexDao = indexDao,
            repoDao = repoDao,
            installedAppsReader = installedAppsReader,
            gitHubReleasesClient = gitHubReleasesClient,
            gitLabReleasesClient = mockk(relaxed = true),
            codebergReleasesClient = mockk(relaxed = true),
            gitHubActionsClient = gitHubActionsClient,
            gitHubTokenStore = gitHubTokenStore,
            fdroidRepoSync = fdroidRepoSync,
        )
        coEvery { managedAppDao.getAll() } returns listOf(
            ManagedAppEntity(
                packageName = PKG,
                sourceId = "github:owner/repo",
                confidence = "MEDIUM",
                pinned = true,
                ignoreUpdates = false,
                githubOwnerRepo = "owner/repo",
                githubAssetRegex = ".*\\.apk$",
                githubChannel = "STABLE",
            ),
        )
        coEvery { installedAppsReader.userApps() } returns listOf(
            InstalledAppMatchInput(
                packageName = PKG,
                label = "App",
                versionName = "1.0",
                versionCode = 1L,
                signerSha256 = emptyList(),
            ),
        )
        coEvery { repoDao.getAll() } returns emptyList()
        coEvery { indexDao.releasesFor(PKG) } returns emptyList()
    }

    @Test
    fun refreshUpdates_doesNotCallGitHubClient() = runBlocking {
        repository.refreshUpdates()
        coVerify(exactly = 0) {
            gitHubReleasesClient.latestMatchingRelease(any(), any(), any())
        }
        coVerify(exactly = 0) {
            gitHubActionsClient.latestMatchingArtifact(any(), any(), any())
        }
    }

    @Test
    fun checkForUpdates_probesGitHubAfterRepoSync() = runBlocking {
        coEvery {
            gitHubReleasesClient.latestMatchingRelease(any(), any(), any())
        } returns Result.success(
            GitHubReleasePick(
                tagName = "v2.0",
                assetName = "app.apk",
                downloadUrl = "https://example.com/app.apk",
                sizeBytes = 10L,
                releaseNotes = null,
            ),
        )
        every { gitHubTokenStore.getToken() } returns null

        val result = repository.checkForUpdates()
        assertTrue(result is Result.Success)
        coVerify(atLeast = 1) {
            gitHubReleasesClient.latestMatchingRelease(
                "owner/repo",
                any(),
                GitHubReleaseChannel.STABLE,
            )
        }
    }

    @Test
    fun unlinkManagedPackage_deletesRowAndClearsBadge() = runBlocking {
        coEvery {
            gitHubReleasesClient.latestMatchingRelease(any(), any(), any())
        } returns Result.success(
            GitHubReleasePick(
                tagName = "v2.0",
                assetName = "app.apk",
                downloadUrl = "https://example.com/app.apk",
                sizeBytes = 10L,
                releaseNotes = null,
            ),
        )
        repository.checkForUpdates()
        assertEquals(1, repository.updates().first().size)

        coEvery { managedAppDao.getAll() } returns emptyList()
        val result = repository.unlinkManagedPackage(PKG)
        assertTrue(result is Result.Success)
        coVerify { managedAppDao.delete(PKG) }
        assertTrue(repository.updates().first().isEmpty())
    }

    @Test
    fun checkForUpdates_watchOnlyStable_usesPrereleaseFallback() = runBlocking {
        coEvery { managedAppDao.getAll() } returns listOf(
            ManagedAppEntity(
                packageName = PKG,
                sourceId = "github:owner/repo",
                confidence = "MEDIUM",
                pinned = true,
                ignoreUpdates = false,
                githubOwnerRepo = "owner/repo",
                githubAssetRegex = ".*\\.apk$",
                githubChannel = "STABLE",
                watchOnly = true,
            ),
        )
        coEvery { installedAppsReader.userApps() } returns emptyList()
        coEvery {
            gitHubReleasesClient.latestMatchingRelease(any(), any(), any(), fallbackToPreRelease = true)
        } returns Result.success(
            GitHubReleasePick(
                tagName = "v2.0-beta",
                assetName = "app.apk",
                downloadUrl = "https://example.com/app.apk",
                sizeBytes = 10L,
                releaseNotes = null,
            ),
        )

        repository.checkForUpdates()

        coVerify(atLeast = 1) {
            gitHubReleasesClient.latestMatchingRelease(
                "owner/repo",
                any(),
                GitHubReleaseChannel.STABLE,
                fallbackToPreRelease = true,
            )
        }
    }

    @Test
    fun linkManagedSource_withGitHub_probesImmediately() = runBlocking {
        coEvery { managedAppDao.get(PKG) } returns null
        coEvery {
            gitHubReleasesClient.latestMatchingRelease(any(), any(), any())
        } returns Result.success(
            GitHubReleasePick(
                tagName = "v2.0",
                assetName = "app.apk",
                downloadUrl = "https://example.com/app.apk",
                sizeBytes = 10L,
                releaseNotes = null,
            ),
        )
        // After upsert, getAll must still return the linked row for recompute.
        coEvery { managedAppDao.getAll() } returns listOf(
            ManagedAppEntity(
                packageName = PKG,
                sourceId = "github:owner/repo",
                confidence = "MEDIUM",
                pinned = true,
                ignoreUpdates = false,
                githubOwnerRepo = "owner/repo",
                githubAssetRegex = ".*\\.apk$",
                githubChannel = "STABLE",
            ),
        )

        val result = repository.linkManagedSource(
            packageName = PKG,
            sourceId = "github:owner/repo",
            confidence = MatchConfidence.MEDIUM,
            githubOwnerRepo = "owner/repo",
            githubAssetRegex = ".*\\.apk$",
            pinned = true,
        )
        assertTrue(result is Result.Success)
        coVerify(atLeast = 1) {
            gitHubReleasesClient.latestMatchingRelease(
                "owner/repo",
                any(),
                GitHubReleaseChannel.STABLE,
            )
        }
    }

    @Test
    fun forgeLinked_skipsFdroidIndexEvenWhenVersionCodeHigher() = runBlocking {
        coEvery { indexDao.releasesFor(PKG) } returns listOf(
            IndexedReleaseEntity(
                packageName = PKG,
                repoId = "fdroid",
                versionName = "1.5.3",
                versionCode = 105_030_002L,
                apkName = "app.apk",
                apkSha256 = null,
                sizeBytes = 1L,
                signerSha256Csv = "aa".repeat(32),
            ),
        )
        coEvery { repoDao.getAll() } returns listOf(fdroidRepo())
        coEvery { installedAppsReader.userApps() } returns listOf(
            InstalledAppMatchInput(
                packageName = PKG,
                label = "App",
                versionName = "1.5.4",
                versionCode = 12_345L,
                signerSha256 = listOf("bb".repeat(32)),
            ),
        )
        every { gitHubTokenStore.getToken() } returns null
        coEvery {
            gitHubReleasesClient.latestMatchingRelease(any(), any(), any())
        } returns Result.failure("no_release")

        val result = repository.checkForUpdates()
        assertTrue(result is Result.Success)
        assertEquals(0, (result as Result.Success).value.updatesFound)
        assertTrue(repository.updates().first().isEmpty())
    }

    @Test
    fun fdroidPreferred_signatureMismatch_olderDottedName_notAnUpdate() = runBlocking {
        coEvery { managedAppDao.getAll() } returns listOf(
            ManagedAppEntity(
                packageName = PKG,
                sourceId = "fdroid",
                confidence = "WARNING",
                pinned = true,
                ignoreUpdates = false,
                githubOwnerRepo = null,
                githubAssetRegex = null,
                githubChannel = "STABLE",
            ),
        )
        coEvery { indexDao.releasesFor(PKG) } returns listOf(
            IndexedReleaseEntity(
                packageName = PKG,
                repoId = "fdroid",
                versionName = "1.5.3",
                versionCode = 105_030_002L,
                apkName = "app.apk",
                apkSha256 = null,
                sizeBytes = 1L,
                signerSha256Csv = "aa".repeat(32),
            ),
        )
        coEvery { repoDao.getAll() } returns listOf(fdroidRepo())
        coEvery { installedAppsReader.userApps() } returns listOf(
            InstalledAppMatchInput(
                packageName = PKG,
                label = "App",
                versionName = "1.5.4",
                versionCode = 12_345L,
                signerSha256 = listOf("bb".repeat(32)),
            ),
        )

        repository.refreshUpdates()
        assertTrue(repository.updates().first().isEmpty())
    }

    @Test
    fun checkForUpdates_excludesWatchOnlyFromUpdatesFound() = runBlocking {
        coEvery { managedAppDao.getAll() } returns listOf(
            ManagedAppEntity(
                packageName = PKG,
                sourceId = "github:owner/repo",
                confidence = "MEDIUM",
                pinned = true,
                ignoreUpdates = false,
                githubOwnerRepo = "owner/repo",
                githubAssetRegex = ".*\\.apk$",
                githubChannel = "STABLE",
            ),
            ManagedAppEntity(
                packageName = WATCH_PKG,
                sourceId = "github:owner/watched",
                confidence = "MEDIUM",
                pinned = true,
                ignoreUpdates = false,
                githubOwnerRepo = "owner/watched",
                githubAssetRegex = ".*\\.apk$",
                githubChannel = "STABLE",
                watchOnly = true,
            ),
        )
        coEvery { installedAppsReader.userApps() } returns listOf(
            InstalledAppMatchInput(
                packageName = PKG,
                label = "App",
                versionName = "1.0",
                versionCode = 1L,
                signerSha256 = emptyList(),
            ),
        )
        coEvery {
            gitHubReleasesClient.latestMatchingRelease("owner/repo", any(), any())
        } returns Result.success(
            GitHubReleasePick(
                tagName = "v2.0",
                assetName = "app.apk",
                downloadUrl = "https://example.com/app.apk",
                sizeBytes = 10L,
                releaseNotes = null,
            ),
        )
        coEvery {
            gitHubReleasesClient.latestMatchingRelease(
                "owner/watched",
                any(),
                any(),
                fallbackToPreRelease = true,
            )
        } returns Result.success(
            GitHubReleasePick(
                tagName = "v9.0",
                assetName = "w.apk",
                downloadUrl = "https://example.com/w.apk",
                sizeBytes = 10L,
                releaseNotes = null,
            ),
        )

        val result = repository.checkForUpdates()
        assertTrue(result is Result.Success)
        val summary = (result as Result.Success).value
        assertEquals(2, repository.updates().first().size)
        assertEquals(1, summary.updatesFound)
    }

    @Test
    fun setGitHubChannel_probesGitHubImmediately() = runBlocking {
        val existing = ManagedAppEntity(
            packageName = PKG,
            sourceId = "github:owner/repo",
            confidence = "MEDIUM",
            pinned = true,
            ignoreUpdates = false,
            githubOwnerRepo = "owner/repo",
            githubAssetRegex = ".*\\.apk$",
            githubChannel = "STABLE",
        )
        coEvery { managedAppDao.get(PKG) } returns existing
        coEvery { managedAppDao.getAll() } returns listOf(
            existing.copy(githubChannel = GitHubReleaseChannel.PRE_RELEASE.name),
        )
        every { gitHubTokenStore.getToken() } returns "token"
        coEvery {
            gitHubReleasesClient.latestMatchingRelease(any(), any(), any())
        } returns Result.success(
            GitHubReleasePick(
                tagName = "v2.0-rc1",
                assetName = "app.apk",
                downloadUrl = "https://example.com/app.apk",
                sizeBytes = 10L,
                releaseNotes = null,
            ),
        )

        val result = repository.setGitHubChannel(PKG, GitHubReleaseChannel.PRE_RELEASE)
        assertTrue(result is Result.Success)
        coVerify(atLeast = 1) {
            gitHubReleasesClient.latestMatchingRelease(
                "owner/repo",
                any(),
                GitHubReleaseChannel.PRE_RELEASE,
            )
        }
    }

    companion object {
        private const val PKG = "com.example.app"
        private const val WATCH_PKG = "com.example.watched"

        private fun fdroidRepo() = RepoEntity(
            id = "fdroid",
            name = "F-Droid",
            address = "https://f-droid.org/repo",
            fingerprint = "00",
            kind = SourceKind.FDROID.name,
            enabled = true,
            lastSyncedAtEpochMs = null,
            priority = 0,
        )
    }
}
