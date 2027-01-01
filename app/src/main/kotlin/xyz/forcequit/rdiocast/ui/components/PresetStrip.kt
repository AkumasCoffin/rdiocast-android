package xyz.forcequit.rdiocast.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import xyz.forcequit.rdiocast.audio.TapTone
import xyz.forcequit.rdiocast.data.prefs.PresetDto
import xyz.forcequit.rdiocast.ui.LocalTapSounds
import xyz.forcequit.rdiocast.ui.theme.RdioPalette

/**
 * The presets between the display and the buttons, in one row that scrolls
 * sideways: the ones that switch first, then the extras. Nothing is drawn when there are none.
 */
@Composable
fun PresetStrip(
    presets: List<PresetDto>,
    inUse: Set<String>,
    showIcons: Boolean,
    showNames: Boolean,
    modifier: Modifier = Modifier,
    onTap: (PresetDto) -> Unit,
) {
    if (presets.isEmpty()) return
    val (extras, mains) = presets.partition { it.extra }
    Row(
        modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        mains.forEach { PresetKey(it, it.id in inUse, showIcons, showNames) { onTap(it) } }
        if (mains.isNotEmpty() && extras.isNotEmpty()) {
            Box(Modifier.size(width = 1.dp, height = 24.dp).background(RdioPalette.BorderSubtle))
        }
        extras.forEach { PresetKey(it, it.id in inUse, showIcons, showNames) { onTap(it) } }
    }
}

@Composable
private fun PresetKey(
    preset: PresetDto,
    on: Boolean,
    showIcon: Boolean,
    showName: Boolean,
    onClick: () -> Unit,
) {
    val sounds = LocalTapSounds.current
    val shape = RoundedCornerShape(10.dp)
    val icon = if (showIcon) presetIcon(preset.icon) else null
    // A preset without an icon would be a blank button.
    val named = showName || icon == null
    Row(
        Modifier
            .height(40.dp)
            .widthIn(min = 48.dp, max = 220.dp)
            .clip(shape)
            .background(if (on) RdioPalette.GreenSoft else RdioPalette.Surface)
            .border(1.dp, if (on) RdioPalette.Green.copy(alpha = 0.6f) else RdioPalette.BorderSubtle, shape)
            .semantics(mergeDescendants = true) {
                stateDescription = if (on) "On" else "Off"
                if (!named) contentDescription = preset.name
            }
            .clickable(role = Role.Button) {
                sounds?.play(if (preset.extra && on) TapTone.Down else TapTone.Up)
                onClick()
            }
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    ) {
        val ink = if (on) RdioPalette.TextMain else RdioPalette.TextMuted
        if (icon != null) Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(20.dp))
        if (named) {
            Text(
                preset.name.uppercase(),
                color = ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp),
            )
        }
    }
}
