package io.github.mosyokuzgun.corvid.ui

import androidx.compose.foundation.clickable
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
fun ChannelsScreen(vm: AppViewModel, padding: PaddingValues, open: (Channel) -> Unit) {
    val corvid = vm.corvid ?: return
    val status = remember { mutableStateMapOf<String, ChannelStatus>() }

    LaunchedEffect(vm.channels) {
        while (true) {
            for (ch in vm.channels) {
                try {
                    status[ch.channelid] = corvid.status(ch)
                } catch (_: ApiException) {
                }
            }
            delay(5000)
        }
    }

    ChannelList(vm.channels, status, vm.loadError, padding, open)
}

@Composable
fun ChannelList(channels: List<Channel>, status: Map<String, ChannelStatus>, loadError: String, padding: PaddingValues, open: (Channel) -> Unit) {
    LazyColumn(
        Modifier.fillMaxSize().padding(padding),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (loadError.isNotEmpty()) {
            item { Text(loadError, color = Tally.faultText) }
        }
        if (channels.isEmpty() && loadError.isEmpty()) {
            item { Muted("Henüz kanal yok. Kanallar paneldeki kanal sihirbazıyla kurulur.") }
        }
        items(channels, key = { it.channelid }) { ch ->
            val s = status[ch.channelid]
            Card(Modifier.clickable { open(ch) }) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Dot(onAirColor(s), 12.dp)
                    Column(Modifier.weight(1f)) {
                        Text(ch.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Muted(onAirWord(s))
                    }
                    if (s != null && s.live && s.stats.bitrate > 0) {
                        Muted("${number(s.stats.bitrate)} kbit/s")
                    }
                }
                if (s != null && s.egresses.isNotEmpty()) {
                    val on = s.egresses.count { it.progress.order == "start" }
                    val live = s.egresses.count { it.progress.state == "connected" }
                    Muted(
                        if (on == 0) "Yayın hedefleri kapalı (${s.egresses.size})"
                        else "Yayın hedefleri: $live / $on yayında",
                    )
                }
            }
        }
    }
}
