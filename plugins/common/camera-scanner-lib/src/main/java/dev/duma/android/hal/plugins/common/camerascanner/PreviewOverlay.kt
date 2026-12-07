package dev.duma.android.hal.plugins.common.camerascanner

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.util.Log
import android.view.Gravity
import android.view.Surface
import android.view.View
import android.view.WindowManager
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import java.util.concurrent.atomic.AtomicBoolean

/** What the preview needs of the camera: its frame size and how its frames are turned. */
data class PreviewCamera(val width: Int, val height: Int, val sensorOrientation: Int, val front: Boolean)

/**
 * The live preview: a small overlay window in the top right corner, below the status bar, showing the camera's frames
 * (grayscale, as the decoder sees them) and the last code read; touching it calls [onTap]. An overlay rather than an
 * activity: it takes no focus, touches outside it reach the app below, and that app is not paused. It needs the
 * "display over other apps" permission ([canShow]). The frame slides in from and out to the right.
 */
internal class PreviewOverlay(context: Context) {
    private val context = context.applicationContext
    private val windowManager = context.getSystemService(WindowManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var root: FrameLayout? = null
    private var card: View? = null
    private var image: ImageView? = null
    private var label: TextView? = null
    private var bitmap: Bitmap? = null
    private var pixels = IntArray(0)
    private val drawing = AtomicBoolean(false)
    /** Turn of the frames for the screen (degrees clockwise), and whether to mirror them. */
    @Volatile private var turn = 0
    @Volatile private var mirror = false
    @Volatile var isShown = false
        private set
    @Volatile var onTap: (() -> Unit)? = null
    private val hideLabel = Runnable { label?.visibility = View.GONE }

    fun canShow(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)

    /** Shows the window; false without the overlay permission or if Android refused the window. */
    fun show(camera: PreviewCamera): Boolean {
        if (!canShow()) return false
        isShown = true
        main.post { if (isShown && root == null && !add(camera)) isShown = false }
        return true
    }

    fun hide() {
        isShown = false
        main.post {
            val view = root ?: return@post
            val frame = card
            root = null
            card = null
            image = null
            label = null
            if (frame == null) {
                remove(view)
            } else {
                frame.animate().cancel()
                frame.animate().translationX(frame.width.toFloat() + margin()).setDuration(SLIDE_MS)
                    .setInterpolator(AccelerateInterpolator()).withEndAction { remove(view) }.start()
            }
        }
    }

    private fun remove(view: View) {
        runCatching { windowManager.removeView(view) }
    }

    private fun margin() = (12 * context.resources.displayMetrics.density).toInt()

    @SuppressLint("DiscouragedApi", "InternalInsetResource")
    private fun statusBarHeight(): Int {
        val id = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) context.resources.getDimensionPixelSize(id) else 0
    }

