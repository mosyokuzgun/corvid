package io.github.mosyokuzgun.corvid.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder

// Changes the app makes to channels and publications itself: values that do not change how the
// panel builds the FFmpeg commands (names, keys inside addresses, the standby image file, the
// recording's auto start). Everything that does stays in the panel.

private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

private suspend fun Corvid.meta(id: String): JsonObject =
    api.get("/api/v3/process/${enc(id)}/metadata/restreamer-ui").obj() ?: throw ApiException(404, "no metadata")

private suspend fun Corvid.setMeta(id: String, meta: JsonObject) {
    api.put("/api/v3/process/${enc(id)}/metadata/restreamer-ui", meta.toString())
}

private fun JsonObject.set(key: String, value: JsonElement) = JsonObject(this + (key to value))
private fun JsonObject.child(key: String) = this[key].obj() ?: JsonObject(emptyMap())

data class ChannelInfo(val name: String, val description: String, val recordEnabled: Boolean, val recordAuto: Boolean, val slate: Boolean)

suspend fun Corvid.channelInfo(ch: Channel): ChannelInfo {
    val m = meta(ch.processId)
    val control = m.child("control")
    return ChannelInfo(
        name = m.child("meta")["name"].str(),
        description = m.child("meta")["description"].str(),
        recordEnabled = control.child("record")["enable"].bool(),
        recordAuto = control.child("record")["auto"].bool(),
        slate = control.child("fallback")["enable"].bool() && ch.fallback,
    )
}

suspend fun Corvid.setChannelInfo(ch: Channel, name: String, description: String) {
    val m = meta(ch.processId)
    val meta = m.child("meta").set("name", JsonPrimitive(name.trim())).set("description", JsonPrimitive(description.trim()))
    setMeta(ch.processId, m.set("meta", meta))
}

/** Start the recording when the channel is connected (the panel's "start automatically"). */
suspend fun Corvid.setRecordAuto(ch: Channel, on: Boolean) {
    val m = meta(ch.processId)
    val control = m.child("control")
    setMeta(ch.processId, m.set("control", control.set("record", control.child("record").set("auto", JsonPrimitive(on)))))
}

/**
 * Puts a new picture in place of the standby image (the file the standby process reads) and
 * restarts that process if it runs, so the new picture shows. [encode] gives the picture as PNG
 * (true) or JPEG (false), whichever the file is.
 */
suspend fun Corvid.replaceSlate(ch: Channel, encode: suspend (png: Boolean) -> ByteArray) {
    val id = ch.processId + "_fallback2"
    val input = api.get("/api/v3/process/${enc(id)}?filter=config")["config"]["input"].arr().firstOrNull()["address"].str()
    if (!input.startsWith("/")) throw ApiException(400, "Bu kanalın bekleme görseli bir dosya değil; panelden değiştirin.")
    val diskDir = try {
        api.get("/api/v3/config")["config"]["storage"]["disk"]["dir"].str("/core/data")
    } catch (_: ApiException) {
        "/core/data"
    }.trimEnd('/')
    if (!input.startsWith("$diskDir/")) throw ApiException(400, "Bekleme görseli disk klasöründe değil; panelden değiştirin.")
    val path = input.removePrefix(diskDir)
    // the fs API takes the bytes as they are
    putFile("/api/v3/fs/disk" + path.split("/").joinToString("/") { enc(it) }, encode(path.lowercase().endsWith(".png")))
    val state = api.get("/api/v3/process/${enc(id)}?filter=state")["state"]
    if (state["order"].str() == "start") {
        api.put("/api/v3/process/${enc(id)}/command", buildJsonObject { put("command", "restart") }.toString())
    }
}

private suspend fun Corvid.putFile(path: String, bytes: ByteArray) {
    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        fun send(token: String): Int {
            val r = Request.Builder().url(api.base + path)
                .header("Authorization", "Bearer $token")
                .put(bytes.toRequestBody("application/data".toMediaType()))
                .build()
            return api.http.newCall(r).execute().use { it.code }
        }
        var code = try {
            send(api.accessToken)
        } catch (e: java.io.IOException) {
            throw ApiException(-1, e.message ?: "network error")
        }
        if (code == 401) {
            // renew the token through an ordinary call, then once more
            try {
                api.get("/api/v3/fork/me")
            } catch (_: ApiException) {
            }
            code = send(api.accessToken)
        }
        if (code !in 200..299) throw ApiException(code, "upload failed ($code)")
    }
}

