package io.github.mosyokuzgun.corvid.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.SystemClock
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.SurfaceView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FlashlightOff
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import io.github.mosyokuzgun.corvid.CorvidApp
import io.github.mosyokuzgun.corvid.data.ApiException
import io.github.mosyokuzgun.corvid.data.ChannelStatus
import io.github.mosyokuzgun.corvid.data.LineReport
import io.github.mosyokuzgun.corvid.data.PublishTarget
import io.github.mosyokuzgun.corvid.stream.AudioInput
import io.github.mosyokuzgun.corvid.stream.PublishState
import io.github.mosyokuzgun.corvid.stream.Publisher
import io.github.mosyokuzgun.corvid.stream.EncoderSettings
import io.github.mosyokuzgun.corvid.stream.StreamService
import io.github.mosyokuzgun.corvid.stream.VideoInput
import kotlinx.coroutines.delay
import java.util.Locale

private const val MANUAL = "__manual__"

private fun usbText(s: String): String? = when {
    s.isEmpty() || s == "open" -> null
    s == "waiting" -> "USB kartı telefona takın"
    s == "attached" -> "Kart bulundu, izin bekleniyor…"
    s == "denied" -> "USB izni verilmedi. Kartı çıkarıp takın, izni onaylayın."
    s == "detached" -> "Kart çıkarıldı"
    s == "closed" -> "Kart kapandı"
    s.startsWith("error:") -> "Kart açılamadı: " + s.removePrefix("error:")
    else -> null
}

private fun phaseWord(p: PublishState): String = when (p.phase) {
    "connecting" -> "BAĞLANIYOR"
    "live" -> "CANLI"
    "retrying" -> "YENİDEN BAĞLANIYOR"
    "failed" -> "BAĞLANAMADI"
    else -> "HAZIR"
}

private fun phaseColor(p: PublishState): Color = when (p.phase) {
    "live" -> Tally.fault // red, like a camera's tally while recording
    "connecting", "retrying" -> Tally.standby
    "failed" -> Tally.fault
    else -> Tally.off
}

private fun videoWord(v: VideoInput) = when (v) {
    VideoInput.CAMERA_BACK -> "Arka kamera"
    VideoInput.CAMERA_FRONT -> "Ön kamera"
    VideoInput.USB -> "USB kart"
}

private fun audioWord(a: AudioInput) = when (a) {
    AudioInput.AUTO -> "Otomatik"
    AudioInput.PHONE -> "Telefon mikrofonu"
    AudioInput.USB -> "USB ses"
    AudioInput.NONE -> "Ses yok"
}

/** What Corvid itself sees of what this phone sends (from the channel's line quality). */
private data class ServerView(val title: String, val color: Color, val detail: String?)

private fun serverView(target: PublishTarget?, s: ChannelStatus?, p: PublishState): ServerView? {
    if (target == null || target.channelid.isEmpty() || s == null) return null
    val line: LineReport? = if (target.role == "backup") s.backupLine else s.sourceLine
    val onAirHere = (target.role == "backup" && s.onAir.onair == "stream") || (target.role == "source" && s.onAir.onair == "source")
    val sending = p.phase == "live" || p.phase == "retrying"
    return when {
        !sending && line?.connected == true -> ServerView(
            "Bu adrese şu an başka bir gönderen bağlı",
            Tally.standby,
            "Örneğin OBS. Aynı adrese iki gönderen olmaz: " + (if (target.role == "source") "yedeğe gönderin ya da önce ötekini kapatın." else "önce ötekini kapatın."),
        )
        !sending -> null
        line == null || !line.connected -> ServerView("Corvid henüz almıyor", Tally.standby, "Bağlantı kurulunca burada görünür.")
        else -> ServerView(
            "Corvid alıyor: " + (lineWord(line) ?: "").lowercase(),
            lineColor(line),
            when {
                onAirHere -> "İzleyiciler şu an bu yayını görüyor."
                target.role == "backup" -> "Yedek olarak hazır: ana kaynak kesilirse izleyiciler buna geçer."
                s.progress.order != "start" -> "Kanal kapalı: izleyicilere gitmesi için kanalı bağlayın."
                else -> null
            },
        )
    }
}

