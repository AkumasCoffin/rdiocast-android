@file:OptIn(ExperimentalMaterial3Api::class)

package xyz.forcequit.rdiocast.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import xyz.forcequit.rdiocast.audio.TapTone
import xyz.forcequit.rdiocast.data.repository.HoldState
import xyz.forcequit.rdiocast.ui.ScannerViewModel
import xyz.forcequit.rdiocast.ui.components.ButtonLight
import xyz.forcequit.rdiocast.ui.components.ButtonSpec
import xyz.forcequit.rdiocast.ui.components.ConsoleButton
import xyz.forcequit.rdiocast.ui.components.ConsoleButtonPair
import xyz.forcequit.rdiocast.ui.theme.RdioPalette
import kotlin.math.roundToInt

private val Gap = 8.dp

/** Below this window height a second row of buttons would squeeze out the call list. */
private val ShortWindow = 420.dp

/** The live feed's buttons, and the sheet that MORE opens. [stacked] is for a narrow column beside the display. */
@Composable
fun LivefeedControls(
    vm: ScannerViewModel,
    onOpenSelector: () -> Unit,
    onOpenSearch: () -> Unit,
    modifier: Modifier = Modifier,
    stacked: Boolean = false,
) {
    val buttons = feedButtons(vm)
    var sheetOpen by rememberSaveable { mutableStateOf(false) }
    val more = ButtonSpec("MORE", onClick = { sheetOpen = true }, accent = true)

    if (stacked) {
        ButtonStack(buttons, more, modifier)
    } else if (LocalConfiguration.current.screenHeightDp.dp < ShortWindow) {
        Box(modifier) { FeedRow(buttons, buttons.skip, more) }
    } else {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(Gap)) {
            FeedRow(buttons, buttons.skip, buttons.replay)
            EvenRow(buttons.holdSystem, buttons.holdTalkgroup, buttons.avoid, more)
        }
    }

    if (sheetOpen) {
        fun leaveFor(open: () -> Unit) {
            sheetOpen = false
            open()
        }
        ControlsSheet(onDismiss = { sheetOpen = false }) {
            MoreControls(
                vm = vm,
                buttons = buttons,
                search = ButtonSpec("SEARCH\nCALL", onClick = { leaveFor(onOpenSearch) }),
                select = ButtonSpec("SELECT\nTG", onClick = { leaveFor(onOpenSelector) }),
            )
        }
    }
}

private class FeedButtons(
    val liveFeed: ButtonSpec,
    val pause: ButtonSpec,
    val skip: ButtonSpec,
    val replay: ButtonSpec,
    val holdSystem: ButtonSpec,
    val holdTalkgroup: ButtonSpec,
    val avoid: ButtonSpec,
    /** Null while nothing is avoided. */
    val clearAvoids: ButtonSpec?,
    val autoJump: ButtonSpec,
)

@Composable
private fun feedButtons(vm: ScannerViewModel): FeedButtons {
    val feedOn by vm.livefeedEnabled.collectAsStateWithLifecycle()
    val feedConfirmed by vm.livefeedActive.collectAsStateWithLifecycle()
    val paused by vm.paused.collectAsStateWithLifecycle()
    val held by vm.held.collectAsStateWithLifecycle()
    val playing by vm.playing.collectAsStateWithLifecycle()
    val history by vm.history.collectAsStateWithLifecycle()
    val avoided by vm.avoided.collectAsStateWithLifecycle()
    val autoJump by vm.autoJump.collectAsStateWithLifecycle()

    val hasCall = playing != null || history.isNotEmpty()
    val systemHeld = held is HoldState.System
    val talkgroupHeld = held is HoldState.Talkgroup

    return FeedButtons(
        liveFeed = switch("LIVE\nFEED", feedOn, vm::toggleLivefeed, waiting = !feedConfirmed),
        pause = switch("PAUSE", paused, vm::togglePause),
        skip = ButtonSpec("SKIP\nNEXT", vm::skip),
        replay = ButtonSpec("REPLAY\nLAST", vm::replayLast, enabled = hasCall && !paused),
        holdSystem = switch("HOLD\nSYS", systemHeld, vm::holdSystem, enabled = hasCall || systemHeld),
        holdTalkgroup = switch("HOLD\nTG", talkgroupHeld, vm::holdTalkgroup, enabled = hasCall || talkgroupHeld),
        avoid = ButtonSpec("AVOID", vm::avoidCurrent, enabled = hasCall),
        clearAvoids = if (avoided.isEmpty()) null else ButtonSpec("CLEAR\nAVOIDS", vm::clearAvoids),
        autoJump = switch("AUTO\nJUMP", autoJump, vm::toggleAutoJump, waiting = held != HoldState.None),
    )
}