    private fun add(camera: PreviewCamera): Boolean {
        @Suppress("DEPRECATION")
        val rotation = when (windowManager.defaultDisplay.rotation) {
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> 0
        }
        // As the camera documentation turns a preview; the front camera's image is also mirrored, like a mirror.
        turn = if (camera.front) (camera.sensorOrientation + rotation) % 360 else (camera.sensorOrientation - rotation + 360) % 360
        mirror = camera.front
        val sideways = turn % 180 != 0
        val frameWidth = if (sideways) camera.height else camera.width
        val frameHeight = if (sideways) camera.width else camera.height
        val metrics = context.resources.displayMetrics
        val density = metrics.density
        // The longer side of the window is 45% of the screen's shorter side.
        val longest = (minOf(metrics.widthPixels, metrics.heightPixels) * 0.45f).toInt()
        val (width, height) = if (frameWidth >= frameHeight) {
            longest to longest * frameHeight / maxOf(frameWidth, 1)
        } else {
            longest * frameWidth / maxOf(frameHeight, 1) to longest
        }
        val margin = margin()
        @Suppress("DEPRECATION")
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE
        val params = WindowManager.LayoutParams(
            width, height, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.END or Gravity.TOP
            x = margin
            y = statusBarHeight() + margin
            windowAnimations = 0
        }
        val frame = FrameLayout(context).apply {
            background = GradientDrawable().apply {
                setColor(Color.BLACK)
                cornerRadius = 8 * density
                setStroke((2 * density).toInt(), Color.argb(200, 255, 255, 255))
            }
            clipToOutline = true
            setOnClickListener { onTap?.invoke() }
        }
        val picture = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_XY }
        frame.addView(picture, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        val text = TextView(context).apply {
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.argb(170, 0, 120, 0))
            textSize = 13f
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            val pad = (6 * density).toInt()
            setPadding(pad, pad / 2, pad, pad / 2)
            visibility = View.GONE
        }
        frame.addView(text, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        // The frame slides inside a window that keeps still; the window's edge clips it.
        val holder = FrameLayout(context)
        holder.addView(frame, FrameLayout.LayoutParams(width, height))
        return try {
            windowManager.addView(holder, params)
            root = holder
            card = frame
            image = picture
            label = text
            frame.translationX = width.toFloat()
            frame.animate().translationX(0f).setDuration(SLIDE_MS).setInterpolator(DecelerateInterpolator()).start()
            true
        } catch (e: RuntimeException) {
            Log.w(TAG, "The preview window was refused", e)
            false
        }
    }

    /** Draws one frame, scaled down, turned for the screen; frames that come while one is drawn are dropped. Any thread. */
    fun frame(luminance: ByteArray, width: Int, height: Int) {
        if (!isShown || image == null || !drawing.compareAndSet(false, true)) return
        val step = maxOf(1, width / PREVIEW_WIDTH)
        val scaledWidth = width / step
        val scaledHeight = height / step
        val sideways = turn % 180 != 0
        val outWidth = if (sideways) scaledHeight else scaledWidth
        val outHeight = if (sideways) scaledWidth else scaledHeight
        if (pixels.size != outWidth * outHeight) pixels = IntArray(outWidth * outHeight)
        val angle = turn
        val flip = mirror
        for (y in 0 until scaledHeight) {
            val row = y * step * width
            for (x in 0 until scaledWidth) {
                val gray = luminance[row + x * step].toInt() and 0xFF
                var outX: Int
                val outY: Int
                when (angle) {
                    90 -> { outX = scaledHeight - 1 - y; outY = x }
                    180 -> { outX = scaledWidth - 1 - x; outY = scaledHeight - 1 - y }
                    270 -> { outX = y; outY = scaledWidth - 1 - x }
                    else -> { outX = x; outY = y }
                }
                if (flip) outX = outWidth - 1 - outX
                pixels[outY * outWidth + outX] = (0xFF shl 24) or (gray shl 16) or (gray shl 8) or gray
            }
        }
        main.post {
            try {
                val view = image ?: return@post
                val target = bitmap?.takeIf { it.width == outWidth && it.height == outHeight }
                    ?: Bitmap.createBitmap(outWidth, outHeight, Bitmap.Config.ARGB_8888).also { bitmap = it }
                target.setPixels(pixels, 0, outWidth, 0, 0, outWidth, outHeight)
                view.setImageBitmap(target)
                view.invalidate()
            } finally {
                drawing.set(false)
            }
        }
    }

    /** Shows a code read for a moment. */
    fun code(text: String) {
        if (!isShown) return
        main.post {
            val view = label ?: return@post
            view.text = text
            view.visibility = View.VISIBLE
            view.removeCallbacks(hideLabel)
            view.postDelayed(hideLabel, LABEL_MS)
        }
    }

    private companion object {
        const val TAG = "CameraScanner"
        /** Frames are scaled down to about this width. */
        const val PREVIEW_WIDTH = 640
        const val LABEL_MS = 2_000L
        const val SLIDE_MS = 200L
    }
}
