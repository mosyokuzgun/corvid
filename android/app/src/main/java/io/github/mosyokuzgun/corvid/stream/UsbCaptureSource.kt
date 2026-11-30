package io.github.mosyokuzgun.corvid.stream

import android.graphics.SurfaceTexture
import android.hardware.usb.UsbDevice
import android.view.Surface
import com.herohan.uvcapp.CameraException
import com.herohan.uvcapp.CameraHelper
import com.herohan.uvcapp.ICameraHelper
import com.pedro.encoder.input.sources.OrientationConfig
import com.pedro.encoder.input.sources.OrientationForced
import com.pedro.encoder.input.sources.video.VideoSource
import com.serenegiant.usb.Size
import com.serenegiant.usb.UVCCamera

/**
 * A USB capture card or USB camera (UVC) as the picture. Capture cards usually offer 1080p and
 * 720p as MJPEG; the size nearest to the stream's is chosen, MJPEG first (YUYV over USB 2
 * only manages small sizes at full frame rate). Android asks once for the USB permission.
 */
class UsbCaptureSource(private val onState: (String) -> Unit) : VideoSource() {

    private var helper: ICameraHelper? = null
    private var surface: Surface? = null
    private var running = false

    /** "1920x1080 MJPEG 30" of the opened device, for the screen. */
    @Volatile var opened: String = ""
        private set

    override fun create(width: Int, height: Int, fps: Int, rotation: Int): Boolean = true

    override fun start(surfaceTexture: SurfaceTexture) {
        this.surfaceTexture = surfaceTexture
        if (running) return
        surfaceTexture.setDefaultBufferSize(width, height)
        surface = Surface(surfaceTexture)
        helper = CameraHelper().also { it.setStateCallback(callback) }
        running = true
        onState("waiting")
    }

    override fun stop() {
        surface?.let { helper?.removeSurface(it) }
        surface?.release()
        surface = null
        helper?.release()
        helper = null
        running = false
        opened = ""
    }

    override fun release() {}

    override fun isRunning(): Boolean = running

    override fun getOrientationConfig() = OrientationConfig(forced = OrientationForced.LANDSCAPE)

    private fun pick(sizes: List<Size>): Size? {
        if (sizes.isEmpty()) return null
        val mjpeg = sizes.filter { it.type == UVCCamera.UVC_VS_FRAME_MJPEG }
        val pool = mjpeg.ifEmpty { sizes }
        // the exact size, otherwise the smallest one above, otherwise the biggest one
        return pool.firstOrNull { it.width == width && it.height == height }
            ?: pool.filter { it.width >= width && it.height >= height }.minByOrNull { it.width * it.height }
            ?: pool.maxByOrNull { it.width * it.height }
    }

    private val callback = object : ICameraHelper.StateCallback {
        override fun onAttach(device: UsbDevice) {
            onState("attached")
            helper?.selectDevice(device)
        }

        override fun onDeviceOpen(device: UsbDevice, isFirstOpen: Boolean) {
            val h = helper ?: return
            val size = try {
                pick(h.supportedSizeList ?: emptyList())
            } catch (_: Exception) {
                null
            }
            if (size != null) {
                val f = size.fpsList?.filter { it <= fps }?.maxOrNull() ?: size.fps
                val s = Size(size.type, size.width, size.height, f, size.fpsList)
                opened = "${s.width}x${s.height} " + (if (s.type == UVCCamera.UVC_VS_FRAME_MJPEG) "MJPEG" else "YUYV") + " $f"
                h.openCamera(s)
            } else {
                h.openCamera()
            }
        }

        override fun onCameraOpen(device: UsbDevice) {
            helper?.startPreview()
            surface?.let { helper?.addSurface(it, false) }
            onState("open")
        }

        override fun onCameraClose(device: UsbDevice) {
            surface?.let { helper?.removeSurface(it) }
            onState("closed")
        }

        override fun onDeviceClose(device: UsbDevice) {}

        override fun onDetach(device: UsbDevice) {
            opened = ""
            onState("detached")
        }

        override fun onCancel(device: UsbDevice) {
            onState("denied")
        }

        override fun onError(device: UsbDevice, e: CameraException) {
            onState("error:" + (e.message ?: ""))
        }
    }
}
