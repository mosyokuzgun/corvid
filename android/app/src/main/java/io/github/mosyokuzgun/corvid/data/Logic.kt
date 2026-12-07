package io.github.mosyokuzgun.corvid.data

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import java.net.URLEncoder

// The panel's rules (restreamer-ui/src/utils/restreamer.js), ported one to one so the app shows
// and does exactly what the panel shows and does.

const val RELAY_SUFFIX = "_hls"
const val RECORD_SUFFIX = "_record"
const val WATCH_SUFFIX = "_watch"
const val SNAPSHOT_SUFFIX = "_snapshot"
val FALLBACK_SUFFIXES = listOf("_fallback", "_fallback2")

/** How long a connecting channel waits for its source before the fallback starts anyway. */
const val FALLBACK_START_WAIT_MS = 20_000L

val INGEST_RE = Regex("^restreamer-ui:ingest:([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})$")
val EGRESS_RE = Regex("^restreamer-ui:egress:([0-9a-z]+):([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})$")

// ---- JSON helpers ----

fun JsonElement?.obj(): JsonObject? = this as? JsonObject
operator fun JsonElement?.get(key: String): JsonElement? = (this as? JsonObject)?.get(key)
fun JsonElement?.str(def: String = ""): String = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content ?: def
fun JsonElement?.num(def: Double = 0.0): Double = (this as? JsonPrimitive)?.doubleOrNull ?: def
fun JsonElement?.long(def: Long = 0): Long = (this as? JsonPrimitive)?.longOrNull ?: (this as? JsonPrimitive)?.doubleOrNull?.toLong() ?: def
fun JsonElement?.bool(def: Boolean = false): Boolean = (this as? JsonPrimitive)?.booleanOrNull ?: def
fun JsonElement?.arr(): List<JsonElement> = try {
    this?.jsonArray ?: emptyList()
} catch (_: IllegalArgumentException) {
    emptyList()
}
fun JsonElement?.objOrEmpty(): JsonObject = try {
    this?.jsonObject ?: JsonObject(emptyMap())
} catch (_: IllegalArgumentException) {
    JsonObject(emptyMap())
}

// ---- process state ----

/** The part of a process state the app needs. */
data class ProcState(
    val order: String,
    val exec: String,
    val runtimeSeconds: Double,
    val reconnectSeconds: Long,
    val fps: Double,
    val bitrateKbit: Double,
    val speed: Double,
    val lastLogline: String,
) {
    companion object {
        fun from(state: JsonElement?): ProcState? {
            val s = state.obj() ?: return null
            val p = s["progress"]
            return ProcState(
                order = s["order"].str("stop"),
                exec = s["exec"].str(""),
                runtimeSeconds = s["runtime_seconds"].num(),
                reconnectSeconds = if (s["reconnect_seconds"] == null) -1 else s["reconnect_seconds"].long(-1),
                fps = p["fps"].num(),
                bitrateKbit = p["bitrate_kbit"].num(),
                speed = p["speed"].num(),
                lastLogline = s["last_logline"].str(),
            )
        }
    }
}

/** connecting, connected, disconnecting, disconnected or error, as the panel shows it. */
data class Progress(
    val valid: Boolean = false,
    val order: String = "stop",
    val state: String = "disconnected",
    val error: String = "",
    val reconnect: Long = -1,
    val bitrate: Double = 0.0,
    val fps: Double = 0.0,
    val time: Double = 0.0,
)

fun progressOf(s: ProcState?): Progress {
    if (s == null) return Progress()
    var state = "disconnected"
    var error = ""
    var reconnect = -1L
    when (s.exec) {
        "starting" -> state = "connecting"
        "running" -> state = if (s.runtimeSeconds >= 10 && s.fps != 0.0) "connected" else "connecting"
        "finishing" -> state = "disconnecting"
        "finished" -> {
            state = "disconnected"; reconnect = s.reconnectSeconds
        }
        "killed", "failed" -> {
            state = "error"; error = s.lastLogline; reconnect = s.reconnectSeconds
        }
    }
    return if (state == "connected") {
        Progress(true, s.order, state, error, reconnect, s.bitrateKbit, s.fps, s.runtimeSeconds)
    } else {
        Progress(true, s.order, state, error, reconnect)
    }
}

// ---- what is on air ----

/** off, waiting, ready, onair (backup / standby image); off, connecting, lost, onair (source). */
data class Feeds(val source: String, val stream: String?, val slate: String?)

data class OnAir(val onair: String, val feeds: Feeds)