@Composable
fun PublishScreen(vm: AppViewModel, padding: PaddingValues) {
    val context = LocalContext.current
    val app = context.applicationContext as CorvidApp
    val publisher = app.publisher
    val session = app.session
    val state by publisher.state.collectAsState()
    val corvid = vm.corvid

    var video by remember { mutableStateOf(VideoInput.valueOf(session.getString("video", VideoInput.CAMERA_BACK.name))) }
    var audio by remember { mutableStateOf(AudioInput.valueOf(session.getString("audio", AudioInput.AUTO.name))) }
    var enc by remember { mutableStateOf(EncoderSettings.decode(session.getString("encoder", ""))) }
    var editing by remember { mutableStateOf(false) }
    var targets by remember { mutableStateOf<List<PublishTarget>>(emptyList()) }
    var target by remember { mutableStateOf(session.getString("target", MANUAL)) }
    var manual by remember { mutableStateOf(session.getString("url", "")) }
    var error by remember { mutableStateOf("") }
    var granted by remember { mutableStateOf(false) }
    var sheet by remember { mutableStateOf<String?>(null) }
    var channelStatus by remember { mutableStateOf<ChannelStatus?>(null) }

    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    val needed = buildList {
        if (video != VideoInput.USB) add(Manifest.permission.CAMERA)
        if (audio != AudioInput.NONE) add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
    }
    fun check() = needed.filter { it != Manifest.permission.POST_NOTIFICATIONS }
        .all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        granted = check()
        if (!granted) error = "Kamera ve mikrofon izni olmadan yayın yapılamaz. Ayarlar → Uygulamalar → Corvid → İzinler."
    }
    LaunchedEffect(video, audio) {
        granted = check()
        if (!granted) ask.launch(needed.toTypedArray())
    }

    // the phone held upright sends an upright (9:16) picture, held sideways a 16:9 one
    val orientation = LocalConfiguration.current.orientation
    LaunchedEffect(granted, video, audio, enc, orientation) {
        if (!granted || publisher.streaming) return@LaunchedEffect
        error = publisher.configure(video, audio, enc) ?: ""
        session.putString("video", video.name)
        session.putString("audio", audio.name)
        session.putString("encoder", EncoderSettings.encode(enc))
        delay(800)
        publisher.readZoom()
    }

    LaunchedEffect(corvid, vm.channels) {
        if (corvid == null || !corvid.isAdmin) return@LaunchedEffect
        try {
            targets = corvid.publishTargets(vm.channels)
        } catch (_: ApiException) {
        }
    }

    val chosen = targets.firstOrNull { it.url == target }
    val url = chosen?.url ?: manual

    // what the server sees of the chosen channel
    LaunchedEffect(chosen?.channelid) {
        channelStatus = null
        val ch = vm.channels.firstOrNull { it.channelid == chosen?.channelid } ?: return@LaunchedEffect
        while (true) {
            try {
                channelStatus = corvid?.status(ch)
            } catch (_: ApiException) {
            }
            delay(3000)
        }
    }

    LaunchedEffect(state.phase) {
        if (state.phase == "idle" || state.phase == "failed") StreamService.stop(context)
    }

    val sending = state.phase in listOf("connecting", "live", "retrying")

    // phone camera: the screen (and so the picture) is held landscape or portrait, even with the
    // phone's auto-rotate off; while sending, it never turns (the picture's shape is fixed)
    val activity = context as? android.app.Activity
    DisposableEffect(enc.orientation, video, sending) {
        activity?.requestedOrientation = when {
            video != VideoInput.USB && enc.orientation == "landscape" -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            video != VideoInput.USB && enc.orientation == "portrait" -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            sending -> ActivityInfo.SCREEN_ORIENTATION_LOCKED
            else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        onDispose { activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    }
    val usbReady = video != VideoInput.USB || state.usb == "open"
    val controls = Controls(
        canStart = granted && url.isNotBlank() && usbReady,
        start = {
            error = ""
            session.putString("target", target)
            session.putString("url", manual)
            StreamService.start(context)
            publisher.start(url)?.let {
                error = it
                StreamService.stop(context)
            }
        },
        stop = { publisher.stop() },
    )
    val server = serverView(chosen, channelStatus, state)

    if (editing) {
        EncoderScreen(enc, video) {
            enc = it
            editing = false
        }
        return
    }
    val landscape = orientation == Configuration.ORIENTATION_LANDSCAPE

    if (landscape) {
        // full screen, like a camera: picture everywhere, controls on the side
        // (kept clear of the navigation bar and the camera cutout)
        Row(
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout)),
        ) {
            Box(Modifier.weight(1f).fillMaxHeight()) {
                Preview(publisher, state, video, granted, sending, Modifier.fillMaxSize())
                if (server != null) {
                    ServerLine(
                        server,
                        Modifier.align(Alignment.BottomStart).padding(16.dp).background(Color(0xB3000000), RoundedCornerShape(10.dp)).padding(10.dp),
                    )
                }
            }
            Column(
                Modifier.fillMaxHeight().padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                MuteButton(state, audio) { publisher.toggleMute() }
                RecordButton(sending, controls)
                FilledTonalIconButton(onClick = { sheet = "all" }, enabled = !sending) { Icon(Icons.Filled.Tune, contentDescription = "Kaynak ve hedef") }
                FilledTonalIconButton(onClick = { editing = true }, enabled = !sending) { Icon(Icons.Filled.Settings, contentDescription = "Yayın ayarları") }
            }
        }
    } else {
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val upright = video != VideoInput.USB
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Preview(
                    publisher, state, video, granted, sending,
                    (if (upright) Modifier.heightIn(max = 440.dp).aspectRatio(9f / 16f, matchHeightConstraintsFirst = true) else Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                        .clip(RoundedCornerShape(14.dp)),
                )
            }

            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    MuteButton(state, audio) { publisher.toggleMute() }
                    RecordButton(sending, controls)
                    Spacer(Modifier.size(48.dp))
                }
            }
            if (!sending && !usbReady) Muted("Yayın, kart görüntü verince başlatılabilir.", Modifier.align(Alignment.CenterHorizontally))
            if (!sending && url.isBlank()) Muted("Önce nereye gönderileceğini seçin.", Modifier.align(Alignment.CenterHorizontally))

            if (server != null) Card { ServerLine(server) }
            if (sending || state.phase == "failed") Card { LiveStats(state) }
            if (error.isNotEmpty()) Text(error, color = Tally.faultText)

            Card {
                SettingRow("Nereye", chosen?.label ?: if (manual.isNotBlank()) "Elle girilen adres" else "Seçilmedi", !sending) { sheet = "target" }
                SettingRow("Görüntü", videoWord(video) + (if (state.usbDevice.isNotEmpty()) ", ${state.usbDevice}" else ""), !sending) { sheet = "video" }
                SettingRow("Video", enc.summary(), !sending) { editing = true }
                SettingRow(
                    "Ses",
                    audioWord(audio) + when (state.audioDevice) {
                        "usb" -> ": kartın sesi"
                        "phone-fallback" -> if (state.usb == "open") ": kartta ses yok, telefon mikrofonu" else ""
                        else -> ""
                    } + (if (audio != AudioInput.NONE) "\n" + enc.audioSummary() else ""),
                    !sending,
                ) { sheet = "audio" }
                SettingRow(
                    "Bağlantı",
                    (if (enc.adaptive) "Otomatik bit hızı" else "Sabit bit hızı") + (if (url.startsWith("srt")) " · SRT gecikmesi ${enc.srtLatencyMs} ms" else ""),
                    !sending,
                ) { editing = true }
                if (publisher.encoderName.isNotEmpty()) Muted("Kodlayıcı: ${publisher.encoderName}" + if (enc.hardware) " (donanım)" else " (yazılım)")
                if (video != VideoInput.USB) {
                    SettingRow("Yön", when (enc.orientation) { "landscape" -> "Yatay (16:9)"; "portrait" -> "Dikey (9:16)"; else -> "Telefon nasıl tutulursa" }, !sending) {
                        enc = enc.copy(orientation = when (enc.orientation) { "landscape" -> "portrait"; "portrait" -> "auto"; else -> "landscape" })
                    }
                }
            }
        }
    }

    sheet?.let { which ->
        SettingsSheet(
            which, video, audio, targets, target, manual, corvid?.isAdmin == true,
            onVideo = { video = it }, onAudio = { audio = it },
            onTarget = { target = it }, onManual = { manual = it },
            close = { sheet = null },
        )
    }
}

