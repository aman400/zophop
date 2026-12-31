package dev.zophop.feature.calls.engine

import android.content.Context
import android.graphics.SurfaceTexture
import android.view.TextureView
import android.widget.FrameLayout
import org.webrtc.EglBase
import org.webrtc.EglRenderer
import org.webrtc.GlRectDrawer
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoFrame
import org.webrtc.VideoSink

class CallVideoSurfaceView(
    context: Context,
    eglBaseContext: Any?,
    isOverlay: Boolean,
    mirror: Boolean,
    private val onFirstFrameRendered: () -> Unit = {},
) : FrameLayout(context) {
    private var surfaceRenderer: SurfaceViewRenderer? = null
    private var textureView: TextureView? = null
    private var textureEglRenderer: EglRenderer? = null
    private var textureSink: VideoSink? = null
    private var isInitialized = false
    private var firstFrameDispatched = false

    val sink: Any?
        get() = textureSink ?: surfaceRenderer

    init {
        val eglContext = eglBaseContext as? EglBase.Context
        if (isOverlay) {
            setupTextureOverlay(context, eglContext, mirror)
        } else {
            setupSurfaceRenderer(context, eglContext, mirror)
        }
    }

    private fun setupTextureOverlay(
        context: Context,
        eglContext: EglBase.Context?,
        mirror: Boolean,
    ) {
        val eglRenderer = EglRenderer("ZopHopPipEglRenderer")
        val tv =
            TextureView(context).apply {
                isOpaque = false
            }
        textureView = tv
        textureEglRenderer = eglRenderer
        textureSink =
            VideoSink { frame: VideoFrame ->
                if (!firstFrameDispatched) {
                    firstFrameDispatched = true
                    post { onFirstFrameRendered() }
                }
                eglRenderer.onFrame(frame)
            }
        addView(
            tv,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT),
        )
        if (eglContext != null) {
            runCatching {
                eglRenderer.init(eglContext, EglBase.CONFIG_PLAIN, GlRectDrawer())
                eglRenderer.setMirror(mirror)
                isInitialized = true
            }
        }
        tv.surfaceTextureListener =
            object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(
                    surface: SurfaceTexture,
                    width: Int,
                    height: Int,
                ) {
                    if (isInitialized) {
                        eglRenderer.createEglSurface(surface)
                        if (height > 0) {
                            eglRenderer.setLayoutAspectRatio(width.toFloat() / height.toFloat())
                        }
                    }
                }

                override fun onSurfaceTextureSizeChanged(
                    surface: SurfaceTexture,
                    width: Int,
                    height: Int,
                ) {
                    if (isInitialized && height > 0) {
                        eglRenderer.setLayoutAspectRatio(width.toFloat() / height.toFloat())
                    }
                }

                override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                    if (isInitialized) {
                        val latch = java.util.concurrent.CountDownLatch(1)
                        eglRenderer.releaseEglSurface { latch.countDown() }
                        runCatching { latch.await(150, java.util.concurrent.TimeUnit.MILLISECONDS) }
                    }
                    return true
                }

                override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
            }
    }

    private fun setupSurfaceRenderer(
        context: Context,
        eglContext: EglBase.Context?,
        mirror: Boolean,
    ) {
        val renderer = SurfaceViewRenderer(context)
        surfaceRenderer = renderer
        renderer.setZOrderMediaOverlay(false)
        renderer.setEnableHardwareScaler(true)
        renderer.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
        renderer.setMirror(mirror)
        addView(
            renderer,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT),
        )
        if (eglContext != null) {
            runCatching {
                renderer.init(
                    eglContext,
                    object : RendererCommon.RendererEvents {
                        override fun onFirstFrameRendered() {
                            post { this@CallVideoSurfaceView.onFirstFrameRendered() }
                        }

                        override fun onFrameResolutionChanged(
                            videoWidth: Int,
                            videoHeight: Int,
                            rotation: Int,
                        ) = Unit
                    },
                )
                isInitialized = true
            }
        }
    }

    fun setMirror(mirror: Boolean) {
        if (!isInitialized) return
        runCatching {
            textureEglRenderer?.setMirror(mirror)
            surfaceRenderer?.setMirror(mirror)
        }
    }

    fun setScalingType(fitToScreen: Boolean) {
        if (!isInitialized) return
        val scalingType =
            if (fitToScreen) {
                RendererCommon.ScalingType.SCALE_ASPECT_FIT
            } else {
                RendererCommon.ScalingType.SCALE_ASPECT_FILL
            }
        runCatching {
            surfaceRenderer?.setScalingType(scalingType)
        }
    }

    fun release() {
        if (!isInitialized) return
        isInitialized = false
        runCatching { textureEglRenderer?.release() }
        runCatching { surfaceRenderer?.release() }
        textureEglRenderer = null
        textureSink = null
        surfaceRenderer = null
        textureView = null
    }
}
