@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
)

package xyz.forcequit.rdiocast.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import xyz.forcequit.rdiocast.data.prefs.PresetDto
import xyz.forcequit.rdiocast.data.protocol.SelectorPanel
import xyz.forcequit.rdiocast.data.protocol.PanelEntry
import xyz.forcequit.rdiocast.data.protocol.TalkgroupDto
import xyz.forcequit.rdiocast.data.protocol.panelsFor
import xyz.forcequit.rdiocast.ui.ScannerViewModel
import xyz.forcequit.rdiocast.ui.components.ConsoleButton
import xyz.forcequit.rdiocast.ui.components.ButtonLight
import xyz.forcequit.rdiocast.ui.components.presetIcon
import xyz.forcequit.rdiocast.data.repository.isOn
import xyz.forcequit.rdiocast.data.repository.onIn
import xyz.forcequit.rdiocast.audio.TapTone
import xyz.forcequit.rdiocast.ui.theme.RdioPalette

@Composable
fun SelectorScreen(
    vm: ScannerViewModel,
    onBack: () -> Unit,
) {
    val config by vm.config.collectAsStateWithLifecycle()
    val selection by vm.selection.collectAsStateWithLifecycle()
    val presets by vm.presets.collectAsStateWithLifecycle()
    val inUse by vm.presetsInUse.collectAsStateWithLifecycle()
    val showIcons by vm.presetIcons.collectAsStateWithLifecycle()
    val showNames by vm.presetNames.collectAsStateWithLifecycle()
    val profiles by vm.profiles.collectAsStateWithLifecycle()
    val profileId by vm.lastProfileId.collectAsStateWithLifecycle()

    // Id of the preset in the editor, NEW_PRESET for a new one.
    var editorFor by rememberSaveable { mutableStateOf<String?>(null) }
    // Held out here so closing the editor comes back to the same spot.
    val list = rememberLazyListState()
    var editingPresets by rememberSaveable { mutableStateOf(false) }

    // Layout is chosen by the server. Tags win when both are somehow set.
    val useTags = config?.sortByTags == true
    val useGroups = config?.sortByGroups == true && !useTags
    // Keyed on config alone: selection changes on every checkbox tap and must
    // not rebuild sections.
    val sections = remember(config) {
        val cfg = config
        when {
            cfg == null -> emptyList()
            useTags -> panelsFor(cfg.systems, cfg.tags)
            useGroups -> panelsFor(cfg.systems, cfg.groups)
            else -> cfg.systems
                .filter { it.talkgroups.isNotEmpty() }
                .map { sys -> SelectorPanel(sys.label, sys.talkgroups.map { PanelEntry(sys, it) }) }
        }
    }

    val systems = config?.systems.orEmpty()
    // The rest were made on another server.
    val usable = remember(systems, presets) {
        presets.filter { it.onIn(systems).isNotEmpty() }.map { it.id }.toSet()
    }
    val active = remember(systems, selection) { selection.onIn(systems) }

    // Closed to start with, so a big server's list fits on the screen. With only
    // one section there is nothing to choose between, so that one starts open.
    var flipped by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val startOpen = sections.size == 1

    val edited = presets.firstOrNull { it.id == editorFor }
    if (editorFor == NEW_PRESET || edited != null) {
        val connection = profiles.firstOrNull { it.id == profileId }
        PresetEditor(
            existing = edited,
            connection = connection?.name,
            pinned = presets.firstOrNull { it.id == connection?.pinnedPreset },
            others = presets.filter { it.id in usable && it.id != editorFor },
            systems = systems,
            sections = sections,
            playing = active,
            onClose = { editorFor = null },
            onDelete = {
                edited?.let { vm.deletePreset(it.id) }
                editorFor = null
            },
            onSave = {
                vm.savePreset(it, editing = edited)
                editorFor = null
            },
        )
        return
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text("Select Talkgroups") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, tint = RdioPalette.TextMain)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    titleContentColor = RdioPalette.TextMain,
                ),
            )
        },
    ) { padding ->
        LazyColumn(
            state = list,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 12.dp),
        ) {
            item {
                PresetsSection(
                    presets = presets,
                    editing = editingPresets,
                    onEditing = { editingPresets = it },
                    usable = usable,
                    inUse = inUse,
                    showIcons = showIcons,
                    showNames = showNames,
                    onLook = vm::setPresetLook,
                    onTap = vm::tapPreset,
                    onEdit = { editorFor = it.id },
                    onCreate = { editorFor = NEW_PRESET },
                )
            }
            if (sections.isEmpty()) {
                item {
                    Spacer(Modifier.height(12.dp))
                    CardPanel { Text("No talkgroups in config yet", color = RdioPalette.TextMuted) }
                }
            }
            val total = systems.sumOf { it.talkgroups.size }
            if (needsAllRow(sections, total)) {
                item { AllTalkgroupsRow(active.size, total, Modifier.padding(top = 12.dp), vm::setAll) }
            }
            sections.forEachIndexed { index, section ->
                // Two systems can share a label.
                val key = "$index ${section.label}"
                talkgroupSection(
                    section = section,
                    open = (key in flipped) != startOpen,
                    onOpenToggle = {
                        flipped = if (key in flipped) flipped - key else flipped + key
                    },
                    isOn = selection::isOn,
                    onSectionToggle = { active ->
                        vm.setTalkgroups(
                            section.talkgroups.map { it.system.id to it.talkgroup.id },
                            active,
                        )
                    },
                    onTalkgroupToggle = vm::toggleTalkgroup,
                )
            }
        }
    }
}

