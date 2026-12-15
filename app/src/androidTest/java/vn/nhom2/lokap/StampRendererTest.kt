package vn.nhom2.lokap

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.time.Instant
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import vn.nhom2.lokap.core.image.ImageProcessor
import vn.nhom2.lokap.core.image.StampRenderer
import vn.nhom2.lokap.feature.composer.PhotoWatermarkStamp
import vn.nhom2.lokap.feature.composer.PostFilterTemplate

@RunWith(AndroidJUnit4::class)
class StampRendererTest {
    private val source = Bitmap.createBitmap(1080, 1080, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }
    private fun render(stamp: PhotoWatermarkStamp, frame: PostFilterTemplate = PostFilterTemplate.NONE) =
        StampRenderer().render(source, frame, stamp, Instant.EPOCH, "Đà Nẵng")

    @Test fun noneReturnsSamePixels() {
        assertTrue(source.sameAs(render(PhotoWatermarkStamp.NONE)))
    }

    @Test fun stampChangesPixelsInCorner() {
        val result = render(PhotoWatermarkStamp.KODAK_FILM_35MM)
        assertNotEquals(Color.BLUE, result.getPixel(8, 8))
        assertEquals(Color.BLUE, source.getPixel(8, 8))
    }

    @Test fun outputKeeps1080Width() {
        for (stamp in PhotoWatermarkStamp.entries.drop(1)) {
            val result = render(stamp)
            assertEquals(1080, result.width)
            assertEquals(1080, result.height)
            assertFalse(stamp.name, result.sameAs(source))
            result.recycle()
        }
        for (frame in PostFilterTemplate.entries.drop(1)) {
            val result = render(PhotoWatermarkStamp.NONE, frame)
            assertFalse(frame.name, result.sameAs(source))
            result.recycle()
        }
    }

    @Test fun uploadWritesFrameIntoJpeg() {
        val dir = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        val input = File.createTempFile("stamp-in", ".jpg", dir)
        val output = File.createTempFile("stamp-out", ".jpg", dir)
        try {
            input.outputStream().use { source.compress(Bitmap.CompressFormat.JPEG, 95, it) }
            ImageProcessor().prepareForUpload(input, output) { square ->
                StampRenderer().render(square, PostFilterTemplate.NONE, PhotoWatermarkStamp.ART_POLAROID,
                    Instant.EPOCH, "Việt Nam")
            }
            val decoded = BitmapFactory.decodeFile(output.path)
            assertEquals(1080, decoded.width)
            assertTrue(Color.red(decoded.getPixel(8, 8)) > 200)
            assertTrue(Color.blue(decoded.getPixel(540, 540)) > 200)
        } finally {
            input.delete()
            output.delete()
        }
    }
}
