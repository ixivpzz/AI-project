package io.github.ixivpzz.aidiary.ui.observer

import io.github.ixivpzz.aidiary.domain.model.FactSource
import io.github.ixivpzz.aidiary.domain.model.KnowScope
import io.github.ixivpzz.aidiary.domain.model.MemoryScope
import io.github.ixivpzz.aidiary.domain.model.Observer
import io.github.ixivpzz.aidiary.domain.model.ObserverRelationship
import io.github.ixivpzz.aidiary.domain.model.PlaceScope
import io.github.ixivpzz.aidiary.domain.model.PresetObservers
import io.github.ixivpzz.aidiary.domain.model.TimeWindow
import io.github.ixivpzz.aidiary.domain.repository.ObserverRepository
import io.github.ixivpzz.aidiary.domain.usecase.EnsurePresetObserversUseCase
import io.github.ixivpzz.aidiary.ui.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ObserverViewModelsTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun `ensurePresetObserversUseCase inserts three presets once and preserves existing teasingDisabled`() = runTest(
        mainDispatcherRule.testDispatcher
    ) {
        val repository = FakeObserverRepository()
        val useCase = EnsurePresetObserversUseCase(repository)

        val firstResult = useCase()
        assertEquals(
            setOf(PresetObservers.ID_WATCHMAN, PresetObservers.ID_A_CI, PresetObservers.ID_UNIT_07),
            firstResult.map { it.id }.toSet()
        )
        assertTrue(firstResult.all { it.isPreset })

        repository.setTeasingDisabled(PresetObservers.ID_A_CI, true)
        val secondResult = useCase()
        val aCiAfterSecondRun = checkNotNull(secondResult.firstOrNull { it.id == PresetObservers.ID_A_CI })
        assertTrue(aCiAfterSecondRun.teasingDisabled)
    }

    @Test
    fun `observerListViewModel loads presets and custom observers and deletes custom observer`() = runTest(
        mainDispatcherRule.testDispatcher
    ) {
        val custom = sampleCustomObserver(id = CUSTOM_ID_1, name = "窗台黑猫")
        val repository = FakeObserverRepository(listOf(custom))
        val viewModel = ObserverListViewModel(
            observerRepository = repository,
            ensurePresetObserversUseCase = EnsurePresetObserversUseCase(repository)
        )
        advanceUntilIdle()

        val loadedState = viewModel.uiState.value
        assertFalse(loadedState.isLoading)
        assertEquals(THREE_PRESETS, loadedState.presetObservers.size)
        assertEquals(listOf(CUSTOM_ID_1), loadedState.customObservers.map { it.id })

        viewModel.viewPersona(PresetObservers.watchman)
        assertEquals(PresetObservers.watchman, viewModel.uiState.value.viewingPersona)
        viewModel.dismissPersona()
        assertNull(viewModel.uiState.value.viewingPersona)

        viewModel.requestDelete(custom)
        assertEquals(custom, viewModel.uiState.value.pendingDeleteObserver)
        viewModel.confirmDelete()
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.pendingDeleteObserver)
        assertNull(repository.getById(CUSTOM_ID_1))
        assertTrue(viewModel.uiState.value.customObservers.isEmpty())
        assertEquals(listOf(CUSTOM_ID_1), repository.deletedObserverIds)
    }

    @Test
    fun `observerListViewModel intercepts deleting preset observers via requestDelete and deleteObserver`() = runTest(
        mainDispatcherRule.testDispatcher
    ) {
        val repository = FakeObserverRepository()
        val viewModel = ObserverListViewModel(
            observerRepository = repository,
            ensurePresetObserversUseCase = EnsurePresetObserversUseCase(repository)
        )
        advanceUntilIdle()

        viewModel.requestDelete(PresetObservers.watchman)
        assertNull(viewModel.uiState.value.pendingDeleteObserver)
        assertTrue(viewModel.uiState.value.isFeedbackError)
        assertFalse(viewModel.uiState.value.feedbackMessage.isNullOrBlank())

        viewModel.clearFeedback()
        viewModel.deleteObserver(PresetObservers.ID_A_CI)
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.isFeedbackError)
        assertNotNull(repository.getById(PresetObservers.ID_WATCHMAN))
        assertNotNull(repository.getById(PresetObservers.ID_A_CI))
        assertTrue(repository.deletedObserverIds.isEmpty())
    }

    @Test
    fun `observerEditorViewModel validates required name identity and tone before saving`() = runTest(
        mainDispatcherRule.testDispatcher
    ) {
        val repository = FakeObserverRepository()
        val viewModel = ObserverEditorViewModel(
            observerId = null,
            copyFromId = null,
            observerRepository = repository,
            clockMillis = { FIXED_TIME_MILLIS },
            idGenerator = { GENERATED_ID }
        )
        advanceUntilIdle()

        val initial = viewModel.uiState.value
        assertEquals(ObserverEditorMode.CREATE, initial.mode)
        assertEquals(Observer.DEFAULT_ADDRESS_USER_AS, initial.addressUserAs)
        assertEquals(ObserverRelationship.OBSERVE, initial.relationship)
        assertEquals(
            KnowScope(
                sources = setOf(FactSource.PHOTO, FactSource.NOTE),
                timeWindow = TimeWindow.ALL,
                places = setOf(PlaceScope.ALL),
                memory = MemoryScope.TODAY
            ),
            initial.knowScope
        )

        viewModel.save()
        advanceUntilIdle()

        val afterEmptySave = viewModel.uiState.value
        assertNotNull(afterEmptySave.nameError)
        assertNotNull(afterEmptySave.identityError)
        assertNotNull(afterEmptySave.toneError)
        assertFalse(afterEmptySave.isSaved)
        assertTrue(repository.getAll().isEmpty())

        viewModel.updateName("楼下猫")
        viewModel.updateIdentity("   ")
        viewModel.updateTone("懒散、敏锐、不粘人")
        viewModel.save()
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.nameError)
        assertNotNull(viewModel.uiState.value.identityError)
        assertNull(viewModel.uiState.value.toneError)
        assertTrue(repository.getAll().isEmpty())
    }

    @Test
    fun `observerEditorViewModel duplicates preset via copyFromId updates scope rules and saves as custom`() = runTest(
        mainDispatcherRule.testDispatcher
    ) {
        val repository = FakeObserverRepository(PresetObservers.all)
        val viewModel = ObserverEditorViewModel(
            observerId = null,
            copyFromId = PresetObservers.ID_WATCHMAN,
            observerRepository = repository,
            clockMillis = { FIXED_TIME_MILLIS },
            idGenerator = { GENERATED_ID }
        )
        val events = mutableListOf<ObserverEditorEvent>()
        val collectJob = backgroundScope.launch { viewModel.events.collect { events += it } }
        advanceUntilIdle()

        val prefilled = viewModel.uiState.value
        assertEquals(ObserverEditorMode.DUPLICATE, prefilled.mode)
        assertEquals("${PresetObservers.watchman.name}（副本）", prefilled.name)
        assertEquals(setOf(FactSource.PHOTO), prefilled.knowScope.sources)
        assertEquals(setOf(PlaceScope.HOME), prefilled.knowScope.places)

        // Last remaining source cannot be removed; adding screenshot then removing photo succeeds
        viewModel.toggleFactSource(FactSource.PHOTO)
        assertEquals(setOf(FactSource.PHOTO), viewModel.uiState.value.knowScope.sources)
        viewModel.toggleFactSource(FactSource.SCREENSHOT)
        viewModel.toggleFactSource(FactSource.PHOTO)
        assertEquals(setOf(FactSource.SCREENSHOT), viewModel.uiState.value.knowScope.sources)

        // PlaceScope.ALL is mutually exclusive with specific places and >= 1 place always remains
        viewModel.togglePlaceScope(PlaceScope.HOME)
        assertEquals(setOf(PlaceScope.HOME), viewModel.uiState.value.knowScope.places)
        viewModel.togglePlaceScope(PlaceScope.ALL)
        assertEquals(setOf(PlaceScope.ALL), viewModel.uiState.value.knowScope.places)
        viewModel.togglePlaceScope(PlaceScope.ALL)
        assertEquals(setOf(PlaceScope.ALL), viewModel.uiState.value.knowScope.places)
        viewModel.togglePlaceScope(PlaceScope.OFFICE)
        assertEquals(setOf(PlaceScope.OFFICE), viewModel.uiState.value.knowScope.places)

        viewModel.selectTimeWindow(TimeWindow.NIGHT)
        viewModel.updateCanReadText(true)
        viewModel.updateCanIdentifyPeople(true)
        viewModel.selectMemoryScope(MemoryScope.RECENT)
        viewModel.updateName("夜班门卫")
        viewModel.updateSelfReference("")
        viewModel.save()
        advanceUntilIdle()

        val saved = checkNotNull(repository.getById(GENERATED_ID))
        assertFalse(saved.isPreset)
        assertEquals("夜班门卫", saved.name)
        assertNull(saved.selfReference)
        assertEquals(setOf(FactSource.SCREENSHOT), saved.knowScope.sources)
        assertEquals(TimeWindow.NIGHT, saved.knowScope.timeWindow)
        assertEquals(setOf(PlaceScope.OFFICE), saved.knowScope.places)
        assertTrue(saved.knowScope.canReadText)
        assertTrue(saved.knowScope.canIdentifyPeople)
        assertEquals(MemoryScope.RECENT, saved.knowScope.memory)
        assertEquals(listOf(ObserverEditorEvent.Saved(GENERATED_ID)), events)
        assertNotNull(repository.getById(PresetObservers.ID_WATCHMAN))
        collectJob.cancel()
    }

    @Test
    fun `observerEditorViewModel converts editing preset id into duplicate mode and edits custom in place`() = runTest(
        mainDispatcherRule.testDispatcher
    ) {
        val custom = sampleCustomObserver(id = CUSTOM_ID_1, name = "旧名字")
        val repository = FakeObserverRepository(PresetObservers.all + custom)

        val presetAsEditVm = ObserverEditorViewModel(
            observerId = PresetObservers.ID_UNIT_07,
            copyFromId = null,
            observerRepository = repository,
            clockMillis = { FIXED_TIME_MILLIS },
            idGenerator = { GENERATED_ID }
        )
        advanceUntilIdle()
        assertEquals(ObserverEditorMode.DUPLICATE, presetAsEditVm.uiState.value.mode)
        presetAsEditVm.save()
        advanceUntilIdle()
        assertTrue(checkNotNull(repository.getById(PresetObservers.ID_UNIT_07)).isPreset)
        assertFalse(checkNotNull(repository.getById(GENERATED_ID)).isPreset)

        val editCustomVm = ObserverEditorViewModel(
            observerId = CUSTOM_ID_1,
            copyFromId = null,
            observerRepository = repository,
            clockMillis = { FIXED_TIME_MILLIS },
            idGenerator = { UNUSED_ID }
        )
        advanceUntilIdle()
        assertEquals(ObserverEditorMode.EDIT, editCustomVm.uiState.value.mode)
        editCustomVm.updateName("新名字")
        editCustomVm.selectRelationship(ObserverRelationship.COMPANION)
        editCustomVm.save()
        advanceUntilIdle()

        val updatedCustom = checkNotNull(repository.getById(CUSTOM_ID_1))
        assertEquals("新名字", updatedCustom.name)
        assertEquals(ObserverRelationship.COMPANION, updatedCustom.relationship)
        assertEquals(INITIAL_CREATED_AT, updatedCustom.createdAt)
        assertFalse(updatedCustom.isPreset)
    }

    @Test
    fun `formatKnowScopeSummaryZh formats preset and custom scopes accurately in chinese`() {
        assertEquals(
            "照片 · 傍晚 · 家 · 不读文字 · 仅今天",
            formatKnowScopeSummaryZh(PresetObservers.watchman.knowScope)
        )
        assertEquals(
            "照片、截图 · 全天 · 全部地点 · 可读文字 · 近七天",
            formatKnowScopeSummaryZh(PresetObservers.aCi.knowScope)
        )
        assertEquals(
            "照片、位置 · 全天 · 全部地点 · 不读文字 · 可认人名 · 全部历史",
            formatKnowScopeSummaryZh(PresetObservers.unit07.knowScope)
        )
    }

    private fun sampleCustomObserver(id: String, name: String): Observer = Observer(
        id = id,
        name = name,
        identity = "每天趴在窗台看你出门的黑猫",
        relationship = ObserverRelationship.COMPANION,
        addressUserAs = "你",
        selfReference = "本喵",
        tone = "安静、懒散、偶尔蹭你",
        focus = "阳光、你的脚步声",
        taboo = "不说教",
        knowScope = KnowScope(
            sources = setOf(FactSource.PHOTO),
            timeWindow = TimeWindow.MORNING,
            places = setOf(PlaceScope.HOME),
            canReadText = false,
            canIdentifyPeople = false,
            memory = MemoryScope.TODAY
        ),
        sampleText = "你今天出门比昨天早了十分钟，太阳刚好照到门框。",
        isPreset = false,
        teasingDisabled = false,
        createdAt = INITIAL_CREATED_AT
    )

    private class FakeObserverRepository(initialObservers: List<Observer> = emptyList()) : ObserverRepository {
        private val store = MutableStateFlow(initialObservers.associateBy { it.id })
        val deletedObserverIds = mutableListOf<String>()

        override fun observeAll(): Flow<List<Observer>> = store.map { map ->
            map.values.sortedWith(compareByDescending<Observer> { it.isPreset }.thenBy { it.createdAt })
        }

        override fun observeById(id: String): Flow<Observer?> = store.map { it[id] }

        override suspend fun getAll(): List<Observer> =
            store.value.values.sortedWith(compareByDescending<Observer> { it.isPreset }.thenBy { it.createdAt })

        override suspend fun getById(id: String): Observer? = store.value[id]

        override suspend fun upsert(observer: Observer) {
            store.value = store.value + (observer.id to observer)
        }

        override suspend fun upsertAll(observers: List<Observer>) {
            if (observers.isEmpty()) return
            store.value = store.value + observers.associateBy { it.id }
        }

        override suspend fun setTeasingDisabled(observerId: String, disabled: Boolean) {
            val current = store.value[observerId] ?: return
            store.value = store.value + (observerId to current.copy(teasingDisabled = disabled))
        }

        override suspend fun deleteObserver(observerId: String) {
            val target = store.value[observerId] ?: return
            require(!target.isPreset) { "预设观测者不可删除" }
            deletedObserverIds += observerId
            store.value = store.value - observerId
        }
    }

    private companion object {
        const val THREE_PRESETS = 3
        const val CUSTOM_ID_1 = "custom-observer-1"
        const val GENERATED_ID = "generated-observer-1"
        const val UNUSED_ID = "unused-id"
        const val INITIAL_CREATED_AT = 10_000L
        const val FIXED_TIME_MILLIS = 99_000L
    }
}
