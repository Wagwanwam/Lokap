package vn.nhom2.lokap.data.twinshot

import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import vn.nhom2.lokap.domain.model.ConsentState
import vn.nhom2.lokap.domain.model.UsagePurpose
import vn.nhom2.lokap.domain.twinshot.FriendLink
import vn.nhom2.lokap.domain.twinshot.TwinActivity
import vn.nhom2.lokap.domain.twinshot.TwinConsent
import vn.nhom2.lokap.domain.twinshot.TwinConst
import vn.nhom2.lokap.domain.twinshot.TwinEndReason
import vn.nhom2.lokap.domain.twinshot.TwinIds
import vn.nhom2.lokap.domain.twinshot.TwinJournalDoc
import vn.nhom2.lokap.domain.twinshot.TwinLock
import vn.nhom2.lokap.domain.twinshot.TwinMode
import vn.nhom2.lokap.domain.twinshot.TwinOverride
import vn.nhom2.lokap.domain.twinshot.TwinOverrideStatus
import vn.nhom2.lokap.domain.twinshot.TwinPair
import vn.nhom2.lokap.domain.twinshot.TwinPairStatus
import vn.nhom2.lokap.domain.twinshot.TwinRepeat
import vn.nhom2.lokap.domain.twinshot.TwinSchedule
import vn.nhom2.lokap.domain.twinshot.TwinScheduleStatus
import vn.nhom2.lokap.domain.twinshot.TwinSession
import vn.nhom2.lokap.domain.twinshot.TwinSessionStatus
import vn.nhom2.lokap.domain.twinshot.TwinShot
import vn.nhom2.lokap.domain.twinshot.TwinTerms

/** Tên trường + đường dẫn TwinShot trên Firestore (CONTRACT §1). Mọi doc mới ghi ĐỦ khoá (kể cả null). */
internal object Tw {
    const val ACTIVE = "twinActive"
    const val PAIRS = "twinPairs"
    const val SCHEDULES = "schedules"
    const val OVERRIDES = "overrides"
    const val SESSIONS = "sessions"
    const val SHOTS = "shots"
    const val JOURNAL = "journal"
    const val CLOCK = "twinClock"
    const val FRIENDSHIPS = "friendships"
    const val USERS = "users"
    const val NOTIFICATIONS = "notifications"

    // twinActive
    const val PAIR_ID = "pairId"
    const val GENERATION = "generation"

    // twinPairs
    const val MEMBERS = "members"
    const val INVITER_ID = "inviterId"
    const val STATUS = "status"
    const val FRIEND_SINCE = "friendSince"
    const val SCOPE_VERSION = "scopeVersion"
    const val INVITED_AT = "invitedAt"
    const val ACCEPTED_AT = "acceptedAt"
    const val ENDED_AT = "endedAt"
    const val ENDED_BY = "endedBy"
    const val END_REASON = "endReason"

    // schedules / overrides
    const val ACTIVITY = "activity"
    const val TITLE = "title"
    const val PROMPT = "prompt"
    const val MODE = "mode"
    const val START_LOCAL = "startLocal"
    const val ZONE_ID = "zoneId"
    const val START_AT = "startAt"
    const val DURATION_MIN = "durationMin"
    const val RELAY_HOURS = "relayHours"
    const val REPEAT = "repeat"
    const val VERSION = "version"
    const val PROPOSED_BY = "proposedBy"
    const val AWAITING = "awaiting"
    const val ACCEPTED_VERSION = "acceptedVersion"
    const val REPLACES = "replaces"
    const val FROM_DAY = "fromDay"
    const val END_DAY = "endDay"
    const val REPLACED_BY = "replacedBy"
    const val CREATED_AT = "createdAt"
    const val UPDATED_AT = "updatedAt"
    const val UPDATED_BY = "updatedBy"
    const val CANCELLED = "cancelled"

    // sessions
    const val SCHEDULE_VERSION = "scheduleVersion"
    const val WINDOW_SEC = "windowSec"
    const val DEADLINE = "deadline"
    const val READY = "ready"
    const val ARMED_AT = "armedAt"
    const val SUBMITTED = "submitted"
    const val WITHDRAWN = "withdrawn"
    const val SWITCH_VOTES = "switchVotes"

