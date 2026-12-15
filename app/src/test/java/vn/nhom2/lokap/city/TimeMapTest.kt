package vn.nhom2.lokap.city

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.nhom2.lokap.city.FakeCityRepository.Companion.approx
import vn.nhom2.lokap.city.FakeCityRepository.Companion.exact
import vn.nhom2.lokap.city.FakeCityRepository.Companion.item
import vn.nhom2.lokap.city.FakeCityRepository.Companion.range
import vn.nhom2.lokap.data.city.CityImageStore
import vn.nhom2.lokap.domain.city.ApprovedHistory
import vn.nhom2.lokap.domain.city.HistoryContent
import vn.nhom2.lokap.domain.city.TimeMap
import vn.nhom2.lokap.domain.city.YearKind
import vn.nhom2.lokap.domain.city.YearSpan

/** Logic thanh năm, bìa, so sánh và số đếm (docx mục 03, ca A04). */
class TimeMapTest {

    private val photos = listOf(
        item("a", years = exact(1990), angle = "Bờ Đông"),
        item("b", years = range(1995, 1998), angle = "Bờ Tây"),
        item("c", years = approx(2005), angle = "bờ đông "),
        item("d", years = exact(2020), angle = "Bờ Đông"),
        item("u", years = YearSpan.Unknown)
    )

    @Test
    fun `khoang nam phu moi nam trong khoang, khong phu nam ngoai`() {
        assertEquals(listOf("b"), TimeMap.view(photos, 1997).items.map { it.id })
        assertEquals(listOf("b"), TimeMap.view(photos, 1995).items.map { it.id })
        assertTrue(TimeMap.view(photos, 1999).isEmpty)
    }

    @Test
    fun `A04 nam trong bao chua co anh va goi y nam gan nhat, khong lay anh nam khac bu vao`() {
        val y2010 = TimeMap.view(photos, 2010)
        assertTrue(y2010.items.isEmpty())
        assertEquals("Chưa có ảnh năm 2010", y2010.emptyMessage)
        assertEquals(2005, y2010.nearestYear)
        assertNull(TimeMap.cover(photos, 2010))
        // Cách đều hai phía thì gợi ý năm trước
        assertEquals(1998, TimeMap.nearestYear(listOf(item("x", years = exact(1998)), item("y", years = exact(2002))), 2000))
    }

    @Test
    fun `A04 anh 1995-1998 mang nhan uoc luong o nam 1997`() {
        val shown = TimeMap.view(photos, 1997).items.single()
        assertTrue(shown.years.isEstimate)
        assertEquals("Ước lượng 1995–1998", shown.years.label)
        assertEquals("Khoảng năm 2005", TimeMap.view(photos, 2005).items.single().years.label)
    }

    @Test
    fun `anh chua ro nam chi o nhom rieng, khong bao gio o mot nam cu the`() {
        assertEquals(listOf("u"), TimeMap.unknown(photos).map { it.id })
        (1800..2026).forEach { year -> assertFalse(TimeMap.view(photos, year).items.any { it.id == "u" }) }
        assertFalse(TimeMap.chain(photos).any { it.id == "u" })
        assertEquals(listOf(1990, 1995, 1996, 1997, 1998, 2005, 2020), TimeMap.yearsWithPhotos(photos))
    }

    @Test
    fun `cung nam thi nam chinh xac dung truoc khoang nam, bia uu tien cung goc`() {
        val year = listOf(item("r", years = range(1999, 2001), angle = "Cổng"), item("e", years = exact(2000), angle = "Bờ Đông"))
        assertEquals(listOf("e", "r"), TimeMap.view(year, 2000).items.map { it.id })
        assertEquals("r", TimeMap.cover(year, 2000, preferAngle = "cổng")?.id)
        assertEquals("e", TimeMap.cover(year, 2000)?.id)
    }

    @Test
    fun `so sanh uu tien cap cung goc, khong co thi dat canh nhau, nam trong thi null`() {
        val same = TimeMap.compare(photos, 2020, 1990)
        assertTrue(same.sameAngle)
        assertEquals("a", same.older?.id)
        assertEquals("d", same.newer?.id)
        val sideBySide = TimeMap.compare(photos, 1997, 2020)
        assertFalse(sideBySide.sameAngle)
        assertEquals("b", sideBySide.older?.id)
        assertEquals("d", sideBySide.newer?.id)
        val empty = TimeMap.compare(photos, 1990, 2010)
        assertEquals("a", empty.older?.id)
        assertNull(empty.newer)
    }

    @Test
    fun `mot anh phu ca hai nam khong so voi chinh no`() {
        val only = listOf(item("b", years = range(1995, 1998)))
        val cmp = TimeMap.compare(only, 1995, 1998)
        assertEquals("b", cmp.older?.id)
        assertNull(cmp.newer)
    }

    @Test
    fun `so dem hien 200+ khi tai cham gioi han`() {
        assertEquals("3 tư liệu", TimeMap.countLabel(ApprovedHistory(photos.take(3), truncated = false)))
        assertEquals("200+ tư liệu", TimeMap.countLabel(ApprovedHistory(photos, truncated = true)))
    }

    @Test
    fun `thanh nam tu nam som nhat co anh toi nam nay`() {
        assertEquals(1990..2026, TimeMap.bounds(photos, 2026))
        assertEquals(1996..2026, TimeMap.bounds(emptyList(), 2026))
    }

    @Test
    fun `kiem tra nam giong rules`() {
        assertNull(YearSpan.Unknown.problem(2026))
        assertNull(range(1977, 2026).problem(2026))
        assertEquals("Khoảng năm tối đa 50 năm", range(1900, 1990).problem(2026))
        assertEquals("Năm đầu phải trước năm cuối", range(1998, 1995).problem(2026))
        assertEquals("Năm từ 1800 tới 2026", exact(2027).problem(2026))
        assertEquals("Nhập năm chụp", YearSpan(YearKind.EXACT, null, null).problem(2026))
        assertEquals(YearSpan(YearKind.APPROX, 1997, 1997), YearSpan(YearKind.APPROX, 1997, 2001).normalized())
        assertEquals(YearSpan.Unknown, YearSpan(YearKind.UNKNOWN, 1990, 1990).normalized())
    }

    @Test
    fun `nguon anh bat buoc`() {
        assertEquals("Ghi nguồn ảnh (ví dụ: ảnh tự chụp, album gia đình)", HistoryContent(source = " ").problem(2026))
        assertNull(HistoryContent(source = "Album").problem(2026))
    }

    @Test
    fun `anh tu lieu giu ti le va thu nho canh dai toi 1600`() {
        assertEquals(1600 to 1200, CityImageStore.targetSize(4000, 3000, 1600))
        assertEquals(900 to 1600, CityImageStore.targetSize(1800, 3200, 1600))
        assertEquals(800 to 600, CityImageStore.targetSize(800, 600, 1600))
        assertEquals(2, CityImageStore.sampleSize(4000, 3000, 1600))
        assertEquals(1, CityImageStore.sampleSize(3000, 2000, 1600))
    }
}
