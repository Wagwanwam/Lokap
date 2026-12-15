package vn.nhom2.lokap.domain.model

import java.time.Instant

/** Mục đích dùng ảnh của người khác (docx mục 8 và 16). Mỗi mục đích xin đồng ý riêng. */
enum class UsagePurpose { VIEW_GROUP, PRINT, EXPORT_FILE, EXTERNAL_SERVICE, PUBLISH }

enum class ConsentState { PENDING, GRANTED, DECLINED, REVOKED }

/**
 * Đồng ý của chủ ảnh [ownerId] cho ảnh [mediaId] dùng vào [purpose], gắn với phiên bản [scopeVersion]
 * của sản phẩm (sách ảnh, bản in...). Sản phẩm đổi phiên bản thì phải xin lại.
 */
data class UsageConsent(
    val mediaId: String,
    val ownerId: String,
    val purpose: UsagePurpose,
    val state: ConsentState,
    val scopeVersion: Int,
    val updatedAt: Instant
)

/** Chỉ đúng khi đã đồng ý, đúng mục đích và đúng phiên bản; mục đích này không suy ra mục đích khác. */
fun UsageConsent.allows(purpose: UsagePurpose, version: Int): Boolean =
    state == ConsentState.GRANTED && this.purpose == purpose && scopeVersion == version
