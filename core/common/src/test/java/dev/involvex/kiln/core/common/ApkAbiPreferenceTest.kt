package dev.involvex.kiln.core.common

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ApkAbiPreferenceTest {
    private val rustdesk = listOf(
        "rustdesk-1.5.4-x86_64-signed.apk",
        "rustdesk-1.5.4-armv7-signed.apk",
        "rustdesk-1.5.4-universal-signed.apk",
        "rustdesk-1.5.4-aarch64-signed.apk",
    )

    @Test
    fun `maps rustdesk aarch64 to arm64-v8a`() {
        assertEquals("arm64-v8a", ApkAbiPreference.abiFromAssetName("rustdesk-1.5.4-aarch64-signed.apk"))
        assertEquals("armeabi-v7a", ApkAbiPreference.abiFromAssetName("rustdesk-1.5.4-armv7-signed.apk"))
        assertEquals("x86_64", ApkAbiPreference.abiFromAssetName("rustdesk-1.5.4-x86_64-signed.apk"))
        assertNull(ApkAbiPreference.abiFromAssetName("rustdesk-1.5.4-universal-signed.apk"))
    }

    @Test
    fun `arm64 device prefers aarch64 over list order and x86_64`() {
        assertEquals(
            "rustdesk-1.5.4-aarch64-signed.apk",
            ApkAbiPreference.preferName(rustdesk, listOf("arm64-v8a", "armeabi-v7a")),
        )
    }

    @Test
    fun `universal preferred over foreign arch when no device abi`() {
        val names = listOf(
            "rustdesk-1.5.4-x86_64-signed.apk",
            "rustdesk-1.5.4-universal-signed.apk",
        )
        assertEquals(
            "rustdesk-1.5.4-universal-signed.apk",
            ApkAbiPreference.preferName(names, listOf("arm64-v8a")),
        )
    }

    @Test
    fun `x86 token does not match x86_64 name`() {
        assertFalse(ApkAbiPreference.nameMatchesAbi("app-x86_64.apk", "x86"))
        assertTrue(ApkAbiPreference.nameMatchesAbi("app-x86.apk", "x86"))
    }

    @Test
    fun `plain apk without arch looks universal`() {
        assertTrue(ApkAbiPreference.looksUniversal("app.apk"))
        assertTrue(ApkAbiPreference.looksUniversal("app-universal.apk"))
        assertFalse(ApkAbiPreference.looksUniversal("app-aarch64.apk"))
    }
}
