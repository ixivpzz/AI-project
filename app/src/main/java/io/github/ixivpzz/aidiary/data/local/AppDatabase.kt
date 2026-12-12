package io.github.ixivpzz.aidiary.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import io.github.ixivpzz.aidiary.core.log.SafeLog
import io.github.ixivpzz.aidiary.data.local.dao.ApiConfigDao
import io.github.ixivpzz.aidiary.data.local.dao.DiaryDao
import io.github.ixivpzz.aidiary.data.local.dao.JobDao
import io.github.ixivpzz.aidiary.data.local.dao.ObserverDao
import io.github.ixivpzz.aidiary.data.local.dao.SourceAssetDao
import io.github.ixivpzz.aidiary.data.local.entity.ApiConfigEntity
import io.github.ixivpzz.aidiary.data.local.entity.DiaryEntryEntity
import io.github.ixivpzz.aidiary.data.local.entity.JobEntity
import io.github.ixivpzz.aidiary.data.local.entity.ObserverEntity
import io.github.ixivpzz.aidiary.data.local.entity.SourceAssetEntity
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

@Database(
    entities = [
        DiaryEntryEntity::class,
        SourceAssetEntity::class,
        ApiConfigEntity::class,
        JobEntity::class,
        ObserverEntity::class
    ],
    version = 2,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun diaryDao(): DiaryDao

    abstract fun sourceAssetDao(): SourceAssetDao

    abstract fun apiConfigDao(): ApiConfigDao

    abstract fun jobDao(): JobDao

    abstract fun observerDao(): ObserverDao

    companion object {
        const val DATABASE_NAME = "aidiary_encrypted.db"
        private const val SQLCIPHER_LIB_NAME = "sqlcipher"
        private const val PRAGMA_FOREIGN_KEYS_ON = "PRAGMA foreign_keys=ON"
        private const val TAG = "AppDatabase"

        fun createEncrypted(context: Context, passphrase: ByteArray): AppDatabase {
            require(passphrase.isNotEmpty()) { "Database passphrase must not be empty" }
            try {
                System.loadLibrary(SQLCIPHER_LIB_NAME)
            } catch (error: UnsatisfiedLinkError) {
                SafeLog.e(TAG, "Failed to load native sqlcipher library", error)
                throw IllegalStateException("安全数据库引擎加载失败，无法打开本地存储", error)
            }
            val factory = SupportOpenHelperFactory(passphrase.copyOf())
            return Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                DATABASE_NAME
            )
                .openHelperFactory(factory)
                .addMigrations(*DatabaseMigrations.ALL)
                .addCallback(foreignKeyCallback())
                .build()
        }

        fun createInMemoryForTest(context: Context): AppDatabase = Room.inMemoryDatabaseBuilder(
            context.applicationContext,
            AppDatabase::class.java
        )
            .allowMainThreadQueries()
            .addCallback(foreignKeyCallback())
            .build()

        private fun foreignKeyCallback(): Callback = object : Callback() {
            override fun onOpen(db: SupportSQLiteDatabase) {
                super.onOpen(db)
                db.execSQL(PRAGMA_FOREIGN_KEYS_ON)
            }
        }
    }
}
