package vn.nhom2.lokap.twinshot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import vn.nhom2.lokap.domain.twinshot.ClockEstimate
import vn.nhom2.lokap.domain.twinshot.ClockProbe
import vn.nhom2.lokap.domain.twinshot.TwinClock
import vn.nhom2.lokap.domain.twinshot.estimateOffset
import vn.nhom2.lokap.domain.twinshot.serverNow

/** CONTRACT §4.5 V9. */
class TwinClockTest {
    private val probes = listOf(
        ClockProbe(10_000, 0, 400, 10_700),
        ClockProbe(20_000, 1_000, 1_100, 20_350),
        ClockProbe(30_000, 2_000, 2_300, 30_600)
    )

    @Test fun V9_minRttProbeWins() {
        assertEquals(ClockEstimate(offsetMs = 300, rttMs = 100), estimateOffset(probes))
        assertEquals(ClockEstimate(300, 100), TwinClock.estimate(probes.reversed()))
        assertEquals(1_300L, ClockEstimate(300, 100).serverNow(1_000))
    }

    @Test fun V9_noProbeOrSlowNetwork_isNull() {
        assertNull(estimateOffset(emptyList()))
        assertNull(estimateOffset(listOf(ClockProbe(0, 0, 5_000, 0))))
        assertEquals(4_000L, estimateOffset(listOf(ClockProbe(0, 0, 4_000, 3_000)))!!.rttMs)
    }

    @Test fun negativeRttProbeIsIgnored() {
        assertNull(estimateOffset(listOf(ClockProbe(0, 100, 50, 0))))
    }
}
