package dev.involvex.kiln.feature.backup.archive

import dev.involvex.kiln.core.common.BackupCrypto
import dev.involvex.kiln.core.common.Result
import java.io.File
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class BackupRestoreArchiveTest {
    @TempDir
    lateinit var temp: File

    @Test
    fun plainArchive_returnsSameFile() {
        val archive = File(temp, "plain.kilnbackup").apply {
            writeBytes("PK\u0003\u0004plain-zip".toByteArray())
        }
        val dest = File(temp, "plain-out.zip")
        val opened = BackupRestoreArchive.openPlainZip(archive, dest, password = null)
        assertTrue(opened is Result.Success)
        assertEquals(archive, (opened as Result.Success).value)
        assertFalse(dest.exists())
    }

    @Test
    fun encryptedArchive_decryptsToDestFile() {
        val plainBytes = ByteArray(256 * 1024) { index -> (index % 173).toByte() }
        val archive = File(temp, "enc.kilnbackup")
        val dest = File(temp, "enc-out.zip")
        val password = charArrayOf('r', 'e', 's', 't', 'o', 'r', 'e', '-', 'k', 'e', 'y')
        val plain = File(temp, "src.bin").apply { writeBytes(plainBytes) }
        BackupCrypto.encryptFile(plain, archive, password)

        val opened = BackupRestoreArchive.openPlainZip(archive, dest, password)
        assertTrue(opened is Result.Success)
        assertEquals(dest, (opened as Result.Success).value)
        assertArrayEquals(plainBytes, dest.readBytes())
    }

    @Test
    fun encryptedArchive_missingPassword_fails() {
        val archive = File(temp, "need-pass.kilnbackup")
        val dest = File(temp, "need-pass-out.zip")
        BackupCrypto.encryptFile(
            File(temp, "need-pass.bin").apply { writeBytes(byteArrayOf(1, 2, 3)) },
            archive,
            "secret".toCharArray(),
        )
        val opened = BackupRestoreArchive.openPlainZip(archive, dest, password = null)
        assertTrue(opened is Result.Failure)
        assertEquals("password_required", (opened as Result.Failure).message)
        assertFalse(dest.exists())
    }

    @Test
    fun encryptedArchive_wrongPassword_deletesPartialDest() {
        val archive = File(temp, "bad-pass.kilnbackup")
        val dest = File(temp, "bad-pass-out.zip")
        BackupCrypto.encryptFile(
            File(temp, "bad-pass.bin").apply { writeBytes(byteArrayOf(4, 5, 6, 7)) },
            archive,
            "right".toCharArray(),
        )
        val opened = BackupRestoreArchive.openPlainZip(archive, dest, "wrong".toCharArray())
        assertTrue(opened is Result.Failure)
        assertEquals("decrypt_failed", (opened as Result.Failure).message)
        assertFalse(dest.exists())
    }

    @Test
    fun missingArchive_failsOpen() {
        val opened = BackupRestoreArchive.openPlainZip(
            File(temp, "missing.kilnbackup"),
            File(temp, "missing-out.zip"),
            password = null,
        )
        assertTrue(opened is Result.Failure)
        assertEquals("could_not_open_input", (opened as Result.Failure).message)
    }
}
