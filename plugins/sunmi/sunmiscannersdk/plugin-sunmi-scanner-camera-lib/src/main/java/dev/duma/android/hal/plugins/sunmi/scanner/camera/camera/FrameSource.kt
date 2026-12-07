package dev.duma.android.hal.plugins.sunmi.scanner.camera.camera

/** A camera streaming grayscale frames, with its light on or off. Frames and callbacks come on one thread of its own. */
internal interface FrameSource {
    interface Listener {
        /** Frames flow. */
        fun onStarted(info: CameraInfo)

        /** One frame of 8-bit luminance, [width]×[height]; the array is reused after the call returns. */
        fun onFrame(luminance: ByteArray, width: Int, height: Int)

        /**
         * The camera could not start or stopped by itself. [code] is `camera_disabled` (Android refuses the camera to
         * an app with no visible window), `permission_denied`, `camera_in_use`, `no_camera` or `camera_error`.
         */
        fun onFailure(code: String, message: String)
    }

    /**
     * The camera used and its frame size; [illumination] is whether its light is (or, from [describe], can be) on.
     * [sensorOrientation] is how far frames are turned from the device's natural orientation (degrees clockwise).
     */
    data class CameraInfo(
        val cameraId: String,
        val facing: String,
        val width: Int,
        val height: Int,
        val illumination: Boolean,
        val sensorOrientation: Int = 0,
    )

    /** The camera [start] would open, without opening it; null if there is none. */
    fun describe(): CameraInfo?

    /** Opens the camera; [Listener.onStarted] or [Listener.onFailure] follows. */
    fun start(illumination: Boolean, listener: Listener)

    /** Closes the camera and turns its light off; no callback follows. */
    fun stop()
}
