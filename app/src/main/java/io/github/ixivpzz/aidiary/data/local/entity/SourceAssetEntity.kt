package io.github.ixivpzz.aidiary.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "source_asset",
    foreignKeys = [
        ForeignKey(
            entity = DiaryEntryEntity::class,
            parentColumns = ["id"],
            childColumns = ["diary_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["diary_id"]),
        Index(value = ["hash"])
    ]
)
data class SourceAssetEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "diary_id")
    val diaryId: String,
    @ColumnInfo(name = "kind")
    val kind: String,
    @ColumnInfo(name = "uri")
    val uri: String,
    @ColumnInfo(name = "taken_at")
    val takenAt: Long? = null,
    @ColumnInfo(name = "lat")
    val lat: Double? = null,
    @ColumnInfo(name = "lng")
    val lng: Double? = null,
    @ColumnInfo(name = "ocr_text")
    val ocrText: String? = null,
    @ColumnInfo(name = "caption")
    val caption: String? = null,
    @ColumnInfo(name = "importance", defaultValue = "0")
    val importance: Int = 0,
    @ColumnInfo(name = "hash")
    val hash: String? = null
)
