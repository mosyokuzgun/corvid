package io.github.mosyokuzgun.corvid.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.view.SurfaceView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import io.github.mosyokuzgun.corvid.CorvidApp
import io.github.mosyokuzgun.corvid.data.ApiException
import io.github.mosyokuzgun.corvid.data.PublishTarget
import io.github.mosyokuzgun.corvid.stream.AudioInput
import io.github.mosyokuzgun.corvid.stream.PublishState
import io.github.mosyokuzgun.corvid.stream.QUALITIES
import io.github.mosyokuzgun.corvid.stream.StreamService
import io.github.mosyokuzgun.corvid.stream.VideoInput
import kotlinx.coroutines.delay

private const val MANUAL = "__manual__"

private fun usbText(s: String): String? = when {
    s.isEmpty() -> null
    s == "waiting" -> "USB kart bekleniyor. Kartı telefona bağlayın (USB-C ya da OTG adaptörüyle)."
    s == "attached" -> "Kart bulundu, izin isteniyor…"
    s == "open" -> null
    s == "denied" -> "USB izni verilmedi. Kartı çıkarıp takın ve izni onaylayın."
    s == "detached" -> "Kart çıkarıldı."
    s == "closed" -> "Kart kapandı."
    s.startsWith("error:") -> "Kart açılamadı: " + s.removePrefix("error:")
    else -> null
}

