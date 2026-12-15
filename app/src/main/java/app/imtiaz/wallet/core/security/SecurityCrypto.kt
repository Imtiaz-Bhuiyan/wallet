package app.imtiaz.wallet.core.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Cryptographic utilities:
 * - PBKDF2WithHmacSHA256 salted PIN hashing (never stores plaintext PINs or passwords)
 * - AES-256-GCM authenticated encryption + PBKDF2WithHmacSHA256 for password-protected backups
 * - Android Keystore AES-256-GCM wrapper for sensitive local metadata
 * - SHA-256 checksum computation for backup & APK update verification
 */
object WalletCrypto {
    private const val PIN_ITERATIONS = 65_536
    private const val BACKUP_ITERATIONS = 120_000
    private const val KEY_BITS = 256
    private const val GCM_TAG_BITS = 128
    private const val GCM_IV_BYTES = 12
    private const val SALT_BYTES = 16
    private const val MAGIC_HEADER = "WLTENC02"
    private const val KEYSTORE_ALIAS = "wallet_local_master_key"

    private val random = SecureRandom()

    fun hashPin(pin: String): Pair<String, String> {
        val salt = ByteArray(SALT_BYTES).also { random.nextBytes(it) }
        val hash = pbkdf2(pin.toCharArray(), salt, PIN_ITERATIONS, KEY_BITS)
        return Base64.getEncoder().encodeToString(hash) to Base64.getEncoder().encodeToString(salt)
    }

    fun verifyPin(pin: String, storedHashB64: String, storedSaltB64: String): Boolean {
        if (storedHashB64.isBlank() || storedSaltB64.isBlank()) return false
        return try {
            val salt = Base64.getDecoder().decode(storedSaltB64)
            val expected = Base64.getDecoder().decode(storedHashB64)
            val actual = pbkdf2(pin.toCharArray(), salt, PIN_ITERATIONS, KEY_BITS)
            MessageDigest.isEqual(expected, actual)
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Encrypts UTF-8 payload using PBKDF2WithHmacSHA256 + AES-256-GCM.
     * Binary layout: MAGIC(8) || SALT(16) || IV(12) || CIPHERTEXT+GCM_TAG
     */
    fun encryptBackup(plainBytes: ByteArray, password: String): ByteArray {
        require(password.isNotEmpty()) { "Encryption password must not be empty" }
        val salt = ByteArray(SALT_BYTES).also { random.nextBytes(it) }
        val iv = ByteArray(GCM_IV_BYTES).also { random.nextBytes(it) }
        val keyBytes = pbkdf2(password.toCharArray(), salt, BACKUP_ITERATIONS, KEY_BITS)
        val secretKey = SecretKeySpec(keyBytes, "AES")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, iv))
        val header = MAGIC_HEADER.toByteArray(Charsets.US_ASCII)
        cipher.updateAAD(header)
        val cipherText = cipher.doFinal(plainBytes)

        return ByteArray(header.size + salt.size + iv.size + cipherText.size).apply {
            var pos = 0
            header.copyInto(this, pos); pos += header.size
            salt.copyInto(this, pos); pos += salt.size
            iv.copyInto(this, pos); pos += iv.size
            cipherText.copyInto(this, pos)
        }
    }

    fun isEncryptedBackup(bytes: ByteArray): Boolean {
        val header = MAGIC_HEADER.toByteArray(Charsets.US_ASCII)
        if (bytes.size < header.size + SALT_BYTES + GCM_IV_BYTES + 16) return false
        return bytes.copyOfRange(0, header.size).contentEquals(header)
    }

    fun decryptBackup(encryptedBytes: ByteArray, password: String): ByteArray {
        val header = MAGIC_HEADER.toByteArray(Charsets.US_ASCII)
        require(isEncryptedBackup(encryptedBytes)) { "Invalid encrypted backup format" }
        var pos = header.size
        val salt = encryptedBytes.copyOfRange(pos, pos + SALT_BYTES); pos += SALT_BYTES
        val iv = encryptedBytes.copyOfRange(pos, pos + GCM_IV_BYTES); pos += GCM_IV_BYTES
        val cipherText = encryptedBytes.copyOfRange(pos, encryptedBytes.size)

        val keyBytes = pbkdf2(password.toCharArray(), salt, BACKUP_ITERATIONS, KEY_BITS)
        val secretKey = SecretKeySpec(keyBytes, "AES")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD(header)
        return cipher.doFinal(cipherText)
    }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun getOrCreateKeystoreKey(): SecretKey? = runCatching {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(KEYSTORE_ALIAS, null) as? SecretKey) ?: run {
            val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            val spec = KeyGenParameterSpec.Builder(
                KEYSTORE_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(KEY_BITS)
                .build()
            keyGenerator.init(spec)
            keyGenerator.generateKey()
        }
    }.getOrNull()

    /**
     * Seals a short secret (such as the user's Cloud Sync passphrase) locally using Android Keystore AES-256-GCM.
     * Returns Base64(IV || CIPHERTEXT) so plaintext passphrases are never persisted to disk.
     */
    fun sealWithKeystore(plainText: String): String? = runCatching {
        val key = getOrCreateKeystoreKey() ?: return null
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val ct = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        val out = ByteArray(1 + iv.size + ct.size)
        out[0] = iv.size.toByte()
        iv.copyInto(out, 1)
        ct.copyInto(out, 1 + iv.size)
        Base64.getEncoder().encodeToString(out)
    }.getOrNull()

    fun unsealWithKeystore(sealedB64: String): String? = runCatching {
        if (sealedB64.isBlank()) return null
        val key = getOrCreateKeystoreKey() ?: return null
        val raw = Base64.getDecoder().decode(sealedB64)
        val ivLen = raw[0].toInt() and 0xFF
        val iv = raw.copyOfRange(1, 1 + ivLen)
        val ct = raw.copyOfRange(1 + ivLen, raw.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.doFinal(ct).toString(Charsets.UTF_8)
    }.getOrNull()

    private fun pbkdf2(password: CharArray, salt: ByteArray, iterations: Int, keyBits: Int): ByteArray {
        val spec = PBEKeySpec(password, salt, iterations, keyBits)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}
