package dev.duma.android.hal.plugins.sunmi.scanner.camera

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.Surface
import android.view.View
import android.view.WindowManager
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The window that lets HAL use the camera: Android gives the camera only to an app with a visible window, and the CAMERA
 * permission is asked from an activity. Kept open for the scan session; the app below it is paused while it is open.
 *
 * Without [Preview] it is a 1×1 transparent window that takes no touches and no focus. With it, it is a small window in
 * the top corner showing the camera's frames (grayscale, as the decoder sees them) and the last code read; touching it
 * ends the session ([onTap]). It never takes focus, and touches outside it go to the app below.
 */
class CameraScanActivity : Activity() {
    private var image: ImageView? = null
    private var label: TextView? = null
    private var preview: Preview? = null
    /** Turn of the frames for the screen as it is now (degrees clockwise), and whether to mirror them. */
    @Volatile private var turn = 0
    @Volatile private var mirror = false
    private var bitmap: Bitmap? = null
    private var pixels = IntArray(0)
    private val drawing = AtomicBoolean(false)
    private val hideLabel = Runnable { label?.visibility = View.GONE }
    /** The preview's frame, slid in from and out to the right edge of the screen. */
    private var card: View? = null
    /** [dismiss] was called: the window is on its way out. */
    @Volatile private var closing = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // No system animation: the preview slides in and out by itself (slideIn, dismiss), the invisible window has none.
        window.setWindowAnimations(0)
        if (Build.VERSION.SDK_INT >= 34) {
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0)
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        }
        val shown = intent.getParcelablePreview()
        preview = shown
        window.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL)
        if (shown == null) {
            window.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
            window.setGravity(Gravity.START or Gravity.TOP)
            window.setLayout(1, 1)
        } else {
            showPreview(shown)
        }
        current = this
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            // The permission dialog needs focus and touches.
            window.clearFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
            requestPermissions(arrayOf(Manifest.permission.CAMERA), REQUEST_CAMERA)
        }
    }

    private fun showPreview(shown: Preview) {
        @Suppress("DEPRECATION")
        val rotation = when (windowManager.defaultDisplay.rotation) {
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> 0
        }
        // As the camera documentation turns a preview: the front camera's image is also mirrored, like a mirror.
        turn = if (shown.front) (shown.sensorOrientation + rotation) % 360 else (shown.sensorOrientation - rotation + 360) % 360
        mirror = shown.front
        val sideways = turn % 180 != 0
        val frameWidth = if (sideways) shown.height else shown.width
        val frameHeight = if (sideways) shown.width else shown.height
        val metrics = resources.displayMetrics
        val density = metrics.density
        // The longer side of the window is 45% of the screen's shorter side.
        val longest = (minOf(metrics.widthPixels, metrics.heightPixels) * 0.45f).toInt()
        val (width, height) = if (frameWidth >= frameHeight) {
            longest to longest * frameHeight / maxOf(frameWidth, 1)
        } else {
            longest * frameWidth / maxOf(frameHeight, 1) to longest
        }
        val margin = (12 * density).toInt()
        // The window reaches the right edge of the screen and the frame keeps the margin inside it, so the frame slides
        // in from and out behind the edge.
        window.setGravity(Gravity.END or Gravity.TOP)
        window.setLayout(width + margin, height)
        window.attributes = window.attributes.apply {
            x = 0
            // Below the status bar: the window is placed from the top of the screen.
            y = statusBarHeight() + margin
        }
        window.setBackgroundDrawable(null)
        val root = FrameLayout(this)
        val content = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                setColor(Color.BLACK)
                cornerRadius = 8 * density
                setStroke((2 * density).toInt(), Color.argb(200, 255, 255, 255))
            }
            clipToOutline = true
            setOnClickListener { onTap?.invoke() }
        }
        image = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_XY }
        content.addView(image, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        label = TextView(this).apply {
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.argb(170, 0, 120, 0))
            textSize = 13f
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            val pad = (6 * density).toInt()
            setPadding(pad, pad / 2, pad, pad / 2)
            visibility = View.GONE
        }
        content.addView(label, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        root.addView(content, FrameLayout.LayoutParams(width, height, Gravity.START or Gravity.TOP))
        setContentView(root)
        card = content
        content.translationX = (width + margin).toFloat()
        content.animate().translationX(0f).setDuration(SLIDE_MS).setInterpolator(DecelerateInterpolator()).start()
        // The window may sit over the status bar: its inset would push the image down and leave a black strip.
        @Suppress("DEPRECATION")
        window.decorView.setOnApplyWindowInsetsListener { _, insets -> insets.consumeSystemWindowInsets() }
    }

    @SuppressLint("DiscouragedApi", "InternalInsetResource")
    private fun statusBarHeight(): Int {
        val id = resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) resources.getDimensionPixelSize(id) else 0
    }

    /** Closes the window: the preview slides out to the right edge first. */
    private fun dismiss() = runOnUiThread {
        if (closing || isFinishing) return@runOnUiThread
        closing = true
        val view = card
        if (view == null) {
            finish()
        } else {
            view.animate().cancel()
            view.animate().translationX(window.decorView.width.toFloat()).setDuration(SLIDE_MS)
                .setInterpolator(AccelerateInterpolator()).withEndAction { finish() }.start()
        }
    }

    override fun finish() {
        super.finish()
        @Suppress("DEPRECATION")
        if (Build.VERSION.SDK_INT < 34) overridePendingTransition(0, 0)
    }

    /** Draws one frame, scaled down, turned for the screen; frames that come while one is drawn are dropped. */
    private fun draw(luminance: ByteArray, width: Int, height: Int) {
        if (image == null || !drawing.compareAndSet(false, true)) return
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
        runOnUiThread {
            try {
                val target = bitmap?.takeIf { it.width == outWidth && it.height == outHeight }
                    ?: Bitmap.createBitmap(outWidth, outHeight, Bitmap.Config.ARGB_8888).also { bitmap = it }
                target.setPixels(pixels, 0, outWidth, 0, 0, outWidth, outHeight)
                image?.setImageBitmap(target)
                image?.invalidate()
            } finally {
                drawing.set(false)
            }
        }
    }

    private fun showCode(text: String) = runOnUiThread {
        val view = label ?: return@runOnUiThread
        view.text = text
        view.visibility = View.VISIBLE
        view.removeCallbacks(hideLabel)
        view.postDelayed(hideLabel, LABEL_MS)
    }

    override fun onResume() {
        super.onResume()
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) ready?.complete(true)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQUEST_CAMERA) return
        val granted = grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED
        window.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
        if (preview == null) window.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
        ready?.complete(granted)
        if (!granted) finish()
    }

    override fun onDestroy() {
        if (current === this) current = null
        ready?.complete(false)
        super.onDestroy()
    }

    /** What the preview needs of the camera: its frame size and how its frames are turned. */
    data class Preview(val width: Int, val height: Int, val sensorOrientation: Int, val front: Boolean)

    internal companion object {
        private const val REQUEST_CAMERA = 1
        /** Frames are scaled down to about this width for the preview. */
        private const val PREVIEW_WIDTH = 640
        private const val LABEL_MS = 2_000L
        private const val SLIDE_MS = 200L
        private const val EXTRA_PREVIEW = "preview"
        @Volatile private var current: CameraScanActivity? = null
        @Volatile private var ready: CompletableDeferred<Boolean>? = null

        /** Called on the main thread when the preview window is touched. */
        @Volatile var onTap: (() -> Unit)? = null

        /**
         * Opens the window ([preview] null: invisible) and waits until it is shown with the CAMERA permission granted;
         * false if it was refused, Android did not show the window in time, or it closed.
         */
        suspend fun show(context: Context, timeoutMs: Long, preview: Preview? = null): Boolean {
            current?.let {
                if (!it.isFinishing && !it.closing && it.preview == preview && it.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                    return true
                }
                // A window of the other kind, or one on its way out: close it now, a new one is opened.
                it.runOnUiThread { it.finish() }
            }
            val waiting = CompletableDeferred<Boolean>()
            ready = waiting
            val intent = Intent(context, CameraScanActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            if (preview != null) {
                intent.putExtra(EXTRA_PREVIEW, intArrayOf(preview.width, preview.height, preview.sensorOrientation, if (preview.front) 1 else 0))
            }
            context.startActivity(intent)
            return withTimeoutOrNull(timeoutMs) { waiting.await() } ?: false
        }

        /** Closes the window, if open. */
        fun hide() {
            ready = null
            current?.dismiss()
        }

        val isShown: Boolean get() = current?.let { !it.isFinishing && !it.closing } == true

        /** Shows a frame in the preview window, if one is open; call from the camera thread. */
        fun frame(luminance: ByteArray, width: Int, height: Int) {
            current?.takeIf { it.preview != null && !it.isFinishing && !it.closing }?.draw(luminance, width, height)
        }

        /** Shows a code read in the preview window for a moment, if one is open. */
        fun code(text: String) {
            current?.takeIf { it.preview != null && !it.isFinishing }?.showCode(text)
        }

        private fun Intent.getParcelablePreview(): Preview? = getIntArrayExtra(EXTRA_PREVIEW)
            ?.takeIf { it.size == 4 }
            ?.let { Preview(it[0], it[1], it[2], it[3] == 1) }
    }
}
