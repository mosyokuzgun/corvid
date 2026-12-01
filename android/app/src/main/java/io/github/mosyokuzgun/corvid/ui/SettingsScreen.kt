package io.github.mosyokuzgun.corvid.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Notes
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import io.github.mosyokuzgun.corvid.CorvidApp
import io.github.mosyokuzgun.corvid.data.Account
import io.github.mosyokuzgun.corvid.data.ApiException
import io.github.mosyokuzgun.corvid.data.Corvid
import io.github.mosyokuzgun.corvid.data.Failover
import io.github.mosyokuzgun.corvid.data.Keys
import io.github.mosyokuzgun.corvid.data.TestStatus
import io.github.mosyokuzgun.corvid.data.accounts
import io.github.mosyokuzgun.corvid.data.deleteAccount
import io.github.mosyokuzgun.corvid.data.failover
import io.github.mosyokuzgun.corvid.data.keys
import io.github.mosyokuzgun.corvid.data.newKey
import io.github.mosyokuzgun.corvid.data.setAccount
import io.github.mosyokuzgun.corvid.data.setFailover
import io.github.mosyokuzgun.corvid.data.setKeys
import io.github.mosyokuzgun.corvid.data.setSchedule
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

private val ROLES = listOf(
    "viewer" to "İzleyici: yalnızca görür",
    "operator" to "Operatör: yayını açar, kapatır, kanalları düzenler",
    "admin" to "Yönetici: her şey, ayarlar ve hesaplar dahil",
)

private fun roleWord(r: String) = when (r) {
    "admin" -> "Yönetici"
    "operator" -> "Operatör"
    else -> "İzleyici"
}

@Composable
fun SettingsScreen(vm: AppViewModel, padding: PaddingValues, panel: (String) -> Unit, serverLog: () -> Unit = {}) {
    val corvid = vm.corvid ?: return
    Column(
        Modifier
            .fillMaxSize()
            .padding(padding)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ConnectionCard(vm)
        if (corvid.isAdmin) {
            FailoverCard(corvid)
            ScheduleCard(corvid)
            KeysCard(corvid)
            AccountsCard(corvid, vm.savedUser)
        } else {
            Card { Muted("Sunucu ayarlarını yalnızca yönetici hesabı değiştirebilir.") }
        }
        Card {
            SectionTitle("Diğer ayarlar")
            Muted("Kanal kurulumu, kaynak ve kodlayıcı ayarları, yeni yayın hedefleri ve sistemin tüm ayarları panelde.")
            if (corvid.isAdmin) Shortcut(Icons.Filled.Notes, "Sunucu günlüğü", "Sunucunun son olayları") { serverLog() }
            Shortcut(Icons.Filled.Dashboard, "Paneli aç", "Tarayıcıdaki panelin tamamı, şifreli bağlantıyla") { panel(if (corvid.isAdmin) "/settings" else "/") }
        }
    }
}

@Composable
private fun ConnectionCard(vm: AppViewModel) {
    val context = LocalContext.current
    val session = (context.applicationContext as CorvidApp).session
    var lock by remember { mutableStateOf(session.appLock) }
    val canLock = remember { Auth.available(context) }
    Card {
        SectionTitle("Bağlantı ve güvenlik")
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Dot(if (vm.secure) Tally.live else Tally.fault)
            Column(Modifier.weight(1f)) {
                Text(vm.savedServer.substringAfter("://"))
                Muted(if (vm.secure) "Şifreli (HTTPS), onaylı sertifikayla" else "Şifresiz (HTTP): şifre ve anahtarlar ağda açık gider", color = if (vm.secure) MaterialTheme.colorScheme.onSurfaceVariant else Tally.faultText)
            }
        }
        if (vm.secure) {
            Muted("Sertifika parmak izi:\n" + vm.fingerprint.chunked(24).joinToString("\n"))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Uygulama kilidi")
                Muted(
                    if (canLock) "Açılışta ve 1 dakikadan uzun aradan sonra parmak izi ya da ekran kilidi ister."
                    else "Telefonda ekran kilidi yok; önce telefonun ayarlarından ekran kilidi kurun.",
                )
            }
            Switch(
                checked = lock,
                enabled = canLock,
                onCheckedChange = { on ->
                    val act = context as? FragmentActivity
                    if (act != null) {
                        Auth.ask(act, if (on) "Uygulama kilidini aç" else "Uygulama kilidini kapat", {
                            session.appLock = on
                            lock = on
                        })
                    }
                },
            )
        }
        OutlinedButton(onClick = { vm.signOut() }, modifier = Modifier.fillMaxWidth()) { Text("Çıkış yap (${vm.savedUser})") }
    }
}

