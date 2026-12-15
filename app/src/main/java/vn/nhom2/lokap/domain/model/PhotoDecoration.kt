package vn.nhom2.lokap.domain.model

import java.time.Instant

enum class PostFilterTemplate(val labelVi: String) {
    NONE("Gốc"),
    POLAROID("Polaroid"),
    DATE_STAMP("Đóng dấu"),
    FILM_FRAME("Khung Film"),
    VINTAGE("Cổ điển")
}

enum class PhotoWatermarkStamp(val labelVi: String) {
    NONE("Không dấu"),
    LOKAP_MINIMAL("Lokap Minimal"),
    RETRO_LED_DATE("Ngày giờ LED"),
    TRAVEL_PASSPORT("Dấu mộc Visa"),
    ART_POLAROID("Khung Polaroid"),
    KODAK_FILM_35MM("Khung Film 35mm"),
    VHS_CAMCORDER("Băng VHS 1998"),
    MEMORY_RECEIPT("Vé kỷ niệm"),
    VIETNAM_PRIDE("Tự hào VN")
}

/** Chỉ dùng trên máy trước khi nén ảnh, không ghi vào Firestore. */
data class PhotoDecoration(
    val template: PostFilterTemplate = PostFilterTemplate.NONE,
    val stamp: PhotoWatermarkStamp = PhotoWatermarkStamp.NONE,
    val placeLabel: String = "Việt Nam",
    val fallbackTime: Instant = Instant.now()
) {
    val enabled get() = template != PostFilterTemplate.NONE || stamp != PhotoWatermarkStamp.NONE
}
