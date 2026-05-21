package com.example.syncphoto

import android.content.Context
import androidx.room.*

@Entity(tableName = "sync_history")
data class SyncRecord(
    @PrimaryKey val md5: String,
    val fileName: String,
    val localId: Long = -1, // 新增：记录系统相册中的唯一 ID
    val timestamp: Long = System.currentTimeMillis()
)

@Dao
interface SyncDao {
    @Query("SELECT * FROM sync_history")
    suspend fun getAll(): List<SyncRecord>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(record: SyncRecord)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(records: List<SyncRecord>)

    @Query("SELECT EXISTS(SELECT * FROM sync_history WHERE md5 = :md5)")
    suspend fun exists(md5: String): Boolean

    @Query("SELECT EXISTS(SELECT * FROM sync_history WHERE localId = :localId)")
    suspend fun isLocalIdSynced(localId: Long): Boolean
}

@Database(entities = [SyncRecord::class], version = 2) // 升级版本号到 2
abstract class AppDatabase : RoomDatabase() {
    abstract fun syncDao(): SyncDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "sync_photo_db"
                )
                .fallbackToDestructiveMigration() // 结构变更时自动重建数据库，防止闪退
                .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
