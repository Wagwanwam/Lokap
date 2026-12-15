package vn.nhom2.lokap.data.twinshot

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import java.time.Instant
import kotlinx.coroutines.flow.Flow
import vn.nhom2.lokap.domain.twinshot.TwinPendingShot
import vn.nhom2.lokap.domain.twinshot.TwinPendingState
import vn.nhom2.lokap.domain.twinshot.TwinSentShot

/**
 * `twinshot.db` (CONTRACT §5.4), tách khỏi LokapDatabase. Mọi truy vấn lọc theo `ownerUid`:
 * đổi tài khoản trên cùng máy không thấy ảnh/nhắc của người trước.
 */
@Entity(tableName = "twin_pending_shots")
data class PendingShotEntity(
    @PrimaryKey val requestId: String,
    val ownerUid: String,
    val pairId: String,
    val generation: Long,
    val sessionId: String,
    val filePath: String,
    val capturedAtDeviceMs: Long,
    val clockOffsetMs: Long?,
    val utcOffsetMin: Int,
    val message: String,
    val cityLabel: String?,
    val state: String,
    val imageUrl: String?,
    val attempt: Int,
    val createdAt: Long,
    val updatedAt: Long
)

@Entity(tableName = "twin_sent_shots", primaryKeys = ["ownerUid", "sessionId"])
data class SentShotEntity(
    val ownerUid: String,
    val sessionId: String,
    val pairId: String,
    val generation: Long,
    val requestId: String,
    val imageUrl: String,
    val localPath: String?,
    val capturedAtMs: Long,
    val sentAt: Long,
    val withdrawn: Boolean
)

/** Nhắc trước bao lâu, theo uid, chỉ trên máy (D5). */
@Entity(tableName = "twin_prefs")
data class TwinPrefEntity(@PrimaryKey val ownerUid: String, val reminderLeadMin: Int)

@Entity(tableName = "twin_reminders", primaryKeys = ["ownerUid", "sessionId"])
data class ReminderEntity(val ownerUid: String, val sessionId: String, val pairId: String, val generation: Long, val fireAt: Long)

@Dao
interface TwinPendingDao {
    @Query("SELECT * FROM twin_pending_shots WHERE ownerUid = :ownerUid AND sessionId = :sessionId ORDER BY createdAt")
    fun observe(ownerUid: String, sessionId: String): Flow<List<PendingShotEntity>>

    @Query("SELECT * FROM twin_pending_shots WHERE requestId = :requestId AND ownerUid = :ownerUid")
    suspend fun get(requestId: String, ownerUid: String): PendingShotEntity?

    @Upsert
    suspend fun upsert(row: PendingShotEntity)

    @Query("DELETE FROM twin_pending_shots WHERE requestId = :requestId AND ownerUid = :ownerUid")
    suspend fun delete(requestId: String, ownerUid: String)

    // Worker không được tạo lại hàng vừa huỷ hoặc đổi BLOCKED về QUEUED khi mất liên kết.
    @Query("""UPDATE twin_pending_shots SET state = 'UPLOADING', attempt = :attempt, imageUrl = :url, updatedAt = :updatedAt
        WHERE requestId = :requestId AND ownerUid = :ownerUid AND state IN ('QUEUED', 'UPLOADING')""")
    suspend fun uploading(requestId: String, ownerUid: String, attempt: Int, url: String?, updatedAt: Long): Int

    @Query("""UPDATE twin_pending_shots SET state = :state, updatedAt = :updatedAt
        WHERE requestId = :requestId AND ownerUid = :ownerUid AND state IN ('QUEUED', 'UPLOADING')""")
    suspend fun setState(requestId: String, ownerUid: String, state: String, updatedAt: Long): Int

    @Query("UPDATE twin_pending_shots SET state = :state, updatedAt = :updatedAt WHERE ownerUid = :ownerUid AND pairId = :pairId AND state IN ('QUEUED', 'UPLOADING')")
    suspend fun blockPair(ownerUid: String, pairId: String, state: String, updatedAt: Long)

    @Query("SELECT * FROM twin_pending_shots WHERE ownerUid = :ownerUid")
    suspend fun all(ownerUid: String): List<PendingShotEntity>

