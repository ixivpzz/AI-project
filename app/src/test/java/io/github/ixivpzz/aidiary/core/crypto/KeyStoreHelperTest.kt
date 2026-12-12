package io.github.ixivpzz.aidiary.core.crypto

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import io.github.ixivpzz.aidiary.core.log.SafeLog
import java.security.GeneralSecurityException
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.VANILLA_ICE_CREAM])
class KeyStoreHelperTest {
    private lateinit var context: Context
    private lateinit var preferences: SharedPreferences
    private lateinit var fakeCipher: FakeSecretCipher
    private lateinit var helper: AndroidKeyStoreHelper

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        preferences = context.getSharedPreferences(
            AndroidKeyStoreHelper.SECURE_VAULT_PREFS_NAME,
            Context.MODE_PRIVATE
        )
        preferences.edit().clear().commit()
        fakeCipher = FakeSecretCipher()
        helper = AndroidKeyStoreHelper(context = context, secretCipher = fakeCipher)
    }

    @After
    fun tearDown() {
        SafeLog.customWriter = null
    }

    @Test
    fun `getOrCreateDatabasePassphrase generates 32 bytes and reuses encrypted value`() {
        val first = helper.getOrCreateDatabasePassphrase()
        assertEquals(EXPECTED_PASSPHRASE_BYTES, first.size)

        val secondHelper = AndroidKeyStoreHelper(context = context, secretCipher = fakeCipher)
        val second = secondHelper.getOrCreateDatabasePassphrase()
        assertArrayEquals(first, second)

        val storedValues = preferences.all.values.filterIsInstance<String>()
        assertEquals(1, storedValues.size)
        val rawPassphraseString = String(first, Charsets.ISO_8859_1)
        assertFalse(storedValues.first().contains(rawPassphraseString))
    }

    @Test
    fun `storeSecret encrypts api key and never writes plaintext to preferences`() {
        val alias = "api_key_deepseek"
        val apiKey = "sk-live-super-secret-value-123456"

        helper.storeSecret(alias = alias, plaintext = apiKey)

        assertTrue(helper.hasSecret(alias))
        assertEquals(apiKey, helper.readSecret(alias))
        val persistedEntries = preferences.all.entries
        assertTrue(persistedEntries.isNotEmpty())
        persistedEntries.forEach { (prefKey, prefValue) ->
            assertFalse(prefKey.contains(apiKey))
            assertFalse(prefValue.toString().contains(apiKey))
            assertFalse(prefValue.toString().contains("super-secret"))
        }

        val updatedKey = "sk-updated-key-987654"
        helper.storeSecret(alias = alias, plaintext = updatedKey)
        assertEquals(updatedKey, helper.readSecret(alias))
    }

    @Test
    fun `deleteSecret removes secret and deletes keystore alias`() {
        helper.storeSecret(alias = "alias_one", plaintext = "sk-secret-one")
        helper.storeSecret(alias = "alias_two", plaintext = "sk-secret-two")

        helper.deleteSecret("alias_one")

        assertFalse(helper.hasSecret("alias_one"))
        assertNull(helper.readSecret("alias_one"))
        assertTrue(fakeCipher.deletedAliases.contains("aidiary_secret_alias_one"))
        assertEquals("sk-secret-two", helper.readSecret("alias_two"))
    }

    @Test
    fun `clearAllSecrets removes all api secrets while keeping database passphrase`() {
        val passphrase = helper.getOrCreateDatabasePassphrase()
        helper.storeSecret(alias = "k1", plaintext = "sk-alpha-1111")
        helper.storeSecret(alias = "k2", plaintext = "sk-beta-2222")

        helper.clearAllSecrets()

        assertFalse(helper.hasSecret("k1"))
        assertFalse(helper.hasSecret("k2"))
        assertNull(helper.readSecret("k1"))
        assertNull(helper.readSecret("k2"))
        assertTrue(fakeCipher.deletedAliases.contains("aidiary_secret_k1"))
        assertTrue(fakeCipher.deletedAliases.contains("aidiary_secret_k2"))
        assertArrayEquals(passphrase, helper.getOrCreateDatabasePassphrase())
    }

    @Test
    fun `readSecret returns null on decryption failure without leaking secret to logs`() {
        val secret = "sk-confidential-do-not-log-12345"
        val logs = mutableListOf<String>()
        SafeLog.customWriter = { _, _, message -> logs += message }

        helper.storeSecret(alias = "k_fail", plaintext = secret)
        fakeCipher.failNextDecrypt = true

        assertNull(helper.readSecret("k_fail"))
        assertTrue(logs.isNotEmpty())
        logs.forEach { message ->
            assertFalse(message.contains(secret))
            assertFalse(message.contains("k_fail"))
        }
    }

    @Test
    fun `blank alias guards reject invalid store and safely return empty on reads`() {
        assertFalse(helper.hasSecret("  "))
        assertNull(helper.readSecret(""))
        assertThrows(IllegalArgumentException::class.java) {
            helper.storeSecret(alias = "   ", plaintext = "sk-value")
        }
    }

    private class FakeSecretCipher : SecretCipher {
        private val activeAliases = mutableSetOf<String>()
        private var ivCounter = 1
        val deletedAliases = mutableListOf<String>()
        var failNextDecrypt = false

        override fun encrypt(alias: String, plaintext: ByteArray): ByteArray {
            activeAliases += alias
            val iv = ByteArray(FAKE_IV_LENGTH) { index ->
                ((ivCounter + index) and BYTE_MASK).toByte()
            }
            ivCounter += 1
            val ciphertext = ByteArray(plaintext.size) { index ->
                (plaintext[index].toInt() xor (XOR_SEED xor iv[index % FAKE_IV_LENGTH].toInt())).toByte()
            }
            return iv + ciphertext
        }

        override fun decrypt(alias: String, payload: ByteArray): ByteArray {
            if (failNextDecrypt || alias !in activeAliases || payload.size <= FAKE_IV_LENGTH) {
                failNextDecrypt = false
                throw GeneralSecurityException("Simulated decryption failure")
            }
            val iv = payload.copyOfRange(0, FAKE_IV_LENGTH)
            val ciphertext = payload.copyOfRange(FAKE_IV_LENGTH, payload.size)
            return ByteArray(ciphertext.size) { index ->
                (ciphertext[index].toInt() xor (XOR_SEED xor iv[index % FAKE_IV_LENGTH].toInt())).toByte()
            }
        }

        override fun deleteKey(alias: String) {
            activeAliases.remove(alias)
            deletedAliases += alias
        }
    }

    private companion object {
        const val EXPECTED_PASSPHRASE_BYTES = 32
        const val FAKE_IV_LENGTH = 12
        const val XOR_SEED = 0x5A
        const val BYTE_MASK = 0xFF
    }
}
