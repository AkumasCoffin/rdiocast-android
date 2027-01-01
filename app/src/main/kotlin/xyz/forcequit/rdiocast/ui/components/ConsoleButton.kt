package xyz.forcequit.rdiocast.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import xyz.forcequit.rdiocast.audio.TapTone
import xyz.forcequit.rdiocast.ui.LocalTapSounds
import xyz.forcequit.rdiocast.ui.theme.RdioPalette

/** The small light in a button's corner. */
enum class ButtonLight(internal val color: Color?) {
    None(null),
    Red(RdioPalette.Red),
    Green(RdioPalette.Green),
    Amber(RdioPalette.Yellow),
}

/** Everything that makes up a button except its place on the screen. */
data class ButtonSpec(
    val label: String,
    val onClick: () -> Unit,
    val light: ButtonLight = ButtonLight.None,
    val tone: TapTone = TapTone.Tap,
    val enabled: Boolean = true,
    val accent: Boolean = false,
    val icon: ImageVector? = null,
)

private val CornerSize = 12.dp
private val Outline = 1.dp
private val LightSize = 6.dp
private val LightInset = 7.dp
private val Fill = Color(0xFF0E1628)

/** Which side of a button carries on into its neighbour. */
private enum class Seam { None, AtEnd, AtStart }

/**
 * Console style button. When it is not [enabled] a press still answers, with the
 * blocked sound, but does nothing else.
 */
@Composable
fun ConsoleButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    state: ButtonLight = ButtonLight.None,
    tone: TapTone = TapTone.Tap,
    enabled: Boolean = true,
    accent: Boolean = false,
    minHeight: Dp = 56.dp,
    pulse: Boolean = true,
    icon: ImageVector? = null,
) {
    ConsoleButton(ButtonSpec(label, onClick, state, tone, enabled, accent, icon), modifier, minHeight, pulse)
}

@Composable
fun ConsoleButton(
    spec: ButtonSpec,
    modifier: Modifier = Modifier,
    minHeight: Dp = 56.dp,
    pulse: Boolean = true,
) {
    ButtonFace(spec, Seam.None, minHeight, pulse, modifier)
}

/** Two buttons in one outline, with a line between them. */
@Composable
fun ConsoleButtonPair(
    first: ButtonSpec,
    second: ButtonSpec,
    modifier: Modifier = Modifier,
    minHeight: Dp = 56.dp,
    pulse: Boolean = true,
) {
    Row(modifier.height(IntrinsicSize.Min)) {
        val half = Modifier.weight(1f).fillMaxHeight()
        ButtonFace(first, Seam.AtEnd, minHeight, pulse, half)
        ButtonFace(second, Seam.AtStart, minHeight, pulse, half)
    }
}

@Composable
private fun ButtonFace(
    spec: ButtonSpec,
    seam: Seam,
    minHeight: Dp,
    pulse: Boolean,
    modifier: Modifier,
) {
    val sounds = LocalTapSounds.current
    val glow = if (pulse && spec.light != ButtonLight.None) rememberGlow() else null
    val shape = when (seam) {
        Seam.None -> RoundedCornerShape(CornerSize)
        Seam.AtEnd -> RoundedCornerShape(topStart = CornerSize, bottomStart = CornerSize)
        Seam.AtStart -> RoundedCornerShape(topEnd = CornerSize, bottomEnd = CornerSize)
    }

    Box(
        modifier
            .heightIn(min = minHeight)
            .clip(shape)
            .buttonFace(spec, seam, glow)
            .semantics {
                if (spec.light != ButtonLight.None) {
                    stateDescription = if (spec.light == ButtonLight.Red) "Off" else "On"
                }
                if (!spec.enabled) disabled()
            }
            .clickable(role = Role.Button) {
                sounds?.play(if (spec.enabled) spec.tone else TapTone.Blocked)
                if (spec.enabled) spec.onClick()
            }
            // Keeps the first line of a wrapped label below the light.
            .padding(horizontal = 6.dp, vertical = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        ButtonContent(spec)
    }
}

@Composable
private fun ButtonContent(spec: ButtonSpec) {
    if (spec.icon == null) {
        ButtonLabel(spec)
    } else {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(spec.icon, contentDescription = null, tint = spec.ink(), modifier = Modifier.size(22.dp))
            ButtonLabel(spec)
        }
    }
}

private fun ButtonSpec.ink(): Color {
    val color = if (accent) RdioPalette.Accent else RdioPalette.TextMain
    return if (enabled) color else color.copy(alpha = 0.4f)
}

@Composable
private fun ButtonLabel(spec: ButtonSpec) {
    Text(
        text = spec.label,
        color = spec.ink(),
        textAlign = TextAlign.Center,
        style = TextStyle(
            fontSize = 12.sp,
            lineHeight = 15.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp,
        ),
    )
}

/** How a button looks, for the help and the preset editor. It can't be pressed, and screen readers pass over it. */
@Composable
fun ButtonPicture(
    label: String,
    light: ButtonLight,
    accent: Boolean,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
) {
    val spec = ButtonSpec(label, onClick = {}, light = light, accent = accent, icon = icon)
    Box(
        modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(CornerSize))
            .buttonFace(spec, Seam.None, glow = null)
            .clearAndSetSemantics { }
            .padding(horizontal = 4.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        ButtonContent(spec)
    }
}

@Composable
private fun rememberGlow(): State<Float> =
    rememberInfiniteTransition(label = "button light").animateFloat(
        initialValue = 1f,
        targetValue = 0.45f,
        animationSpec = infiniteRepeatable(tween(1400, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "glow",
    )

private fun Modifier.buttonFace(spec: ButtonSpec, seam: Seam, glow: State<Float>?) = drawWithCache {
    val light = spec.light.color
    val line = Outline.toPx()
    val lineColor = when {
        spec.accent -> RdioPalette.Accent
        light != null -> light.copy(alpha = 0.5f)
        else -> RdioPalette.BorderSubtle
    }
    val wash = light?.let {
        Brush.linearGradient(
            0f to it.copy(alpha = 0.22f),
            0.8f to it.copy(alpha = 0f),
            start = Offset.Zero,
            end = Offset(size.width, size.height),
        )
    }

    // The outline runs on past a seam, where the clip hides it. The second
    // button draws the line between the two.
    val corner = CornerRadius(CornerSize.toPx() - line / 2)
    val beyond = CornerSize.toPx() * 2
    val leftToRight = layoutDirection == LayoutDirection.Ltr
    val seamOnRight = seam != Seam.None && (seam == Seam.AtEnd) == leftToRight
    val seamOnLeft = seam != Seam.None && !seamOnRight
    val left = if (seamOnLeft) -beyond else line / 2
    val right = if (seamOnRight) size.width + beyond else size.width - line / 2
    val outlineSize = Size(right - left, size.height - line)
    val dividerX = if (leftToRight) line / 2 else size.width - line / 2

    val dotRadius = LightSize.toPx() / 2
    val dotEdge = LightInset.toPx() + dotRadius
    val dot = Offset(if (leftToRight) size.width - dotEdge else dotEdge, dotEdge)

    onDrawBehind {
        drawRect(Fill)
        if (wash != null) drawRect(wash)
        drawRoundRect(
            color = lineColor,
            topLeft = Offset(left, line / 2),
            size = outlineSize,
            cornerRadius = corner,
            style = Stroke(line),
        )
        if (seam == Seam.AtStart) {
            drawLine(lineColor, Offset(dividerX, 0f), Offset(dividerX, size.height), line)
        }
        if (light != null) drawCircle(light, dotRadius, dot, alpha = glow?.value ?: 1f)
    }
}
