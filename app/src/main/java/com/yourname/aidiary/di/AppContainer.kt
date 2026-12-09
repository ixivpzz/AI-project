package com.yourname.aidiary.di

import android.content.Context
import com.yourname.aidiary.core.crypto.AndroidKeyStoreHelper
import com.yourname.aidiary.core.crypto.KeyStoreHelper
import com.yourname.aidiary.core.image.ImageCompressor
import com.yourname.aidiary.core.media.ExifReader
import com.yourname.aidiary.core.media.OcrProcessor
import com.yourname.aidiary.data.local.AppDatabase
import com.yourname.aidiary.data.remote.OpenAiCompatibleClient
import com.yourname.aidiary.data.repository.AssetRepositoryImpl
import com.yourname.aidiary.data.repository.DiaryRepositoryImpl
import com.yourname.aidiary.data.repository.JobRepositoryImpl
import com.yourname.aidiary.data.repository.SettingsRepositoryImpl
import com.yourname.aidiary.data.worker.WorkManagerScheduler
import com.yourname.aidiary.domain.repository.AssetRepository
import com.yourname.aidiary.domain.repository.BackgroundWorkScheduler
import com.yourname.aidiary.domain.repository.DiaryRepository
import com.yourname.aidiary.domain.repository.ImageEncoder
import com.yourname.aidiary.domain.repository.JobRepository
import com.yourname.aidiary.domain.repository.LlmClient
import com.yourname.aidiary.domain.repository.PhotoMetadataReader
import com.yourname.aidiary.domain.repository.PhotoOcrReader
import com.yourname.aidiary.domain.repository.SettingsRepository
import com.yourname.aidiary.domain.usecase.BuildPromptUseCase
import com.yourname.aidiary.domain.usecase.DiaryResponseParser
import com.yourname.aidiary.domain.usecase.GenerateDiaryUseCase
import com.yourname.aidiary.domain.usecase.ScanPhotosUseCase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Manual dependency injection container assembling core, data, and domain layers
 * without reflection or GlobalScope.
 */
class AppContainer(applicationContext: Context) {
    private val appContext: Context = applicationContext.applicationContext

    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val keyStoreHelper: KeyStoreHelper by lazy {
        AndroidKeyStoreHelper(appContext)
    }

    private val database: AppDatabase by lazy {
        AppDatabase.createEncrypted(
            context = appContext,
            passphrase = keyStoreHelper.getOrCreateDatabasePassphrase()
        )
    }

    val diaryRepository: DiaryRepository by lazy {
        DiaryRepositoryImpl(
            context = appContext,
            database = database
        )
    }

    val assetRepository: AssetRepository by lazy {
        AssetRepositoryImpl(
            context = appContext,
            database = database
        )
    }

    val settingsRepository: SettingsRepository by lazy {
        SettingsRepositoryImpl(
            context = appContext,
            database = database,
            keyStoreHelper = keyStoreHelper
        )
    }

    val jobRepository: JobRepository by lazy {
        JobRepositoryImpl(database = database)
    }

    val photoMetadataReader: PhotoMetadataReader by lazy {
        ExifReader(appContext)
    }

    val photoOcrReader: PhotoOcrReader by lazy {
        OcrProcessor(appContext)
    }

    val backgroundWorkScheduler: BackgroundWorkScheduler by lazy {
        WorkManagerScheduler(
            context = appContext,
            jobRepository = jobRepository,
            coroutineScope = appScope
        )
    }

    val imageEncoder: ImageEncoder by lazy {
        ImageCompressor(appContext)
    }

    val llmClient: LlmClient by lazy {
        OpenAiCompatibleClient()
    }

    val scanPhotosUseCase: ScanPhotosUseCase by lazy {
        ScanPhotosUseCase(
            photoMetadataReader = photoMetadataReader,
            assetRepository = assetRepository,
            backgroundWorkScheduler = backgroundWorkScheduler
        )
    }

    val buildPromptUseCase: BuildPromptUseCase by lazy {
        BuildPromptUseCase()
    }

    val diaryResponseParser: DiaryResponseParser by lazy {
        DiaryResponseParser()
    }

    val generateDiaryUseCase: GenerateDiaryUseCase by lazy {
        GenerateDiaryUseCase(
            settingsRepository = settingsRepository,
            diaryRepository = diaryRepository,
            assetRepository = assetRepository,
            imageEncoder = imageEncoder,
            llmClient = llmClient,
            buildPromptUseCase = buildPromptUseCase,
            diaryResponseParser = diaryResponseParser
        )
    }
}
