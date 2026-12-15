package vn.nhom2.lokap.domain

import java.time.Instant
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.nhom2.lokap.domain.model.ConsentState
import vn.nhom2.lokap.domain.model.UsageConsent
import vn.nhom2.lokap.domain.model.UsagePurpose
import vn.nhom2.lokap.domain.model.allows

/** Docx mục 8 và 16: mỗi người duyệt ảnh của mình cho một mục đích, trên một phiên bản cụ thể. */
class MediaUseTest {

    private fun consent(
        purpose: UsagePurpose = UsagePurpose.PRINT,
        state: ConsentState = ConsentState.GRANTED,
        version: Int = 3
    ) = UsageConsent(
        mediaId = "m1",
        ownerId = "binh",
        purpose = purpose,
        state = state,
        scopeVersion = version,
        updatedAt = Instant.parse("2026-12-14T10:00:00Z")
    )

    @Test
    fun grantedSameVersionAllows() {
        assertTrue(consent().allows(UsagePurpose.PRINT, 3))
    }

    @Test
    fun otherVersionDenies() {
        assertFalse(consent().allows(UsagePurpose.PRINT, 4))
    }

    @Test
    fun revokedDenies() {
        assertFalse(consent(state = ConsentState.REVOKED).allows(UsagePurpose.PRINT, 3))
    }

    @Test
    fun pendingAndDeclinedDeny() {
        assertFalse(consent(state = ConsentState.PENDING).allows(UsagePurpose.PRINT, 3))
        assertFalse(consent(state = ConsentState.DECLINED).allows(UsagePurpose.PRINT, 3))
    }

    @Test
    fun otherPurposeDenies() {
        assertFalse(consent().allows(UsagePurpose.PUBLISH, 3))
    }

    @Test
    fun viewGroupDoesNotImplyPublish() {
        val groupView = consent(purpose = UsagePurpose.VIEW_GROUP)
        assertTrue(groupView.allows(UsagePurpose.VIEW_GROUP, 3))
        assertFalse(groupView.allows(UsagePurpose.PUBLISH, 3))
        assertFalse(groupView.allows(UsagePurpose.PRINT, 3))
    }
}
