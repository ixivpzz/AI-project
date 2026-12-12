package io.github.ixivpzz.aidiary

import android.app.Application
import io.github.ixivpzz.aidiary.data.worker.WorkerDependenciesProvider
import io.github.ixivpzz.aidiary.di.AppContainer
import io.github.ixivpzz.aidiary.domain.repository.AssetRepository
import io.github.ixivpzz.aidiary.domain.repository.JobRepository
import io.github.ixivpzz.aidiary.domain.repository.PhotoOcrReader

class App :
    Application(),
    WorkerDependenciesProvider {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(applicationContext)
    }

    override val assetRepository: AssetRepository
        get() = container.assetRepository

    override val jobRepository: JobRepository
        get() = container.jobRepository

    override val photoOcrReader: PhotoOcrReader
        get() = container.photoOcrReader
}
