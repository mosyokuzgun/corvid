package io.github.mosyokuzgun.corvid.ui

import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material.icons.filled.Tune
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import io.github.mosyokuzgun.corvid.data.ApiException
import io.github.mosyokuzgun.corvid.data.Channel
import io.github.mosyokuzgun.corvid.data.ChannelStatus
import io.github.mosyokuzgun.corvid.data.Egress
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(UnstableApi::class)
@Composable
fun Preview(url: String, playing: Boolean) {
    val context = LocalContext.current
    var muted by remember { mutableStateOf(true) }
    var attempt by remember { mutableIntStateOf(0) }
    val player = remember {
        val http = (context.applicationContext as io.github.mosyokuzgun.corvid.CorvidApp).http
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(
                androidx.media3.exoplayer.source.DefaultMediaSourceFactory(androidx.media3.datasource.okhttp.OkHttpDataSource.Factory(http)),
            )
            .build().apply {
            volume = 0f
            playWhenReady = true
        }
    }
    DisposableEffect(Unit) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                attempt++ // the HLS may not be there yet: try again shortly
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }
    LaunchedEffect(url, playing, attempt) {
        if (!playing || url.isEmpty()) {
            player.stop()
            return@LaunchedEffect
        }
        if (attempt > 0) delay(3000)
        player.setMediaItem(MediaItem.fromUri(url))
        player.prepare()
    }
    LaunchedEffect(muted) { player.volume = if (muted) 0f else 1f }

    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .background(Color.Black, RoundedCornerShape(10.dp)),
    ) {
        if (playing) {
            AndroidView(
                factory = {
                    PlayerView(it).apply {
                        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        this.player = player
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
            IconButton(onClick = { muted = !muted }, modifier = Modifier.align(Alignment.BottomEnd)) {
                Icon(
                    if (muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                    contentDescription = if (muted) "Sesi aç" else "Sesi kapat",
                    tint = Color.White,
                )
            }
        } else {
            Muted("Görüntü yok", Modifier.align(Alignment.Center))
        }
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChannelScreen(vm: AppViewModel, channel: Channel, back: () -> Unit, panel: (String) -> Unit) {
    val corvid = vm.corvid ?: return
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<ChannelStatus?>(null) }
    var error by remember { mutableStateOf("") }
    var urls by remember { mutableStateOf("" to "") }
    var confirm by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    var showLog by remember { mutableStateOf(false) }
    var egressOpen by remember { mutableStateOf<Egress?>(null) }

    suspend fun refresh() {
        try {
            val s = corvid.status(channel)
            status = s
            error = ""
            if (s.progress.order == "start") corvid.ensureFallbacks(channel, s.progress.state == "connected")
        } catch (e: ApiException) {
            error = AppViewModel.describe(e)
        }
    }

    LaunchedEffect(channel.channelid) {
        try {
            urls = corvid.preview(channel)
        } catch (_: ApiException) {
        }
        while (true) {
            refresh()
            delay(2000)
        }
    }

    fun act(block: suspend () -> Unit) {
        working = true
        scope.launch {
            try {
                block()
            } catch (e: ApiException) {
                error = AppViewModel.describe(e)
            }
            refresh()
            working = false
        }
    }

    if (showLog) {
        androidx.activity.compose.BackHandler { showLog = false }
        LogScreen(corvid, channel) { showLog = false }
        return
    }

    ChannelBody(
        channel = channel,
        status = status,
        canEdit = corvid.canEdit,
        error = error,
        working = working,
        previewUrl = urls.first,
        back = back,
        onConnect = { act { corvid.connect(channel) } },
        onDisconnect = { confirm = true },
        onRecord = { on -> act { corvid.setRecord(channel, on) } },
        onEgress = { e, on -> act { corvid.setEgress(e, on) } },
        panel = panel,
        onEgressOpen = { egressOpen = it },
        extra = { ChannelSettingsCard(corvid, channel, onLog = { showLog = true }, onChanged = { vm.reload() }) },
    )

    egressOpen?.let { e ->
        EgressDialog(corvid, e, onClose = { changed ->
            egressOpen = null
            if (changed) vm.reload()
        }, panel = {
            val parts = e.id.split(":")
            panel("/${channel.channelid}/publication/${parts.getOrNull(2)}/${parts.getOrNull(3)}")
        })
    }

    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Yayın bitirilsin mi?") },
            text = { Text("Kaynak, yedek, kayıt ve yayın hedefleri durur. İzleyiciler yayını kaybeder.") },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    act { corvid.disconnect(channel) }
                }) { Text("Bitir", color = Tally.faultText) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Vazgeç") } },
        )
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChannelBody(
    channel: Channel,
    status: ChannelStatus?,
    canEdit: Boolean,
    error: String,
    working: Boolean,
    previewUrl: String,
    back: () -> Unit,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onRecord: (Boolean) -> Unit,
    onEgress: (Egress, Boolean) -> Unit,
    panel: (String) -> Unit = {},
    onEgressOpen: ((Egress) -> Unit)? = null,
    extra: @Composable () -> Unit = {},
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(channel.name) },
                navigationIcon = {
                    IconButton(onClick = back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Geri") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Surround),
            )
        },
        containerColor = Surround,
    ) { padding ->
        val s = status
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Preview(previewUrl, s != null && (s.progress.state == "connected" || s.relay))

            if (error.isNotEmpty()) Text(error, color = Tally.faultText)

            Card {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Dot(onAirColor(s), 12.dp)
                    Text(onAirWord(s), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                }
                if (s != null) {
                    StateRow("Ana kaynak", feedWord(s.onAir.feeds.source), feedColor(s.onAir.feeds.source), lineWord(s.sourceLine), lineColor(s.sourceLine))
                    if (channel.fallback) {
                        s.onAir.feeds.stream?.let {
                            StateRow("Yedek yayın", feedWord(it), feedColor(it), lineWord(s.backupLine), lineColor(s.backupLine))
                        }
                        s.onAir.feeds.slate?.let { StateRow("Bekleme görseli", feedWord(it), feedColor(it)) }
                    }
                    if (s.live && s.stats.state == "connected") {
                        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                            Muted("${number(s.stats.bitrate)} kbit/s")
                            Muted("${number(s.stats.fps)} fps")
                            Muted(duration(s.stats.time))
                        }
                    }
                    if (s.progress.state == "error" && s.progress.order == "start" && s.onAir.onair == "none") {
                        Muted("Kaynak gelmiyor. Gönderen (OBS, kamera) açık mı, adres ve anahtar doğru mu?", color = Tally.faultText)
                    }
                }
            }

            if (canEdit && s != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (s.progress.order == "start") {
                        Button(
                            onClick = onDisconnect,
                            enabled = !working,
                            colors = ButtonDefaults.buttonColors(containerColor = Tally.fault, contentColor = Color.White),
                            modifier = Modifier.weight(1f),
                        ) { Text("Bağlantıyı kes") }
                    } else {
                        Button(
                            onClick = onConnect,
                            enabled = !working,
                            modifier = Modifier.weight(1f),
                        ) { Text("Bağlan") }
                    }
                    if (s.record.exists) {
                        OutlinedButton(
                            onClick = { onRecord(!s.record.running) },
                            enabled = !working && (s.record.running || s.live),
                        ) {
                            Dot(if (s.record.writing) Tally.fault else Tally.off, 8.dp)
                            Text(if (s.record.running) "  Kaydı durdur" else "  Kayıt")
                        }
                    }
                }
            }

            if (s != null && s.egresses.isNotEmpty()) {
                Card {
                    SectionTitle("Yayın hedefleri")
                    s.egresses.forEach { e ->
                        Row(
                            Modifier.clickable(enabled = canEdit) {
                                if (onEgressOpen != null) onEgressOpen(e.egress)
                                else {
                                    val parts = e.egress.id.split(":")
                                    panel("/${channel.channelid}/publication/${parts.getOrNull(2)}/${parts.getOrNull(3)}")
                                }
                            },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Dot(egressColor(e.progress))
                            Column(Modifier.weight(1f)) {
                                Text(e.egress.name)
                                Muted(egressWord(e.progress))
                            }
                            if (canEdit) {
                                Switch(
                                    checked = e.progress.order == "start",
                                    enabled = !working,
                                    onCheckedChange = { on -> onEgress(e.egress, on) },
                                )
                            }
                        }
                    }
                }
            }

            Card {
                SectionTitle("Ayarlar")
                if (canEdit) {
                    Shortcut(Icons.Filled.Tune, "Kanal ayarları", "Kaynak, görüntü, ses, yedek ve kayıt") { panel("/${channel.channelid}/edit") }
                    Shortcut(Icons.Filled.Add, "Yayın hedefi ekle", "YouTube, Facebook, Twitch ve diğerleri") { panel("/${channel.channelid}/publication") }
                    Shortcut(Icons.Filled.Share, "Oynatıcı ve paylaşım", "Web oynatıcı, izleme kodları") { panel("/${channel.channelid}/publication/player") }
                }
                extra()
                Shortcut(Icons.Filled.Timeline, "Durum ve olaylar", "Panelde geçmiş ve süreçler") { panel("/${channel.channelid}/status") }
            }
        }
    }

}

@Composable
fun Shortcut(icon: ImageVector, title: String, detail: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f)) {
            Text(title)
            Muted(detail)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
