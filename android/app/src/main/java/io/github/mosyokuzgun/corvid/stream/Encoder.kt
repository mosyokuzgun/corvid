package io.github.mosyokuzgun.corvid.stream

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** How the phone encodes and sends, set by hand like an encoder's output settings. */
@Serializable
data class EncoderSettings(
    val width: Int = 1280,
    val height: Int = 720,
    val fps: Int = 30,
    val videoKbps: Int = 3000,
    val keyframeSeconds: Int = 2,
    /** H264 or H265 */
    val codec: String = "H264",
    /** baseline, main, high (H.264) */
    val profile: String = "high",
    /** the phone's hardware encoder; false: software (slower, warmer, but on every phone) */
    val hardware: Boolean = true,
    /** lower the bitrate by itself when the line cannot carry it */
    val adaptive: Boolean = true,
    val audioKbps: Int = 128,
    val sampleRate: Int = 48000,
    val stereo: Boolean = true,
    val echoCancel: Boolean = false,
    val noiseSuppress: Boolean = false,
    /** SRT latency (buffer against packet loss), milliseconds */
    val srtLatencyMs: Int = 500,
    val stabilization: Boolean = false,
    /** phone camera: landscape (16:9, screen turns sideways), portrait (9:16) or auto (as the phone is held) */
    val orientation: String = "landscape",
) {
    val mime: String get() = if (codec == "H265") "video/hevc" else "video/avc"

    /** MediaCodec profile constant, -1 for the encoder's own choice */
    val profileId: Int
        get() = when {
            codec == "H265" -> MediaCodecInfo.CodecProfileLevel.HEVCProfileMain
            profile == "baseline" -> MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline
            profile == "main" -> MediaCodecInfo.CodecProfileLevel.AVCProfileMain
            else -> MediaCodecInfo.CodecProfileLevel.AVCProfileHigh
        }

    fun summary(): String =
        "${width}×$height · $fps fps · ${mbps(videoKbps)} Mbit/s · ${if (codec == "H265") "H.265" else "H.264"}" +
            if (hardware) " · donanım" else " · yazılım"

    fun audioSummary(): String =
        "AAC $audioKbps kbit/s · ${if (sampleRate == 48000) "48" else "44,1"} kHz · ${if (stereo) "stereo" else "mono"}"

    companion object {
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        fun decode(s: String): EncoderSettings = try {
            if (s.isEmpty()) EncoderSettings() else json.decodeFromString(serializer(), s)
        } catch (_: Exception) {
            EncoderSettings()
        }
        fun encode(e: EncoderSettings): String = json.encodeToString(serializer(), e)
    }
}

fun mbps(kbps: Int): String = if (kbps % 1000 == 0) "${kbps / 1000}" else String.format(java.util.Locale.forLanguageTag("tr"), "%.1f", kbps / 1000.0)

data class Preset(val label: String, val width: Int, val height: Int, val fps: Int, val kbps: Int)

val PRESETS = listOf(
    Preset("1080p60", 1920, 1080, 60, 9000),
    Preset("1080p30", 1920, 1080, 30, 6000),
    Preset("720p60", 1280, 720, 60, 4500),
    Preset("720p30", 1280, 720, 30, 3000),
    Preset("540p30", 960, 540, 30, 1800),
    Preset("480p30", 854, 480, 30, 1200),
)

val RESOLUTIONS = listOf(1920 to 1080, 1600 to 900, 1280 to 720, 960 to 540, 854 to 480, 640 to 360)

/** An encoder of the phone and what it can do. */
data class EncoderInfo(
    val name: String,
    val hardware: Boolean,
    val maxWidth: Int,
    val maxHeight: Int,
    val maxKbps: Int,
    private val caps: MediaCodecInfo.VideoCapabilities?,
) {
    fun supports(width: Int, height: Int, fps: Int): Boolean = try {
        caps == null || caps.areSizeAndRateSupported(width, height, fps.toDouble()) ||
            caps.areSizeAndRateSupported(height, width, fps.toDouble())
    } catch (_: Exception) {
        true
    }
}

private fun isHardware(info: MediaCodecInfo): Boolean = if (Build.VERSION.SDK_INT >= 29) {
    info.isHardwareAccelerated && !info.isSoftwareOnly
} else {
    val n = info.name.lowercase()
    !(n.startsWith("omx.google.") || n.startsWith("c2.android.") || n.contains(".sw.") || n.startsWith("omx.ffmpeg"))
}

/** The video encoders of the phone for a codec, hardware first. */
fun videoEncoders(mime: String): List<EncoderInfo> = try {
    MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
        .filter { it.isEncoder && it.supportedTypes.any { t -> t.equals(mime, true) } }
        .map { info ->
            val caps = try {
                info.getCapabilitiesForType(mime).videoCapabilities
            } catch (_: Exception) {
                null
            }
            EncoderInfo(
                info.name,
                isHardware(info),
                caps?.supportedWidths?.upper ?: 0,
                caps?.supportedHeights?.upper ?: 0,
                (caps?.bitrateRange?.upper ?: 0) / 1000,
                caps,
            )
        }
        .sortedByDescending { it.hardware }
} catch (_: Exception) {
    emptyList()
}
