package io.github.mosyokuzgun.corvid.stream

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.SurfaceView
import com.pedro.common.ConnectChecker
import com.pedro.encoder.input.sources.audio.MicrophoneSource
import com.pedro.encoder.input.sources.audio.NoAudioSource
import com.pedro.encoder.input.sources.video.Camera2Source
import com.pedro.encoder.input.sources.video.VideoSource
import com.pedro.encoder.input.video.CameraHelper
import com.pedro.library.generic.GenericStream
import com.pedro.library.util.BitrateAdapter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class VideoInput { CAMERA_BACK, CAMERA_FRONT, USB }
enum class AudioInput { AUTO, PHONE, USB, NONE }

data class Quality(val label: String, val width: Int, val height: Int, val kbps: Int, val fps: Int)

val QUALITIES = listOf(
    Quality("1080p · 6 Mbit/s", 1920, 1080, 6000, 30),
    Quality("1080p · 4,5 Mbit/s", 1920, 1080, 4500, 30),
    Quality("720p · 3 Mbit/s", 1280, 720, 3000, 30),
    Quality("720p · 2 Mbit/s", 1280, 720, 2000, 30),
    Quality("480p · 1 Mbit/s", 854, 480, 1000, 30),
)

data class PublishState(
    /** idle, connecting, live, retrying, failed */
    val phase: String = "idle",
    val message: String = "",
    val kbps: Long = 0,
    val since: Long = 0,
    val usb: String = "",
    val usbDevice: String = "",
    val audioDevice: String = "",
    val preview: Boolean = false,
)

/**
 * The phone as an encoder: picture from a camera or a USB capture card, sound from the phone
 * or the USB device, H.264/AAC to Corvid over SRT or RTMP (RootEncoder). The bitrate goes
 * down by itself when the line cannot carry it and back up when it can; a lost connection is
 * retried every 5 seconds. Lives in the application, so it keeps sending while the screen is
 * elsewhere (StreamService keeps the process in the foreground).
 */
class Publisher(private val context: Context) : ConnectChecker {

    private val main = Handler(Looper.getMainLooper())
    private val _state = MutableStateFlow(PublishState())
    val state: StateFlow<PublishState> = _state.asStateFlow()

    private var stream: GenericStream? = null
    private var videoInput: VideoInput? = null
    private var audioInput: AudioInput? = null
    private var quality: Quality = QUALITIES[2]
    private var url: String = ""
    private var surface: SurfaceView? = null
    private val adapter = BitrateAdapter { bitrate -> stream?.setVideoBitrateOnFly(bitrate) }

    val streaming: Boolean get() = stream?.isStreaming == true

    private fun videoSource(input: VideoInput): VideoSource = when (input) {
        VideoInput.USB -> UsbCaptureSource { s -> main.post { onUsb(s) } }
        else -> Camera2Source(context)
    }

    private fun onUsb(s: String) {
        val src = stream?.videoSource as? UsbCaptureSource
        _state.update { it.copy(usb = s, usbDevice = src?.opened ?: "") }
    }

    private fun usbAudio(): AudioDeviceInfo? {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        return am.getDevices(AudioManager.GET_DEVICES_INPUTS).firstOrNull {
            it.type == AudioDeviceInfo.TYPE_USB_DEVICE || it.type == AudioDeviceInfo.TYPE_USB_HEADSET
        }
    }

