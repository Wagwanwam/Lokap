package vn.nhom2.lokap.twinshot

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.nhom2.lokap.domain.twinshot.TwinMode
import vn.nhom2.lokap.domain.twinshot.TwinOverrideStatus
import vn.nhom2.lokap.domain.twinshot.TwinRepeat
import vn.nhom2.lokap.domain.twinshot.TwinTime
import vn.nhom2.lokap.twinshot.TwinMathFixtures.BERLIN
import vn.nhom2.lokap.twinshot.TwinMathFixtures.HCM
import vn.nhom2.lokap.twinshot.TwinMathFixtures.SID
import vn.nhom2.lokap.twinshot.TwinMathFixtures.TOKYO
import vn.nhom2.lokap.twinshot.TwinMathFixtures.d
import vn.nhom2.lokap.twinshot.TwinMathFixtures.override
import vn.nhom2.lokap.twinshot.TwinMathFixtures.schedule
import vn.nhom2.lokap.twinshot.TwinMathFixtures.z

/** CONTRACT §4.5 V1–V8 (C02, C03). */
class TwinTimeTest {

    @Test fun V1_daNang1900_isTokyo2100_andDeadlinePerMode() {
        val s = schedule("2026-12-19T19:00", HCM, TwinRepeat.NONE)
        assertEquals(z("2026-12-19T12:00:00Z"), s.startAt)
        assertEquals("Thứ Bảy", java.time.DayOfWeek.SATURDAY, s.startAt.atZone(HCM).dayOfWeek)
        val tokyo = TwinTime.display(s.startAt, TOKYO)
        assertEquals(LocalDateTime.parse("2026-12-19T21:00"), tokyo.toLocalDateTime())
        assertEquals("21:00", TwinTime.hm(s.startAt, TOKYO))
        assertEquals("19:00 theo giờ Asia/Ho_Chi_Minh", TwinTime.zoneLine(s.startAt, HCM))
        assertEquals(z("2026-12-19T12:45:00Z"), TwinTime.deadline(s.startAt, TwinMode.SIMULTANEOUS, 45, 24))
        assertEquals(z("2026-12-19T12:45:00Z"), TwinTime.deadline(s.startAt, TwinMode.SECRET, 45, 24))
        assertEquals(z("2026-12-20T12:00:00Z"), TwinTime.deadline(s.startAt, TwinMode.RELAY, 45, 24))
    }

    @Test fun C02_changingDeviceZoneNeverChangesStartAt() {
        val s = schedule("2026-12-19T19:00", HCM, TwinRepeat.DAILY)
        val occ = TwinTime.occurrences(s, emptyMap(), z("2026-12-19T00:00:00Z"), z("2026-12-20T00:00:00Z")).single()
        assertEquals(z("2026-12-19T12:00:00Z"), occ.startAt)
        assertEquals("19:00", TwinTime.hm(occ.startAt, HCM))
        assertEquals("21:00", TwinTime.hm(occ.startAt, TOKYO))
        assertEquals("13:00", TwinTime.hm(occ.startAt, BERLIN))
    }

    @Test fun V2_berlinWeeklyAcrossSpringDst() {
        val s = schedule("2027-03-20T19:00", BERLIN, TwinRepeat.WEEKLY)
        val occ = TwinTime.occurrences(s, emptyMap(), z("2027-03-01T00:00:00Z"), z("2027-04-11T00:00:00Z"))
        assertEquals(listOf("2027-03-20", "2027-03-27", "2027-04-03", "2027-04-10").map(::d), occ.map { it.day })
        assertEquals(
            listOf("2027-03-20T18:00:00Z", "2027-03-27T18:00:00Z", "2027-04-03T17:00:00Z", "2027-04-10T17:00:00Z").map(::z),
            occ.map { it.startAt }
        )
        occ.forEach { assertTrue(it.day.toString(), TwinTime.rulesAcceptStart(s, it.day, it.startAt)) }
        assertFalse("lệch −2 giờ", TwinTime.rulesAcceptStart(s, d("2027-04-03"), z("2027-04-03T16:00:00Z")))
        assertFalse(TwinTime.occurs(s, d("2027-03-21")))
        assertFalse(TwinTime.rulesAcceptStart(s, d("2027-03-21"), z("2027-03-21T18:00:00Z")))
    }

    @Test fun V3_nonexistentLocalTimeIsShiftedForward() {
        val s = schedule("2027-03-21T02:30", BERLIN, TwinRepeat.WEEKLY)
        assertEquals(z("2027-03-21T01:30:00Z"), s.startAt)
        val start = TwinTime.baseStart(s, d("2027-03-28"))
        assertEquals(z("2027-03-28T01:30:00Z"), start)
        assertEquals("03:30", TwinTime.hm(start, BERLIN))
        assertTrue(TwinTime.rulesAcceptStart(s, d("2027-03-28"), start))
    }

