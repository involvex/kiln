package dev.involvex.kiln.feature.installer.rollback

import android.content.Context
import dev.involvex.kiln.core.model.BackgroundUpdatePreferences
import dev.involvex.kiln.core.model.BackgroundUpdatePrefs
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.io.File
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class FileApkRollbackCacheClearTest {
    @TempDir
    lateinit var temp: File

    @Test
    fun totalBytes_and_clearAll() = runTest {
        val filesDir = File(temp, "files").apply { mkdirs() }
        val context = mockk<Context>()
        every { context.filesDir } returns filesDir
        val prefs = mockk<BackgroundUpdatePreferences>()
        every { prefs.observe() } returns flowOf(BackgroundUpdatePrefs())
        coEvery { prefs.current() } returns BackgroundUpdatePrefs()

        val cache = FileApkRollbackCache(context, prefs)
        val pkgDir = File(filesDir, "apk_rollback/com.example.app").apply { mkdirs() }
        val apk = File(pkgDir, "10.apk").apply { writeText("abcdefghij") }
        File(pkgDir, "10.meta").writeText("1.0|10|1|10")

        assertEquals(10L, cache.totalBytes())
        val freed = cache.clearAll()
        assertTrue(freed >= 10L)
        assertEquals(0L, cache.totalBytes())
        assertFalse(apk.exists())
        assertTrue(File(filesDir, "apk_rollback").isDirectory)
    }
}