fun onAirOf(source: String, order: String, relay: Boolean, stream: ProcState?, slate: ProcState?): OnAir {
    fun fb(p: ProcState?): String? = when {
        p == null -> null
        p.order != "start" -> "off"
        p.exec == "running" && p.fps > 0 -> "ready"
        else -> "waiting"
    }
    val src = when {
        order == "stop" -> "off"
        source == "connected" -> "onair"
        source == "connecting" -> "connecting"
        source == "error" -> "lost"
        else -> "off"
    }
    var s = fb(stream)
    var sl = fb(slate)
    var onair = if (src == "onair") "source" else "none"
    if (onair == "none" && relay) {
        if (s == "ready") onair = "stream" else if (sl == "ready") onair = "slate"
    }
    if (onair == "stream") s = "onair"
    if (onair == "slate") sl = "onair"
    return OnAir(onair, Feeds(src, s, sl))
}

// ---- line quality ----

fun lineHealthKey(address: String?): String? {
    val m = Regex("^\\{(rtmp|srt),name=([^,}]+)").find(address ?: "") ?: return null
    return "${m.groupValues[1]}:${m.groupValues[2]}"
}

data class LineReport(
    val connected: Boolean,
    val level: String,
    val drops: Long,
    val gaps: Long,
    val stalledSeconds: Double,
    val lastEventAgo: Double,
)

fun lineReport(e: JsonElement?): LineReport? {
    val o = e.obj() ?: return null
    return LineReport(
        connected = o["connected"].bool(),
        level = o["level"].str("good"),
        drops = o["drops"].long(),
        gaps = o["gaps"].long(),
        stalledSeconds = o["stalled_seconds"].num(),
        lastEventAgo = o["last_event_ago_seconds"].num(-1.0),
    )
}

// ---- addresses an encoder sends to ----

private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

/** The address OBS (or this phone) sends a channel's stream to; name without ".stream". */
fun srtPublishAddress(host: String, port: Int, name: String, token: String, passphrase: String): String {
    var url = "srt://$host:$port?mode=caller&transtype=live&streamid=$name.stream,mode:publish"
    if (token.isNotEmpty()) url += ",token:" + enc(token)
    if (passphrase.isNotEmpty()) url += "&passphrase=" + enc(passphrase)
    return url
}

fun rtmpPublishAddress(host: String, port: Int, app: String, name: String, token: String): String {
    val a = if (app.isEmpty() || app == "/") "" else "/" + app.trim('/')
    var url = "rtmp://$host:$port$a/$name.stream"
    if (token.isNotEmpty()) url += "/" + enc(token)
    return url
}

/** ":6000" or "0.0.0.0:6000" → 6000. */
fun portOf(address: String, def: Int): Int = address.substringAfterLast(':', "").toIntOrNull() ?: def

/** The settings of a recording as the panel reads them (only what the app needs). */
fun recordAuto(record: JsonElement?): Boolean {
    val secret = record["secret"].str().replace(Regex("[^0-9a-zA-Z]"), "")
    return record["enable"].bool() && secret.length >= 8 && record["auto"].bool()
}

fun JsonElement?.listOfStrings(): List<String> = arr().mapNotNull { (it as? JsonPrimitive)?.content }

private const val MASK = "••••"
private val LOCAL_HOST = Regex("^(localhost|127\\.0\\.0\\.1|\\[::1])$", RegexOption.IGNORE_CASE)
private val SECRET_PARAMS = listOf("token", "passphrase", "password", "pass", "key", "streamkey", "stream_key", "secret", "auth", "signature", "sig")
private val USER_PASS = Regex("([a-z][a-z0-9+.-]*(?:\\\\*)://[^\\s/:@'\"\\\\]+)(\\\\*):([^\\s/@'\"\\\\]+)@", RegexOption.IGNORE_CASE)
private val SECRET_PARAM = Regex("([?&,;|:{\\\\](?:${SECRET_PARAMS.joinToString("|")}))([=:])([^\\s&,;|'\"}\\]\\\\]+)", RegexOption.IGNORE_CASE)
private val RTMP_KEY = Regex("(rtmps?://)([^\\s/'\"?|\\]]+)((?:/[^\\s/'\"|\\]]+)*)/([^\\s/'\"?|\\]:]+)", RegexOption.IGNORE_CASE)

/**
 * Hides keys and passwords in log lines shown on screen, as the panel does: user:password@,
 * ?token= and SRT streamid tokens, and the stream key at the end of a publishing service's
 * address (also YouTube's backup address and the local TLS relay); the own server's
 * "name.stream" stays.
 */
fun maskSecrets(text: String): String {
    if (text.isEmpty()) return text
    var out = USER_PASS.replace(text) { "${it.groupValues[1]}${it.groupValues[2]}:$MASK@" }
    out = SECRET_PARAM.replace(out) { "${it.groupValues[1]}${it.groupValues[2]}$MASK" }
    out = RTMP_KEY.replace(out) { m ->
        val (scheme, host, path, last) = m.destructured
        val hostname = host.replace(Regex("^[^@]*@"), "").replace(Regex(":\\d+$"), "")
        when {
            path.isEmpty() || last == MASK -> m.value
            LOCAL_HOST.matches(hostname) && last.endsWith(".stream", ignoreCase = true) -> m.value
            else -> "$scheme$host$path/$MASK"
        }
    }
    return out
}
