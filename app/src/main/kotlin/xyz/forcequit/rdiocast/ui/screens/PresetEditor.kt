@file:OptIn(ExperimentalMaterial3Api::class)

package xyz.forcequit.rdiocast.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import xyz.forcequit.rdiocast.data.prefs.PresetDto
import xyz.forcequit.rdiocast.data.protocol.SelectorPanel
import xyz.forcequit.rdiocast.data.protocol.SystemDto
import xyz.forcequit.rdiocast.data.repository.TalkgroupKey
import xyz.forcequit.rdiocast.data.repository.onIn
import xyz.forcequit.rdiocast.ui.components.ButtonLight
import xyz.forcequit.rdiocast.ui.components.ButtonPicture
import xyz.forcequit.rdiocast.ui.components.PresetIcon
import xyz.forcequit.rdiocast.ui.components.PresetIcons
import xyz.forcequit.rdiocast.ui.components.presetIcon
import xyz.forcequit.rdiocast.ui.theme.RdioPalette
import androidx.compose.material3.ExperimentalMaterial3Api

private const val ICONS_PER_ROW = 5

/** What the editor hands back. */
class PresetEdit(
    val name: String,
    val icon: String?,
    val extra: Boolean,
    val onFeed: Boolean,
    /** Whether it has the button on the card of the connection in use. */
    val pinned: Boolean,
    val talkgroups: Map<Int, List<Int>>,
)

/** So the picks outlive a turn of the phone: system id, talkgroup id, system id, and so on. */
private val PicksSaver = Saver<Set<TalkgroupKey>, IntArray>(
    save = { picks -> picks.flatMap { listOf(it.first, it.second) }.toIntArray() },
    restore = { ids -> ids.toList().chunked(2).map { it[0] to it[1] }.toSet() },
)

/**
 * The whole screen, for making a preset or changing [existing].
 *
 * A new one takes two steps: its talkgroups, then its name and how it works.
 * With an [existing] one both are open to go between, and can be saved from either.
 */
