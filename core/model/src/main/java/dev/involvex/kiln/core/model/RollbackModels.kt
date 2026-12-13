package dev.involvex.kiln.core.model

import kotlinx.coroutines.flow.Flow

data class RollbackApkEntry(
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val apkAbsolutePath: String,
    val savedAtEpochMs: Long,
    val sizeBytes: Long,
)

/**
 * Local APK version cache for rollback. Implemented in `:feature:installer`.
 */
interface ApkRollbackCache {
    fun observe(packageName: String): Flow<List<RollbackApkEntry>>

    suspend fun list(packageName: String): List<RollbackApkEntry>

    /** Copy [apkAbsolutePath] into the cache after a successful install. */
    suspend fun rememberSuccessfulInstall(packageName: String, versionName: String, versionCode: Long, apkAbsolutePath: String)

    suspend fun get(packageName: String, versionCode: Long): RollbackApkEntry?

    /**
     * Delete entries older than [maxAgeMs] and/or shrink total size to [maxTotalBytes].
     * Returns bytes freed. Per-package max count is unchanged (see FileApkRollbackCache).
     */
    suspend fun pruneByAgeAndSize(maxAgeMs: Long, maxTotalBytes: Long, nowEpochMs: Long): Long

    /** Drop older APKs so each package keeps at most [keep] newest versionCodes. */
    suspend fun retrimAll(keep: Int)

    /** Total size of stored rollback APKs (and meta siblings are not counted). */
    suspend fun totalBytes(): Long

    /** Delete every rollback APK and meta file. Returns bytes freed. */
    suspend fun clearAll(): Long
}

/**
 * Deletes stale install download files under app cache. Implemented in `:feature:installer`.
 */
interface ApkDownloadJanitor {
    /** Delete files under `apk_downloads` older than [maxAgeMs]. Returns bytes freed. */
    suspend fun pruneOlderThan(maxAgeMs: Long, nowEpochMs: Long): Long
}
