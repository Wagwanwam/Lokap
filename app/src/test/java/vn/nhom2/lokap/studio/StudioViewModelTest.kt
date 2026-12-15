package vn.nhom2.lokap.studio

import androidx.lifecycle.viewModelScope
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import vn.nhom2.lokap.collab.FakeTripRepository
import vn.nhom2.lokap.data.fake.FakeAuthRepository
import vn.nhom2.lokap.domain.collab.*
import vn.nhom2.lokap.domain.model.ConsentState
import vn.nhom2.lokap.domain.model.UsagePurpose
import vn.nhom2.lokap.domain.model.User
import vn.nhom2.lokap.domain.repository.AuthRepository
import vn.nhom2.lokap.domain.studio.*
import vn.nhom2.lokap.feature.studio.StudioViewModel

@OptIn(ExperimentalCoroutinesApi::class)
class StudioViewModelTest {
    @get:Rule val folder = TemporaryFolder()
    private val user = MutableStateFlow<User?>(User("binh", "binh", "Bình", null))
    private val auth = object : AuthRepository by FakeAuthRepository() { override val currentUser = user }
    private val me = TripMember("binh", "j-binh", "owner", Instant.EPOCH)
    private val photo = TripPhoto("p", "binh", "j-binh", "s1", Instant.EPOCH, "https://anh/p")
    private val album = TripAlbum(TripInfo("t", "Huế", "2026-12-15", "2026-12-18", "Asia/Ho_Chi_Minh"), me, listOf(me),
        listOf(TripStage("s1", "Huế", "2026-12-15", 0)), listOf(photo), emptyList(), emptyList())
    private val trips = FakeTripRepository(album)
    private val group = FakeGroupStudio().also { it.photos["p"] = photo }
    private val mine by lazy { FakeMyStudio(folder.root) }
    private val made = mutableListOf<StudioViewModel>()

    @Before fun start() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun stop() {
        made.forEach { it.viewModelScope.cancel() }
        Dispatchers.resetMain()
    }
    private fun open(trip: String?) = StudioViewModel(auth, mine, group, trips).also { made += it; it.load(trip) }

    @Test fun personalBookIsMadeFromChosenImagesOnThisPhone() = runTest {
        val vm = open(null)
        vm.create(Template.LOVE, "Đôi mình", Paper.A5, listOf("x", "y"))
        val info = mine.shelf.infos.value.single()
        val book = mine.shelf.versions.getValue(info.id to 1)
        assertEquals(setOf("own-x", "own-y"), book.photos().map { it.id }.toSet())
        assertEquals(Paper.A5, book.paper)
        assertEquals(0, group.opened)
        assertEquals(info.id, vm.ui.value.created)
    }

    @Test fun oneBrokenImageStillMakesTheBook() = runTest {
        mine.broken = "hong"
        val vm = open(null)
        vm.create(Template.YOUTH, "Lớp", Paper.SQUARE, listOf("x", "hong"))
        assertEquals(1, mine.shelf.infos.value.size)
        assertNotNull(vm.ui.value.notice)
    }

    @Test fun groupBookUsesTheAlbumAndOnlyGroupTemplates() = runTest {
        group.words["j-binh"] = Words("binh", "vui")
        val vm = open("t")
        vm.create(Template.PARALLEL, "x", Paper.SQUARE, emptyList())
        assertTrue(group.shelf.infos.value.isEmpty())
        vm.create(Template.PASSPORT, "Huế", Paper.SQUARE, emptyList())
        val book = group.shelf.versions.values.single()
        assertEquals(listOf("p"), book.photos().map { it.id })
        assertTrue("có chỗ cho câu kể", book.pages.any { page -> page.lines.values.any { it.word == "j-binh" } })
        assertTrue(mine.shelf.infos.value.isEmpty())
    }

    @Test fun contributorCannotCreateAGroupBook() = runTest {
        trips.albums.value = album.copy(me = me.copy(role = "contributor"))
        open("t").create(Template.PASSPORT, "Huế", Paper.SQUARE, emptyList())
        assertTrue(group.shelf.infos.value.isEmpty())
    }

    @Test fun authorAnswersFromTheExactPage() = runTest {
        val page = Page("", Layout.SOLO, mapOf(0 to Placed(PhotoRef("p", "j-binh"))))
        group.asks.value = listOf(Ask("a", "b", "Huế", 2, "p", ItemKind.PHOTO, "j-binh", "binh", UsagePurpose.PRINT, page,
            Paper.SQUARE, setOf("j-binh"), ConsentState.PENDING, Instant.EPOCH))
        val vm = open("t")
        assertEquals(page, vm.ui.value.asks.single().page)
        assertEquals("https://anh/p", vm.ui.value.material.photos[PhotoRef("p", "j-binh")])
        vm.answer("a", ConsentState.DECLINED)
        assertEquals(ConsentState.DECLINED, group.asks.value.single().state)
    }

    @Test fun writingMyOwnWords() = runTest {
        val vm = open("t")
        vm.say("  Mưa cả ngày  ")
        assertEquals(Words("binh", "Mưa cả ngày"), group.words["j-binh"])
        assertEquals("Mưa cả ngày", vm.ui.value.mine)
        vm.say("")
        assertNull(group.words["j-binh"])
        assertEquals("", vm.ui.value.mine)
    }

    @Test fun losingAccessClearsEverything() = runTest {
        group.shelf.put("b", 1, Book("Huế", Template.PASSPORT))
        val vm = open("t")
        assertEquals(1, vm.ui.value.books.size)
        trips.albums.value = null
        assertTrue(vm.ui.value.books.isEmpty() && vm.ui.value.material.photos.isEmpty())
    }
}
