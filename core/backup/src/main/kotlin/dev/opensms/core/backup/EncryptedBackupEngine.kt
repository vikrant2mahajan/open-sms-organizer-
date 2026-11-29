package dev.opensms.core.backup

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Produces and verifies `.opensms.enc` encrypted archives using
 * PBKDF2WithHmacSHA256 (210,000 iterations) + AES-256-GCM authenticated encryption.
 * Wire layout: [4B magic "OSMS"][1B version=1][16B salt][12B IV][ciphertext + 16B GCM tag].
 */
class EncryptedBackupEngine(
    private val kdfIterations: Int = DEFAULT_KDF_ITERATIONS,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val secureRandom = SecureRandom()

    fun exportEncrypted(archive: BackupArchive, passphrase: CharArray): ByteArray {
        require(passphrase.isNotEmpty()) { "Backup passphrase cannot be empty" }
        val plaintext = json.encodeToString(archive).toByteArray(Charsets.UTF_8)
        val salt = ByteArray(SALT_BYTES).also { secureRandom.nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { secureRandom.nextBytes(it) }
        val key = deriveKey(passphrase, salt)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD(HEADER_AAD)
        val ciphertext = cipher.doFinal(plaintext)

        val out = ByteArrayOutputStream(MAGIC.size + 1 + salt.size + iv.size + ciphertext.size)
        DataOutputStream(out).use { dos ->
            dos.write(MAGIC)
            dos.writeByte(FORMAT_VERSION)
            dos.write(salt)
            dos.write(iv)
            dos.write(ciphertext)
        }
        return out.toByteArray()
    }

    fun importEncrypted(encryptedBytes: ByteArray, passphrase: CharArray): BackupArchive {
        require(passphrase.isNotEmpty()) { "Backup passphrase cannot be empty" }
        val dis = DataInputStream(ByteArrayInputStream(encryptedBytes))
        val magic = ByteArray(MAGIC.size)
        dis.readFully(magic)
        require(magic.contentEquals(MAGIC)) { "Invalid Open SMS backup header" }

        val version = dis.readByte().toInt()
        require(version == FORMAT_VERSION) { "Unsupported backup version: $version" }

        val salt = ByteArray(SALT_BYTES).also { dis.readFully(it) }
        val iv = ByteArray(IV_BYTES).also { dis.readFully(it) }
        val ciphertext = dis.readAllBytes()

        val key = deriveKey(passphrase, salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD(HEADER_AAD)
        val plaintext = cipher.doFinal(ciphertext)
        return json.decodeFromString<BackupArchive>(plaintext.toString(Charsets.UTF_8))
    }

    fun exportPlainJson(archive: BackupArchive): String = json.encodeToString(archive)

    fun importPlainJson(rawJson: String): BackupArchive = json.decodeFromString(rawJson)

    private fun deriveKey(passphrase: CharArray, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(passphrase, salt, kdfIterations, KEY_BITS)
        return try {
            val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            SecretKeySpec(factory.generateSecret(spec).encoded, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    companion object {
        private val MAGIC = byteArrayOf('O'.code.toByte(), 'S'.code.toByte(), 'M'.code.toByte(), 'S'.code.toByte())
        private val HEADER_AAD = "opensms-backup-v1".toByteArray(Charsets.UTF_8)
        private const val FORMAT_VERSION = 1
        private const val SALT_BYTES = 16
        private const val IV_BYTES = 12
        private const val KEY_BITS = 256
        private const val GCM_TAG_BITS = 128
        const val DEFAULT_KDF_ITERATIONS = 210_000
    }
}
