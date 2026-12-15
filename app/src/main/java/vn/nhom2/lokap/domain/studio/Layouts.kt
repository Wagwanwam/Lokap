package vn.nhom2.lokap.domain.studio

import java.time.YearMonth

/** Vị trí theo tỉ lệ trang, 0..1. */
data class Box(val x: Float, val y: Float, val w: Float, val h: Float)

/**
 * [size] là cỡ chữ tính bằng point trên khổ rộng 20 cm. [member] là ô lời nhắn: trong sách nhóm chỉ nhận câu kể
 * do chính thành viên viết, chủ biên không gõ thay.
 */
data class TextBox(
    val box: Box, val size: Float, val hint: String = "", val bold: Boolean = false, val center: Boolean = false,
    val member: Boolean = false, val stamp: Boolean = false
)

private const val L = 0.08f
private const val W = 0.84f
private const val HALF = 0.41f
private const val RIGHT = 0.51f

fun Page.frames(): List<Box> = when (layout) {
    Layout.COVER -> listOf(Box(0.1f, 0.08f, 0.8f, 0.6f))
    Layout.STAGE -> listOf(Box(L, 0.2f, W, 0.42f)) + List(3) { Box(L + it * 0.285f, 0.64f, 0.27f, 0.16f) }
    Layout.PAIR, Layout.COMPARE, Layout.TWIN -> listOf(Box(L, 0.1f, HALF, 0.46f), Box(RIGHT, 0.1f, HALF, 0.46f))
    Layout.SOLO -> listOf(Box(L, 0.08f, W, 0.62f))
    Layout.CHAPTER -> listOf(Box(L, 0.17f, W, 0.4f), Box(L, 0.59f, HALF, 0.24f), Box(RIGHT, 0.59f, HALF, 0.24f))
    Layout.MONTH -> monthCells(month)
    Layout.WORDS, Layout.END -> emptyList()
}

/** Đủ số ngày thật của tháng, tuần bắt đầu từ thứ hai. */
private fun monthCells(month: String): List<Box> {
    val ym = runCatching { YearMonth.parse(month) }.getOrNull() ?: return emptyList()
    val first = ym.atDay(1).dayOfWeek.value - 1
    val w = W / 7
    val h = 0.76f / 6
    return List(ym.lengthOfMonth()) { day ->
        val cell = first + day
        Box(L + cell % 7 * w, 0.17f + cell / 7 * h, w * 0.94f, h * 0.92f)
    }
}

fun Page.texts(): List<TextBox> = when (layout) {
    Layout.COVER -> listOf(TextBox(Box(0.1f, 0.71f, 0.8f, 0.14f), 26f, "Tên sách", bold = true, center = true),
        TextBox(Box(0.1f, 0.86f, 0.8f, 0.06f), 12f, "Thời gian", center = true))
    Layout.STAGE -> listOf(TextBox(Box(L, 0.05f, 0.56f, 0.09f), 18f, "Tên chặng", bold = true),
        TextBox(Box(L, 0.14f, 0.56f, 0.05f), 10f, "Địa điểm"),
        TextBox(Box(0.68f, 0.06f, 0.24f, 0.07f), 11f, "Ngày", bold = true, center = true, stamp = true),
        TextBox(Box(L, 0.82f, W, 0.1f), 11f, "Nếu quay lại, bạn muốn làm gì?"))
    Layout.PAIR -> listOf(TextBox(Box(L, 0.58f, W, 0.07f), 14f, "Một dòng chung", bold = true, center = true),
        TextBox(Box(L, 0.67f, HALF, 0.26f), 11f, "Bạn nhớ chi tiết nào trong lần gặp đầu?", member = true),
        TextBox(Box(RIGHT, 0.67f, HALF, 0.26f), 11f, "Góc nhìn của người kia", member = true))
    Layout.SOLO -> listOf(TextBox(Box(L, 0.72f, W, 0.07f), 14f, "Tiêu đề", bold = true),
        TextBox(Box(L, 0.8f, W, 0.13f), 11f, "Điều nhỏ nào khiến hôm nay đáng nhớ?"))
    Layout.CHAPTER -> listOf(TextBox(Box(L, 0.05f, W, 0.1f), 20f, "Năm học", bold = true),
        TextBox(Box(L, 0.85f, W, 0.09f), 11f, "Đêm chạy đồ án nào bạn nhớ nhất?"))
    Layout.MONTH -> listOf(TextBox(Box(L, 0.05f, W, 0.08f), 18f, "Tháng", bold = true))
    Layout.WORDS -> listOf(TextBox(Box(L, 0.05f, W, 0.08f), 18f, "Lưu bút", bold = true)) + List(WORDS_PER_PAGE) {
        TextBox(Box(if (it % 2 == 0) L else RIGHT, 0.16f + it / 2 * 0.26f, HALF, 0.24f), 10f, "Lời nhắn", member = true)
    }
    Layout.COMPARE -> listOf(TextBox(Box(L, 0.57f, HALF, 0.05f), 11f, "Ngày", bold = true, center = true),
        TextBox(Box(RIGHT, 0.57f, HALF, 0.05f), 11f, "Ngày", bold = true, center = true),
        TextBox(Box(L, 0.66f, W, 0.27f), 12f, "Bạn thay đổi điều gì từ lần trước?"))
    Layout.TWIN -> listOf(TextBox(Box(L, 0.57f, HALF, 0.05f), 11f, "Giờ bên này", center = true),
        TextBox(Box(RIGHT, 0.57f, HALF, 0.05f), 11f, "Giờ bên kia", center = true),
        TextBox(Box(L, 0.64f, W, 0.07f), 14f, "Hoạt động", bold = true, center = true),
        TextBox(Box(L, 0.73f, HALF, 0.2f), 11f, "Bữa tối bên bạn thế nào?", member = true),
        TextBox(Box(RIGHT, 0.73f, HALF, 0.2f), 11f, "Lời nhắn", member = true))
    Layout.END -> listOf(TextBox(Box(0.1f, 0.2f, 0.8f, 0.14f), 16f, "Nếu quay lại, bạn muốn làm gì?", bold = true, center = true),
        TextBox(Box(0.1f, 0.36f, 0.8f, 0.26f), 12f, "Viết cho lần sau", center = true))
}

const val WORDS_PER_PAGE = 6
/** Chỗ đặt QR trên trang kết. */
val QR_BOX = Box(0.39f, 0.68f, 0.22f, 0.22f)
