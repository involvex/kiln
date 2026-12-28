package dev.involvex.kiln.core.privilege

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.IBinder
import android.os.RemoteException
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.involvex.kiln.core.common.IoDispatcher
import dev.involvex.kiln.core.common.Result
import dev.involvex.kiln.core.model.ActivityLogEvents
import dev.involvex.kiln.core.model.ActivityLogRecorder
import dev.involvex.kiln.core.model.ActivityLogType
import dev.involvex.kiln.core.model.AndroidSharedRoot
import dev.involvex.kiln.core.model.AndroidUserInfo
import dev.involvex.kiln.core.model.AndroidUserListParser
import dev.involvex.kiln.core.model.BatteryDumpParser
import dev.involvex.kiln.core.model.BatterySnapshot
import dev.involvex.kiln.core.model.CpuinfoDumpParser
import dev.involvex.kiln.core.model.CpuinfoSnapshot
import dev.involvex.kiln.core.model.NetstatsDumpParser
import dev.involvex.kiln.core.model.NetstatsSnapshot
import dev.involvex.kiln.core.model.PrivilegeCapability
import dev.involvex.kiln.core.model.PrivilegeStatus
import dev.involvex.kiln.core.model.PrivilegeTier
import dev.involvex.kiln.core.model.PrivilegedExecutor
import dev.involvex.kiln.core.model.ProcessStat
import dev.involvex.kiln.core.model.ProcessStatsParser
import dev.involvex.kiln.core.model.RootPreferences
import dev.involvex.kiln.core.model.SelfTestReport
import dev.involvex.kiln.core.model.ShizukuSetupPhase
import dev.involvex.kiln.core.model.ThermalDumpParser
import dev.involvex.kiln.core.model.ThermalSnapshot
import dev.involvex.kiln.core.model.TopDumpParser
import dev.involvex.kiln.core.model.TopSnapshot
import dev.involvex.kiln.core.privilege.root.RootExecutor
import dev.involvex.kiln.core.privilege.shell.ShellAllowlist
import dev.involvex.kiln.core.privilege.shizuku.KilnUserService
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import timber.log.Timber

/**
 * Active privilege coordinator: Shizuku when ready, Magisk RootExecutor when opted in, else Tier NONE.
 * ShizukuPlus is detected for setup UX; API differences deferred (same Shizuku binder API).
 */
