package dev.involvex.kiln.feature.backup.data

import dev.involvex.kiln.core.common.Result
import dev.involvex.kiln.core.model.RuntimePermissionNames

data class RuntimePermissionRestoreReport(val attempted: Int, val granted: Int, val failed: List<String>)

/**
 * Re-applies only the runtime grants recorded in a backup snapshot.
 * Per-permission failures do not abort the rest of the restore.
 */
object BackupPermissionRestore {
    suspend fun grantRecorded(
        packageName: String,
        recorded: List<String>,
        grant: suspend (packageName: String, permission: String) -> Result<Unit>,
    ): RuntimePermissionRestoreReport {
        val names = RuntimePermissionNames.sanitize(recorded)
        val failed = ArrayList<String>()
        var granted = 0
        for (permission in names) {
            when (grant(packageName, permission)) {
                is Result.Success -> granted++
                is Result.Failure -> failed += permission
            }
        }
        return RuntimePermissionRestoreReport(
            attempted = names.size,
            granted = granted,
            failed = failed,
        )
    }
}
