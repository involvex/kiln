package dev.involvex.kiln.core.model

import dev.involvex.kiln.core.common.Result
import kotlinx.coroutines.flow.Flow

/** Active privilege tier. UI never asks “is Shizuku installed?” — it reads [PrivilegeStatus.capabilities]. */
enum class PrivilegeTier {
    NONE,
    SHIZUKU,
    ROOT,
}

/**
 * Capabilities exposed by the active [PrivilegedExecutor].
 * Features gate actions on these flags, not on package detection.
 */
enum class PrivilegeCapability {
    SILENT_INSTALL,
    SILENT_UNINSTALL,
    CLEAR_CACHE,
    RUN_SHELL_DIAGNOSTIC,
    ACCESS_ANDROID_DATA,

    /** `am force-stop` — shell/root; also accepted when [ACCESS_ANDROID_DATA] is present (backup). */
    FORCE_STOP,
    DEBLOAT,
    MANAGE_APP_OPS,
    FULL_BACKUP,
}

/** Shizuku setup assistant phases A→D (PLAN §4.9). */
enum class ShizukuSetupPhase {
    NOT_INSTALLED,
    NOT_RUNNING,
    NO_PERMISSION,
    READY,
}

/** Availability shown in the setup self-test matrix. */
enum class CapabilityAvailability {
    AVAILABLE,
    RESTRICTED,
    UNAVAILABLE,
}

data class SelfTestReport(
    val uid: Int,
    val selinuxContext: String?,
    val androidApi: Int,
    val shizukuApiVersion: Int?,
    val managerPackage: String?,
    val managerVersionName: String?,
    val rawOutput: String,
    val matrix: Map<PrivilegeCapability, CapabilityAvailability>,
)

data class PrivilegeStatus(
    val phase: ShizukuSetupPhase,
    val tier: PrivilegeTier,
    val capabilities: Set<PrivilegeCapability>,
    val managerPackage: String?,
    val managerLabel: String?,
    val selfTest: SelfTestReport?,
    val binderAlive: Boolean,
)

/**
 * Sole entry point for privileged work. Implementations live in `:core:privilege`.
 * Features must never call Shizuku / `su` directly.
 */
@Suppress("TooManyFunctions") // Grows with privilege-gated milestones (install, cache, debloat, appops).
interface PrivilegedExecutor {
    fun observeStatus(): Flow<PrivilegeStatus>

    fun currentStatus(): PrivilegeStatus

    suspend fun refresh()

    /** Request Shizuku API permission (no-op for [PrivilegeTier.NONE]). */
    fun requestPermission(requestCode: Int)

    suspend fun runSelfTest(): Result<SelfTestReport>

    /**
     * Silent install via allowlisted `pm install -r` when [PrivilegeCapability.SILENT_INSTALL] is present.
     * When [allowDowngrade] is true, uses `pm install -r -d` (rollback to a lower versionCode).
     * [targetUserId] is the Android user for `--user` (default 0 / current-user callers).
     */
    suspend fun installApk(apkAbsolutePath: String, allowDowngrade: Boolean = false, targetUserId: Int = 0): Result<Unit>

    /**
     * Silent multi-APK install via allowlisted `pm install-multiple -r` (split bundles).
     * Paths are base-first; every path is validated before argv is built.
     */
    suspend fun installApks(apkAbsolutePaths: List<String>, allowDowngrade: Boolean = false, targetUserId: Int = 0): Result<Unit>

    /**
     * Silent uninstall when [PrivilegeCapability.SILENT_UNINSTALL] is present.
     * [targetUserId] selects `--user` (M55 best-effort dual-user).
     */
    suspend fun uninstall(packageName: String, keepData: Boolean, targetUserId: Int = 0): Result<Unit>

    /**
     * Clear cache for [packageName], or trim all caches when null.
     * Requires [PrivilegeCapability.CLEAR_CACHE].
     */
    suspend fun clearCache(packageName: String?): Result<Long>

    /**
     * `pm disable-user --user N` — reversible (M57; default user 0).
     * Requires [PrivilegeCapability.DEBLOAT].
     */
    suspend fun disableUserPackage(packageName: String, targetUserId: Int = 0): Result<Unit>