    @Test fun V4_berlinWeeklyAcrossFallBack() {
        val s = schedule("2027-10-23T19:00", BERLIN, TwinRepeat.WEEKLY)
        val occ = TwinTime.occurrences(s, emptyMap(), z("2027-10-23T00:00:00Z"), z("2027-11-07T00:00:00Z"))
        assertEquals(listOf("2027-10-23T17:00:00Z", "2027-10-30T17:00:00Z", "2027-11-06T18:00:00Z").map(::z), occ.map { it.startAt })
        occ.forEach { assertTrue(TwinTime.rulesAcceptStart(s, it.day, it.startAt)) }
    }

    @Test fun overlapUsesEarlierOffset() {
        // 2027-10-31 02:30 xảy ra hai lần ở Berlin: lấy CEST (+02:00).
        assertEquals(z("2027-10-31T00:30:00Z"), TwinTime.startAt(LocalDateTime.parse("2027-10-31T02:30"), BERLIN))
    }

    @Test fun V5_agreedOverrideChangesOneDayOnly() {
        val s = schedule("2026-12-19T19:00", HCM, TwinRepeat.DAILY)
        val o = override(s, "2026-12-21", "2026-12-21T20:30")
        val occ = TwinTime.occurrences(s, mapOf(o.day to o), z("2026-12-19T00:00:00Z"), z("2026-12-23T00:00:00Z"))
        assertEquals(listOf("2026-12-19", "2026-12-20", "2026-12-21", "2026-12-22").map(::d), occ.map { it.day })
        assertEquals(
            listOf("2026-12-19T12:00:00Z", "2026-12-20T12:00:00Z", "2026-12-21T13:30:00Z", "2026-12-22T12:00:00Z").map(::z),
            occ.map { it.startAt }
        )
        assertEquals(listOf(false, false, true, false), occ.map { it.overridden })
        assertEquals(z("2026-12-21T14:15:00Z"), occ[2].deadline)
        // Buổi ngày 20 là doc riêng (sessionId theo ngày) nên ngoại lệ ngày 21 không đụng tới.
        assertEquals("${SID}_2026-12-20", occ[1].sessionId)
        assertEquals("${SID}_2026-12-21", occ[2].sessionId)
    }

    @Test fun overrideNotAgreedIsIgnored() {
        val s = schedule("2026-12-19T19:00", HCM, TwinRepeat.DAILY)
        val proposed = override(s, "2026-12-21", "2026-12-21T20:30", status = TwinOverrideStatus.PROPOSED)
        val declined = override(s, "2026-12-21", "2026-12-21T20:30", status = TwinOverrideStatus.DECLINED)
        assertEquals(z("2026-12-21T12:00:00Z"), TwinTime.occurrenceStart(s, d("2026-12-21"), proposed))
        assertEquals(z("2026-12-21T12:00:00Z"), TwinTime.occurrenceStart(s, d("2026-12-21"), declined))
    }

    @Test fun overrideMovedToAnotherDateKeepsNominalDay() {
        val s = schedule("2026-12-19T19:00", HCM, TwinRepeat.WEEKLY)
        val o = override(s, "2026-12-26", "2027-01-02T08:00")
        val occ = TwinTime.occurrences(s, mapOf(o.day to o), z("2027-01-01T00:00:00Z"), z("2027-01-03T00:00:00Z"))
        assertEquals(2, occ.size)
        assertEquals(d("2026-12-26"), occ[0].day)
        assertEquals(z("2027-01-02T01:00:00Z"), occ[0].startAt)
        assertEquals(d("2027-01-02"), occ[1].day)
        // Ngoài cửa sổ thì không còn ở ngày cũ.
        assertTrue(TwinTime.occurrences(s, mapOf(o.day to o), z("2026-12-26T00:00:00Z"), z("2026-12-27T00:00:00Z")).isEmpty())
    }

    @Test fun V6_cancelledOccurrence() {
        val s = schedule("2026-12-19T19:00", HCM, TwinRepeat.DAILY)
        val o = override(s, "2026-12-22", null, cancelled = true)
        assertNull(TwinTime.occurrenceStart(s, d("2026-12-22"), o))
        val occ = TwinTime.occurrences(s, mapOf(o.day to o), z("2026-12-22T00:00:00Z"), z("2026-12-23T00:00:00Z")).single()
        assertTrue(occ.cancelled)
        assertFalse(occ.overridden)
        assertEquals(z("2026-12-22T12:00:00Z"), occ.startAt)
    }

    @Test fun V7_replacedSeriesNeverOverlaps() {
        val old = schedule("2026-12-19T19:00", HCM, TwinRepeat.DAILY, endDay = "2026-12-23")
        val new = schedule("2026-12-23T07:00", HCM, TwinRepeat.DAILY, id = "f".repeat(32))
        val from = z("2026-12-18T00:00:00Z"); val to = z("2026-12-27T00:00:00Z")
        val oldDays = TwinTime.occurrences(old, emptyMap(), from, to).map { it.day }
        val newDays = TwinTime.occurrences(new, emptyMap(), from, to).map { it.day }
        assertEquals(listOf("2026-12-19", "2026-12-20", "2026-12-21", "2026-12-22").map(::d), oldDays)
        assertEquals(listOf("2026-12-23", "2026-12-24", "2026-12-25", "2026-12-26").map(::d), newDays)
        assertFalse(TwinTime.occurs(old, d("2026-12-23")))
        assertEquals(oldDays.size, oldDays.toSet().size)
        assertEquals(z("2026-12-23T00:00:00Z"), TwinTime.occurrences(new, emptyMap(), from, to).first().startAt)
    }

