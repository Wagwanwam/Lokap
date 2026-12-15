package vn.nhom2.lokap

import android.content.Context
import android.os.Bundle
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.WorkManager
import com.google.firebase.Timestamp
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.Source
import dagger.Lazy
import java.util.Date
import javax.inject.Provider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import vn.nhom2.lokap.core.image.ImageProcessor
import vn.nhom2.lokap.core.notifications.PushTrigger
import vn.nhom2.lokap.data.local.LocalCache
import vn.nhom2.lokap.data.local.LokapDatabase
import vn.nhom2.lokap.data.local.PostDao
import vn.nhom2.lokap.data.local.PostEntity
import vn.nhom2.lokap.data.local.RefreshThrottles
import vn.nhom2.lokap.data.remote.CloudinaryUploader
import vn.nhom2.lokap.data.local.ReportedPostStore
import vn.nhom2.lokap.data.remote.RelayClient
import vn.nhom2.lokap.data.remote.Fs
import vn.nhom2.lokap.data.remote.toAuthorMap
import vn.nhom2.lokap.data.repository.FirestorePostRepository
import vn.nhom2.lokap.data.repository.FirestoreSocialRepository
import vn.nhom2.lokap.data.repository.UploadOutcome
import vn.nhom2.lokap.domain.model.Audience
import vn.nhom2.lokap.domain.model.FriendStatus

