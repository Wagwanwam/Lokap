package vn.nhom2.lokap.domain.twinshot

import java.time.Instant

/** Kiểm tra thuần cho worker và ViewModel (§2.5, §5.5). */
object TwinGuards {
    /** Worker gửi ảnh chỉ chạy khi đúng người đăng nhập, cặp còn active, còn là bạn như lúc mời, đúng generation. */
    fun canSendAs(signedInUid: String?, ownerUid: String, pair: TwinPair?, friend: FriendLink?, generation: Long): Boolean =
        signedInUid != null && signedInUid == ownerUid && pair != null && ownerUid in pair.members &&
            pair.status == TwinPairStatus.ACTIVE && pair.generation == generation && pair.friendOk(friend)

    /** Cặp mở = active + friendOk (mirror rules twinOpen). */
    fun pairOpen(pair: TwinPair?, friend: FriendLink?): Boolean =
        pair != null && pair.status == TwinPairStatus.ACTIVE && pair.friendOk(friend)

    /** Khoá `twinActive` cũ: cặp nó trỏ tới không còn, đã ended hoặc khác generation (D8). */
    fun lockStale(lock: TwinLock?, pair: TwinPair?): Boolean =
        lock != null && (pair == null || pair.id != lock.pairId || pair.status == TwinPairStatus.ENDED || pair.generation != lock.generation)

    /**
     * Sau PERMISSION_DENIED khi nộp ảnh: đọc lại session + pair rồi quyết định (§2.5).
     * null = thử lại (`Result.retry()`), trừ khi đã đủ [maxAttempts] lần → FAILED. Ảnh luôn được giữ trên máy.
     */
    fun afterDenied(
        serverNow: Instant, session: TwinSession?, pair: TwinPair?, friend: FriendLink?, generation: Long,
        attempt: Int, maxAttempts: Int = MAX_ATTEMPTS
    ): TwinPendingState? = when {
        session != null && serverNow > session.deadline -> TwinPendingState.EXPIRED
        session?.status == TwinSessionStatus.WITHDRAWN || !pairOpen(pair, friend) || pair?.generation != generation ||
            (session != null && session.generation != generation) -> TwinPendingState.BLOCKED
        attempt + 1 >= maxAttempts -> TwinPendingState.FAILED
        else -> null
    }

    const val MAX_ATTEMPTS = 5

    /** Nút "Đồng ý" chỉ bật khi máy tính lại đúng startAt (§4.1). */
    fun canAgree(me: String, s: TwinSchedule): Boolean =
        s.status == TwinScheduleStatus.PROPOSED && s.awaiting == me && s.proposedBy != me && TwinTime.startMatches(s)

    /** "Sẵn sàng" (simultaneous) cần quyền máy ảnh (C04) và có ước lượng giờ (D24). */
    fun canReady(cameraGranted: Boolean, estimate: ClockEstimate?): Boolean = cameraGranted && estimate != null

    /** Kiểm điều khoản trước khi gửi đề xuất (khớp rules §1.3). */
    fun termsValid(t: TwinTerms): Boolean =
        t.title.trim().length in 1..TwinConst.TITLE_MAX && t.prompt.length <= TwinConst.PROMPT_MAX &&
            t.durationMin in TwinConst.DURATION_MIN..TwinConst.DURATION_MAX &&
            t.relayHours in TwinConst.RELAY_HOURS_MIN..TwinConst.RELAY_HOURS_MAX &&
            t.zoneId.id.matches(ZONE) && t.startLocal.second == 0 && t.startLocal.nano == 0

    private val ZONE = Regex("^[A-Za-z0-9_+:/-]{1,64}$")
}