@Singleton
@Suppress("TooManyFunctions") // Mirrors PrivilegedExecutor surface across milestones.
class DefaultPrivilegedExecutor @Inject constructor(
    @ApplicationContext private val context: Context,
    private val managerDetector: ShizukuManagerDetector,
    private val activityLog: ActivityLogRecorder,
    private val rootPreferences: RootPreferences,
    private val rootExecutor: RootExecutor,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : PrivilegedExecutor {
    private val statusFlow = MutableStateFlow(buildStatus(selfTest = null))
    private val userServiceMutex = Mutex()
    private var userService: IKilnUserService? = null
    private var userServiceConnection: ServiceConnection? = null

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        Timber.d("Shizuku binder received")
        publishStatus()
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        Timber.d("Shizuku binder dead")
        userService = null
        publishStatus()
    }

    private val permissionListener = Shizuku.OnRequestPermissionResultListener { _, grantResult ->
        Timber.d("Shizuku permission result=%s", grantResult)
        publishStatus()
    }

    init {
        Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
        Shizuku.addBinderDeadListener(binderDeadListener)
        Shizuku.addRequestPermissionResultListener(permissionListener)
        publishStatus()
    }

    override fun observeStatus(): Flow<PrivilegeStatus> = statusFlow.asStateFlow()

    override fun currentStatus(): PrivilegeStatus = statusFlow.value

    override suspend fun refresh() {
        publishStatus()
    }

    override fun requestPermission(requestCode: Int) {
        if (!safePing()) return
        if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
            publishStatus()
            return
        }
        try {
            Shizuku.requestPermission(requestCode)
        } catch (t: Throwable) {
            Timber.w(t, "Shizuku.requestPermission failed")
        }
    }

    override suspend fun runSelfTest(): Result<SelfTestReport> = withContext(ioDispatcher) {
        val canShizuku = hasPermission()
        val canRoot = rootPreferences.isEnabled() && rootExecutor.ensureRoot()
        if (!canShizuku && !canRoot) {
            return@withContext Result.failure("permission_required")
        }
        when (val out = invokeAllowlisted(ShellAllowlist.ID, emptyList())) {
            is Result.Failure -> out

            is Result.Success -> {
                val parsed = parseIdOutput(out.value)
                val manager = managerDetector.detect()
                val tier = if (parsed.uid == CapabilityMatrix.ROOT_UID) {
                    PrivilegeTier.ROOT
                } else {
                    PrivilegeTier.SHIZUKU
                }
                val report = SelfTestReport(
                    uid = parsed.uid,
                    selinuxContext = parsed.context,
                    androidApi = Build.VERSION.SDK_INT,
                    shizukuApiVersion = safeShizukuVersion(),
                    managerPackage = manager?.packageName,
                    managerVersionName = manager?.versionName,
                    rawOutput = out.value,
                    matrix = CapabilityMatrix.fromUid(parsed.uid, tier),
                )
                publishStatus(report)
                Result.success(report)
            }
        }
    }

    override fun observeRootOptIn(): Flow<Boolean> = rootPreferences.observeEnabled()

    override suspend fun setRootOptIn(enabled: Boolean) {
        rootPreferences.setEnabled(enabled)
        if (enabled) {
            rootExecutor.ensureRoot()
        }
        publishStatus()
    }

    override suspend fun installApk(apkAbsolutePath: String, allowDowngrade: Boolean, targetUserId: Int): Result<Unit> =
        withContext(ioDispatcher) {
            if (PrivilegeCapability.SILENT_INSTALL !in currentStatus().capabilities) {
                return@withContext Result.failure("capability_missing:SILENT_INSTALL")
            }
            if (!ShellAllowlist.isSafeApkPath(apkAbsolutePath)) {
                return@withContext Result.failure("invalid_apk_path")
            }
            val userToken = targetUserId.toString()
            if (!ShellAllowlist.isSafeUserId(userToken)) {
                return@withContext Result.failure("invalid_user_id")
            }
            val commandId = if (allowDowngrade) {
                ShellAllowlist.PM_INSTALL_DOWNGRADE
            } else {
                ShellAllowlist.PM_INSTALL
            }
            when (val out = invokeAllowlisted(commandId, listOf(apkAbsolutePath, userToken))) {
                is Result.Failure -> out

                is Result.Success -> {
                    if (out.value.startsWith("ERR:")) {
                        Result.failure(out.value)
                    } else {
                        Result.success(Unit)
                    }
                }
            }
        }

    override suspend fun installApks(apkAbsolutePaths: List<String>, allowDowngrade: Boolean, targetUserId: Int): Result<Unit> =
        withContext(ioDispatcher) {
            if (PrivilegeCapability.SILENT_INSTALL !in currentStatus().capabilities) {
                return@withContext Result.failure("capability_missing:SILENT_INSTALL")
            }
            if (apkAbsolutePaths.isEmpty() || apkAbsolutePaths.any { !ShellAllowlist.isSafeApkPath(it) }) {
                return@withContext Result.failure("invalid_apk_path")
            }
            val userToken = targetUserId.toString()
            if (!ShellAllowlist.isSafeUserId(userToken)) {
                return@withContext Result.failure("invalid_user_id")
            }
            if (apkAbsolutePaths.size == 1) {
                return@withContext installApk(apkAbsolutePaths.first(), allowDowngrade, targetUserId)
            }
            val commandId = if (allowDowngrade) {
                ShellAllowlist.PM_INSTALL_MULTIPLE_DOWNGRADE
            } else {
                ShellAllowlist.PM_INSTALL_MULTIPLE
            }
            when (val out = invokeAllowlisted(commandId, apkAbsolutePaths + userToken)) {
                is Result.Failure -> out

                is Result.Success -> {
                    if (out.value.startsWith("ERR:")) {
                        Result.failure(out.value)
                    } else {
                        Result.success(Unit)
                    }
                }
            }
        }

    override suspend fun uninstall(packageName: String, keepData: Boolean, targetUserId: Int): Result<Unit> = withContext(ioDispatcher) {
        if (PrivilegeCapability.SILENT_UNINSTALL !in currentStatus().capabilities) {
            return@withContext Result.failure("capability_missing:SILENT_UNINSTALL")
        }
        if (!ShellAllowlist.isSafePackageName(packageName)) {
            return@withContext Result.failure("invalid_package")
        }
        val userToken = targetUserId.toString()
        if (!ShellAllowlist.isSafeUserId(userToken)) {
            return@withContext Result.failure("invalid_user_id")
        }
        val args = buildList {
            add(packageName)
            if (keepData) add("keep")
            add(userToken)
        }
        when (val out = invokeAllowlisted(ShellAllowlist.PM_UNINSTALL, args)) {
            is Result.Failure -> out

            is Result.Success -> {
                if (out.value.startsWith("ERR:")) {
                    Result.failure(out.value)
                } else {
                    Result.success(Unit)
                }
            }
        }
    }

    override suspend fun clearCache(packageName: String?): Result<Long> = withContext(ioDispatcher) {
        if (PrivilegeCapability.CLEAR_CACHE !in currentStatus().capabilities) {
            return@withContext Result.failure("capability_missing:CLEAR_CACHE")
        }
        val commandId: String
        val args: List<String>
        if (packageName == null) {
            // Large free-space target so the system trims as much cache as it will allow.
            commandId = ShellAllowlist.PM_TRIM_CACHES
            args = listOf(TRIM_ALL_DESIRED_BYTES)
        } else {
            if (!ShellAllowlist.isSafePackageName(packageName)) {
                return@withContext Result.failure("invalid_package")
            }
            commandId = ShellAllowlist.PM_CLEAR_CACHE
            args = listOf(packageName)
        }
        when (val out = invokeAllowlisted(commandId, args)) {
            is Result.Failure -> out

            is Result.Success -> {
                if (out.value.startsWith("ERR:")) {
                    Result.failure(out.value)
                } else {
                    // pm does not report freed bytes reliably; 0 means “command succeeded”.
                    Result.success(0L)
                }
            }
        }
    }

    override suspend fun disableUserPackage(packageName: String, targetUserId: Int): Result<Unit> =
        runDebloatCommand(ShellAllowlist.PM_DISABLE_USER, packageName, targetUserId)

    override suspend fun enablePackage(packageName: String, targetUserId: Int): Result<Unit> =
        runDebloatCommand(ShellAllowlist.PM_ENABLE, packageName, targetUserId)

    override suspend fun enableComponent(packageName: String, className: String, targetUserId: Int): Result<Unit> =
        runComponentCommand(ShellAllowlist.PM_ENABLE_COMPONENT, packageName, className, targetUserId)

    override suspend fun disableComponent(packageName: String, className: String, targetUserId: Int): Result<Unit> =
        runComponentCommand(ShellAllowlist.PM_DISABLE_COMPONENT, packageName, className, targetUserId)

    override suspend fun listAndroidUsers(): Result<List<AndroidUserInfo>> = withContext(ioDispatcher) {
        if (PrivilegeCapability.RUN_SHELL_DIAGNOSTIC !in currentStatus().capabilities) {
            return@withContext Result.failure("capability_missing:RUN_SHELL_DIAGNOSTIC")
        }
        when (val out = invokeAllowlisted(ShellAllowlist.PM_LIST_USERS, emptyList())) {
            is Result.Failure -> out

            is Result.Success -> {
                if (out.value.startsWith("ERR:")) {
                    Result.failure(out.value)
                } else {
                    Result.success(AndroidUserListParser.parse(out.value))
                }
            }
        }
    }

    override suspend fun installExistingPackage(packageName: String, targetUserId: Int): Result<Unit> = withContext(ioDispatcher) {
        if (PrivilegeCapability.DEBLOAT !in currentStatus().capabilities) {
            return@withContext Result.failure("capability_missing:DEBLOAT")
        }
        if (!ShellAllowlist.isSafePackageName(packageName)) {
            return@withContext Result.failure("invalid_package")
        }
        val userToken = targetUserId.toString()
        if (!ShellAllowlist.isSafeUserId(userToken)) {
            return@withContext Result.failure("invalid_user_id")
        }
        when (val out = invokeAllowlisted(ShellAllowlist.PM_INSTALL_EXISTING, listOf(packageName, userToken))) {
            is Result.Failure -> out

            is Result.Success -> {
                if (out.value.startsWith("ERR:")) {
                    Result.failure(out.value)
                } else {
                    Result.success(Unit)
                }
            }
        }
    }

    override suspend fun suspendPackage(packageName: String, targetUserId: Int): Result<Unit> =
        runDebloatCommand(ShellAllowlist.PM_SUSPEND, packageName, targetUserId)

    override suspend fun unsuspendPackage(packageName: String, targetUserId: Int): Result<Unit> =
        runDebloatCommand(ShellAllowlist.PM_UNSUSPEND, packageName, targetUserId)

    override suspend fun revokeRuntimePermission(packageName: String, permission: String): Result<Unit> = withContext(ioDispatcher) {
        if (PrivilegeCapability.MANAGE_APP_OPS !in currentStatus().capabilities) {
            return@withContext Result.failure("capability_missing:MANAGE_APP_OPS")
        }
        if (!ShellAllowlist.isSafePackageName(packageName)) {
            return@withContext Result.failure("invalid_package")
        }
        if (!ShellAllowlist.isSafePermissionName(permission)) {
            return@withContext Result.failure("invalid_permission")
        }
        when (val out = invokeAllowlisted(ShellAllowlist.PM_REVOKE, listOf(packageName, permission))) {
            is Result.Failure -> out

            is Result.Success -> {
                if (out.value.startsWith("ERR:")) {
                    Result.failure(out.value)
                } else {
                    Result.success(Unit)
                }
            }
        }
    }

    override suspend fun grantRuntimePermission(packageName: String, permission: String): Result<Unit> = withContext(ioDispatcher) {
        if (PrivilegeCapability.FULL_BACKUP !in currentStatus().capabilities) {
            return@withContext Result.failure("capability_missing:FULL_BACKUP")
        }
        if (!ShellAllowlist.isSafePackageName(packageName)) {
            return@withContext Result.failure("invalid_package")
        }
        if (!ShellAllowlist.isSafePermissionName(permission)) {
            return@withContext Result.failure("invalid_permission")
        }
        when (val out = invokeAllowlisted(ShellAllowlist.PM_GRANT, listOf(packageName, permission))) {
            is Result.Failure -> out

            is Result.Success -> {
                if (out.value.startsWith("ERR:")) {
                    Result.failure(out.value)
                } else {
                    Result.success(Unit)
                }
            }
        }
    }

    override suspend fun setAppOp(packageName: String, op: String, mode: String): Result<Unit> = withContext(ioDispatcher) {
        if (PrivilegeCapability.MANAGE_APP_OPS !in currentStatus().capabilities) {
            return@withContext Result.failure("capability_missing:MANAGE_APP_OPS")
        }
        if (!ShellAllowlist.isSafePackageName(packageName)) {
            return@withContext Result.failure("invalid_package")
        }
        if (!ShellAllowlist.isAllowedAppOp(op) || !ShellAllowlist.isAllowedAppOpMode(mode)) {
            return@withContext Result.failure("invalid_appop")
        }
        when (val out = invokeAllowlisted(ShellAllowlist.APPOPS_SET, listOf(packageName, op, mode))) {
            is Result.Failure -> out

            is Result.Success -> {
                if (out.value.startsWith("ERR:")) {
                    Result.failure(out.value)
                } else {
                    Result.success(Unit)
                }
            }
        }
    }

    override suspend fun getAppOp(packageName: String, op: String): Result<String> = withContext(ioDispatcher) {
        if (PrivilegeCapability.MANAGE_APP_OPS !in currentStatus().capabilities) {
            return@withContext Result.failure("capability_missing:MANAGE_APP_OPS")
        }
        if (!ShellAllowlist.isSafePackageName(packageName)) {
            return@withContext Result.failure("invalid_package")
        }
        if (!ShellAllowlist.isAllowedAppOp(op)) {
            return@withContext Result.failure("invalid_appop")
        }
        when (val out = invokeAllowlisted(ShellAllowlist.APPOPS_GET, listOf(packageName, op))) {
            is Result.Failure -> out

            is Result.Success -> {
                if (out.value.startsWith("ERR:")) {
                    Result.failure(out.value)
                } else {
                    Result.success(out.value)
                }
            }
        }
    }

    override suspend fun deviceIdleWhitelist(action: String, packageName: String): Result<String> = withContext(ioDispatcher) {
        if (PrivilegeCapability.MANAGE_APP_OPS !in currentStatus().capabilities) {
            return@withContext Result.failure("capability_missing:MANAGE_APP_OPS")
        }
        if (!ShellAllowlist.isSafePackageName(packageName)) {
            return@withContext Result.failure("invalid_package")
        }
        when (val out = invokeAllowlisted(ShellAllowlist.DEVICEIDLE_WHITELIST, listOf(action, packageName))) {
            is Result.Failure -> out

            is Result.Success -> {
                if (out.value.startsWith("ERR:")) {
                    Result.failure(out.value)
                } else {
                    Result.success(out.value)
                }
            }
        }
    }

    override suspend fun listAndroidSharedPackageDirs(root: AndroidSharedRoot): Result<List<String>> = withContext(ioDispatcher) {
        if (PrivilegeCapability.ACCESS_ANDROID_DATA !in currentStatus().capabilities) {
            return@withContext Result.failure("capability_missing:ACCESS_ANDROID_DATA")
        }
        when (val out = invokeAllowlisted(ShellAllowlist.LS_ANDROID_ROOT, listOf(root.pathKey))) {
            is Result.Failure -> out

            is Result.Success -> {
                if (out.value.startsWith("ERR:")) {
                    Result.failure(out.value)
                } else {
                    val names = out.value.lineSequence()
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                        .toList()
                    Result.success(names)
                }
            }
        }
    }

    override suspend fun measureAndroidSharedPackageDir(root: AndroidSharedRoot, packageName: String): Result<Long> =
        withContext(ioDispatcher) {
            if (PrivilegeCapability.ACCESS_ANDROID_DATA !in currentStatus().capabilities) {
                return@withContext Result.failure("capability_missing:ACCESS_ANDROID_DATA")
            }
            if (!ShellAllowlist.isSafePackageName(packageName)) {
                return@withContext Result.failure("invalid_package")
            }
            when (val out = invokeAllowlisted(ShellAllowlist.DU_ANDROID_PKG, listOf(root.pathKey, packageName))) {
                is Result.Failure -> out

                is Result.Success -> {
                    if (out.value.startsWith("ERR:")) {
                        Result.failure(out.value)
                    } else {
                        // `du -s` prints "<kib>\t<path>" (or spaces); treat first token as KiB.
                        val token = out.value.trim().split(Regex("\\s+")).firstOrNull()
                        val kib = token?.toLongOrNull()
                        if (kib == null) {
                            Result.failure("du_parse")
                        } else {
                            Result.success(kib * 1024L)
                        }
                    }
                }
            }
        }

    override suspend fun deleteAndroidSharedPackageDir(root: AndroidSharedRoot, packageName: String): Result<Unit> =
        withContext(ioDispatcher) {
            if (PrivilegeCapability.ACCESS_ANDROID_DATA !in currentStatus().capabilities) {
                return@withContext Result.failure("capability_missing:ACCESS_ANDROID_DATA")
            }
            if (!ShellAllowlist.isSafePackageName(packageName)) {
                return@withContext Result.failure("invalid_package")
            }
            when (val out = invokeAllowlisted(ShellAllowlist.RM_ANDROID_PKG, listOf(root.pathKey, packageName))) {
                is Result.Failure -> out

                is Result.Success -> {
                    if (out.value.startsWith("ERR:")) {
                        Result.failure(out.value)
                    } else {
                        Result.success(Unit)
                    }
                }
            }
        }

    override suspend fun archiveAndroidSharedPackageDir(
        root: AndroidSharedRoot,
        packageName: String,
        destTarAbsolutePath: String,
    ): Result<Boolean> = withContext(ioDispatcher) {
        if (PrivilegeCapability.ACCESS_ANDROID_DATA !in currentStatus().capabilities) {
            return@withContext Result.failure("capability_missing:ACCESS_ANDROID_DATA")
        }
        if (!ShellAllowlist.isSafePackageName(packageName)) {
            return@withContext Result.failure("invalid_package")
        }
        if (!ShellAllowlist.isSafeStagingTarPath(destTarAbsolutePath)) {
            return@withContext Result.failure("invalid_staging_path")
        }
        when (val listed = listAndroidSharedPackageDirs(root)) {
            is Result.Failure -> listed

            is Result.Success -> {
                if (packageName !in listed.value) {
                    return@withContext Result.success(false)
                }
                when (
                    val out = invokeAllowlisted(
                        ShellAllowlist.TAR_ANDROID_PKG_OUT,
                        listOf(root.pathKey, packageName, destTarAbsolutePath),
                    )
                ) {
                    is Result.Failure -> out

                    is Result.Success -> {
                        if (out.value.startsWith("ERR:")) {
                            Result.failure(out.value)
                        } else {
                            Result.success(true)
                        }
                    }
                }
            }
        }
    }

    override suspend fun restoreAndroidSharedPackageDir(
        root: AndroidSharedRoot,
        packageName: String,
        srcTarAbsolutePath: String,
    ): Result<Unit> = withContext(ioDispatcher) {
        if (PrivilegeCapability.ACCESS_ANDROID_DATA !in currentStatus().capabilities) {
            return@withContext Result.failure("capability_missing:ACCESS_ANDROID_DATA")
        }
        if (!ShellAllowlist.isSafePackageName(packageName)) {
            return@withContext Result.failure("invalid_package")
        }
        if (!ShellAllowlist.isSafeStagingTarPath(srcTarAbsolutePath)) {
            return@withContext Result.failure("invalid_staging_path")
        }
        // Best-effort replace: ignore rm failure (missing dir), then extract.
        deleteAndroidSharedPackageDir(root, packageName)
        when (
            val out = invokeAllowlisted(
                ShellAllowlist.TAR_ANDROID_PKG_IN,
                listOf(root.pathKey, packageName, srcTarAbsolutePath),
            )
        ) {
            is Result.Failure -> out

            is Result.Success -> {
                if (out.value.startsWith("ERR:")) {
                    Result.failure(out.value)
                } else {
                    Result.success(Unit)
                }
            }
        }
    }

    override suspend fun archiveAppDataDir(packageName: String, destTarAbsolutePath: String): Result<Boolean> = withContext(ioDispatcher) {
        if (PrivilegeCapability.FULL_BACKUP !in currentStatus().capabilities) {
            return@withContext Result.failure("capability_missing:FULL_BACKUP")
        }
        if (!ShellAllowlist.isSafePackageName(packageName)) {
            return@withContext Result.failure("invalid_package")
        }
        if (!ShellAllowlist.isSafeStagingTarPath(destTarAbsolutePath)) {
            return@withContext Result.failure("invalid_staging_path")
        }
        when (val probe = invokeAllowlisted(ShellAllowlist.LS_APP_DATA, listOf(packageName))) {
            is Result.Failure -> probe

            is Result.Success -> {
                if (probe.value.startsWith("ERR:")) {
                    return@withContext Result.success(false)
                }
                when (
                    val out = invokeAllowlisted(
                        ShellAllowlist.TAR_APP_DATA_OUT,
                        listOf(packageName, destTarAbsolutePath),
                    )
                ) {
                    is Result.Failure -> out

                    is Result.Success -> {
                        if (out.value.startsWith("ERR:")) {
                            Result.failure(out.value)
                        } else {
                            Result.success(true)
                        }
                    }
                }
            }
        }
    }

    override suspend fun restoreAppDataDir(packageName: String, srcTarAbsolutePath: String): Result<Unit> = withContext(ioDispatcher) {
        if (PrivilegeCapability.FULL_BACKUP !in currentStatus().capabilities) {
            return@withContext Result.failure("capability_missing:FULL_BACKUP")
        }
        if (!ShellAllowlist.isSafePackageName(packageName)) {
            return@withContext Result.failure("invalid_package")
        }
        if (!ShellAllowlist.isSafeStagingTarPath(srcTarAbsolutePath)) {
            return@withContext Result.failure("invalid_staging_path")
        }
        when (
            val out = invokeAllowlisted(
                ShellAllowlist.TAR_APP_DATA_IN,
                listOf(packageName, srcTarAbsolutePath),
            )
        ) {
            is Result.Failure -> out

            is Result.Success -> {
                if (out.value.startsWith("ERR:")) {
                    return@withContext Result.failure(out.value)
                }
                when (val restorecon = invokeAllowlisted(ShellAllowlist.RESTORECON_APP_DATA, listOf(packageName))) {
                    is Result.Failure -> restorecon

                    is Result.Success -> {
                        if (restorecon.value.startsWith("ERR:")) {
                            // Best-effort SELinux fix — surface but still prefer success of extract.
                            Timber.w("restorecon failed: %s", restorecon.value)
                        }
                        Result.success(Unit)
                    }
                }
            }
        }
    }

    override suspend fun archiveAppDeDataDir(packageName: String, destTarAbsolutePath: String): Result<Boolean> =
        withContext(ioDispatcher) {
            if (PrivilegeCapability.FULL_BACKUP !in currentStatus().capabilities) {
                return@withContext Result.failure("capability_missing:FULL_BACKUP")
            }
            if (!ShellAllowlist.isSafePackageName(packageName)) {
                return@withContext Result.failure("invalid_package")
            }
            if (!ShellAllowlist.isSafeStagingTarPath(destTarAbsolutePath)) {
                return@withContext Result.failure("invalid_staging_path")
            }
            when (val probe = invokeAllowlisted(ShellAllowlist.LS_APP_DE_DATA, listOf(packageName))) {
                is Result.Failure -> probe

                is Result.Success -> {
                    if (probe.value.startsWith("ERR:")) {
                        return@withContext Result.success(false)
                    }
                    when (
                        val out = invokeAllowlisted(
                            ShellAllowlist.TAR_APP_DE_DATA_OUT,
                            listOf(packageName, destTarAbsolutePath),
                        )
                    ) {
                        is Result.Failure -> out

                        is Result.Success -> {
                            if (out.value.startsWith("ERR:")) {
                                Result.failure(out.value)
                            } else {
                                Result.success(true)
                            }
                        }
                    }
                }
            }
        }

    override suspend fun restoreAppDeDataDir(packageName: String, srcTarAbsolutePath: String): Result<Unit> = withContext(ioDispatcher) {
        if (PrivilegeCapability.FULL_BACKUP !in currentStatus().capabilities) {
            return@withContext Result.failure("capability_missing:FULL_BACKUP")
        }
        if (!ShellAllowlist.isSafePackageName(packageName)) {
            return@withContext Result.failure("invalid_package")
        }
        if (!ShellAllowlist.isSafeStagingTarPath(srcTarAbsolutePath)) {
            return@withContext Result.failure("invalid_staging_path")
        }
        when (
            val out = invokeAllowlisted(
                ShellAllowlist.TAR_APP_DE_DATA_IN,
                listOf(packageName, srcTarAbsolutePath),
            )
        ) {
            is Result.Failure -> out

            is Result.Success -> {
                if (out.value.startsWith("ERR:")) {
                    return@withContext Result.failure(out.value)
                }
                when (val restorecon = invokeAllowlisted(ShellAllowlist.RESTORECON_APP_DE_DATA, listOf(packageName))) {
                    is Result.Failure -> restorecon

                    is Result.Success -> {
                        if (restorecon.value.startsWith("ERR:")) {
                            Timber.w("restorecon DE failed: %s", restorecon.value)
                        }
                        Result.success(Unit)
                    }
                }
            }
        }
    }

    override suspend fun forceStopPackage(packageName: String): Result<Unit> = withContext(ioDispatcher) {
        val caps = currentStatus().capabilities
        if (PrivilegeCapability.FORCE_STOP !in caps && PrivilegeCapability.ACCESS_ANDROID_DATA !in caps) {
            return@withContext Result.failure("capability_missing:FORCE_STOP")
        }
        if (!ShellAllowlist.isSafePackageName(packageName)) {
            return@withContext Result.failure("invalid_package")
        }
        if (packageName == context.packageName) {
            return@withContext Result.failure("cannot_stop_self")
        }
        when (val out = invokeAllowlisted(ShellAllowlist.AM_FORCE_STOP, listOf(packageName))) {
            is Result.Failure -> out

            is Result.Success -> {
                if (out.value.startsWith("ERR:")) {
                    Result.failure(out.value)
                } else {
                    Result.success(Unit)
                }
            }
        }
    }

    override suspend fun listProcessStats(limit: Int): Result<List<ProcessStat>> = withContext(ioDispatcher) {
        if (PrivilegeCapability.RUN_SHELL_DIAGNOSTIC !in currentStatus().capabilities) {
            return@withContext Result.failure("capability_missing:RUN_SHELL_DIAGNOSTIC")
        }
        // Meminfo only: dumpsys cpuinfo is another heavy dump and is not worth ANR risk for widgets.
        val memOut = when (val out = invokeAllowlisted(ShellAllowlist.DUMPSYS_MEMINFO, emptyList())) {
            is Result.Failure -> return@withContext out
            is Result.Success -> out.value
        }
        if (memOut.startsWith("ERR:")) {
            return@withContext Result.failure(memOut)
        }
        val mem = ProcessStatsParser.parseMeminfo(memOut)
        val labels = resolveLabels(mem.map { it.packageName })
        val merged = ProcessStatsParser.merge(
            mem = mem.map { row ->
                row.copy(label = labels[row.packageName] ?: row.label)
            },
            cpuByPackage = emptyMap(),
            kilnPackageName = context.packageName,
            limit = limit,
        )
        Result.success(merged)
    }

    override suspend fun readBatteryDump(): Result<BatterySnapshot> = withContext(ioDispatcher) {
        if (PrivilegeCapability.RUN_SHELL_DIAGNOSTIC !in currentStatus().capabilities) {
            return@withContext Result.failure("capability_missing:RUN_SHELL_DIAGNOSTIC")
        }
        when (val out = invokeAllowlisted(ShellAllowlist.DUMPSYS_BATTERY, emptyList())) {
            is Result.Failure -> out

            is Result.Success -> {
                if (out.value.startsWith("ERR:")) {
                    Result.failure(out.value)
                } else {
                    val snap = BatteryDumpParser.parse(out.value)
                    if (snap == null) {
                        Result.failure("parse_failed:battery")
                    } else {
                        Result.success(snap)
                    }
                }
            }
        }
    }

    override suspend fun readNetstatsDump(): Result<NetstatsSnapshot> = withContext(ioDispatcher) {
        if (PrivilegeCapability.RUN_SHELL_DIAGNOSTIC !in currentStatus().capabilities) {
            return@withContext Result.failure("capability_missing:RUN_SHELL_DIAGNOSTIC")
        }
        when (val out = invokeAllowlisted(ShellAllowlist.DUMPSYS_NETSTATS, emptyList())) {
            is Result.Failure -> out

            is Result.Success -> {
                if (out.value.startsWith("ERR:")) {
                    Result.failure(out.value)
                } else {
                    val snap = NetstatsDumpParser.parse(out.value)
                    if (snap == null) {
                        Result.failure("parse_failed:netstats")
                    } else {
                        Result.success(
                            snap.copy(
                                topUids = snap.topUids.map { row ->
                                    row.copy(label = resolveUidLabel(row.uid))
                                },
                            ),
                        )
                    }
                }
            }
        }
    }

    override suspend fun readTopDump(): Result<TopSnapshot> = withContext(ioDispatcher) {
        if (PrivilegeCapability.RUN_SHELL_DIAGNOSTIC !in currentStatus().capabilities) {
            return@withContext Result.failure("capability_missing:RUN_SHELL_DIAGNOSTIC")
        }
        when (val out = invokeAllowlisted(ShellAllowlist.TOP_ONCE, emptyList())) {
            is Result.Failure -> out

            is Result.Success -> {
                if (out.value.startsWith("ERR:")) {
                    Result.failure(out.value)
                } else {
                    val snap = TopDumpParser.parse(out.value)
                    if (snap == null) {
                        Result.failure("parse_failed:top")
                    } else {
                        Result.success(snap)
                    }
                }
            }
        }
    }

    override suspend fun readCpuinfoDump(): Result<CpuinfoSnapshot> = withContext(ioDispatcher) {
        if (PrivilegeCapability.RUN_SHELL_DIAGNOSTIC !in currentStatus().capabilities) {
            return@withContext Result.failure("capability_missing:RUN_SHELL_DIAGNOSTIC")
        }
        when (val out = invokeAllowlisted(ShellAllowlist.DUMPSYS_CPUINFO, emptyList())) {
            is Result.Failure -> out

            is Result.Success -> {
                if (out.value.startsWith("ERR:")) {
                    Result.failure(out.value)
                } else {
                    val snap = CpuinfoDumpParser.parse(out.value)
                    if (snap == null) {
                        Result.failure("parse_failed:cpuinfo")
                    } else {
                        Result.success(snap)
                    }
                }
            }
        }
    }

    override suspend fun readThermalDump(): Result<ThermalSnapshot> = withContext(ioDispatcher) {
        if (PrivilegeCapability.RUN_SHELL_DIAGNOSTIC !in currentStatus().capabilities) {
            return@withContext Result.failure("capability_missing:RUN_SHELL_DIAGNOSTIC")
        }
        when (val out = invokeAllowlisted(ShellAllowlist.DUMPSYS_THERMALSERVICE, emptyList())) {
            is Result.Failure -> out

            is Result.Success -> {
                if (out.value.startsWith("ERR:")) {
                    Result.failure(out.value)
                } else {
                    val snap = ThermalDumpParser.parse(out.value)
                    if (snap == null) {
                        Result.failure("parse_failed:thermal")
                    } else {
                        Result.success(snap)
                    }
                }
            }
        }
    }

    private fun resolveUidLabel(uid: Int): String {
        val pm = context.packageManager
        val packages = runCatching { pm.getPackagesForUid(uid) }.getOrNull().orEmpty()
        val pkg = packages.firstOrNull()
        if (pkg.isNullOrBlank()) return "uid:$uid"
        return runCatching {
            val info = pm.getApplicationInfo(pkg, 0)
            pm.getApplicationLabel(info).toString()
        }.getOrElse { pkg }
    }

    private fun resolveLabels(packageNames: List<String>): Map<String, String> {
        val pm = context.packageManager
        return packageNames.associateWith { pkg ->
            runCatching {
                val info = pm.getApplicationInfo(pkg, 0)
                pm.getApplicationLabel(info).toString()
            }.getOrElse { pkg.substringAfterLast('.') }
        }
    }

    private suspend fun runDebloatCommand(commandId: String, packageName: String, targetUserId: Int? = null): Result<Unit> =
        withContext(ioDispatcher) {
            if (PrivilegeCapability.DEBLOAT !in currentStatus().capabilities) {
                return@withContext Result.failure("capability_missing:DEBLOAT")
            }
            if (!ShellAllowlist.isSafePackageName(packageName)) {
                return@withContext Result.failure("invalid_package")
            }
            val args = if (targetUserId != null) {
                val userToken = targetUserId.toString()
                if (!ShellAllowlist.isSafeUserId(userToken)) {
                    return@withContext Result.failure("invalid_user_id")
                }
                listOf(packageName, userToken)
            } else {
                listOf(packageName)
            }
            when (val out = invokeAllowlisted(commandId, args)) {
                is Result.Failure -> out

                is Result.Success -> {
                    if (out.value.startsWith("ERR:")) {
                        Result.failure(out.value)
                    } else {
                        Result.success(Unit)
                    }
                }
            }
        }

    private suspend fun runComponentCommand(commandId: String, packageName: String, className: String, targetUserId: Int): Result<Unit> =
        withContext(ioDispatcher) {
            if (PrivilegeCapability.DEBLOAT !in currentStatus().capabilities) {
                return@withContext Result.failure("capability_missing:DEBLOAT")
            }
            if (!ShellAllowlist.isSafePackageName(packageName)) {
                return@withContext Result.failure("invalid_package")
            }
            if (!ShellAllowlist.isSafeComponentClassName(className)) {
                return@withContext Result.failure("invalid_component")
            }
            val userToken = targetUserId.toString()
            if (!ShellAllowlist.isSafeUserId(userToken)) {
                return@withContext Result.failure("invalid_user_id")
            }
            when (val out = invokeAllowlisted(commandId, listOf(packageName, className, userToken))) {
                is Result.Failure -> out

                is Result.Success -> {
                    if (out.value.startsWith("ERR:")) {
                        Result.failure(out.value)
                    } else {
                        Result.success(Unit)
                    }
                }
            }
        }

    private suspend fun invokeAllowlisted(commandId: String, args: List<String>): Result<String> {
        if (hasPermission()) {
            val service = ensureUserService()
            if (service != null) {
                return try {
                    val raw = service.runAllowlisted(commandId, args.toTypedArray())
                    val value = raw ?: "ERR:null"
                    val ok = !value.startsWith("ERR:")
                    recordShell(
                        commandId = commandId,
                        args = args,
                        success = ok,
                        detailKey = if (ok) null else "shell_error",
                    )
                    Result.success(value)
                } catch (e: RemoteException) {
                    Timber.w(e, "UserService remote failure")
                    userService = null
                    recordShell(commandId, args, success = false, detailKey = "remote")
                    Result.failure("remote:${e.message}", e)
                }
            }
        }
        if (rootPreferences.isEnabled()) {
            when (val rootOut = rootExecutor.runAllowlisted(commandId, args)) {
                is Result.Failure -> {
                    recordShell(commandId, args, success = false, detailKey = rootOut.message)
                    return rootOut
                }

                is Result.Success -> {
                    val ok = !rootOut.value.startsWith("ERR:")
                    recordShell(
                        commandId = commandId,
                        args = args,
                        success = ok,
                        detailKey = if (ok) null else "shell_error",
                    )
                    return rootOut
                }
            }
        }
        return Result.failure("user_service_unavailable").also {
            recordShell(commandId, args, success = false, detailKey = "user_service_unavailable")
        }
    }

    private suspend fun recordShell(commandId: String, args: List<String>, success: Boolean, detailKey: String?) {
        // Never log APK paths or absolute FS paths; only package-shaped args.
        val packageName = when (commandId) {
            ShellAllowlist.PM_INSTALL,
            ShellAllowlist.PM_INSTALL_DOWNGRADE,
            ShellAllowlist.PM_INSTALL_MULTIPLE,
            ShellAllowlist.PM_INSTALL_MULTIPLE_DOWNGRADE,
            ShellAllowlist.PM_TRIM_CACHES,
            ShellAllowlist.PM_LIST_USERS,
            ShellAllowlist.ID,
            ShellAllowlist.LS_ANDROID_ROOT,
            ShellAllowlist.DUMPSYS_MEMINFO,
            ShellAllowlist.DUMPSYS_CPUINFO,
            ShellAllowlist.DUMPSYS_BATTERY,
            ShellAllowlist.DUMPSYS_NETSTATS,
            ShellAllowlist.DUMPSYS_THERMALSERVICE,
            ShellAllowlist.TOP_ONCE,
            -> null

            ShellAllowlist.DU_ANDROID_PKG,
            ShellAllowlist.RM_ANDROID_PKG,
            ShellAllowlist.DEVICEIDLE_WHITELIST,
            -> args.getOrNull(1)?.takeIf { ShellAllowlist.isSafePackageName(it) }

            ShellAllowlist.TAR_APP_DATA_OUT,
            ShellAllowlist.TAR_APP_DATA_IN,
            ShellAllowlist.RESTORECON_APP_DATA,
            ShellAllowlist.LS_APP_DATA,
            ShellAllowlist.TAR_APP_DE_DATA_OUT,
            ShellAllowlist.TAR_APP_DE_DATA_IN,
            ShellAllowlist.RESTORECON_APP_DE_DATA,
            ShellAllowlist.LS_APP_DE_DATA,
            -> args.firstOrNull()?.takeIf { ShellAllowlist.isSafePackageName(it) }

            else -> args.firstOrNull()?.takeIf { ShellAllowlist.isSafePackageName(it) }
        }
        activityLog.record(
            ActivityLogEvents.create(
                type = ActivityLogType.SHELL,
                action = commandId,
                success = success,
                packageName = packageName,
                detailKey = detailKey,
            ),
        )
    }

    private suspend fun ensureUserService(): IKilnUserService? = userServiceMutex.withLock {
        userService?.let { if (it.asBinder().pingBinder()) return@withLock it }
        if (!hasPermission()) return@withLock null
        if (Shizuku.getVersion() < 10) {
            Timber.w("Shizuku API %d < 10; UserService unsupported", Shizuku.getVersion())
            return@withLock null
        }
        val args = Shizuku.UserServiceArgs(
            ComponentName(context.packageName, KilnUserService::class.java.name),
        )
            .daemon(false)
            .processNameSuffix("privilege")
            .debuggable((context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0)
            .version(versionCode())

        suspendCancellableCoroutine { cont ->
            val connection = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                    if (binder != null && binder.pingBinder()) {
                        val svc = IKilnUserService.Stub.asInterface(binder)
                        userService = svc
                        if (cont.isActive) cont.resume(svc)
                    } else if (cont.isActive) {
                        cont.resume(null)
                    }
                }

                override fun onServiceDisconnected(name: ComponentName?) {
                    userService = null
                }
            }
            userServiceConnection = connection
            cont.invokeOnCancellation {
                try {
                    Shizuku.unbindUserService(args, connection, true)
                } catch (_: Throwable) {
                }
            }
            try {
                Shizuku.bindUserService(args, connection)
            } catch (t: Throwable) {
                Timber.w(t, "bindUserService failed")
                if (cont.isActive) cont.resume(null)
            }
        }
    }

    private fun publishStatus(selfTest: SelfTestReport? = statusFlow.value.selfTest) {
        statusFlow.value = buildStatus(selfTest)
    }

    private fun buildStatus(selfTest: SelfTestReport?): PrivilegeStatus {
        val manager = managerDetector.detect()
        val binderAlive = safePing()
        val permissionGranted = binderAlive &&
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        val phase = when {
            manager == null -> ShizukuSetupPhase.NOT_INSTALLED
            !binderAlive -> ShizukuSetupPhase.NOT_RUNNING
            !permissionGranted -> ShizukuSetupPhase.NO_PERMISSION
            else -> ShizukuSetupPhase.READY
        }
        val magiskRoot = rootPreferences.isEnabled() && rootExecutor.isGrantedCached()
        val selfTestRoot = selfTest?.uid == CapabilityMatrix.ROOT_UID
        val tier = when {
            magiskRoot || selfTestRoot -> PrivilegeTier.ROOT
            phase == ShizukuSetupPhase.READY -> PrivilegeTier.SHIZUKU
            else -> PrivilegeTier.NONE
        }
        // Magisk opt-in with grant → full root matrix. Else Shizuku optimistic/shell UID.
        val capabilities = when {
            magiskRoot -> CapabilityMatrix.capabilities(CapabilityMatrix.ROOT_UID, PrivilegeTier.ROOT)

            phase == ShizukuSetupPhase.READY && selfTest != null ->
                CapabilityMatrix.capabilities(selfTest.uid, if (selfTestRoot) PrivilegeTier.ROOT else PrivilegeTier.SHIZUKU)

            phase == ShizukuSetupPhase.READY ->
                CapabilityMatrix.capabilities(CapabilityMatrix.SHELL_UID, PrivilegeTier.SHIZUKU)

            else -> emptySet()
        }
        return PrivilegeStatus(
            phase = phase,
            tier = tier,
            capabilities = capabilities,
            managerPackage = manager?.packageName,
            managerLabel = manager?.label,
            selfTest = selfTest,
            binderAlive = binderAlive,
        )
    }

    private fun hasPermission(): Boolean = safePing() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED

    private fun safePing(): Boolean = try {
        Shizuku.pingBinder()
    } catch (_: Throwable) {
        false
    }

    private fun safeShizukuVersion(): Int? = try {
        if (safePing()) Shizuku.getVersion() else null
    } catch (_: Throwable) {
        null
    }

    private fun versionCode(): Int {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            // PackageInfo.getLongVersionCode: API 28+
            info.longVersionCode.toInt()
        } else {
            @Suppress("DEPRECATION")
            info.versionCode
        }
    }

    private data class IdParse(val uid: Int, val context: String?)

    private fun parseIdOutput(raw: String): IdParse {
        // Typical: uid=2000(shell) gid=2000(shell) … context=u:r:shell:s0
        val uid = Regex("""uid=(\d+)""").find(raw)?.groupValues?.get(1)?.toIntOrNull() ?: -1
        val ctx = Regex("""context=([^\s]+)""").find(raw)?.groupValues?.get(1)
        return IdParse(uid, ctx)
    }

    companion object {
        /** ~931 GiB — high enough that trim-caches clears as much as the ROM allows. */
        private const val TRIM_ALL_DESIRED_BYTES = "999999999999"
    }
}
