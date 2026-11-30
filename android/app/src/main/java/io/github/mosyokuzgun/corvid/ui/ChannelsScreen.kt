package io.github.mosyokuzgun.corvid.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.mosyokuzgun.corvid.data.ApiException
import io.github.mosyokuzgun.corvid.data.Channel
import io.github.mosyokuzgun.corvid.data.ChannelStatus
import kotlinx.coroutines.delay

fun onAirWord(s: ChannelStatus?): String = when (s?.onAir?.onair) {
    null -> "…"
    "source" -> "Yayında: ana kaynak"
    "stream" -> "Yayında: yedek yayın"
    "slate" -> "Yayında: bekleme görseli"
    else -> when {
        s.progress.order == "start" && s.progress.state == "connecting" -> "Bağlanıyor"
        s.progress.order == "start" -> "Kaynak yok"
        else -> "Kapalı"
    }
}

fun onAirColor(s: ChannelStatus?) = when (s?.onAir?.onair) {
    "source" -> Tally.live
    "stream", "slate" -> Tally.standby
    else -> if (s != null && s.progress.order == "start") Tally.fault else Tally.off
}

@Composable
fun ChannelsScreen(vm: AppViewModel, padding: PaddingValues, open: (Channel) -> Unit, panel: (String) -> Unit) {
    val corvid = vm.corvid ?: return
    val status = remember { mutableStateMapOf<String, ChannelStatus>() }
    val posters = remember { mutableStateMapOf<String, String>() }
    var tick by remember { mutableLongStateOf(0L) }
    var refreshing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    suspend fun poll() {
        for (ch in vm.channels) {
            try {
                if (!posters.containsKey(ch.channelid)) posters[ch.channelid] = corvid.preview(ch).second
                status[ch.channelid] = corvid.status(ch)
            } catch (_: ApiException) {
            }
        }
        tick = System.currentTimeMillis() / 10_000
    }

    LaunchedEffect(vm.channels) {
        while (true) {
            poll()
            delay(5000)
        }
    }

    ChannelList(
        vm.channels, status, posters, tick, vm.loadError, padding, refreshing,
        onRefresh = {
            refreshing = true
            scope.launch {
                vm.reload()
                poll()
                refreshing = false
            }
        },
        open = open,
        onAdd = if (corvid.canEdit) ({ panel("/") }) else null,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChannelList(
    channels: List<Channel>,
    status: Map<String, ChannelStatus>,
    posters: Map<String, String>,
    tick: Long,
    loadError: String,
    padding: PaddingValues,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    open: (Channel) -> Unit,
    onAdd: (() -> Unit)?,
) {
    PullToRefreshBox(isRefreshing = refreshing, onRefresh = onRefresh, modifier = Modifier.fillMaxSize().padding(padding)) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (loadError.isNotEmpty()) {
                item { Text(loadError, color = Tally.faultText) }
            }
            if (channels.isEmpty() && loadError.isEmpty()) {
                item { Muted("Henüz kanal yok.") }
            }
            items(channels, key = { it.channelid }) { ch ->
                val s = status[ch.channelid]
                ChannelCard(ch, s, posters[ch.channelid], tick) { open(ch) }
            }
            if (onAdd != null) {
                item {
                    OutlinedButton(onClick = onAdd, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Filled.Add, contentDescription = null)
                        Text("  Kanal ekle")
                    }
                }
            }
        }
    }
}

@Composable
private fun ChannelCard(ch: Channel, s: ChannelStatus?, poster: String?, tick: Long, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Paper)
            .clickable(onClick = onClick),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black)) {
            if (poster != null && s != null && s.live) {
                AsyncImage(
                    model = "$poster?t=$tick",
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                if (s != null && !s.live) Muted("Kapalı", Modifier.align(Alignment.Center))
            }
            // the tally light, as on a camera
            Row(
                Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp)
                    .background(Color(0xB3000000), RoundedCornerShape(50))
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Dot(onAirColor(s), 9.dp)
                Text(onAirWord(s), style = MaterialTheme.typography.labelLarge, color = Color.White)
            }
        }
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    ch.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (s != null && s.live && s.stats.bitrate > 0) Muted("${number(s.stats.bitrate)} kbit/s")
            }
            if (s != null) {
                val parts = buildList {
                    lineWord(s.sourceLine)?.let { add("Kaynak: " + it.lowercase()) }
                    if (s.egresses.isNotEmpty()) {
                        val on = s.egresses.count { it.progress.order == "start" }
                        val live = s.egresses.count { it.progress.state == "connected" }
                        add(if (on == 0) "Hedefler kapalı" else "Hedefler: $live/$on yayında")
                    }
                    if (s.record.writing) add("Kaydediliyor")
                }
                if (parts.isNotEmpty()) Muted(parts.joinToString("   "))
            }
        }
    }
}
