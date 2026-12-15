package vn.nhom2.lokap.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * Cache bài đăng trên máy (Room · SQLite): feed mở ra là có ngay, bài chờ gửi không mất khi tắt app.
 * Firestore vẫn là nguồn chính: mỗi lần làm mới sẽ ghi đè các bài đã gửi (SENT).
 */
@Entity(tableName = "posts")
data class PostEntity(
    @PrimaryKey val id: String,
    val authorId: String,
    val authorUsername: String,
    val authorDisplayName: String,
    val authorAvatarUrl: String?,
    /** public_id của ảnh trên Cloudinary (rỗng khi chưa upload xong). */
    val imagePath: String,
    /** Ảnh trên máy (bài của mình): hiện ngay, không cần tải lại. */
    val localImagePath: String?,
    /** URL https của ảnh trên Cloudinary. */
    val remoteImageUrl: String?,
    val caption: String?,
    val audience: String,
    val locationLevel: String,
    val provinceCode: String?,
    val provinceName: String?,
    val wardCode: String?,
    val wardName: String?,
    val placeId: String?,
    val placeName: String?,
    val landmarkId: String?,
    val displayLat: Double?,
    val displayLng: Double?,
    val takenAt: Long,
    val publicVisibleAt: Long?,
    val createdAt: Long,
    val reactionsJson: String,
    val myReaction: String?,
    /** PENDING / SENT / FAILED, hoặc DELETING khi chờ máy chủ xác nhận xoá. */
    val sendState: String,
    val inFriendFeed: Boolean,
    val inPublicFeed: Boolean,
    /** Tham số chỉ dùng lúc upload bài chờ gửi. */
    val pendingDelayDays: Int = 0,
    val pendingRecipientId: String? = null,
    /** Toạ độ gốc chờ ghi vào posts/{id}/private/location; xoá khỏi máy sau khi gửi xong. */
    val pendingExactLat: Double? = null,
    val pendingExactLng: Double? = null,
    val pendingAccuracyM: Float? = null,
    /** Voice kèm ảnh: file trên máy (đang gửi), URL Cloudinary (đã gửi) và độ dài. */
    val localAudioPath: String? = null,
    val remoteAudioUrl: String? = null,
    val audioDurationMs: Long? = null
)

data class PendingDelete(val id: String, val authorId: String)

@Dao
interface PostDao {
    @Query("SELECT * FROM posts WHERE inFriendFeed = 1 AND sendState != 'DELETING' ORDER BY createdAt DESC")
    fun observeFriendFeed(): Flow<List<PostEntity>>

    @Query("SELECT * FROM posts WHERE inPublicFeed = 1 AND sendState != 'DELETING' ORDER BY publicVisibleAt DESC, createdAt DESC")
    fun observePublicFeed(): Flow<List<PostEntity>>

    /** Mốc hiện công khai của bài cũ nhất trong feed Khám phá (ms), để tải trang cũ hơn. */
    @Query("SELECT MIN(publicVisibleAt) FROM posts WHERE inPublicFeed = 1")
    suspend fun oldestPublicFeedVisibleAt(): Long?

    @Query("SELECT * FROM posts WHERE id = :id")
    fun observeById(id: String): Flow<PostEntity?>

    @Query("SELECT * FROM posts WHERE authorId = :authorId AND sendState != 'DELETING' ORDER BY createdAt DESC")
    fun observeByAuthor(authorId: String): Flow<List<PostEntity>>

    /** Ảnh của một địa danh (chỉ bài public mới gắn được địa danh). */
    @Query("SELECT * FROM posts WHERE landmarkId = :landmarkId AND audience = 'PUBLIC' AND sendState != 'DELETING' ORDER BY createdAt DESC")
    fun observeByLandmark(landmarkId: String): Flow<List<PostEntity>>

    /** Ảnh công khai đã gửi của một tỉnh / phường (album vùng). */
    @Query(
        "SELECT * FROM posts WHERE audience = 'PUBLIC' AND sendState = 'SENT' AND " +
            "((:ward = 0 AND provinceCode = :code) OR (:ward = 1 AND wardCode = :code)) ORDER BY takenAt DESC"
    )
    fun observeByRegion(code: String, ward: Boolean): Flow<List<PostEntity>>

    /** Chỉ đối soát cửa sổ PUBLIC đã tải đủ từ server. Không động tới ảnh đang gửi hoặc hẹn giờ. */
    @Query(
        "SELECT id FROM posts WHERE audience = 'PUBLIC' AND sendState = 'SENT' AND authorId != :me " +
            "AND publicVisibleAt <= :cutoff AND " +
            "((:ward = 0 AND provinceCode = :code) OR (:ward = 1 AND wardCode = :code))"
    )
    suspend fun publishedRegionIds(code: String, ward: Boolean, me: String, cutoff: Long): List<String>

