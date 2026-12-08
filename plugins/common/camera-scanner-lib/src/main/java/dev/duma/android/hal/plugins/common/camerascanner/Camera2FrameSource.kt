package dev.duma.android.hal.plugins.common.camerascanner

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.util.Size

/**
 * Camera2 with an [ImageReader] only, no preview: the camera's Y plane is all the decoder needs. On the D3 Mini the
 * scanner is camera 0 (facing the customer, fixed focus) and its flash is the scan light. The T2 Mini's camera (USB,
 * HAL1) has no flash; its scan light is an LED only Sunmi-signed apps may write (see sunmi.scanner.legacycamera). Frames come at
 * 1280×720, the size Sunmi recommends for the decoder, or the largest supported size below it.
 */
class Camera2FrameSource(context: Context) : FrameSource {
    private val context = context.applicationContext
    private val manager = context.getSystemService(CameraManager::class.java)
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var camera: CameraDevice? = null
    private var reader: ImageReader? = null
    private var session: CameraCaptureSession? = null
    private var luminance = ByteArray(0)
    /** Bumped by [stop]: callbacks of an older start are ignored. */
    @Volatile private var generation = 0

    override fun describe(): FrameSource.CameraInfo? = try {
        chooseCamera()?.let { id ->
            val characteristics = manager.getCameraCharacteristics(id)
            val size = chooseSize(characteristics)
            FrameSource.CameraInfo(id, facing(characteristics), size?.width ?: 0, size?.height ?: 0,
                characteristics.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true, sensorOrientation(characteristics))
        }
    } catch (e: Exception) {
        null
    }

    @Synchronized
    override fun start(illumination: Boolean, listener: FrameSource.Listener) {
        stopLocked()
        val epoch = ++generation
        val worker = HandlerThread("camera-scanner").also { it.start() }
        thread = worker
        val handler = Handler(worker.looper).also { this.handler = it }
        handler.post { open(epoch, illumination, listener) }
    }

    @Synchronized
    override fun stop() = stopLocked()

    private fun stopLocked() {
        generation++
        val worker = thread ?: return
        val toClose = listOf(session, camera, reader)
        session = null
        camera = null
        reader = null
        thread = null
        handler = null
        // Closed on the camera thread, after any frame it is handling: the decoder is not reentrant.
        Handler(worker.looper).post {
            for (closeable in toClose) runCatching { (closeable as AutoCloseable?)?.close() }
            worker.quitSafely()
        }
    }

