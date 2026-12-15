package vn.nhom2.lokap.data.collab

import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow
import vn.nhom2.lokap.domain.collab.CoverDraft
import vn.nhom2.lokap.domain.collab.TripDraft

@Entity(tableName = "trip_outbox", primaryKeys = ["uid","key"])
data class DraftRow(@Embedded val draft: TripDraft)

@Entity(tableName = "trip_targets", primaryKeys = ["uid","trip"])
data class TargetRow(val uid: String, val trip: String, val joinId: String, val intake: String,
    val stages: String, val zone: String)

// Giữ định danh tệp đã tải nhưng chưa xác nhận ghi, không lưu URL hoặc token vào sổ này.
@Entity(tableName = "trip_orphans", primaryKeys = ["uid","media"])
data class Unlinked(val uid: String, val media: String, val trip: String, val joinId: String)

/** Bìa đã chọn mà máy chủ chưa nhận. Còn lại sau khi tắt app. */
@Entity(tableName = "trip_covers", primaryKeys = ["uid","trip"])
data class CoverRow(val uid: String, @Embedded val draft: CoverDraft)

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

    @Query("SELECT * FROM trip_covers WHERE uid=:uid AND trip=:trip")
    abstract fun cover(uid: String, trip: String): Flow<CoverRow?>
    @Upsert abstract suspend fun hold(row: CoverRow)
    @Query("DELETE FROM trip_covers WHERE uid=:uid AND trip=:trip")
    abstract suspend fun dropCover(uid: String, trip: String)
    @Query("DELETE FROM trip_covers WHERE uid=:uid") protected abstract suspend fun dropCovers(uid: String)

    @Query("DELETE FROM trip_outbox WHERE uid=:uid") protected abstract suspend fun dropDrafts(uid: String)
    @Query("DELETE FROM trip_targets WHERE uid=:uid") protected abstract suspend fun dropTargets(uid: String)
    @Query("DELETE FROM trip_orphans WHERE uid=:uid") protected abstract suspend fun dropOrphans(uid: String)

    @Transaction
    open suspend fun wipe(uid: String) {
        dropDrafts(uid)
        dropTargets(uid)
        dropOrphans(uid)
        dropCovers(uid)
    }

    /** Chặn worker cũ ghi đè thao tác đổi chặng, huỷ hoặc gửi lại. */
    @Transaction
    open suspend fun replace(expected: TripDraft, next: TripDraft?): Boolean {
        val old = find(expected.uid, expected.key) ?: return false
        if (old.draft != expected) return false
        // Chưa rõ máy chủ đã nhận thì không ghi là tệp bỏ đi: ảnh có thể đang hiện trong album.
        if (expected.boundStage != null && !expected.asked && expected.status != vn.nhom2.lokap.domain.collab.DraftStatus.SENT &&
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

@Database(entities=[DraftRow::class,TargetRow::class,Unlinked::class,CoverRow::class], version=3, exportSchema=false)
abstract class CollabDatabase : RoomDatabase() {
    abstract fun dao(): TripDao
}

internal val TRIP_COVERS_3 = object : Migration(2,3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS `trip_covers` (`uid` TEXT NOT NULL, `trip` TEXT NOT NULL, `base` INTEGER NOT NULL, `photo` TEXT NOT NULL, `authorJoin` TEXT NOT NULL, `author` TEXT NOT NULL, PRIMARY KEY(`uid`, `trip`))")
    }
}

/** Dòng cũ không ghi đã gọi publish hay chưa: coi như chưa rõ để còn hỏi lại máy chủ. */
internal val TRIP_OUTBOX_2 = object : Migration(1,2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE trip_outbox ADD COLUMN boundJoin TEXT")
        db.execSQL("ALTER TABLE trip_outbox ADD COLUMN asked INTEGER NOT NULL DEFAULT 0")
        db.execSQL("UPDATE trip_outbox SET boundJoin=joinId, asked=1 WHERE boundStage IS NOT NULL AND status != 'SENT'")
    }
}
