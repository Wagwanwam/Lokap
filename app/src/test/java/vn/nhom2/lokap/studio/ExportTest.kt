package vn.nhom2.lokap.studio

import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import vn.nhom2.lokap.domain.model.UsagePurpose
import vn.nhom2.lokap.domain.studio.*

@OptIn(ExperimentalCoroutinesApi::class)
class ExportTest {
    @get:Rule val folder = TemporaryFolder()
    private val denied = Issue.Denied(0, "anh", Permit.REFUSED)
    private var issues: List<Issue> = emptyList()
    private var drawn = 0
    private var during: suspend () -> Unit = {}
    private val job = ExportJob("sach", 3, UsagePurpose.PRINT)
    private fun export() = BookExport(folder.root, { issues }) { file -> drawn++; during(); file.writeText("pdf $drawn") }
    private fun files() = folder.root.walk().filter { it.isFile }.toList()

    @Test fun D09_doubleTapGivesOneFile() = runTest(UnconfinedTestDispatcher()) {
        val export = export()
        val hold = CompletableDeferred<Unit>()
        during = { hold.await() }
        val taps = List(2) { async { export.run(job) } }
        hold.complete(Unit)
        val made = taps.map { (it.await() as Exported.Ready).file }
        assertEquals(made[0], made[1])
        assertEquals(1, drawn)
        assertEquals(1, files().size)
        // Mở lại app rồi bấm lần nữa cũng là tệp đó.
        assertEquals(made[0], (export().run(job) as Exported.Ready).file)
        assertEquals(1, drawn)
    }

    @Test fun B05_blockedBookIsNeverDrawn() = runTest {
        issues = listOf(denied)
        assertEquals(Exported.Blocked(listOf(denied)), export().run(job))
        assertEquals(0, drawn)
        assertTrue(files().isEmpty())
    }

    @Test fun B06_revokedWhileRenderingDeliversNothing() = runTest {
        during = { issues = listOf(denied) }
        assertEquals(Exported.Blocked(listOf(denied)), export().run(job))
        assertEquals(1, drawn)
        assertTrue("không để lại tệp", files().isEmpty())
    }

    @Test fun B06_revokedAfterRenderingStopsDelivery() = runTest {
        val export = export()
        val ready = export.run(job) as Exported.Ready
        issues = listOf(denied)
        var given: File? = null
        assertEquals(Exported.Blocked(listOf(denied)), export.deliver(job) { given = it })
        assertEquals(null, given)
        assertTrue(!ready.file.exists())
        issues = emptyList()
        assertTrue(export.deliver(job) { given = it } is Exported.Blocked)
    }

    @Test fun deliveringCopiesTheSameFile() = runTest {
        val export = export()
        export.run(job)
        var text = ""
        assertTrue(export.deliver(job) { text = it.readText() } is Exported.Ready)
        assertEquals("pdf 1", text)
    }

    @Test fun warningsDoNotStopExport() = runTest {
        issues = listOf(Issue.Blurry(0, 0, 183, 1772))
        assertTrue(export().run(job) is Exported.Ready)
    }

    @Test fun brokenDrawingLeavesNothingAndCanRetry() = runTest {
        during = { error("hết bộ nhớ") }
        assertTrue(runCatching { export().run(job) }.isFailure)
        assertTrue(files().isEmpty())
        during = {}
        assertTrue(export().run(job) is Exported.Ready)
    }

    @Test fun codeDependsOnBookVersionAndPurpose() {
        val codes = listOf(job, job.copy(version = 4), job.copy(purpose = UsagePurpose.EXPORT_FILE), job.copy(book = "khac")).map { it.code }
        assertEquals(4, codes.toSet().size)
        assertNotEquals("", job.code)
    }
}
