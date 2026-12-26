@file:Suppress("DEPRECATION")

package com.fatherman.calendaralarm

import android.content.Context
import android.graphics.SurfaceTexture
import android.hardware.Camera
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.WindowManager
import kotlin.math.abs

/** What the back camera sees. Calls [onCode] for every code it reads, [onFail] once if the camera won't start. */
class ScanView(
    context: Context, private val most: (View) -> Int, private val onCode: (String) -> Unit, private val onFail: () -> Unit
) : TextureView(context), TextureView.SurfaceTextureListener {
    private val main = Handler(Looper.getMainLooper())
    private var picture: SurfaceTexture? = null
    private var worker: Worker? = null
    private var shown = false
    private var ended = false
    /** The phone's light, for scanning in the dark. */
    var lit = false
        set(v) {
            field = v
            worker?.light(v)
        }

    init {
        surfaceTextureListener = this
        contentDescription = "Camera"
        // Clear of the cut corners of its border.
        outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(v: View, o: android.graphics.Outline) = o.setRoundRect(0, 0, v.width, v.height, 28 * resources.displayMetrics.density)
        }
        clipToOutline = true
    }

    /** Upright, three wide and four high, as large as fits. */
    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val wide = MeasureSpec.getSize(widthSpec)
        val high = minOf(wide * 4 / 3, most(this))
        setMeasuredDimension(minOf(wide, high * 3 / 4), high)
    }

    fun end() {
        ended = true
        close()
    }

    private fun open() {
        val on = picture ?: return
        if (ended || !shown || worker != null) return
        val turn = when ((context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.rotation) {
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> 0
        }
        worker = Worker(on, turn, lit)
    }

    private fun close() {
        worker?.stop()
        worker = null
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        shown = visibility == View.VISIBLE
        if (shown) open() else close()
    }

    override fun onDetachedFromWindow() {
        close()
        super.onDetachedFromWindow()
    }

    override fun onSurfaceTextureAvailable(s: SurfaceTexture, width: Int, height: Int) {
        picture = s
        open()
    }

    override fun onSurfaceTextureSizeChanged(s: SurfaceTexture, width: Int, height: Int) {}
    override fun onSurfaceTextureUpdated(s: SurfaceTexture) {}

    override fun onSurfaceTextureDestroyed(s: SurfaceTexture): Boolean {
        close()
        picture = null
        return true
    }

    /** The camera, on a thread of its own from opening to closing. */
    private inner class Worker(private val on: SurfaceTexture, private val turn: Int, private var bright: Boolean) {
        private val thread = HandlerThread("scan").apply { start() }
        private val handler = Handler(thread.looper)
        private var camera: Camera? = null
        @Volatile private var stopped = false

        init {
            handler.post { start(3) }
        }

        private fun start(tries: Int) {
            if (stopped) return
            try {
                val c = Camera.open() ?: throw IllegalStateException("no back camera")
                camera = c
                val info = Camera.CameraInfo()
                Camera.getCameraInfo(0, info)
                val p = c.parameters
                val sizes = p.supportedPreviewSizes
                val size = sizes.filter { abs(it.width * 3 - it.height * 4) < it.width / 20 }.ifEmpty { sizes }
                    .minByOrNull { abs(it.width * it.height - 1280 * 960) }!!
                p.setPreviewSize(size.width, size.height)
                val sharp = p.supportedFocusModes ?: emptyList()
                listOf(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE, Camera.Parameters.FOCUS_MODE_CONTINUOUS_VIDEO)
                    .firstOrNull { it in sharp }?.let { p.focusMode = it }
                c.parameters = p
                c.setDisplayOrientation((info.orientation - turn + 360) % 360)
                c.setPreviewTexture(on)
                c.startPreview()
                if (bright) light(true)
                look(c, size.width, size.height)
            } catch (t: Throwable) {
                release()
                // The blinking flashlight, or another app, may still hold the camera.
                if (tries > 1) handler.postDelayed({ start(tries - 1) }, 700L)
                else if (!stopped) {
                    AlarmLog.add(context, "Camera did not start: " + t.javaClass.simpleName)
                    main.post { if (!stopped) onFail() }
                }
            }
        }

        private fun look(c: Camera, w: Int, h: Int) {
            if (stopped) return
            c.setOneShotPreviewCallback { data, _ ->
                val found = try {
                    Codes.read(data.copyOf(w * h), w, h)
                } catch (_: Throwable) {
                    null
                }
                if (found != null) main.post { if (!stopped && !ended) onCode(found) }
                handler.postDelayed({
                    try {
                        look(c, w, h)
                    } catch (_: Throwable) {
                    }
                }, if (found == null) 40L else 600L)
            }
        }

        fun light(on: Boolean) {
            bright = on
            handler.post {
                try {
                    camera?.let { c -> c.parameters = c.parameters.also { it.flashMode = if (on) Camera.Parameters.FLASH_MODE_TORCH else Camera.Parameters.FLASH_MODE_OFF } }
                } catch (_: Throwable) {
                }
            }
        }

        private fun release() {
            try {
                camera?.setPreviewCallback(null)
                camera?.stopPreview()
            } catch (_: Throwable) {
            }
            try {
                camera?.release()
            } catch (_: Throwable) {
            }
            camera = null
        }

        fun stop() {
            stopped = true
            handler.removeCallbacksAndMessages(null)
            handler.post { release() }
            thread.quitSafely()
        }
    }
}
