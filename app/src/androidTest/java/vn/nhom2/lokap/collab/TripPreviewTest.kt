package vn.nhom2.lokap.collab

import android.graphics.Bitmap
import android.media.ExifInterface
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import vn.nhom2.lokap.core.image.ImageProcessor

class TripPreviewTest {
    @Test fun groupPreviewStripsGpsAndLeavesSourceIntact() {
        val dir = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        val input = File.createTempFile("trip-test-", ".jpg", dir)
        val preview = File.createTempFile("trip-test-", ".jpg", dir)
        try {
            val image = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
            input.outputStream().use { check(image.compress(Bitmap.CompressFormat.JPEG, 90, it)) }
            image.recycle()
            ExifInterface(input.absolutePath).apply {
                setAttribute(ExifInterface.TAG_GPS_LATITUDE, "16/1,0/1,0/1")
                setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, "N")
                setAttribute(ExifInterface.TAG_GPS_LONGITUDE, "108/1,0/1,0/1")
                setAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF, "E")
                saveAttributes()
            }
            ImageProcessor().prepareForUpload(input, preview)
            val before = ExifInterface(input.absolutePath)
            val after = ExifInterface(preview.absolutePath)
            for (tag in listOf(ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LONGITUDE)) {
                assertNotNull(before.getAttribute(tag))
                assertNull(after.getAttribute(tag))
            }
        } finally {
            input.delete()
            preview.delete()
        }
    }
}
