package vn.nhom2.lokap.collab

import java.io.IOException
import java.time.Instant
import vn.nhom2.lokap.domain.collab.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import vn.nhom2.lokap.domain.model.ConsentState
import vn.nhom2.lokap.domain.collab.Application
import vn.nhom2.lokap.domain.collab.HistoryRequest
import vn.nhom2.lokap.domain.collab.TripAlbum
import vn.nhom2.lokap.domain.collab.TripHome
import vn.nhom2.lokap.domain.collab.TripInfo
import vn.nhom2.lokap.domain.collab.TripInvite
import vn.nhom2.lokap.domain.collab.TripMember
import vn.nhom2.lokap.domain.collab.TripPhoto
import vn.nhom2.lokap.domain.collab.TripRepository
import vn.nhom2.lokap.domain.collab.TripStage

/** Máy chủ giả: giữ chỗ mã ảnh theo chặng như relay thật, và lỗi mạng trước hoặc sau khi đã ghi. */
class FakeTripRepository(album: TripAlbum?) : TripRepository, TripQueue, TripTransfer {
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

    val outbox = MutableStateFlow<List<TripDraft>>(emptyList())
    private val targets = MutableStateFlow<List<TripTarget>>(emptyList())
    private var failure: Failure? = null
    fun row(key: String) = outbox.value.first { it.key == key }
    private fun save(row: TripDraft) {
        outbox.value = outbox.value.filterNot { it.key == row.key } + row
    }
    override fun drafts(uid: String) = outbox
    override fun targets(uid: String) = targets
    override suspend fun remember(uid: String, target: TripTarget?, trip: String) {
        targets.value = listOfNotNull(target)
    }
    override suspend fun count() = outbox.value.count { it.status != DraftStatus.SENT }
    override suspend fun prepare(uid: String, key: String, path: String, target: TripTarget?): TripDraft =
        outbox.value.find { it.key == key } ?: TripDraft(uid,key,"","","","",path).also(::save)

    override suspend fun enqueue(uid: String, key: String, target: TripTarget, stage: String, taken: Long?,
        batch: String, position: Int) {
        save(row(key).resend(target,stage,taken,batch,position))
    }
    override suspend fun stop(uid: String, key: String, discard: Boolean): Boolean {
        if (TripDelivery(this).settle(row(key),::save).status == DraftStatus.SENT) return false
        if (discard) outbox.value = outbox.value.filterNot { it.key == key }
        else save(row(key).copy(status=DraftStatus.LOCAL))
        return true
    }
    override suspend fun toggle(uid: String, info: TripInfo) {
        albums.value = albums.value?.copy(info=info.copy(locked=!info.locked))
    }
    val offers = mutableListOf<TripMember?>()
    val answers = mutableListOf<Boolean>()
    override suspend fun offer(uid: String, t: String, to: TripMember?) { offers += to }
    override suspend fun answer(uid: String, t: String, accept: Boolean) { answers += accept }
    override suspend fun close(uid: String, t: String) {
        albums.value = albums.value?.let { it.copy(info=it.info.copy(locked=true,closed=true)) }
    }
    private val held = MutableStateFlow<Map<String, CoverDraft>>(emptyMap())
    val ballots = mutableMapOf<String, String>()
    val printAsks = mutableListOf<Int>()
    val printAnswers = mutableListOf<Pair<Int, ConsentState>>()
    var coverFailure: Failure? = null
    override fun cover(uid: String, trip: String) = held.map { it["$uid/$trip"] }
    override suspend fun holdCover(uid: String, trip: String, draft: CoverDraft?) {
        held.value = if (draft == null) held.value - "$uid/$trip" else held.value + ("$uid/$trip" to draft)
    }
    /** Người khác vừa lưu bìa mới. */
    fun coverBy(uid: String, photo: TripPhoto) {
        albums.value = albums.value?.let {
            val next = it.info.cover + 1
            it.copy(info=it.info.copy(cover=next),cover=TripCover(next,photo,uid))
        }
    }
    override suspend fun saveCover(uid: String, draft: CoverDraft): CoverState {
        val album = checkNotNull(albums.value)
        if (coverFailure == Failure.BEFORE_SAVE) throw IOException("mất mạng")
        if (album.info.cover != draft.base) return draft.against(album.info.cover,album.cover)
        coverBy(uid,album.photos.first { it.id == draft.photo })
        if (coverFailure == Failure.AFTER_SAVE) throw IOException("mất phản hồi")
        return CoverState.SAVED
    }
    override suspend fun votes(uid: String, album: TripAlbum) = ballots.toMap()
    override suspend fun vote(uid: String, album: TripAlbum, photo: TripPhoto?) {
        if (photo == null) ballots -= album.me.joinId else ballots[album.me.joinId] = photo.id
    }
    override suspend fun askPrint(uid: String, t: String, cover: TripCover) { printAsks += cover.version }
    override suspend fun answerPrint(uid: String, t: String, version: Int, state: ConsentState) { printAnswers += version to state }
    suspend fun deliver(key: String, valid: () -> Boolean = { true }) =
        TripDelivery(this).run(row(key),valid) { save(it) }

    override suspend fun gate(d: TripDraft) = TripGate.OPEN
    override suspend fun contributed(d: TripDraft) = d.media in stored
    override suspend fun upload(d: TripDraft, valid: () -> Boolean): String {
        gate?.await()
        check(reserved.getOrPut(d.media) { d.stage } == d.stage)
        failure = failures.removeFirstOrNull()
        if (failure == Failure.BEFORE_SAVE) throw IOException("mất mạng")
        return "url"
    }
    override suspend fun publish(d: TripDraft) {
        stored[d.media] = d.stage
        paths += d.path
        if (failure == Failure.AFTER_SAVE) throw IOException("mất phản hồi")
    }

    var homeResult = TripHome()
    var coverResult = emptyMap<String, String>()
    var coverError: Exception? = null
    override suspend fun home(uid: String) = homeResult
    override suspend fun covers(uid: String, albums: List<TripInfo>): Map<String, String> {
        coverError?.let { throw it }
        return coverResult.filterKeys { id -> albums.any { it.id == id } }
    }
    override suspend fun save(uid: String, trip: TripInfo, create: Boolean) = Unit
    override suspend fun saveStage(uid: String, t: String, stage: TripStage, create: Boolean) = Unit
    val defaultStages = mutableListOf<String>()
    override suspend fun ensureDefaultStage(uid: String, info: TripInfo) { defaultStages += info.id }
    val invitesUntil = mutableListOf<Instant>()
    override suspend fun invite(uid: String, t: String, key: String, username: String, expires: Instant) { invitesUntil += expires }
    var invite: TripInvite? = null
    override suspend fun invitation(uid: String, key: String): TripInvite = checkNotNull(invite)
    override suspend fun revoke(uid: String, key: String) = Unit
    val joined = mutableListOf<String>()
    override suspend fun join(uid: String, invite: TripInvite) { joined += invite.tripId }
    override suspend fun decide(uid: String, t: String, applicant: Application, approve: Boolean) = Unit
    override suspend fun change(uid: String, t: String, member: TripMember, role: String?) = Unit
    override suspend fun history(uid: String, t: String, request: HistoryRequest, recipient: String, dismiss: Boolean) = Unit
    override suspend fun grant(uid: String, t: String, photo: TripPhoto, recipient: TripMember, allow: Boolean) = Unit
    override suspend fun updatePhoto(uid: String, t: String, photo: TripPhoto, keep: Boolean?) = Unit
}