@Composable
internal fun PresetEditor(
    existing: PresetDto?,
    /** Name of the connection in use, if it is a saved one. */
    connection: String?,
    /** The preset on that connection's card now. */
    pinned: PresetDto?,
    /** Presets whose talkgroups can be copied. */
    others: List<PresetDto>,
    systems: List<SystemDto>,
    sections: List<SelectorPanel>,
    playing: Set<TalkgroupKey>,
    onClose: () -> Unit,
    onDelete: () -> Unit,
    onSave: (PresetEdit) -> Unit,
) {
    val all = remember(systems) { systems.flatMap { sys -> sys.talkgroups.map { sys.id to it.id } }.toSet() }
    // Everything is on after connecting. That is no use as a preset, so then a new one starts empty.
    val start = rememberSaveable(saver = PicksSaver) {
        existing?.onIn(systems) ?: if (playing.size < all.size) playing else emptySet()
    }
    var picks by rememberSaveable(stateSaver = PicksSaver) { mutableStateOf(start) }
    // The server can drop a talkgroup while this is open.
    val picked = remember(picks, all) { picks.filterTo(HashSet()) { it in all } }
    var name by rememberSaveable { mutableStateOf(existing?.name.orEmpty()) }
    var icon by rememberSaveable { mutableStateOf(existing?.icon) }
    var extra by rememberSaveable { mutableStateOf(existing?.extra == true) }
    var onFeed by rememberSaveable { mutableStateOf(existing?.onFeed != false) }
    val wasPinned = existing != null && pinned?.id == existing.id
    var pin by rememberSaveable { mutableStateOf(wasPinned) }
    var onDetails by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var confirmClose by rememberSaveable { mutableStateOf(false) }

    val changed = picks != start || name != existing?.name.orEmpty() || icon != existing?.icon ||
        extra != (existing?.extra == true) || onFeed != (existing?.onFeed != false) ||
        pin != wasPinned
    val close = { if (changed) confirmClose = true else onClose() }
    val toFirstStep = existing == null && onDetails
    val back = { if (toFirstStep) onDetails = false else close() }
    BackHandler(onBack = back)

    val save = {
        val here = picked.groupBy({ it.first }, { it.second })
        // Talkgroups this server doesn't have belong to another one the preset
        // was made on. They must survive the edit.
        val elsewhere = existing?.talkgroups.orEmpty()
            .mapValues { (system, ids) -> ids.filterNot { (system to it) in all } }
            .filterValues { it.isNotEmpty() }
        val talkgroups = (here.keys + elsewhere.keys).associateWith { here[it].orEmpty() + elsewhere[it].orEmpty() }
        onSave(PresetEdit(name.trim(), icon, extra, onFeed, pin, talkgroups))
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text(if (existing != null) "Edit preset" else if (onDetails) "Name it" else "Pick talkgroups") },
                navigationIcon = {
                    IconButton(onClick = back) {
                        Icon(
                            if (toFirstStep) Icons.AutoMirrored.Filled.ArrowBack else Icons.Default.Close,
                            contentDescription = if (toFirstStep) "Back" else "Close",
                            tint = RdioPalette.TextMain,
                        )
                    }
                },
                actions = {
                    if (existing != null) {
                        IconButton(onClick = { confirmDelete = true }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete preset", tint = RdioPalette.Red)
                        }
                    } else {
                        Text(
                            if (onDetails) "2 of 2" else "1 of 2",
                            color = RdioPalette.TextMuted,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(end = 16.dp),
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    titleContentColor = RdioPalette.TextMain,
                ),
            )
        },
        bottomBar = {
            val saves = existing != null || onDetails
            val named = name.isNotBlank()
            Footer(
                text = when {
                    picked.isEmpty() -> "Pick at least one talkgroup"
                    saves && !named -> "Give it a name"
                    else -> "${picked.size} of ${all.size} picked"
                },
                button = if (saves) "Save" else "Next",
                enabled = picked.isNotEmpty() && (named || !saves),
                onClick = { if (saves) save() else onDetails = true },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding), horizontalAlignment = Alignment.CenterHorizontally) {
            if (existing != null) {
                Segments(
                    first = "Talkgroups",
                    second = "Name and icon",
                    onSecond = onDetails,
                    modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp),
                ) { onDetails = it }
            }
            if (!onDetails) {
                TalkgroupStep(sections, all, picked, playing, others, systems) { picks = it }
            } else {
                Column(
                    Modifier
                        .widthIn(max = 560.dp)
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 16.dp),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ButtonPicture(
                            label = name.trim().ifEmpty { "Preset" }.uppercase(),
                            light = ButtonLight.Green,
                            accent = false,
                            modifier = Modifier.width(112.dp).heightIn(min = 72.dp),
                            icon = presetIcon(icon),
                        )
                        NameField(name, Modifier.weight(1f)) { name = it }
                    }
                    Heading("ICON")
                    IconPicker(icon) { icon = if (icon == it) null else it }
                    Heading("WHEN TAPPED")
                    Segments("Switch to it", "Add or remove", extra) { extra = it }
                    Text(
                        if (extra) "A tap turns these on or off and leaves the rest alone."
                        else "A tap plays only these and turns off the rest.",
                        color = RdioPalette.TextMuted,
                        style = TextStyle(fontSize = 13.sp, lineHeight = 18.sp),
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    SwitchRow("Show on the live feed", "As a button next to the display.", onFeed) { onFeed = it }
                    if (connection != null) {
                        val note = "A button on $connection that connects and plays only this preset."
                        SwitchRow(
                            title = "Pin to the connection card",
                            text = if (pin && pinned != null && !wasPinned) "$note Takes the place of ${pinned.name}." else note,
                            on = pin,
                        ) { pin = it }
                    }
                }
            }
        }
    }

    if (confirmDelete && existing != null) {
        Confirm("Delete preset?", "\"${existing.name}\" will be removed.", "Delete", "Cancel", { confirmDelete = false }, onDelete)
    }
    if (confirmClose) {
        Confirm(
            title = if (existing != null) "Discard changes?" else "Discard preset?",
            text = "It hasn't been saved.",
            yes = "Discard",
            no = "Keep editing",
            onDismiss = { confirmClose = false },
            onYes = onClose,
        )
    }
}