// ---- publications ----

/** A value of a publication that is part of its address (stream key, server address, ...). */
data class EgressField(val key: String, val label: String, val value: String, val secret: Boolean)

data class EgressInfo(val name: String, val fields: List<EgressField>, val addresses: Int)

private fun fieldLabel(key: String): String = when (key.lowercase()) {
    "stream_key", "key", "streamkey", "stream_name" -> "Yayın anahtarı"
    "url", "server", "address", "server_url", "rtmp_url", "ingest" -> "Sunucu adresi"
    "passphrase" -> "Parola"
    "token" -> "Belirteç"
    "username", "user" -> "Kullanıcı adı"
    "password" -> "Şifre"
    "channel", "channel_id", "channelid" -> "Kanal"
    else -> key
}

private fun isSecret(key: String) = listOf("key", "token", "pass", "secret", "stream_name").any { key.lowercase().contains(it) }

suspend fun Corvid.egressInfo(e: Egress): EgressInfo {
    val m = meta(e.id)
    val outputs = api.get("/api/v3/process/${enc(e.id)}?filter=config")["config"]["output"].arr().map { it["address"].str() }
    val fields = m.child("settings").entries.mapNotNull { (k, v) ->
        val s = (v as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return@mapNotNull null
        // a known field, or a long value: a short word like "rtmp" (the mode) is in the address by chance
        val known = fieldLabel(k) != k
        if (s.length < (if (known) 4 else 12) || outputs.none { it.contains(s) }) return@mapNotNull null
        EgressField(k, fieldLabel(k), s, isSecret(k))
    }
    return EgressInfo(m["name"].str(e.name), fields, outputs.size)
}

suspend fun Corvid.renameEgress(e: Egress, name: String) {
    val m = meta(e.id)
    setMeta(e.id, m.set("name", JsonPrimitive(name.trim())))
}

/**
 * Changes a value that is part of the publication's addresses: in the addresses of the process
 * and in the panel's settings alike, so the panel shows and rebuilds the same. A running
 * publication takes the new address over without a gap (the server restarts it seamlessly).
 */
suspend fun Corvid.setEgressField(e: Egress, field: EgressField, value: String) {
    val v = value.trim()
    if (v.isEmpty() || v.any { it.isWhitespace() }) throw ApiException(400, "Boşluk içeremez.")
    val proc = api.get("/api/v3/process/${enc(e.id)}?filter=config")["config"].obj() ?: throw ApiException(404, "no config")
    val outputs = proc["output"].arr().map { o ->
        val oo = o.obj() ?: return@map o
        oo.set("address", JsonPrimitive(oo["address"].str().replace(field.value, v)))
    }
    api.put("/api/v3/process/${enc(e.id)}", proc.set("output", JsonArray(outputs)).toString())

    val m = meta(e.id)
    var updated = m.set("settings", m.child("settings").set(field.key, JsonPrimitive(v)))
    m["outputs"]?.let { list ->
        updated = updated.set("outputs", JsonArray(list.arr().map { o ->
            val oo = o.obj() ?: return@map o
            oo.set("address", JsonPrimitive(oo["address"].str().replace(field.value, v)))
        }))
    }
    setMeta(e.id, updated)
}

suspend fun Corvid.deleteEgress(e: Egress) {
    api.delete("/api/v3/process/${enc(e.id)}")
}

// ---- logs ----

data class LogLine(val time: Long, val text: String)

/** The newest lines of a channel's processes (source, backup, standby image), newest first. */
suspend fun Corvid.channelLog(ch: Channel): List<Pair<String, LogLine>> {
    val out = ArrayList<Pair<String, LogLine>>()
    for ((suffix, what) in listOf("" to "Kaynak", "_fallback" to "Yedek", "_fallback2" to "Bekleme görseli", "_hls" to "Yayın")) {
        val r = try {
            api.get("/api/v3/process/${enc(ch.processId + suffix)}/report")
        } catch (_: ApiException) {
            continue
        }
        r["log"].arr().takeLast(60).forEach { l ->
            val a = l.arr()
            out += what to LogLine(a.getOrNull(0).str("0").toLongOrNull() ?: 0, a.getOrNull(1).str())
        }
    }
    return out.sortedByDescending { it.second.time }
}

suspend fun Corvid.serverLog(): List<String> = api.get("/api/v3/log").arr().map { it.str() }.takeLast(300).reversed()
