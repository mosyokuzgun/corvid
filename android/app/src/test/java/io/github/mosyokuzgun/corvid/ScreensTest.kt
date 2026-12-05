package io.github.mosyokuzgun.corvid

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.mosyokuzgun.corvid.data.Channel
import io.github.mosyokuzgun.corvid.data.ChannelStatus
import io.github.mosyokuzgun.corvid.data.Check
import io.github.mosyokuzgun.corvid.data.Egress
import io.github.mosyokuzgun.corvid.data.EgressState
import io.github.mosyokuzgun.corvid.data.LineReport
import io.github.mosyokuzgun.corvid.data.ProcState
import io.github.mosyokuzgun.corvid.data.RecordState
import io.github.mosyokuzgun.corvid.data.TestRun
import io.github.mosyokuzgun.corvid.data.TestStatus
import io.github.mosyokuzgun.corvid.data.onAirOf
import io.github.mosyokuzgun.corvid.data.progressOf
import io.github.mosyokuzgun.corvid.ui.ChannelBody
import io.github.mosyokuzgun.corvid.ui.ChannelList
import io.github.mosyokuzgun.corvid.ui.CheckBody
import io.github.mosyokuzgun.corvid.ui.CorvidTheme
import kotlinx.serialization.json.Json
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Pictures of the screens with sample data: ./gradlew recordRoborazziDebug (build/outputs/roborazzi). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-night-xxhdpi")
class ScreensTest {
    @get:Rule val rule = createComposeRule()

    private fun st(order: String, exec: String, fps: Double = 25.0) = ProcState(order, exec, 3725.0, -1, fps, 5980.0, 1.0, "")

    private val yt = Egress("restreamer-ui:egress:youtube:1", "youtube", "YouTube")
    private val fb = Egress("restreamer-ui:egress:facebook:2", "facebook", "Facebook")
    private val master = Channel("aaaa", "restreamer-ui:ingest:aaaa", "Master", listOf(fb, yt), true, false, "memfs")
    private val vertical = Channel("bbbb", "restreamer-ui:ingest:bbbb", "Dikey", listOf(), true, false, "memfs")

    private fun onBackup(): ChannelStatus {
        val src = st("start", "failed")
        val p = progressOf(src)
        val stream = st("start", "running")
        val oa = onAirOf(p.state, p.order, true, stream, st("start", "running"))
        return ChannelStatus(
            p, oa, progressOf(stream), true, RecordState(true, true, true, 120),
            listOf(EgressState(yt, progressOf(st("start", "running"))), EgressState(fb, progressOf(st("stop", "finished")))),
            LineReport(false, "bad", 3, 5, 12.0, 4.0), LineReport(true, "unstable", 1, 2, 0.0, 30.0),
        )
    }

    private fun onSource(): ChannelStatus {
        val p = progressOf(st("start", "running"))
        val oa = onAirOf(p.state, p.order, true, st("start", "running"), st("start", "running"))
        return ChannelStatus(p, oa, p, true, RecordState(), emptyList(), LineReport(true, "good", 0, 0, 0.0, -1.0), null)
    }

    @Test
    fun channels() {
        rule.setContent {
            CorvidTheme {
                androidx.compose.material3.Surface(color = io.github.mosyokuzgun.corvid.ui.Surround) {
                    ChannelList(listOf(vertical, master), mapOf("aaaa" to onBackup(), "bbbb" to onSource()), emptyMap(), 0, "", PaddingValues(), false, {}, {}, {})
                }
            }
        }
        rule.onRoot().captureRoboImage("build/screens/channels.png")
    }

    @Test
    fun channel() {
        rule.setContent {
            CorvidTheme { ChannelBody(master, onBackup(), true, "", false, "", {}, {}, {}, {}, { _, _ -> }) }
        }
        rule.onRoot().captureRoboImage("build/screens/channel.png")
    }

    @Test
    fun publish() {
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<CorvidApp>()
        val vm = io.github.mosyokuzgun.corvid.ui.AppViewModel(app)
        rule.setContent {
            CorvidTheme {
                androidx.compose.material3.Surface(color = io.github.mosyokuzgun.corvid.ui.Surround) {
                    io.github.mosyokuzgun.corvid.ui.PublishScreen(vm, PaddingValues())
                }
            }
        }
        rule.onRoot().captureRoboImage("build/screens/publish.png")
    }

    @Test
    @org.robolectric.annotation.Config(qualifiers = "w411dp-h2200dp")
    fun encoder() {
        rule.setContent {
            CorvidTheme {
                io.github.mosyokuzgun.corvid.ui.EncoderScreen(
                    io.github.mosyokuzgun.corvid.stream.EncoderSettings(videoKbps = 4500, fps = 60),
                    io.github.mosyokuzgun.corvid.stream.VideoInput.CAMERA_BACK,
                ) {}
            }
        }
        rule.onRoot().captureRoboImage("build/screens/encoder.png")
    }

    @Test
    @org.robolectric.annotation.Config(qualifiers = "w891dp-h411dp-land")
    fun publishLandscape() {
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<CorvidApp>()
        val vm = io.github.mosyokuzgun.corvid.ui.AppViewModel(app)
        rule.setContent { CorvidTheme { io.github.mosyokuzgun.corvid.ui.PublishScreen(vm, PaddingValues()) } }
        rule.onRoot().captureRoboImage("build/screens/publish-land.png")
    }

    @Test
    fun login() {
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<CorvidApp>()
        val vm = io.github.mosyokuzgun.corvid.ui.AppViewModel(app)
        rule.setContent {
            CorvidTheme {
                androidx.compose.material3.Surface(color = io.github.mosyokuzgun.corvid.ui.Surround) {
                    io.github.mosyokuzgun.corvid.ui.LoginScreen(vm)
                }
            }
        }
        rule.onRoot().captureRoboImage("build/screens/login.png")
    }

    @Test
    fun check() {
        val d = Json.parseToJsonElement("""{"name":"NVIDIA GeForce GTX 1050","temperature":41,"ms":2300,"free":120000000000,"gaps":4,"drops":2}""")
        val run = TestRun(
            7, "schedule", "2026-11-30T05:30:00Z", "fail",
            listOf(
                Check("gpu", "", "ok", "encoded", d),
                Check("disk", "", "ok", "", d),
                Check("keys", "", "warn", "nokey", Json.parseToJsonElement("""{"servers":["srt"]}""")),
                Check("source", "Master", "skip", "idle", d),
                Check("backup", "Master", "warn", "unstable", d),
                Check("slate", "Master", "fail", "missing", d),
            ),
        )
        rule.setContent {
            CorvidTheme {
                androidx.compose.material3.Surface(color = io.github.mosyokuzgun.corvid.ui.Surround) {
                    CheckBody(TestStatus(true, listOf("08:30"), "2026-12-01T05:30:00Z", false, run), false, false, "", true, PaddingValues(), {}, {})
                }
            }
        }
        rule.onRoot().captureRoboImage("build/screens/check.png")
    }
}
