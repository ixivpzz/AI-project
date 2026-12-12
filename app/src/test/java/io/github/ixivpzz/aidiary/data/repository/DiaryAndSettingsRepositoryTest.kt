package io.github.ixivpzz.aidiary.data.repository

import android.content.Context
import android.os.Build
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.test.core.app.ApplicationProvider
import io.github.ixivpzz.aidiary.core.crypto.AndroidKeyStoreHelper
import io.github.ixivpzz.aidiary.core.crypto.SecretCipher
import io.github.ixivpzz.aidiary.data.local.AppDatabase
import io.github.ixivpzz.aidiary.domain.model.ApiProvider
import io.github.ixivpzz.aidiary.domain.model.AssetKind
import io.github.ixivpzz.aidiary.domain.model.BackgroundJob
import io.github.ixivpzz.aidiary.domain.model.DiaryEntry
import io.github.ixivpzz.aidiary.domain.model.DiaryMood
import io.github.ixivpzz.aidiary.domain.model.DiaryStatus
import io.github.ixivpzz.aidiary.domain.model.JobStatus
import io.github.ixivpzz.aidiary.domain.model.JobType
import io.github.ixivpzz.aidiary.domain.model.SourceAsset
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.VANILLA_ICE_CREAM])
class DiaryAndSettingsRepositoryTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var database: AppDatabase
    private lateinit var cacheDir: File
    private lateinit var keyStoreHelper: AndroidKeyStoreHelper
    private lateinit var diaryRepository: DiaryRepositoryImpl
    private lateinit var assetRepository: AssetRepositoryImpl
    private lateinit var settingsRepository: SettingsRepositoryImpl
    private lateinit var jobRepository: JobRepositoryImpl
    private var nextIdCounter = 1
    private var currentTimeMillis = BASE_TIMESTAMP

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val prefs = context.getSharedPreferences(
            AndroidKeyStoreHelper.SECURE_VAULT_PREFS_NAME,
            Context.MODE_PRIVATE
        )
        prefs.edit().clear().commit()
        database = AppDatabase.createInMemoryForTest(context)
        cacheDir = temporaryFolder.newFolder("cache")
        keyStoreHelper = AndroidKeyStoreHelper(
            context = context,
            secretCipher = InMemoryTestSecretCipher()
        )
        diaryRepository = DiaryRepositoryImpl(database = database, cacheDir = cacheDir)
        assetRepository = AssetRepositoryImpl(
            sourceAssetDao = database.sourceAssetDao(),
            cacheDir = cacheDir
        )
        settingsRepository = SettingsRepositoryImpl(
            database = database,
            keyStoreHelper = keyStoreHelper,
            cacheDir = cacheDir,
            clockMillis = { currentTimeMillis },
            idGenerator = { "cfg-${nextIdCounter++}" }
        )
        jobRepository = JobRepositoryImpl(database = database)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `saveDiaryWithAssets writes atomically and replaces stale assets on resave`() = runTest {
        val diary = sampleEntry(id = "d1")
        val initialAssets = listOf(
            sampleAsset(id = "a1", diaryId = "d1", hash = "h1"),
            sampleAsset(id = "a2", diaryId = "d1", hash = "h2")
        )
        diaryRepository.saveDiaryWithAssets(diary, initialAssets)

        val saved = diaryRepository.getDiary("d1")
        assertEquals(2, saved?.assets?.size)

        val updatedAssets = listOf(
            sampleAsset(id = "a1", diaryId = "d1", hash = "h1").copy(caption = "保留的照片"),
            sampleAsset(id = "a3", diaryId = "d1", hash = "h3")
        )
        diaryRepository.saveDiaryWithAssets(diary.copy(status = DiaryStatus.EDITED), updatedAssets)

        val resaved = diaryRepository.getDiary("d1")
        assertEquals(listOf("a1", "a3"), resaved?.assets?.map { it.id })
        assertEquals("保留的照片", resaved?.assets?.first()?.caption)
    }

    @Test
    fun `deleteDiary removes db records cascades assets and deletes matching cache files`() = runTest {
        diaryRepository.saveDiaryWithAssets(
            sampleEntry(id = "d1"),
            listOf(sampleAsset(id = "a1", diaryId = "d1", hash = "h1"))
        )
        diaryRepository.saveDiaryWithAssets(
            sampleEntry(id = "d2"),
            listOf(sampleAsset(id = "a2", diaryId = "d2", hash = "h2"))
        )

        val diaryOneCacheFile = createTempFile("diary_cache/d1/thumb.jpg")
        val diaryTwoCacheFile = createTempFile("diary_cache/d2/thumb.jpg")
        val uploadTmpFile = createTempFile("image_upload_tmp/payload.jpg")

        diaryRepository.deleteDiary("d1")

        assertNull(diaryRepository.getDiary("d1"))
        assertTrue(assetRepository.getAssetsForDiary("d1").isEmpty())
        assertFalse(diaryOneCacheFile.exists())
        assertFalse(uploadTmpFile.exists())
        assertTrue(diaryTwoCacheFile.exists())
        assertNotNull(diaryRepository.getDiary("d2"))
    }

    @Test
    fun `assetRepository clearLocalCache removes media cache directories and temp image files`() = runTest {
        val diaryCache = createTempFile("diary_cache/d1/img.jpg")
        val uploadTmp = createTempFile("image_upload_tmp/tmp.jpg")
        val imageCache = createTempFile("image_cache/coil.bin")
        val rootImageTmp = createTempFile("compressed_preview.jpg")
        val unrelatedMarker = createTempFile("unrelated_marker.txt")

        assetRepository.clearLocalCache()

        assertFalse(diaryCache.exists())
        assertFalse(uploadTmp.exists())
        assertFalse(imageCache.exists())
        assertFalse(rootImageTmp.exists())
        assertTrue(unrelatedMarker.exists())
    }

    @Test
    fun `settingsRepository saveConfig encrypts key preserves key on blank update and avoids plaintext`() = runTest {
        var threwForMissingInitialKey = false
        try {
            settingsRepository.saveConfig(
                provider = ApiProvider.DEEPSEEK,
                baseUrl = "https://api.deepseek.com/v1",
                model = "deepseek-chat",
                rawApiKey = "   "
            )
        } catch (_: IllegalArgumentException) {
            threwForMissingInitialKey = true
        }
        assertTrue(threwForMissingInitialKey)
        assertNull(settingsRepository.getActiveConfig())

        val initialSecret = "sk-deepseek-secret-abcdef123456"
        val created = settingsRepository.saveConfig(
            provider = ApiProvider.DEEPSEEK,
            baseUrl = "https://api.deepseek.com/v1",
            model = "deepseek-chat",
            rawApiKey = "  $initialSecret  "
        )

        assertTrue(settingsRepository.hasApiKey(created.keyAlias))
        assertEquals(initialSecret, settingsRepository.getDecryptedApiKey(created.keyAlias))

        val dbEntity = database.apiConfigDao().getLatest()
        assertNotNull(dbEntity)
        assertFalse(dbEntity.toString().contains(initialSecret))

        val vaultPrefs = context.getSharedPreferences(
            AndroidKeyStoreHelper.SECURE_VAULT_PREFS_NAME,
            Context.MODE_PRIVATE
        )
        vaultPrefs.all.values.forEach { value ->
            assertFalse(value.toString().contains(initialSecret))
        }

        currentTimeMillis += TIME_STEP_MILLIS
        val updatedWithoutKey = settingsRepository.saveConfig(
            provider = ApiProvider.KIMI,
            baseUrl = "https://api.moonshot.cn/v1",
            model = "moonshot-v1-8k-vision-preview",
            rawApiKey = ""
        )
        assertEquals(created.keyAlias, updatedWithoutKey.keyAlias)
        assertEquals(ApiProvider.KIMI, settingsRepository.observeActiveConfig().first()?.provider)
        assertEquals(initialSecret, settingsRepository.getDecryptedApiKey(updatedWithoutKey.keyAlias))

        val rotatedSecret = "sk-kimi-rotated-secret-999999"
        val updatedWithNewKey = settingsRepository.saveConfig(
            provider = ApiProvider.KIMI,
            baseUrl = "https://api.moonshot.cn/v1",
            model = "moonshot-v1-8k-vision-preview",
            rawApiKey = rotatedSecret
        )
        assertEquals(rotatedSecret, settingsRepository.getDecryptedApiKey(updatedWithNewKey.keyAlias))
    }

    @Test
    fun `settingsRepository deleteAllData clears all tables secrets and cache files`() = runTest {
        diaryRepository.saveDiaryWithAssets(
            sampleEntry(id = "d1"),
            listOf(sampleAsset(id = "a1", diaryId = "d1", hash = "h1"))
        )
        jobRepository.enqueueJob(
            BackgroundJob(
                id = "job-1",
                type = JobType.OCR,
                status = JobStatus.FAILED,
                lastError = "Failed at content://media/1 with sk-1234567890abcdef",
                createdAt = BASE_TIMESTAMP
            )
        )
        val storedJob = jobRepository.getJob("job-1")
        assertNotNull(storedJob)
        assertFalse(storedJob?.lastError.orEmpty().contains("content://media/1"))
        assertFalse(storedJob?.lastError.orEmpty().contains("sk-1234567890abcdef"))

        val config = settingsRepository.saveConfig(
            provider = ApiProvider.OPENROUTER,
            baseUrl = "https://openrouter.ai/api/v1",
            model = "google/gemini-2.5-flash",
            rawApiKey = "sk-or-secret-xyz987654"
        )
        val cachedFile = createTempFile("diary_cache/d1/preview.jpg")
        val tmpFile = createTempFile("image_upload_tmp/batch.jpg")

        settingsRepository.deleteAllData()

        assertTrue(diaryRepository.observeTimeline().first().isEmpty())
        assertTrue(assetRepository.getAssetsForDiary("d1").isEmpty())
        assertTrue(jobRepository.observeJobs().first().isEmpty())
        assertNull(settingsRepository.getActiveConfig())
        assertFalse(settingsRepository.hasApiKey(config.keyAlias))
        assertNull(settingsRepository.getDecryptedApiKey(config.keyAlias))
        assertFalse(cachedFile.exists())
        assertFalse(tmpFile.exists())
    }

    @Test
    fun `saveConfig throws when model or baseUrl is blank`() = runTest {
        var threwForBlankUrl = false
        try {
            settingsRepository.saveConfig(
                provider = ApiProvider.CUSTOM,
                baseUrl = " ",
                model = "gpt-4o-mini",
                rawApiKey = "sk-123456"
            )
        } catch (_: IllegalArgumentException) {
            threwForBlankUrl = true
        }
        assertTrue(threwForBlankUrl)

        var threwForBlankModel = false
        try {
            settingsRepository.saveConfig(
                provider = ApiProvider.CUSTOM,
                baseUrl = "https://example.com/v1",
                model = " ",
                rawApiKey = "sk-123456"
            )
        } catch (_: IllegalArgumentException) {
            threwForBlankModel = true
        }
        assertTrue(threwForBlankModel)
    }

    private fun createTempFile(relativePath: String): File {
        val file = File(cacheDir, relativePath)
        file.parentFile?.mkdirs()
        file.writeBytes(byteArrayOf(1, 2, 3))
        return file
    }

    private fun sampleEntry(id: String): DiaryEntry = DiaryEntry(
        id = id,
        localDate = "2026-12-06",
        title = "日记 $id",
        bodyMd = "今天散了步，拍了一些照片。",
        mood = DiaryMood.CALM,
        status = DiaryStatus.GENERATED,
        model = "deepseek-chat",
        promptVersion = 1,
        createdAt = BASE_TIMESTAMP,
        updatedAt = BASE_TIMESTAMP
    )

    private fun sampleAsset(id: String, diaryId: String, hash: String): SourceAsset = SourceAsset(
        id = id,
        diaryId = diaryId,
        kind = AssetKind.PHOTO,
        uri = "content://media/external/images/media/$id",
        takenAt = BASE_TIMESTAMP,
        hash = hash
    )

    private class InMemoryTestSecretCipher : SecretCipher {
        private val activeKeys = mutableSetOf<String>()

        override fun encrypt(alias: String, plaintext: ByteArray): ByteArray {
            activeKeys += alias
            val iv = ByteArray(TEST_IV_SIZE) { index -> (index + 1).toByte() }
            val cipher = ByteArray(plaintext.size) { index ->
                (plaintext[index].toInt() xor XOR_MASK).toByte()
            }
            return iv + cipher
        }

        override fun decrypt(alias: String, payload: ByteArray): ByteArray {
            require(alias in activeKeys && payload.size > TEST_IV_SIZE) { "Missing key or payload" }
            val cipher = payload.copyOfRange(TEST_IV_SIZE, payload.size)
            return ByteArray(cipher.size) { index ->
                (cipher[index].toInt() xor XOR_MASK).toByte()
            }
        }

        override fun deleteKey(alias: String) {
            activeKeys.remove(alias)
        }
    }

    private companion object {
        const val BASE_TIMESTAMP = 1_765_000_000_000L
        const val TIME_STEP_MILLIS = 5_000L
        const val TEST_IV_SIZE = 12
        const val XOR_MASK = 0x3C
    }
}