    @Query("DELETE FROM twin_pending_shots WHERE ownerUid = :ownerUid")
    suspend fun wipe(ownerUid: String)
}

@Dao
interface TwinSentDao {
    @Query("SELECT * FROM twin_sent_shots WHERE ownerUid = :ownerUid ORDER BY sentAt DESC")
    fun observe(ownerUid: String): Flow<List<SentShotEntity>>

    @Upsert
    suspend fun upsert(row: SentShotEntity)

    @Query("UPDATE twin_sent_shots SET withdrawn = 1 WHERE ownerUid = :ownerUid AND sessionId = :sessionId")
    suspend fun markWithdrawn(ownerUid: String, sessionId: String)

    @Query("SELECT * FROM twin_sent_shots WHERE ownerUid = :ownerUid")
    suspend fun all(ownerUid: String): List<SentShotEntity>

    @Query("DELETE FROM twin_sent_shots WHERE ownerUid = :ownerUid")
    suspend fun wipe(ownerUid: String)
}

@Dao
interface TwinPrefDao {
    @Query("SELECT * FROM twin_prefs WHERE ownerUid = :ownerUid")
    suspend fun get(ownerUid: String): TwinPrefEntity?

    @Upsert
    suspend fun upsert(row: TwinPrefEntity)

    @Query("DELETE FROM twin_prefs WHERE ownerUid = :ownerUid")
    suspend fun wipe(ownerUid: String)
}

@Dao
interface TwinReminderDao {
    @Query("SELECT * FROM twin_reminders WHERE ownerUid = :ownerUid")
    suspend fun all(ownerUid: String): List<ReminderEntity>

    @Query("SELECT * FROM twin_reminders WHERE ownerUid = :ownerUid AND pairId = :pairId")
    suspend fun forPair(ownerUid: String, pairId: String): List<ReminderEntity>

    @Upsert
    suspend fun upsertAll(rows: List<ReminderEntity>)

    @Query("DELETE FROM twin_reminders WHERE ownerUid = :ownerUid AND sessionId = :sessionId")
    suspend fun delete(ownerUid: String, sessionId: String)

    @Transaction
    suspend fun replaceAll(ownerUid: String, rows: List<ReminderEntity>) {
        wipe(ownerUid)
        upsertAll(rows.filter { it.ownerUid == ownerUid })
    }

    @Query("DELETE FROM twin_reminders WHERE ownerUid = :ownerUid AND pairId = :pairId")
    suspend fun deletePair(ownerUid: String, pairId: String)

    @Query("DELETE FROM twin_reminders WHERE ownerUid = :ownerUid")
    suspend fun wipe(ownerUid: String)
}

@Database(
    entities = [PendingShotEntity::class, SentShotEntity::class, TwinPrefEntity::class, ReminderEntity::class],
    version = 1,
    exportSchema = false
)
abstract class TwinShotDatabase : RoomDatabase() {
    abstract fun pendingDao(): TwinPendingDao
    abstract fun sentDao(): TwinSentDao
    abstract fun prefDao(): TwinPrefDao
    abstract fun reminderDao(): TwinReminderDao
}

internal fun PendingShotEntity.toPending(): TwinPendingShot? {
    val state = TwinPendingState.of(state) ?: return null
    return TwinPendingShot(
    requestId = requestId, ownerUid = ownerUid, pairId = pairId, generation = generation, sessionId = sessionId,
    filePath = filePath, capturedAtDeviceMs = capturedAtDeviceMs, clockOffsetMs = clockOffsetMs, utcOffsetMin = utcOffsetMin,
    message = message, cityLabel = cityLabel, state = state, imageUrl = imageUrl,
    attempt = attempt, createdAt = Instant.ofEpochMilli(createdAt), updatedAt = Instant.ofEpochMilli(updatedAt)
    )
}

internal fun SentShotEntity.toSent(): TwinSentShot = TwinSentShot(
    ownerUid = ownerUid, sessionId = sessionId, pairId = pairId, generation = generation, requestId = requestId,
    imageUrl = imageUrl, localPath = localPath, capturedAt = Instant.ofEpochMilli(capturedAtMs),
    sentAt = Instant.ofEpochMilli(sentAt), withdrawn = withdrawn
)
