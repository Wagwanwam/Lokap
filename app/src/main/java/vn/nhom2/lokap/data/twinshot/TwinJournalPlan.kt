package vn.nhom2.lokap.data.twinshot

import java.time.Instant
import vn.nhom2.lokap.domain.model.ConsentState
import vn.nhom2.lokap.domain.model.UsageConsent
import vn.nhom2.lokap.domain.model.UsagePurpose
import vn.nhom2.lokap.domain.twinshot.FriendLink
import vn.nhom2.lokap.domain.twinshot.TWIN_EXPORT_PURPOSES
import vn.nhom2.lokap.domain.twinshot.TwinConst
import vn.nhom2.lokap.domain.twinshot.TwinEntry
import vn.nhom2.lokap.domain.twinshot.TwinGuards
import vn.nhom2.lokap.domain.twinshot.TwinJournalDoc
import vn.nhom2.lokap.domain.twinshot.TwinLock
import vn.nhom2.lokap.domain.twinshot.TwinPair
import vn.nhom2.lokap.domain.twinshot.TwinPairStatus
import vn.nhom2.lokap.domain.twinshot.TwinPhoto
import vn.nhom2.lokap.domain.twinshot.TwinSession
import vn.nhom2.lokap.domain.twinshot.TwinSessionStatus
import vn.nhom2.lokap.domain.twinshot.TwinShot
import vn.nhom2.lokap.domain.twinshot.TwinStanding
import vn.nhom2.lokap.domain.twinshot.allows
import vn.nhom2.lokap.domain.twinshot.urls
import vn.nhom2.lokap.domain.twinshot.TwinUse

/**
 * Quyết định thuần của nhật ký đôi (5c, CONTRACT §2.6, §5.3), tách khỏi Firestore để test trên JVM.
 * Studio chỉ nhận buổi đã xong, đủ hai ảnh, của cặp đang mở; xuất/in chỉ khi CẢ HAI đã đồng ý đúng mục đích (C08, D10′).
 */
internal object TwinJournalPlan {

    /** Cặp đang mở mà khoá của [me] trỏ tới (cùng generation, còn là bạn như lúc mời); null = không có gì để đọc. */
    fun openPair(me: String, lock: TwinLock?, pair: TwinPair?, friend: FriendLink?): TwinPair? = pair?.takeIf {
        lock != null && lock.pairId == it.id && lock.generation == it.generation && me in it.members &&
            TwinGuards.pairOpen(it, friend)
    }

    /** Giờ chụp đã chỉnh theo giờ server (capturedAtDevice + clockOffsetMs; không có ước lượng thì giữ giờ máy). */
    fun photo(shot: TwinShot): TwinPhoto = TwinPhoto(
        owner = shot.uid,
        url = shot.imageUrl,
        capturedAt = shot.capturedAtDevice.plusMillis(shot.clockOffsetMs ?: 0L),
        utcOffsetMin = shot.utcOffsetMin,
        message = shot.message,
        cityLabel = shot.cityLabel
    )

    /** Đồng ý trong nhật ký → [UsageConsent] (mediaId = sessionId, ownerId = khoá map). Chỉ PRINT / EXPORT_FILE. */
    fun consent(journal: TwinJournalDoc): Map<String, Map<UsagePurpose, UsageConsent>> =
        journal.consent.mapValues { (owner, byPurpose) ->
            byPurpose.filterKeys { it in TWIN_EXPORT_PURPOSES }.mapValues { (purpose, c) ->
                UsageConsent(journal.sessionId, owner, purpose, c.state, c.scopeVersion, c.updatedAt ?: Instant.EPOCH)
            }
        }

    /**
     * Mục nhật ký đọc được cho Studio, hoặc null khi: khác generation / khác cặp, buổi chưa `done`, có người đã rút,
     * thiếu một trong hai ảnh.
     */
    fun entry(
        me: String, pair: TwinPair, journal: TwinJournalDoc, session: TwinSession?, mine: TwinShot?, theirs: TwinShot?
    ): TwinEntry? {
        val s = session?.takeIf { sessionUsable(me, pair, journal, it) } ?: return null
        val other = pair.other(me)
        val my = mine?.takeIf { it.uid == me && it.sessionId == s.id } ?: return null
        val their = theirs?.takeIf { it.uid == other && it.sessionId == s.id } ?: return null
        return TwinEntry(
            sessionId = s.id, pairId = pair.id, day = journal.day, activity = journal.activity, title = journal.title,
            mine = photo(my), theirs = photo(their), consent = consent(journal)
        )
    }

    /** Mục nhật ký + buổi còn hợp lệ (trước khi đọc hai ảnh): cùng cặp, cùng generation, `done`, không ai rút, đủ hai lượt. */
    fun sessionUsable(me: String, pair: TwinPair, journal: TwinJournalDoc, s: TwinSession): Boolean =
        pair.status == TwinPairStatus.ACTIVE && me in pair.members && journal.pairId == pair.id &&
            journal.generation == pair.generation && journal.members.toSet() == pair.members.toSet() &&
            s.id == journal.sessionId && s.pairId == pair.id && s.generation == pair.generation &&
            s.status == TwinSessionStatus.DONE && s.withdrawn.isEmpty() && s.submitted.containsAll(pair.members)

    /** Mới nhất trước: theo ngày, rồi theo giờ chụp của mình. */
    fun newestFirst(entries: List<TwinEntry>): List<TwinEntry> =
        entries.sortedWith(compareByDescending<TwinEntry> { it.day }.thenByDescending { it.mine.capturedAt }.thenByDescending { it.sessionId })

    /** Chỉ trả URL khi buổi vẫn thuộc hai người đang liên kết và đủ quyền cho mục đích này. */
    fun standing(entry: TwinEntry?, members: Collection<String>, purpose: UsagePurpose): TwinStanding = when {
        entry == null || members.toSet() != setOf(entry.mine.owner, entry.theirs.owner) -> TwinStanding(TwinUse.GONE)
        entry.allows(purpose) -> TwinStanding(TwinUse.OK, entry.urls())
        else -> TwinStanding(TwinUse.NEEDS_CONSENT)
    }

    /** Lệnh ghi đồng ý đã thành (đọc lại sau PERMISSION_DENIED / bấm lại): nhánh của [me] đã đúng trạng thái. */
    fun consentIs(journal: TwinJournalDoc?, me: String, purpose: UsagePurpose, granted: Boolean): Boolean {
        val c = journal?.consent?.get(me)?.get(purpose) ?: return false
        return c.scopeVersion == TwinConst.SCOPE_VERSION && c.state == (if (granted) ConsentState.GRANTED else ConsentState.DECLINED)
    }
}