    /**
     * `pm enable --user N` (M57; default user 0). Requires [PrivilegeCapability.DEBLOAT].
     */
    suspend fun enablePackage(packageName: String, targetUserId: Int = 0): Result<Unit>

    /**
     * `pm enable --user N package/class` for one component (M56; default user 0).
     * Requires [PrivilegeCapability.DEBLOAT]. Caller must enforce denylist.
     */
    suspend fun enableComponent(packageName: String, className: String, targetUserId: Int = 0): Result<Unit>

    /**
     * `pm disable --user N package/class` for one component (M56; default user 0).
     * Requires [PrivilegeCapability.DEBLOAT]. Caller must enforce denylist.
     */
    suspend fun disableComponent(packageName: String, className: String, targetUserId: Int = 0): Result<Unit>

    /**
     * `pm list users` — read-only census (M53). Requires [PrivilegeCapability.RUN_SHELL_DIAGNOSTIC].
     */
    suspend fun listAndroidUsers(): Result<List<AndroidUserInfo>>

    /**
     * `pm install-existing --user N` after user uninstall. Requires [PrivilegeCapability.DEBLOAT].
     * [targetUserId] defaults to 0 (M55 may pass a census id).
     */
    suspend fun installExistingPackage(packageName: String, targetUserId: Int = 0): Result<Unit>

    /**
     * `pm suspend --user N` — app stays installed; reversible (M56; default user 0).
     * Requires [PrivilegeCapability.DEBLOAT].
     */
    suspend fun suspendPackage(packageName: String, targetUserId: Int = 0): Result<Unit>

    /**
     * `pm unsuspend --user N` (M56; default user 0). Requires [PrivilegeCapability.DEBLOAT].
     */
    suspend fun unsuspendPackage(packageName: String, targetUserId: Int = 0): Result<Unit>

    /**
     * Revoke a runtime permission via allowlisted `pm revoke`.
     * Requires [PrivilegeCapability.MANAGE_APP_OPS].
     */
    suspend fun revokeRuntimePermission(packageName: String, permission: String): Result<Unit>

    /**
     * Grant a runtime permission via allowlisted `pm grant`.
     * Requires [PrivilegeCapability.FULL_BACKUP] (ROOT backup restore).
     */
    suspend fun grantRuntimePermission(packageName: String, permission: String): Result<Unit>

    /**
     * Set an AppOp via allowlisted `appops set` (fixed op + mode allowlists).
     * Requires [PrivilegeCapability.MANAGE_APP_OPS].
     */
    suspend fun setAppOp(packageName: String, op: String, mode: String): Result<Unit>

    /**
     * Read an AppOp via allowlisted `appops get` (fixed op allowlist).
     * Requires [PrivilegeCapability.MANAGE_APP_OPS]. Returns raw stdout on success.
     */
    suspend fun getAppOp(packageName: String, op: String): Result<String>

    /**
     * `dumpsys deviceidle whitelist` with action `+` / `-` / `=` and a package name.
     * Requires [PrivilegeCapability.MANAGE_APP_OPS]. Returns raw stdout on success.
     */
    suspend fun deviceIdleWhitelist(action: String, packageName: String): Result<String>

    /**
     * List immediate child names under a fixed Android shared root (`data` / `obb`).
     * Requires [PrivilegeCapability.ACCESS_ANDROID_DATA].
     */
    suspend fun listAndroidSharedPackageDirs(root: AndroidSharedRoot): Result<List<String>>

    /**
     * Measure disk usage of `root/<packageName>` via allowlisted `du -s`.
     * Requires [PrivilegeCapability.ACCESS_ANDROID_DATA].
     */
    suspend fun measureAndroidSharedPackageDir(root: AndroidSharedRoot, packageName: String): Result<Long>

    /**
     * Delete `root/<packageName>` via allowlisted `rm -rf` (validated path only).
     * Requires [PrivilegeCapability.ACCESS_ANDROID_DATA].
     */
    suspend fun deleteAndroidSharedPackageDir(root: AndroidSharedRoot, packageName: String): Result<Unit>

