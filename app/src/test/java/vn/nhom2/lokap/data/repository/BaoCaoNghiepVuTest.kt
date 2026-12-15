package vn.nhom2.lokap.data.repository

import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import vn.nhom2.lokap.core.image.parseExifTime
import vn.nhom2.lokap.data.remote.toSignature
import vn.nhom2.lokap.domain.model.POST_CAPTION_MAX_LENGTH
import vn.nhom2.lokap.feature.auth.setup.SetupProfileUiState

/** Hồi quy 14/12 đợt 3 (báo cáo nghiệp vụ, phần Người 1): báo cáo, EXIF, chữ ký upload, năm sinh, chú thích. */
class BaoCaoNghiepVuTest {

    private val day = 24 * 60 * 60 * 1000L
    private val now = 1_800_000_000_000L

    @Test fun reportNeedsSevenDaysAndOneFriend() {
        assertNotNull("tài khoản 6 ngày", ReportPolicy.problem(now - 6 * day, 3, now))
        assertNotNull("chưa có bạn", ReportPolicy.problem(now - 30 * day, 0, now))
        assertNotNull("không rõ ngày tạo", ReportPolicy.problem(null, 3, now))
        assertNull(ReportPolicy.problem(now - 7 * day, 1, now))
    }

    @Test fun hiddenNoticeMatchesRules() {
        assertEquals("hidden_p1_3", ReportPolicy.postNoticeId("p1", 3))
        assertEquals("lmhidden_vm_x_4", ReportPolicy.landmarkNoticeId("vm_x", 4))
        val notice = ReportPolicy.notice(ReportPolicy.LANDMARK_HIDDEN, null, "vm_x")
        assertEquals(setOf("type", "actorId", "postId", "conversationId", "sourceId", "createdAt", "isRead"), notice.keys)
        assertNull("không lộ người báo cáo", notice["actorId"])
        assertEquals(false, notice["isRead"])
    }

    @Test fun exifTimeUsesOffsetOrLocalZone() {
        val zone = ZoneId.of("Asia/Ho_Chi_Minh")
        val expected = LocalDateTime.of(2026, 12, 13, 18, 5, 9).toInstant(ZoneOffset.ofHours(7)).toEpochMilli()
        assertEquals(expected, parseExifTime("2026:12:13 18:05:09", null, zone))
        assertEquals(expected, parseExifTime("2026:12:13 11:05:09", "+00:00", zone))
        assertNull(parseExifTime("0000:00:00 00:00:00", null, zone))
        assertNull(parseExifTime("2026:02:30 12:00:00", "+00:00", zone))
        assertNull(parseExifTime("2026:02:29 12:00:00", null, zone))
        assertNotNull(parseExifTime("2024:02:29 12:00:00", null, zone))
        assertNull(parseExifTime(null, "+07:00", zone))
    }

    @Test fun uploadSignatureNeedsEveryField() {
        val full = """{"cloudName":"c","apiKey":"k","timestamp":1765700000,"signature":"s","folder":"lokap/posts/u",
            "publicId":"p","overwrite":false,"uploadPreset":null}"""
        val sig = Json.parseToJsonElement(full).jsonObject.toSignature()
        assertEquals(1_765_700_000L, sig?.timestamp)
        assertNull(sig?.uploadPreset)
        assertNull(Json.parseToJsonElement("""{"cloudName":"c","apiKey":"k"}""").jsonObject.toSignature())
    }

    @Test fun captionLimitIs45() = assertEquals(45, POST_CAPTION_MAX_LENGTH)

    @Test fun profileFormNeedsBirthYear() {
        val filled = SetupProfileUiState(displayName = "QA Tester", username = "qa_tester")
        assertEquals(false, filled.isFormValid)
        assertEquals(true, filled.copy(birthYear = 2000).isFormValid)
    }
}
