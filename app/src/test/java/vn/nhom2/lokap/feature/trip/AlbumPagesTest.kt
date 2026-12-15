package vn.nhom2.lokap.feature.trip

import java.time.Instant
import org.junit.Assert.*
import org.junit.Test
import vn.nhom2.lokap.domain.collab.*

class AlbumPagesTest {
    private fun album(count: Int = 0, role: String = "editor", locked: Boolean = false): TripAlbum {
        val info = TripInfo("t", "Huế", "2026-12-01", "2026-12-20", "UTC", locked = locked)
        val me = TripMember("u", "j", role, Instant.EPOCH)
        val leg = TripStage("a", "Đại Nội", info.start, 1)
        val photos = List(count) { TripPhoto("p$it", "u", "j", "a", Instant.EPOCH, "") }
        return TripAlbum(info, me, listOf(me), listOf(leg), photos, emptyList(), emptyList())
    }

    @Test fun photosAreKeptInOrderAndEveryStageHasAPage() {
        for ((count, sizes) in listOf(0 to listOf(0), 4 to listOf(4), 5 to listOf(4,1), 11 to listOf(4,6,1))) {
            val a = album(count)
            val pages = a.bookPages()
            val legs = pages.filterIsInstance<AlbumPage.Leg>()
            assertEquals(sizes, legs.map { it.photos.size })
            assertEquals(a.photos, legs.flatMap { it.photos })
            assertEquals(pages.size, pages.distinctBy { it.key }.size)
            assertEquals(AlbumPage.Cover, pages.first())
            assertEquals(AlbumPage.AddLeg, pages.last())
        }
    }

    @Test fun preserveStageOrderAndPageAfterOtherLegGrows() {
        val a = album(11)
        val first = TripStage("b", "Cầu Trường Tiền", a.info.start, 0)
        val two = a.copy(stages = listOf(first) + a.stages)
        val before = two.bookPages()
        val after = two.copy(photos = a.photos.map { it.copy(id = "b"+it.id, stage = "b") } + a.photos).bookPages()
        assertEquals("b", (before[1] as AlbumPage.Leg).stage.id)
        assertEquals(4, after.positionOf(before[2].key))
    }

    @Test fun onlyEditorsOfOpenAlbumsCanAddStages() {
        for (a in listOf(album(role="viewer"), album(role="contributor"), album(locked=true))) {
            assertFalse(a.bookPages().contains(AlbumPage.AddLeg))
            assertEquals(listOf(AlbumPage.Cover), a.copy(stages=emptyList()).bookPages())
        }
        assertEquals(listOf(AlbumPage.Cover, AlbumPage.AddLeg), album().copy(stages=emptyList()).bookPages())
    }

    @Test fun fallbackWhenCurrentPageDisappears() {
        val expanded = album(11).bookPages()
        val reduced = album(2).bookPages()
        assertEquals(1, reduced.positionOf(expanded[3].key))
        assertEquals(0, reduced.positionOf("leg:unknown:0"))
        assertEquals(0, album(role="viewer").bookPages().positionOf("add"))
    }

    @Test fun inactiveEditorsAndViewersCannotAddStages() {
        val inactive = album(2).let { it.copy(me = it.me.copy(active = false)) }
        assertFalse(inactive.bookPages().contains(AlbumPage.AddLeg))
        assertTrue(album(role = "owner").bookPages().last() == AlbumPage.AddLeg)
        assertEquals(2, album(2, role = "viewer").bookPages().size)
    }

    @Test fun dateLabels() {
        assertEquals("15/12/2026", tripDates("2026-12-15","2026-12-15"))
        assertEquals("12–15/12/2026", tripDates("2026-12-12","2026-12-15"))
        assertEquals("28/11 – 02/12/2026", tripDates("2026-11-28","2026-12-02"))
        assertEquals("30/12/2026 – 02/01/2027", tripDates("2026-12-30","2027-01-02"))
        assertEquals("2026-02-30", tripDates("2026-02-30"))
        assertEquals("?", tripDates("?"))
    }

    @Test fun coverIndexIsStableAndInRange() {
        assertEquals(1, coverIndex("a"))
        assertEquals(0, coverIndex("polygenelubricants"))
        assertEquals(setOf(0,1,2,3), (1..100).map { coverIndex("id$it") }.toSet())
    }
}
