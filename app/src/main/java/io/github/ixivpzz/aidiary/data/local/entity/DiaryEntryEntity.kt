package io.github.ixivpzz.aidiary.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "diary_entry",
    indices = [
        Index(value = ["local_date"]),
        Index(value = ["deleted_at"])
    ]
)
data class DiaryEntryEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "local_date")
    val localDate: String,
    @ColumnInfo(name = "title")
    val title: String?,
    @ColumnInfo(name = "body_md")
    val bodyMd: String,
    @ColumnInfo(name = "mood")
    val mood: String?,
    @ColumnInfo(name = "status")
    val status: String,
    @ColumnInfo(name = "model")
    val model: String?,
    @ColumnInfo(name = "prompt_version")
    val promptVersion: Int,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
    @ColumnInfo(name = "deleted_at")
    val deletedAt: Long? = null
)