private class Controls(val canStart: Boolean, val start: () -> Unit, val stop: () -> Unit)

/** The big round button: a red dot to start, a red square to stop. */
@Composable
private fun RecordButton(sending: Boolean, c: Controls) {
    val enabled = c.canStart || sending
    Box(
        Modifier
            .size(76.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = if (enabled) 1f else 0.35f), CircleShape)
            .padding(5.dp)
            .background(Surround, CircleShape)
            .clickable(enabled = enabled, onClickLabel = if (sending) "Yayını durdur" else "Yayını başlat") {
                if (sending) c.stop() else c.start()
            },
        contentAlignment = Alignment.Center,
    ) {
        if (sending) {
            Box(Modifier.size(28.dp).background(Tally.fault, RoundedCornerShape(6.dp)))
        } else {
            Box(Modifier.size(56.dp).background(if (c.canStart) Tally.fault else Tally.off, CircleShape))
        }
    }
}

@Composable
private fun MuteButton(state: PublishState, audio: AudioInput, toggle: () -> Unit) {
    if (audio == AudioInput.NONE) {
        Spacer(Modifier.size(48.dp))
        return
    }
    FilledTonalIconButton(
        onClick = toggle,
        modifier = Modifier.size(48.dp),
        colors = if (state.muted) {
            IconButtonDefaults.filledTonalIconButtonColors(containerColor = Tally.fault, contentColor = Color.White)
        } else {
            IconButtonDefaults.filledTonalIconButtonColors()
        },
    ) {
        Icon(if (state.muted) Icons.Filled.MicOff else Icons.Filled.Mic, contentDescription = if (state.muted) "Sesi aç" else "Sesi kapat")
    }
}

