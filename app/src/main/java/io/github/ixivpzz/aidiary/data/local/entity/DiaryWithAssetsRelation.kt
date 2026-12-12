package io.github.ixivpzz.aidiary.data.local.entity

import androidx.room.Embedded
import androidx.room.Relation

data class DiaryWithAssetsRelation(
    @Embedded
    val entry: DiaryEntryEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "diary_id"
    )
    val assets: List<SourceAssetEntity>
)