@Composable
private fun Status(text: String, error: Boolean) {
    if (text.isNotEmpty()) Text(text, color = if (error) Tally.faultText else Tally.live, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun FailoverCard(corvid: Corvid) {
    val scope = rememberCoroutineScope()
    var f by remember { mutableStateOf<Failover?>(null) }
    var primary by remember { mutableStateOf(3f) }
    var fallback by remember { mutableStateOf(3f) }
    var note by remember { mutableStateOf("" to false) }
    var missing by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        try {
            val x = corvid.failover()
            missing = x == null
            if (x != null) {
                f = x
                primary = x.primary.toFloat()
                fallback = x.fallback.toFloat()
            }
        } catch (e: ApiException) {
            note = AppViewModel.describe(e) to true
        }
    }
    if (missing) return

    Card {
        SectionTitle("Yedeğe geçiş")
        Muted("Kaynaktan bu kadar saniye görüntü gelmezse izleyiciler yedek yayına, yedekten de gelmezse bekleme görseline geçer. Kısa süre hızlı geçer ama dalgalı bir hatta gereksiz gidip gelir.")
        Text("Ana kaynak: ${primary.roundToInt()} sn", fontWeight = FontWeight.SemiBold)
        Slider(value = primary, onValueChange = { primary = it }, valueRange = 1f..30f, steps = 28)
        Text("Yedek yayın: ${fallback.roundToInt()} sn", fontWeight = FontWeight.SemiBold)
        Slider(value = fallback, onValueChange = { fallback = it }, valueRange = 1f..60f, steps = 58)
        val x = f
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = {
                    scope.launch {
                        note = try {
                            corvid.setFailover(primary.roundToInt(), fallback.roundToInt())
                            f = x?.copy(primary = primary.roundToInt(), fallback = fallback.roundToInt())
                            "Uygulandı. Yayın kesilmeden geçerli oldu." to false
                        } catch (e: ApiException) {
                            AppViewModel.describe(e) to true
                        }
                    }
                },
                enabled = x != null && (x.primary != primary.roundToInt() || x.fallback != fallback.roundToInt()),
            ) { Text("Uygula") }
            if (x != null) {
                TextButton(onClick = {
                    primary = x.defaultPrimary.toFloat()
                    fallback = x.defaultFallback.toFloat()
                }) { Text("Varsayılanlar") }
            }
        }
        Status(note.first, note.second)
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun ScheduleCard(corvid: Corvid) {
    val scope = rememberCoroutineScope()
    var st by remember { mutableStateOf<TestStatus?>(null) }
    var enabled by remember { mutableStateOf(false) }
    var times by remember { mutableStateOf(listOf<String>()) }
    var days by remember { mutableStateOf((1..7).toList()) }
    var picking by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("" to false) }

    LaunchedEffect(Unit) {
        try {
            corvid.selfTest()?.let {
                st = it
                enabled = it.enabled
                times = it.times
                days = it.days.ifEmpty { (1..7).toList() }
            }
        } catch (e: ApiException) {
            note = AppViewModel.describe(e) to true
        }
    }
    if (st == null) return

    val names = listOf("Pzt", "Sal", "Çar", "Per", "Cum", "Cmt", "Paz")
    Card {
        SectionTitle("Yayın öncesi kontrol saatleri")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Belirlenen saatlerde kontrol et", Modifier.weight(1f))
            Switch(checked = enabled, onCheckedChange = { enabled = it })
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            times.forEach { t ->
                InputChip(
                    selected = false,
                    onClick = { times = times - t },
                    label = { Text(t) },
                    trailingIcon = { Icon(Icons.Filled.Delete, contentDescription = "$t sil") },
                )
            }
            if (times.size < 6) OutlinedButton(onClick = { picking = true }) { Text("Saat ekle") }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            names.forEachIndexed { i, n ->
                val d = i + 1
                FilterChip(
                    selected = d in days,
                    onClick = { days = if (d in days) days - d else (days + d).sorted() },
                    label = { Text(n) },
                )
            }
        }
        Muted("Saatler bu telefonun saat dilimine göre kaydedilir.")
        Button(
            onClick = {
                scope.launch {
                    note = try {
                        corvid.setSchedule(enabled, times.sorted(), days)
                        "Uygulandı." to false
                    } catch (e: ApiException) {
                        AppViewModel.describe(e) to true
                    }
                }
            },
            enabled = days.isNotEmpty() && (!enabled || times.isNotEmpty()),
        ) { Text("Uygula") }
        Status(note.first, note.second)
    }

    if (picking) {
        val state = rememberTimePickerState(8, 30, is24Hour = true)
        AlertDialog(
            onDismissRequest = { picking = false },
            confirmButton = {
                TextButton(onClick = {
                    val t = String.format(Locale.ROOT, "%02d:%02d", state.hour, state.minute)
                    if (t !in times) times = (times + t).sorted()
                    picking = false
                }) { Text("Ekle") }
            },
            dismissButton = { TextButton(onClick = { picking = false }) { Text("Vazgeç") } },
            text = { TimePicker(state = state) },
        )
    }
}

