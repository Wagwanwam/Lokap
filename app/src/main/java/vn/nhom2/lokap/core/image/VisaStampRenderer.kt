package vn.nhom2.lokap.core.image

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import androidx.core.graphics.PathParser
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import vn.nhom2.lokap.domain.model.VisaStamp

private val stampDateFormat = DateTimeFormatter.ofPattern("dd/MM/yyyy")
private val pine = 0xFF083F41.toInt()
private val paper = 0xFFFFF4D9.toInt()

/** Cùng hệ toạ độ 360 × 360 cho ảnh xem trước và JPEG đã cắt vuông. */
internal fun drawVisaStamp(canvas: Canvas, side: Float, stamp: VisaStamp, date: LocalDate) {
    val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    val saved = canvas.save()
    try {
        canvas.scale(side / 360f, side / 360f)
        canvas.translate(286f, 60f)
        canvas.rotate(5f)

        // Hai khuyết tròn ở đầu đường xé vé để lộ ảnh phía dưới.
        val ticket = Path().apply {
            fillType = Path.FillType.EVEN_ODD
            addRoundRect(-58f, -40f, 58f, 40f, 6f, 6f, Path.Direction.CW)
            addCircle(-58f, 19f, 4f, Path.Direction.CW)
            addCircle(58f, 19f, 4f, Path.Direction.CW)
        }
        canvas.clipRect(-58f, -40f, 58f, 40f)
        canvas.clipPath(ticket)
        // Giảm độ đục của cả nền một lần để lớp giấy không che ảnh bên dưới.
        val background = canvas.saveLayerAlpha(-58f, -40f, 58f, 40f, 210)
        canvas.drawColor(paper)
        ink.color = pine
        canvas.drawRoundRect(-55.5f, -37.5f, 55.5f, 37.5f, 4f, 4f, ink)
        drawLandscape(canvas, ink, stamp)
        canvas.restoreToCount(background)

        val city = stamp.province.trim()
            .removePrefix("Thành phố ").removePrefix("Tỉnh ").uppercase()
        ink.color = paper
        ink.textAlign = Paint.Align.CENTER
        ink.typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        ink.textSize = 15f
        val width = ink.measureText(city)
        if (width > 98f) ink.textSize *= 98f / width
        canvas.drawText(city, 0f, 11f, ink)

        ink.strokeWidth = 0.8f
        for (x in -52..50 step 5) {
            canvas.drawLine(x.toFloat(), 19f, x + 2.5f, 19f, ink)
        }
        ink.textAlign = Paint.Align.LEFT
        ink.textSize = 7f
        canvas.drawText("ĐÃ KHÁM PHÁ", -50f, 31f, ink)
        ink.textAlign = Paint.Align.RIGHT
        ink.typeface = Typeface.MONOSPACE
        ink.textSize = 8f
        canvas.drawText(date.format(stampDateFormat), 50f, 31f, ink)
    } finally {
        canvas.restoreToCount(saved)
    }
}

// Hình cắt lớp trong ô tranh 108 × 29. Dùng chung đường nét cho preview và JPEG.
private enum class Scene(val sky: Int, val distant: Int, outline: String) {
    PINES(0xFFFFD6B8.toInt(), 0xFF668F91.toInt(),
        "M0 22 Q22 12 48 24 Q77 28 108 15 V29 H0Z " +
        "M7 18 L12 14 L10 14 L15 10 L20 14 L18 14 L23 18Z " +
        "M20 21 L26 13 L24 14 L27 9 L31 15 L29 14 L34 21Z " +
        "M84 23 L92 12 L89 13 L94 4 L99 13 L96 12 L104 23Z"),
    BRIDGE(0xFFFFE2A2.toInt(), 0xFF51A6A1.toInt(),
        "M0 23 H108 V25 H0Z M4 23 Q30 -9 56 23 H52 Q30 -2 8 23Z " +
        "M52 23 Q76 -4 102 23 H98 Q76 3 56 23Z M28 10 H30 V28 H28Z " +
        "M75 12 H77 V28 H75Z M51 24 H56 V29 H51Z"),
    CITY(0xFFFFC3AD.toInt(), 0xFF877C97.toInt(),
        "M0 29 V21 H10 V15 H15 V20 H23 V12 H32 V23 H38 V17 H44 V9 H47 V4 H49 V0 " +
        "H50 V6 H53 V13 H56 V21 H64 V16 H70 V24 H83 V19 H90 V10 L96 7 V22 H100 V15 H108 V29Z"),
    TEMPLE(0xFFFFDB9B.toInt(), 0xFFAC7563.toInt(),
        "M0 25 H27 V21 H34 V16 L28 13 Q42 15 54 6 Q66 15 80 13 L74 16 H69 V21 H81 V25 H108 V29 H0Z " +
        "M39 17 V21 H43 V17Z M49 17 V21 H58 V17Z M63 17 V21 H66 V17Z " +
        "M41 6 Q48 7 54 1 Q60 7 67 6 L63 9 H45Z"),
    LAKE(0xFFFFE1AA.toInt(), 0xFF69ADAA.toInt(),
        "M0 26 H39 V22 H43 V17 H40 L45 14 H46 V11 H44 L49 8 H50 V5 L54 2 L58 5 V8 H59 " +
        "L64 11 H62 V14 H63 L68 17 H65 V22 H69 V26 H108 V27 H0Z " +
        "M47 22 V18 H50 V22Z M53 22 V18 H56 V22Z M59 22 V18 H62 V22Z"),
    BOAT(0xFFFFE9B6.toInt(), 0xFF4FAEB2.toInt(),
        "M21 21 H58 L51 26 H28Z M39 20 L39 4 Q28 11 27 20Z M41 20 V7 L53 20Z " +
        "M0 27 H25 V28 H0Z M67 23 H91 V24 H67Z M79 27 H108 V28 H79Z"),
    BAY(0xFFFCE2B1.toInt(), 0xFF64AFAB.toInt(),
        "M0 25 Q8 23 11 15 Q15 10 20 15 L25 24 H32 Q38 23 39 9 Q47 -1 54 11 L59 23 L64 25Z " +
        "M78 24 L86 21 L91 9 Q98 4 101 13 L108 17 V24Z M10 27 H46 V28 H10Z"),
    HILLS(0xFFFFE6B7.toInt(), 0xFF71A480.toInt(),
        "M0 18 Q24 9 54 23 Q84 10 108 13 V29 H0Z " +
        "M0 22 Q26 14 53 26 Q77 17 108 17 V19 Q78 19 53 28 Q26 16 0 24Z " +
        "M0 27 Q21 20 40 27 Q21 22 0 29Z");

