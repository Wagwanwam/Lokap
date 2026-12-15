package vn.nhom2.lokap.data.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Đăng xuất: xoá ảnh nháp của người cũ trong cacheDir, giữ nguyên file khác. */
class ImageDraftCleanupTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test fun `xoa anh chup, anh loc mau, anh dai dien tam va ban chep tu thu vien`() {
        val cache = temporaryFolder.newFolder("cache")
        val shot = cache.resolve("lokap_1700000000000.jpg").apply { writeText("shot") }
        val filtered = cache.resolve("lokap_1700000000000_vintage.jpg").apply { writeText("filtered") }
        val avatar = cache.resolve("lokap_avatar_1700000000000.jpg").apply { writeText("avatar") }
        val gallery = cache.resolve("gallery").apply { mkdirs() }
        val copied = gallery.resolve("copy.jpg").apply { writeText("exif gps") }
        val other = cache.resolve("other.tmp").apply { writeText("keep") }
        val coilDir = cache.resolve("image_cache").apply { mkdirs() }

        deleteImageDrafts(cache)

        assertFalse(shot.exists())
        assertFalse(filtered.exists())
        assertFalse(avatar.exists())
        assertFalse(copied.exists())
        assertFalse(gallery.exists())
        // Cache ảnh Coil dọn riêng qua ImageLoader (giữ thư mục mở); file lạ không đụng tới
        assertTrue(coilDir.exists())
        assertEquals("keep", other.readText())
    }

    @Test fun `dang xuat don voice nhap cua app nhung giu tep khac`() {
        val cache = temporaryFolder.newFolder("cache")
        val voice = cache.resolve("voice").apply { mkdirs() }
        val name = "${java.util.UUID.randomUUID()}.m4a"
        val clip = voice.resolve(name).apply { writeText("draft") }
        val music = voice.resolve("music.m4a").apply { writeText("keep") }
        val outside = cache.resolve(name).apply { writeText("keep") }

        deleteImageDrafts(cache)

        assertFalse(clip.exists())
        assertTrue(music.exists())
        assertTrue(outside.exists())
    }

    @Test fun logoutDeletesWidgetFolder() {
        val cache = temporaryFolder.newFolder("cache")
        val widget = cache.resolve("widget").apply { mkdirs() }
        widget.resolve("photo.jpg").writeText("ảnh của bạn bè")
        widget.resolve("meta.properties").writeText("ownerId=alice")

        deleteImageDrafts(cache)

        assertFalse(widget.exists())
    }

    @Test fun logoutDeletesCopyLeftByInterruptedTripUpload() {
        val cache = temporaryFolder.newFolder("cache")
        val copy = newImageDraft(cache).apply { writeText("exif gps") }

        deleteImageDrafts(cache)

        assertFalse(copy.exists())
    }

    @Test fun `thu muc rong hoac chua co van chay`() {
        deleteImageDrafts(temporaryFolder.newFolder("empty"))
        deleteImageDrafts(temporaryFolder.root.resolve("missing"))
    }
}
