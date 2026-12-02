package io.github.mosyokuzgun.corvid.data

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

data class Egress(val id: String, val service: String, val name: String)

data class Channel(
    val channelid: String,
    val processId: String,
    val name: String,
    val egresses: List<Egress>,
    val fallback: Boolean,
    val recordAuto: Boolean,
    val hlsStorage: String,
)

data class RecordState(val exists: Boolean = false, val running: Boolean = false, val writing: Boolean = false, val seconds: Long = 0)

data class EgressState(val egress: Egress, val progress: Progress)

data class ChannelStatus(
    val progress: Progress,
    val onAir: OnAir,
    /** the numbers of what is on air: the backup's or the standby image's while they are */
    val stats: Progress,
    val relay: Boolean,
    val record: RecordState,
    val egresses: List<EgressState>,
    val sourceLine: LineReport?,
    val backupLine: LineReport?,
) {
    /** Something goes to the viewers (the source, the backup or the standby image). */
    val live: Boolean get() = progress.order == "start" || relay
}

data class Check(val id: String, val channel: String, val state: String, val reason: String, val detail: JsonElement?)
data class TestRun(val id: Long, val trigger: String, val started: String, val state: String, val checks: List<Check>)
data class TestStatus(
    val enabled: Boolean,
    val times: List<String>,
    val next: String,
    val running: Boolean,
    val last: TestRun?,
    val days: List<Int> = emptyList(),
)

/** role: "source" or "backup" of [channelid] */
data class PublishTarget(val label: String, val url: String, val channelid: String = "", val role: String = "", val protocol: String = "")

/**
 * What the panel does, for the app: channels, their state, connect/disconnect (with the
 * fallbacks the way the panel starts them), publications, recording, the check before
 * broadcasts and the addresses an encoder sends to.
 */
class Corvid(val api: Api) {
    var role: String = "viewer"
        private set
    val canEdit: Boolean get() = role != "viewer"
    val isAdmin: Boolean get() = role == "admin"

    private val fallbackDue = ConcurrentHashMap<String, Long>()
    private val fallbackOk = ConcurrentHashMap<String, Boolean>()
    private val stopping = ConcurrentHashMap<String, Boolean>()
    private val healthKeys = ConcurrentHashMap<String, Triple<Long, String?, String?>>()
    private var ticket: Pair<String, Long>? = null
    private var protectedPlayers: List<String> = emptyList()

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    suspend fun loadMe() {
        role = try {
            api.get("/api/v3/fork/me")["role"].str("admin")
        } catch (e: ApiException) {
            // a core without the fork's accounts: the one user is the admin
            if (e.code == 404) "admin" else throw e
        }
    }

    // ---- channels ----

    suspend fun channels(): List<Channel> {
        val list = api.get("/api/v3/process?filter=metadata").arr()
        val egresses = HashMap<String, MutableList<Egress>>()
        val ingests = ArrayList<Pair<String, JsonElement>>()
        for (p in list) {
            val id = p["id"].str()
            val ref = p["reference"].str()
            val ui = p["metadata"]["restreamer-ui"]
            val e = EGRESS_RE.find(id)
            if (e != null) {
                egresses.getOrPut(ref) { mutableListOf() }.add(Egress(id, e.groupValues[1], ui["name"].str(e.groupValues[1])))
                continue
            }
            val m = INGEST_RE.find(id) ?: continue
            if (m.groupValues[1] != ref) continue
            ingests.add(id to p)
        }
        try {
            val meta = api.get("/api/v3/metadata/restreamer-ui")
            protectedPlayers = meta["protectedPlayers"].listOfStrings()
        } catch (_: ApiException) {
        }
        return ingests.map { (id, p) ->
            val cid = p["reference"].str()
            val ui = p["metadata"]["restreamer-ui"]
            val control = ui["control"]
            Channel(
                channelid = cid,
                processId = id,
                name = ui["meta"]["name"].str().ifEmpty { cid.take(8) },
                egresses = (egresses[cid] ?: emptyList()).sortedBy { it.name.lowercase() },
                fallback = control["fallback"]["enable"].bool(),
                recordAuto = recordAuto(control["record"]),
                hlsStorage = control["hls"]["storage"].str("memfs"),
            )
        }.sortedBy { it.name.lowercase() }
    }

    private suspend fun states(channelid: String): Map<String, ProcState?> {
        val list = api.get("/api/v3/process?reference=${enc(channelid)}&filter=state").arr()
        return list.associate { it["id"].str() to ProcState.from(it["state"]) }
    }

