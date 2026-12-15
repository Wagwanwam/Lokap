package vn.nhom2.lokap.collab

import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import vn.nhom2.lokap.domain.collab.Application
import vn.nhom2.lokap.domain.collab.TripAlbum
import vn.nhom2.lokap.domain.collab.TripHome
import vn.nhom2.lokap.domain.collab.TripInfo
import vn.nhom2.lokap.domain.collab.TripInvite
import vn.nhom2.lokap.domain.collab.TripMember
import vn.nhom2.lokap.domain.collab.TripPhoto
import vn.nhom2.lokap.domain.collab.TripRepository
import vn.nhom2.lokap.domain.collab.TripStage

/** Máy chủ giả: giữ chỗ mã ảnh theo chặng như relay thật, và lỗi mạng trước hoặc sau khi đã ghi. */
class FakeTripRepository(album: TripAlbum?) : TripRepository {
    enum class Failure { BEFORE_SAVE, AFTER_SAVE }

    val albums = MutableStateFlow(album)
    val stored = linkedMapOf<String, String>()
    val paths = mutableListOf<String>()
    val failures = ArrayDeque<Failure?>()
    var gate: CompletableDeferred<Unit>? = null
    var observed = 0
    var pages: StateFlow<Int>? = null
    private val reserved = mutableMapOf<String, String>()

    override fun observe(uid: String, tripId: String, pages: StateFlow<Int>): Flow<TripAlbum?> {
        observed++
        this.pages = pages
        return albums
    }

    override suspend fun contribute(
        uid: String, album: TripAlbum, stage: String, path: String, media: String, taken: Instant?
    ) {
        gate?.await()
        if (stored[media] == stage) return
        check(reserved.getOrPut(media) { stage } == stage) { "Bạn không còn quyền góp ảnh" }
        val failure = failures.removeFirstOrNull()
        if (failure == Failure.BEFORE_SAVE) throw IOException("mất mạng")
        stored[media] = stage
        paths += path
        if (failure == Failure.AFTER_SAVE) throw IOException("mất phản hồi")
    }

    override suspend fun contributed(uid: String, album: TripAlbum, media: String) = media in stored

    var homeResult = TripHome()
    var coverResult = emptyMap<String, String>()
    var coverError: Exception? = null
    override suspend fun home(uid: String) = homeResult
    override suspend fun covers(uid: String, trips: List<String>): Map<String, String> {
        coverError?.let { throw it }
        return coverResult.filterKeys { it in trips }
    }
    override suspend fun save(uid: String, trip: TripInfo, create: Boolean) = Unit
    override suspend fun saveStage(uid: String, t: String, stage: TripStage, create: Boolean) = Unit
    override suspend fun invite(uid: String, t: String, key: String, username: String) = Unit
    var invite: TripInvite? = null
    override suspend fun invitation(uid: String, key: String): TripInvite = invite ?: error("không dùng")
    val joined = mutableListOf<String>()
    override suspend fun join(uid: String, invite: TripInvite) { joined += invite.tripId }
    override suspend fun decide(uid: String, t: String, applicant: Application, approve: Boolean) = Unit
    override suspend fun change(uid: String, t: String, member: TripMember, role: String?) = Unit
    val defaultStages = mutableListOf<String>()
    override suspend fun ensureDefaultStage(uid: String, album: TripAlbum) { defaultStages += album.info.id }
    override suspend fun updatePhoto(uid: String, t: String, photo: TripPhoto, keep: Boolean?) = Unit
}
