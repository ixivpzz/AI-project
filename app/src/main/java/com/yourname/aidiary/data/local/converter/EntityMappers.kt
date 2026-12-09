package com.yourname.aidiary.data.local.converter

import com.yourname.aidiary.data.local.entity.ApiConfigEntity
import com.yourname.aidiary.data.local.entity.DiaryEntryEntity
import com.yourname.aidiary.data.local.entity.DiaryWithAssetsRelation
import com.yourname.aidiary.data.local.entity.JobEntity
import com.yourname.aidiary.data.local.entity.SourceAssetEntity
import com.yourname.aidiary.domain.model.ApiConfig
import com.yourname.aidiary.domain.model.ApiProvider
import com.yourname.aidiary.domain.model.AssetKind
import com.yourname.aidiary.domain.model.BackgroundJob
import com.yourname.aidiary.domain.model.DiaryEntry
import com.yourname.aidiary.domain.model.DiaryMood
import com.yourname.aidiary.domain.model.DiaryStatus
import com.yourname.aidiary.domain.model.DiaryWithAssets
import com.yourname.aidiary.domain.model.JobStatus
import com.yourname.aidiary.domain.model.JobType
import com.yourname.aidiary.domain.model.SourceAsset

fun DiaryEntryEntity.toDomain(): DiaryEntry = DiaryEntry(
    id = id,
    localDate = localDate,
    title = title,
    bodyMd = bodyMd,
    mood = DiaryMood.fromWire(mood),
    status = DiaryStatus.fromWire(status) ?: DiaryStatus.DRAFT,
    model = model,
    promptVersion = promptVersion,
    createdAt = createdAt,
    updatedAt = updatedAt,
    deletedAt = deletedAt
)

fun DiaryEntry.toEntity(): DiaryEntryEntity = DiaryEntryEntity(
    id = id,
    localDate = localDate,
    title = title,
    bodyMd = bodyMd,
    mood = mood?.wireValue,
    status = status.wireValue,
    model = model,
    promptVersion = promptVersion,
    createdAt = createdAt,
    updatedAt = updatedAt,
    deletedAt = deletedAt
)

fun SourceAssetEntity.toDomain(): SourceAsset = SourceAsset(
    id = id,
    diaryId = diaryId,
    kind = AssetKind.fromWire(kind) ?: AssetKind.PHOTO,
    uri = uri,
    takenAt = takenAt,
    lat = lat,
    lng = lng,
    ocrText = ocrText,
    caption = caption,
    importance = importance,
    hash = hash
)

fun SourceAsset.toEntity(): SourceAssetEntity = SourceAssetEntity(
    id = id,
    diaryId = diaryId,
    kind = kind.wireValue,
    uri = uri,
    takenAt = takenAt,
    lat = lat,
    lng = lng,
    ocrText = ocrText,
    caption = caption,
    importance = importance,
    hash = hash
)

fun DiaryWithAssetsRelation.toDomain(): DiaryWithAssets = DiaryWithAssets(
    entry = entry.toDomain(),
    assets = assets
        .sortedWith(
            compareBy<SourceAssetEntity> { it.takenAt ?: Long.MAX_VALUE }
                .thenBy { it.id }
        )
        .map { it.toDomain() }
)

fun ApiConfigEntity.toDomain(): ApiConfig = ApiConfig(
    id = id,
    provider = ApiProvider.fromWire(provider) ?: ApiProvider.CUSTOM,
    baseUrl = baseUrl,
    model = model,
    keyAlias = keyAlias,
    createdAt = createdAt
)

fun ApiConfig.toEntity(): ApiConfigEntity = ApiConfigEntity(
    id = id,
    provider = provider.wireValue,
    baseUrl = baseUrl,
    model = model,
    keyAlias = keyAlias,
    createdAt = createdAt
)

fun JobEntity.toDomain(): BackgroundJob = BackgroundJob(
    id = id,
    type = JobType.fromWire(type) ?: JobType.SCAN,
    status = JobStatus.fromWire(status) ?: JobStatus.PENDING,
    payload = payload,
    attempts = attempts,
    lastError = lastError,
    createdAt = createdAt
)

fun BackgroundJob.toEntity(): JobEntity = JobEntity(
    id = id,
    type = type.wireValue,
    status = status.wireValue,
    payload = payload,
    attempts = attempts,
    lastError = lastError,
    createdAt = createdAt
)