/**
 * Presets as buttons, green while they are in use. A tap uses the preset, or
 * opens it while EDIT is on.
 */
@Composable
private fun PresetsSection(
    presets: List<PresetDto>,
    editing: Boolean,
    onEditing: (Boolean) -> Unit,
    usable: Set<String>,
    inUse: Set<String>,
    showIcons: Boolean,
    showNames: Boolean,
    onLook: (icons: Boolean, names: Boolean) -> Unit,
    onTap: (PresetDto) -> Unit,
    onEdit: (PresetDto) -> Unit,
    onCreate: () -> Unit,
) {
    // Deleting the last preset takes the EDIT button away with it.
    val editable = editing && presets.isNotEmpty()

    CardPanel {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 32.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SmallHeading(if (editable) "TAP A PRESET TO EDIT" else "PRESETS", Modifier.weight(1f))
            if (presets.isNotEmpty()) {
                Text(
                    if (editable) "DONE" else "EDIT",
                    color = RdioPalette.Accent,
                    style = LocalTextStyle.current.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(role = Role.Button) { onEditing(!editable) }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                )
            }
        }
        if (presets.isEmpty()) {
            Text(
                "Save a set of talkgroups to play them with one tap.",
                color = RdioPalette.TextMuted,
                style = LocalTextStyle.current.copy(fontSize = 13.sp, lineHeight = 18.sp),
            )
        }
        val (extras, mains) = presets.partition { it.extra }
        val groups = listOf("SWITCH TO" to mains, "ADD OR REMOVE" to extras).filter { it.second.isNotEmpty() }
        groups.forEach { (title, group) ->
            if (groups.size > 1) SmallHeading(title, Modifier.padding(top = 10.dp))
            val last = title == groups.last().first
            PresetGrid(
                // Null is the NEW button, after the last preset.
                cells = if (last && !editable) group + null else group,
                inUse = if (editable) emptySet() else inUse,
                usable = if (editable) null else usable,
                accent = editable,
                onTap = if (editable) onEdit else onTap,
                onCreate = onCreate,
            )
        }
        if (groups.isEmpty()) PresetGrid(listOf(null), inUse, null, false, onTap, onCreate)
        if (editable) {
            SmallHeading("ON THE LIVE FEED, SHOW", Modifier.padding(top = 14.dp))
            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                // The only one left on can't go off, or the buttons would be blank.
                LookSwitch("ICON", showIcons, !showIcons || showNames, Modifier.weight(1f)) { onLook(!showIcons, showNames) }
                LookSwitch("NAME", showNames, !showNames || showIcons, Modifier.weight(1f)) { onLook(showIcons, !showNames) }
            }
        }
    }
}

@Composable
private fun LookSwitch(label: String, on: Boolean, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    ConsoleButton(
        label = label,
        onClick = onClick,
        modifier = modifier,
        state = if (on) ButtonLight.Green else ButtonLight.Red,
        tone = if (on) TapTone.Down else TapTone.Up,
        enabled = enabled,
        minHeight = 44.dp,
        pulse = false,
    )
}