@SuppressLint("ClickableViewAccessibility")
@Composable
private fun Preview(publisher: Publisher, state: PublishState, video: VideoInput, granted: Boolean, sending: Boolean, modifier: Modifier) {
    val level by publisher.level.collectAsState()
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(state.phase) {
        while (state.phase == "live" || state.phase == "retrying") {
            now = SystemClock.elapsedRealtime()
            delay(1000)
        }
    }
    Box(modifier.background(Color.Black)) {
        if (granted) {
            AndroidView(
                factory = { ctx ->
                    SurfaceView(ctx).also { v ->
                        publisher.attach(v)
                        // pinch to zoom, tap to focus (phone cameras)
                        val scale = ScaleGestureDetector(ctx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                            override fun onScale(d: ScaleGestureDetector): Boolean {
                                publisher.setZoom(publisher.state.value.zoom * d.scaleFactor)
                                return true
                            }
                        })
                        v.setOnTouchListener { touched, e ->
                            scale.onTouchEvent(e)
                            if (e.action == MotionEvent.ACTION_UP && !scale.isInProgress && e.pointerCount == 1) publisher.tapToFocus(touched, e)
                            true
                        }
                    }
                },
                onRelease = { v -> publisher.detach(v) },
                modifier = Modifier.fillMaxSize(),
            )
        }
        usbText(if (video == VideoInput.USB) state.usb else "")?.let {
            Text(it, Modifier.align(Alignment.Center).padding(24.dp), color = Color.White, style = MaterialTheme.typography.bodyLarge)
        }
        // the state, like a camera's tally light
        Row(
            Modifier
                .align(Alignment.TopStart)
                .padding(10.dp)
                .background(Color(0xB3000000), RoundedCornerShape(50))
                .padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Dot(phaseColor(state), 9.dp)
            Text(phaseWord(state), color = Color.White, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            if (state.phase == "live" && state.since > 0) {
                Text(duration((now - state.since) / 1000.0), color = Color.White, style = MaterialTheme.typography.labelLarge)
            }
        }
        if (video != VideoInput.USB) {
            Column(Modifier.align(Alignment.TopEnd).padding(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (!sending) {
                    HudButton({ publisher.switchCamera() }) { Icon(Icons.Filled.Cameraswitch, contentDescription = "Kamerayı çevir", tint = Color.White) }
                }
                HudButton({ publisher.toggleTorch() }) {
                    Icon(
                        if (state.torch) Icons.Filled.FlashlightOn else Icons.Filled.FlashlightOff,
                        contentDescription = if (state.torch) "Işığı kapat" else "Işığı aç",
                        tint = Color.White,
                    )
                }
            }
            if (state.zoom > 1.01f) {
                Text(
                    String.format(Locale.ROOT, "%.1f×", state.zoom),
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(10.dp)
                        .background(Color(0xB3000000), RoundedCornerShape(50))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
        if (state.preview) LevelMeter(level, state.muted, Modifier.align(Alignment.BottomStart).padding(10.dp))
    }
}

@Composable
private fun HudButton(onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier.size(42.dp).clip(CircleShape).background(Color(0xB3000000)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** The sound level as a bar: green, amber near the top, red when it clips. */
@Composable
private fun LevelMeter(level: Float, muted: Boolean, modifier: Modifier) {
    val db = if (level <= 0.00001f) -60f else (20 * kotlin.math.log10(level)).coerceIn(-60f, 0f)
    val fill = (db + 60f) / 60f
    Row(
        modifier.background(Color(0xB3000000), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            if (muted) Icons.Filled.MicOff else Icons.Filled.Mic,
            contentDescription = null,
            tint = if (muted) Tally.faultText else Color.White,
            modifier = Modifier.size(16.dp),
        )
        Box(Modifier.width(110.dp).height(6.dp).background(Color(0x33FFFFFF), RoundedCornerShape(3.dp))) {
            if (!muted) {
                Box(
                    Modifier.fillMaxHeight().fillMaxWidth(fill).background(
                        when {
                            db > -1f -> Tally.fault
                            db > -9f -> Tally.standby
                            else -> Tally.live
                        },
                        RoundedCornerShape(3.dp),
                    ),
                )
            }
        }
    }
}

@Composable
private fun ServerLine(v: ServerView, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.padding(top = 6.dp)) { Dot(v.color) }
        Column {
            Text(v.title, fontWeight = FontWeight.SemiBold, color = Color.White)
            v.detail?.let { Muted(it) }
        }
    }
}

@Composable
private fun LiveStats(s: PublishState) {
    Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        Stat(number(s.kbps.toDouble()), "kbit/s giden")
        Stat("${s.targetKbps}", "kbit/s hedef")
        Stat("${s.reconnects}", "kopma")
    }
    if (s.targetKbps in 1 until s.maxKbps) {
        Muted(
            "Hat ${s.maxKbps} kbit/s'yi taşımıyor; kalite otomatik düşürüldü. Daha iyi bir ağa geçin ya da kaliteyi düşürün.",
            color = Tally.standby,
        )
    }
    if (s.phase == "retrying" || s.phase == "failed") {
        Muted(if (s.message.isNotEmpty()) "Sebep: ${s.message}" else "Bağlantı koptu.", color = Tally.faultText)
    }
}

@Composable
private fun Stat(value: String, label: String) {
    Column {
        Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        Muted(label)
    }
}

@Composable
private fun SettingRow(label: String, value: String, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Muted(label, Modifier.width(72.dp))
        Text(
            value,
            Modifier.weight(1f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (enabled) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsSheet(
    which: String,
    video: VideoInput,
    audio: AudioInput,
    targets: List<PublishTarget>,
    target: String,
    manual: String,
    isAdmin: Boolean,
    onVideo: (VideoInput) -> Unit,
    onAudio: (AudioInput) -> Unit,
    onTarget: (String) -> Unit,
    onManual: (String) -> Unit,
    close: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = close, containerColor = Paper) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val all = which == "all"
            if (all || which == "target") {
                SectionTitle("Nereye")
                targets.forEach { t ->
                    Option(t.label, if (t.role == "backup") "Ana kaynak kesilince izleyiciler buna geçer" else "Kanalın ana kaynağı", target == t.url) {
                        onTarget(t.url)
                        if (!all) close()
                    }
                }
                val isManual = targets.none { it.url == target }
                Option("Adresi elle gir", null, isManual) { onTarget(MANUAL) }
                if (isManual) {
                    OutlinedTextField(manual, onManual, label = { Text("srt://… ya da rtmp://…") }, modifier = Modifier.fillMaxWidth())
                    Muted(
                        if (isAdmin) "Kanalın adresi panelde kanalın kaynak ayarlarında (OBS için gösterilen adres) bulunur."
                        else "Kanalların adresleri yalnızca yönetici hesabında listelenir. Adresi panelden kopyalayıp buraya yapıştırın.",
                    )
                    if (!all) TextButton(onClick = close) { Text("Tamam") }
                }
            }
            if (all || which == "video") {
                SectionTitle("Görüntü")
                listOf(
                    VideoInput.CAMERA_BACK to null,
                    VideoInput.CAMERA_FRONT to null,
                    VideoInput.USB to "HDMI → USB capture kart ya da USB kamera (UVC). Telefon OTG desteklemeli.",
                ).forEach { (v, d) ->
                    Option(videoWord(v), d, video == v) {
                        onVideo(v)
                        if (!all) close()
                    }
                }
            }
            if (all || which == "audio") {
                SectionTitle("Ses")
                listOf(
                    AudioInput.AUTO to "USB kartta kartın sesi, kamerada telefon mikrofonu",
                    AudioInput.PHONE to null,
                    AudioInput.USB to "USB mikrofon ya da kartın sesi",
                    AudioInput.NONE to null,
                ).forEach { (a, d) ->
                    Option(audioWord(a), d, audio == a) {
                        onAudio(a)
                        if (!all) close()
                    }
                }
            }
        }
    }
}

@Composable
private fun Option(title: String, detail: String?, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
            if (selected) Icon(Icons.Filled.Check, contentDescription = "Seçili", tint = Tally.live)
        }
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
            detail?.let { Muted(it) }
        }
    }
}