    @Query("DELETE FROM posts WHERE id IN (:ids) AND sendState = 'SENT'")
    suspend fun deleteSentByIds(ids: List<String>)

    @Transaction
    suspend fun deleteStaleByRegion(code: String, ward: Boolean, me: String, cutoff: Long, keepIds: List<String>) {
        // Một bài gắn địa danh có thể vẫn còn cờ feed cũ dù server đã xoá. Không giữ chỉ vì các cờ đó.
        // Chia nhỏ để album lớn không chạm giới hạn số tham số của SQLite.
        val stale = publishedRegionIds(code, ward, me, cutoff) - keepIds.toSet()
        stale.chunked(500).forEach { deleteSentByIds(it) }
    }

    @Query("SELECT id FROM posts WHERE authorId = :authorId AND sendState = 'SENT' AND createdAt < :before")
    suspend fun sentIdsByAuthorBefore(authorId: String, before: Long): List<String>

    /** Đã có đủ lịch sử bài của mình: bài gửi trước [before] mà server không còn thì bỏ (chia nhỏ theo giới hạn SQLite). */
    @Transaction
    suspend fun deleteStaleOwnPosts(authorId: String, before: Long, keepIds: List<String>) {
        val stale = sentIdsByAuthorBefore(authorId, before) - keepIds.toSet()
        stale.chunked(500).forEach { deleteSentByIds(it) }
    }

    @Query("SELECT * FROM posts WHERE id = :id")
    suspend fun getById(id: String): PostEntity?

