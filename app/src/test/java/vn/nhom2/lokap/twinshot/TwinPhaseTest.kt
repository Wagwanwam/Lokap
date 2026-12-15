package vn.nhom2.lokap.twinshot

import org.junit.Assert.assertEquals
import org.junit.Test
import vn.nhom2.lokap.domain.twinshot.TwinOccurrence
import vn.nhom2.lokap.domain.twinshot.TwinPhase
import vn.nhom2.lokap.domain.twinshot.TwinSessionStatus
import vn.nhom2.lokap.domain.twinshot.phase
import vn.nhom2.lokap.twinshot.TwinMathFixtures.A
import vn.nhom2.lokap.twinshot.TwinMathFixtures.SID
import vn.nhom2.lokap.twinshot.TwinMathFixtures.d
import vn.nhom2.lokap.twinshot.TwinMathFixtures.session
import vn.nhom2.lokap.twinshot.TwinMathFixtures.z

/** CONTRACT §4.2 + V14 (C09). */
class TwinPhaseTest {
    private val start = z("2026-12-19T12:00:00Z")
    private val deadline = z("2026-12-19T12:45:00Z")
    private val occ = TwinOccurrence(SID, d("2026-12-19"), start, deadline, overridden = false, cancelled = false)

    @Test fun V14_noSession() {
        assertEquals(TwinPhase.UPCOMING, phase(occ, null, z("2026-12-19T10:59:59Z")))
        assertEquals(TwinPhase.OPEN, phase(occ, null, z("2026-12-19T11:00:00Z")))
        assertEquals(TwinPhase.OPEN, phase(occ, null, deadline))
        assertEquals(TwinPhase.MISSED, phase(occ, null, deadline.plusSeconds(1)))
    }

    @Test fun V14_expiredVsMissed() {
        val after = deadline.plusSeconds(1)
        assertEquals(TwinPhase.EXPIRED, phase(occ, session(start, deadline, TwinSessionStatus.WAITING, setOf(A)), after))
        assertEquals(TwinPhase.MISSED, phase(occ, session(start, deadline, TwinSessionStatus.WAITING), after))
        assertEquals(TwinPhase.EXPIRED, phase(occ, session(start, deadline, TwinSessionStatus.ARMED, setOf(A), start), after))
    }

    @Test fun liveAndFinalStates() {
        val now = start.plusSeconds(60)
        assertEquals(TwinPhase.WAITING, phase(occ, session(start, deadline, TwinSessionStatus.WAITING), now))
        assertEquals(TwinPhase.ARMED, phase(occ, session(start, deadline, TwinSessionStatus.ARMED, armedAt = start), now))
        assertEquals(TwinPhase.DONE, phase(occ, session(start, deadline, TwinSessionStatus.DONE), deadline.plusSeconds(99_999)))
        assertEquals(TwinPhase.WITHDRAWN, phase(occ, session(start, deadline, TwinSessionStatus.WITHDRAWN), now))
        assertEquals("Đã hết hạn", TwinPhase.EXPIRED.label)
    }

    @Test fun V6_cancelled() {
        assertEquals(TwinPhase.CANCELLED, phase(occ.copy(cancelled = true), null, start.minusSeconds(7200)))
    }

    @Test fun scheduleCancelled_onlyFutureOccurrences() {
        assertEquals(TwinPhase.CANCELLED, phase(occ, null, start.minusSeconds(60), scheduleCancelled = true))
        assertEquals("lần đã qua giữ nguyên", TwinPhase.MISSED, phase(occ, null, deadline.plusSeconds(1), scheduleCancelled = true))
        assertEquals(TwinPhase.DONE, phase(occ, session(start, deadline, TwinSessionStatus.DONE), start.minusSeconds(60), scheduleCancelled = true))
    }
}
