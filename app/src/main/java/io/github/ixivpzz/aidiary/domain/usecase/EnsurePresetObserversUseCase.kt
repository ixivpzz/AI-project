package io.github.ixivpzz.aidiary.domain.usecase

import io.github.ixivpzz.aidiary.domain.model.Observer
import io.github.ixivpzz.aidiary.domain.model.PresetObservers
import io.github.ixivpzz.aidiary.domain.repository.ObserverRepository

/**
 * Idempotently ensures all built-in preset observers exist in local storage without overwriting
 * user toggles such as [Observer.teasingDisabled].
 */
class EnsurePresetObserversUseCase(private val observerRepository: ObserverRepository) {
    suspend operator fun invoke(): List<Observer> {
        val existingById = observerRepository.getAll().associateBy { it.id }
        val missingPresets = PresetObservers.all.filter { preset -> preset.id !in existingById }
        if (missingPresets.isNotEmpty()) {
            observerRepository.upsertAll(missingPresets)
        }
        return observerRepository.getAll()
    }
}
