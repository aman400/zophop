package dev.zophop.ui.chats

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatAudioEngineTest {
    @Test
    fun normalizeAmplitude_handlesZeroPeakAndClampsRange() {
        assertEquals(8, ChatAudioRecorder.normalizeAmplitude(0))
        assertEquals(8, ChatAudioRecorder.normalizeAmplitude(-100))
        assertEquals(100, ChatAudioRecorder.normalizeAmplitude(32_767))
        assertEquals(100, ChatAudioRecorder.normalizeAmplitude(99_999))

        val mid = ChatAudioRecorder.normalizeAmplitude(8_192)
        assertTrue("Expected mid amplitude ($mid) between 15 and 95", mid in 15..95)
    }

    @Test
    fun downsampleWaveform_handlesEmptyShortExactAndLongInputs() {
        val empty = ChatAudioRecorder.downsampleWaveform(emptyList(), targetCount = 16)
        assertEquals(16, empty.size)
        assertTrue(empty.all { it == 18 })

        val short = ChatAudioRecorder.downsampleWaveform(listOf(4, 45, 120), targetCount = 10)
        assertEquals(10, short.size)
        assertTrue(short.all { it in 8..100 })

        val exact = List(12) { 20 + it }
        assertEquals(exact, ChatAudioRecorder.downsampleWaveform(exact, targetCount = 12))

        val longSamples =
            List(100) { idx ->
                if (idx == 55) 98 else 14
            }
        val downsampled = ChatAudioRecorder.downsampleWaveform(longSamples, targetCount = 10)
        assertEquals(10, downsampled.size)
        assertTrue("Peak-preserving downsample should retain 98", downsampled.contains(98))
    }

    @Test
    fun formatSpeedLabel_formats1x15x2xThresholds() {
        assertEquals("1x", ChatAudioPlayerController.formatSpeedLabel(1.0f))
        assertEquals("1.5x", ChatAudioPlayerController.formatSpeedLabel(1.5f))
        assertEquals("2x", ChatAudioPlayerController.formatSpeedLabel(2.0f))
    }

    @Test
    fun formatPlaybackClock_formatsMinutesAndSeconds() {
        assertEquals("0:00", ChatAudioPlayerController.formatPlaybackClock(-500L))
        assertEquals("0:00", ChatAudioPlayerController.formatPlaybackClock(0L))
        assertEquals("0:05", ChatAudioPlayerController.formatPlaybackClock(5_400L))
        assertEquals("1:05", ChatAudioPlayerController.formatPlaybackClock(65_000L))
        assertEquals("10:00", ChatAudioPlayerController.formatPlaybackClock(600_000L))
    }
}
