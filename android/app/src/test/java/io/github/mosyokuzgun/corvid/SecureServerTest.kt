package io.github.mosyokuzgun.corvid

import io.github.mosyokuzgun.corvid.data.Api
import io.github.mosyokuzgun.corvid.data.ApiException
import io.github.mosyokuzgun.corvid.data.Corvid
import io.github.mosyokuzgun.corvid.data.Tls
import io.github.mosyokuzgun.corvid.data.accounts
import io.github.mosyokuzgun.corvid.data.deleteAccount
import io.github.mosyokuzgun.corvid.data.failover
import io.github.mosyokuzgun.corvid.data.keys
import io.github.mosyokuzgun.corvid.data.setAccount
import io.github.mosyokuzgun.corvid.data.setFailover
import io.github.mosyokuzgun.corvid.data.setKeys
import io.github.mosyokuzgun.corvid.data.setSchedule
import io.github.mosyokuzgun.corvid.data.get
import io.github.mosyokuzgun.corvid.data.str
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * HTTPS with the pinned certificate and the settings the app changes, against a running
 * Corvid 1.10+ (CORVID_TEST_SERVER=host:port, CORVID_TEST_PASSWORD). Changes and restores
 * the stream keys (the server reloads): not on a server that is on air.
 */
class SecureServerTest {
    private val server = System.getenv("CORVID_TEST_SERVER") ?: ""
    private val password = System.getenv("CORVID_TEST_PASSWORD") ?: ""

    @Test
    fun pinnedAndSettings() = runBlocking {
        assumeTrue(server.isNotEmpty())
        val host = server.substringBefore(':')
        val port = server.substringAfter(':').toInt()

        val fp = Tls.probe(host, port)
        assertNotNull("the server speaks TLS on the HTTP port", fp)
        println("fingerprint $fp")

        // pinned to the right certificate
        val api = Api("https://$server", Tls.client(fp!!))
        api.login("admin", password)
        val c = Corvid(api)
        c.loadMe()
        assertTrue(c.isAdmin)
        assertEquals(fp, api.get("/api/v3/fork/tls")["fingerprint"].str())

        // pinned to another certificate: refused before anything is sent
        val wrong = Api("https://$server", Tls.client(fp.replace(fp.substring(0, 2), if (fp.startsWith("00")) "11" else "00")))
        try {
            wrong.login("admin", password)
            fail("logged in with the wrong certificate")
        } catch (e: ApiException) {
            assertEquals(-2, e.code)
        }

        // failover
        val f = c.failover()!!
        c.setFailover(7, 12)
        assertEquals(7, c.failover()!!.primary)
        assertEquals(12, c.failover()!!.fallback)
        c.setFailover(f.primary, f.fallback)

        // schedule
        c.setSchedule(true, listOf("07:45"), listOf(1, 2, 3, 4, 5))
        val st = c.selfTest()!!
        assertEquals(listOf("07:45"), st.times)
        assertEquals(listOf(1, 2, 3, 4, 5), st.days)
        c.setSchedule(false, emptyList(), (1..7).toList())

        // accounts
        c.setAccount("telefon-test", "viewer", "testtest123")
        assertTrue(c.accounts().any { it.name == "telefon-test" && it.role == "viewer" })
        c.setAccount("telefon-test", "operator", "")
        assertTrue(c.accounts().any { it.name == "telefon-test" && it.role == "operator" })
        val viewer = Api("https://$server", Tls.client(fp))
        viewer.login("telefon-test", "testtest123")
        c.deleteAccount("telefon-test")
        assertTrue(c.accounts().none { it.name == "telefon-test" })

        // stream keys: change, the server reloads, put back
        val k = c.keys()
        println("keys rtmp=${k.rtmpEnabled} srt=${k.srtEnabled}")
        c.setKeys(k.copy(srtToken = "newtoken123", srtPassphrase = "longpassphrase1"))
        var back: io.github.mosyokuzgun.corvid.data.Keys? = null
        for (i in 0 until 30) {
            delay(1000)
            try {
                api.login("admin", password)
                back = c.keys()
                break
            } catch (_: ApiException) {
            }
        }
        assertEquals("newtoken123", back!!.srtToken)
        assertEquals("longpassphrase1", back.srtPassphrase)
        c.setKeys(k)
        for (i in 0 until 30) {
            delay(1000)
            try {
                api.login("admin", password)
                if (c.keys() == k) break
            } catch (_: ApiException) {
            }
        }
        assertEquals(k, c.keys())
    }
}