@Composable
private fun SmallHeading(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        color = RdioPalette.TextMuted,
        style = LocalTextStyle.current.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp),
        modifier = modifier,
    )
}

@Composable
private fun PresetGrid(
    cells: List<PresetDto?>,
    inUse: Set<String>,
    /** Null when every button works. */
    usable: Set<String>?,
    accent: Boolean,
    onTap: (PresetDto) -> Unit,
    onCreate: () -> Unit,
) {
    cells.chunked(TALKGROUPS_PER_ROW).forEach { row ->
        Row(
            Modifier.fillMaxWidth().padding(top = 6.dp).height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val cell = Modifier.weight(1f).fillMaxHeight()
            row.forEach { preset ->
                if (preset == null) {
                    NewPresetButton(onCreate, cell)
                } else {
                    val on = preset.id in inUse
                    ConsoleButton(
                        label = preset.name.uppercase(),
                        onClick = { onTap(preset) },
                        modifier = cell,
                        state = if (on) ButtonLight.Green else ButtonLight.None,
                        tone = if (accent) TapTone.Tap else if (preset.extra && on) TapTone.Down else TapTone.Up,
                        enabled = usable == null || preset.id in usable,
                        accent = accent,
                        minHeight = 48.dp,
                        pulse = false,
                        icon = presetIcon(preset.icon),
                    )
                }
            }
            repeat(TALKGROUPS_PER_ROW - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun NewPresetButton(onClick: () -> Unit, modifier: Modifier) {
    Box(
        modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .drawBehind {
                val line = 1.dp.toPx()
                drawRoundRect(
                    color = RdioPalette.Accent.copy(alpha = 0.6f),
                    topLeft = Offset(line / 2, line / 2),
                    size = Size(size.width - line, size.height - line),
                    cornerRadius = CornerRadius(12.dp.toPx()),
                    style = Stroke(line, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))),
                )
            }
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            "+ NEW",
            color = RdioPalette.Accent,
            style = LocalTextStyle.current.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.8.sp),
        )
    }
}

/** Every talkgroup on the server at once, laid out like a section's header. */
@Composable
private fun AllTalkgroupsRow(active: Int, total: Int, modifier: Modifier, onToggle: (Boolean) -> Unit) {
    Row(
        modifier
            .fillMaxWidth()
            .sectionPanel(first = true, last = true)
            .padding(start = 14.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text("All talkgroups", color = RdioPalette.TextMain, fontWeight = FontWeight.SemiBold)
            Text(
                "$active of $total on",
                color = RdioPalette.TextSoft,
                style = LocalTextStyle.current.copy(fontSize = 11.sp, lineHeight = 14.sp),
            )
        }
        SectionSwitch("OFF", on = false) { onToggle(false) }
        SectionSwitch("ON", on = true) { onToggle(true) }
    }
}

/** Not with one section that has everything: its own OFF and ON do the same. */
private fun needsAllRow(sections: List<SelectorPanel>, total: Int): Boolean =
    sections.size > 1 || (sections.size == 1 && sections[0].talkgroups.size < total)

private const val TALKGROUPS_PER_ROW = 3

private const val NEW_PRESET = ""

/**
 * One system, group or tag: a titled panel that opens to show every talkgroup
 * as a button, green when on and red when off.
 *
 * Each row is its own list item, so a system with hundreds of talkgroups only
 * lays out the rows on screen. [sectionPanel] draws them as one panel.
 */
