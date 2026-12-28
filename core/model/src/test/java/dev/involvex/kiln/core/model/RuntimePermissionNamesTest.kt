package dev.involvex.kiln.core.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RuntimePermissionNamesTest {
    @Test
    fun isSafe_accepts_dotted_permission() {
        assertTrue(RuntimePermissionNames.isSafe("android.permission.CAMERA"))
        assertFalse(RuntimePermissionNames.isSafe("CAMERA;rm"))
        assertFalse(RuntimePermissionNames.isSafe("short"))
    }

    @Test
    fun sanitize_drops_unsafe_and_duplicates() {
        val sanitized = RuntimePermissionNames.sanitize(
            listOf(
                " android.permission.CAMERA ",
                "android.permission.CAMERA",
                "CAMERA;rm",
                "android.permission.RECORD_AUDIO",
            ),
        )
        assertEquals(
            listOf("android.permission.CAMERA", "android.permission.RECORD_AUDIO"),
            sanitized,
        )
    }
}
