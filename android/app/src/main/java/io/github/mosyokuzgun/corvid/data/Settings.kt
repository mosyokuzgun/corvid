package io.github.mosyokuzgun.corvid.data

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.TimeZone

// The settings the app changes itself (the rest is in the panel). Each one is a value of the
// server, the same request the panel sends.

data class Failover(val primary: Int, val fallback: Int, val defaultPrimary: Int, val defaultFallback: Int)

data class Keys(val rtmpEnabled: Boolean, val rtmpToken: String, val srtEnabled: Boolean, val srtToken: String, val srtPassphrase: String)

data class Account(val name: String, val role: String, val builtin: Boolean)

suspend fun Corvid.failover(): Failover? = try {
    val s = api.get("/api/v3/fork/failover")
    Failover(
        s["current"]["stall_seconds"].num().toInt(), s["current"]["fallback_stall_seconds"].num().toInt(),
        s["defaults"]["stall_seconds"].num().toInt(), s["defaults"]["fallback_stall_seconds"].num().toInt(),
    )
} catch (e: ApiException) {
    if (e.code == 404) null else throw e
}

suspend fun Corvid.setFailover(primary: Int, fallback: Int) {
    api.put("/api/v3/fork/failover", buildJsonObject {
        put("stall_seconds", primary)
        put("fallback_stall_seconds", fallback)
    }.toString())
}

suspend fun Corvid.setSchedule(enabled: Boolean, times: List<String>, days: List<Int>) {
    api.put("/api/v3/fork/selftest/schedule", buildJsonObject {
        put("enabled", enabled)
        put("times", buildJsonArray { times.forEach { add(JsonPrimitive(it)) } })
        put("days", buildJsonArray { (if (days.size == 7) emptyList() else days).forEach { add(JsonPrimitive(it)) } })
        put("timezone", TimeZone.getDefault().id)
    }.toString())
}

suspend fun Corvid.keys(): Keys {
    val c = api.get("/api/v3/config")["config"]
    return Keys(
        c["rtmp"]["enable"].bool(), c["rtmp"]["token"].str(),
        c["srt"]["enable"].bool(), c["srt"]["token"].str(), c["srt"]["passphrase"].str(),
    )
}

/**
 * Writes the stream keys into the server settings and reloads them (as Save in the panel):
 * the server restarts, broadcasts stop for a few seconds, and every encoder needs the new key.
 */
suspend fun Corvid.setKeys(k: Keys) {
    val config = api.get("/api/v3/config")["config"].obj() ?: throw ApiException(500, "no config")
    fun JsonObject.with(key: String, change: (JsonObject) -> JsonObject): JsonObject {
        val inner = this[key].obj() ?: JsonObject(emptyMap())
        return JsonObject(this + (key to change(inner)))
    }
    val updated = config
        .with("rtmp") { JsonObject(it + ("token" to JsonPrimitive(k.rtmpToken))) }
        .with("srt") { JsonObject(it + mapOf("token" to JsonPrimitive(k.srtToken), "passphrase" to JsonPrimitive(k.srtPassphrase))) }
    api.put("/api/v3/config", updated.toString())
    try {
        api.get("/api/v3/config/reload")
    } catch (e: ApiException) {
        // the server restarts while it answers
        if (e.code != -1) throw e
    }
}

/** A key that is hard to guess and safe in any address (letters and digits). */
fun newKey(length: Int = 24): String {
    val chars = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789"
    val r = SecureRandom()
    return (1..length).map { chars[r.nextInt(chars.length)] }.joinToString("")
}

suspend fun Corvid.accounts(): List<Account> = api.get("/api/v3/fork/users").arr().map {
    Account(it["name"].str(), it["role"].str(), it["builtin"].bool())
}

private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

suspend fun Corvid.setAccount(name: String, role: String, password: String) {
    api.put("/api/v3/fork/users/${enc(name)}", buildJsonObject {
        put("role", role)
        put("password", password)
    }.toString())
}

suspend fun Corvid.deleteAccount(name: String) {
    api.delete("/api/v3/fork/users/${enc(name)}")
}

fun JsonElement?.asText(): String = str()