@Composable
private fun KeysCard(corvid: Corvid) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var keys by remember { mutableStateOf<Keys?>(null) }
    var confirm by remember { mutableStateOf<Keys?>(null) }
    var note by remember { mutableStateOf("" to false) }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        try {
            keys = corvid.keys()
        } catch (e: ApiException) {
            note = AppViewModel.describe(e) to true
        }
    }
    SecureWindow()

    Card {
        SectionTitle("Yayın anahtarları")
        Muted("OBS ve diğer gönderenlerin sunucuya yayın gönderebilmesi için gereken anahtarlar. Görmek ve kopyalamak için parmak izi ya da ekran kilidi istenir.")
        val k = keys
        if (k != null) {
            if (k.rtmpEnabled) SecretValue("RTMP anahtarı", k.rtmpToken, "Yok: porta ulaşan herkes gönderebilir")
            if (k.srtEnabled) {
                SecretValue("SRT anahtarı", k.srtToken, "Yok: porta ulaşan herkes gönderebilir")
                SecretValue("SRT parolası (görüntüyü şifreler)", k.srtPassphrase, "Yok: görüntü şifresiz gider")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    enabled = !busy,
                    onClick = {
                        (context as? FragmentActivity)?.let {
                            Auth.ask(it, "Yeni anahtar", {
                                confirm = k.copy(
                                    rtmpToken = if (k.rtmpEnabled) newKey() else k.rtmpToken,
                                    srtToken = if (k.srtEnabled) newKey() else k.srtToken,
                                )
                            })
                        }
                    },
                ) { Text("Yeni anahtar oluştur") }
                if (k.srtEnabled && k.srtPassphrase.isEmpty()) {
                    OutlinedButton(enabled = !busy, onClick = { confirm = k.copy(srtPassphrase = newKey(20)) }) { Text("SRT parolası ekle") }
                }
            }
        }
        Status(note.first, note.second)
    }

    confirm?.let { next ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Anahtarlar değişsin mi?") },
            text = {
                Text(
                    "Kaydedince sunucu ayarları yeniden yükler: yayınlar birkaç saniye kesilir. Sonra OBS'te ve diğer gönderenlerde " +
                        "yayın adresini yenisiyle değiştirmeniz gerekir; eski anahtarla gönderen bağlanamaz. Yayın sırasında yapmayın.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirm = null
                    busy = true
                    scope.launch {
                        note = try {
                            corvid.setKeys(next)
                            keys = next
                            "Kaydedildi. Yeni anahtarları gönderenlere girin." to false
                        } catch (e: ApiException) {
                            AppViewModel.describe(e) to true
                        }
                        busy = false
                    }
                }) { Text("Değiştir", color = Tally.faultText) }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Vazgeç") } },
        )
    }
}

