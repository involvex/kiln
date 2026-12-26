package dev.involvex.kiln.feature.backup.archive

import dev.involvex.kiln.core.common.BackupCrypto
import dev.involvex.kiln.core.common.Result
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException

/**
 * File-backed restore prep: peek the archive header, decrypt to [plainDest] when needed,
 * and never buffer the full plaintext in heap.
 */
object BackupRestoreArchive {
    const val PEEK_HEADER_BYTES = 16

    fun looksEncrypted(archive: File): Boolean {
        if (!archive.isFile) return false
        return archive.inputStream().use { stream ->
            val buf = ByteArray(PEEK_HEADER_BYTES)
            val n = stream.read(buf)
            if (n <= 0) {
                false
            } else {
                BackupCrypto.looksEncrypted(if (n == buf.size) buf else buf.copyOf(n))
            }
        }
    }

    /**
     * Returns a plain zip [File] ready for [BackupArchiveReader.extract].
     * Encrypted archives are decrypted into [plainDest]; callers own that file.
     */
    fun openPlainZip(archive: File, plainDest: File, password: CharArray?): Result<File> {
        if (!archive.isFile) {
            return Result.failure("could_not_open_input")
        }
        if (!looksEncrypted(archive)) {
            return Result.success(archive)
        }
        if (password == null || password.isEmpty()) {
            return Result.failure("password_required")
        }
        return try {
            BackupCrypto.decryptFile(archive, plainDest, password)
            Result.success(plainDest)
        } catch (e: GeneralSecurityException) {
            plainDest.delete()
            Result.failure("decrypt_failed", e)
        } catch (e: IllegalArgumentException) {
            plainDest.delete()
            Result.failure("decrypt_failed", e)
        } catch (e: IOException) {
            plainDest.delete()
            Result.failure("decrypt_failed", e)
        }
    }
}