/** Run separately after tools/seed_social_emulator.py, with -e socialEmulator true. */
@RunWith(AndroidJUnit4::class)
class FriendshipVisibilityDeviceTest {
    /** Chạy riêng với -e directPhotoEmulator true sau khi seed lại hai tài khoản chưa có hội thoại. */
    @Test
    fun directUploadDeliversOnceToChatAndInbox() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("directPhotoEmulator") == "true")
        check(BuildConfig.BUILD_TYPE == "qa" && BuildConfig.FIREBASE_EMULATOR_HOST == "127.0.0.1")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val a = Client(context, SocialEmulatorFixture.open(context, true))
        val b = Client(context, SocialEmulatorFixture.open(context, false))
        try {
            withTimeout(60_000) {
                a.social.sendFriendRequest(b.uid).getOrThrow()
                b.social.acceptFriendRequest(a.uid).getOrThrow()
                val pair = Fs.pairId(a.uid, b.uid)
                val chat = a.fixture.db.document("conversations/$pair")
                val notices = b.fixture.db.collection("users/${b.uid}/notifications")
                a.publish(b.uid, "chat")
                a.posts.refreshUserPosts(a.uid).getOrThrow()
                val postId = "${a.uid}-chat-direct"
                val photo = checkNotNull(a.dao.getById(postId))
                val waiting = photo.copy(sendState = "PENDING", pendingRecipientId = b.uid)
                check(!chat.get(Source.SERVER).await().exists())
                // Worker bị ngắt sau khi đã ghi bài, rồi bị ngắt sau khi đã ghi tin nhưng chưa cập nhật Room.
                repeat(2) {
                    a.dao.upsert(waiting)
                    check(a.posts.upload(postId) == UploadOutcome.DONE)
                    check(a.dao.getById(postId)?.sendState == "SENT")
                }
                check(chat.get(Source.SERVER).await().exists()) { "Missing conversation after direct upload" }
                val message = chat.collection("messages").get(Source.SERVER).await().documents.single()
                check(message.get("replyTo") == mapOf("postId" to postId, "authorId" to a.uid))
                check(message.getString("body") != photo.caption)
                val alerts = notices.get(Source.SERVER).await().documents.filter {
                    it.getString("type") in setOf("NEW_POST", "NEW_MESSAGE")
                }
                check(alerts.single().getString("conversationId") == pair)
                for (client in listOf(a, b)) {
                    val received = client.fixture.content.observeChat(pair).first {
                        it.getOrThrow().messages.singleOrNull()?.attachedPost?.id == postId
                    }.getOrThrow().messages.single()
                    check(received.replyToPost == null && received.body == null)
                    check(received.attachedPost?.imageUrl == photo.remoteImageUrl)
                    check(received.attachedPost?.caption == photo.caption)
                    check(received.attachedPost?.audience == Audience.DIRECT)
                }
                b.fixture.content.observeInbox().first {
                    it.getOrThrow().singleOrNull()?.let { c ->
                        c.id == pair && c.unreadCount == 1 && c.lastMessagePreview == message.getString("body")
                    } == true
                }
                b.fixture.content.send(pair, "Trả lời ảnh", checkNotNull(a.posts.observePost(postId).first())).getOrThrow()
                a.fixture.content.observeChat(pair).first {
                    it.getOrThrow().messages.lastOrNull()?.replyToPost?.id == postId
                }
                a.fixture.content.delete(pair, message.id).getOrThrow()
                check(a.posts.upload(postId) == UploadOutcome.DONE)
                check(!message.reference.get(Source.SERVER).await().exists())
                check(!notices.document(alerts.single().id).get(Source.SERVER).await().exists())
                passed("direct photo, retry, both chat views, unread inbox, reply and deletion")

                // Gửi chiều ngược lại khi người nhận đang ở trong chat, lần này không có chú thích.
                val openChat = a.fixture.content.observeChat(pair).produceIn(this)
                try {
                    openChat.receive().getOrThrow()
                    b.publish(a.uid, "chat")
                    b.posts.refreshUserPosts(b.uid).getOrThrow()
                    val other = checkNotNull(b.dao.getById("${b.uid}-chat-direct"))
                    b.dao.upsert(other.copy(caption = null, sendState = "PENDING", pendingRecipientId = a.uid))
                    check(b.posts.upload(other.id) == UploadOutcome.DONE)
                    val incoming = openChat.receiveAsFlow().first {
                        it.getOrThrow().messages.lastOrNull()?.attachedPost?.id == other.id
                    }.getOrThrow().messages.last()
                    check(incoming.attachedPost?.caption == null && incoming.body == null)
                    check(incoming.senderId == b.uid)
                    passed("second sender, no caption, live update in an existing conversation")
                } finally {
                    openChat.cancel()
                }
            }
        } finally {
            withContext(NonCancellable) { b.close(); a.close() }
        }
    }

    @Test
    fun unfriendBlockAndUnblockWithBothFeedsOpen() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("socialEmulator") == "true")
        check(BuildConfig.BUILD_TYPE == "qa" && BuildConfig.FIREBASE_EMULATOR_HOST == "127.0.0.1")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val clients = mutableListOf<Client>()
        try {
            withTimeout(120_000) {
                suspend fun open(first: Boolean) = Client(context, SocialEmulatorFixture.open(context, first))
                    .also { clients.add(it) }
                val a = open(true)
                val b = open(false)
                val pair = Fs.pairId(a.uid, b.uid)
                val sides = listOf(a to b, b to a)
                suspend fun verifyRelationship(friends: Boolean) {
                    val db = a.fixture.db
                    val link = db.document("friendships/$pair").get(Source.SERVER).await()
                    if (friends) check(link.getString("status") == "accepted") else check(!link.exists())
                    for ((client, other) in sides) {
                        val profile = db.document("users/${client.uid}").get(Source.SERVER).await()
                        check(profile.getLong("friendCount") == if (friends) 1L else 0L)
                        client.social.refresh().getOrThrow()
                        val graph = client.social.graph.value
                        check((graph.statusOf(other.uid) == FriendStatus.FRIENDS) == friends)
                        check(graph.friendCount == if (friends) 1 else 0)
                    }
                }

                suspend fun connect(round: String) {
                    a.social.sendFriendRequest(b.uid).getOrThrow()
                    b.social.acceptFriendRequest(a.uid).getOrThrow()
                    verifyRelationship(true)
                    for ((author, other) in sides) author.publish(other.uid, round)
                    if (round == "new") {
                        for ((client, other) in sides) {
                            client.posts.setReposted("${other.uid}-new-public", true).getOrThrow()
                        }
                    }
                    for ((client, other) in sides) {
                        client.refresh()
                        client.expect("friends $round") { view ->
                            view.friends == audiences.map { "${other.uid}-$round-$it" }.toSet() &&
                                "${other.uid}-$round-public" in view.public &&
                                (round != "new" || view.reposts.size == 2)
                        }
                        client.checkProfile(other.uid, round)
                    }
                }

                suspend fun verifyDisconnected(blocked: Boolean) {
                    for ((client, other) in sides) {
                        // Check the continuously collected flows BEFORE requesting a new server snapshot.
                        client.expect("live, blocked=$blocked") {
                            it.friends.isEmpty() && it.reposters.none { id -> id == other.uid } &&
                                (!blocked || it.public.isEmpty() && it.reposts.isEmpty())
                        }
                    }
                    for ((client, other) in sides) {
                        withTimeout(8_000) {
                            client.social.graph.first { graph ->
                                graph.friendCount == 0 && (other.uid in graph.excludedUserIds) == blocked
                            }
                        }
                    }
                    verifyRelationship(false)
                    for ((client, other) in sides) {
                        client.refresh()
                        client.expect("refresh, blocked=$blocked") {
                            it.friends.isEmpty() && it.reposters.none { id -> id == other.uid } &&
                                if (blocked) it.public.isEmpty() && it.reposts.isEmpty()
                                else "${other.uid}-old-public" in it.public
                        }
                        val own = client.fixture.db.collection("posts").whereEqualTo("authorId", client.uid)
                            .get(Source.SERVER).await().documents
                        check(own.isNotEmpty() && own.all { it.get("viewerIds") == listOf(client.uid) }) {
                            "A former friend is still on a post's viewer list"
                        }
                        check(client.fixture.content.openConversation(other.uid).isFailure)
                        check(client.fixture.content.send(pair, "denied").isFailure)
                    }
                    // Both attempted sends must leave the original history untouched.
                    val messages = a.fixture.db.collection("conversations/$pair/messages").get(Source.SERVER).await()
                    val original = messages.documents.single()
                    check(original.getString("body") == "before")
                    check(a.fixture.content.edit(pair, original.id, "denied").isFailure)
                }

                verifyRelationship(false)
                connect("old")
                check(a.fixture.content.openConversation(b.uid).getOrThrow() == pair)
                a.fixture.content.send(pair, "before").getOrThrow()
                a.social.unfriend(b.uid).getOrThrow()
                verifyDisconnected(blocked = false)
                passed("unfriend: both live feeds cleared, public discoverable, sends denied")

                connect("new")
                passed("refriend: previous private photos stayed hidden, new photos and reposts loaded")
                a.social.block(b.uid).getOrThrow()
                b.checkReopenWithCache(a.uid)
                passed("fresh receiver session: cached friend, direct, public and detail photos hidden")
                verifyDisconnected(blocked = true)
                check(a.social.graph.value.statusOf(b.uid) == FriendStatus.BLOCKED)
                check(b.social.graph.value.statusOf(a.uid) == FriendStatus.NONE)
                for ((client, _) in sides) {
                    check(client.fixture.content.observeNotifications().first().getOrThrow().isEmpty())
                    check(client.fixture.content.observeUnreadCount().first() == 0)
                }
                check(b.social.sendFriendRequest(a.uid).isFailure)
                passed("block: no relationship, no peer posts or reposts in either feed, sends denied")

                b.social.block(a.uid).getOrThrow()
                a.social.unblock(b.uid).getOrThrow()
                verifyDisconnected(blocked = true)
                check(a.social.sendFriendRequest(b.uid).isFailure)
                passed("reverse block still effective after first unblock")

                b.social.unblock(a.uid).getOrThrow()
                verifyDisconnected(blocked = false)
                passed("both unblocked: public restored, no friendship, no private photos or sends")
            }
        } finally {
            withContext(NonCancellable) { clients.asReversed().forEach { it.close() } }
        }
    }

    private class Client(private val context: Context, val fixture: SocialEmulatorFixture) {
        val uid = fixture.user.id
        private val job = Job()
        private val scope = CoroutineScope(job + Dispatchers.Default)
        private val room = Room.inMemoryDatabaseBuilder(context, LokapDatabase::class.java).build()
        val dao = room.postDao()
        private val throttles = RefreshThrottles()
        private val worker = Provider<WorkManager> { error("No uploads in this test") }
        private val push = PushTrigger(Lazy { worker.get() })
        private fun repository(session: SocialEmulatorFixture, storage: PostDao = dao) = FirestorePostRepository(
            Lazy { session.db }, storage, session.session, session.graph,
            CloudinaryUploader(RelayClient(Lazy { session.firebaseAuth })), LocalCache(dao, worker, context, throttles), worker,
            ImageProcessor(), throttles, push, ReportedPostStore(context)
        )
        val posts = repository(fixture)

        /** A fresh Firebase session over the same Room rows models reopening the app with stale photos. */
        suspend fun checkReopenWithCache(other: String) {
            val ids = audiences.map { "$other-new-$it" }
            check(dao.getByIds(ids).size == ids.size)
            val fresh = SocialEmulatorFixture.open(context, false)
            try {
                check(fresh.user.id == uid)
                val reopened = repository(fresh)
                suspend fun assertHidden() {
                    check(reopened.friendFeed.first().none { it.author.id == other })
                    check(reopened.publicPosts.first().none { it.author.id == other })
                    check(reopened.observeUserPosts(other).first().isEmpty())
                    ids.forEach { id -> check(reopened.observePost(id).first() == null) }
                }
                assertHidden()
                withTimeout(8_000) { fresh.graph.live.first { it != null && other in it.excluded } }
                assertHidden()
            } finally {
                fresh.close()
            }
        }

        val social = FirestoreSocialRepository(
            Lazy { fixture.db }, fixture.session, fixture.graph, Lazy { posts }, scope, push
        )

        // Keep the collectors alive throughout each transition, as when both users have the app open.
        private val feed = combine(posts.friendFeed, posts.publicPosts, posts.friendReposts) { friends, public, reposts ->
            Feed(
                friends.filter { it.author.id != uid }.map { it.id }.toSet(),
                public.filter { it.author.id != uid }.map { it.id }.toSet(),
                reposts.map { it.id }.toSet(),
                reposts.mapNotNull { it.repostedBy?.id }.toSet(),
                friends.any { it.author.id == uid } && public.any { it.author.id == uid }
            )
        }.stateIn(scope, SharingStarted.Eagerly, null)

        suspend fun refresh() = posts.refreshFeeds(force = true).getOrThrow()

        suspend fun checkProfile(author: String, round: String) {
            val expected = setOf("$author-$round-friends", "$author-$round-public")
            suspend fun verify() {
                val grid = posts.observeUserPosts(author).first().map { it.id }.toSet()
                check(grid.containsAll(expected) && grid.none { it.endsWith("-direct") })
                if (round == "new") check("$author-old-friends" !in grid)
            }
            verify() // Vừa mở hồ sơ từ bảng tin.
            // Bảng tin ghi một ảnh mới sau khi hồ sơ đã nhận kết quả truy vấn của tác giả.
            val photo = checkNotNull(dao.getById("$author-$round-friends"))
            val old = photo.copy(id = "stale")
            val incoming = photo.copy(id = "incoming")
            dao.upsert(old)
            val concurrent = repository(fixture, object : PostDao by dao {
                override suspend fun cacheServerPosts(items: List<PostEntity>) {
                    dao.cacheServerPosts(items)
                    if (items.any { it.id == photo.id }) dao.upsert(incoming)
                }
            })
            concurrent.refreshUserPosts(author).getOrThrow()
            check(dao.getById(old.id) == null)
            check(posts.observeUserPosts(author).first().any { it.id == incoming.id })
            dao.deleteById(incoming.id)
            verify()
            check(posts.friendFeed.first().any { it.id == "$author-$round-direct" })
        }

        suspend fun expect(phase: String, matches: (Feed) -> Boolean) {
            val result = withTimeoutOrNull(10_000) {
                feed.first { it != null && it.ownPostsVisible && matches(it) }
            }
            check(result != null) { "$uid $phase: ${feed.value}" }
        }

        suspend fun publish(recipient: String, round: String) {
            val batch = fixture.db.batch()
            for (audience in audiences) {
                val id = "$uid-$round-$audience"
                batch.set(fixture.db.document("posts/$id"), mapOf(
                    "authorId" to uid, "author" to fixture.user.toAuthorMap(),
                    "imageUrl" to "https://res.cloudinary.com/demo/image/upload/$id.jpg",
                    "imagePublicId" to id, "caption" to id, "audience" to audience,
                    "viewerIds" to listOf(uid, recipient), "recipientId" to recipient.takeIf { audience == "direct" },
                    "locationLevel" to "country", "provinceCode" to null, "provinceName" to null,
                    "wardCode" to null, "wardName" to null, "placeId" to null, "placeName" to null,
                    "landmarkId" to null, "displayLat" to null, "displayLng" to null,
                    "delayDays" to 0, "publicVisibleAt" to if (audience == "public") {
                        // Within the rules' clock tolerance but older than the discover query's two-minute margin.
                        Timestamp(Date(System.currentTimeMillis() - 5 * 60_000))
                    } else null,
                    "takenAt" to Timestamp.now(), "createdAt" to FieldValue.serverTimestamp(),
                    "status" to "active", "reactions" to emptyMap<String, String>(), "reportCount" to 0
                ))
            }
            batch.commit().await()
        }

        suspend fun close() {
            job.cancelAndJoin()
            room.close()
            fixture.close()
        }
    }

    private data class Feed(
        val friends: Set<String>,
        val public: Set<String>,
        val reposts: Set<String>,
        val reposters: Set<String>,
        val ownPostsVisible: Boolean
    )

    private fun passed(detail: String) {
        InstrumentationRegistry.getInstrumentation().sendStatus(0, Bundle().apply {
            putString("stream", "\nFRIENDSHIP_QA_PASS $detail\n")
        })
    }

    private companion object {
        val audiences = listOf("friends", "direct", "public")
    }
}
