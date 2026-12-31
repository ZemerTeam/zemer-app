package com.jtech.zemer.playback

import android.media.session.MediaController
import android.media.session.MediaController.PlaybackInfo
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.fcast.sender_sdk.DeviceConnectionState
import org.fcast.sender_sdk.IpAddr
import org.fcast.sender_sdk.PlaybackState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * Real volume key presses on the home screen, through Android's own routing and a real media session. Only the
 * receiver is missing: its connection and level are set by hand, and the level Zemer would send it is read back.
 */
class CastVolumeSessionTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val scope = CoroutineScope(Dispatchers.Main)
    private val handler = FCastDiscoveryHandler()
    private lateinit var player: CastAwarePlayer
    private lateinit var session: MediaSession
    private lateinit var system: MediaController

    @Before
    fun setUp() {
        instrumentation.runOnMainSync {
            player = CastAwarePlayer(ExoPlayer.Builder(instrumentation.targetContext).build(), handler, scope)
            session = MediaSession.Builder(instrumentation.targetContext, player).setId("cast-volume").build()
            system = MediaController(instrumentation.targetContext, session.platformToken)
        }
        press("KEYCODE_HOME")
    }

    @After
    fun tearDown() {
        instrumentation.runOnMainSync {
            scope.cancel()
            session.release()
            player.release()
        }
    }

    private fun press(key: String) {
        val output = instrumentation.uiAutomation.executeShellCommand("input keyevent $key")
        android.os.ParcelFileDescriptor.AutoCloseInputStream(output).use { it.readBytes() }
        Thread.sleep(700)
    }

    private fun cast(volume: Double) {
        val address = IpAddr.V4(10u, 0u, 0u, 2u)
        handler.remoteConnectionState.value = DeviceConnectionState.Connected(address, address)
        handler.remotePlaybackState.value = PlaybackState.PLAYING
        handler.volumeTracker.onReceiverReport(volume)
        Thread.sleep(700)
    }

    private fun receiverSteps() = CastPlayback.volumeToSteps(handler.remoteVolume.value)

    @Test
    fun keysOnTheHomeScreenMoveTheReceiverWhileCasting() {
        assertEquals(PlaybackInfo.PLAYBACK_TYPE_LOCAL, system.playbackInfo?.playbackType)

        cast(volume = 0.4)
        assertEquals(PlaybackInfo.PLAYBACK_TYPE_REMOTE, system.playbackInfo?.playbackType)
        assertEquals(CastPlayback.VOLUME_STEPS, system.playbackInfo?.maxVolume)
        press("KEYCODE_VOLUME_UP")
        press("KEYCODE_VOLUME_UP")
        assertEquals(8, receiverSteps())
        press("KEYCODE_VOLUME_DOWN")
        assertEquals(7, receiverSteps())
        assertEquals("the level Android shows", 7, system.playbackInfo?.currentVolume)

        // The TV's own remote moves it: Android shows the new level and steps from there.
        handler.volumeTracker.onReceiverReport(0.2)
        Thread.sleep(700)
        assertEquals(3, system.playbackInfo?.currentVolume)
        system.setVolumeTo(12, 0)
        Thread.sleep(700)
        assertEquals(12, receiverSteps())
    }

    @Test
    fun theyStayOnThePhoneForAVideoOnThePhoneAndAfterCasting() {
        cast(volume = 0.4)
        handler.videoPlaybackActive.value = true
        Thread.sleep(700)
        assertEquals(PlaybackInfo.PLAYBACK_TYPE_LOCAL, system.playbackInfo?.playbackType)
        press("KEYCODE_VOLUME_UP")
        assertEquals(6, receiverSteps())

        handler.videoPlaybackActive.value = false
        Thread.sleep(700)
        assertEquals(PlaybackInfo.PLAYBACK_TYPE_REMOTE, system.playbackInfo?.playbackType)

        handler.remoteConnectionState.value = DeviceConnectionState.Disconnected
        Thread.sleep(700)
        assertEquals(PlaybackInfo.PLAYBACK_TYPE_LOCAL, system.playbackInfo?.playbackType)
        press("KEYCODE_VOLUME_UP")
        assertEquals(6, receiverSteps())
    }

    @Test
    fun anotherPlayerOnThePhoneTakesTheKeysWhileItPlays() {
        cast(volume = 0.4)
        val other = android.media.session.MediaSession(instrumentation.targetContext, "other")
        fun state(state: Int) = android.media.session.PlaybackState.Builder().setState(state, 0, 1f).build()
        other.isActive = true
        other.setPlaybackState(state(android.media.session.PlaybackState.STATE_PLAYING))
        Thread.sleep(700)
        press("KEYCODE_VOLUME_UP")
        assertEquals(6, receiverSteps())

        other.setPlaybackState(state(android.media.session.PlaybackState.STATE_STOPPED))
        other.release()
        Thread.sleep(700)
        press("KEYCODE_VOLUME_UP")
        assertEquals(7, receiverSteps())
    }

    @Test
    fun aReceiverThatNeverGaveItsLevelIsNotStepped() {
        val address = IpAddr.V4(10u, 0u, 0u, 2u)
        handler.remoteConnectionState.value = DeviceConnectionState.Connected(address, address)
        handler.remotePlaybackState.value = PlaybackState.PLAYING
        Thread.sleep(700)
        press("KEYCODE_VOLUME_DOWN")
        assertEquals(CastPlayback.VOLUME_STEPS, receiverSteps())
    }
}
