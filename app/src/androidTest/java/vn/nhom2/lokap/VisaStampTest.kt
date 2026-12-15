package vn.nhom2.lokap

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import vn.nhom2.lokap.core.image.drawVisaStamp
import android.graphics.Color
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test
import vn.nhom2.lokap.core.image.ImageProcessor
import vn.nhom2.lokap.core.image.StampRenderer
import vn.nhom2.lokap.domain.model.PhotoWatermarkStamp
import vn.nhom2.lokap.domain.model.PostFilterTemplate
import vn.nhom2.lokap.domain.model.VisaStamp

class VisaStampTest {
    @Test fun sceneChangesWithLandmarkAndBackgroundShowsThrough() {
        val date = LocalDate.of(2026, 12, 14)
        fun render(name: String, background: Int): Bitmap {
            val image = Bitmap.createBitmap(360, 360, Bitmap.Config.ARGB_8888)
            image.eraseColor(background)
            drawVisaStamp(Canvas(image), 360f, VisaStamp("Đà Nẵng", name), date)
            return image
        }

        val bridge = render("Cầu Rồng", Color.WHITE)
        val hills = render("Bán đảo Sơn Trà", Color.WHITE)
        val dark = render("Cầu Rồng", Color.BLACK)
        assertFalse(bridge.sameAs(hills))
        assertTrue(bridge.sameAs(render("Cầu Rồng", Color.WHITE)))
        val difference = Color.red(bridge.getPixel(245, 60)) - Color.red(dark.getPixel(245, 60))
        assertTrue(difference in 25..65)
    }

    @Test fun visaPrintsCaptureDateInsideFrame() {
        val source = Bitmap.createBitmap(1080, 1080, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        fun render(takenAt: String, frame: PostFilterTemplate = PostFilterTemplate.NONE) = StampRenderer().render(
            source, frame, PhotoWatermarkStamp.TRAVEL_PASSPORT, Instant.parse(takenAt), "Đà Nẵng", VisaStamp("Đà Nẵng")
        )
        val taken = render("2026-12-01T05:00:00Z")
        assertTrue(taken.sameAs(render("2026-12-01T06:00:00Z")))
        assertFalse(taken.sameAs(render("2026-12-14T05:00:00Z")))
        assertFalse(taken.sameAs(render("2026-12-01T05:00:00Z", PostFilterTemplate.POLAROID)))
    }

    @Test fun stampIsBakedIntoSquareJpegOnlyWhenSelected() {
        val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        val input = File.createTempFile("source", ".png", cache)
        val output = File.createTempFile("upload", ".jpg", cache)
        val processor = ImageProcessor()
        val visa = VisaStamp("Đà Nẵng")
        val takenAt = Instant.parse("2026-12-14T05:00:00Z")
        try {
            for ((width, height) in listOf(720 to 720, 1500 to 1200)) {
                val source = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                source.eraseColor(Color.WHITE)
                input.outputStream().use { source.compress(Bitmap.CompressFormat.PNG, 100, it) }
                source.recycle()
                val original = input.readBytes()
                for (stamp in listOf(null, visa)) {
                    processor.prepareForUpload(input, output) { square ->
                        if (stamp == null) square else StampRenderer().render(
                            square, PostFilterTemplate.NONE, PhotoWatermarkStamp.TRAVEL_PASSPORT, takenAt, "Đà Nẵng", stamp
                        )
                    }
                    val jpeg = BitmapFactory.decodeFile(output.path)
                    val side = minOf(width, height, 1080)
                    assertEquals(side, jpeg.width)
                    assertEquals(side, jpeg.height)
                    val row = IntArray(side)
                    var ink = 0
                    for (y in row.indices) {
                        jpeg.getPixels(row, 0, side, 0, y, side, 1)
                        for (x in row.indices) {
                            if (Color.red(row[x]) - Color.green(row[x]) > 60) {
                                assertTrue(x > side * 2 / 3 && y < side / 3)
                                ink++
                            }
                        }
                    }
                    jpeg.recycle()
                    if (stamp == null) assertEquals(0, ink) else assertTrue(ink > 500)
                    assertArrayEquals(original, input.readBytes())
                }
            }
        } finally {
            input.delete()
            output.delete()
        }
    }
}
