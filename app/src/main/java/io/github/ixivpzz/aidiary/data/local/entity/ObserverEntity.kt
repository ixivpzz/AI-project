package io.github.ixivpzz.aidiary.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import io.github.ixivpzz.aidiary.domain.model.Observer

@Entity(
    tableName = "observer",
    indices = [
        Index(value = ["deleted_at"]),
        Index(value = ["is_preset"])
    ]
)
data class ObserverEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "name")
    val name: String,
    @ColumnInfo(name = "identity")
    val identity: String,
    @ColumnInfo(name = "relationship")
    val relationship: String,
    @ColumnInfo(name = "address_user_as", defaultValue = "'你'")
    val addressUserAs: String = Observer.DEFAULT_ADDRESS_USER_AS,
    @ColumnInfo(name = "self_reference")
    val selfReference: String? = null,
    @ColumnInfo(name = "tone")
    val tone: String,
    @ColumnInfo(name = "focus")
    val focus: String? = null,
    @ColumnInfo(name = "taboo")
    val taboo: String? = null,
    @ColumnInfo(name = "know_scope")
    val knowScope: String,
    @ColumnInfo(name = "sample_text")
    val sampleText: String? = null,
    @ColumnInfo(name = "is_preset", defaultValue = "0")
    val isPreset: Int = 0,
    @ColumnInfo(name = "teasing_disabled", defaultValue = "0")
    val teasingDisabled: Int = 0,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "deleted_at")
    val deletedAt: Long? = null
)
