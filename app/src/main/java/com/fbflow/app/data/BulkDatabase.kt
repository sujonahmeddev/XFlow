package com.fbflow.app.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(
  tableName = "bulk_queue_items",
  indices = [
    Index(value = ["emailNormalized"], unique = true),
    Index(value = ["clientNumber"]),
  ],
)
data class BulkQueueItemEntity(
  @PrimaryKey val id: String,
  val clientNumber: Int,
  val batchId: String,
  val email: String,
  val emailNormalized: String,
  val displayName: String,
  val username: String,
  val birthYear: Int,
  val birthMonth: Int,
  val birthDay: Int,
  val creationDateDay: String,
  val encryptedPasswordBlob: String,
  val queueStatus: String,
  val otpStatus: String,
  val accountCreationStatus: String,
  val profileSetupStatus: String,
  val twoFactorSetupStatus: String,
  val linkedClientId: String? = null,
  val lastError: String = "",
  val failReason: String = "",
  val encryptedPhoneBlob: String = "",
  val retryCount: Int = 0,
  val nextRetryAtMillis: Long = 0L,
  val lastStepTimestamp: Long = 0L,
  val createdAtMillis: Long = System.currentTimeMillis(),
  val updatedAtMillis: Long = System.currentTimeMillis(),
)

@Entity(tableName = "bulk_run_logs")
data class BulkRunLogEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0L,
  val timestampMillis: Long = System.currentTimeMillis(),
  val clientNumber: Int = 0,
  val level: String = "INFO",
  val message: String,
)

@Entity(
  tableName = "client_account_meta",
  indices = [
    Index(value = ["emailNormalized"]),
  ],
)
data class ClientMetaEntity(
  @PrimaryKey val clientId: String,
  val email: String = "",
  val emailNormalized: String = "",
  val encryptedPasswordBlob: String = "",
  val creationDateDay: String = "",
  val accountStatus: String = ClientAccountStatus.CREATED.name,
  val profileSetupStatus: String = SetupCompletionStatus.PENDING.name,
  val twoFactorSetupStatus: String = SetupCompletionStatus.PENDING.name,
  val encryptedTotpSecretBlob: String = "",
  val bio: String = "",
  val profilePictureUri: String = "",
  val uid: String = "",
  val encryptedCookieBlob: String = "",
  val createdAtMillis: Long = System.currentTimeMillis(),
  val updatedAtMillis: Long = System.currentTimeMillis(),
)

@Dao
interface BulkQueueDao {
  @Query("SELECT * FROM bulk_queue_items ORDER BY clientNumber ASC, createdAtMillis ASC")
  fun observeAll(): Flow<List<BulkQueueItemEntity>>

  @Query("SELECT * FROM bulk_queue_items ORDER BY clientNumber ASC, createdAtMillis ASC")
  suspend fun getAllOnce(): List<BulkQueueItemEntity>

  @Query("SELECT * FROM bulk_queue_items WHERE id = :id LIMIT 1")
  suspend fun getById(id: String): BulkQueueItemEntity?

  @Query("SELECT * FROM bulk_queue_items WHERE emailNormalized = :emailNormalized LIMIT 1")
  suspend fun getByEmail(emailNormalized: String): BulkQueueItemEntity?

  @Query("SELECT * FROM bulk_queue_items WHERE queueStatus = 'READY' ORDER BY clientNumber ASC LIMIT 1")
  suspend fun getNextReady(): BulkQueueItemEntity?

  @Query("SELECT COALESCE(MAX(clientNumber), 0) FROM bulk_queue_items")
  suspend fun getMaxClientNumber(): Int

  @Insert(onConflict = OnConflictStrategy.ABORT)
  suspend fun insertAll(items: List<BulkQueueItemEntity>)

  @Update
  suspend fun update(item: BulkQueueItemEntity)

  @Query("DELETE FROM bulk_queue_items WHERE id = :id")
  suspend fun deleteById(id: String)

  @Query("DELETE FROM bulk_queue_items WHERE queueStatus = 'COMPLETED' OR queueStatus = 'CANCELLED'")
  suspend fun clearFinished()

  @Query("DELETE FROM bulk_queue_items")
  suspend fun clearAll()

