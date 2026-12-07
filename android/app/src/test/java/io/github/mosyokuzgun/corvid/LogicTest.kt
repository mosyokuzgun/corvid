package io.github.mosyokuzgun.corvid

import com.pedro.common.UrlParser
import io.github.mosyokuzgun.corvid.data.Api
import io.github.mosyokuzgun.corvid.data.ProcState
import io.github.mosyokuzgun.corvid.data.lineHealthKey
import io.github.mosyokuzgun.corvid.data.maskSecrets
import io.github.mosyokuzgun.corvid.data.onAirOf
import io.github.mosyokuzgun.corvid.data.portOf
import io.github.mosyokuzgun.corvid.data.progressOf
import io.github.mosyokuzgun.corvid.data.rtmpPublishAddress
import io.github.mosyokuzgun.corvid.data.srtPublishAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LogicTest {
    private fun st(order: String, exec: String, runtime: Double = 20.0, fps: Double = 25.0) =
        ProcState(order, exec, runtime, -1, fps, 4000.0, 1.0, "")

    @Test
    fun progress() {
        assertEquals("disconnected", progressOf(null).state)
        assertEquals("connecting", progressOf(st("start", "running", runtime = 3.0)).state)
        assertEquals("connected", progressOf(st("start", "running")).state)
        assertEquals(4000.0, progressOf(st("start", "running")).bitrate, 0.0)
        assertEquals("error", progressOf(st("start", "failed")).state)
        assertEquals(0.0, progressOf(st("start", "failed")).bitrate, 0.0)
    }

    @Test
    fun onAir() {
        // source on air
        var a = onAirOf("connected", "start", true, st("start", "running"), st("start", "running"))
        assertEquals("source", a.onair)
        assertEquals("ready", a.feeds.stream)
        // source lost, backup ready: the backup goes on air
        a = onAirOf("error", "start", true, st("start", "running"), st("start", "running"))
        assertEquals("stream", a.onair)
        assertEquals("onair", a.feeds.stream)
        assertEquals("lost", a.feeds.source)
        // backup without picture: the standby image
        a = onAirOf("error", "start", true, st("start", "running", fps = 0.0), st("start", "running"))
        assertEquals("slate", a.onair)
        assertEquals("waiting", a.feeds.stream)
        // switched off
        a = onAirOf("error", "stop", false, st("stop", "finished"), null)
        assertEquals("none", a.onair)
        assertEquals("off", a.feeds.source)
        assertEquals("off", a.feeds.stream)
        assertNull(a.feeds.slate)
    }

    @Test
    fun addresses() {
        assertEquals("srt:abc.stream", lineHealthKey("{srt,name=abc.stream,mode=request}"))
        assertEquals("rtmp:abc-backup.stream", lineHealthKey("{rtmp,name=abc-backup.stream}"))
        assertNull(lineHealthKey("rtsp://cam/1"))
        assertEquals(6000, portOf(":6000", 1))
        assertEquals(1935, portOf("0.0.0.0:1935", 1))
        assertEquals(9, portOf("", 9))

        val srt = srtPublishAddress("10.0.0.5", 6000, "abc", "k3y", "")
        assertEquals("srt://10.0.0.5:6000?mode=caller&transtype=live&streamid=abc.stream,mode:publish,token:k3y", srt)
        // what RootEncoder sends as the stream ID is what the server expects
        val parsed = UrlParser.parse(srt, arrayOf("srt"))
        assertEquals("10.0.0.5", parsed.host)
        assertEquals(6000, parsed.port)
        assertEquals("abc.stream,mode:publish,token:k3y", parsed.getQuery("streamid"))

        assertEquals("rtmp://h:1935/abc.stream", rtmpPublishAddress("h", 1935, "/", "abc", ""))
        assertEquals("rtmp://h:1935/live/abc.stream/k3y", rtmpPublishAddress("h", 1935, "/live", "abc", "k3y"))
    }

    @Test
    fun base() {
        assertEquals("http://192.168.1.5:4501", Api.normalizeBase("192.168.1.5:4501"))
        assertEquals("http://host:4501", Api.normalizeBase(" http://host:4501/ui/#/dock "))
        assertEquals("https://example.org", Api.normalizeBase("https://example.org/"))
    }

    @Test
    fun masksKeysInLogLines() {
        assertEquals("rtmps://b.rtmps.youtube.com/live2?backup=1/••••", maskSecrets("rtmps://b.rtmps.youtube.com/live2?backup=1/tefc-d62j-k27c"))
        assertEquals("[fatal] Error opening output rtmp://127.0.0.1:36093/live2/••••: Connection reset by peer",
            maskSecrets("[fatal] Error opening output rtmp://127.0.0.1:36093/live2/4681-6v2g-q2cv: Connection reset by peer"))
        assertEquals("rtmp://localhost:1935/abc.stream?token=••••", maskSecrets("rtmp://localhost:1935/abc.stream?token=s3cret"))
        assertEquals("rtmps://live-api-s.facebook.com:443/rtmp/••••", maskSecrets("rtmps://live-api-s.facebook.com:443/rtmp/FB-123-0-Abcd"))
        assertEquals("http://admin:••••@localhost:8080/memfs/a.m3u8", maskSecrets("http://admin:k23ZJr@localhost:8080/memfs/a.m3u8"))
        assertEquals("srt://h:6000?streamid=a.stream,mode:publish,token:••••", maskSecrets("srt://h:6000?streamid=a.stream,mode:publish,token:xyz"))
        assertEquals("rtmp://10.20.0.5/live", maskSecrets("rtmp://10.20.0.5/live"))
    }
}