    val shape = PathParser.createPathFromPathData(outline).apply {
        if (name != "PINES") fillType = Path.FillType.EVEN_ODD
    }
}

private fun sceneFor(place: String): Scene? = when {
    place.contains("CẦU ") || place == "ĐÀ NẴNG" -> Scene.BRIDGE
    place.contains("HỒ GƯƠM") || place.contains("HOÀN KIẾM") || place == "HÀ NỘI" -> Scene.LAKE
    place.contains("CHÙA ") || place.contains("ĐẠI NỘI") || place.contains("HỘI AN") -> Scene.TEMPLE
    place.contains("ĐÀ LẠT") || place.contains("LANGBIANG") -> Scene.PINES
    place.contains("HẠ LONG") || place.contains("TRÀNG AN") || place.contains("NGŨ HÀNH SƠN") -> Scene.BAY
    place.contains("BIỂN ") || place.contains("NHA TRANG") || place.contains("PHÚ QUỐC") -> Scene.BOAT
    place.contains("LANDMARK 81") || place.contains("HỒ CHÍ MINH") -> Scene.CITY
    place.contains("ĐỒI ") || place.contains("SA PA") || place.contains("SƠN TRÀ") -> Scene.HILLS
    else -> when (place) {
        "LÂM ĐỒNG", "GIA LAI", "ĐẮK LẮK" -> Scene.PINES
        "HUẾ", "BẮC NINH", "PHÚ THỌ", "HƯNG YÊN" -> Scene.TEMPLE
        "QUẢNG NINH", "NINH BÌNH", "CAO BẰNG", "LẠNG SƠN" -> Scene.BAY
        "HẢI PHÒNG", "KHÁNH HÒA", "CÀ MAU", "CẦN THƠ", "VĨNH LONG",
        "THANH HÓA", "NGHỆ AN", "HÀ TĨNH", "QUẢNG TRỊ", "QUẢNG NGÃI" -> Scene.BOAT
        "ĐỒNG NAI" -> Scene.CITY
        else -> null
    }
}

private fun drawLandscape(canvas: Canvas, ink: Paint, stamp: VisaStamp) {
    val province = stamp.province.removePrefix("Thành phố ").removePrefix("Tỉnh ").trim().uppercase()
    val place = stamp.placeName.trim().uppercase()
    val scene = sceneFor(place) ?: sceneFor(province) ?: Scene.HILLS
    // Cùng một địa danh luôn có cùng đường chân trời, kể cả khi đăng lại vào ngày khác.
    val seed = ("$province|$place|" + stamp.placeId).hashCode()
    val saved = canvas.save()
    canvas.translate(-54f, -36f)
    canvas.clipPath(Path().apply { addRoundRect(0f, 0f, 108f, 29f, 3f, 3f, Path.Direction.CW) })
    canvas.drawColor(scene.sky)
    ink.color = 0xFFFF642D.toInt()
    canvas.drawCircle(69f + (seed and 15), 10f + ((seed ushr 4) and 3), 8f, ink)
    ink.color = scene.distant
    val horizon = Path().apply {
        moveTo(0f, 29f)
        for (i in 0..6) {
            val height = (seed ushr (6 + i * 3)) and 7
            lineTo(i * 18f, 21f - height - (i % 2) * 3f)
        }
        lineTo(108f, 29f)
        close()
    }
    canvas.drawPath(horizon, ink)
    ink.color = pine
    canvas.drawPath(scene.shape, ink)
    ink.typeface = Typeface.DEFAULT_BOLD
    ink.textSize = 7.5f
    ink.letterSpacing = 0.12f
    canvas.drawText("LOKAP", 4f, 9f, ink)
    ink.letterSpacing = 0f
    canvas.restoreToCount(saved)
}