private fun phaseText(p: PublishState): String = when (p.phase) {
    "connecting" -> "Bağlanıyor…"
    "live" -> "Yayında"
    "retrying" -> "Bağlantı koptu, 5 sn'de bir yeniden deneniyor"
    "failed" -> "Bağlanamadı" + (if (p.message.isNotEmpty()) ": " + p.message else "")
    else -> "Hazır"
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
    var quality by remember { mutableStateOf(QUALITIES.firstOrNull { it.label == session.getString("quality", "") } ?: QUALITIES[2]) }
    var targets by remember { mutableStateOf<List<PublishTarget>>(emptyList()) }
    var target by remember { mutableStateOf(session.getString("target", MANUAL)) }
    var manual by remember { mutableStateOf(session.getString("url", "")) }
    var error by remember { mutableStateOf("") }
    var granted by remember { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }

    // keep the screen on while this screen is open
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
    LaunchedEffect(granted, video, audio, quality, orientation) {
        if (!granted) return@LaunchedEffect
        if (publisher.streaming) return@LaunchedEffect
        error = publisher.configure(video, audio, quality) ?: ""
        session.putString("video", video.name)
        session.putString("audio", audio.name)
        session.putString("quality", quality.label)
    }

    LaunchedEffect(corvid, vm.channels) {
        if (corvid == null || !corvid.isAdmin) return@LaunchedEffect
        try {
            targets = corvid.publishTargets(vm.channels)
        } catch (_: ApiException) {
        }
    }

    LaunchedEffect(state.phase) {
        while (state.phase == "live") {
            now = SystemClock.elapsedRealtime()
            delay(1000)
        }
    }

    // the service keeps the process in the foreground only while it sends
    LaunchedEffect(state.phase) {
        if (state.phase == "idle" || state.phase == "failed") StreamService.stop(context)
    }

    val url = if (target == MANUAL) manual else targets.firstOrNull { it.url == target }?.url ?: manual
    val sending = state.phase in listOf("connecting", "live", "retrying")

    Column(
        Modifier
            .fillMaxSize()
            .padding(padding)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .background(Color.Black, RoundedCornerShape(10.dp)),
        ) {
            if (granted) {
                AndroidView(
                    factory = { SurfaceView(it).also { v -> publisher.attach(v) } },
                    onRelease = { v -> publisher.detach(v) },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            usbText(state.usb)?.let {
                Muted(it, Modifier.align(Alignment.Center).padding(16.dp), color = Color.White)
            }
            if (video != VideoInput.USB && !sending) {
                IconButton(onClick = { publisher.switchCamera() }, modifier = Modifier.align(Alignment.TopEnd)) {
                    Icon(Icons.Filled.Cameraswitch, contentDescription = "Kamerayı çevir", tint = Color.White)
                }
            }
        }

        Card {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Dot(
                    when (state.phase) {
                        "live" -> Tally.live
                        "connecting", "retrying" -> Tally.standby
                        "failed" -> Tally.fault
                        else -> Tally.off
                    },
                    12.dp,
                )
                Text(phaseText(state), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            }
            if (state.phase == "live") {
                Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    Muted("${number(state.kbps.toDouble())} kbit/s")
                    Muted(duration((now - state.since) / 1000.0))
                }
            }
            val details = buildList {
                if (state.usbDevice.isNotEmpty()) add("Kart: ${state.usbDevice}")
                when (state.audioDevice) {
                    "usb" -> add("Ses: USB")
                    "phone-fallback" -> add("USB ses bulunamadı, telefon mikrofonu kullanılıyor")
                    "phone" -> add("Ses: telefon mikrofonu")
                    "none" -> add("Ses yok")
                }
            }
            if (details.isNotEmpty()) Muted(details.joinToString("\n"))
            if (sending) {
                Button(
                    onClick = { publisher.stop() },
                    colors = ButtonDefaults.buttonColors(containerColor = Tally.fault, contentColor = Color.White),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Yayını durdur") }
            } else {
                Button(
                    onClick = {
                        error = ""
                        session.putString("target", target)
                        session.putString("url", manual)
                        StreamService.start(context)
                        publisher.start(url)?.let {
                            error = it
                            StreamService.stop(context)
                        }
                    },
                    enabled = granted && url.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Yayını başlat") }
            }
            if (error.isNotEmpty()) Text(error, color = Tally.faultText)
        }

        Card {
            SectionTitle("Görüntü")
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                val opts = listOf(VideoInput.CAMERA_BACK to "Arka", VideoInput.CAMERA_FRONT to "Ön", VideoInput.USB to "USB kart")
                opts.forEachIndexed { i, (v, label) ->
                    SegmentedButton(
                        selected = video == v,
                        onClick = { if (!sending) video = v },
                        enabled = !sending,
                        shape = SegmentedButtonDefaults.itemShape(i, opts.size),
                    ) { Text(label) }
                }
            }
            if (video != VideoInput.USB) {
                Muted("Telefonu yan tutarsanız yatay (16:9), dik tutarsanız dikey (9:16) yayın gider. Yön, yayın başlarken sabitlenir.")
            }
            Choice("Kalite", quality, QUALITIES.map { it to it.label }, { quality = it }, enabled = !sending)
            Choice(
                "Ses",
                audio,
                listOf(
                    AudioInput.AUTO to "Otomatik (USB kartta kartın sesi)",
                    AudioInput.PHONE to "Telefon mikrofonu",
                    AudioInput.USB to "USB ses",
                    AudioInput.NONE to "Ses yok",
                ),
                { audio = it },
                enabled = !sending,
            )
            if (video == VideoInput.USB) {
                Muted("UVC uyumlu capture kartlar ve USB kameralar çalışır (ör. HDMI → USB kartlar). Telefon USB OTG desteklemeli; uzun yayında kartın ve telefonun beslemesi için şarjlı bir USB-C hub iyi olur.")
            }
        }

        Card {
            SectionTitle("Nereye")
            val options = targets.map { it.url to it.label } + (MANUAL to "Adresi elle gir")
            Choice("Hedef", if (options.any { it.first == target }) target else MANUAL, options, { target = it }, enabled = !sending)
            if (target == MANUAL || targets.none { it.url == target }) {
                OutlinedTextField(
                    value = manual,
                    onValueChange = { manual = it },
                    label = { Text("srt://… ya da rtmp://…") },
                    enabled = !sending,
                    modifier = Modifier.fillMaxWidth(),
                )
                Muted(
                    if (corvid?.isAdmin == true) "Kanalın adresi panelde kanalın kaynak ayarlarında (OBS için gösterilen adres) bulunur."
                    else "Kanalların adresleri yalnızca yönetici hesabında listelenir. Adresi panelden kopyalayıp buraya yapıştırın.",
                )
            } else {
                Muted("Yedek olarak gönderiyorsanız ana kaynak kesildiğinde izleyiciler bu yayına geçer.")
            }
        }
    }
}
