package io.github.ixivpzz.aidiary.di

import android.content.Context
import io.github.ixivpzz.aidiary.core.crypto.AndroidKeyStoreHelper
import io.github.ixivpzz.aidiary.core.crypto.KeyStoreHelper
import io.github.ixivpzz.aidiary.core.image.ImageCompressor
import io.github.ixivpzz.aidiary.core.media.ExifReader
import io.github.ixivpzz.aidiary.core.media.OcrProcessor
import io.github.ixivpzz.aidiary.data.local.AppDatabase
import io.github.ixivpzz.aidiary.data.remote.OpenAiCompatibleClient
import io.github.ixivpzz.aidiary.data.repository.AssetRepositoryImpl
import io.github.ixivpzz.aidiary.data.repository.DiaryRepositoryImpl
import io.github.ixivpzz.aidiary.data.repository.JobRepositoryImpl
import io.github.ixivpzz.aidiary.data.repository.ObserverRepositoryImpl
import io.github.ixivpzz.aidiary.data.repository.SettingsRepositoryImpl
import io.github.ixivpzz.aidiary.data.worker.WorkManagerScheduler
import io.github.ixivpzz.aidiary.domain.repository.AssetRepository
import io.github.ixivpzz.aidiary.domain.repository.BackgroundWorkScheduler
import io.github.ixivpzz.aidiary.domain.repository.DiaryRepository
import io.github.ixivpzz.aidiary.domain.repository.ImageEncoder
import io.github.ixivpzz.aidiary.domain.repository.JobRepository
import io.github.ixivpzz.aidiary.domain.repository.LlmClient
import io.github.ixivpzz.aidiary.domain.repository.ObserverRepository
import io.github.ixivpzz.aidiary.domain.repository.PhotoMetadataReader
import io.github.ixivpzz.aidiary.domain.repository.PhotoOcrReader
import io.github.ixivpzz.aidiary.domain.repository.SettingsRepository
import io.github.ixivpzz.aidiary.domain.usecase.BuildObserverPromptUseCase
import io.github.ixivpzz.aidiary.domain.usecase.BuildPromptUseCase
import io.github.ixivpzz.aidiary.domain.usecase.DiaryResponseParser
import io.github.ixivpzz.aidiary.domain.usecase.EnsurePresetObserversUseCase
import io.github.ixivpzz.aidiary.domain.usecase.ExtractFactsUseCase
import io.github.ixivpzz.aidiary.domain.usecase.FilterFactsUseCase
import io.github.ixivpzz.aidiary.domain.usecase.GenerateDiaryUseCase
import io.github.ixivpzz.aidiary.domain.usecase.GenerateObserverDiaryUseCase
import io.github.ixivpzz.aidiary.domain.usecase.ObserverResponseParser
import io.github.ixivpzz.aidiary.domain.usecase.PerspectiveSelfChecker
import io.github.ixivpzz.aidiary.domain.usecase.RewriteDiaryVersionUseCase
import io.github.ixivpzz.aidiary.domain.usecase.ScanPhotosUseCase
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

    val observerRepository: ObserverRepository by lazy {
        ObserverRepositoryImpl(database = database)
    }

    val ensurePresetObserversUseCase: EnsurePresetObserversUseCase by lazy {
        EnsurePresetObserversUseCase(observerRepository = observerRepository)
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

    val extractFactsUseCase: ExtractFactsUseCase by lazy {
        ExtractFactsUseCase()
    }

    val filterFactsUseCase: FilterFactsUseCase by lazy {
        FilterFactsUseCase()
    }

    val buildObserverPromptUseCase: BuildObserverPromptUseCase by lazy {
        BuildObserverPromptUseCase()
    }

    val observerResponseParser: ObserverResponseParser by lazy {
        ObserverResponseParser()
    }

    val perspectiveSelfChecker: PerspectiveSelfChecker by lazy {
        PerspectiveSelfChecker()
    }

    val generateObserverDiaryUseCase: GenerateObserverDiaryUseCase by lazy {
        GenerateObserverDiaryUseCase(
            settingsRepository = settingsRepository,
            diaryRepository = diaryRepository,
            assetRepository = assetRepository,
            imageEncoder = imageEncoder,
            llmClient = llmClient,
            extractFactsUseCase = extractFactsUseCase,
            filterFactsUseCase = filterFactsUseCase,
            buildObserverPromptUseCase = buildObserverPromptUseCase,
            observerResponseParser = observerResponseParser,
            perspectiveSelfChecker = perspectiveSelfChecker,
            photoOcrReader = photoOcrReader
        )
    }

    val rewriteDiaryVersionUseCase: RewriteDiaryVersionUseCase by lazy {
        RewriteDiaryVersionUseCase(
            diaryRepository = diaryRepository,
            observerRepository = observerRepository,
            generateDiaryUseCase = generateDiaryUseCase,
            generateObserverDiaryUseCase = generateObserverDiaryUseCase,
            ensurePresetObserversUseCase = ensurePresetObserversUseCase
        )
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
