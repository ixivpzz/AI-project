package io.github.ixivpzz.aidiary

import android.app.Application
import io.github.ixivpzz.aidiary.core.log.SafeLog
import io.github.ixivpzz.aidiary.data.worker.WorkerDependenciesProvider
import io.github.ixivpzz.aidiary.di.AppContainer
import io.github.ixivpzz.aidiary.domain.repository.AssetRepository
import io.github.ixivpzz.aidiary.domain.repository.JobRepository
import io.github.ixivpzz.aidiary.domain.repository.PhotoOcrReader
import kotlinx.coroutines.launch

class App :
    Application(),
    WorkerDependenciesProvider {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(applicationContext)
        container.appScope.launch {
            runCatching {
                container.ensurePresetObserversUseCase()
            }.onFailure { error ->
                SafeLog.w(TAG, "Failed to seed preset observers on startup", error)
            }
        }
    }

    override val assetRepository: AssetRepository
        get() = container.assetRepository

    override val jobRepository: JobRepository
        get() = container.jobRepository

    override val photoOcrReader: PhotoOcrReader
        get() = container.photoOcrReader

    private companion object {
        const val TAG = "AiDiaryApp"
    }
}
