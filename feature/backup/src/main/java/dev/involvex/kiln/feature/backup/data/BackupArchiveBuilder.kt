package dev.involvex.kiln.feature.backup.data

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.involvex.kiln.core.common.BackupCrypto
import dev.involvex.kiln.core.common.Result
import dev.involvex.kiln.core.model.AndroidSharedRoot
import dev.involvex.kiln.core.model.BackupArchiveMetadata
import dev.involvex.kiln.core.model.BackupContentTier
import dev.involvex.kiln.core.model.PrivilegeCapability
import dev.involvex.kiln.core.model.PrivilegedExecutor
import dev.involvex.kiln.feature.backup.archive.BackupArchiveWriter
import dev.involvex.kiln.feature.backup.archive.BackupMetadataCodec
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.GeneralSecurityException
import javax.inject.Inject
import javax.inject.Singleton
import timber.log.Timber

@Singleton
class BackupArchiveBuilder @Inject constructor(
    @ApplicationContext private val context: Context,
    private val packageLoader: BackupPackageLoader,
    private val privilegedExecutor: PrivilegedExecutor,
) {
    fun canIncludeAndroidData(): Boolean = PrivilegeCapability.ACCESS_ANDROID_DATA in privilegedExecutor.currentStatus().capabilities

    fun canIncludeAppData(): Boolean = PrivilegeCapability.FULL_BACKUP in privilegedExecutor.currentStatus().capabilities

    /**
     * Builds a staged backup archive on disk. Caller owns [Pair.first] and must delete it
     * after streaming to the destination.
     */
    suspend fun build(packageName: String, password: CharArray?, targetUserId: Int? = null): Result<Pair<File, BackupArchiveMetadata>> {
        val detail = packageLoader.loadDetail(packageName)
            ?: return Result.failure("package_not_found")
        if (detail.apkFiles.isEmpty()) {
            return Result.failure("apk_unreadable")
        }
        val stage = stagingDir().apply {
            deleteRecursively()
            mkdirs()
        }
        var produced: File? = null
        return try {
            val built = buildStagedArchive(packageName, detail, stage, password, targetUserId) { produced = it }
            Result.success(built)
        } catch (e: OutOfMemoryError) {
            Timber.e(e, "build archive OOM")
            produced?.delete()
            Result.failure("backup_oom", e)
        } catch (e: IOException) {
            Timber.e(e, "build archive failed")
            produced?.delete()
            Result.failure(e.message ?: "backup_failed", e)
        } catch (e: GeneralSecurityException) {
            Timber.e(e, "build archive crypto failed")
            produced?.delete()
            Result.failure(e.message ?: "backup_failed", e)
        } catch (e: IllegalArgumentException) {
            Timber.e(e, "build archive invalid")
            produced?.delete()
            Result.failure(e.message ?: "backup_failed", e)
        } finally {
            stage.deleteRecursively()
        }
    }

    fun stagingDir(): File {
        val base = context.externalCacheDir ?: context.cacheDir
        return File(base, "backup_stage")
    }

    fun outputDir(): File {
        val base = context.externalCacheDir ?: context.cacheDir
        return File(base, "backup_out").also { it.mkdirs() }
    }

    private suspend fun buildStagedArchive(
        packageName: String,
        detail: BackupPackageDetail,
        stage: File,
        password: CharArray?,
        targetUserId: Int?,
        onProduced: (File) -> Unit,
    ): Pair<File, BackupArchiveMetadata> {
        val includeShared = canIncludeAndroidData()
        val includeAppData = canIncludeAppData()
        val includeRuntimePermissions = includeAppData
        val shared = if (includeShared) {
            archiveSharedDirs(packageName, stage)
        } else {
            SharedArchiveParts(null, null, included = false)
        }
        val appDataParts = archiveAppDataParts(packageName, stage, includeAppData)
        val encrypted = password != null && password.isNotEmpty()
        val metadata = metadataFor(
            detail = detail,
            shared = shared,
            appDataTar = appDataParts.ceTar,
            appDeDataTar = appDataParts.deTar,
            encrypted = encrypted,
            includeShared = includeShared,
            includeAppData = includeAppData && appDataParts.packed,
            includeRuntimePermissions = includeRuntimePermissions,
            targetUserId = targetUserId,
        )
        val zipFile = writeZip(detail.apkFiles, metadata, shared, appDataParts.ceTar, appDataParts.deTar, onProduced)
        return maybeEncrypt(zipFile, password, encrypted, onProduced) to metadata
    }

    private suspend fun archiveAppDataParts(packageName: String, stage: File, includeAppData: Boolean): AppDataArchiveParts {
        if (!includeAppData) return AppDataArchiveParts(null, null)
        val ceTar = archiveAppData(packageName, File(stage, BackupMetadataCodec.APP_DATA_ENTRY))
        val deTar = archiveAppDeData(packageName, File(stage, BackupMetadataCodec.APP_DE_DATA_ENTRY))
        return AppDataArchiveParts(ceTar, deTar)
    }

    private fun metadataFor(
        detail: BackupPackageDetail,
        shared: SharedArchiveParts,
        appDataTar: File?,
        appDeDataTar: File?,
        encrypted: Boolean,
        includeShared: Boolean,
        includeAppData: Boolean,
        includeRuntimePermissions: Boolean,
        targetUserId: Int?,
    ): BackupArchiveMetadata {
        val needsV2 = encrypted || shared.included || includeAppData
        val formatVersion = if (needsV2 || includeRuntimePermissions) FORMAT_V2 else FORMAT_V1
        val contentTier = when {
            includeRuntimePermissions || includeAppData -> BackupContentTier.ROOT
            includeShared -> BackupContentTier.SHIZUKU
            else -> BackupContentTier.NONE
        }
        return BackupArchiveMetadata(
            formatVersion = formatVersion,
            packageName = detail.candidate.packageName,
            label = detail.candidate.label,
            versionName = detail.candidate.versionName,
            versionCode = detail.candidate.versionCode,
            signerSha256 = detail.signerSha256,
            tier = contentTier,
            createdAtEpochMs = System.currentTimeMillis(),
            includesAppData = includeAppData,
            includesAndroidData = shared.included,
            apkEntries = detail.apkFiles.map { it.name },
            hasSplits = detail.candidate.hasSplits,
            encrypted = encrypted,
            androidDataEntry = shared.dataEntryName,
            androidObbEntry = shared.obbEntryName,
            appDataEntry = appDataTar?.let { BackupMetadataCodec.APP_DATA_ENTRY },
            appDeDataEntry = appDeDataTar?.let { BackupMetadataCodec.APP_DE_DATA_ENTRY },
            targetUserId = targetUserId,
            includesRuntimePermissions = includeRuntimePermissions,
            grantedRuntimePermissions = if (includeRuntimePermissions) {
                detail.grantedRuntimePermissions
            } else {
                emptyList()
            },
        )
    }

    private fun writeZip(
        apkFiles: List<File>,
        metadata: BackupArchiveMetadata,
        shared: SharedArchiveParts,
        appDataTar: File?,
        appDeDataTar: File?,
        onProduced: (File) -> Unit,
    ): File {
        val outDir = outputDir()
        val zipFile = File(outDir, "archive-${System.nanoTime()}.kilnbackup.zip")
        onProduced(zipFile)
        FileOutputStream(zipFile).use { out ->
            BackupArchiveWriter.write(
                apkFiles = apkFiles,
                metadata = metadata.copy(encrypted = false),
                output = out,
                androidDataTar = shared.dataTar,
                androidObbTar = shared.obbTar,
                appDataTar = appDataTar,
                appDeDataTar = appDeDataTar,
            )
        }
        return zipFile
    }

    private fun maybeEncrypt(zipFile: File, password: CharArray?, encrypted: Boolean, onProduced: (File) -> Unit): File {
        if (!encrypted || password == null) return zipFile
        val encFile = File(zipFile.parentFile, "${zipFile.nameWithoutExtension}.enc")
        onProduced(encFile)
        try {
            BackupCrypto.encryptFile(zipFile, encFile, password)
        } catch (e: IOException) {
            deleteEncryptArtifactsAndRethrow(encFile, zipFile, e)
        } catch (e: GeneralSecurityException) {
            deleteEncryptArtifactsAndRethrow(encFile, zipFile, e)
        } catch (e: IllegalArgumentException) {
            deleteEncryptArtifactsAndRethrow(encFile, zipFile, e)
        }
        zipFile.delete()
        return encFile
    }

    private fun deleteEncryptArtifactsAndRethrow(encFile: File, zipFile: File, cause: Exception): Nothing {
        encFile.delete()
        zipFile.delete()
        throw cause
    }

    private suspend fun archiveSharedDirs(packageName: String, stage: File): SharedArchiveParts {
        val dataResult = archiveOneRoot(AndroidSharedRoot.DATA, packageName, File(stage, BackupMetadataCodec.ANDROID_DATA_ENTRY))
        val obbResult = archiveOneRoot(AndroidSharedRoot.OBB, packageName, File(stage, BackupMetadataCodec.ANDROID_OBB_ENTRY))
        return SharedArchiveParts(
            dataTar = dataResult,
            obbTar = obbResult,
            included = dataResult != null || obbResult != null,
            dataEntryName = dataResult?.let { BackupMetadataCodec.ANDROID_DATA_ENTRY },
            obbEntryName = obbResult?.let { BackupMetadataCodec.ANDROID_OBB_ENTRY },
        )
    }

    private suspend fun archiveOneRoot(root: AndroidSharedRoot, packageName: String, dest: File): File? = when (
        val result = privilegedExecutor.archiveAndroidSharedPackageDir(root, packageName, dest.absolutePath)
    ) {
        is Result.Failure -> {
            Timber.w("android shared archive %s: %s", root, result.message)
            null
        }

        is Result.Success -> if (result.value && dest.isFile && dest.length() > 0) dest else null
    }

    private suspend fun archiveAppData(packageName: String, dest: File): File? = when (
        val result = privilegedExecutor.archiveAppDataDir(packageName, dest.absolutePath)
    ) {
        is Result.Failure -> {
            Timber.w("app data archive: %s", result.message)
            null
        }

        is Result.Success -> if (result.value && dest.isFile && dest.length() > 0) dest else null
    }

    private suspend fun archiveAppDeData(packageName: String, dest: File): File? = when (
        val result = privilegedExecutor.archiveAppDeDataDir(packageName, dest.absolutePath)
    ) {
        is Result.Failure -> {
            Timber.w("app DE data archive: %s", result.message)
            null
        }

        is Result.Success -> if (result.value && dest.isFile && dest.length() > 0) dest else null
    }

    private data class SharedArchiveParts(
        val dataTar: File?,
        val obbTar: File?,
        val included: Boolean,
        val dataEntryName: String? = null,
        val obbEntryName: String? = null,
    )

    private data class AppDataArchiveParts(val ceTar: File?, val deTar: File?) {
        val packed: Boolean get() = ceTar != null || deTar != null
    }

    private companion object {
        const val FORMAT_V1 = 1
        const val FORMAT_V2 = 2
    }
}