@Composable
private fun AccountsCard(corvid: Corvid, me: String) {
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf<List<Account>>(emptyList()) }
    var edit by remember { mutableStateOf<Account?>(null) }
    var adding by remember { mutableStateOf(false) }
    var remove by remember { mutableStateOf<Account?>(null) }
    var note by remember { mutableStateOf("" to false) }

    suspend fun load() {
        try {
            list = corvid.accounts()
        } catch (e: ApiException) {
            note = AppViewModel.describe(e) to true
        }
    }
    LaunchedEffect(Unit) { load() }

    Card {
        SectionTitle("Hesaplar")
        list.forEach { a ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(a.name + if (a.name == me) "  (siz)" else "")
                    Muted(roleWord(a.role) + if (a.builtin) ", ana yönetici" else "")
                }
                if (!a.builtin) {
                    IconButton(onClick = { edit = a }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "${a.name} düzenle") }
                }
            }
        }
        OutlinedButton(onClick = { adding = true }, modifier = Modifier.fillMaxWidth()) { Text("Hesap ekle") }
        Status(note.first, note.second)
    }

    if (adding || edit != null) {
        val a = edit
        var name by remember(a) { mutableStateOf(a?.name ?: "") }
        var role by remember(a) { mutableStateOf(a?.role ?: "operator") }
        var password by remember(a) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { adding = false; edit = null },
            title = { Text(if (a == null) "Hesap ekle" else a.name) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (a == null) {
                        OutlinedTextField(name, { name = it.trim() }, label = { Text("Kullanıcı adı") }, singleLine = true)
                    }
                    ROLES.forEach { (r, text) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            androidx.compose.material3.RadioButton(selected = role == r, onClick = { role = r })
                            Text(text, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    OutlinedTextField(
                        password, { password = it },
                        label = { Text(if (a == null) "Şifre (en az 8 karakter)" else "Yeni şifre (boş: değişmez)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    )
                    if (a != null && a.name != me) {
                        TextButton(onClick = { remove = a; edit = null }) { Text("Hesabı sil", color = Tally.faultText) }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = name.isNotBlank() && (a != null || password.length >= 8) && (password.isEmpty() || password.length >= 8),
                    onClick = {
                        val n = name
                        adding = false
                        edit = null
                        scope.launch {
                            note = try {
                                corvid.setAccount(n, role, password)
                                load()
                                "Kaydedildi." to false
                            } catch (e: ApiException) {
                                AppViewModel.describe(e) to true
                            }
                        }
                    },
                ) { Text("Kaydet") }
            },
            dismissButton = { TextButton(onClick = { adding = false; edit = null }) { Text("Vazgeç") } },
        )
    }

    remove?.let { a ->
        AlertDialog(
            onDismissRequest = { remove = null },
            title = { Text("${a.name} silinsin mi?") },
            text = { Text("Bu hesapla açık oturumlar en geç oturum süresi dolunca kapanır.") },
            confirmButton = {
                TextButton(onClick = {
                    remove = null
                    scope.launch {
                        note = try {
                            corvid.deleteAccount(a.name)
                            load()
                            "Silindi." to false
                        } catch (e: ApiException) {
                            AppViewModel.describe(e) to true
                        }
                    }
                }) { Text("Sil", color = Tally.faultText) }
            },
            dismissButton = { TextButton(onClick = { remove = null }) { Text("Vazgeç") } },
        )
    }
}
