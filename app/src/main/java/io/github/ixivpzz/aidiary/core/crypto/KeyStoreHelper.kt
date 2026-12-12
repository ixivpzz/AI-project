package io.github.ixivpzz.aidiary.core.crypto

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import io.github.ixivpzz.aidiary.core.log.SafeLog
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.KeyStoreException
import java.security.ProviderException
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

interface SecretCipher {
    fun encrypt(alias: String, plaintext: ByteArray): ByteArray

    fun decrypt(alias: String, payload: ByteArray): ByteArray

    fun deleteKey(alias: String)
}

interface KeyStoreHelper {
    fun getOrCreateDatabasePassphrase(): ByteArray

    fun storeSecret(alias: String, plaintext: String)

    fun readSecret(alias: String): String?

    fun hasSecret(alias: String): Boolean

    fun deleteSecret(alias: String)

    fun clearAllSecrets()
}

class AndroidKeyStoreCipher : SecretCipher {
    override fun encrypt(alias: String, plaintext: ByteArray): ByteArray {
        val secretKey = getOrCreateSecretKey(alias)
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        val iv = cipher.iv
        require(iv.size == GCM_IV_LENGTH_BYTES) { "Unexpected GCM IV length" }
        val ciphertext = cipher.doFinal(plaintext)
        return iv + ciphertext
    }

    override fun decrypt(alias: String, payload: ByteArray): ByteArray {
        require(payload.size > GCM_IV_LENGTH_BYTES) { "Encrypted payload is too short" }
        val keyStore = loadKeyStore()
        val secretKey = keyStore.getKey(alias, null) as? SecretKey
            ?: throw KeyStoreException("Keystore key not found")
        val iv = payload.copyOfRange(0, GCM_IV_LENGTH_BYTES)
        val ciphertext = payload.copyOfRange(GCM_IV_LENGTH_BYTES, payload.size)
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
        return cipher.doFinal(ciphertext)
    }

    override fun deleteKey(alias: String) {
        val keyStore = loadKeyStore()
        if (keyStore.containsAlias(alias)) {
            keyStore.deleteEntry(alias)
        }
    }

    private fun getOrCreateSecretKey(alias: String): SecretKey {
        val keyStore = loadKeyStore()
        val existing = keyStore.getKey(alias, null) as? SecretKey
        return existing ?: generateSecretKey(alias)
    }

    private fun generateSecretKey(alias: String): SecretKey {
        val keyGenerator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            ANDROID_KEYSTORE_PROVIDER
        )
        val spec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(AES_KEY_SIZE_BITS)
            .setRandomizedEncryptionRequired(true)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    private fun loadKeyStore(): KeyStore = KeyStore.getInstance(ANDROID_KEYSTORE_PROVIDER).apply {
        load(null)
    }

    private companion object {
        const val ANDROID_KEYSTORE_PROVIDER = "AndroidKeyStore"
        const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        const val AES_KEY_SIZE_BITS = 256
        const val GCM_IV_LENGTH_BYTES = 12
        const val GCM_TAG_LENGTH_BITS = 128
    }
}

