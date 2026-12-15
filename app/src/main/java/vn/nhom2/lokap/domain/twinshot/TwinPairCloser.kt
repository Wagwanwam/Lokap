package vn.nhom2.lokap.domain.twinshot

/** Đóng liên kết TwinShot khi huỷ bạn / chặn / xoá tài khoản (CONTRACT §5.3). Không bao giờ ném lỗi. */
interface TwinPairCloser {
    /** Không suspend, cho FirestoreSocialRepository: chạy [end] trên @ApplicationScope, nuốt lỗi. */
    fun closeLater(otherUid: String)

    /**
     * pair.closeOnUnfriend cho `pairId(me, otherUid)` nếu đang invited/active và friendOk sai; sau đó dọn máy.
     * Không ném lỗi (trừ CancellationException).
     */
    suspend fun end(otherUid: String)

    /** Dự phòng khi xoá tài khoản (D7′): xoá ảnh của mình trong twin_sent_shots, khoá cũ của mình, twinClock/uid. */
    suspend fun purgeOwnData(uid: String)

    /** Xoá cục bộ: cancelUser + stopSync, xoá mọi dòng twinshot.db của uid, xoá filesDir/twinshot/<uid>. */
    suspend fun forget(uid: String)

    object None : TwinPairCloser {
        override fun closeLater(otherUid: String) = Unit
        override suspend fun end(otherUid: String) = Unit
        override suspend fun purgeOwnData(uid: String) = Unit
        override suspend fun forget(uid: String) = Unit
    }
}
