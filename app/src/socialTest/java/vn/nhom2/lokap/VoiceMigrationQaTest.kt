package vn.nhom2.lokap

import android.content.Context
import android.os.Bundle
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import vn.nhom2.lokap.data.local.LokapDatabase

@RunWith(AndroidJUnit4::class)
class VoiceMigrationQaTest {
    @Test fun upgradeExistingQueue() = runBlocking {
        check(BuildConfig.BUILD_TYPE == "qa" && BuildConfig.FIREBASE_PROJECT_ID == "demo-lokap-social")
        val inst = InstrumentationRegistry.getInstrumentation()
        val ctx = inst.targetContext
        fun log(text: String) = inst.sendStatus(0, Bundle().apply { putString("stream", "\nHONOR_VOICE $text\n") })
        val name = "qa_voice_" + UUID.randomUUID() + ".db"
        val pending = File.createTempFile("qa-migration-", ".jpg", ctx.cacheDir)
        try {
            pending.writeText("pending-fixture")
            // SQL from generated LokapDatabase_Impl v2, before audio fields.
            ctx.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { db ->
                db.execSQL("""CREATE TABLE posts (
                    id TEXT NOT NULL, authorId TEXT NOT NULL, authorUsername TEXT NOT NULL,
                    authorDisplayName TEXT NOT NULL, authorAvatarUrl TEXT, imagePath TEXT NOT NULL,
                    localImagePath TEXT, remoteImageUrl TEXT, caption TEXT, audience TEXT NOT NULL,
                    locationLevel TEXT NOT NULL, provinceCode TEXT, provinceName TEXT, wardCode TEXT,
                    wardName TEXT, placeId TEXT, placeName TEXT, landmarkId TEXT, displayLat REAL,
                    displayLng REAL, takenAt INTEGER NOT NULL, publicVisibleAt INTEGER, createdAt INTEGER NOT NULL,
                    reactionsJson TEXT NOT NULL, myReaction TEXT, sendState TEXT NOT NULL,
                    inFriendFeed INTEGER NOT NULL, inPublicFeed INTEGER NOT NULL, pendingDelayDays INTEGER NOT NULL,
                    pendingRecipientId TEXT, pendingExactLat REAL, pendingExactLng REAL, pendingAccuracyM REAL,
                    PRIMARY KEY(id))""")
                db.execSQL("""INSERT INTO posts (id,authorId,authorUsername,authorDisplayName,imagePath,
                    localImagePath,caption,audience,locationLevel,takenAt,createdAt,reactionsJson,sendState,
                    inFriendFeed,inPublicFeed,pendingDelayDays,pendingRecipientId)
                    VALUES ('queue','a','a','QA A','',?,'before upgrade','DIRECT','COUNTRY',1,2,'[]',
                    'PENDING',1,0,0,'b')""", arrayOf(pending.absolutePath))
                db.execSQL("""INSERT INTO posts (id,authorId,authorUsername,authorDisplayName,imagePath,
                    remoteImageUrl,caption,audience,locationLevel,takenAt,createdAt,reactionsJson,sendState,
                    inFriendFeed,inPublicFeed,pendingDelayDays)
                    VALUES ('old','a','a','QA A','old-id','https://example.invalid/old.jpg','old photo',
                    'FRIENDS','COUNTRY',1,2,'[]','SENT',1,0,0)""")
                db.version = 2
                db.rawQuery("PRAGMA table_info(posts)", null).use { check(it.count == 33) }
                log("v2 database created, 33 columns, 1 PENDING + 1 SENT, no audio columns")
            }
            repeat(2) { attempt ->
                val room = Room.databaseBuilder(ctx, LokapDatabase::class.java, name)
                    .addMigrations(LokapDatabase.MIGRATION_2_3).build()
                try {
                    val dao = room.postDao()
                    val row = dao.getPending().single()
                    check(row.id == "queue" && row.sendState == "PENDING")
                    check(row.localImagePath == pending.absolutePath && pending.readText() == "pending-fixture")
                    check(row.pendingRecipientId == "b" && row.caption == "before upgrade" && row.inFriendFeed)
                    val old = checkNotNull(dao.getById("old"))
                    check(old.sendState == "SENT" && old.remoteImageUrl == "https://example.invalid/old.jpg" && old.caption == "old photo")
                    for (image in listOf(row, old)) {
                        check(image.localAudioPath == null && image.remoteAudioUrl == null && image.audioDurationMs == null)
                    }
                    val sql = room.openHelper.readableDatabase
                    check(sql.version == 3)
                    sql.query("PRAGMA table_info(posts)").use { check(it.count == 36) }
                    log("v3 open=${attempt+1} columns=36 pendingPathAndRecipientIntact=true oldSentPhotoIntact=true audioFieldsNull=true")
                } finally { room.close() }
            }
        } finally {
            pending.delete()
            ctx.deleteDatabase(name)
        }
        Unit
    }
}
