package vn.nhom2.lokap

import android.os.Bundle
import android.os.SystemClock
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.sin
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import vn.nhom2.lokap.core.audio.VoicePlayback
import vn.nhom2.lokap.core.designsystem.component.VoicePlayButton
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme

@RunWith(AndroidJUnit4::class)
class VoicePlayQaTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    // Mono PCM, 16 kHz. Quiet synthetic tones (~ -44 dBFS) with 30 ms fade in/out.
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

    @Test fun playback() {
        check(BuildConfig.BUILD_TYPE == "qa" && BuildConfig.FIREBASE_EMULATOR_HOST == "127.0.0.1")
        val inst = InstrumentationRegistry.getInstrumentation()
        fun log(text: String) = inst.sendStatus(0, Bundle().apply {
            putString("stream", "\nHONOR_PLAYER $text\n")
        })
        val dir = File(inst.targetContext.cacheDir, "qa-player-" + System.nanoTime())
        check(dir.mkdir())
        val a = File(dir, "a.wav")
        val b = File(dir, "b.wav")
        val c = File(dir, "retry.wav")
        val stopped = AtomicBoolean(false)
        val scenario = ui.activityRule.scenario
        fun state() = VoicePlayback.state.value
        fun await(label: String, timeout: Long = 5000L, predicate: (VoicePlayback.State) -> Boolean) {
            val end = SystemClock.elapsedRealtime() + timeout
            while (!predicate(state()) && SystemClock.elapsedRealtime() < end) SystemClock.sleep(30)
            assertTrue("$label failed, state=" + state(), predicate(state()))
        }
        fun click(tag: String) = ui.onNodeWithTag(tag).performClick()
        fun playing(file: File) = await("play " + file.name) {
            it.source == file.path && it.playing && !it.loading && it.failedSource == null && it.positionMs >= 120
        }
        fun idle() = await("stopped") { it == VoicePlayback.State() }
        try {
            tone(a, 9000, 330)
            tone(b, 8000, 440)
            scenario.onActivity { host ->
                host.lifecycle.addObserver(LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_STOP) stopped.set(true)
                })
                host.setContent {
                    LokapTheme {
                        LazyColumn(Modifier.fillMaxSize().testTag("list"), contentPadding = PaddingValues(48.dp)) {
                            item { VoicePlayButton(a.path, 9000L, Modifier.testTag("a")) }
                            item { VoicePlayButton(b.path, 8000L, Modifier.testTag("b")) }
                            item { VoicePlayButton(c.path, 1600L, Modifier.testTag("c")) }
                            items(100) { Spacer(Modifier.fillMaxWidth().height(90.dp)) }
                        }
                    }
                }
            }
            ui.onNodeWithTag("a").assertIsDisplayed().assertContentDescriptionEquals("Nghe voice 9 giây")
            ui.onNodeWithText("0:09").assertIsDisplayed()
            SystemClock.sleep(300)
            assertEquals(VoicePlayback.State(), state())
            log("PASS initial duration=0:09 autoplay=false")
            click("a")
            playing(a)
            val start = state().positionMs
            await("progress") { it.source == a.path && it.positionMs >= start + 250 }
            ui.onNodeWithTag("a").assertContentDescriptionEquals("Dừng voice")
            log("PASS MediaPlayer A progress=" + start + "->" + state().positionMs + "ms")
            click("a")
            idle()
            log("PASS toggle stops and resets position to zero (no pause/resume)")
            click("a")
            playing(a)
            click("b")
            playing(b)
            ui.onNodeWithTag("a").assertContentDescriptionEquals("Nghe voice 9 giây")
            ui.onNodeWithTag("b").assertContentDescriptionEquals("Dừng voice")
            log("PASS switch A->B player=B position=" + state().positionMs + "ms A=idle")
            ui.onNodeWithTag("list").performScrollToIndex(75)
            ui.onNodeWithTag("b").assertDoesNotExist()
            idle()
            log("PASS LazyColumn scrolled B off-screen and engine stopped")
            ui.onNodeWithTag("list").performScrollToIndex(0)
            click("c")
            await("missing file") { it.failedSource == c.path && !it.loading && !it.playing }
            ui.onNodeWithText("Thử lại").assertIsDisplayed()
            log("PASS missing local file -> retry label")
            tone(c, 1600, 392)
            click("c")
            playing(c)
            idle()
            log("PASS same source restored, retry plays and finishes automatically")
            click("a")
            playing(a)
            val movedAt = SystemClock.elapsedRealtime()
            scenario.onActivity { host ->
                stopped.set(false)
                assertTrue("App did not move to background", host.moveTaskToBack(true))
            }
            await("ON_STOP") { stopped.get() && it == VoicePlayback.State() }
            log("PASS moveTaskToBack -> ON_STOP and engine idle in " +
                (SystemClock.elapsedRealtime() - movedAt) + "ms")
        } catch (failure: Throwable) {
            log("FAIL " + failure.javaClass.simpleName + " " + failure.message?.take(300) + " state=" + state())
            throw failure
        } finally {
            inst.runOnMainSync { VoicePlayback.stop() }
            a.delete()
            b.delete()
            c.delete()
            dir.delete()
        }
    }
}
