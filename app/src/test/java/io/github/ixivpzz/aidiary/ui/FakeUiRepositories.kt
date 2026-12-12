package io.github.ixivpzz.aidiary.ui

import io.github.ixivpzz.aidiary.domain.model.DiaryEntry
import io.github.ixivpzz.aidiary.domain.model.DiaryWithAssets
import io.github.ixivpzz.aidiary.domain.model.SourceAsset
import io.github.ixivpzz.aidiary.domain.repository.AssetRepository
import io.github.ixivpzz.aidiary.domain.repository.DiaryRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

class FakeDiaryRepository(initialItems: List<DiaryWithAssets> = emptyList()) : DiaryRepository {
    private val store = MutableStateFlow(initialItems.associateBy { it.entry.id })

    fun setItems(items: List<DiaryWithAssets>) {
        store.value = items.associateBy { it.entry.id }
    }

    fun snapshot(id: String): DiaryWithAssets? = store.value[id]

    override fun observeTimeline(): Flow<List<DiaryWithAssets>> = store.map { it.values.toList() }

    override fun observeDiary(id: String): Flow<DiaryWithAssets?> = store.map { it[id] }

    override suspend fun getDiary(id: String): DiaryWithAssets? = store.value[id]

    override suspend fun getDiaryByDate(localDate: String): DiaryWithAssets? =
        store.value.values.firstOrNull { it.entry.localDate == localDate }

    override suspend fun upsertDiary(entry: DiaryEntry) {
        val existingAssets = store.value[entry.id]?.assets.orEmpty()
        store.value = store.value + (entry.id to DiaryWithAssets(entry, existingAssets))
    }

    override suspend fun saveDiaryWithAssets(entry: DiaryEntry, assets: List<SourceAsset>) {
        store.value = store.value + (entry.id to DiaryWithAssets(entry, assets))
    }

    override suspend fun deleteDiary(id: String) {
        store.value = store.value - id
    }

    override suspend fun deleteAllDiaries() {
        store.value = emptyMap()
    }
}

class FakeAssetRepository : AssetRepository {
    private val assets = MutableStateFlow<List<SourceAsset>>(emptyList())

    override fun observeAssetsForDiary(diaryId: String): Flow<List<SourceAsset>> =
        assets.map { list -> list.filter { it.diaryId == diaryId } }

    override suspend fun getAssetsForDiary(diaryId: String): List<SourceAsset> =
        assets.value.filter { it.diaryId == diaryId }

    override suspend fun upsertAssets(assets: List<SourceAsset>) {
        this.assets.value = (this.assets.value + assets).distinctBy { it.id }
    }

    override suspend fun updateOcrText(assetId: String, ocrText: String?) = Unit

    override suspend fun updateCaption(assetId: String, caption: String?) = Unit

    override suspend fun findByHash(hash: String): SourceAsset? = assets.value.firstOrNull { it.hash == hash }

    override suspend fun deleteAssetsForDiary(diaryId: String) {
        assets.value = assets.value.filterNot { it.diaryId == diaryId }
    }

    override suspend fun clearLocalCache() = Unit
}