    /** Builds the encoder for these settings; a running stream is stopped first. */
    fun configure(video: VideoInput, audio: AudioInput, q: Quality): String? {
        if (stream != null && video == videoInput && audio == audioInput && q == quality) return null
        stop()
        stream?.let {
            if (it.isOnPreview) it.stopPreview()
            it.release()
        }
        stream = null
        videoInput = video
        audioInput = audio
        quality = q

        val usbMic = usbAudio()
        val wantUsbMic = audio == AudioInput.USB || (audio == AudioInput.AUTO && video == VideoInput.USB)
        val audioSource = if (audio == AudioInput.NONE) NoAudioSource() else MicrophoneSource().also {
            if (wantUsbMic && usbMic != null) it.setPreferredDevice(usbMic)
        }
        val s = GenericStream(context, this, videoSource(video), audioSource)
        s.getStreamClient().setReTries(1000)
        val rotation = if (video == VideoInput.USB) 0 else CameraHelper.getCameraOrientation(context)
        val ok = try {
            s.prepareVideo(q.width, q.height, q.kbps * 1000, q.fps, 2, rotation) &&
                s.prepareAudio(48000, true, 128 * 1000)
        } catch (e: Exception) {
            stream = null
            return e.message ?: "prepare failed"
        }
        if (!ok) {
            s.release()
            return "Bu cihaz bu kaliteyi kodlayamıyor; daha düşük bir kalite seçin."
        }
        if (video == VideoInput.CAMERA_FRONT) (s.videoSource as? Camera2Source)?.switchCamera()
        stream = s
        adapter.setMaxBitrate(q.kbps * 1000)
        _state.update {
            it.copy(
                usb = if (video == VideoInput.USB) "waiting" else "",
                usbDevice = "",
                audioDevice = when {
                    audio == AudioInput.NONE -> "none"
                    wantUsbMic && usbMic != null -> "usb"
                    wantUsbMic -> "phone-fallback"
                    else -> "phone"
                },
            )
        }
        surface?.let { attach(it) }
        return null
    }

    fun attach(view: SurfaceView) {
        surface = view
        val s = stream ?: return
        if (!s.isOnPreview) {
            try {
                s.startPreview(view, true)
                _state.update { it.copy(preview = true) }
            } catch (_: Exception) {
            }
        }
    }

    fun detach(view: SurfaceView) {
        if (surface === view) surface = null
        val s = stream ?: return
        if (s.isOnPreview) s.stopPreview()
        _state.update { it.copy(preview = false) }
    }

    fun switchCamera() {
        (stream?.videoSource as? Camera2Source)?.switchCamera()
    }

    fun start(address: String): String? {
        val s = stream ?: return "Önce kaynağı seçin."
        if (s.isStreaming) return null
        url = address.trim()
        if (!url.startsWith("srt://") && !url.startsWith("rtmp://")) return "Adres srt:// ya da rtmp:// ile başlamalı."
        _state.update { it.copy(phase = "connecting", message = "", kbps = 0, since = 0) }
        try {
            s.startStream(url)
        } catch (e: Exception) {
            _state.update { it.copy(phase = "failed", message = e.message ?: "") }
            return e.message
        }
        return null
    }

    fun stop() {
        val s = stream ?: return
        if (s.isStreaming) s.stopStream()
        _state.update { it.copy(phase = "idle", kbps = 0, since = 0) }
    }

    fun release() {
        stop()
        stream?.let {
            if (it.isOnPreview) it.stopPreview()
            it.release()
        }
        stream = null
        videoInput = null
    }

    // ---- ConnectChecker ----

    override fun onConnectionStarted(url: String) {}

    override fun onConnectionSuccess() {
        _state.update { it.copy(phase = "live", message = "", since = SystemClock.elapsedRealtime()) }
    }

    override fun onConnectionFailed(reason: String) {
        val s = stream ?: return
        if (s.getStreamClient().reTry(5000, reason, null)) {
            _state.update { it.copy(phase = "retrying", message = reason, kbps = 0) }
        } else {
            s.stopStream()
            _state.update { it.copy(phase = "failed", message = reason, kbps = 0, since = 0) }
        }
    }

    override fun onNewBitrate(bitrate: Long) {
        adapter.adaptBitrate(bitrate, stream?.getStreamClient()?.hasCongestion() == true)
        _state.update { it.copy(kbps = bitrate / 1000) }
    }

    override fun onDisconnect() {
        _state.update { if (it.phase == "retrying") it else it.copy(phase = "idle", kbps = 0, since = 0) }
    }

    override fun onAuthError() {
        _state.update { it.copy(phase = "failed", message = "auth") }
    }

    override fun onAuthSuccess() {}
}
