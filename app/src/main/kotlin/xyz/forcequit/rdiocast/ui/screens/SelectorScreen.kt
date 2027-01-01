@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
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
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import xyz.forcequit.rdiocast.data.prefs.PresetDto
import xyz.forcequit.rdiocast.data.protocol.SelectorPanel
import xyz.forcequit.rdiocast.data.protocol.PanelEntry
import xyz.forcequit.rdiocast.data.protocol.SystemDto
import xyz.forcequit.rdiocast.data.protocol.TalkgroupDto
import xyz.forcequit.rdiocast.data.protocol.panelsFor
import xyz.forcequit.rdiocast.ui.ScannerViewModel
import xyz.forcequit.rdiocast.ui.components.ConsoleButton
import xyz.forcequit.rdiocast.ui.components.ButtonLight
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

    var dialogPreset by remember { mutableStateOf<PresetDto?>(null) }
    var dialogOpen by remember { mutableStateOf(false) }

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

    // Closed to start with, so a big server's list fits on the screen. With only
    // one section there is nothing to choose between, so that one starts open.
    var flipped by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val startOpen = sections.size == 1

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
                actions = {
                    TextButton(onClick = { vm.setAll(true) }) { Text("All", color = RdioPalette.Accent) }
                    TextButton(onClick = { vm.setAll(false) }) { Text("None", color = RdioPalette.Accent) }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    titleContentColor = RdioPalette.TextMain,
                ),
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 12.dp),
        ) {
            item {
                PresetsSection(
                    presets = presets,
                    onApply = vm::applyPreset,
                    onEdit = {
                        dialogPreset = it
                        dialogOpen = true
                    },
                    onDelete = vm::deletePreset,
                    onCreate = {
                        dialogPreset = null
                        dialogOpen = true
                    },
                )
            }
            if (sections.isEmpty()) {
                item {
                    Spacer(Modifier.height(12.dp))
                    CardPanel { Text("No talkgroups in config yet", color = RdioPalette.TextMuted) }
                }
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
                    selection = selection,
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

    if (dialogOpen) {
        PresetEditor(
            existing = dialogPreset,
            systems = config?.systems.orEmpty(),
            initialSelection = dialogPreset?.let { preset ->
                config?.systems?.associate { sys ->
                    val ids = preset.talkgroups[sys.id]?.toSet().orEmpty()
                    sys.id to sys.talkgroups.associate { tg -> tg.id to (tg.id in ids) }
                } ?: emptyMap()
            } ?: selection,
            onCancel = { dialogOpen = false },
            onSave = { name, map ->
                vm.savePreset(name, map, editing = dialogPreset)
                dialogOpen = false
            },
        )
    }
}

@Composable
private fun PresetsSection(
    presets: List<PresetDto>,
    onApply: (PresetDto) -> Unit,
    onEdit: (PresetDto) -> Unit,
    onDelete: (String) -> Unit,
    onCreate: () -> Unit,
) {
    CardPanel {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Presets".uppercase(),
                style = LocalTextStyle.current.copy(
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.5.sp,
                ),
                color = RdioPalette.TextSoft,
                modifier = Modifier.weight(1f),
            )
            ConsoleButton(
                label = "NEW",
                onClick = onCreate,
                modifier = Modifier.widthIn(min = 80.dp),
                minHeight = 40.dp,
            )
        }
        Spacer(Modifier.height(10.dp))
        if (presets.isEmpty()) {
            Text(
                "No presets yet. Save your current selection as a preset to recall it later.",
                color = RdioPalette.TextMuted,
                style = LocalTextStyle.current.copy(fontSize = 13.sp),
            )
            return@CardPanel
        }
        presets.forEach { preset ->
            PresetRow(preset = preset, onApply = onApply, onEdit = onEdit, onDelete = onDelete)
            Spacer(Modifier.height(6.dp))
        }
    }
}

@Composable
private fun PresetRow(
    preset: PresetDto,
    onApply: (PresetDto) -> Unit,
    onEdit: (PresetDto) -> Unit,
    onDelete: (String) -> Unit,
) {
    val count = preset.talkgroups.values.sumOf { it.size }
    var confirmDelete by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(RdioPalette.BgElevatedSoft, RoundedCornerShape(10.dp))
            .border(1.dp, RdioPalette.BorderSubtle, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(preset.name, color = RdioPalette.TextMain, fontWeight = FontWeight.SemiBold)
            Text(
                "$count talkgroup${if (count == 1) "" else "s"}",
                color = RdioPalette.TextSoft,
                style = LocalTextStyle.current.copy(fontSize = 11.sp),
            )
        }
        TextButton(onClick = { onApply(preset) }) { Text("APPLY", color = RdioPalette.Accent) }
        TextButton(onClick = { onEdit(preset) }) { Text("EDIT", color = RdioPalette.TextMuted) }
        IconButton(onClick = { confirmDelete = true }) {
            Icon(Icons.Default.Close, contentDescription = "Delete", tint = RdioPalette.Red)
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            confirmButton = {
                TextButton(onClick = { onDelete(preset.id); confirmDelete = false }) {
                    Text("Delete", color = RdioPalette.Red)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text("Cancel", color = RdioPalette.TextMuted)
                }
            },
            title = { Text("Delete preset?") },
            text = { Text("\"${preset.name}\" will be removed.") },
            containerColor = RdioPalette.BgElevated,
            titleContentColor = RdioPalette.TextMain,
            textContentColor = RdioPalette.TextMuted,
        )
    }
}