    // shots
    const val IMAGE_URL = "imageUrl"
    const val IMAGE_PUBLIC_ID = "imagePublicId"
    const val CAPTURED_AT_DEVICE = "capturedAtDevice"
    const val CLOCK_OFFSET_MS = "clockOffsetMs"
    const val UTC_OFFSET_MIN = "utcOffsetMin"
    const val SUBMITTED_AT = "submittedAt"
    const val MESSAGE = "message"
    const val CITY_LABEL = "cityLabel"

    // twinClock
    const val AT = "at"

    // journal
    const val DAY = "day"
    const val EXPORT_CONSENT = "exportConsent"
    const val CONSENT_STATE = "state"

    // friendships (giống Fs)
    const val F_STATUS = "status"
    const val F_ACCEPTED = "accepted"
    const val F_ACCEPTED_AT = "acceptedAt"

    /** `yyyy-MM-ddTHH:mm` đúng 16 ký tự (rules twinLocal). */
    private val LOCAL = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")
    fun local(value: LocalDateTime): String = value.format(LOCAL)
    fun parseLocal(value: String?): LocalDateTime? =
        value?.takeIf { it.length == 16 }?.let { runCatching { LocalDateTime.parse(it, LOCAL) }.getOrNull() }

    fun zone(value: String?): ZoneId? = value?.let {
        try { ZoneId.of(it) } catch (_: DateTimeException) { null }
    }

    fun ts(instant: Instant): Timestamp = Timestamp(instant.epochSecond, instant.nano)
    val S: FieldValue get() = FieldValue.serverTimestamp()
}

// ---------------------------------------------------------------- đường dẫn

internal fun FirebaseFirestore.twinLock(uid: String): DocumentReference = collection(Tw.ACTIVE).document(uid)
internal fun FirebaseFirestore.twinPair(pairId: String): DocumentReference = collection(Tw.PAIRS).document(pairId)
internal fun FirebaseFirestore.twinSchedule(pairId: String, scheduleId: String): DocumentReference =
    twinPair(pairId).collection(Tw.SCHEDULES).document(scheduleId)
internal fun FirebaseFirestore.twinOverride(pairId: String, scheduleId: String, dayKey: String): DocumentReference =
    twinSchedule(pairId, scheduleId).collection(Tw.OVERRIDES).document(dayKey)
internal fun FirebaseFirestore.twinSession(pairId: String, sessionId: String): DocumentReference =
    twinPair(pairId).collection(Tw.SESSIONS).document(sessionId)
internal fun FirebaseFirestore.twinShot(pairId: String, sessionId: String, uid: String): DocumentReference =
    twinSession(pairId, sessionId).collection(Tw.SHOTS).document(uid)
internal fun FirebaseFirestore.twinJournal(pairId: String, sessionId: String): DocumentReference =
    twinPair(pairId).collection(Tw.JOURNAL).document(sessionId)
internal fun FirebaseFirestore.twinClock(uid: String): DocumentReference = collection(Tw.CLOCK).document(uid)
internal fun FirebaseFirestore.friendship(pairId: String): DocumentReference = collection(Tw.FRIENDSHIPS).document(pairId)
internal fun FirebaseFirestore.notice(recipient: String, id: String): DocumentReference =
    collection(Tw.USERS).document(recipient).collection(Tw.NOTIFICATIONS).document(id)

// ---------------------------------------------------------------- đọc

