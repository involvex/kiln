package dev.involvex.kiln.core.common

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * AES-GCM wrapper for Kiln backup archives (password + PBKDF2-HMAC-SHA256).
 * Pure JVM — unit-tested. Outer layout: magic + version + iterations + salt + iv + ciphertext+tag.
 *
 * Prefer [encryptStream] / [decryptStream] / [encryptFile] / [decryptFile] for large archives
 * so the plaintext is never fully buffered in heap.
 */
object BackupCrypto {
    const val MAGIC = "KILNBK01"
    private const val VERSION: Byte = 1
    private const val SALT_LEN = 16
    private const val IV_LEN = 12
    private const val KEY_LEN_BITS = 256
    private const val TAG_LEN_BITS = 128
    private const val ITERATIONS_FIELD_BYTES = 4
    private const val MIN_ITERATIONS = 10_000
    private const val MAX_ITERATIONS = 2_000_000
    private const val STREAM_BUFFER_SIZE = 64 * 1024
    const val DEFAULT_ITERATIONS = 120_000

    fun looksEncrypted(header: ByteArray): Boolean {
        if (header.size < MAGIC.length) return false
        return header.copyOfRange(0, MAGIC.length).toString(Charsets.US_ASCII) == MAGIC
    }

    fun encrypt(plaintext: ByteArray, password: CharArray, iterations: Int = DEFAULT_ITERATIONS): ByteArray {
        val out = ByteArrayOutputStream(plaintext.size + HEADER_OVERHEAD)
        encryptStream(ByteArrayInputStream(plaintext), out, password, iterations)
        return out.toByteArray()
    }

    fun decrypt(blob: ByteArray, password: CharArray): ByteArray {
        val out = ByteArrayOutputStream(blob.size)
        decryptStream(ByteArrayInputStream(blob), out, password)
        return out.toByteArray()
    }

    fun encryptStream(input: InputStream, output: OutputStream, password: CharArray, iterations: Int = DEFAULT_ITERATIONS) {
        require(password.isNotEmpty()) { "password_required" }
        require(iterations in MIN_ITERATIONS..MAX_ITERATIONS) { "invalid_iterations" }
        val salt = ByteArray(SALT_LEN).also { SecureRandom().nextBytes(it) }
        val iv = ByteArray(IV_LEN).also { SecureRandom().nextBytes(it) }
        val key = deriveKey(password, salt, iterations)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_LEN_BITS, iv))
        output.write(MAGIC.toByteArray(Charsets.US_ASCII))
        output.write(byteArrayOf(VERSION))
        output.write(ByteBuffer.allocate(ITERATIONS_FIELD_BYTES).putInt(iterations).array())
        output.write(salt)
        output.write(iv)
        pipeThroughCipher(input, output, cipher)
    }

    fun decryptStream(input: InputStream, output: OutputStream, password: CharArray) {
        require(password.isNotEmpty()) { "password_required" }
        val header = readBackupDecryptHeader(input)
        val key = deriveKey(password, header.salt, header.iterations)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_LEN_BITS, header.iv))
        pipeThroughCipher(input, output, cipher, mapAeadBadTag = true)
    }

    fun encryptFile(input: File, output: File, password: CharArray, iterations: Int = DEFAULT_ITERATIONS) {
        input.inputStream().use { inn ->
            output.outputStream().use { out ->
                encryptStream(inn, out, password, iterations)
            }
        }
    }

    fun decryptFile(input: File, output: File, password: CharArray) {
        input.inputStream().use { inn ->
            output.outputStream().use { out ->
                decryptStream(inn, out, password)
            }
        }
    }

    private fun pipeThroughCipher(input: InputStream, output: OutputStream, cipher: Cipher, mapAeadBadTag: Boolean = false) {
        try {
            val inBuf = ByteArray(STREAM_BUFFER_SIZE)
            while (true) {
                val read = input.read(inBuf)
                if (read < 0) break
                // getOutputSize accounts for GCM tag/buffering; fixed outBuf caused ShortBufferException.
                val outBuf = ByteArray(cipher.getOutputSize(read))
                val produced = cipher.update(inBuf, 0, read, outBuf, 0)
                if (produced > 0) {
                    output.write(outBuf, 0, produced)
                }
            }
            val finalBuf = ByteArray(cipher.getOutputSize(0))
            val finalLen = cipher.doFinal(finalBuf, 0)
            if (finalLen > 0) {
                output.write(finalBuf, 0, finalLen)
            }
        } catch (e: AEADBadTagException) {
            if (mapAeadBadTag) {
                throw IllegalArgumentException("decrypt_failed", e)
            }
            throw e
        }
    }

    private fun deriveKey(password: CharArray, salt: ByteArray, iterations: Int): SecretKeySpec {
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val spec = PBEKeySpec(password, salt, iterations, KEY_LEN_BITS)
        val encoded = factory.generateSecret(spec).encoded
        return SecretKeySpec(encoded, "AES")
    }

    private const val HEADER_OVERHEAD =
        8 + 1 + ITERATIONS_FIELD_BYTES + SALT_LEN + IV_LEN + TAG_LEN_BITS / 8
}

private fun readInputFully(input: InputStream, dest: ByteArray) {
    var offset = 0
    while (offset < dest.size) {
        val read = input.read(dest, offset, dest.size - offset)
        if (read < 0) throw IllegalArgumentException("not_encrypted")
        offset += read
    }
}

private data class BackupDecryptHeader(val iterations: Int, val salt: ByteArray, val iv: ByteArray)

private fun readBackupDecryptHeader(input: InputStream): BackupDecryptHeader {
    val magicBytes = ByteArray(BackupCrypto.MAGIC.length)
    readInputFully(input, magicBytes)
    if (magicBytes.toString(Charsets.US_ASCII) != BackupCrypto.MAGIC) {
        throw IllegalArgumentException("not_encrypted")
    }
    val version = input.read()
    if (version < 0) throw IllegalArgumentException("not_encrypted")
    require(version.toByte() == VERSION_BYTE) { "unsupported_crypto_version" }
    val iterationsBytes = ByteArray(ITERATIONS_FIELD_BYTES)
    readInputFully(input, iterationsBytes)
    val iterations = ByteBuffer.wrap(iterationsBytes).int
    require(iterations in MIN_ITERATIONS..MAX_ITERATIONS) { "invalid_iterations" }
    val salt = ByteArray(SALT_LEN)
    readInputFully(input, salt)
    val iv = ByteArray(IV_LEN)
    readInputFully(input, iv)
    return BackupDecryptHeader(iterations, salt, iv)
}

private const val VERSION_BYTE: Byte = 1
private const val SALT_LEN = 16
private const val IV_LEN = 12
private const val ITERATIONS_FIELD_BYTES = 4
private const val MIN_ITERATIONS = 10_000
private const val MAX_ITERATIONS = 2_000_000