private const val TALKGROUPS_PER_ROW = 3

/**
 * One system, group or tag: a titled panel that opens to show every talkgroup
 * as a button, green when on and red when off.
 *
 * Each row is its own list item, so a system with hundreds of talkgroups only
 * lays out the rows on screen. [sectionPanel] draws them as one panel.
 */
private fun LazyListScope.talkgroupSection(
    section: SelectorPanel,
    open: Boolean,
    onOpenToggle: () -> Unit,
    selection: Map<Int, Map<Int, Boolean>>,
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
            selection[it.system.id]?.get(it.talkgroup.id) == true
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
                val active = selection[item.system.id]?.get(item.talkgroup.id) == true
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

private fun labelOf(tg: TalkgroupDto): String =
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
private fun PresetEditor(
    existing: PresetDto?,
    systems: List<SystemDto>,
    initialSelection: Map<Int, Map<Int, Boolean>>,
    onCancel: () -> Unit,
    onSave: (String, Map<Int, Map<Int, Boolean>>) -> Unit,
) {
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    val localSelection = remember {
        mutableStateMapOf<Int, MutableMap<Int, Boolean>>().apply {
            initialSelection.forEach { (k, v) -> put(k, v.toMutableMap()) }
        }
    }

    fun toggleTg(sys: Int, tg: Int, active: Boolean) {
        val inner = localSelection[sys]?.toMutableMap() ?: mutableMapOf()
        inner[tg] = active
        localSelection[sys] = inner
    }

    fun toggleSys(sys: SystemDto, active: Boolean) {
        localSelection[sys.id] = sys.talkgroups.associate { it.id to active }.toMutableMap()
    }

    AlertDialog(
        onDismissRequest = onCancel,
        confirmButton = {
            TextButton(
                onClick = {
                    val map = localSelection.mapValues { (_, v) -> v.toMap() }
                    onSave(name, map)
                },
                enabled = name.isNotBlank(),
            ) {
                Text(if (existing != null) "Update" else "Create", color = RdioPalette.Accent)
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel) { Text("Cancel", color = RdioPalette.TextMuted) }
        },
        title = { Text(if (existing != null) "Edit Preset" else "Create Preset") },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text("Preset name", color = RdioPalette.TextSoft, style = LocalTextStyle.current.copy(fontSize = 11.sp))
                Spacer(Modifier.height(4.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(RdioPalette.Surface, RoundedCornerShape(8.dp))
                        .border(1.dp, RdioPalette.BorderSubtle, RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    BasicTextField(
                        value = name,
                        onValueChange = { name = it },
                        singleLine = true,
                        textStyle = LocalTextStyle.current.copy(color = RdioPalette.TextMain),
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(RdioPalette.Accent),
                    )
                    if (name.isBlank()) {
                        Text(
                            "Enter preset name",
                            color = RdioPalette.TextSoft,
                            style = LocalTextStyle.current,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    "Talkgroups",
                    color = RdioPalette.TextSoft,
                    style = LocalTextStyle.current.copy(fontSize = 11.sp, letterSpacing = 1.sp),
                )
                Spacer(Modifier.height(4.dp))
                // Light embedded list (scrolls inside dialog)
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().height(280.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(systems, key = { it.id }) { sys ->
                        val activeCount = sys.talkgroups.count { localSelection[sys.id]?.get(it.id) == true }
                        val tri = when {
                            activeCount == 0 -> ToggleableState.Off
                            activeCount == sys.talkgroups.size -> ToggleableState.On
                            else -> ToggleableState.Indeterminate
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TriStateCheckbox(
                                state = tri,
                                onClick = { toggleSys(sys, tri != ToggleableState.On) },
                                colors = checkboxColors(),
                            )
                            Text(
                                sys.label,
                                color = RdioPalette.TextMain,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        // tag chips row
                        androidx.compose.foundation.layout.FlowRow(
                            modifier = Modifier.fillMaxWidth().padding(start = 28.dp, bottom = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            sys.talkgroups.forEach { tg ->
                                val active = localSelection[sys.id]?.get(tg.id) == true
                                TalkgroupChip(
                                    label = tg.label.ifBlank { "TG ${tg.id}" },
                                    active = active,
                                    onClick = { toggleTg(sys.id, tg.id, !active) },
                                )
                            }
                        }
                    }
                }
            }
        },
        containerColor = RdioPalette.BgElevated,
        titleContentColor = RdioPalette.TextMain,
        textContentColor = RdioPalette.TextMain,
    )
}

@Composable
private fun TalkgroupChip(label: String, active: Boolean, onClick: () -> Unit) {
    val bg = if (active) Color(0x4022C55E) else RdioPalette.Surface
    val border = if (active) Color(0x8022C55E) else RdioPalette.BorderSubtle
    val text = if (active) Color(0xFFBBF7D0) else RdioPalette.TextMuted
    Box(
        Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(bg, RoundedCornerShape(999.dp))
            .border(1.dp, border, RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(
            label,
            color = text,
            style = LocalTextStyle.current.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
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

@Composable
private fun checkboxColors() = CheckboxDefaults.colors(
    checkedColor = RdioPalette.Accent,
    uncheckedColor = RdioPalette.TextSoft,
    checkmarkColor = Color.White,
)
