package vn.nhom2.lokap

import android.graphics.Bitmap
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.compose.setContent
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Instant
import kotlin.math.PI
import kotlin.math.sin
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import vn.nhom2.lokap.core.audio.VoicePlayback
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.domain.model.*
import vn.nhom2.lokap.feature.feed.FeedScreen
import vn.nhom2.lokap.feature.feed.FeedTab
import vn.nhom2.lokap.feature.feed.FeedUiState
import vn.nhom2.lokap.feature.postdetail.PostDetailScreen
import vn.nhom2.lokap.feature.postdetail.PostDetailUiState

@RunWith(AndroidJUnit4::class)
class VoiceCardQaTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun tone(file: File, ms: Int, hz: Int) {
        val rate = 16000
        val count = rate * ms / 1000
        val wav = ByteBuffer.allocate(44 + count * 2).order(ByteOrder.LITTLE_ENDIAN)
        wav.put("RIFF".toByteArray()).putInt(36 + count * 2).put("WAVEfmt ".toByteArray())
        wav.putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
        wav.put("data".toByteArray()).putInt(count * 2)
        repeat(count) { i ->
            val fade = minOf(i, count - 1 - i, 480) / 480.0
            wav.putShort((200.0 * fade * sin(2.0 * PI * hz * i / rate)).toInt().toShort())
        }
        file.writeBytes(wav.array())
    }

    @Test fun cards() {
        check(BuildConfig.BUILD_TYPE == "qa" && BuildConfig.FIREBASE_EMULATOR_HOST == "127.0.0.1")
        val inst = InstrumentationRegistry.getInstrumentation()
        fun log(text: String) = inst.sendStatus(0, Bundle().apply {
            putString("stream", "\nHONOR_CARD $text\n")
        })
        val dir = File(inst.targetContext.cacheDir, "card-" + System.nanoTime())
        check(dir.mkdir())
        val photo = File(dir, "photo.png")
        val audio = File(dir, "card.wav")
        val now = Instant.now()
        val author = User("qa_a", "qa_a", "QA Alpha", null)
        val reader = User("qa_b", "qa_b", "QA Beta", null)
        val regular = Post(
            id = "regular", author = author, imageUrl = photo.path, caption = "QA voice",
            audience = Audience.FRIENDS,
            location = PostLocation(LocationLevel.COUNTRY, null, null, null, null, null, null, null, null),
            takenAt = now.minusSeconds(80), publicVisibleAt = null,
            reactions = emptyList(), myReaction = null, sendState = PostSendState.SENT,
            audioUrl = audio.path, audioDurationMs = 6000L
        )
        val publicPost = regular.copy(id = "public", audience = Audience.PUBLIC, publicVisibleAt = now.minusSeconds(20))
        val silent = regular.copy(id = "silent", caption = "QA silent", audioUrl = null, audioDurationMs = null)
        val pages = mapOf(
            "detail" to listOf(regular),
            "detail-silent" to listOf(silent),
            "explore" to listOf(publicPost),
            "friends" to listOf(regular),
            "pending" to listOf(regular.copy(id = "pending", author = reader, sendState = PostSendState.PENDING)),
            "reposted" to listOf(publicPost.copy(repostedBy = reader, repostedAt = now)),
            "friends-silent" to listOf(silent),
            "swipe" to listOf(regular, silent)
        )
        val selected = mutableStateOf("detail")
        val failures = mutableListOf<String>()
        val playLabel = "Nghe voice 6 giây"
        fun idle() = assertEquals(VoicePlayback.State(), VoicePlayback.state.value)
        fun noButton() {
            ui.onNodeWithContentDescription("Nghe voice", substring = true).assertDoesNotExist()
            ui.onNodeWithContentDescription("Dừng voice").assertDoesNotExist()
            idle()
        }
        try {
            tone(audio, 6000, 349)
            val image = Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888)
            image.eraseColor(0xff32567a.toInt())
            photo.outputStream().use { check(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            image.recycle()
            ui.activityRule.scenario.onActivity { host ->
                host.setContent {
                    LokapTheme {
                        val name = selected.value
                        val posts = pages.getValue(name)
                        key(name) {
                            if (name.startsWith("detail")) {
                                PostDetailScreen(
                                    state = PostDetailUiState(post = posts.first(), currentUserId = reader.id,
                                        now = now, authorStatus = FriendStatus.FRIENDS),
                                    onAction = {}
                                )
                            } else {
                                val explore = name == "explore"
                                FeedScreen(
                                    state = FeedUiState(
                                        selectedTab = if (explore) FeedTab.EXPLORE else FeedTab.FRIENDS,
                                        currentUserId = reader.id, now = now,
                                        friendPosts = if (explore) emptyList() else posts,
                                        explorePosts = if (explore) posts else emptyList(),
                                        friendStatuses = mapOf(author.id to FriendStatus.FRIENDS)
                                    ), onAction = {}
                                )
                            }
                        }
                    }
                }
            }
            for (name in pages.keys) {
                try {
                    ui.runOnIdle { selected.value = name }
                    ui.waitForIdle()
                    idle()
                    if (name.endsWith("silent")) {
                        ui.onNodeWithText("QA silent").assertIsDisplayed()
                        noButton()
                        log("PASS $name image present, no audio control")
                        continue
                    }
                    if (name == "pending") ui.onNodeWithText("Đang gửi…").assertIsDisplayed()
                    ui.onNodeWithText("0:06").assertIsDisplayed()
                    ui.onNodeWithContentDescription(playLabel).assertIsDisplayed().performTouchInput { click() }
                    val timeout = SystemClock.elapsedRealtime() + 3500
                    while (VoicePlayback.state.value.positionMs < 120 && SystemClock.elapsedRealtime() < timeout) {
                        SystemClock.sleep(30)
                    }
                    val playing = VoicePlayback.state.value
                    assertTrue("not playing: $playing",
                        playing.playing && playing.source == audio.path && playing.positionMs >= 120)
                    ui.onNodeWithContentDescription("Dừng voice").assertIsDisplayed()
                    if (name == "swipe") {
                        ui.onRoot().performTouchInput {
                            swipe(Offset(center.x, center.y * 1.5f), Offset(center.x, center.y * .36f), 300L)
                        }
                        ui.waitForIdle()
                        ui.onNodeWithText("QA silent").assertIsDisplayed()
                        idle()
                        log("PASS real FeedScreen vertical pager -> silent photo, previous audio stopped")
                    } else {
                        ui.onNodeWithContentDescription("Dừng voice").performTouchInput { click() }
                        ui.waitForIdle()
                        idle()
                        log("PASS $name actual tap, MediaPlayer progress=" + playing.positionMs + "ms, stopped")
                    }
                } catch (t: Throwable) {
                    failures.add(name)
                    log("FAIL $name " + t.javaClass.simpleName + " " + t.message?.take(300))
                } finally {
                    inst.runOnMainSync { VoicePlayback.stop() }
                }
            }
            assertTrue("Failed screens: $failures", failures.isEmpty())
        } finally {
            inst.runOnMainSync { VoicePlayback.stop() }
            photo.delete()
            audio.delete()
            dir.delete()
        }
    }
}