internal fun LazyListScope.talkgroupSection(
    section: SelectorPanel,
    open: Boolean,
    onOpenToggle: () -> Unit,
    isOn: (system: Int, talkgroup: Int) -> Boolean,
    onSectionToggle: (Boolean) -> Unit,
    onTalkgroupToggle: (Int, Int, Boolean) -> Unit,
) {
    val rows = section.talkgroups.chunked(TALKGROUPS_PER_ROW)
    // A group or tag can hold the same label from two systems. Only those
    // buttons need the system spelled out.
    val repeated = section.talkgroups.groupingBy { labelOf(it.talkgroup) }.eachCount()
        .filterValues { it > 1 }.keys

    item {
        val activeCount = section.talkgroups.count {
            isOn(it.system.id, it.talkgroup.id)
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 12.dp)
                .clip(if (open) RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp) else RoundedCornerShape(14.dp))
                .sectionPanel(first = true, last = !open)
                .clickable(onClickLabel = if (open) "Close" else "Open", onClick = onOpenToggle)
                .semantics { stateDescription = if (open) "Open" else "Closed" }
                .padding(start = 10.dp, end = 10.dp, top = 10.dp, bottom = if (open) 4.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                Icons.Default.ExpandMore,
                contentDescription = null,
                tint = RdioPalette.TextMuted,
                modifier = Modifier.size(22.dp).rotate(if (open) 180f else 0f),
            )
            Column(Modifier.weight(1f)) {
                Text(section.label, color = RdioPalette.TextMain, fontWeight = FontWeight.SemiBold)
                Text(
                    "$activeCount of ${section.talkgroups.size} on",
                    color = RdioPalette.TextSoft,
                    style = LocalTextStyle.current.copy(fontSize = 11.sp, lineHeight = 14.sp),
                )
            }
            if (section.talkgroups.size > 1) {
                SectionSwitch("OFF", on = false) { onSectionToggle(false) }
                SectionSwitch("ON", on = true) { onSectionToggle(true) }
            }
        }
    }

    if (!open) return

    itemsIndexed(rows) { index, row ->
        val last = index == rows.lastIndex
        Row(
            Modifier
                .fillMaxWidth()
                .sectionPanel(first = false, last = last)
                .padding(horizontal = 10.dp)
                .padding(top = 6.dp, bottom = if (last) 12.dp else 0.dp)
                .height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            row.forEach { item ->
                val active = isOn(item.system.id, item.talkgroup.id)
                val label = labelOf(item.talkgroup)
                ConsoleButton(
                    label = if (label in repeated) "$label\n${item.system.label}" else label,
                    onClick = { onTalkgroupToggle(item.system.id, item.talkgroup.id, !active) },
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    state = if (active) ButtonLight.Green else ButtonLight.Red,
                    tone = if (active) TapTone.Down else TapTone.Up,
                    minHeight = 48.dp,
                    pulse = false,
                )
            }
            repeat(TALKGROUPS_PER_ROW - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

internal fun labelOf(tg: TalkgroupDto): String =
    tg.label.ifBlank { tg.name.ifBlank { "TG ${tg.id}" } }

/** Turns a whole section on or off. */
@Composable
private fun SectionSwitch(label: String, on: Boolean, onClick: () -> Unit) {
    val color = if (on) RdioPalette.Green else RdioPalette.Red
    val shape = RoundedCornerShape(8.dp)
    Box(
        Modifier
            .size(width = 52.dp, height = 36.dp)
            .clip(shape)
            .background(color.copy(alpha = 0.15f), shape)
            .border(1.dp, color.copy(alpha = 0.5f), shape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = RdioPalette.TextMain,
            style = LocalTextStyle.current.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
        )
    }
}

/**
 * Draws this item's slice of a bordered, rounded panel that spans several
 * list items: the full outline is drawn past the edges that continue into the
 * next item, and clipped off there.
 */
private fun Modifier.sectionPanel(first: Boolean, last: Boolean): Modifier = drawBehind {
    val radius = 14.dp.toPx()
    val line = 1.dp.toPx()
    val above = if (first) 0f else radius * 2
    val below = if (last) 0f else radius * 2
    clipRect {
        drawRoundRect(
            color = RdioPalette.BgElevated,
            topLeft = Offset(0f, -above),
            size = Size(size.width, size.height + above + below),
            cornerRadius = CornerRadius(radius),
        )
        drawRoundRect(
            color = RdioPalette.BorderSubtle,
            topLeft = Offset(line / 2, line / 2 - above),
            size = Size(size.width - line, size.height - line + above + below),
            cornerRadius = CornerRadius(radius),
            style = Stroke(line),
        )
    }
}

@Composable
private fun CardPanel(content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(RdioPalette.BgElevated, RoundedCornerShape(14.dp))
            .border(1.dp, RdioPalette.BorderSubtle, RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) { content() }
}