/** Search stays in view, and everything under it scrolls. */
@Composable
private fun TalkgroupStep(
    sections: List<SelectorPanel>,
    all: Set<TalkgroupKey>,
    picked: Set<TalkgroupKey>,
    playing: Set<TalkgroupKey>,
    others: List<PresetDto>,
    systems: List<SystemDto>,
    onPick: (Set<TalkgroupKey>) -> Unit,
) {
    var search by rememberSaveable { mutableStateOf("") }
    val query = search.trim()
    val shown = remember(sections, query) { if (query.isEmpty()) sections else sections.matching(query) }
    // Sections start closed, except an only one and the ones a search finds.
    val startOpen = query.isNotEmpty() || sections.size == 1
    var flipped by rememberSaveable(query) { mutableStateOf(emptyList<Int>()) }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        SearchField(search) { search = it }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = rememberSaveable(query, saver = LazyListState.Saver) { LazyListState() },
            contentPadding = PaddingValues(bottom = 12.dp),
        ) {
            if (query.isEmpty()) {
                item { QuickPicks(all, picked, playing, others, systems, onPick) }
            } else if (shown.isEmpty()) {
                item {
                    Text(
                        "No talkgroups match \"$query\".",
                        color = RdioPalette.TextMuted,
                        fontSize = 14.sp,
                        modifier = Modifier.padding(top = 20.dp),
                    )
                }
            }
            shown.forEachIndexed { index, section ->
                talkgroupSection(
                    section = section,
                    open = (index in flipped) != startOpen,
                    onOpenToggle = { flipped = if (index in flipped) flipped - index else flipped + index },
                    isOn = { system, talkgroup -> (system to talkgroup) in picked },
                    onSectionToggle = { on ->
                        val keys = section.talkgroups.map { it.system.id to it.talkgroup.id }.toSet()
                        onPick(if (on) picked + keys else picked - keys)
                    },
                    onTalkgroupToggle = { system, talkgroup, on ->
                        onPick(if (on) picked + (system to talkgroup) else picked - (system to talkgroup))
                    },
                )
            }
        }
    }
}

/** What a search leaves: a section whose own name fits keeps everything in it. */
private fun List<SelectorPanel>.matching(query: String): List<SelectorPanel> = mapNotNull { section ->
    if (section.label.contains(query, ignoreCase = true)) return@mapNotNull section
    val found = section.talkgroups.filter {
        labelOf(it.talkgroup).contains(query, ignoreCase = true) || it.talkgroup.name.contains(query, ignoreCase = true)
    }
    if (found.isEmpty()) null else section.copy(talkgroups = found)
}

