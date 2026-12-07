package io.github.mosyokuzgun.corvid.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Notes
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import io.github.mosyokuzgun.corvid.data.ApiException
import io.github.mosyokuzgun.corvid.data.Channel
import io.github.mosyokuzgun.corvid.data.ChannelInfo
import io.github.mosyokuzgun.corvid.data.Corvid
import io.github.mosyokuzgun.corvid.data.Egress
import io.github.mosyokuzgun.corvid.data.EgressField
import io.github.mosyokuzgun.corvid.data.EgressInfo
import io.github.mosyokuzgun.corvid.data.LogLine
import io.github.mosyokuzgun.corvid.data.channelInfo
import io.github.mosyokuzgun.corvid.data.channelLog
import io.github.mosyokuzgun.corvid.data.deleteEgress
import io.github.mosyokuzgun.corvid.data.egressInfo
import io.github.mosyokuzgun.corvid.data.maskSecrets
import io.github.mosyokuzgun.corvid.data.renameEgress
import io.github.mosyokuzgun.corvid.data.replaceSlate
import io.github.mosyokuzgun.corvid.data.serverLog
import io.github.mosyokuzgun.corvid.data.setChannelInfo
import io.github.mosyokuzgun.corvid.data.setEgressField
import io.github.mosyokuzgun.corvid.data.setRecordAuto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A picture from the phone as a JPEG (or PNG) of at most 1920×1080. */
private suspend fun encodePicture(context: Context, uri: Uri, png: Boolean): ByteArray = withContext(Dispatchers.IO) {
    val bmp: Bitmap = if (Build.VERSION.SDK_INT >= 28) {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { d, info, _ ->
            val s = minOf(1f, 1920f / info.size.width, 1080f / info.size.height)
            d.setTargetSize((info.size.width * s).toInt().coerceAtLeast(2), (info.size.height * s).toInt().coerceAtLeast(2))
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    } else {
        val raw = context.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it) }
        val s = minOf(1f, 1920f / raw.width, 1080f / raw.height)
        Bitmap.createScaledBitmap(raw, (raw.width * s).toInt().coerceAtLeast(2), (raw.height * s).toInt().coerceAtLeast(2), true)
    }
    // the encoder needs even sizes
    val even = if (bmp.width % 2 == 0 && bmp.height % 2 == 0) bmp else Bitmap.createBitmap(bmp, 0, 0, bmp.width / 2 * 2, bmp.height / 2 * 2)
    ByteArrayOutputStream().also { even.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
}

/** Name, description, recording auto start, standby image and the log of a channel. */
@Composable
fun ChannelSettingsCard(corvid: Corvid, channel: Channel, onLog: () -> Unit, onChanged: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var info by remember { mutableStateOf<ChannelInfo?>(null) }
    var editing by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("" to false) }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(channel.channelid) {
        try {
            info = corvid.channelInfo(channel)
        } catch (e: ApiException) {
            note = AppViewModel.describe(e) to true
        }
    }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            note = try {
                corvid.replaceSlate(channel) { png -> encodePicture(context, uri, png) }
                "Bekleme görseli değişti." to false
            } catch (e: ApiException) {
                AppViewModel.describe(e) to true
            } catch (e: Exception) {
                "Görsel okunamadı: ${e.message}" to true
            }
            busy = false
        }
    }

    val i = info
    if (i != null && corvid.canEdit) {
        Shortcut(Icons.Filled.Edit, "Ad ve açıklama", i.name) { editing = true }
        if (i.slate) {
            Shortcut(Icons.Filled.Image, "Bekleme görselini değiştir", if (busy) "Yükleniyor…" else "Telefondan bir resim seçin") {
                if (!busy) pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
        }
        if (i.recordEnabled) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("Kayıt bağlanınca başlasın")
                    Muted("Kanal bağlanınca kayıt kendiliğinden başlar.")
                }
                Switch(checked = i.recordAuto, onCheckedChange = { on ->
                    scope.launch {
                        try {
                            corvid.setRecordAuto(channel, on)
                            info = i.copy(recordAuto = on)
                            onChanged()
                        } catch (e: ApiException) {
                            note = AppViewModel.describe(e) to true
                        }
                    }
                })
            }
        }
    }
    Shortcut(Icons.Filled.Notes, "Günlük", "Kaynak, yedek ve bekleme görselinin son olayları") { onLog() }
    if (note.first.isNotEmpty()) Text(note.first, color = if (note.second) Tally.faultText else Tally.live, style = MaterialTheme.typography.bodyMedium)

    if (editing && i != null) {
        var name by remember { mutableStateOf(i.name) }
        var desc by remember { mutableStateOf(i.description) }
        AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text("Kanal") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text("Ad") }, singleLine = true)
                    OutlinedTextField(desc, { desc = it }, label = { Text("Açıklama") }, minLines = 2)
                }
            },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = {
                    editing = false
                    scope.launch {
                        note = try {
                            corvid.setChannelInfo(channel, name, desc)
                            info = i.copy(name = name.trim(), description = desc.trim())
                            onChanged()
                            "Kaydedildi." to false
                        } catch (e: ApiException) {
                            AppViewModel.describe(e) to true
                        }
                    }
                }) { Text("Kaydet") }
            },
            dismissButton = { TextButton(onClick = { editing = false }) { Text("Vazgeç") } },
        )
    }
}

