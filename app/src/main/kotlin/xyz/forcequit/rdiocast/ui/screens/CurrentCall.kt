package xyz.forcequit.rdiocast.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import xyz.forcequit.rdiocast.data.protocol.patchNames
import xyz.forcequit.rdiocast.ui.components.PatchLine
import xyz.forcequit.rdiocast.audio.QueuedCall
import xyz.forcequit.rdiocast.data.protocol.SystemDto
import xyz.forcequit.rdiocast.data.protocol.TalkgroupDto
import xyz.forcequit.rdiocast.data.repository.HoldState
import xyz.forcequit.rdiocast.ui.components.LcdBigText
import xyz.forcequit.rdiocast.ui.components.LcdSpacerSmall
import xyz.forcequit.rdiocast.ui.components.LcdText
import xyz.forcequit.rdiocast.ui.theme.RdioPalette
import xyz.forcequit.rdiocast.util.parseIsoInstant
import java.text.SimpleDateFormat
import java.util.Date

private const val NOTHING = "—"

/** The call being played, or the idle display when [playing] is null. */
@Composable
fun CurrentCall(
    playing: QueuedCall?,
    system: SystemDto?,
    talkgroup: TalkgroupDto?,
    color: Color,
    queued: Int,
    delayMs: Long,
    jumpedMs: Long,
    held: HoldState,
    transcript: String?,
    timeFmt: SimpleDateFormat,
    dateFmt: SimpleDateFormat,
    titleSize: Float = 24f,
) {
    val call = playing?.call
    val shortLabel = talkgroup?.label?.ifBlank { null } ?: playing?.talkgroupLabel?.ifBlank { null }
    val title = talkgroup?.name?.ifBlank { null }
        ?: playing?.talkgroupName?.ifBlank { null }
        ?: shortLabel
        ?: call?.let { "TG ${it.talkgroup}" }
        ?: "Idle"
    val details = remember(call?.id, title, shortLabel, talkgroup?.tag) {
        val heardAt = call?.let { parseIsoInstant(it.dateTime) }
            ?.let { "${dateFmt.format(it)} ${timeFmt.format(it)}" }
        listOfNotNull(shortLabel.takeIf { it != title }, talkgroup?.tag?.ifBlank { null }, heardAt)
            .joinToString(" · ")
            .ifEmpty { NOTHING }
    }

    Column(Modifier.fillMaxWidth()) {
        ClockRow(timeFmt, queued, delayMs, jumpedMs)
        LcdSpacerSmall()
        Row(
            // Stays this tall with no tag, so the display doesn't jump between calls.
            Modifier.fillMaxWidth().heightIn(min = 19.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) {
                if (call != null) {
                    val name = system?.label?.ifBlank { null } ?: playing.systemLabel?.ifBlank { null }
                    SystemTag(name ?: "System ${call.system}", color)
                }
            }
            when (held) {
                is HoldState.System -> HoldFlag("HOLD SYS")
                is HoldState.Talkgroup -> HoldFlag("HOLD TG")
                HoldState.None -> Unit
            }
        }
        LcdSpacerSmall()
        LcdBigText(title, size = titleSize)
        LcdText(details, size = 13f, muted = true, maxLines = Int.MAX_VALUE)
        if (call != null) PatchLine(system.patchNames(call.talkgroup, call.patches), Modifier.padding(top = 2.dp), size = 13f)
        LcdSpacerSmall()
        Row(
            Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val box = Modifier.weight(1f).fillMaxHeight()
            StatBox("FREQ", if (call == null) NOTHING else formatFrequency(call.frequency), box)
            StatBox("TGID", call?.talkgroup?.toString() ?: NOTHING, box)
            StatBox("UID", call?.source?.toString() ?: NOTHING, box)
        }
        Spacer(Modifier.height(10.dp))
        TranscriptPanel(transcript, color)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ClockRow(timeFmt: SimpleDateFormat, queued: Int, delayMs: Long, jumpedMs: Long) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1000 - now % 1000)
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        LcdText(timeFmt.format(Date(now)))
        FlowRow(
            Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
        ) {
            LcdText("Queue: $queued")
            val behind = formatDelayMs(delayMs)
            if (behind.isNotEmpty()) LcdText("Delay: $behind", color = RdioPalette.Accent)
            val jumped = formatDelayMs(jumpedMs)
            if (jumped.isNotEmpty()) LcdText("-$jumped", color = RdioPalette.Red)
        }
    }
}

/**
 * Live-transcript panel under the call info. Reserves two lines of vertical space so the
 * LCD layout doesn't shift when text arrives, shows an "—" placeholder
 * when empty, and uses the active system / talkgroup LED color as the
 * left-border tint.
 */
@Composable
private fun TranscriptPanel(
    transcript: String?,
    ledColor: Color,
) {
    val text = transcript?.trim().orEmpty()
    val hasText = text.isNotBlank()
    val borderTint = if (hasText) ledColor.copy(alpha = 0.55f) else Color(0x33FFFFFF)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(Color(0x33000000), RoundedCornerShape(6.dp))
            .border(1.dp, borderTint, RoundedCornerShape(6.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        LcdText(
            text = "TRANSCRIPT",
            size = 9f,
            weight = FontWeight.Bold,
            color = if (hasText) ledColor else RdioPalette.TextMuted,
        )
        if (hasText) {
            // No maxLines cap: long transcripts should show in full so the
            // user can read everything Whisper returned without scrolling
            // to a different screen.
            Text(
                text = text,
                color = RdioPalette.TextMain,
                style = TextStyle(
                    fontSize = 13.sp,
                    lineHeight = 17.sp,
                    fontWeight = FontWeight.Normal,
                ),
                minLines = 2,
            )
        } else {
            Text(
                text = "—",
                color = RdioPalette.TextSoft,
                style = TextStyle(
                    fontSize = 13.sp,
                    lineHeight = 17.sp,
                    fontWeight = FontWeight.Normal,
                ),
                minLines = 2,
            )
        }
    }
}

@Composable
private fun StatBox(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(6.dp))
            .background(CardFill)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        LcdText(text = label, size = 9.5f, muted = true, lineHeight = 13f)
        LcdText(text = value, size = 12.5f, lineHeight = 17f, maxLines = Int.MAX_VALUE)
    }
}

@Composable
private fun HoldFlag(text: String) {
    Box(
        Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(Color(0x4DEF4444))
            .border(width = 1.dp, color = Color(0x80EF4444), shape = RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 1.dp),
    ) {
        LcdText(
            text = text,
            size = 10f,
            weight = FontWeight.Bold,
            color = Color(0xFFFCA5A5),
        )
    }
}

/** Formats a delay in ms as M:SS (or H:MM:SS past an hour). Empty when <= 0. */
private fun formatDelayMs(ms: Long): String {
    val total = (ms / 1000).toInt()
    if (total <= 0) return ""
    val hours = total / 3600
    val minutes = (total % 3600) / 60
    val seconds = total % 60
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%d:%02d".format(minutes, seconds)
    }
}

private fun formatFrequency(f: Double?): String {
    if (f == null || f == 0.0) return "0"
    // the server sends Hz
    return f.toLong().toString()
}
