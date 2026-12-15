package vn.nhom2.lokap.collab

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import vn.nhom2.lokap.data.collab.*
import vn.nhom2.lokap.domain.collab.*

class TripDaoTest {
    @Test fun D05_coverChoiceSurvivesReopenAndGoesWithTheAccount() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "test-" + tripId() + ".db"
        suspend fun withDb(block: suspend (TripDao) -> Unit) {
            val db = Room.databaseBuilder(context,CollabDatabase::class.java,name).build()
            try { block(db.dao()) } finally { db.close() }
        }
        val mine = CoverDraft("trip",4,"photo","join","binh")
        try {
            withDb { dao ->
                dao.hold(CoverRow("binh",mine))
                dao.hold(CoverRow("binh",mine.copy(base=5)))
                dao.hold(CoverRow("chi",mine))
            }
            withDb { dao ->
                assertEquals(5,dao.cover("binh","trip").first()!!.draft.base)
                dao.wipe("binh")
                assertNull(dao.cover("binh","trip").first())
                assertEquals(mine,dao.cover("chi","trip").first()!!.draft)
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    @Test fun D04_reopenKeepsOnlyOwnRowsAndRejectsOldWorker() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "test-" + tripId() + ".db"
        fun open() = Room.databaseBuilder(context,CollabDatabase::class.java,name).build()
        suspend fun withDb(block: suspend (CollabDatabase) -> Unit) {
            val db = open()
            try { block(db) } finally { db.close() }
        }
        val first = TripDraft("binh","key","trip","join","round","A",status=DraftStatus.SENDING,
            boundStage="A",url="receipt")
        try {
            withDb { db ->
                db.dao().insert(DraftRow(first))
                db.dao().insert(DraftRow(first.copy(uid="chi",url=null)))
            }
            withDb { db ->
                val dao = db.dao()
                assertEquals(first,dao.find("binh","key")!!.draft)
                assertNull(dao.find("chi","key")!!.draft.url)
                assertNull(dao.find("an","key"))
                assertEquals(1,dao.count("binh"))
                assertTrue(dao.replace(first,first.copy(generation="new")))
                assertFalse(dao.replace(first,first.copy(status=DraftStatus.SENT)))
                assertEquals(1,dao.count("binh"))
            }
        } finally {
            context.deleteDatabase(name)
        }
    }
}