/** An on/off button. [waiting] means it is on but has no effect yet. */
private fun switch(
    label: String,
    on: Boolean,
    onClick: () -> Unit,
    enabled: Boolean = true,
    waiting: Boolean = false,
) = ButtonSpec(
    label = label,
    onClick = onClick,
    light = when {
        !on -> ButtonLight.Red
        waiting -> ButtonLight.Amber
        else -> ButtonLight.Green
    },
    tone = if (on) TapTone.Down else TapTone.Up,
    enabled = enabled,
)

/** Buttons side by side, all as tall as the tallest. */
@Composable
private fun ButtonRow(content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(Gap),
        content = content,
    )
}

@Composable
private fun EvenRow(vararg buttons: ButtonSpec, minHeight: Dp = 56.dp) {
    ButtonRow {
        buttons.forEach { ConsoleButton(it, Modifier.weight(1f).fillMaxHeight(), minHeight, pulse = false) }
    }
}

/** Four rows that share the height there is. They scroll when that is too little. */
@Composable
private fun ButtonStack(buttons: FeedButtons, more: ButtonSpec, modifier: Modifier) {
    BoxWithConstraints(modifier) {
        val each = ((maxHeight - Gap * 3) / 4).coerceIn(48.dp, 88.dp)
        Column(
            Modifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Gap),
        ) {
            ConsoleButtonPair(buttons.liveFeed, buttons.pause, Modifier.fillMaxWidth(), each, pulse = false)
            EvenRow(buttons.skip, buttons.replay, minHeight = each)
            EvenRow(buttons.holdSystem, buttons.holdTalkgroup, minHeight = each)
            EvenRow(buttons.avoid, more, minHeight = each)
        }
    }
}

/** LIVE FEED and PAUSE over half the width, then two more buttons. */
@Composable
private fun FeedRow(buttons: FeedButtons, third: ButtonSpec, fourth: ButtonSpec) {
    ButtonRow {
        ConsoleButtonPair(
            buttons.liveFeed,
            buttons.pause,
            Modifier.weight(1f).fillMaxHeight(),
            pulse = false,
        )
        Row(Modifier.weight(1f).fillMaxHeight(), horizontalArrangement = Arrangement.spacedBy(Gap)) {
            ConsoleButton(third, Modifier.weight(1f).fillMaxHeight(), pulse = false)
            ConsoleButton(fourth, Modifier.weight(1f).fillMaxHeight(), pulse = false)
        }
    }
}

@Composable
private fun MoreControls(
    vm: ScannerViewModel,
    buttons: FeedButtons,
    search: ButtonSpec,
    select: ButtonSpec,
) {
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Group("PLAYBACK") {
            FeedRow(buttons, buttons.replay, buttons.skip)
        }
        Group("THIS CALL") {
            EvenRow(buttons.holdSystem, buttons.holdTalkgroup, buttons.avoid)
            buttons.clearAvoids?.let { EvenRow(it) }
        }
        Group("FIND") {
            EvenRow(search, select)
        }
        Group("CATCH UP") {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ConsoleButton(buttons.autoJump, Modifier.weight(1f), pulse = false)
                JumpSlider(vm, Modifier.weight(2f))
            }
        }
    }
}

@Composable
private fun Group(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Gap)) {
        SmallHeading(title, Modifier.semantics { heading() })
        content()
    }
}

@Composable
private fun SmallHeading(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier,
        color = RdioPalette.TextMuted,
        style = TextStyle(
            fontSize = 11.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.sp,
        ),
    )
}

@Composable
private fun JumpSlider(vm: ScannerViewModel, modifier: Modifier = Modifier) {
    val autoJump by vm.autoJump.collectAsStateWithLifecycle()
    val saved by vm.autoJumpThreshold.collectAsStateWithLifecycle()
    var position by remember(saved) { mutableFloatStateOf(saved.toFloat()) }
    val minutes = position.roundToInt()
    val colors = SliderDefaults.colors(
        thumbColor = RdioPalette.Accent,
        activeTrackColor = RdioPalette.Accent,
        activeTickColor = Color.Transparent,
        inactiveTickColor = Color.Transparent,
    )

    Column(modifier.alpha(if (autoJump) 1f else 0.45f)) {
        SmallHeading("JUMP AT $minutes MIN")
        Slider(
            value = position,
            onValueChange = { position = it },
            onValueChangeFinished = { vm.setAutoJumpThreshold(position.roundToInt()) },
            modifier = Modifier.semantics {
                contentDescription = "Auto jump delay"
                stateDescription = if (minutes == 1) "1 minute" else "$minutes minutes"
            },
            valueRange = 1f..10f,
            steps = 8,
            colors = colors,
            track = { SliderDefaults.Track(it, colors = colors, drawStopIndicator = null) },
        )
    }
}

@Composable
private fun ControlsSheet(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = RdioPalette.BgElevated,
        contentColor = RdioPalette.TextMain,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 20.dp),
        ) {
            content()
        }
    }
}
