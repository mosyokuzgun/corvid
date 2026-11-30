package io.github.mosyokuzgun.corvid.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.mosyokuzgun.corvid.data.ApiException
import io.github.mosyokuzgun.corvid.data.Check
import io.github.mosyokuzgun.corvid.data.TestRun
import io.github.mosyokuzgun.corvid.data.TestStatus
import io.github.mosyokuzgun.corvid.data.arr
import io.github.mosyokuzgun.corvid.data.bool
import io.github.mosyokuzgun.corvid.data.get
import io.github.mosyokuzgun.corvid.data.listOfStrings
import io.github.mosyokuzgun.corvid.data.num
import io.github.mosyokuzgun.corvid.data.str
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

// The check before broadcasts (System → Server in the panel): its words, as the panel's.

private val TITLES = mapOf(
    "gpu" to "Kodlayıcı (ekran kartı)",
    "disk" to "Boş alan",
    "keys" to "Yayın anahtarı",
    "source" to "Ana kaynak",
    "backup" to "Yedek yayın",
    "slate" to "Bekleme görseli",
    "targets" to "Yayın hedefleri",
)

fun checkColor(state: String) = when (state) {
    "ok" -> Tally.live
    "warn" -> Tally.standby
    "fail" -> Tally.fault
    else -> Tally.off
}

private fun gb(bytes: Double) = number(bytes / 1024 / 1024 / 1024, if (bytes < 10.0 * 1024 * 1024 * 1024) 1 else 0)

private fun feedText(c: Check): String {
    val d = c.detail
    return when (c.reason) {
        "idle" -> "Şu anda gönderen yok. Yayın öncesi normal; kodlayıcı gönderirken hat da kontrol edilir."
        "sending" -> "Bağlı, hat iyi."
        "unstable" -> "Bağlı, hat dalgalı: son dakikalarda ${d["gaps"].num().toInt()} kesinti, ${d["drops"].num().toInt()} kopma."
        "weak" -> "Bağlı, ama hat zayıf: son dakikalarda ${d["gaps"].num().toInt()} kesinti, ${d["drops"].num().toInt()} kopma. Gönderenin internetini kontrol edin."
        "pulled" -> "Kaynak çalışıyor."
        "external" -> "Başka bir adresten alınıyor; kanal çalışınca kontrol edilir."
        "nosource" -> "Kanalın henüz kaynağı yok."
        "nochannel" -> "Kurulu kanal yok."
        else -> ""
    }
}

fun checkText(c: Check): String {
    val d = c.detail
    return when (c.id) {
        "gpu" -> when (c.reason) {
            "none" -> "Ekran kartı bildirilmedi."
            "encode" -> "Deneme kodlaması başarısız: ${d["error"].str()}"
            "busy" -> if (c.state == "ok") "Şu anda kodluyor (${d["sessions"].num().toInt()} oturum), yani çalışıyor."
            else "Şu anda kodluyor, yük %${d["load"].num().toInt()}: başka bir kanal için az pay kaldı."
            "hot" -> "Çalışıyor, ama kart sıcak: ${d["temperature"].num().toInt()} °C."
            else -> "Deneme kodlaması ${number(d["ms"].num() / 1000, 1)} sn sürdü, sorunsuz. ${d["name"].str()}, ${d["temperature"].num().toInt()} °C."
        }
        "disk" -> when {
            c.reason == "unknown" -> "Boş alan okunamadı."
            c.state == "fail" -> "Yalnızca ${gb(d["free"].num())} GB boş. Kayıtlar durabilir."
            c.state == "warn" -> "${gb(d["free"].num())} GB boş. Azalıyor."
            else -> "${gb(d["free"].num())} GB boş."
        }
        "keys" -> when (c.reason) {
            "noserver" -> "RTMP ve SRT sunucuları kapalı."
            "nokey" -> "${d["servers"].listOfStrings().joinToString { it.uppercase() }} için anahtar yok: porta ulaşan herkes yayın gönderebilir."
            "unknown" -> "Kontrol edilmedi."
            else -> "Gönderenler anahtar kullanmak zorunda."
        }
        "source" -> feedText(c)
        "backup" -> if (c.reason == "none") "Ayarlı değil. Kaynak kesilirse izleyiciler hemen bekleme görseline geçer." else feedText(c)
        "slate" -> when (c.reason) {
            "none" -> "Ayarlı değil. Kaynak ve yedek kesilirse yayın durur."
            "missing" -> "Görsel dosyası yok. Kanal ayarlarında yeniden seçin."
            "unknown" -> "Kontrol edilmedi."
            else -> "Görsel yerinde."
        }
        "targets" -> if (c.reason == "none") "Başka bir sunucuya gönderen yayın yok." else
            d["targets"].arr().joinToString("\n") { t ->
                val hosts = t["hosts"].arr().joinToString(", ") { h ->
                    val ok = h["reached"].bool() || (h["checked"].str() == "name" && h["resolved"].bool())
                    h["target"].str() + " " + when {
                        ok -> "ulaşılabiliyor"
                        h["resolved"].bool() -> "ulaşılamıyor (güvenlik duvarı ya da ağ)"
                        else -> "bulunamadı (DNS)"
                    }
                }
                t["name"].str("Yayın") + ": " + hosts
            }
        else -> ""
    }
}

