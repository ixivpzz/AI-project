package io.github.ixivpzz.aidiary.data.repository

import androidx.room.withTransaction
import io.github.ixivpzz.aidiary.data.local.AppDatabase
import io.github.ixivpzz.aidiary.data.local.converter.toDomain
import io.github.ixivpzz.aidiary.data.local.converter.toEntity
import io.github.ixivpzz.aidiary.data.local.dao.DiaryDao
import io.github.ixivpzz.aidiary.data.local.dao.ObserverDao
import io.github.ixivpzz.aidiary.domain.model.Observer
import io.github.ixivpzz.aidiary.domain.repository.ObserverRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class ObserverRepositoryImpl(
    private val database: AppDatabase,
    private val observerDao: ObserverDao = database.observerDao(),
    private val diaryDao: DiaryDao = database.diaryDao(),
    private val clockMillis: () -> Long = { System.currentTimeMillis() }
) : ObserverRepository {
    override fun observeAll(): Flow<List<Observer>> = observerDao.observeAll().map { entities ->
        entities.map { it.toDomain() }
    }

    override fun observeById(id: String): Flow<Observer?> = observerDao.observeById(id).map { it?.toDomain() }

    override suspend fun getAll(): List<Observer> = observerDao.getAll().map { it.toDomain() }

    override suspend fun getById(id: String): Observer? = observerDao.getById(id)?.toDomain()

    override suspend fun upsert(observer: Observer) {
        observerDao.upsert(observer.toEntity())
    }

    override suspend fun upsertAll(observers: List<Observer>) {
        if (observers.isNotEmpty()) {
            observerDao.upsertAll(observers.map { it.toEntity() })
        }
    }

    override suspend fun setTeasingDisabled(observerId: String, disabled: Boolean) {
        observerDao.updateTeasingDisabled(id = observerId, disabled = if (disabled) 1 else 0)
    }

    override suspend fun deleteObserver(observerId: String) {
        database.withTransaction {
            val target = observerDao.getById(observerId) ?: return@withTransaction
            require(target.isPreset == 0) { "预设观测者不可删除" }
            diaryDao.clearObserverReference(observerId)
            observerDao.softDeleteCustom(id = observerId, deletedAt = clockMillis())
        }
    }
}
