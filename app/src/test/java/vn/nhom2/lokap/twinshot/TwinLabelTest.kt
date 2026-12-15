package vn.nhom2.lokap.twinshot

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.nhom2.lokap.domain.twinshot.ShotTiming
import vn.nhom2.lokap.domain.twinshot.TwinMode
import vn.nhom2.lokap.domain.twinshot.TwinSessionStatus
import vn.nhom2.lokap.domain.twinshot.corrected
import vn.nhom2.lokap.domain.twinshot.displayMode
import vn.nhom2.lokap.domain.twinshot.simultaneousLabel
import vn.nhom2.lokap.twinshot.TwinMathFixtures.A
import vn.nhom2.lokap.twinshot.TwinMathFixtures.B
import vn.nhom2.lokap.twinshot.TwinMathFixtures.session
import vn.nhom2.lokap.twinshot.TwinMathFixtures.z

/** CONTRACT §4.5 V10–V13 (C06). */
class TwinLabelTest {
    private val t: Instant = z("2026-12-19T12:00:00Z")
    private val offset = -1_500L   // máy chạy nhanh 1,5 s

    /** Ảnh chụp lúc [corrected] (giờ server), nộp lúc [submitted]. */
    private fun shot(corrected: Instant, submitted: Instant?, offsetMs: Long? = offset) =
        ShotTiming(corrected.minusMillis(offsetMs ?: 0), offsetMs, submitted)

    private val a = shot(t.plusSeconds(10), t.plusSeconds(12))
    private val b = shot(t.plusSeconds(20), t.plusSeconds(25))

    @Test fun V10_bothInWindow_labelShown() {
        assertEquals(t.plusSeconds(10), a.corrected())
        assertTrue(simultaneousLabel(t, 30, a, b))
    }

    @Test fun V11_lateSubmit_noLabel() {
        assertFalse(simultaneousLabel(t, 30, a, shot(t.plusSeconds(20), t.plusSeconds(20 + 121))))
        assertTrue(simultaneousLabel(t, 30, a, shot(t.plusSeconds(20), t.plusSeconds(20 + 120))))
    }

    @Test fun V12_outsideWindowWithTolerance_noLabel() {
        assertFalse(simultaneousLabel(t, 30, a, shot(t.plusSeconds(38), t.plusSeconds(40))))
        assertTrue(simultaneousLabel(t, 30, a, shot(t.plusSeconds(37), t.plusSeconds(40))))
        assertTrue(simultaneousLabel(t, 30, shot(t.plusSeconds(3), t.plusSeconds(4)), b))
        assertFalse(simultaneousLabel(t, 30, shot(t.plusMillis(2_999), t.plusSeconds(4)), b))
    }

    @Test fun V13_unknown_noLabel() {
        assertFalse(simultaneousLabel(null, 30, a, b))
        val noOffset = shot(t.plusSeconds(20), t.plusSeconds(25), offsetMs = null)
        assertNull(noOffset.corrected())
        assertFalse(simultaneousLabel(t, 30, a, noOffset))
        assertFalse("chưa có submittedAt", simultaneousLabel(t, 30, a, shot(t.plusSeconds(20), null)))
    }

    @Test fun capturesTooFarApart_noLabel() {
        // Cả hai trong [T+3, T+37] nhưng cách nhau 34 s > 30 s.
        assertFalse(simultaneousLabel(t, 30, shot(t.plusSeconds(3), t.plusSeconds(5)), shot(t.plusSeconds(37), t.plusSeconds(39))))
    }

    @Test fun submittedBeforeCapture_beyondTolerance_noLabel() {
        assertFalse(simultaneousLabel(t, 30, a, shot(t.plusSeconds(20), t.plusSeconds(17))))
        assertTrue(simultaneousLabel(t, 30, a, shot(t.plusSeconds(20), t.plusSeconds(18))))
    }

    @Test fun displayModeIsRelayOnlyWhenBothVoteRelay() {
        val base = session(t, t.plusSeconds(2700), TwinSessionStatus.DONE)
        assertEquals(TwinMode.SIMULTANEOUS, base.displayMode(listOf(A, B)))
        assertEquals(TwinMode.SIMULTANEOUS, base.copy(switchVotes = mapOf(A to TwinMode.RELAY)).displayMode(listOf(A, B)))
        assertEquals(TwinMode.RELAY, base.copy(switchVotes = mapOf(A to TwinMode.RELAY, B to TwinMode.RELAY)).displayMode(listOf(A, B)))
        assertEquals(TwinMode.SIMULTANEOUS, base.copy(switchVotes = mapOf(A to TwinMode.RELAY, B to TwinMode.SECRET)).displayMode(listOf(A, B)))
    }
}
