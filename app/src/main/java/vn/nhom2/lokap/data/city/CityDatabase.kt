package vn.nhom2.lokap.data.city

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import vn.nhom2.lokap.domain.city.Edition
import vn.nhom2.lokap.domain.city.HistoryContent
import vn.nhom2.lokap.domain.city.HistoryDraft
import vn.nhom2.lokap.domain.city.YearKind
import vn.nhom2.lokap.domain.city.YearSpan

/**
 * Nháp tư liệu chỉ nằm trên máy (`city.db`), tách khỏi LokapDatabase để không đổi schema của nhóm.
 * Mọi truy vấn lọc theo [ownerUid]: đổi tài khoản trên cùng máy không thấy nháp của người trước.
 */
@Entity(tableName = "history_drafts")
data class HistoryDraftEntity(
    @PrimaryKey val id: String,
    val ownerUid: String,
    val landmarkId: String,
    val landmarkName: String,
    val imagePath: String,
    val yearKind: String,
    val yearFrom: Int?,
    val yearTo: Int?,
    val angle: String,
    val story: String,
    val originalAuthor: String,
    val source: String,
    val edition: String,
    val allowReshoot: Boolean,
    val updatedAt: Long
)

@Dao
interface CityDraftDao {
    @Query("SELECT * FROM history_drafts WHERE ownerUid = :ownerUid ORDER BY updatedAt DESC")
    fun observe(ownerUid: String): Flow<List<HistoryDraftEntity>>

    @Query("SELECT * FROM history_drafts WHERE id = :id AND ownerUid = :ownerUid")
    suspend fun get(id: String, ownerUid: String): HistoryDraftEntity?

    @Upsert
    suspend fun upsert(draft: HistoryDraftEntity)

    @Query("DELETE FROM history_drafts WHERE id = :id AND ownerUid = :ownerUid")
    suspend fun delete(id: String, ownerUid: String)
}

@Database(entities = [HistoryDraftEntity::class], version = 1, exportSchema = false)
abstract class CityDatabase : RoomDatabase() {
    abstract fun draftDao(): CityDraftDao
}

internal fun HistoryDraftEntity.toDraft() = HistoryDraft(
    id = id, ownerUid = ownerUid, landmarkId = landmarkId, landmarkName = landmarkName, imagePath = imagePath,
    content = HistoryContent(
        years = YearSpan(YearKind.of(yearKind), yearFrom, yearTo),
        angle = angle, story = story, originalAuthor = originalAuthor, source = source,
        edition = Edition.of(edition), allowReshoot = allowReshoot
    ),
    updatedAt = updatedAt
)

internal fun HistoryDraft.toEntity() = HistoryDraftEntity(
    id = id, ownerUid = ownerUid, landmarkId = landmarkId, landmarkName = landmarkName, imagePath = imagePath,
    yearKind = content.years.kind.wire, yearFrom = content.years.from, yearTo = content.years.to,
    angle = content.angle, story = content.story, originalAuthor = content.originalAuthor, source = content.source,
    edition = content.edition.wire, allowReshoot = content.allowReshoot, updatedAt = updatedAt
)