    @Query("SELECT * FROM posts WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<String>): List<PostEntity>

    /** Ảnh đăng lại (tab Bạn bè, tab Đăng lại ở Hồ sơ): thứ tự do bên gọi sắp. */
    @Query("SELECT * FROM posts WHERE id IN (:ids) AND sendState != 'DELETING'")
    fun observeByIds(ids: List<String>): Flow<List<PostEntity>>

    @Query("SELECT * FROM posts WHERE sendState = 'PENDING'")
    suspend fun getPending(): List<PostEntity>

    /** File ảnh tạm còn được bài nào dùng (đang gửi / gửi lỗi chờ thử lại). */
    @Query("SELECT localImagePath FROM posts WHERE localImagePath IS NOT NULL")
    suspend fun localImagePaths(): List<String>

    /** File voice tạm còn được bài nào dùng (cùng thư mục với ảnh tạm). */
    @Query("SELECT localAudioPath FROM posts WHERE localAudioPath IS NOT NULL")
    suspend fun localAudioPaths(): List<String>

    @Query("SELECT id FROM posts WHERE authorId = :authorId AND sendState = 'DELETING'")
    suspend fun pendingDeletes(authorId: String): List<String>

    @Query("SELECT id, authorId FROM posts WHERE sendState = 'DELETING'")
    suspend fun allPendingDeletes(): List<PendingDelete>

    @Query("SELECT COUNT(*) FROM posts WHERE authorId = :authorId AND sendState IN ('PENDING', 'FAILED')")
    suspend fun unsentCount(authorId: String): Int

    /** File voice của bài chờ gửi đã mất: bỏ đường dẫn, giữ độ dài để biết bài từng có voice. */
    @Query("UPDATE posts SET localAudioPath = NULL WHERE id = :id AND sendState = 'PENDING' AND remoteAudioUrl IS NULL")
    suspend fun markVoiceLost(id: String)

    /** Người dùng chọn gửi lại sau khi mất voice: gửi ảnh không kèm voice. */
    @Query("UPDATE posts SET audioDurationMs = NULL, localAudioPath = NULL WHERE id = :id AND sendState = 'FAILED'")
    suspend fun dropVoice(id: String)

    @Upsert
    suspend fun upsert(item: PostEntity)

    @Upsert
    suspend fun upsertAll(items: List<PostEntity>)

    /** Không cho lần làm mới feed ghi đè bài đang được worker xử lý hoặc đang chờ xoá. */
    @Transaction
    suspend fun cacheServerPosts(items: List<PostEntity>) {
        if (items.isEmpty()) return
        val busy = getByIds(items.map { it.id }).filter { it.sendState != "SENT" }.mapTo(HashSet()) { it.id }
        upsertAll(items.filterNot { it.id in busy })
    }

    @Query("UPDATE posts SET myReaction = :reaction, reactionsJson = :counts WHERE id = :id AND sendState = 'SENT'")
    suspend fun updateReactions(id: String, reaction: String?, counts: String)

    @Transaction
    suspend fun updateLandmark(item: PostEntity) {
        val current = getById(item.id) ?: return
        if (current.sendState != "SENT") return
        upsert(current.copy(
            landmarkId = item.landmarkId, locationLevel = item.locationLevel,
            provinceCode = item.provinceCode, provinceName = item.provinceName,
            wardCode = item.wardCode, wardName = item.wardName,
            placeId = item.placeId, placeName = item.placeName,
            displayLat = item.displayLat, displayLng = item.displayLng
        ))
    }

    @Query("UPDATE posts SET caption = :caption WHERE id = :id AND sendState != 'DELETING'")
    suspend fun updateCaption(id: String, caption: String?)

    @Query("UPDATE posts SET sendState = 'FAILED' WHERE id = :id AND sendState = 'PENDING'")
    suspend fun failPending(id: String)

    @Query(
        "UPDATE posts SET sendState = 'SENT', imagePath = :publicId, remoteImageUrl = :url, " +
            "publicVisibleAt = COALESCE(:visibleAt, publicVisibleAt), localImagePath = NULL, " +
            "pendingExactLat = NULL, pendingExactLng = NULL, pendingAccuracyM = NULL, " +
            "remoteAudioUrl = :audioUrl, localAudioPath = NULL, " +
            "audioDurationMs = CASE WHEN :audioUrl IS NULL THEN NULL ELSE audioDurationMs END " +
            "WHERE id = :id AND sendState = 'PENDING'"
    )
    suspend fun markSent(id: String, publicId: String, url: String?, visibleAt: Long?, audioUrl: String?)

    @Query("UPDATE posts SET sendState = :state WHERE id = :id")
    suspend fun updateSendState(id: String, state: String)

    /** Bài đã gửi không còn trong feed Bạn bè của server thì bỏ cờ (giữ bài đang gửi của mình). */
    @Query("UPDATE posts SET inFriendFeed = 0 WHERE sendState = 'SENT' AND id NOT IN (:keepIds)")
    suspend fun clearFriendFlagExcept(keepIds: List<String>)

    @Query("UPDATE posts SET inPublicFeed = 0 WHERE id NOT IN (:keepIds)")
    suspend fun clearPublicFlagExcept(keepIds: List<String>)

    /** Bài đã bị xoá/ẩn trên server thì bỏ khỏi máy (bài riêng gửi mình không hiện ở hồ sơ nên giữ lại). */
    @Query(
        "DELETE FROM posts WHERE sendState = 'SENT' AND authorId = :authorId " +
            "AND audience != 'DIRECT' AND id NOT IN (:keepIds)"
    )
    suspend fun deleteStaleByAuthor(authorId: String, keepIds: List<String>)

    /** Ảnh hẹn giờ chưa thuộc kết quả truy vấn công khai. */
    @Query(
        "DELETE FROM posts WHERE landmarkId = :landmarkId AND sendState = 'SENT' AND authorId != :me " +
            "AND audience = 'PUBLIC' AND publicVisibleAt <= :cutoff AND id NOT IN (:keepIds)"
    )
    suspend fun deleteStaleByLandmark(landmarkId: String, me: String, cutoff: Long, keepIds: List<String>)

    @Query("DELETE FROM posts WHERE id = :id AND sendState = 'SENT'")
    suspend fun deleteSentById(id: String)

    @Query("DELETE FROM posts WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM posts WHERE authorId = :authorId")
    suspend fun deleteByAuthor(authorId: String)

    @Query("DELETE FROM posts")
    suspend fun clearAll()

    /** Bài của [authorId] chưa lên server (đang chờ hoặc gửi lỗi); hỏi trước khi đăng xuất (mục 17). */
    @Query("SELECT COUNT(*) FROM posts WHERE sendState IN ('PENDING','FAILED') AND authorId = :authorId")
    suspend fun countUnsent(authorId: String): Int
}

// v2: chuyển sang Firestore + Cloudinary (đổi cột ảnh, thêm toạ độ chờ gửi). Cache nên xoá bảng cũ là đủ.
// v3: voice kèm ảnh. Thêm cột (không xoá bảng) để giữ bài đang chờ gửi.
@Database(entities = [PostEntity::class], version = 3, exportSchema = false)
abstract class LokapDatabase : RoomDatabase() {
    abstract fun postDao(): PostDao

    companion object {
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE posts ADD COLUMN localAudioPath TEXT")
                db.execSQL("ALTER TABLE posts ADD COLUMN remoteAudioUrl TEXT")
                db.execSQL("ALTER TABLE posts ADD COLUMN audioDurationMs INTEGER")
            }
        }
    }
}
