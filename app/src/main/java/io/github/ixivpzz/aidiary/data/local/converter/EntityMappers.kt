package io.github.ixivpzz.aidiary.data.local.converter

import io.github.ixivpzz.aidiary.data.local.entity.ApiConfigEntity
import io.github.ixivpzz.aidiary.data.local.entity.DiaryEntryEntity
import io.github.ixivpzz.aidiary.data.local.entity.DiaryWithAssetsRelation
import io.github.ixivpzz.aidiary.data.local.entity.JobEntity
import io.github.ixivpzz.aidiary.data.local.entity.ObserverEntity
import io.github.ixivpzz.aidiary.data.local.entity.SourceAssetEntity
import io.github.ixivpzz.aidiary.domain.model.ApiConfig
import io.github.ixivpzz.aidiary.domain.model.ApiProvider
import io.github.ixivpzz.aidiary.domain.model.AssetKind
import io.github.ixivpzz.aidiary.domain.model.BackgroundJob
import io.github.ixivpzz.aidiary.domain.model.DiaryEntry
import io.github.ixivpzz.aidiary.domain.model.DiaryMood
import io.github.ixivpzz.aidiary.domain.model.DiaryStatus
import io.github.ixivpzz.aidiary.domain.model.DiaryWithAssets
import io.github.ixivpzz.aidiary.domain.model.JobStatus
import io.github.ixivpzz.aidiary.domain.model.JobType
import io.github.ixivpzz.aidiary.domain.model.KnowScopeCodec
import io.github.ixivpzz.aidiary.domain.model.Observer
import io.github.ixivpzz.aidiary.domain.model.ObserverRelationship
import io.github.ixivpzz.aidiary.domain.model.Perspective
import io.github.ixivpzz.aidiary.domain.model.SourceAsset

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
    deletedAt = deletedAt,
    observerId = observerId,
    perspective = Perspective.fromWire(perspective),
    unknowns = unknowns,
    sourceDiaryId = sourceDiaryId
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
    deletedAt = deletedAt,
    observerId = observerId,
    perspective = perspective.wireValue,
    unknowns = unknowns,
    sourceDiaryId = sourceDiaryId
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

fun ObserverEntity.toDomain(): Observer = Observer(
    id = id,
    name = name,
    identity = identity,
    relationship = ObserverRelationship.fromWire(relationship),
    addressUserAs = addressUserAs.ifBlank { Observer.DEFAULT_ADDRESS_USER_AS },
    selfReference = selfReference,
    tone = tone,
    focus = focus,
    taboo = taboo,
    knowScope = KnowScopeCodec.decode(knowScope),
    sampleText = sampleText,
    isPreset = isPreset != 0,
    teasingDisabled = teasingDisabled != 0,
    createdAt = createdAt,
    deletedAt = deletedAt
)

fun Observer.toEntity(): ObserverEntity = ObserverEntity(
    id = id,
    name = name,
    identity = identity,
    relationship = relationship.wireValue,
    addressUserAs = addressUserAs.ifBlank { Observer.DEFAULT_ADDRESS_USER_AS },
    selfReference = selfReference?.trim()?.takeIf { it.isNotEmpty() },
    tone = tone,
    focus = focus?.trim()?.takeIf { it.isNotEmpty() },
    taboo = taboo?.trim()?.takeIf { it.isNotEmpty() },
    knowScope = KnowScopeCodec.encode(knowScope),
    sampleText = sampleText?.trim()?.takeIf { it.isNotEmpty() },
    isPreset = if (isPreset) 1 else 0,
    teasingDisabled = if (teasingDisabled) 1 else 0,
    createdAt = createdAt,
    deletedAt = deletedAt
)