    suspend fun status(ch: Channel): ChannelStatus {
        val states = states(ch.channelid)
        val main = states[ch.processId]
        val progress = progressOf(main)
        val relayState = states[ch.processId + RELAY_SUFFIX]
        val relay = relayState != null && (relayState.exec == "running" || relayState.order == "start")
        val stream = states[ch.processId + "_fallback"]
        val slate = states[ch.processId + "_fallback2"]
        val onAir = if (ch.fallback) onAirOf(progress.state, progress.order, relay, stream, slate)
        else onAirOf(progress.state, progress.order, false, null, null)

        var stats = progress
        val live = when (onAir.onair) {
            "stream" -> stream
            "slate" -> slate
            else -> null
        }
        if (live != null) {
            val p = progressOf(live)
            stats = p.copy(time = relayState?.runtimeSeconds ?: p.time)
        }

        val rec = states[ch.processId + RECORD_SUFFIX]
        val record = if (rec == null) RecordState() else RecordState(
            exists = true,
            running = rec.order == "start",
            writing = rec.exec == "running",
            seconds = if (rec.exec == "running") rec.runtimeSeconds.toLong() else 0,
        )

        val egresses = ch.egresses.map { EgressState(it, progressOf(states[it.id])) }
        val (source, backup) = lineHealth(ch)

        return ChannelStatus(progress, onAir, stats, relay, record, egresses, source, backup)
    }

    private suspend fun lineHealth(ch: Channel): Pair<LineReport?, LineReport?> {
        var keys = healthKeys[ch.channelid]
        if (keys == null || System.currentTimeMillis() - keys.first > 30_000) {
            suspend fun keyOf(id: String): String? = try {
                lineHealthKey(api.get("/api/v3/process/${enc(id)}?filter=config")["config"]["input"].arr().firstOrNull()["address"].str())
            } catch (_: ApiException) {
                null
            }
            keys = Triple(System.currentTimeMillis(), keyOf(ch.processId), if (ch.fallback) keyOf(ch.processId + "_fallback") else null)
            healthKeys[ch.channelid] = keys
        }
        if (keys.second == null && keys.third == null) return null to null
        val streams = try {
            api.get("/api/v3/fork/linehealth")["streams"]
        } catch (_: ApiException) {
            return null to null
        }
        return lineReport(keys.second?.let { streams[it] }) to lineReport(keys.third?.let { streams[it] })
    }

    // ---- connect / disconnect (as the panel) ----

    private suspend fun command(id: String, cmd: String): Boolean = try {
        api.put("/api/v3/process/${enc(id)}/command", buildJsonObject { put("command", cmd) }.toString())
        true
    } catch (e: ApiException) {
        if (e.code == 401 || e.code == 403) throw e
        false
    }

    private suspend fun exists(states: Map<String, ProcState?>, id: String) = states.containsKey(id)

    suspend fun connect(ch: Channel): Boolean {
        val states = states(ch.channelid)
        val ok = command(ch.processId, "start")
        if (exists(states, ch.processId + RELAY_SUFFIX)) command(ch.processId + RELAY_SUFFIX, "start")
        if (exists(states, ch.processId + RECORD_SUFFIX) && ch.recordAuto) command(ch.processId + RECORD_SUFFIX, "start")
        if (exists(states, ch.processId + WATCH_SUFFIX)) command(ch.processId + WATCH_SUFFIX, "start")
        if (exists(states, ch.processId + SNAPSHOT_SUFFIX)) command(ch.processId + SNAPSHOT_SUFFIX, "start")
        fallbackDue[ch.processId] = System.currentTimeMillis() + FALLBACK_START_WAIT_MS
        fallbackOk.remove(ch.processId)
        return ok
    }

    /**
     * Starts the backup and the standby image of a connected channel once its source is on air,
     * or when the source has not come within [FALLBACK_START_WAIT_MS]. Called while polling.
     */
    suspend fun ensureFallbacks(ch: Channel, sourceOnAir: Boolean): Boolean {
        if (!ch.fallback || !canEdit) return false
        if (fallbackOk[ch.processId] == true || stopping[ch.processId] == true) return false
        val due = fallbackDue[ch.processId]
        if (due != null && !sourceOnAir && System.currentTimeMillis() < due) return false
        val states = states(ch.channelid)
        val main = states[ch.processId]
        if (main == null || main.order != "start" || stopping[ch.processId] == true) return false
        var started = false
        for (suffix in FALLBACK_SUFFIXES) {
            val s = states[ch.processId + suffix]
            if (states.containsKey(ch.processId + suffix) && s?.order != "start") {
                command(ch.processId + suffix, "start")
                started = true
            }
        }
        fallbackDue.remove(ch.processId)
        fallbackOk[ch.processId] = true
        return started
    }