class AndroidKeyStoreHelper(
    private val preferences: SharedPreferences,
    private val secretCipher: SecretCipher = AndroidKeyStoreCipher(),
    private val secureRandom: SecureRandom = SecureRandom()
) : KeyStoreHelper {
    private val lock = Any()

    constructor(
        context: Context,
        secretCipher: SecretCipher = AndroidKeyStoreCipher(),
        secureRandom: SecureRandom = SecureRandom()
    ) : this(
        preferences = context.applicationContext.getSharedPreferences(
            SECURE_VAULT_PREFS_NAME,
            Context.MODE_PRIVATE
        ),
        secretCipher = secretCipher,
        secureRandom = secureRandom
    )

    override fun getOrCreateDatabasePassphrase(): ByteArray = synchronized(lock) {
        val existingEncoded = preferences.getString(DATABASE_PASSPHRASE_PREF_KEY, null)
        if (!existingEncoded.isNullOrBlank()) {
            decryptDatabasePassphrase(existingEncoded)
        } else {
            createAndStoreDatabasePassphrase()
        }
    }

    override fun storeSecret(alias: String, plaintext: String) {
        require(alias.isNotBlank()) { "Secret alias must not be blank" }
        synchronized(lock) {
            val plaintextBytes = plaintext.toByteArray(Charsets.UTF_8)
            try {
                val encrypted = secretCipher.encrypt(secretKeystoreAlias(alias), plaintextBytes)
                val encoded = Base64.getEncoder().encodeToString(encrypted)
                val persisted = preferences.edit()
                    .putString(secretPrefKey(alias), encoded)
                    .commit()
                check(persisted) { "Failed to persist encrypted secret" }
            } finally {
                plaintextBytes.fill(0)
            }
        }
    }

    override fun readSecret(alias: String): String? {
        if (alias.isBlank()) {
            return null
        }
        return synchronized(lock) {
            val encoded = preferences.getString(secretPrefKey(alias), null)
            if (encoded.isNullOrBlank()) {
                null
            } else {
                decryptToStringOrNull(alias = alias, encodedPayload = encoded)
            }
        }
    }

    override fun hasSecret(alias: String): Boolean = alias.isNotBlank() &&
        synchronized(lock) {
            !preferences.getString(secretPrefKey(alias), null).isNullOrBlank()
        }

    override fun deleteSecret(alias: String) {
        if (alias.isBlank()) {
            return
        }
        synchronized(lock) {
            preferences.edit().remove(secretPrefKey(alias)).commit()
            deleteKeySafely(secretKeystoreAlias(alias))
        }
    }

    override fun clearAllSecrets() {
        synchronized(lock) {
            val secretKeys = preferences.all.keys.filter { it.startsWith(SECRET_PREF_KEY_PREFIX) }
            val editor = preferences.edit()
            secretKeys.forEach { prefKey ->
                val alias = prefKey.removePrefix(SECRET_PREF_KEY_PREFIX)
                editor.remove(prefKey)
                deleteKeySafely(secretKeystoreAlias(alias))
            }
            editor.commit()
        }
    }

    private fun createAndStoreDatabasePassphrase(): ByteArray {
        val passphrase = ByteArray(DATABASE_PASSPHRASE_LENGTH_BYTES)
        secureRandom.nextBytes(passphrase)
        val encrypted = secretCipher.encrypt(DATABASE_PASSPHRASE_KEYSTORE_ALIAS, passphrase)
        val encoded = Base64.getEncoder().encodeToString(encrypted)
        val persisted = preferences.edit()
            .putString(DATABASE_PASSPHRASE_PREF_KEY, encoded)
            .commit()
        check(persisted) { "Failed to persist database passphrase" }
        return passphrase
    }

    private fun decryptDatabasePassphrase(encodedPayload: String): ByteArray {
        var failure: Throwable? = null
        val decrypted = try {
            val payload = Base64.getDecoder().decode(encodedPayload)
            secretCipher.decrypt(DATABASE_PASSPHRASE_KEYSTORE_ALIAS, payload)
        } catch (error: IllegalArgumentException) {
            failure = error
            null
        } catch (error: GeneralSecurityException) {
            failure = error
            null
        } catch (error: IOException) {
            failure = error
            null
        } catch (error: ProviderException) {
            failure = error
            null
        }
        if (decrypted == null) {
            SafeLog.e(TAG, "Failed to decrypt database passphrase", failure)
            throw IllegalStateException("无法解密安全数据库口令", failure)
        }
        check(decrypted.size == DATABASE_PASSPHRASE_LENGTH_BYTES) {
            "Decrypted database passphrase length mismatch"
        }
        return decrypted
    }

    private fun decryptToStringOrNull(alias: String, encodedPayload: String): String? {
        var plaintextBytes: ByteArray? = null
        return try {
            val payload = Base64.getDecoder().decode(encodedPayload)
            plaintextBytes = secretCipher.decrypt(secretKeystoreAlias(alias), payload)
            String(plaintextBytes, Charsets.UTF_8)
        } catch (error: IllegalArgumentException) {
            SafeLog.w(TAG, "Stored secret payload is malformed", error)
            null
        } catch (error: GeneralSecurityException) {
            SafeLog.w(TAG, "Failed to decrypt stored secret", error)
            null
        } catch (error: IOException) {
            SafeLog.w(TAG, "Keystore I/O error while decrypting secret", error)
            null
        } catch (error: ProviderException) {
            SafeLog.w(TAG, "Keystore provider error while decrypting secret", error)
            null
        } finally {
            plaintextBytes?.fill(0)
        }
    }

    private fun deleteKeySafely(keystoreAlias: String) {
        try {
            secretCipher.deleteKey(keystoreAlias)
        } catch (error: GeneralSecurityException) {
            SafeLog.w(TAG, "Failed to delete keystore entry", error)
        } catch (error: IOException) {
            SafeLog.w(TAG, "Keystore I/O error while deleting entry", error)
        } catch (error: ProviderException) {
            SafeLog.w(TAG, "Keystore provider error while deleting entry", error)
        }
    }

    private fun secretPrefKey(alias: String): String = "$SECRET_PREF_KEY_PREFIX$alias"

    private fun secretKeystoreAlias(alias: String): String = "$SECRET_KEYSTORE_ALIAS_PREFIX$alias"

    companion object {
        const val SECURE_VAULT_PREFS_NAME = "aidiary_secure_vault"
        private const val DATABASE_PASSPHRASE_LENGTH_BYTES = 32
        private const val DATABASE_PASSPHRASE_PREF_KEY = "db_passphrase_v1"
        private const val DATABASE_PASSPHRASE_KEYSTORE_ALIAS = "aidiary_db_passphrase_key"
        private const val SECRET_PREF_KEY_PREFIX = "secret_v1_"
        private const val SECRET_KEYSTORE_ALIAS_PREFIX = "aidiary_secret_"
        private const val TAG = "AndroidKeyStoreHelper"
    }
}
