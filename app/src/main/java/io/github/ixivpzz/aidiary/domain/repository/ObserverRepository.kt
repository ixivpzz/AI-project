package io.github.ixivpzz.aidiary.domain.repository

import io.github.ixivpzz.aidiary.domain.model.Observer
import kotlinx.coroutines.flow.Flow

interface ObserverRepository {
    fun observeAll(): Flow<List<Observer>>

    fun observeById(id: String): Flow<Observer?>

    suspend fun getAll(): List<Observer>

    suspend fun getById(id: String): Observer?

    suspend fun upsert(observer: Observer)

    suspend fun upsertAll(observers: List<Observer>)

    suspend fun setTeasingDisabled(observerId: String, disabled: Boolean)

    suspend fun deleteObserver(observerId: String)
}
