package io.github.mosyokuzgun.corvid.stream

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.SurfaceView
import com.pedro.common.ConnectChecker
import com.pedro.common.VideoCodec
import com.pedro.encoder.utils.CodecUtil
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
    /** the bitrate the encoder aims at now (lower than chosen when the line is weak) */
    val targetKbps: Long = 0,
    val maxKbps: Long = 0,
    val reconnects: Int = 0,
    val dropped: Long = 0,
    val muted: Boolean = false,
    val torch: Boolean = false,
    val zoom: Float = 1f,
    val zoomMax: Float = 1f,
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
    private var settings: EncoderSettings = EncoderSettings()
    private var builtRotation = -1

    /** the encoder in use, e.g. "c2.qti.avc.encoder", and whether it is the hardware one */
    @Volatile var encoderName: String = ""
        private set
    private var url: String = ""
    private var surface: SurfaceView? = null
    private val adapter = BitrateAdapter { bitrate ->
        stream?.setVideoBitrateOnFly(bitrate)
        _state.update { it.copy(targetKbps = bitrate / 1000L) }
    }

    /** sound level of what is sent, 0..1 (peak, a little smoothed), for the meter */
    private val _level = MutableStateFlow(0f)
    val level: StateFlow<Float> = _level.asStateFlow()

    private val meter = object : com.pedro.encoder.input.audio.CustomAudioEffect() {
        private var shown = 0f
        private var last = 0L
        override fun process(pcmBuffer: ByteArray): ByteArray {
            var peak = 0
            var i = 0
            while (i + 1 < pcmBuffer.size) {
                val v = (pcmBuffer[i].toInt() and 0xff) or (pcmBuffer[i + 1].toInt() shl 8)
                val a = if (v < 0) -v else v
                if (a > peak) peak = a
                i += 2
            }
            val p = peak / 32768f
            shown = if (p > shown) p else shown * 0.85f + p * 0.15f
            val now = SystemClock.elapsedRealtime()
            if (now - last > 80) {
                last = now
                _level.value = shown
            }
            return pcmBuffer
        }
    }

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
    fun configure(video: VideoInput, audio: AudioInput, e: EncoderSettings): String? {
        // the picture's shape follows the screen's: turned sideways it must be built again
        val rotation = if (video == VideoInput.USB) 0 else CameraHelper.getCameraOrientation(context)
        if (stream != null && video == videoInput && audio == audioInput && e == settings && rotation == builtRotation) return null
        stop()
        stream?.let {
            if (it.isOnPreview) it.stopPreview()
            it.release()
        }
        stream = null
        videoInput = video
        audioInput = audio
        settings = e

        val usbMic = usbAudio()
        val wantUsbMic = audio == AudioInput.USB || (audio == AudioInput.AUTO && video == VideoInput.USB)
        val audioSource = if (audio == AudioInput.NONE) NoAudioSource() else MicrophoneSource().also {
            if (wantUsbMic && usbMic != null) it.setPreferredDevice(usbMic)
            it.setAudioEffect(meter)
        }
        val s = GenericStream(context, this, videoSource(video), audioSource)
        s.getStreamClient().setReTries(1000)
        if (e.codec == "H265") s.setVideoCodec(VideoCodec.H265)
        // the hardware encoder (or, if asked, the software one); sound: whichever AAC encoder exists
        s.forceCodecType(if (e.hardware) CodecUtil.CodecType.HARDWARE else CodecUtil.CodecType.SOFTWARE, CodecUtil.CodecType.FIRST_COMPATIBLE_FOUND)
        builtRotation = rotation
        val ok = try {
            s.prepareVideo(e.width, e.height, e.videoKbps * 1000, e.fps, e.keyframeSeconds, rotation, e.profileId) &&
                s.prepareAudio(e.sampleRate, e.stereo, e.audioKbps * 1000, e.echoCancel, e.noiseSuppress)
        } catch (ex: Exception) {
            stream = null
            return ex.message ?: "prepare failed"
        }
        if (!ok) {
            s.release()
            return if (e.hardware) "Telefonun donanım kodlayıcısı bu ayarı kabul etmedi. Çözünürlüğü, kare hızını ya da bit hızını düşürün; olmazsa H.264'e geçin."
            else "Yazılım kodlayıcı bu ayarı kabul etmedi; daha düşük bir ayar seçin."
        }
        if (video == VideoInput.CAMERA_FRONT) (s.videoSource as? Camera2Source)?.switchCamera()
        stream = s
        encoderName = videoEncoders(e.mime).firstOrNull { it.hardware == e.hardware }?.name ?: ""
        adapter.setMaxBitrate(e.videoKbps * 1000)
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
                maxKbps = e.videoKbps.toLong(),
                targetKbps = e.videoKbps.toLong(),
                muted = false,
                torch = false,
                zoom = 1f,
                zoomMax = 1f,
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
                if (settings.stabilization) {
                    main.postDelayed({
                        try {
                            val cam = camera()
                            if (cam != null && cam.enableOpticalVideoStabilization() != true) cam.enableVideoStabilization()
                        } catch (_: Exception) {
                        }
                    }, 800)
                }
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
        _state.update { it.copy(torch = false, zoom = 1f) }
        main.postDelayed({ readZoom() }, 600)
    }

    private fun camera() = stream?.videoSource as? Camera2Source

    fun readZoom() {
        val c = camera() ?: return
        try {
            val r = c.getZoomRange()
            _state.update { it.copy(zoom = c.getZoom(), zoomMax = r.upper) }
        } catch (_: Exception) {
        }
    }

    fun setZoom(level: Float) {
        val c = camera() ?: return
        try {
            val r = c.getZoomRange()
            val z = level.coerceIn(r.lower, r.upper)
            c.setZoom(z)
            _state.update { it.copy(zoom = z, zoomMax = r.upper) }
        } catch (_: Exception) {
        }
    }

    fun toggleTorch() {
        val c = camera() ?: return
        try {
            if (c.isLanternEnabled()) c.disableLantern() else c.enableLantern()
            _state.update { it.copy(torch = c.isLanternEnabled()) }
        } catch (_: Exception) {
        }
    }

    fun tapToFocus(view: android.view.View, event: android.view.MotionEvent) {
        try {
            camera()?.tapToFocus(view, event)
        } catch (_: Exception) {
        }
    }

    fun toggleMute() {
        val mic = stream?.audioSource as? MicrophoneSource ?: return
        if (mic.isMuted()) mic.unMute() else mic.mute()
        _state.update { it.copy(muted = mic.isMuted()) }
    }

    fun start(address: String): String? {
        val s = stream ?: return "Önce kaynağı seçin."
        if (s.isStreaming) return null
        url = address.trim()
        if (!url.startsWith("srt://") && !url.startsWith("rtmp://")) return "Adres srt:// ya da rtmp:// ile başlamalı."
        if (url.startsWith("rtmp") && settings.codec == "H265") return "H.265 yalnızca SRT ile gönderilir. SRT adresi seçin ya da H.264'e geçin."
        // SRT latency for this sender, in milliseconds
        // (an address copied from elsewhere may carry FFmpeg's latency in microseconds: replaced)
        if (url.startsWith("srt://")) {
            url = url.replace(Regex("([?&])latency=[^&]*&?"), "$1").trimEnd('&', '?')
            url += (if (url.contains('?')) "&" else "?") + "latency=" + settings.srtLatencyMs
        }
        s.getStreamClient().resetDroppedVideoFrames()
        _state.update { it.copy(phase = "connecting", message = "", kbps = 0, since = 0, reconnects = 0, dropped = 0, targetKbps = it.maxKbps) }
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
        _state.update {
            it.copy(phase = "live", message = "", since = if (it.since != 0L) it.since else SystemClock.elapsedRealtime())
        }
    }

    override fun onConnectionFailed(reason: String) {
        val s = stream ?: return
        if (s.getStreamClient().reTry(5000, reason, null)) {
            _state.update { it.copy(phase = "retrying", message = reason, kbps = 0, reconnects = it.reconnects + 1) }
        } else {
            s.stopStream()
            _state.update { it.copy(phase = "failed", message = reason, kbps = 0, since = 0) }
        }
    }

    override fun onNewBitrate(bitrate: Long) {
        val client = stream?.getStreamClient()
        if (settings.adaptive) adapter.adaptBitrate(bitrate, client?.hasCongestion() == true)
        _state.update { it.copy(kbps = bitrate / 1000, dropped = client?.getDroppedVideoFrames() ?: 0) }
    }

    override fun onDisconnect() {
        _state.update { if (it.phase == "retrying") it else it.copy(phase = "idle", kbps = 0, since = 0) }
    }

    override fun onAuthError() {
        _state.update { it.copy(phase = "failed", message = "auth") }
    }

    override fun onAuthSuccess() {}
}
