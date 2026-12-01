package io.github.mosyokuzgun.corvid

import io.github.mosyokuzgun.corvid.data.Api
import io.github.mosyokuzgun.corvid.data.Corvid
import io.github.mosyokuzgun.corvid.data.Egress
import io.github.mosyokuzgun.corvid.data.Tls
import io.github.mosyokuzgun.corvid.data.arr
import io.github.mosyokuzgun.corvid.data.channelInfo
import io.github.mosyokuzgun.corvid.data.channelLog
import io.github.mosyokuzgun.corvid.data.deleteEgress
import io.github.mosyokuzgun.corvid.data.egressInfo
import io.github.mosyokuzgun.corvid.data.get
import io.github.mosyokuzgun.corvid.data.renameEgress
import io.github.mosyokuzgun.corvid.data.replaceSlate
import io.github.mosyokuzgun.corvid.data.serverLog
import io.github.mosyokuzgun.corvid.data.setChannelInfo
import io.github.mosyokuzgun.corvid.data.setEgressField
import io.github.mosyokuzgun.corvid.data.setRecordAuto
import io.github.mosyokuzgun.corvid.data.str
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Channel and publication changes against a running Corvid (CORVID_TEST_SERVER, CORVID_TEST_PASSWORD). */
class EditServerTest {
    private val server = System.getenv("CORVID_TEST_SERVER") ?: ""

    @Test
    fun edits() = runBlocking {
        assumeTrue(server.isNotEmpty())
        val host = server.substringBefore(':')
        val port = server.substringAfter(':').toInt()
        val fp = Tls.probe(host, port)!!
        val api = Api("https://$server", Tls.client(fp))
        api.login("admin", System.getenv("CORVID_TEST_PASSWORD") ?: "")
        val c = Corvid(api)
        c.loadMe()
        val ch = c.channels().first()

        // channel name and description
        val before = c.channelInfo(ch)
        c.setChannelInfo(ch, "Master test", "açıklama")
        assertEquals("Master test", c.channelInfo(ch).name)
        assertEquals("açıklama", c.channelInfo(ch).description)
        c.setChannelInfo(ch, before.name, before.description)
        c.setRecordAuto(ch, true)
        assertTrue(c.channelInfo(ch).recordAuto)
        c.setRecordAuto(ch, before.recordAuto)

        // a YouTube publication as the panel stores it
        val id = "restreamer-ui:egress:youtube:11111111-2222-3333-4444-555555555555"
        try { api.delete("/api/v3/process/$id") } catch (_: Exception) {}
        api.post("/api/v3/process", """{"id":"$id","reference":"${ch.channelid}","autostart":false,
            "input":[{"id":"input_0","address":"{memfs}/${ch.channelid}.m3u8","options":[]}],
            "output":[{"id":"output_0","address":"rtmp://a.rtmp.youtube.com/live2/abcd-efgh-ijkl","options":["-f","flv"]},
                      {"id":"output_1","address":"rtmp://b.rtmp.youtube.com/live2?backup=1/abcd-efgh-ijkl","options":["-f","flv"]}],
            "options":[]}""")
        api.put("/api/v3/process/$id/metadata/restreamer-ui", """{"name":"YouTube","version":"1.14.0",
            "settings":{"mode":"rtmp","stream_key":"abcd-efgh-ijkl","primary":true,"backup":true},
            "outputs":[{"address":"rtmp://a.rtmp.youtube.com/live2/abcd-efgh-ijkl","options":["-f","flv"]}],
            "control":{}}""")
        val e = Egress(id, "youtube", "YouTube")
        val info = c.egressInfo(e)
        assertEquals(1, info.fields.size)
        assertEquals("stream_key", info.fields[0].key)
        assertTrue(info.fields[0].secret)

        c.setEgressField(e, info.fields[0], "zzzz-yyyy-xxxx")
        val cfg = api.get("/api/v3/process/$id?filter=config")["config"]["output"].arr().map { it["address"].str() }
        assertEquals(listOf("rtmp://a.rtmp.youtube.com/live2/zzzz-yyyy-xxxx", "rtmp://b.rtmp.youtube.com/live2?backup=1/zzzz-yyyy-xxxx"), cfg)
        val meta = api.get("/api/v3/process/$id/metadata/restreamer-ui")
        assertEquals("zzzz-yyyy-xxxx", meta["settings"]["stream_key"].str())
        assertEquals("rtmp://a.rtmp.youtube.com/live2/zzzz-yyyy-xxxx", meta["outputs"].arr()[0]["address"].str())
        assertEquals("1.14.0", meta["version"].str())

        c.renameEgress(e, "YouTube ana")
        assertEquals("YouTube ana", c.egressInfo(e).name)
        c.deleteEgress(e)
        assertTrue(c.channels().first().egresses.none { it.id == id })

        // the standby image: a file is written and the process restarted
        c.replaceSlate(ch) { png -> if (png) java.io.File("/tmp/slate-test.png").readBytes() else java.io.File("/tmp/slate-test.jpg").readBytes() }

        println("log lines ${c.channelLog(ch).size}, server ${c.serverLog().size}")
        println(c.channelLog(ch).take(3))
    }
}
