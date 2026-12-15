package vn.nhom2.lokap.domain.twinshot

import java.time.Duration
import java.time.Instant

/** Thời điểm của một ảnh dùng cho nhãn "Đồng thời" (§4.3). */
data class ShotTiming(val capturedAtDevice: Instant, val clockOffsetMs: Long?, val submittedAt: Instant?)

/** Giờ chụp đã chỉnh theo server; null khi không đo được giờ (D24). */
fun ShotTiming.corrected(): Instant? = clockOffsetMs?.let { capturedAtDevice.plusMillis(it) }

fun TwinShot.timing(): ShotTiming = ShotTiming(capturedAtDevice, clockOffsetMs, submittedAt)

/** Chỉ đúng khi MỌI điều kiện đều đúng; không xác định được thì không gắn nhãn. */
fun simultaneousLabel(armedAt: Instant?, windowSec: Int, a: ShotTiming, b: ShotTiming): Boolean {
    if (armedAt == null) return false
    val ca = a.corrected() ?: return false
    val cb = b.corrected() ?: return false
    val start = TwinTime.windowStart(armedAt)
    val end = start.plusSeconds(windowSec.toLong())
    val lo = start.minusMillis(TwinConst.LABEL_TOL_MS)
    val hi = end.plusMillis(TwinConst.LABEL_TOL_MS)
    fun inWindow(c: Instant) = c >= lo && c <= hi
    if (!inWindow(ca) || !inWindow(cb)) return false
    if (Math.abs(Duration.between(ca, cb).toMillis()) > windowSec * 1_000L) return false
    return submittedOk(a, ca) && submittedOk(b, cb)
}

private fun submittedOk(t: ShotTiming, corrected: Instant): Boolean {
    val sub = t.submittedAt ?: return false
    val lag = Duration.between(corrected, sub).toMillis()
    return lag + TwinConst.LABEL_TOL_MS >= 0 && lag <= TwinConst.LABEL_SUBMIT_MAX_SEC * 1_000L
}

/** Kiểu hiển thị: RELAY khi cả hai thành viên cùng bỏ phiếu relay (D19), ngược lại kiểu của buổi. */
fun TwinSession.displayMode(members: List<String>): TwinMode =
    if (members.size == 2 && members.all { switchVotes[it] == TwinMode.RELAY }) TwinMode.RELAY else mode
