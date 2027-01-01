package xyz.forcequit.rdiocast.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import xyz.forcequit.rdiocast.ui.theme.RdioPalette

/** What the status light shows. */
data class StatusLight(
    val color: Color,
    val secondColor: Color,
    val playing: Boolean,
    val paused: Boolean,
    /** Two lights side by side, as set on the server. */
    val dual: Boolean,
    val alternating: Boolean,
)

/** Connection chip, server name or [middle] in its place, help button and status light. */
@Composable
fun TopBar(
    title: String,
    connectionName: String?,
    light: StatusLight,
    onOpenConnections: () -> Unit,
    onOpenHelp: () -> Unit,
    modifier: Modifier = Modifier,
    middle: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SwitchConnectionChip(connectionName?.ifBlank { null } ?: "Connections", onOpenConnections)
        if (middle != null) Box(Modifier.weight(1f)) { middle() } else ServerTitle(title, Modifier.weight(1f))
        HelpButton(onOpenHelp)
        if (light.dual) {
            DualLedIndicator(
                color1 = light.color,
                color2 = light.secondColor,
                on = light.playing,
                paused = light.paused,
                wigWag = light.alternating,
            )
        } else {
            RoundLight(light.color, lit = light.playing, fading = light.paused)
        }
    }
}

@Composable
private fun HelpButton(onClick: () -> Unit) {
    Box(
        Modifier
            .size(34.dp)
            .clip(CircleShape)
            .background(RdioPalette.Surface, CircleShape)
            .border(1.dp, RdioPalette.BorderSubtle, CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "Help" },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            "?",
            modifier = Modifier.clearAndSetSemantics { },
            style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = RdioPalette.TextMain),
        )
    }
}

@Composable
private fun ServerTitle(title: String, modifier: Modifier) {
    val long = title.length > 18
    Text(
        text = title.uppercase(),
        modifier = modifier,
        color = RdioPalette.TextMuted,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis,
        style = TextStyle(
            fontSize = if (long) 12.sp else 15.sp,
            lineHeight = if (long) 16.sp else 20.sp,
            letterSpacing = if (long) 1.sp else 2.sp,
            fontWeight = FontWeight.Medium,
        ),
    )
}

@Composable
private fun RoundLight(color: Color, lit: Boolean, fading: Boolean) {
    val strength = if (lit && fading) {
        rememberInfiniteTransition(label = "status light").animateFloat(
            initialValue = 1f,
            targetValue = 0.1f,
            animationSpec = infiniteRepeatable(tween(1800), RepeatMode.Reverse),
            label = "fade",
        )
    } else {
        null
    }
    Canvas(Modifier.size(26.dp)) {
        val bulb = 7.dp.toPx()
        if (!lit) {
            drawCircle(Color(0xFF475569), bulb)
            return@Canvas
        }
        val alpha = strength?.value ?: 1f
        val halo = size.minDimension / 2
        drawCircle(
            brush = Brush.radialGradient(
                bulb / halo to color.copy(alpha = 0.5f),
                1f to color.copy(alpha = 0f),
                radius = halo,
            ),
            radius = halo,
            alpha = alpha,
        )
        drawCircle(color, bulb, alpha = alpha)
    }
}
