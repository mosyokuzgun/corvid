package io.github.mosyokuzgun.corvid.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.mosyokuzgun.corvid.data.LineReport
import io.github.mosyokuzgun.corvid.data.Progress
import java.util.Locale

@Composable
fun Dot(color: Color, size: Dp = 10.dp) {
    Box(Modifier.size(size).background(color, CircleShape))
}

@Composable
fun Card(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .background(Paper, RoundedCornerShape(12.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) { content() }
}

@Composable
fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
}

@Composable
fun Muted(text: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Text(text, modifier = modifier, style = MaterialTheme.typography.bodyMedium, color = color)
}

/** A choice from a short list: a button that opens a menu. */
@Composable
fun <T> Choice(label: String, current: T, options: List<Pair<T, String>>, onPick: (T) -> Unit, enabled: Boolean = true) {
    var open by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Muted(label)
        Box {
            OutlinedButton(onClick = { open = true }, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
                Text(
                    options.firstOrNull { it.first == current }?.second ?: "",
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                options.forEach { (v, text) ->
                    DropdownMenuItem(text = { Text(text) }, onClick = {
                        open = false
                        onPick(v)
                    })
                }
            }
        }
    }
}

// ---- words, as in the panel ----

fun feedWord(state: String?): String = when (state) {
    "onair" -> "Yayında"
    "ready" -> "Hazır"
    "waiting" -> "Bekliyor"
    "connecting" -> "Bağlanıyor"
    "lost" -> "Kayıp"
    else -> "Kapalı"
}

fun feedColor(state: String?): Color = when (state) {
    "onair" -> Tally.live
    "ready" -> Tally.standby
    "waiting", "connecting" -> Tally.standby
    "lost" -> Tally.fault
    else -> Tally.off
}

fun lineWord(r: LineReport?): String? = when {
    r == null -> null
    !r.connected -> "Gönderen yok"
    r.level == "bad" -> "Hat zayıf"
    r.level == "unstable" -> "Hat dalgalı"
    else -> "Hat iyi"
}

fun lineColor(r: LineReport?): Color = when {
    r == null || !r.connected -> Tally.off
    r.level == "bad" -> Tally.fault
    r.level == "unstable" -> Tally.standby
    else -> Tally.live
}

fun egressWord(p: Progress): String = when {
    p.order != "start" -> "Kapalı"
    p.state == "connected" -> "Yayında"
    p.state == "error" -> "Hata, yeniden deniyor"
    else -> "Bağlanıyor"
}

fun egressColor(p: Progress): Color = when {
    p.order != "start" -> Tally.off
    p.state == "connected" -> Tally.live
    p.state == "error" -> Tally.fault
    else -> Tally.standby
}

fun duration(seconds: Double): String {
    val s = seconds.toLong().coerceAtLeast(0)
    return String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, (s % 3600) / 60, s % 60)
}

fun number(v: Double, digits: Int = 0): String = String.format(Locale.forLanguageTag("tr"), "%,.${digits}f", v)

@Composable
fun StateRow(title: String, word: String, color: Color, extra: String? = null, extraColor: Color = Tally.off) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Dot(color)
        Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        if (extra != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Dot(extraColor, 8.dp)
                Muted(extra)
            }
        }
        Text(word, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
    }
}