    /**
     * Tar `root/<packageName>` into [destTarAbsolutePath] (Kiln external-cache staging only).
     * Requires [PrivilegeCapability.ACCESS_ANDROID_DATA]. Missing package dir → success with empty skip.
     */
    suspend fun archiveAndroidSharedPackageDir(root: AndroidSharedRoot, packageName: String, destTarAbsolutePath: String): Result<Boolean>

    /**
     * Extract tar into `root/` (creates/replaces `packageName` entry). Requires [PrivilegeCapability.ACCESS_ANDROID_DATA].
     */
    suspend fun restoreAndroidSharedPackageDir(root: AndroidSharedRoot, packageName: String, srcTarAbsolutePath: String): Result<Unit>

    /**
     * Tar `/data/data/<packageName>` into [destTarAbsolutePath] (Kiln external-cache staging only).
     * Requires [PrivilegeCapability.FULL_BACKUP]. Missing dir → success with empty skip.
     */
    suspend fun archiveAppDataDir(packageName: String, destTarAbsolutePath: String): Result<Boolean>

    /**
     * Extract app-data tar into `/data/data`, then `restorecon -R`. Requires [PrivilegeCapability.FULL_BACKUP].
     */
    suspend fun restoreAppDataDir(packageName: String, srcTarAbsolutePath: String): Result<Unit>

    /**
     * Tar `/data/user_de/0/<packageName>` into [destTarAbsolutePath] (Kiln external-cache staging only).
     * Requires [PrivilegeCapability.FULL_BACKUP]. Missing dir → success with empty skip.
     * User 0 only — never accepts a user id argument.
     */
    suspend fun archiveAppDeDataDir(packageName: String, destTarAbsolutePath: String): Result<Boolean>

    /**
     * Extract DE app-data tar into `/data/user_de/0`, then `restorecon -R`.
     * Requires [PrivilegeCapability.FULL_BACKUP].
     */
    suspend fun restoreAppDeDataDir(packageName: String, srcTarAbsolutePath: String): Result<Unit>

    /**
     * Magisk / libsu root opt-in (default off). Observing updates [PrivilegeStatus] after [setRootOptIn].
     */
    fun observeRootOptIn(): Flow<Boolean>

    /** Enable/disable Magisk root path. Enabling may prompt Magisk for grant. */
    suspend fun setRootOptIn(enabled: Boolean)

    /**
     * `am force-stop <package>` — best-effort before data restore / process widget.
     * Requires [PrivilegeCapability.FORCE_STOP] or [PrivilegeCapability.ACCESS_ANDROID_DATA].
     */
    suspend fun forceStopPackage(packageName: String): Result<Unit>

    /**
     * Snapshot of top processes by PSS (+ optional coarse CPU%).
     * Requires [PrivilegeCapability.RUN_SHELL_DIAGNOSTIC].
     */
    suspend fun listProcessStats(limit: Int = 6): Result<List<ProcessStat>>

    /**
     * Compact `dumpsys battery` snapshot (M60). Requires [PrivilegeCapability.RUN_SHELL_DIAGNOSTIC].
     */
    suspend fun readBatteryDump(): Result<BatterySnapshot>

    /**
     * Compact `dumpsys netstats` snapshot with UID labels (M60).
     * Requires [PrivilegeCapability.RUN_SHELL_DIAGNOSTIC]. Never includes SSID / subscriberId.
     */
    suspend fun readNetstatsDump(): Result<NetstatsSnapshot>

    /**
     * Compact `top -n 1` snapshot (M60). Requires [PrivilegeCapability.RUN_SHELL_DIAGNOSTIC].
     */
    suspend fun readTopDump(): Result<TopSnapshot>

    /**
     * Compact `dumpsys cpuinfo` snapshot (M64). Requires [PrivilegeCapability.RUN_SHELL_DIAGNOSTIC].
     */
    suspend fun readCpuinfoDump(): Result<CpuinfoSnapshot>

    /**
     * Compact `dumpsys thermalservice` snapshot (M64). Requires [PrivilegeCapability.RUN_SHELL_DIAGNOSTIC].
     */
    suspend fun readThermalDump(): Result<ThermalSnapshot>
}