/** Picks a whole set in one tap, to then change by hand. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuickPicks(
    all: Set<TalkgroupKey>,
    picked: Set<TalkgroupKey>,
    playing: Set<TalkgroupKey>,
    others: List<PresetDto>,
    systems: List<SystemDto>,
    onPick: (Set<TalkgroupKey>) -> Unit,
) {
    var copying by remember { mutableStateOf(false) }
    Heading("QUICK PICK")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Chip("None", picked.isEmpty()) { onPick(emptySet()) }
        Chip("All", all.isNotEmpty() && picked == all) { onPick(all) }
        // The same as None or All when nothing or everything is on.
        if (playing.isNotEmpty() && playing != all) Chip("What's on now", picked == playing) { onPick(playing) }
        if (others.isNotEmpty()) {
            Box {
                Chip("Copy a preset", false) { copying = true }
                DropdownMenu(copying, onDismissRequest = { copying = false }, containerColor = RdioPalette.BgElevatedSoft) {
                    others.forEach { preset ->
                        DropdownMenuItem(
                            text = { Text(preset.name, color = RdioPalette.TextMain) },
                            leadingIcon = presetIcon(preset.icon)?.let { image ->
                                { Icon(image, contentDescription = null, tint = RdioPalette.TextMuted) }
                            },
                            onClick = {
                                onPick(preset.onIn(systems))
                                copying = false
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Chip(label: String, chosen: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Box(
        Modifier
            .heightIn(min = 40.dp)
            .clip(shape)
            .background(if (chosen) RdioPalette.AccentSoft else RdioPalette.BgElevated)
            .border(1.dp, if (chosen) RdioPalette.Accent else RdioPalette.BorderSubtle, shape)
            .semantics { selected = chosen }
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = RdioPalette.TextMain, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun SearchField(value: String, onChange: (String) -> Unit) {
    val shape = RoundedCornerShape(11.dp)
    val focus = LocalFocusManager.current
    BasicTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        textStyle = TextStyle(color = RdioPalette.TextMain, fontSize = 15.sp),
        cursorBrush = SolidColor(RdioPalette.Accent),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions { focus.clearFocus() },
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Find a talkgroup" },
        decorationBox = { field ->
            Row(
                Modifier
                    .height(46.dp)
                    .clip(shape)
                    .background(RdioPalette.Surface)
                    .border(1.dp, RdioPalette.BorderSubtle, shape)
                    .padding(start = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Default.Search, contentDescription = null, tint = RdioPalette.TextMuted, modifier = Modifier.size(20.dp))
                Box(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                    if (value.isEmpty()) Text("Find a talkgroup", color = RdioPalette.TextMuted, fontSize = 15.sp)
                    field()
                }
                if (value.isNotEmpty()) {
                    IconButton(onClick = { onChange("") }) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = "Clear search",
                            tint = RdioPalette.TextMuted,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        },
    )
}

@Composable
private fun Footer(text: String, button: String, enabled: Boolean, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().background(RdioPalette.BgElevated)) {
        HorizontalDivider(color = RdioPalette.BorderSubtle)
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text, color = RdioPalette.TextMain, fontSize = 14.sp, modifier = Modifier.weight(1f))
            Button(
                onClick = onClick,
                enabled = enabled,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = RdioPalette.Accent,
                    contentColor = Color.White,
                    disabledContainerColor = RdioPalette.AccentSoft,
                    disabledContentColor = RdioPalette.TextMuted,
                ),
            ) { Text(button, fontWeight = FontWeight.SemiBold) }
        }
    }
}

@Composable
private fun SwitchRow(title: String, text: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(on, role = Role.Switch, onValueChange = onChange)
            .padding(top = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = RdioPalette.TextMain, fontSize = 15.sp)
            Text(text, color = RdioPalette.TextMuted, style = TextStyle(fontSize = 12.sp, lineHeight = 16.sp))
        }
        Switch(
            checked = on,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(checkedTrackColor = RdioPalette.Green, checkedThumbColor = Color.White),
        )
    }
}

/** Two choices in one outline, the chosen one filled in. */
@Composable
private fun Segments(
    first: String,
    second: String,
    onSecond: Boolean,
    modifier: Modifier = Modifier,
    onChoose: (second: Boolean) -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(RdioPalette.BgElevated)
            .border(1.dp, RdioPalette.BorderSubtle, shape)
            .padding(4.dp),
    ) {
        listOf(first to false, second to true).forEach { (label, value) ->
            val chosen = value == onSecond
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 42.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (chosen) RdioPalette.Accent else Color.Transparent)
                    .semantics { selected = chosen }
                    .clickable(role = Role.RadioButton) { onChoose(value) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    color = if (chosen) Color.White else RdioPalette.TextMuted,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun Confirm(title: String, text: String, yes: String, no: String, onDismiss: () -> Unit, onYes: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onYes) { Text(yes, color = RdioPalette.Red) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(no, color = RdioPalette.TextMuted) } },
        title = { Text(title) },
        text = { Text(text) },
        containerColor = RdioPalette.BgElevated,
        titleContentColor = RdioPalette.TextMain,
        textContentColor = RdioPalette.TextMuted,
    )
}

@Composable
private fun Heading(text: String) {
    Text(
        text,
        color = RdioPalette.TextMuted,
        style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp),
        modifier = Modifier.padding(top = 18.dp, bottom = 8.dp),
    )
}

@Composable
private fun NameField(value: String, modifier: Modifier, onChange: (String) -> Unit) {
    val focus = LocalFocusManager.current
    Column(modifier) {
        Text("Name", color = RdioPalette.TextMuted, fontSize = 12.sp)
        Box(Modifier.padding(vertical = 8.dp)) {
            if (value.isEmpty()) Text("Enter a name", color = RdioPalette.TextSoft, fontSize = 20.sp)
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = TextStyle(color = RdioPalette.TextMain, fontSize = 20.sp),
                cursorBrush = SolidColor(RdioPalette.Accent),
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions { focus.clearFocus() },
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Preset name" },
            )
        }
        HorizontalDivider(thickness = 2.dp, color = RdioPalette.Accent)
    }
}

@Composable
private fun IconPicker(chosen: String?, onPick: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PresetIcons.chunked(ICONS_PER_ROW).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { IconChoice(it, it.id == chosen, Modifier.weight(1f)) { onPick(it.id) } }
                repeat(ICONS_PER_ROW - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun IconChoice(icon: PresetIcon, chosen: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(9.dp)
    Box(
        modifier
            .height(52.dp)
            .clip(shape)
            .background(if (chosen) RdioPalette.AccentSoft else RdioPalette.BgElevated)
            .border(1.dp, if (chosen) RdioPalette.Accent else RdioPalette.BorderSubtleSoft, shape)
            .semantics { selected = chosen }
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon.image,
            contentDescription = icon.description,
            tint = if (chosen) RdioPalette.Accent else RdioPalette.TextMuted,
            modifier = Modifier.size(24.dp),
        )
    }
}
