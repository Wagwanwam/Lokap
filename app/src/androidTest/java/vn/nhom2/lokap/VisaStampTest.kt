package vn.nhom2.lokap

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import vn.nhom2.lokap.core.image.drawVisaStamp
import android.graphics.Color
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test
import vn.nhom2.lokap.core.image.ImageProcessor
import vn.nhom2.lokap.domain.repository.VisaStamp

class VisaStampTest {
    @Test fun sceneChangesWithLandmarkAndBackgroundShowsThrough() {
        val date = LocalDate.of(2026, 12, 14)
        fun render(name: String, background: Int): Bitmap {
            val image = Bitmap.createBitmap(360, 360, Bitmap.Config.ARGB_8888)
            image.eraseColor(background)
            drawVisaStamp(Canvas(image), 360f, VisaStamp("Đà Nẵng", date, name))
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

    @Test fun stampIsBakedIntoSquareJpegOnlyWhenSelected() {
        val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        val input = File.createTempFile("source", ".png", cache)
        val output = File.createTempFile("upload", ".jpg", cache)
        val processor = ImageProcessor()
        val visa = VisaStamp("Đà Nẵng", LocalDate.of(2026, 12, 14))
        try {
            for ((width, height) in listOf(720 to 720, 1500 to 1200)) {
                val source = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                source.eraseColor(Color.WHITE)
                input.outputStream().use { source.compress(Bitmap.CompressFormat.PNG, 100, it) }
                source.recycle()
                val original = input.readBytes()
                for (stamp in listOf(null, visa)) {
                    processor.prepareForUpload(input, output, visaStamp = stamp)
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
