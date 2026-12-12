package io.github.ixivpzz.aidiary.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Explicit Room migrations preserving all existing encrypted diaries.
 * Never use fallbackToDestructiveMigration.
 */
object DatabaseMigrations {
    val MIGRATION_1_2: Migration = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `observer` (
                    `id` TEXT NOT NULL,
                    `name` TEXT NOT NULL,
                    `identity` TEXT NOT NULL,
                    `relationship` TEXT NOT NULL,
                    `address_user_as` TEXT NOT NULL DEFAULT '你',
                    `self_reference` TEXT,
                    `tone` TEXT NOT NULL,
                    `focus` TEXT,
                    `taboo` TEXT,
                    `know_scope` TEXT NOT NULL,
                    `sample_text` TEXT,
                    `is_preset` INTEGER NOT NULL DEFAULT 0,
                    `teasing_disabled` INTEGER NOT NULL DEFAULT 0,
                    `created_at` INTEGER NOT NULL,
                    `deleted_at` INTEGER,
                    PRIMARY KEY(`id`)
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_observer_deleted_at` ON `observer` (`deleted_at`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_observer_is_preset` ON `observer` (`is_preset`)")
            db.execSQL("ALTER TABLE `diary_entry` ADD COLUMN `observer_id` TEXT")
            db.execSQL("ALTER TABLE `diary_entry` ADD COLUMN `perspective` TEXT NOT NULL DEFAULT 'first'")
            db.execSQL("ALTER TABLE `diary_entry` ADD COLUMN `unknowns` TEXT")
            db.execSQL("ALTER TABLE `diary_entry` ADD COLUMN `source_diary_id` TEXT")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_diary_entry_observer_id` ON `diary_entry` (`observer_id`)")
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_diary_entry_source_diary_id` ON `diary_entry` (`source_diary_id`)"
            )
        }
    }

    val ALL: Array<Migration> = arrayOf(MIGRATION_1_2)
}
