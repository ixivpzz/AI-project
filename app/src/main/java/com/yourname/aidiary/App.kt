package com.yourname.aidiary

import android.app.Application
import com.yourname.aidiary.data.worker.WorkerDependenciesProvider
import com.yourname.aidiary.di.AppContainer
import com.yourname.aidiary.domain.repository.AssetRepository
import com.yourname.aidiary.domain.repository.JobRepository
import com.yourname.aidiary.domain.repository.PhotoOcrReader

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
