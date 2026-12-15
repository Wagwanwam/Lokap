package vn.nhom2.lokap.domain.twinshot

/**
 * Một lần đo giờ server (§2.4 clock.probe): giờ máy lúc gửi [sentWallMs], đồng hồ đơn điệu lúc gửi [sentElapsedMs]
 * và lúc server xác nhận [ackElapsedMs], giờ server đọc lại [serverMs].
 */
data class ClockProbe(val sentWallMs: Long, val sentElapsedMs: Long, val ackElapsedMs: Long, val serverMs: Long) {
    val rttMs: Long get() = ackElapsedMs - sentElapsedMs
    val offsetMs: Long get() = serverMs - (sentWallMs + rttMs / 2)
}

/** [offsetMs] = giờ server − giờ máy. */
data class ClockEstimate(val offsetMs: Long, val rttMs: Long)

object TwinClock {
    const val PROBES = 3
    const val PROBE_TIMEOUT_MS = 5_000L
    const val MAX_RTT_MS = 4_000L

    /** Lần đo có RTT nhỏ nhất thắng. null khi không có lần đo nào, hoặc RTT tốt nhất > [maxRttMs]. */
    fun estimate(probes: List<ClockProbe>, maxRttMs: Long = MAX_RTT_MS): ClockEstimate? {
        val best = probes.filter { it.rttMs >= 0 }.minByOrNull { it.rttMs } ?: return null
        if (best.rttMs > maxRttMs) return null
        return ClockEstimate(best.offsetMs, best.rttMs)
    }
}

/** Tên theo CONTRACT §4.4. */
fun estimateOffset(probes: List<ClockProbe>, maxRttMs: Long = TwinClock.MAX_RTT_MS): ClockEstimate? =
    TwinClock.estimate(probes, maxRttMs)

fun ClockEstimate.serverNow(wallMs: Long): Long = wallMs + offsetMs
