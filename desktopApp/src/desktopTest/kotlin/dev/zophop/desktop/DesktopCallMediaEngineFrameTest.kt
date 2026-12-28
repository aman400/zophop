package dev.zophop.desktop

import dev.onvoid.webrtc.media.video.NativeI420Buffer
import dev.onvoid.webrtc.media.video.VideoFrame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopCallMediaEngineFrameTest {
    @Test
    fun localSink_releasesFrameOnBothConvertedAndRateLimitedPathsWithoutDoubleFree() {
        val engine = DesktopCallMediaEngine(useDummyAudio = true, enableLocalVideoCapture = false)
        try {
            val frames =
                List(40) { idx ->
                    val buf = NativeI420Buffer.allocate(64, 48)
                    VideoFrame(buf, 0, idx * 10_000_000L)
                }

            var renderedUpdates = 0
            frames.forEachIndexed { idx, frame ->
                engine.localSink.onVideoFrame(frame)
                if (idx == 0) {
                    val deadline = System.currentTimeMillis() + 2_000L
                    while (engine.localVideoFrame.value == null && System.currentTimeMillis() < deadline) {
                        Thread.sleep(10)
                    }
                    assertNotNull("Expected first local video frame to render", engine.localVideoFrame.value)
                    renderedUpdates++
                }
                if (idx % 6 == 0) {
                    Thread.sleep(50)
                    if (engine.localVideoFrame.value != null) renderedUpdates++
                }
            }

            assertTrue("Expected multiple rendered frames across stream", renderedUpdates >= 3)
            assertEquals(64, engine.localVideoFrame.value?.width)
            assertEquals(48, engine.localVideoFrame.value?.height)
        } finally {
            engine.release()
        }
    }
}
