package vn.nhom2.lokap.data.twinshot

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Source
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.tasks.await
import vn.nhom2.lokap.data.remote.toAppException
import vn.nhom2.lokap.domain.model.UsagePurpose
import vn.nhom2.lokap.domain.repository.AppException
import vn.nhom2.lokap.domain.twinshot.TwinEntry
import vn.nhom2.lokap.domain.twinshot.TwinIds
import vn.nhom2.lokap.domain.twinshot.TwinJournalDoc
import vn.nhom2.lokap.domain.twinshot.TwinJournalReader
import vn.nhom2.lokap.domain.twinshot.TwinPair
import vn.nhom2.lokap.domain.twinshot.TwinStanding
import vn.nhom2.lokap.domain.twinshot.TwinUse

/**
 * Cầu nhật ký đôi → Studio (5c). Chỉ đọc, mọi lần gọi đọc SERVER (không cache). Chỉ cặp đang mở mà khoá
 * `twinActive/<uid>` trỏ tới; mục nào cũng phải `done`, đủ hai ảnh; xuất/in chỉ khi cả hai đã đồng ý đúng mục đích
 * (quyết định thuần ở [TwinJournalPlan]). Rules từ chối đọc (liên kết đã đóng, khác generation) = không còn gì.
 */
@Singleton
class FirestoreTwinJournalReader @Inject constructor(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth
) : TwinJournalReader {

    private val reads = Semaphore(4)

    override suspend fun entries(uid: String): Result<List<TwinEntry>> = read {
        val pair = openPair(uid) ?: return@read emptyList()
        val docs = try {
            db.twinPair(pair.id).collection(Tw.JOURNAL).whereEqualTo(Tw.GENERATION, pair.generation).get(Source.SERVER).await().documents
        } catch (e: FirebaseFirestoreException) {
            if (TwinPairOps.denied(e)) return@read emptyList() else throw e
        }
        val journals = docs.mapNotNull { it.toTwinJournal(pair.id) }
        val loaded = coroutineScope { journals.map { j -> async { reads.withPermit { load(uid, pair, j) } } }.awaitAll() }
        TwinJournalPlan.newestFirst(loaded.filterNotNull())
    }

    override suspend fun standing(uid: String, sessionIds: Set<String>, purpose: UsagePurpose): Result<Map<String, TwinStanding>> = read {
        val gone = sessionIds.associateWith { TwinStanding(TwinUse.GONE) }
        val pair = openPair(uid) ?: return@read gone
        coroutineScope {
            sessionIds.map { sid ->
                async {
                    val entry = reads.withPermit {
                        if (TwinIds.parseSessionId(sid) == null) null else journal(pair.id, sid)?.let { load(uid, pair, it) }
                    }
                    sid to TwinJournalPlan.standing(entry, pair.members, purpose)
                }
            }.awaitAll().toMap()
        }
    }

    /** Cặp đang mở của [uid] (khoá → cặp → bạn bè, đọc server); null khi không có hoặc đã đóng. */
    private suspend fun openPair(uid: String): TwinPair? {
        if (auth.currentUser?.uid != uid) throw AppException("Hãy đăng nhập lại", AppException.Reason.NOT_SIGNED_IN)
        val lock = orNull { db.twinLock(uid).get(Source.SERVER).await().toTwinLock() } ?: return null
        if (TwinIds.members(lock.pairId)?.contains(uid) != true) return null
        val pair = orNull { db.twinPair(lock.pairId).get(Source.SERVER).await().toTwinPair() } ?: return null
        val friend = orNull { db.friendship(lock.pairId).get(Source.SERVER).await().toFriendLink() }
        return TwinJournalPlan.openPair(uid, lock, pair, friend)
    }

    private suspend fun journal(pairId: String, sessionId: String): TwinJournalDoc? =
        orNull { db.twinJournal(pairId, sessionId).get(Source.SERVER).await().toTwinJournal(pairId) }

    /** Buổi + hai ảnh (ảnh bên kia chỉ `get`, không listener, CONTRACT §2.8) → mục nhật ký hoặc null. */
    private suspend fun load(me: String, pair: TwinPair, journal: TwinJournalDoc): TwinEntry? {
        val sid = journal.sessionId
        val session = orNull { db.twinSession(pair.id, sid).get(Source.SERVER).await().toTwinSession(pair.id) } ?: return null
        if (!TwinJournalPlan.sessionUsable(me, pair, journal, session)) return null
        val other = pair.other(me)
        val (mine, theirs) = coroutineScope {
            val a = async { orNull { db.twinShot(pair.id, sid, me).get(Source.SERVER).await().toTwinShot(sid) } }
            val b = async { orNull { db.twinShot(pair.id, sid, other).get(Source.SERVER).await().toTwinShot(sid) } }
            a.await() to b.await()
        }
        return TwinJournalPlan.entry(me, pair, journal, session, mine, theirs)
    }

    /** PERMISSION_DENIED (rules: liên kết đóng / khác generation / chưa có quyền) = không có. Lỗi khác ném tiếp. */
    private suspend fun <T> orNull(block: suspend () -> T?): T? = try {
        block()
    } catch (e: FirebaseFirestoreException) {
        if (TwinPairOps.denied(e)) null else throw e
    }

    private suspend fun <T> read(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: AppException) {
        Result.failure(e)
    } catch (e: FirebaseFirestoreException) {
        if (e.code == FirebaseFirestoreException.Code.UNAVAILABLE) Result.failure(AppException("Mất mạng", AppException.Reason.OFFLINE, e))
        else Result.failure(e.toAppException())
    } catch (e: Exception) {
        Result.failure(e.toAppException())
    }
}