private fun DocumentSnapshot.instant(field: String): Instant? =
    getTimestamp(field, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.toInstant()

private fun DocumentSnapshot.int(field: String): Int? = (get(field) as? Number)?.toInt()
private fun DocumentSnapshot.long(field: String): Long? = (get(field) as? Number)?.toLong()

internal fun DocumentSnapshot.toTwinLock(): TwinLock? {
    if (!exists()) return null
    val pairId = getString(Tw.PAIR_ID) ?: return null
    val generation = long(Tw.GENERATION) ?: return null
    return TwinLock(pairId, generation)
}

internal fun DocumentSnapshot.toTwinPair(): TwinPair? {
    if (!exists()) return null
    val members = (get(Tw.MEMBERS) as? List<*>)?.filterIsInstance<String>()?.takeIf { it.size == 2 } ?: return null
    return TwinPair(
        id = id,
        members = members,
        inviterId = getString(Tw.INVITER_ID) ?: return null,
        status = TwinPairStatus.of(getString(Tw.STATUS)) ?: return null,
        generation = long(Tw.GENERATION) ?: return null,
        friendSince = getTimestamp(Tw.FRIEND_SINCE)?.toDate()?.toInstant(),
        invitedAt = instant(Tw.INVITED_AT),
        acceptedAt = instant(Tw.ACCEPTED_AT),
        endedAt = instant(Tw.ENDED_AT),
        endedBy = getString(Tw.ENDED_BY),
        endReason = TwinEndReason.of(getString(Tw.END_REASON))
    )
}

internal fun DocumentSnapshot.toFriendLink(): FriendLink? {
    if (!exists()) return null
    return FriendLink(getString(Tw.F_STATUS) == Tw.F_ACCEPTED, getTimestamp(Tw.F_ACCEPTED_AT)?.toDate()?.toInstant())
}

internal fun DocumentSnapshot.toTwinSchedule(pairId: String): TwinSchedule? {
    if (!exists()) return null
    val terms = TwinTerms(
        activity = TwinActivity.of(getString(Tw.ACTIVITY)) ?: return null,
        title = getString(Tw.TITLE) ?: return null,
        prompt = getString(Tw.PROMPT) ?: return null,
        mode = TwinMode.of(getString(Tw.MODE)) ?: return null,
        startLocal = Tw.parseLocal(getString(Tw.START_LOCAL)) ?: return null,
        zoneId = Tw.zone(getString(Tw.ZONE_ID)) ?: return null,
        durationMin = int(Tw.DURATION_MIN) ?: return null,
        relayHours = int(Tw.RELAY_HOURS) ?: return null,
        repeat = TwinRepeat.of(getString(Tw.REPEAT)) ?: return null
    )
    return TwinSchedule(
        id = id,
        pairId = pairId,
        generation = long(Tw.GENERATION) ?: return null,
        terms = terms,
        startAt = getTimestamp(Tw.START_AT)?.toDate()?.toInstant() ?: return null,
        version = int(Tw.VERSION) ?: return null,
        proposedBy = getString(Tw.PROPOSED_BY) ?: return null,
        awaiting = getString(Tw.AWAITING) ?: return null,
        acceptedVersion = int(Tw.ACCEPTED_VERSION),
        status = TwinScheduleStatus.of(getString(Tw.STATUS)) ?: return null,
        replaces = getString(Tw.REPLACES),
        fromDay = getString(Tw.FROM_DAY)?.let(TwinIds::parseDay),
        endDay = getString(Tw.END_DAY)?.let(TwinIds::parseDay),
        replacedBy = getString(Tw.REPLACED_BY),
        updatedBy = getString(Tw.UPDATED_BY)
    )
}

internal fun DocumentSnapshot.toTwinOverride(scheduleId: String): TwinOverride? {
    if (!exists()) return null
    val day = TwinIds.parseDay(id) ?: return null
    return TwinOverride(
        scheduleId = scheduleId,
        day = day,
        startLocal = Tw.parseLocal(getString(Tw.START_LOCAL)),
        startAt = getTimestamp(Tw.START_AT)?.toDate()?.toInstant(),
        cancelled = getBoolean(Tw.CANCELLED) ?: return null,
        version = int(Tw.VERSION) ?: return null,
        proposedBy = getString(Tw.PROPOSED_BY) ?: return null,
        awaiting = getString(Tw.AWAITING) ?: return null,
        acceptedVersion = int(Tw.ACCEPTED_VERSION),
        status = TwinOverrideStatus.of(getString(Tw.STATUS)) ?: return null
    )
}

internal fun DocumentSnapshot.toTwinSession(pairId: String): TwinSession? {
    if (!exists()) return null
    val (scheduleId, day) = TwinIds.parseSessionId(id) ?: return null
    val ready = (get(Tw.READY) as? Map<*, *>).orEmpty().mapNotNull { (k, v) ->
        val at = (v as? Timestamp)?.toDate()?.toInstant() ?: return@mapNotNull null
        (k as? String)?.let { it to at }
    }.toMap()
    fun flags(field: String): Set<String> =
        (get(field) as? Map<*, *>).orEmpty().filter { it.value == true }.keys.filterIsInstance<String>().toSet()
    val votes = (get(Tw.SWITCH_VOTES) as? Map<*, *>).orEmpty().mapNotNull { (k, v) ->
        val mode = TwinMode.of(v as? String) ?: return@mapNotNull null
        (k as? String)?.let { it to mode }
    }.toMap()
    return TwinSession(
        id = id,
        pairId = pairId,
        scheduleId = scheduleId,
        day = day,
        generation = long(Tw.GENERATION) ?: return null,
        scheduleVersion = int(Tw.SCHEDULE_VERSION) ?: return null,
        activity = TwinActivity.of(getString(Tw.ACTIVITY)) ?: return null,
        title = getString(Tw.TITLE) ?: return null,
        mode = TwinMode.of(getString(Tw.MODE)) ?: return null,
        windowSec = int(Tw.WINDOW_SEC) ?: TwinConst.WINDOW_SEC,
        startAt = getTimestamp(Tw.START_AT)?.toDate()?.toInstant() ?: return null,
        durationMin = int(Tw.DURATION_MIN) ?: return null,
        relayHours = int(Tw.RELAY_HOURS) ?: return null,
        deadline = getTimestamp(Tw.DEADLINE)?.toDate()?.toInstant() ?: return null,
        ready = ready,
        // Giờ arm chỉ tin khi đã có giá trị server thật (§2.4): không ước lượng giờ chờ ghi.
        armedAt = getTimestamp(Tw.ARMED_AT, DocumentSnapshot.ServerTimestampBehavior.NONE)?.toDate()?.toInstant(),
        submitted = flags(Tw.SUBMITTED),
        withdrawn = flags(Tw.WITHDRAWN),
        switchVotes = votes,
        status = TwinSessionStatus.of(getString(Tw.STATUS)) ?: return null
    )
}

internal fun DocumentSnapshot.toTwinShot(sessionId: String): TwinShot? {
    if (!exists()) return null
    return TwinShot(
        uid = id,
        sessionId = sessionId,
        imageUrl = getString(Tw.IMAGE_URL) ?: return null,
        imagePublicId = getString(Tw.IMAGE_PUBLIC_ID) ?: return null,
        capturedAtDevice = getTimestamp(Tw.CAPTURED_AT_DEVICE)?.toDate()?.toInstant() ?: return null,
        clockOffsetMs = long(Tw.CLOCK_OFFSET_MS),
        utcOffsetMin = int(Tw.UTC_OFFSET_MIN) ?: return null,
        submittedAt = instant(Tw.SUBMITTED_AT),
        message = getString(Tw.MESSAGE).orEmpty(),
        cityLabel = getString(Tw.CITY_LABEL)
    )
}

internal fun DocumentSnapshot.toTwinJournal(pairId: String): TwinJournalDoc? {
    if (!exists()) return null
    val day = getString(Tw.DAY)?.let(TwinIds::parseDay) ?: return null
    val consent = (get(Tw.EXPORT_CONSENT) as? Map<*, *>).orEmpty().mapNotNull { (owner, purposes) ->
        val byPurpose = (purposes as? Map<*, *>).orEmpty().mapNotNull { (key, value) ->
            val purpose = UsagePurpose.entries.firstOrNull { it.name == key } ?: return@mapNotNull null
            val entry = value as? Map<*, *> ?: return@mapNotNull null
            val state = ConsentState.entries.firstOrNull { it.name == entry["state"] } ?: return@mapNotNull null
            purpose to TwinConsent(state, (entry["scopeVersion"] as? Number)?.toInt() ?: 0,
                (entry["updatedAt"] as? Timestamp)?.toDate()?.toInstant())
        }.toMap()
        (owner as? String)?.let { it to byPurpose }
    }.toMap()
    return TwinJournalDoc(
        sessionId = id,
        pairId = pairId,
        generation = long(Tw.GENERATION) ?: return null,
        day = day,
        activity = TwinActivity.of(getString(Tw.ACTIVITY)) ?: return null,
        title = getString(Tw.TITLE) ?: return null,
        members = (get(Tw.MEMBERS) as? List<*>)?.filterIsInstance<String>() ?: return null,
        consent = consent
    )
}

// ---------------------------------------------------------------- ghi (§2)

/** 10 trường "terms" của lịch (§2.2). [startAt] tính trên máy người ghi từ startLocal + zoneId. */
internal fun termsData(terms: TwinTerms, startAt: Instant): Map<String, Any?> = mapOf(
    Tw.ACTIVITY to terms.activity.wire,
    Tw.TITLE to terms.title,
    Tw.PROMPT to terms.prompt,
    Tw.MODE to terms.mode.wire,
    Tw.START_LOCAL to Tw.local(terms.startLocal),
    Tw.ZONE_ID to terms.zoneId.id,
    Tw.START_AT to Tw.ts(startAt),
    Tw.DURATION_MIN to terms.durationMin.toLong(),
    Tw.RELAY_HOURS to terms.relayHours.toLong(),
    Tw.REPEAT to terms.repeat.wire
)

/** §2.4 session.create: đủ 17 khoá của rules sessionKeys(). */
internal fun sessionData(n: TwinRoomPlan.NewSession): Map<String, Any?> = mapOf(
    Tw.GENERATION to n.generation,
    Tw.SCHEDULE_VERSION to n.scheduleVersion.toLong(),
    Tw.ACTIVITY to n.activity.wire,
    Tw.TITLE to n.title,
    Tw.MODE to n.mode.wire,
    Tw.WINDOW_SEC to TwinConst.WINDOW_SEC.toLong(),
    Tw.START_AT to Tw.ts(n.startAt),
    Tw.DURATION_MIN to n.durationMin.toLong(),
    Tw.RELAY_HOURS to n.relayHours.toLong(),
    Tw.DEADLINE to Tw.ts(n.deadline),
    Tw.READY to emptyMap<String, Any>(),
    Tw.ARMED_AT to null,
    Tw.SUBMITTED to emptyMap<String, Any>(),
    Tw.WITHDRAWN to emptyMap<String, Any>(),
    Tw.SWITCH_VOTES to emptyMap<String, Any>(),
    Tw.STATUS to TwinSessionStatus.WAITING.wire,
    Tw.CREATED_AT to Tw.S
)

/** §2.5 shot: đủ 8 khoá của rules shotKeys(), số nguyên ghi dạng Long. */
internal fun shotData(
    imageUrl: String, imagePublicId: String, capturedAtDeviceMs: Long, clockOffsetMs: Long?, utcOffsetMin: Int,
    message: String, cityLabel: String?
): Map<String, Any?> = mapOf(
    Tw.IMAGE_URL to imageUrl,
    Tw.IMAGE_PUBLIC_ID to imagePublicId,
    Tw.CAPTURED_AT_DEVICE to Tw.ts(Instant.ofEpochMilli(capturedAtDeviceMs)),
    Tw.CLOCK_OFFSET_MS to clockOffsetMs,
    Tw.UTC_OFFSET_MIN to utcOffsetMin.toLong(),
    Tw.SUBMITTED_AT to Tw.S,
    Tw.MESSAGE to message,
    Tw.CITY_LABEL to cityLabel
)

/** §1.7 nhật ký: chỉ tham chiếu (không URL, không lời nhắn), tạo cùng giao dịch với lượt thứ hai. */
internal fun journalData(session: TwinSession, members: List<String>): Map<String, Any?> = mapOf(
    Tw.GENERATION to session.generation,
    Tw.DAY to TwinIds.dayKey(session.day),
    Tw.ACTIVITY to session.activity.wire,
    Tw.TITLE to session.title,
    Tw.MEMBERS to members,
    Tw.CREATED_AT to Tw.S,
    Tw.EXPORT_CONSENT to emptyMap<String, Any>()
)

/**
 * §2.6 journal.consent: giá trị của `exportConsent.<me>.<PURPOSE>` — đúng 3 khoá rules consentOk
 * (state GRANTED|DECLINED, scopeVersion 1, updatedAt = giờ server).
 */
internal fun consentData(granted: Boolean): Map<String, Any> = mapOf(
    Tw.CONSENT_STATE to (if (granted) ConsentState.GRANTED else ConsentState.DECLINED).name,
    Tw.SCOPE_VERSION to TwinConst.SCOPE_VERSION.toLong(),
    Tw.UPDATED_AT to Tw.S
)
