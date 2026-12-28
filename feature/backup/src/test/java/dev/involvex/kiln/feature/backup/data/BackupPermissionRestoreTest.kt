package dev.involvex.kiln.feature.backup.data

import dev.involvex.kiln.core.common.Result
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class BackupPermissionRestoreTest {
    @Test
    fun grantRecorded_applies_only_recorded_safe_grants() = runTest {
        val granted = mutableListOf<String>()
        val report = BackupPermissionRestore.grantRecorded(
            packageName = "com.example.app",
            recorded = listOf(
                "android.permission.CAMERA",
                "CAMERA;rm",
                "android.permission.RECORD_AUDIO",
            ),
        ) { _, permission ->
            granted += permission
            Result.success(Unit)
        }
        assertEquals(listOf("android.permission.CAMERA", "android.permission.RECORD_AUDIO"), granted)
        assertEquals(2, report.attempted)
        assertEquals(2, report.granted)
        assertEquals(emptyList<String>(), report.failed)
    }

    @Test
    fun grantRecorded_continues_after_per_permission_failure() = runTest {
        val granted = mutableListOf<String>()
        val report = BackupPermissionRestore.grantRecorded(
            packageName = "com.example.app",
            recorded = listOf(
                "android.permission.CAMERA",
                "android.permission.RECORD_AUDIO",
            ),
        ) { _, permission ->
            if (permission == "android.permission.CAMERA") {
                Result.failure("ERR:denied")
            } else {
                granted += permission
                Result.success(Unit)
            }
        }
        assertEquals(listOf("android.permission.RECORD_AUDIO"), granted)
        assertEquals(2, report.attempted)
        assertEquals(1, report.granted)
        assertEquals(listOf("android.permission.CAMERA"), report.failed)
    }
}
