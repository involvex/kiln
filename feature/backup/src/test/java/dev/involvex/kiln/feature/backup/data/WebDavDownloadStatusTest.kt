package dev.involvex.kiln.feature.backup.data

import dev.involvex.kiln.core.common.Result
import java.io.File
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class WebDavDownloadStatusTest {
    @TempDir
    lateinit var temp: File

    @Test
    fun success_keepsDownloadedFile() {
        val target = File(temp, "archive.kilnbackup").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val interpreted = WebDavDownloadStatus.interpret(Result.success(target), target)
        assertTrue(interpreted is Result.Success)
        assertEquals(target, (interpreted as Result.Success).value)
        assertTrue(target.isFile)
        assertEquals(3, target.length())
    }

    @Test
    fun unauthorized_deletesPartialFile() {
        val target = File(temp, "partial.kilnbackup").apply { writeBytes(byteArrayOf(9)) }
        val interpreted = WebDavDownloadStatus.interpret(Result.Failure("HTTP 401"), target)
        assertTrue(interpreted is Result.Failure)
        assertEquals("webdav_unauthorized", (interpreted as Result.Failure).message)
        assertFalse(target.exists())
    }

    @Test
    fun notFound_mapsKey() {
        val mapped = WebDavDownloadStatus.remapFailure(Result.Failure("HTTP 404"))
        assertEquals("webdav_not_found", mapped.message)
    }

    @Test
    fun otherHttp_mapsPrefixedCode() {
        val mapped = WebDavDownloadStatus.remapFailure(Result.Failure("HTTP 503"))
        assertEquals("webdav_http_503", mapped.message)
    }

    @Test
    fun networkError_passthrough() {
        val mapped = WebDavDownloadStatus.remapFailure(Result.Failure("network_error"))
        assertEquals("network_error", mapped.message)
    }
}
