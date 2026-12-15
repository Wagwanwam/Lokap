package vn.nhom2.lokap.domain.studio

import java.time.YearMonth

/** Vị trí theo tỉ lệ trang, 0..1. */
data class Box(val x: Float, val y: Float, val w: Float, val h: Float,
    val rotation: Float = 0f, val radius: Float = 0f, val border: Float = 0f)

/**
 * [size] là cỡ chữ tính bằng point trên khổ rộng 20 cm. [member] là ô lời nhắn: trong sách nhóm chỉ nhận câu kể
 * do chính thành viên viết, chủ biên không gõ thay.
 */
data class TextBox(
    val box: Box, val size: Float, val hint: String = "", val bold: Boolean = false, val center: Boolean = false,
    val member: Boolean = false, val stamp: Boolean = false,
    val font: String? = null, val color: Int? = null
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

internal data class ArtworkText(val area: Box, val size: Float, val font: String, val color: Int,
    val bold: Boolean, val center: Boolean)
internal data class Design(val layout: Layout, val paperColor: Int, val photos: List<Box>, val labels: List<ArtworkText>)

// Trang chính khổ vuông từ lokap-mau-sach/*-chinh-vuong.json. Các trang khác dùng bố cục gốc.
private val designs = mapOf(
    Template.LOVE to Design(Layout.PAIR, 0xFFFDF2F8.toInt(),
        listOf(Box(0.049711f, 0.063062f, 0.389f, 0.425f, -1.35f, 0.0f, 0.009f),
            Box(0.060195f, 0.507939f, 0.389f, 0.425f, -1.35f, 0.0f, 0.009f)),
        listOf(ArtworkText(Box(0.508f, 0.0775f, 0.312f, 0.091f, 0.0f, 0.0f, 0.0f), 27f, "title", 0xFFBE185D.toInt(), true, true),
            ArtworkText(Box(0.509f, 0.273f, 0.428f, 0.2605f, 0.0f, 0.0f, 0.0f), 13f, "body", 0xFF18181B.toInt(), false, false),
            ArtworkText(Box(0.509f, 0.641f, 0.428f, 0.2605f, 0.0f, 0.0f, 0.0f), 13f, "body", 0xFF18181B.toInt(), false, false))),
    Template.PASSPORT to Design(Layout.STAGE, 0xFFFFFDF7.toInt(),
        listOf(Box(0.052f, 0.2065f, 0.896f, 0.394f, 0.0f, 0.0f, 0.006f),
            Box(0.06f, 0.6385f, 0.272f, 0.163f, 0.0f, 0.0f, 0.0f),
            Box(0.364f, 0.6385f, 0.272f, 0.163f, 0.0f, 0.0f, 0.0f),
            Box(0.668f, 0.6385f, 0.272f, 0.163f, 0.0f, 0.0f, 0.0f)),
        listOf(ArtworkText(Box(0.0875f, 0.046f, 0.225f, 0.075f, 0.0f, 0.0f, 0.0f), 32f, "title", 0xFF18181B.toInt(), true, false),
            ArtworkText(Box(0.0885f, 0.122f, 0.224f, 0.0425f, 0.0f, 0.0f, 0.0f), 18f, "title", 0xFF18181B.toInt(), false, false),
            ArtworkText(Box(0.7f, 0.078f, 0.2365f, 0.0605f, -6.0f, 0.0f, 0.0f), 19f, "body", 0xFFBE185D.toInt(), true, true),
            ArtworkText(Box(0.0565f, 0.8355f, 0.887f, 0.1175f, 0.0f, 0.0f, 0.0f), 13f, "body", 0xFF18181B.toInt(), false, false))),
    Template.DAYS to Design(Layout.MONTH, 0xFFF0FDF4.toInt(),
        listOf(),
        listOf(ArtworkText(Box(0.1505f, 0.089f, 0.699f, 0.0825f, 0.0f, 0.0f, 0.0f), 31f, "title", 0xFF18181B.toInt(), true, true))),
    Template.PARALLEL to Design(Layout.COMPARE, 0xFFEFF6FF.toInt(),
        listOf(Box(0.0725f, 0.075f, 0.3775f, 0.469f, 0.0f, 0.0f, 0.0f),
            Box(0.55f, 0.075f, 0.3775f, 0.469f, 0.0f, 0.0f, 0.0f)),
        listOf(ArtworkText(Box(0.153f, 0.58f, 0.216f, 0.0605f, 0.0f, 0.0f, 0.0f), 19f, "title", 0xFF18181B.toInt(), true, true),
            ArtworkText(Box(0.631f, 0.58f, 0.216f, 0.0605f, 0.0f, 0.0f, 0.0f), 19f, "title", 0xFF18181B.toInt(), true, true),
            ArtworkText(Box(0.09f, 0.7215f, 0.82f, 0.191f, 0.0f, 0.0f, 0.0f), 15f, "body", 0xFF18181B.toInt(), false, false))),
    Template.YOUTH to Design(Layout.CHAPTER, 0xFFEFF6FF.toInt(),
        listOf(Box(0.063f, 0.167f, 0.88f, 0.388f, 0.0f, 0.0f, 0.009f),
            Box(0.065f, 0.598f, 0.416f, 0.2065f, -1.45f, 0.0f, 0.009f),
            Box(0.525f, 0.598f, 0.416f, 0.2065f, 1.45f, 0.0f, 0.009f)),
        listOf(ArtworkText(Box(0.1055f, 0.042f, 0.24f, 0.083f, 0.0f, 0.0f, 0.0f), 34f, "title", 0xFF18181B.toInt(), true, false),
            ArtworkText(Box(0.0665f, 0.8275f, 0.87f, 0.118f, 0.0f, 0.0f, 0.0f), 13f, "body", 0xFF18181B.toInt(), false, false))),
    Template.DISTANCE to Design(Layout.TWIN, 0xFFFDF2F8.toInt(),
        listOf(Box(0.0645f, 0.1325f, 0.395f, 0.418f, 0.0f, 0.0085f, 0.0f),
            Box(0.5405f, 0.1325f, 0.395f, 0.418f, 0.0f, 0.0085f, 0.0f)),
        listOf(ArtworkText(Box(0.209f, 0.571f, 0.143f, 0.0495f, 0.0f, 0.0f, 0.0f), 17f, "title", 0xFF18181B.toInt(), false, true),
            ArtworkText(Box(0.685f, 0.571f, 0.143f, 0.0495f, 0.0f, 0.0f, 0.0f), 17f, "title", 0xFF18181B.toInt(), false, true),
            ArtworkText(Box(0.197f, 0.625f, 0.606f, 0.058f, 0.0f, 0.0f, 0.0f), 24f, "title", 0xFF18181B.toInt(), true, true),
            ArtworkText(Box(0.0665f, 0.714f, 0.4005f, 0.239f, 0.0f, 0.0f, 0.0f), 12f, "body", 0xFF18181B.toInt(), false, false),
            ArtworkText(Box(0.533f, 0.714f, 0.4005f, 0.239f, 0.0f, 0.0f, 0.0f), 12f, "body", 0xFF18181B.toInt(), false, false)))
)

internal fun Template.mainLayout() = designs.getValue(this).layout

internal fun Page.design(book: Book): Design? =
    if (book.templateVersion == 2 && book.paper == Paper.SQUARE)
        designs[book.template]?.takeIf { it.layout == layout }
    else null

internal fun Page.frames(book: Book): List<Box> {
    val art = design(book) ?: return frames()
    if (layout != Layout.MONTH) return art.photos
    val ym = runCatching { YearMonth.parse(month) }.getOrNull() ?: return emptyList()
    val first = ym.atDay(1).dayOfWeek.value - 1
    val gap = .007f
    val width = (.87f - 6 * gap) / 7
    val height = (.725f - 5 * gap) / 6
    return List(ym.lengthOfMonth()) { day ->
        val cell = first + day
        Box(.065f + cell % 7 * (width + gap), .193f + cell / 7 * (height + gap), width, height, radius = .01f)
    }
}

internal fun Page.texts(book: Book): List<TextBox> {
    val art = design(book) ?: return texts()
    return texts().mapIndexed { index, original ->
        val label = art.labels[index]
        original.copy(box = label.area, size = label.size, font = label.font, color = label.color,
            bold = label.bold, center = label.center)
    }
}

internal fun Page.hit(book: Book, x: Float, y: Float): Int? {
    val boxes = frames(book)
    return boxes.indices.reversed().firstOrNull { index ->
        val box = boxes[index]
        val angle = Math.toRadians(-box.rotation.toDouble())
        val dx = x - box.x - box.w / 2
        val dy = y - box.y - box.h / 2
        val u = kotlin.math.abs(dx * kotlin.math.cos(angle) - dy * kotlin.math.sin(angle))
        val v = kotlin.math.abs(dx * kotlin.math.sin(angle) + dy * kotlin.math.cos(angle))
        val a = maxOf(0.0, u - box.w / 2 + box.radius)
        val b = maxOf(0.0, v - box.h / 2 + box.radius)
        a*a + b*b <= box.radius * box.radius
    }
}
