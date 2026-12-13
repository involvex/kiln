package dev.involvex.kiln.feature.installer.session

import android.content.Context
import io.mockk.every
import io.mockk.mockk
import java.io.File
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class InstallDownloadCacheCleanupTest {
    @TempDir
    lateinit var temp: File

    @Test
    fun deletes_file_under_apk_downloads() {
        val cache = File(temp, "cache").apply { mkdirs() }
        val downloads = File(cache, "apk_downloads").apply { mkdirs() }
        val apk = File(downloads, "job.apk").apply { writeText("apk") }
        val context = mockk<Context>()
        every { context.cacheDir } returns cache

        InstallStatusReceiver.deleteDownloadCachePath(context, apk.absolutePath)

        assertFalse(apk.exists())
    }

    @Test
    fun deletes_split_job_directory_under_apk_downloads() {
        val cache = File(temp, "cache").apply { mkdirs() }
        val downloads = File(cache, "apk_downloads").apply { mkdirs() }
        val jobDir = File(downloads, "job-id").apply { mkdirs() }
        val base = File(jobDir, "base.apk").apply { writeText("base") }
        val context = mockk<Context>()
        every { context.cacheDir } returns cache

        InstallStatusReceiver.deleteDownloadCachePath(context, base.absolutePath)

        assertFalse(base.exists())
        assertFalse(jobDir.exists())
    }

    @Test
    fun leaves_paths_outside_apk_downloads() {
        val cache = File(temp, "cache").apply { mkdirs() }
        File(cache, "apk_downloads").mkdirs()
        val other = File(temp, "user-picked.apk").apply { writeText("keep") }
        val context = mockk<Context>()
        every { context.cacheDir } returns cache

        InstallStatusReceiver.deleteDownloadCachePath(context, other.absolutePath)

        assertTrue(other.exists())
    }
}
