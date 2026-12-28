package dev.involvex.kiln.feature.backup.data

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.involvex.kiln.core.common.ApkSigningReader
import dev.involvex.kiln.core.common.IoDispatcher
import dev.involvex.kiln.core.model.BackupAppCandidate
import dev.involvex.kiln.core.model.RuntimePermissionNames
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

data class BackupPackageDetail(
    val candidate: BackupAppCandidate,
    val apkFiles: List<File>,
    val signerSha256: List<String>,
    val grantedRuntimePermissions: List<String> = emptyList(),
)

@Singleton
class BackupPackageLoader @Inject constructor(
    @ApplicationContext private val context: Context,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) {
    suspend fun listUserApps(): List<BackupAppCandidate> = withContext(ioDispatcher) {
        val pm = context.packageManager
        pm.getInstalledApplications(0)
            .asSequence()
            .filter { (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0 }
            .mapNotNull { toCandidate(pm, it) }
            .sortedBy { it.label.lowercase() }
            .toList()
    }

    suspend fun loadDetail(packageName: String): BackupPackageDetail? = withContext(ioDispatcher) {
        val pm = context.packageManager
        val info = try {
            pm.getApplicationInfo(packageName, 0)
        } catch (_: PackageManager.NameNotFoundException) {
            return@withContext null
        }
        val candidate = toCandidate(pm, info) ?: return@withContext null
        val apkFiles = resolveApkFiles(info)
        BackupPackageDetail(
            candidate = candidate,
            apkFiles = apkFiles,
            signerSha256 = readSigners(pm, packageName),
            grantedRuntimePermissions = readGrantedRuntimePermissions(pm, packageName),
        )
    }

    private fun toCandidate(pm: PackageManager, info: ApplicationInfo): BackupAppCandidate? {
        val pkgInfo = try {
            pm.getPackageInfo(info.packageName, 0)
        } catch (_: PackageManager.NameNotFoundException) {
            return null
        }
        val label = try {
            pm.getApplicationLabel(info).toString()
        } catch (_: Exception) {
            info.packageName
        }
        val apkFiles = resolveApkFiles(info)
        val size = apkFiles.sumOf { it.length() }
        val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pkgInfo.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            pkgInfo.versionCode.toLong()
        }
        return BackupAppCandidate(
            packageName = info.packageName,
            label = label,
            versionName = pkgInfo.versionName,
            versionCode = versionCode,
            isSystem = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
            hasSplits = !info.splitSourceDirs.isNullOrEmpty(),
            apkSizeBytes = size,
        )
    }

    private fun resolveApkFiles(info: ApplicationInfo): List<File> {
        val paths = buildList {
            add(info.sourceDir)
            info.splitSourceDirs?.let { addAll(it) }
        }
        return paths.mapNotNull { path ->
            val file = File(path)
            file.takeIf { it.isFile && it.canRead() }
        }
    }

    private fun readSigners(pm: PackageManager, packageName: String): List<String> =
        ApkSigningReader.fingerprintsFromInstalled(pm, packageName)

    /**
     * Granted dangerous/runtime permissions for [packageName].
     * Normal permissions are auto-granted on install and are not snapshotted.
     */
    private fun readGrantedRuntimePermissions(pm: PackageManager, packageName: String): List<String> {
        val info = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                // API 33+: typed flags; GET_PERMISSIONS still needed for requestedPermissions.
                pm.getPackageInfo(
                    packageName,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong()),
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, PackageManager.GET_PERMISSIONS)
            }
        } catch (_: PackageManager.NameNotFoundException) {
            return emptyList()
        }
        val names = info.requestedPermissions ?: return emptyList()
        val flags = info.requestedPermissionsFlags
        val granted = names.mapIndexedNotNull { index, name ->
            val isGranted = flags != null &&
                index < flags.size &&
                (flags[index] and PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0
            name.takeIf { isGranted && isDangerousPermission(pm, it) }
        }
        return RuntimePermissionNames.sanitize(granted)
    }

    private fun isDangerousPermission(pm: PackageManager, permission: String): Boolean = try {
        @Suppress("DEPRECATION")
        val permissionInfo = pm.getPermissionInfo(permission, 0)
        val level = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            permissionInfo.protection
        } else {
            @Suppress("DEPRECATION")
            permissionInfo.protectionLevel and PermissionInfo.PROTECTION_MASK_BASE
        }
        level == PermissionInfo.PROTECTION_DANGEROUS
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }
}