    @Test fun V8_repeatNoneOnlyFirstDay_overrideApplies() {
        val s = schedule("2026-12-19T19:00", HCM, TwinRepeat.NONE)
        assertTrue(TwinTime.occurs(s, d("2026-12-19")))
        assertFalse(TwinTime.occurs(s, d("2026-12-20")))
        assertFalse(TwinTime.occurs(s, d("2026-12-18")))
        val o = override(s, "2026-12-19", "2026-12-19T21:00")
        assertEquals(z("2026-12-19T14:00:00Z"), TwinTime.occurrenceStart(s, d("2026-12-19"), o))
        assertTrue(TwinTime.rulesAcceptStart(s, d("2026-12-19"), s.startAt))
        assertFalse("none: phải đúng tuyệt đối", TwinTime.rulesAcceptStart(s, d("2026-12-19"), s.startAt.plusSeconds(60)))
    }

    @Test fun occurrencesWindowIsHalfOpenAndOrdered() {
        val s = schedule("2026-12-19T19:00", HCM, TwinRepeat.DAILY)
        val occ = TwinTime.occurrences(s, emptyMap(), z("2026-12-19T12:00:00Z"), z("2026-12-21T12:00:00Z"))
        assertEquals(listOf("2026-12-19", "2026-12-20").map(::d), occ.map { it.day })
        assertTrue(TwinTime.occurrences(s, emptyMap(), z("2026-12-21T12:00:00Z"), z("2026-12-21T12:00:00Z")).isEmpty())
    }

    @Test fun startMatchesDetectsWrongStoredStartAt() {
        val s = schedule("2026-12-19T19:00", HCM, TwinRepeat.NONE)
        assertTrue(TwinTime.startMatches(s))
        assertFalse(TwinTime.startMatches(s.copy(startAt = s.startAt.plusSeconds(3600))))
    }

    @Test fun fromTodayStartsOnOrAfterFromDay() {
        val weekly = schedule("2026-12-19T07:00", HCM, TwinRepeat.WEEKLY).terms   // thứ Bảy
        assertEquals(LocalDateTime.parse("2026-12-26T07:00"), TwinTime.startLocalFrom(weekly, d("2026-12-23")))
        val daily = weekly.copy(repeat = TwinRepeat.DAILY)
        assertEquals(LocalDateTime.parse("2026-12-23T07:00"), TwinTime.startLocalFrom(daily, d("2026-12-23")))
        assertEquals(LocalDateTime.parse("2026-12-19T07:00"), TwinTime.startLocalFrom(daily, d("2026-12-18")))
    }

    @Test fun sessionIdRoundTrip() {
        val sid = TwinTime.sessionId(SID, d("2027-03-28"))
        assertEquals("${SID}_2027-03-28", sid)
        assertEquals(SID to d("2027-03-28"), TwinTime.parseSessionId(sid))
        assertNull(TwinTime.parseSessionId("${SID}_20270328"))
        assertNull(TwinTime.parseSessionId("${SID}_2027-02-30"))
        assertNull(TwinTime.parseSessionId("xyz_2027-03-28"))
        assertEquals(LocalDateTime.parse("2026-12-19T19:00"), TwinTime.parseLocal("2026-12-19T19:00"))
        assertEquals("2026-12-19T19:00", TwinTime.formatLocal(LocalDateTime.parse("2026-12-19T19:00")))
        assertNull(TwinTime.parseLocal("2026-12-19T19:00:00"))
    }

    @Test fun roomAndReadyWindows() {
        val s = schedule("2026-12-19T19:00", HCM, TwinRepeat.NONE)
        val occ = TwinTime.occurrences(s, emptyMap(), z("2026-12-19T00:00:00Z"), z("2026-12-20T00:00:00Z")).single()
        assertFalse(TwinTime.roomOpen(occ, z("2026-12-19T10:59:59Z")))
        assertTrue(TwinTime.roomOpen(occ, z("2026-12-19T11:00:00Z")))
        assertTrue(TwinTime.roomOpen(occ, z("2026-12-19T12:45:00Z")))
        assertFalse(TwinTime.roomOpen(occ, z("2026-12-19T12:45:01Z")))
        assertFalse(TwinTime.readyOpen(occ.startAt, occ.deadline, z("2026-12-19T11:49:59Z")))
        assertTrue(TwinTime.readyOpen(occ.startAt, occ.deadline, z("2026-12-19T11:50:00Z")))
        assertEquals(z("2026-12-19T12:00:05Z"), TwinTime.windowStart(z("2026-12-19T12:00:00Z")))
        assertEquals(z("2026-12-19T12:00:35Z"), TwinTime.windowEnd(z("2026-12-19T12:00:00Z")))
    }
}
