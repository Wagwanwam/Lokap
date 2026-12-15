package vn.nhom2.lokap.data.collab

import androidx.room.*
import kotlinx.coroutines.flow.Flow
import vn.nhom2.lokap.domain.collab.TripDraft

@Entity(tableName = "trip_outbox", primaryKeys = ["uid","key"])
data class DraftRow(@Embedded val draft: TripDraft)

@Entity(tableName = "trip_targets", primaryKeys = ["uid","trip"])
data class TargetRow(val uid: String, val trip: String, val joinId: String, val intake: String,
    val stages: String, val zone: String)

// Giữ định danh tệp đã tải nhưng chưa xác nhận ghi, không lưu URL hoặc token vào sổ này.
@Entity(tableName = "trip_orphans", primaryKeys = ["uid","media"])
data class Unlinked(val uid: String, val media: String, val trip: String, val joinId: String)

@Dao
abstract class TripDao {
    @Query("SELECT * FROM trip_outbox WHERE uid=:uid AND `key`=:id")
    abstract suspend fun find(uid: String, id: String): DraftRow?

    @Query("SELECT * FROM trip_outbox WHERE uid=:uid ORDER BY imported, batch, position")
    abstract fun watch(uid: String): Flow<List<DraftRow>>

    @Query("SELECT COUNT(*) FROM trip_outbox WHERE uid=:uid AND status != 'SENT'")
    abstract suspend fun count(uid: String): Int

    @Insert abstract suspend fun insert(row: DraftRow)
    @Update protected abstract suspend fun update(row: DraftRow)
    @Delete protected abstract suspend fun delete(row: DraftRow)
    @Upsert protected abstract suspend fun orphan(row: Unlinked)

    @Query("SELECT * FROM trip_targets WHERE uid=:uid")
    abstract fun targets(uid: String): Flow<List<TargetRow>>

    @Upsert abstract suspend fun remember(row: TargetRow)
    @Query("DELETE FROM trip_targets WHERE uid=:uid AND trip=:trip")
    abstract suspend fun forget(uid: String, trip: String)

    /** Chặn worker cũ ghi đè thao tác đổi chặng, huỷ hoặc gửi lại. */
    @Transaction
    open suspend fun replace(expected: TripDraft, next: TripDraft?): Boolean {
        val old = find(expected.uid, expected.key) ?: return false
        if (old.draft != expected) return false
        if (expected.boundStage != null && expected.status != vn.nhom2.lokap.domain.collab.DraftStatus.SENT &&
            (next == null || next.media != expected.media)) {
            orphan(Unlinked(expected.uid,expected.media,expected.trip,expected.joinId))
        }
        if (next == null) delete(old) else {
            require(next.uid == expected.uid && next.key == expected.key)
            update(DraftRow(next))
        }
        return true
    }
}

@Database(entities=[DraftRow::class,TargetRow::class,Unlinked::class], version=1, exportSchema=false)
abstract class CollabDatabase : RoomDatabase() {
    abstract fun dao(): TripDao
}
