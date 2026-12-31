package dev.involvex.kiln.core.model

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ProtectedPackagesTest {
    @Test
    fun hardBlocked_covers_shizuku_and_system_ui() {
        assertTrue(ProtectedPackages.isHardBlocked("com.android.systemui"))
        assertTrue(ProtectedPackages.isHardBlocked("com.android.settings"))
        assertTrue(ProtectedPackages.isHardBlocked("moe.shizuku.privileged.api"))
        assertTrue(ProtectedPackages.isHardBlocked("af.shizuku.plus.api"))
        assertFalse(ProtectedPackages.isHardBlocked("com.example.harmless"))
    }

    @Test
    fun hardBlocked_covers_m73_platform_providers_and_core_services() {
        // M73: AOSP platform providers / core services mirror debloat-db.json UNSAFE rows.
        assertTrue(ProtectedPackages.isHardBlocked("com.android.providers.contacts"))
        assertTrue(ProtectedPackages.isHardBlocked("com.android.providers.telephony"))
        assertTrue(ProtectedPackages.isHardBlocked("com.android.providers.media.module"))
        assertTrue(ProtectedPackages.isHardBlocked("com.android.providers.media"))
        assertTrue(ProtectedPackages.isHardBlocked("com.android.keychain"))
        assertTrue(ProtectedPackages.isHardBlocked("com.android.bluetooth"))
        assertTrue(ProtectedPackages.isHardBlocked("com.google.android.bluetooth"))
        assertTrue(ProtectedPackages.isHardBlocked("com.android.networkstack"))
        assertTrue(ProtectedPackages.isHardBlocked("com.android.tethering"))
        assertTrue(ProtectedPackages.isHardBlocked("com.android.cellbroadcastservice"))
        assertTrue(ProtectedPackages.isHardBlocked("com.android.cellbroadcastreceiver"))
        assertFalse(ProtectedPackages.isHardBlocked("com.example.harmless"))
    }
}
