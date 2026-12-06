package io.github.mosyokuzgun.corvid.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.mosyokuzgun.corvid.stream.EncoderSettings
import io.github.mosyokuzgun.corvid.stream.PRESETS
import io.github.mosyokuzgun.corvid.stream.RESOLUTIONS
import io.github.mosyokuzgun.corvid.stream.VideoInput
import io.github.mosyokuzgun.corvid.stream.mbps
import io.github.mosyokuzgun.corvid.stream.videoEncoders
import kotlin.math.roundToInt

/** The encoder's settings by hand: video, sound, connection. Applied when going back. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EncoderScreen(initial: EncoderSettings, video: VideoInput, onDone: (EncoderSettings) -> Unit) {
    var e by remember { mutableStateOf(initial) }
    var bitrateText by remember { mutableStateOf(mbps(initial.videoKbps).replace(',', '.')) }
    val encoders = remember(e.codec) { videoEncoders(e.mime) }
    val chosen = encoders.firstOrNull { it.hardware == e.hardware }
    val hasHardware = encoders.any { it.hardware }

    BackHandler { onDone(e) }

    fun setKbps(kbps: Int) {
        val k = kbps.coerceIn(300, 50_000)
        e = e.copy(videoKbps = k)
        bitrateText = mbps(k).replace(',', '.')
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Yayın ayarları") },
                navigationIcon = { IconButton(onClick = { onDone(e) }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Kaydet ve dön") } },
                actions = { TextButton(onClick = { e = EncoderSettings(); bitrateText = mbps(e.videoKbps) }) { Text("Varsayılan") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Surround),
            )
        },
        containerColor = Surround,
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Card {
                SectionTitle("Hazır ayarlar")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PRESETS.forEach { p ->
                        FilterChip(
                            selected = e.width == p.width && e.height == p.height && e.fps == p.fps && e.videoKbps == p.kbps,
                            onClick = {
                                e = e.copy(width = p.width, height = p.height, fps = p.fps)
                                setKbps(p.kbps)
                            },
                            label = { Text("${p.label} · ${mbps(p.kbps)}M") },
                        )
                    }
                }
            }

            Card {
                SectionTitle("Video")
                if (video != VideoInput.USB) {
                    Label("Yön")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("landscape" to "Yatay (16:9)", "portrait" to "Dikey (9:16)", "auto" to "Telefona göre").forEach { (k, l) ->
                            FilterChip(selected = e.orientation == k, onClick = { e = e.copy(orientation = k) }, label = { Text(l) })
                        }
                    }
                    Muted(when (e.orientation) {
                        "landscape" -> "Telefon dik tutulur, ekran dik kalır; görüntünün ortasındaki yatay bant (16:9) gönderilir. Daha geniş açı için \"Telefona göre\" seçip telefonu yan tutun."
                        "portrait" -> "Ekran dik kalır; dikey (9:16) yayın gider."
                        else -> "Yan tutarsanız yatay, dik tutarsanız dikey gider; yön yayın başlarken sabitlenir."
                    })
                }
                Label("Çözünürlük")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RESOLUTIONS.forEach { (w, h) ->
                        FilterChip(selected = e.width == w && e.height == h, onClick = { e = e.copy(width = w, height = h) }, label = { Text("${w}×$h") })
                    }
                }

                Label("Kare hızı (fps)")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(24, 25, 30, 50, 60).forEach { f -> FilterChip(selected = e.fps == f, onClick = { e = e.copy(fps = f) }, label = { Text("$f") }) }
                }

                Label("Video bit hızı")
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = bitrateText,
                        onValueChange = { t ->
                            bitrateText = t.replace(',', '.').filter { it.isDigit() || it == '.' }
                            bitrateText.toDoubleOrNull()?.let { e = e.copy(videoKbps = (it * 1000).roundToInt().coerceIn(300, 50_000)) }
                        },
                        suffix = { Text("Mbit/s") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.width(150.dp),
                    )
                    Muted("= ${e.videoKbps} kbit/s")
                }
                Slider(
                    value = e.videoKbps.toFloat(),
                    onValueChange = { setKbps(((it / 100f).roundToInt() * 100)) },
                    valueRange = 500f..20_000f,
                )
                val upload = (e.videoKbps + e.audioKbps) * 1.25 / 1000
                Muted("İnternetin yükleme hızı en az ${String.format(java.util.Locale.forLanguageTag("tr"), "%.1f", upload)} Mbit/s olmalı.")

                Label("Anahtar kare aralığı")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1, 2, 3, 4).forEach { k -> FilterChip(selected = e.keyframeSeconds == k, onClick = { e = e.copy(keyframeSeconds = k) }, label = { Text("$k sn") }) }
                }
                Muted("2 sn önerilir; YouTube ve Corvid'in yedeğe geçişi en iyi böyle çalışır.")

                if (video != VideoInput.USB) {
                    Toggle("Görüntü sabitleme", "Elde çekimde titremeyi azaltır; görüntüyü biraz kırpar.", e.stabilization) { e = e.copy(stabilization = it) }
                }
            }

            Card {
                SectionTitle("Kodlayıcı")
                Label("Kodek")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = e.codec == "H264", onClick = { e = e.copy(codec = "H264") }, label = { Text("H.264") })
                    FilterChip(selected = e.codec == "H265", onClick = { e = e.copy(codec = "H265") }, label = { Text("H.265 (HEVC)") })
                }
                if (e.codec == "H265") {
                    Muted("Aynı kalitede yaklaşık %30 daha az bit hızı ister. Yalnızca SRT ile gönderilir ve kanalın görüntüyü yeniden kodlaması gerekir (kodlayıcı \"kopyala\" değilse).", color = Tally.standby)
                } else {
                    Label("Profil")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("high" to "High", "main" to "Main", "baseline" to "Baseline").forEach { (k, l) ->
                            FilterChip(selected = e.profile == k, onClick = { e = e.copy(profile = k) }, label = { Text(l) })
                        }
                    }
                }

                Toggle(
                    "Donanım hızlandırma",
                    if (hasHardware) "Telefonun video kodlayıcı çipi kullanılır: az pil, az ısınma. Kapatırsanız işlemci kodlar (yavaş, sıcak)."
                    else "Bu telefonda bu kodek için donanım kodlayıcı yok; yazılım kullanılır.",
                    e.hardware && hasHardware,
                    enabled = hasHardware,
                ) { e = e.copy(hardware = it) }
                if (chosen != null) {
                    Muted("Kodlayıcı: ${chosen.name}" + if (chosen.maxWidth > 0) "  (en fazla ${chosen.maxWidth}×${chosen.maxHeight}, ${chosen.maxKbps / 1000} Mbit/s)" else "")
                    if (!chosen.supports(e.width, e.height, e.fps)) {
                        Muted("Bu kodlayıcı ${e.width}×${e.height} ${e.fps} fps'i desteklemiyor görünüyor; çözünürlüğü ya da kare hızını düşürün.", color = Tally.faultText)
                    }
                    if (chosen.maxKbps in 1 until e.videoKbps) {
                        Muted("Bit hızı kodlayıcının sınırının üstünde.", color = Tally.faultText)
                    }
                }
                Muted("Görüntü telefonun GPU'sunda (OpenGL) hazırlanır, kodlamayı seçili kodlayıcı yapar.")
            }

            Card {
                SectionTitle("Ses")
                Label("Bit hızı")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(64, 96, 128, 160, 192, 256).forEach { k -> FilterChip(selected = e.audioKbps == k, onClick = { e = e.copy(audioKbps = k) }, label = { Text("$k") }) }
                }
                Label("Örnekleme")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = e.sampleRate == 48000, onClick = { e = e.copy(sampleRate = 48000) }, label = { Text("48 kHz") })
                    FilterChip(selected = e.sampleRate == 44100, onClick = { e = e.copy(sampleRate = 44100) }, label = { Text("44,1 kHz") })
                    FilterChip(selected = e.stereo, onClick = { e = e.copy(stereo = true) }, label = { Text("Stereo") })
                    FilterChip(selected = !e.stereo, onClick = { e = e.copy(stereo = false) }, label = { Text("Mono") })
                }
                Toggle("Yankı giderme", "Hoparlörden mikrofona dönen sesi azaltır. Müzikte kapalı tutun.", e.echoCancel) { e = e.copy(echoCancel = it) }
                Toggle("Gürültü azaltma", "Uğultu ve arka plan gürültüsünü azaltır. Müzikte kapalı tutun.", e.noiseSuppress) { e = e.copy(noiseSuppress = it) }
            }

            Card {
                SectionTitle("Bağlantı")
                Toggle(
                    "Otomatik bit hızı",
                    "Hat taşımadığında bit hızını kendisi düşürür, düzelince çıkarır. Kapalıyken hep seçilen bit hızıyla gönderir (zayıf hatta takılır).",
                    e.adaptive,
                ) { e = e.copy(adaptive = it) }
                Label("SRT gecikmesi")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(120, 250, 500, 1000, 2000).forEach { l -> FilterChip(selected = e.srtLatencyMs == l, onClick = { e = e.copy(srtLatencyMs = l) }, label = { Text("$l ms") }) }
                }
                Muted("Kaybolan paketlerin yeniden gönderilmesi için tampon. Mobil veride 1000 ms ve üstü, kablolu/iyi Wi-Fi'de 250–500 ms.")
            }
        }
    }
}

@Composable
private fun Label(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp))
}

@Composable
private fun Toggle(title: String, detail: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title)
            Muted(detail)
        }
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}
