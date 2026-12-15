package vn.nhom2.lokap.data.studio

import androidx.room.*
import kotlinx.coroutines.flow.Flow

/** Sách riêng. [anchor], [anchorDay], [every], [start] là lịch chụp lại của mẫu 06. */
@Entity(tableName = "books", primaryKeys = ["uid","id"])
data class BookRow(val uid: String, val id: String, val title: String, val template: Int, val version: Int,
    val updatedAt: Long, val anchor: String? = null, val anchorDay: String? = null, val every: String? = null,
    val start: String? = null)

/** Không bao giờ sửa dòng đã có. */
@Entity(tableName = "versions", primaryKeys = ["uid","book","number"])
data class VersionRow(val uid: String, val book: String, val number: Int, val content: String, val at: Long)

/** [day] và [at] là lúc chụp, null khi ảnh không ghi. */
@Entity(tableName = "photos", primaryKeys = ["uid","id"], indices = [Index("uid","book")])
data class PhotoRow(val uid: String, val id: String, val book: String, val day: String?, val at: Long?,
    val width: Int, val height: Int)

/** Bản đang sửa, của cả sách riêng và sách nhóm. */
@Entity(tableName = "drafts", primaryKeys = ["uid","book"])
data class BookDraftRow(val uid: String, val book: String, val base: Int, val content: String)

@Dao
abstract class StudioDao {
    @Query("SELECT * FROM books WHERE uid=:uid") abstract fun books(uid: String): Flow<List<BookRow>>
    @Query("SELECT * FROM books WHERE uid=:uid AND id=:id") abstract suspend fun book(uid: String, id: String): BookRow?
    @Query("SELECT content FROM versions WHERE uid=:uid AND book=:book AND number=:number")
    abstract suspend fun content(uid: String, book: String, number: Int): String?
    @Insert protected abstract suspend fun insert(row: BookRow)
    @Insert protected abstract suspend fun insert(row: VersionRow)
    @Update protected abstract suspend fun update(row: BookRow)

    @Transaction
    open suspend fun create(row: BookRow, content: String) {
        insert(row)
        insert(VersionRow(row.uid,row.id,row.version,content,row.updatedAt))
    }

    /** null là đã ghi bản [base]+1, khác null là số bản hiện có. */
    @Transaction
    open suspend fun advance(uid: String, id: String, base: Int, title: String, template: Int, content: String, now: Long): Int? {
        val row = checkNotNull(book(uid,id)) { "Sách đã bị xoá" }
        if (row.version != base) return row.version
        update(row.copy(title=title,template=template,version=base+1,updatedAt=now))
        insert(VersionRow(uid,id,base+1,content,now))
        return null
    }

    @Query("UPDATE books SET anchor=:anchor, anchorDay=:anchorDay, every=:every, start=:start WHERE uid=:uid AND id=:id")
    abstract suspend fun plan(uid: String, id: String, anchor: String, anchorDay: String, every: String?, start: String)

    @Query("SELECT * FROM photos WHERE uid=:uid AND book=:book ORDER BY at IS NULL, at, rowid")
    abstract fun photos(uid: String, book: String): Flow<List<PhotoRow>>
    @Query("SELECT DISTINCT book FROM photos WHERE uid=:uid AND book NOT IN (SELECT id FROM books WHERE uid=:uid)")
    abstract suspend fun strays(uid: String): List<String>
    @Insert abstract suspend fun insert(row: PhotoRow)

    @Query("SELECT * FROM drafts WHERE uid=:uid AND book=:book") abstract suspend fun draft(uid: String, book: String): BookDraftRow?
    @Upsert abstract suspend fun keep(row: BookDraftRow)
    @Query("DELETE FROM drafts WHERE uid=:uid AND book=:book") abstract suspend fun drop(uid: String, book: String)

    @Query("DELETE FROM books WHERE uid=:uid AND id=:book") protected abstract suspend fun dropBook(uid: String, book: String)
    @Query("DELETE FROM versions WHERE uid=:uid AND book=:book") protected abstract suspend fun dropVersions(uid: String, book: String)
    @Query("DELETE FROM photos WHERE uid=:uid AND book=:book") protected abstract suspend fun dropPhotos(uid: String, book: String)
    @Transaction
    open suspend fun delete(uid: String, book: String) {
        dropBook(uid,book)
        dropVersions(uid,book)
        dropPhotos(uid,book)
        drop(uid,book)
    }

    @Query("DELETE FROM books WHERE uid=:uid") protected abstract suspend fun wipeBooks(uid: String)
    @Query("DELETE FROM versions WHERE uid=:uid") protected abstract suspend fun wipeVersions(uid: String)
    @Query("DELETE FROM photos WHERE uid=:uid") protected abstract suspend fun wipePhotos(uid: String)
    @Query("DELETE FROM drafts WHERE uid=:uid") protected abstract suspend fun wipeDrafts(uid: String)
    @Transaction
    open suspend fun wipe(uid: String) {
        wipeBooks(uid)
        wipeVersions(uid)
        wipePhotos(uid)
        wipeDrafts(uid)
    }
}

@Database(entities = [BookRow::class,VersionRow::class,PhotoRow::class,BookDraftRow::class], version = 1, exportSchema = false)
abstract class StudioDatabase : RoomDatabase() {
    abstract fun dao(): StudioDao
}
