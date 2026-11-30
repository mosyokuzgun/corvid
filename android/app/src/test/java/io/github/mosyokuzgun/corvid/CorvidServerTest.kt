package io.github.mosyokuzgun.corvid

import io.github.mosyokuzgun.corvid.data.Api
import io.github.mosyokuzgun.corvid.data.Corvid
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Against a running Corvid: CORVID_TEST_SERVER=127.0.0.1:4501 CORVID_TEST_USER=admin
 * CORVID_TEST_PASSWORD=... ./gradlew test. Skipped without them. Connects and disconnects the
 * first channel: not for a server that is on air.
 */
class CorvidServerTest {
    private val server = System.getenv("CORVID_TEST_SERVER") ?: ""

    @Test
    fun againstServer() = runBlocking {
        assumeTrue(server.isNotEmpty())
        val api = Api(server)
        api.login(System.getenv("CORVID_TEST_USER") ?: "admin", System.getenv("CORVID_TEST_PASSWORD") ?: "")
        val c = Corvid(api)
        c.loadMe()
        assertEquals("admin", c.role)

        val channels = c.channels()
        assertTrue(channels.isNotEmpty())
        val ch = channels.first()
        println("channel ${ch.name} fallback=${ch.fallback} egresses=${ch.egresses.map { it.name }}")

        val targets = c.publishTargets(channels)
        targets.forEach { println("target ${it.label}: ${it.url}") }
        assertTrue(targets.any { it.url.contains("streamid=${ch.channelid}.stream,mode:publish") || it.url.endsWith("${ch.channelid}.stream") })

        val (hls, poster) = c.preview(ch)
        println("preview $hls $poster")

        val test = c.selfTest()
        assertNotNull(test)
        println("selftest last=${test?.last?.state} enabled=${test?.enabled}")

        c.disconnect(ch)
        delay(1500)
        var s = c.status(ch)
        assertEquals("stop", s.progress.order)
        assertEquals("none", s.onAir.onair)
        assertTrue(!s.relay)

        c.connect(ch)
        delay(1500)
        s = c.status(ch)
        assertEquals("start", s.progress.order)
        println("after connect: ${s.progress.state} onair=${s.onAir.onair} feeds=${s.onAir.feeds} relay=${s.relay}")
        // the source does not come (nobody sends in the test): after the wait the fallbacks start
        var started = false
        for (i in 0 until 30) {
            if (c.ensureFallbacks(ch, s.progress.state == "connected")) {
                started = true
                break
            }
            delay(1000)
            s = c.status(ch)
        }
        if (ch.fallback) assertTrue(started)
        delay(15000)
        s = c.status(ch)
        println("later: ${s.progress.state} onair=${s.onAir.onair} feeds=${s.onAir.feeds} line=${s.sourceLine} ${s.backupLine}")
    }
}
