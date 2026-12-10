package dev.zophop.feature.calls.engine

import android.content.Context
import android.graphics.Outline
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import org.webrtc.EglBase
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer

class CallVideoSurfaceView(
    context: Context,
    eglBaseContext: Any?,
    isOverlay: Boolean,
    mirror: Boolean,
    private val onFirstFrameRendered: () -> Unit = {},
) : FrameLayout(context) {
    private val renderer = SurfaceViewRenderer(context)
    private var isInitialized = false

    val sink: Any
        get() = renderer

    init {
        if (isOverlay) {
            val cornerRadiusPx = PIP_CORNER_RADIUS_DP * resources.displayMetrics.density
            val roundedOutline =
                object : ViewOutlineProvider() {
                    override fun getOutline(
                        view: View,
                        outline: Outline,
                    ) {
                        outline.setRoundRect(0, 0, view.width, view.height, cornerRadiusPx)
                    }
                }
            outlineProvider = roundedOutline
            clipToOutline = true
            renderer.outlineProvider = roundedOutline
            renderer.clipToOutline = true
        }
        renderer.setZOrderMediaOverlay(isOverlay)
        renderer.setEnableHardwareScaler(true)
        renderer.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
        renderer.setMirror(mirror)
        addView(
            renderer,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT),
        )
        val eglContext = eglBaseContext as? EglBase.Context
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
        if (isInitialized) {
            runCatching { renderer.setMirror(mirror) }
        }
    }

    fun release() {
        if (isInitialized) {
            isInitialized = false
            runCatching { renderer.release() }
        }
    }

    companion object {
        private const val PIP_CORNER_RADIUS_DP = 16f
    }
}