    suspend fun disconnect(ch: Channel): Boolean {
        stopping[ch.processId] = true
        try {
            fallbackOk.remove(ch.processId)
            for (e in ch.egresses) command(e.id, "stop")
            val ok = command(ch.processId, "stop")
            val states = states(ch.channelid)
            for (suffix in listOf(RECORD_SUFFIX, WATCH_SUFFIX, RELAY_SUFFIX) + FALLBACK_SUFFIXES + SNAPSHOT_SUFFIX) {
                if (states.containsKey(ch.processId + suffix)) command(ch.processId + suffix, "stop")
            }
            return ok
        } finally {
            stopping.remove(ch.processId)
        }
    }

    suspend fun setRecord(ch: Channel, on: Boolean) = command(ch.processId + RECORD_SUFFIX, if (on) "start" else "stop")

    suspend fun setEgress(e: Egress, on: Boolean) = command(e.id, if (on) "start" else "stop")

    // ---- preview ----

    /** The channel's HLS (with the panel's ticket where the player is protected) and poster. */
    suspend fun preview(ch: Channel): Pair<String, String> {
        val base = api.base
        if (ch.channelid in protectedPlayers) {
            val now = System.currentTimeMillis() / 1000
            val t = ticket
            if (t == null || t.second - now < 86_400) {
                try {
                    val r = api.get("/api/v3/fork/hlsticket")
                    ticket = r["ticket"].str() to r["expires"].long()
                } catch (_: ApiException) {
                }
            }
            ticket?.first?.takeIf { it.isNotEmpty() }?.let {
                return "$base/memfs/k/$it/${ch.channelid}.m3u8" to "$base/memfs/k/$it/${ch.channelid}.jpg"
            }
        }
        val m3u8 = if (ch.hlsStorage == "diskfs") "$base/${ch.channelid}.m3u8" else "$base/memfs/${ch.channelid}.m3u8"
        return m3u8 to "$base/memfs/${ch.channelid}.jpg"
    }

    // ---- check before broadcasts ----

    private fun run(e: JsonElement?): TestRun? {
        val o = e.obj() ?: return null
        return TestRun(
            id = o["id"].long(),
            trigger = o["trigger"].str(),
            started = o["started_at"].str(),
            state = o["state"].str(),
            checks = o["checks"].arr().map {
                Check(it["id"].str(), it["channel"].str(), it["state"].str(), it["reason"].str(), it["detail"])
            },
        )
    }

    suspend fun selfTest(): TestStatus? = try {
        val s = api.get("/api/v3/fork/selftest")
        TestStatus(
            enabled = s["schedule"]["enabled"].bool(),
            times = s["schedule"]["times"].listOfStrings(),
            next = s["next"].str(),
            running = s["running"].bool(),
            last = run(s["last"]),
            days = s["schedule"]["days"].arr().map { it.num().toInt() },
        )
    } catch (e: ApiException) {
        if (e.code == 404) null else throw e
    }

    suspend fun runSelfTest(): TestRun? = run(api.post("/api/v3/fork/selftest"))

    // ---- where an encoder sends to ----

    /**
     * The addresses this server takes each channel's source and backup at (as set up in the
     * channel: SRT or RTMP), with the stream key. Needs the server settings, which only an
     * admin can read.
     */
    suspend fun publishTargets(channels: List<Channel>): List<PublishTarget> {
        val cfg = api.get("/api/v3/config")["config"]
        val host = api.host
        val srt = cfg["srt"]
        val rtmp = cfg["rtmp"]
        val out = ArrayList<PublishTarget>()
        for (ch in channels) {
            val ids = listOf(ch.processId to "ana kaynak") + (if (ch.fallback) listOf(ch.processId + "_fallback" to "yedek") else emptyList())
            for ((id, what) in ids) {
                val role = if (what == "yedek") "backup" else "source"
                val address = try {
                    api.get("/api/v3/process/${enc(id)}?filter=config")["config"]["input"].arr().firstOrNull()["address"].str()
                } catch (_: ApiException) {
                    continue
                }
                val m = Regex("^\\{(rtmp|srt),name=([^,}]+)").find(address) ?: continue
                val name = m.groupValues[2].removeSuffix(".stream")
                if (m.groupValues[1] == "srt" && srt["enable"].bool()) {
                    out += PublishTarget(
                        "${ch.name}: $what (SRT)",
                        srtPublishAddress(host, portOf(srt["address"].str(":6000"), 6000), name, srt["token"].str(), srt["passphrase"].str()),
                        ch.channelid, role, "SRT",
                    )
                } else if (m.groupValues[1] == "rtmp" && rtmp["enable"].bool()) {
                    out += PublishTarget(
                        "${ch.name}: $what (RTMP)",
                        rtmpPublishAddress(host, portOf(rtmp["address"].str(":1935"), 1935), rtmp["app"].str("/"), name, rtmp["token"].str()),
                        ch.channelid, role, "RTMP",
                    )
                }
            }
        }
        return out
    }
}