/** A publication: its name, the parts of its address (key, server) and deleting it. */
@Composable
fun EgressDialog(corvid: Corvid, egress: Egress, onClose: (changed: Boolean) -> Unit, panel: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var info by remember { mutableStateOf<EgressInfo?>(null) }
    var name by remember { mutableStateOf(egress.name) }
    var change by remember { mutableStateOf<EgressField?>(null) }
    var newValue by remember { mutableStateOf("") }
    var delete by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("" to false) }
    var changed by remember { mutableStateOf(false) }

    LaunchedEffect(egress.id) {
        try {
            info = corvid.egressInfo(egress).also { name = it.name }
        } catch (e: ApiException) {
            note = AppViewModel.describe(e) to true
        }
    }
    SecureWindow()

    AlertDialog(
        onDismissRequest = { onClose(changed) },
        title = { Text(name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Ad") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                val i = info
                if (i != null) {
                    i.fields.forEach { f ->
                        if (f.secret) SecretValue(f.label, f.value) else {
                            Column {
                                Muted(f.label)
                                Text(f.value, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        TextButton(onClick = {
                            val act = context as? FragmentActivity
                            if (act != null && f.secret) Auth.ask(act, "${f.label} değiştir", { change = f; newValue = "" })
                            else { change = f; newValue = "" }
                        }) { Text("${f.label} değiştir") }
                    }
                    if (i.fields.isEmpty()) Muted("Bu yayının adresinde değiştirilecek bir anahtar yok.")
                }
                Muted("Kalite, ses ve diğer ayarlar panelde.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { onClose(changed); panel() }) { Text("Panelde aç") }
                    TextButton(onClick = { delete = true }) { Text("Sil", color = Tally.faultText) }
                }
                if (note.first.isNotEmpty()) Text(note.first, color = if (note.second) Tally.faultText else Tally.live)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (name.trim() != (info?.name ?: egress.name) && name.isNotBlank()) {
                    scope.launch {
                        try {
                            corvid.renameEgress(egress, name)
                            onClose(true)
                        } catch (e: ApiException) {
                            note = AppViewModel.describe(e) to true
                        }
                    }
                } else onClose(changed)
            }) { Text("Tamam") }
        },
    )

    change?.let { f ->
        AlertDialog(
            onDismissRequest = { change = null },
            title = { Text("Yeni ${f.label.lowercase()}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        newValue, { newValue = it.trim() },
                        label = { Text(f.label) },
                        singleLine = true,
                        visualTransformation = if (f.secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Muted("Yayındaysa yayın kesilmeden yeni adrese geçer.")
                }
            },
            confirmButton = {
                TextButton(enabled = newValue.length >= 4 && newValue != f.value, onClick = {
                    val v = newValue
                    change = null
                    scope.launch {
                        note = try {
                            corvid.setEgressField(egress, f, v)
                            info = corvid.egressInfo(egress)
                            changed = true
                            "${f.label} değişti." to false
                        } catch (e: ApiException) {
                            AppViewModel.describe(e) to true
                        }
                    }
                }) { Text("Kaydet") }
            },
            dismissButton = { TextButton(onClick = { change = null }) { Text("Vazgeç") } },
        )
    }

    if (delete) {
        AlertDialog(
            onDismissRequest = { delete = false },
            title = { Text("$name silinsin mi?") },
            text = { Text("Bu yayın hedefi ve ayarları silinir. Yayındaysa o hedefe yayın durur.") },
            confirmButton = {
                TextButton(onClick = {
                    delete = false
                    scope.launch {
                        try {
                            corvid.deleteEgress(egress)
                            onClose(true)
                        } catch (e: ApiException) {
                            note = AppViewModel.describe(e) to true
                        }
                    }
                }) { Text("Sil", color = Tally.faultText) }
            },
            dismissButton = { TextButton(onClick = { delete = false }) { Text("Vazgeç") } },
        )
    }
}

private val timeFormat = SimpleDateFormat("d MMM HH:mm:ss", Locale.forLanguageTag("tr"))

/** The log of a channel (channel != null) or of the server. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogScreen(corvid: Corvid, channel: Channel?, back: () -> Unit) {
    var lines by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var error by remember { mutableStateOf("") }
    var tick by remember { mutableStateOf(0) }

    LaunchedEffect(tick) {
        try {
            lines = if (channel != null) {
                corvid.channelLog(channel).map { (what, l: LogLine) -> "${timeFormat.format(Date(l.time * 1000))}  $what" to maskSecrets(l.text) }
            } else {
                corvid.serverLog().map { line ->
                    val ts = Regex("ts=(\\S+)").find(line)?.groupValues?.get(1) ?: ""
                    val msg = Regex("msg=\"([^\"]*)\"").find(line)?.groupValues?.get(1) ?: line
                    val level = Regex("level=(\\S+)").find(line)?.groupValues?.get(1) ?: ""
                    "$ts  $level" to maskSecrets(msg + Regex("(id|error)=\"([^\"]*)\"").findAll(line).joinToString("") { "  ${it.groupValues[1]}: ${it.groupValues[2]}" })
                }
            }
            error = ""
        } catch (e: ApiException) {
            error = AppViewModel.describe(e)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (channel != null) "${channel.name}: günlük" else "Sunucu günlüğü") },
                navigationIcon = { IconButton(onClick = back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Geri") } },
                actions = { IconButton(onClick = { tick++ }) { Icon(Icons.Filled.Refresh, contentDescription = "Yenile") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Surround),
            )
        },
        containerColor = Surround,
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (error.isNotEmpty()) item { Text(error, color = Tally.faultText) }
            if (lines.isEmpty() && error.isEmpty()) item { Muted("Kayıt yok.") }
            items(lines) { (head, text) ->
                Column {
                    Muted(head, color = MaterialTheme.colorScheme.secondary)
                    Text(
                        text,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (text.contains("[error]") || text.contains("[fatal]") || head.contains("ERROR")) Tally.faultText else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}