fun summary(run: TestRun?): String {
    val checks = run?.checks ?: return "Henüz kontrol edilmedi."
    val fails = checks.count { it.state == "fail" }
    val warns = checks.count { it.state == "warn" }
    return when {
        fails > 0 -> "Yayından önce düzeltilmesi gereken $fails sorun var."
        warns > 0 -> "Yayına çıkılabilir. $warns nokta dikkat istiyor."
        else -> "Kontrol edilen her şey yolunda."
    }
}

fun whenText(iso: String): String = try {
    val t = OffsetDateTime.parse(iso).atZoneSameInstant(ZoneId.systemDefault())
    val today = java.time.LocalDate.now()
    if (t.toLocalDate() == today) t.format(DateTimeFormatter.ofPattern("HH:mm"))
    else t.format(DateTimeFormatter.ofPattern("d MMM HH:mm", Locale.forLanguageTag("tr")))
} catch (_: Exception) {
    ""
}

@Composable
fun CheckScreen(vm: AppViewModel, padding: PaddingValues, panel: (String) -> Unit = {}) {
    val corvid = vm.corvid ?: return
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<TestStatus?>(null) }
    var missing by remember { mutableStateOf(false) }
    var running by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        while (true) {
            try {
                val s = corvid.selfTest()
                missing = s == null
                status = s
                error = ""
            } catch (e: ApiException) {
                error = AppViewModel.describe(e)
            }
            delay(30_000)
        }
    }

    val runNow: () -> Unit = {
        running = true
        scope.launch {
            try {
                corvid.runSelfTest()
                status = corvid.selfTest()
                error = ""
            } catch (e: ApiException) {
                error = AppViewModel.describe(e)
            }
            running = false
        }
    }
    CheckBody(status, missing, running, error, corvid.canEdit, padding, runNow, if (corvid.isAdmin) ({ panel("/settings/server") }) else null)
}

@Composable
fun CheckBody(status: TestStatus?, missing: Boolean, running: Boolean, error: String, canEdit: Boolean, padding: PaddingValues, runNow: () -> Unit, schedule: (() -> Unit)? = null) {
    val last = status?.last
    LazyColumn(
        Modifier.fillMaxSize().padding(padding),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Card {
                SectionTitle("Yayın öncesi kontrol")
                if (missing) {
                    Muted("Sunucu bunu henüz yapamıyor. Corvid'i 1.9 ya da üstüne güncelleyin.")
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Dot(checkColor(last?.state ?: "skip"), 12.dp)
                        Column(Modifier.weight(1f)) {
                            Text(
                                if (last == null) "Henüz kontrol edilmedi"
                                else (if (last.trigger == "schedule") "Otomatik kontrol " else "Kontrol ") + whenText(last.started),
                                fontWeight = FontWeight.SemiBold,
                            )
                            Muted(summary(last), color = if (last?.state == "fail") Tally.faultText else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    val s = status
                    if (s != null && s.enabled && s.next.isNotEmpty()) Muted("Sonraki otomatik kontrol: ${whenText(s.next)}")
                    if (canEdit) {
                        Button(
                            onClick = runNow,
                            enabled = !running,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            if (running) {
                                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                Text("  Kontrol ediliyor…")
                            } else Text("Şimdi kontrol et")
                        }
                    }
                    if (schedule != null) {
                        androidx.compose.material3.OutlinedButton(onClick = schedule, modifier = Modifier.fillMaxWidth()) { Text("Kontrol saatlerini ayarla") }
                    }
                }
                if (error.isNotEmpty()) Text(error, color = Tally.faultText)
            }
        }
        if (last != null) {
            val groups = last.checks.groupBy { it.channel }
            groups.forEach { (channel, checks) ->
                item {
                    Card {
                        if (channel.isNotEmpty()) SectionTitle(channel)
                        checks.forEach { c ->
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Column(Modifier.padding(top = 6.dp)) { Dot(checkColor(c.state)) }
                                Column(Modifier.weight(1f)) {
                                    Text(TITLES[c.id] ?: c.id, fontWeight = FontWeight.SemiBold)
                                    Muted(checkText(c))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