    @SuppressLint("MissingPermission")
    private fun open(epoch: Int, illumination: Boolean, listener: FrameSource.Listener) {
        fun fail(code: String, message: String) {
            if (generation == epoch) listener.onFailure(code, message)
        }
        if (context.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            return fail("permission_denied", "HAL may not use the camera (permission CAMERA)")
        }
        try {
            val id = chooseCamera() ?: return fail("no_camera", "The device has no camera")
            val characteristics = manager.getCameraCharacteristics(id)
            val size = chooseSize(characteristics) ?: return fail("camera_error", "The camera has no YUV output")
            val light = illumination && characteristics.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            val info = FrameSource.CameraInfo(id, facing(characteristics), size.width, size.height, light, sensorOrientation(characteristics))
            val imageReader = ImageReader.newInstance(size.width, size.height, ImageFormat.YUV_420_888, 3)
            synchronized(this) {
                if (generation != epoch) return imageReader.close()
                reader = imageReader
            }
            imageReader.setOnImageAvailableListener({ onImage(it, epoch, listener) }, handler)
            manager.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(device: CameraDevice) {
                    synchronized(this@Camera2FrameSource) {
                        if (generation != epoch) return device.close()
                        camera = device
                    }
                    configure(epoch, device, imageReader, characteristics, light, info, listener)
                }

                override fun onDisconnected(device: CameraDevice) {
                    device.close()
                    fail("camera_in_use", "Another app took the camera")
                }

                override fun onError(device: CameraDevice, error: Int) {
                    device.close()
                    when (error) {
                        ERROR_CAMERA_DISABLED -> fail("camera_disabled", "Android refused the camera (no visible window or a policy)")
                        ERROR_CAMERA_IN_USE, ERROR_MAX_CAMERAS_IN_USE -> fail("camera_in_use", "The camera is used by another app")
                        else -> fail("camera_error", "The camera failed (error $error)")
                    }
                }
            }, handler)
        } catch (e: CameraAccessException) {
            when (e.reason) {
                CameraAccessException.CAMERA_DISABLED -> fail("camera_disabled", "Android refused the camera (no visible window or a policy)")
                CameraAccessException.CAMERA_IN_USE, CameraAccessException.MAX_CAMERAS_IN_USE -> fail("camera_in_use", "The camera is used by another app")
                else -> fail("camera_error", e.message ?: "The camera failed")
            }
        } catch (e: SecurityException) {
            fail("permission_denied", e.message ?: "HAL may not use the camera")
        } catch (e: RuntimeException) {
            fail("camera_error", e.message ?: "The camera failed")
        }
    }

    private fun configure(
        epoch: Int,
        device: CameraDevice,
        imageReader: ImageReader,
        characteristics: CameraCharacteristics,
        light: Boolean,
        info: FrameSource.CameraInfo,
        listener: FrameSource.Listener,
    ) {
        try {
            @Suppress("DEPRECATION")
            device.createCaptureSession(listOf(imageReader.surface), object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(captureSession: CameraCaptureSession) {
                    synchronized(this@Camera2FrameSource) {
                        if (generation != epoch) return captureSession.close()
                        session = captureSession
                    }
                    try {
                        val request = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                            addTarget(imageReader.surface)
                            set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
                            set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                            val afModes = characteristics.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES) ?: intArrayOf()
                            if (CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE in afModes) {
                                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                            }
                            set(CaptureRequest.FLASH_MODE, if (light) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF)
                        }.build()
                        captureSession.setRepeatingRequest(request, null, handler)
                        if (generation == epoch) listener.onStarted(info)
                    } catch (e: Exception) {
                        if (generation == epoch) listener.onFailure("camera_error", e.message ?: "The camera did not start")
                    }
                }

                override fun onConfigureFailed(captureSession: CameraCaptureSession) {
                    if (generation == epoch) listener.onFailure("camera_error", "The camera refused the capture session")
                }
            }, handler)
        } catch (e: Exception) {
            if (generation == epoch) listener.onFailure("camera_error", e.message ?: "The camera did not start")
        }
    }

    private fun onImage(imageReader: ImageReader, epoch: Int, listener: FrameSource.Listener) {
        val image = runCatching { imageReader.acquireLatestImage() }.getOrNull() ?: return
        val width = image.width
        val height = image.height
        try {
            if (generation != epoch) return
            val plane = image.planes[0]
            val buffer = plane.buffer
            val stride = plane.rowStride
            if (luminance.size != width * height) luminance = ByteArray(width * height)
            if (stride == width && plane.pixelStride == 1) {
                buffer.get(luminance, 0, width * height)
            } else {
                for (row in 0 until height) {
                    buffer.position(row * stride)
                    buffer.get(luminance, row * width, width)
                }
            }
        } catch (e: RuntimeException) {
            Log.w(TAG, "Dropped a frame", e)
            return
        } finally {
            image.close()
        }
        if (generation == epoch) listener.onFrame(luminance, width, height)
    }

    private fun chooseCamera(): String? {
        val ids = manager.cameraIdList
        // A handheld's scanner is its back camera; the D3 Mini and T2 Mini have only camera 0 (front on the D3 Mini).
        return ids.firstOrNull { manager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK }
            ?: ids.firstOrNull()
    }

    private fun chooseSize(characteristics: CameraCharacteristics): Size? {
        val sizes = characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            ?.getOutputSizes(ImageFormat.YUV_420_888)?.toList().orEmpty()
        return sizes.firstOrNull { it.width == WIDTH && it.height == HEIGHT }
            ?: sizes.filter { it.width <= WIDTH && it.height <= HEIGHT }.maxByOrNull { it.width * it.height }
            ?: sizes.minByOrNull { it.width * it.height }
    }

    private fun sensorOrientation(characteristics: CameraCharacteristics) =
        characteristics.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0

    private fun facing(characteristics: CameraCharacteristics) = when (characteristics.get(CameraCharacteristics.LENS_FACING)) {
        CameraCharacteristics.LENS_FACING_BACK -> "back"
        CameraCharacteristics.LENS_FACING_FRONT -> "front"
        else -> "external"
    }

    private companion object {
        const val TAG = "CameraScanner"
        const val WIDTH = 1280
        const val HEIGHT = 720
    }
}