  @Query("UPDATE bulk_queue_items SET queueStatus = 'PAUSED', updatedAtMillis = :now WHERE queueStatus = 'READY' OR queueStatus = 'PROCESSING'")
  suspend fun pauseActiveItems(now: Long)

  @Query("UPDATE bulk_queue_items SET queueStatus = 'READY', updatedAtMillis = :now WHERE queueStatus = 'PAUSED'")
  suspend fun resumePausedItems(now: Long)

  @Query("UPDATE bulk_queue_items SET queueStatus = 'PAUSED', updatedAtMillis = :now WHERE queueStatus = 'PROCESSING' OR queueStatus = 'VERIFYING'")
  suspend fun recoverInterruptedItems(now: Long)
}

@Dao
interface BulkRunLogDao {
  @Query("SELECT * FROM bulk_run_logs ORDER BY timestampMillis DESC, id DESC LIMIT 150")
  fun observeRecent(): Flow<List<BulkRunLogEntity>>

  @Insert
  suspend fun insert(entry: BulkRunLogEntity)

  @Query("DELETE FROM bulk_run_logs")
  suspend fun clearAll()
}

@Dao
interface ClientMetaDao {
  @Query("SELECT * FROM client_account_meta ORDER BY createdAtMillis ASC")
  fun observeAll(): Flow<List<ClientMetaEntity>>

  @Query("SELECT * FROM client_account_meta WHERE clientId = :clientId LIMIT 1")
  suspend fun getById(clientId: String): ClientMetaEntity?

  @Query("SELECT * FROM client_account_meta WHERE emailNormalized = :emailNormalized LIMIT 1")
  suspend fun getByEmail(emailNormalized: String): ClientMetaEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsert(entity: ClientMetaEntity)

  @Query("DELETE FROM client_account_meta WHERE clientId = :clientId")
  suspend fun deleteById(clientId: String)
}

@Database(
  entities = [BulkQueueItemEntity::class, ClientMetaEntity::class, BulkRunLogEntity::class],
  version = 3,
  exportSchema = false,
)
abstract class XFlowBulkDatabase : RoomDatabase() {
  abstract fun bulkQueueDao(): BulkQueueDao

  abstract fun clientMetaDao(): ClientMetaDao

  abstract fun bulkRunLogDao(): BulkRunLogDao

  companion object {
    const val DB_NAME = "xflow_bulk.db"

    val MIGRATION_1_2 =
      object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
          db.execSQL("ALTER TABLE client_account_meta ADD COLUMN uid TEXT NOT NULL DEFAULT ''")
          db.execSQL("ALTER TABLE client_account_meta ADD COLUMN encryptedCookieBlob TEXT NOT NULL DEFAULT ''")
        }
      }

    val MIGRATION_2_3 =
      object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
          db.execSQL("ALTER TABLE bulk_queue_items ADD COLUMN failReason TEXT NOT NULL DEFAULT ''")
          db.execSQL("ALTER TABLE bulk_queue_items ADD COLUMN encryptedPhoneBlob TEXT NOT NULL DEFAULT ''")
          db.execSQL("ALTER TABLE bulk_queue_items ADD COLUMN nextRetryAtMillis INTEGER NOT NULL DEFAULT 0")
          db.execSQL("ALTER TABLE bulk_queue_items ADD COLUMN lastStepTimestamp INTEGER NOT NULL DEFAULT 0")
          db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS bulk_run_logs (
              id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
              timestampMillis INTEGER NOT NULL,
              clientNumber INTEGER NOT NULL,
              level TEXT NOT NULL,
              message TEXT NOT NULL
            )
            """.trimIndent(),
          )
        }
      }

    @Volatile private var instance: XFlowBulkDatabase? = null

    fun getInstance(context: Context): XFlowBulkDatabase {
      return instance
        ?: synchronized(this) {
          instance
            ?: Room.databaseBuilder(
                context.applicationContext,
                XFlowBulkDatabase::class.java,
                DB_NAME,
              )
              .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
              .enableMultiInstanceInvalidation()
              .fallbackToDestructiveMigrationOnDowngrade(dropAllTables = true)
              .build()
              .also { instance = it }
        }
    }
  }
}
