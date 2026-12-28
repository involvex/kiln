package dev.involvex.kiln.core.model

import kotlinx.coroutines.flow.Flow

/** What a backup archive actually contains (honest tier messaging). */
enum class BackupContentTier {
    NONE,
    SHIZUKU,
    ROOT,
}

data class BackupAppCandidate(
    val packageName: String,
    val label: String,
    val versionName: String?,
    val versionCode: Long,
    val isSystem: Boolean,
    val hasSplits: Boolean,
    val apkSizeBytes: Long,
)

data class BackupArchiveMetadata(
    val formatVersion: Int = 1,
    val packageName: String,
    val label: String,
    val versionName: String?,
    val versionCode: Long,
    val signerSha256: List<String>,
    val tier: BackupContentTier,
    val createdAtEpochMs: Long,
    val includesAppData: Boolean,
    val includesAndroidData: Boolean,
    val apkEntries: List<String>,
    val hasSplits: Boolean,
    /** True when the on-disk container is AES-GCM wrapped (outer file). */
    val encrypted: Boolean = false,
    val androidDataEntry: String? = null,
    val androidObbEntry: String? = null,
    /** Zip entry name for `/data/data` tar when packed (M67). */
    val appDataEntry: String? = null,
    /** Zip entry name for `/data/user_de/0` tar when packed (M70; user 0 only). */
    val appDeDataEntry: String? = null,
    /**
     * Intended Android user for restore install (M58 honesty note).
     * Null = unspecified / current-user default. Does not change Android/data paths.
     */
    val targetUserId: Int? = null,
    /**
     * True when this archive captured a ROOT runtime-permission snapshot.
     * Old archives omit the field and restore as before.
     */
    val includesRuntimePermissions: Boolean = false,
    /** Granted dangerous/runtime permission names at backup time (ROOT / FULL_BACKUP). */
    val grantedRuntimePermissions: List<String> = emptyList(),
)

enum class BackupDestinationKind {
    SAF,
    WEBDAV,
}

data class BackupPrefs(
    val treeUri: String? = null,
    val keepN: Int = DEFAULT_KEEP_N,
    val destinationKind: BackupDestinationKind = BackupDestinationKind.SAF,
    val webdavBaseUrl: String = "",
    val webdavUsername: String = "",
    val webdavRemotePath: String = DEFAULT_WEBDAV_PATH,
) {
    companion object {
        const val DEFAULT_KEEP_N = 3
        const val MIN_KEEP_N = 1
        const val MAX_KEEP_N = 10
        const val DEFAULT_WEBDAV_PATH = "/kiln-backups"

        fun clampKeepN(value: Int): Int = value.coerceIn(MIN_KEEP_N, MAX_KEEP_N)
    }
}

/** Persisted backup destination + rotation (DataStore in `:feature:backup`). */
interface BackupPreferences {
    fun observe(): Flow<BackupPrefs>

    suspend fun current(): BackupPrefs

    suspend fun setTreeUri(uri: String?)

    suspend fun setKeepN(keepN: Int)

    suspend fun setDestinationKind(kind: BackupDestinationKind)

    suspend fun setWebDavBaseUrl(url: String)

    suspend fun setWebDavUsername(username: String)

    suspend fun setWebDavRemotePath(path: String)
}

/** Encrypted WebDAV password (EncryptedSharedPreferences; never DataStore). */
interface WebDavSecretRepository {
    fun isPasswordSet(): Boolean

    fun savePassword(password: String)

    fun clearPassword()

    fun getPassword(): String?
}

/** Named archive under a package folder in the SAF tree (for rotation). */
data class BackupTreeEntry(val displayName: String, val uriString: String, val lastModifiedEpochMs: Long)

object BackupRotation {
    /**
     * Returns entries to delete so that at most [keepN] newest remain
     * (by [BackupTreeEntry.lastModifiedEpochMs] descending).
     */
    fun selectForDeletion(entries: List<BackupTreeEntry>, keepN: Int): List<BackupTreeEntry> {
        val n = BackupPrefs.clampKeepN(keepN)
        if (entries.size <= n) return emptyList()
        return entries.sortedByDescending { it.lastModifiedEpochMs }.drop(n)
    }
}
