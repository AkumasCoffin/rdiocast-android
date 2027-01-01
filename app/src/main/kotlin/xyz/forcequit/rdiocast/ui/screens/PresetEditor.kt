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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import xyz.forcequit.rdiocast.data.prefs.PresetDto
import xyz.forcequit.rdiocast.data.protocol.SelectorPanel
import xyz.forcequit.rdiocast.data.protocol.SystemDto
import xyz.forcequit.rdiocast.data.repository.TalkgroupKey
import xyz.forcequit.rdiocast.data.repository.onIn
import xyz.forcequit.rdiocast.ui.components.PresetIcon
import xyz.forcequit.rdiocast.ui.components.PresetIcons
import xyz.forcequit.rdiocast.ui.theme.RdioPalette

private const val ICONS_PER_ROW = 7

/** What the editor hands back. */
class PresetEdit(
    val name: String,
    val icon: String?,
    val extra: Boolean,
    val onFeed: Boolean,
    val talkgroups: Map<Int, List<Int>>,
)

/** Makes a preset, or changes [existing]. A new one starts with what is on now. */
@Composable
internal fun PresetEditor(
    existing: PresetDto?,
    systems: List<SystemDto>,
    sections: List<SelectorPanel>,
    playing: Set<TalkgroupKey>,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
    onSave: (PresetEdit) -> Unit,
) {
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var icon by remember { mutableStateOf(existing?.icon) }
    var extra by remember { mutableStateOf(existing?.extra == true) }
    var onFeed by remember { mutableStateOf(existing?.onFeed != false) }
    var picked by remember { mutableStateOf(existing?.onIn(systems) ?: playing) }
    var open by remember { mutableStateOf(emptySet<Int>()) }
    var confirmDelete by remember { mutableStateOf(false) }

    Dialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .padding(16.dp)
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(RdioPalette.BgElevatedSoft)
                .border(1.dp, RdioPalette.BorderSubtle, RoundedCornerShape(20.dp))
                .padding(top = 16.dp, bottom = 6.dp),
        ) {
            Text(
                if (existing != null) "Edit preset" else "New preset",
                color = RdioPalette.TextMain,
                fontSize = 20.sp,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            LazyColumn(Modifier.weight(1f, fill = false).padding(horizontal = 16.dp)) {
                item {
                    Heading("NAME")
                    NameField(name) { name = it }
                    Heading("ICON")
                    IconPicker(icon) { icon = if (icon == it) null else it }
                    Heading("WHEN TAPPED")
                    Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val half = Modifier.weight(1f).fillMaxHeight()
                        Mode("Switch to it", "Plays only these talkgroups.", !extra, half) { extra = false }
                        Mode("Add or remove", "Turns these on or off and leaves the rest alone.", extra, half) { extra = true }
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                            .toggleable(onFeed, role = Role.Switch) { onFeed = it },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Show on the main screen", color = RdioPalette.TextMain, fontSize = 14.sp, modifier = Modifier.weight(1f))
                        Switch(
                            checked = onFeed,
                            onCheckedChange = null,
                            colors = SwitchDefaults.colors(checkedTrackColor = RdioPalette.Green, checkedThumbColor = Color.White),
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                    }
                    Heading("TALKGROUPS")
                }
                val total = systems.sumOf { it.talkgroups.size }
                if (needsAllRow(sections, total)) {
                    item {
                        AllTalkgroupsRow(picked.size, total, Modifier) { on ->
                            picked = if (!on) emptySet() else
                                systems.flatMap { sys -> sys.talkgroups.map { sys.id to it.id } }.toSet()
                        }
                    }
                }
                sections.forEachIndexed { index, section ->
                    talkgroupSection(
                        section = section,
                        open = (index in open) != (sections.size == 1),
                        onOpenToggle = { open = if (index in open) open - index else open + index },
                        isOn = { system, talkgroup -> (system to talkgroup) in picked },
                        onSectionToggle = { on ->
                            val keys = section.talkgroups.map { it.system.id to it.talkgroup.id }.toSet()
                            picked = if (on) picked + keys else picked - keys
                        },
                        onTalkgroupToggle = { system, talkgroup, on ->
                            picked = if (on) picked + (system to talkgroup) else picked - (system to talkgroup)
                        },
                    )
                }
                item { Spacer(Modifier.height(8.dp)) }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (existing != null) {
                    TextButton(onClick = { confirmDelete = true }) { Text("Delete", color = RdioPalette.Red) }
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onCancel) { Text("Cancel", color = RdioPalette.TextMuted) }
                val ready = name.isNotBlank() && picked.isNotEmpty()
                TextButton(
                    enabled = ready,
                    onClick = {
                        val here = picked.groupBy({ it.first }, { it.second })
                        // Talkgroups this server doesn't have belong to another one
                        // the preset was made on. They must survive the edit.
                        val known = systems.associate { sys -> sys.id to sys.talkgroups.map { it.id }.toSet() }
                        val elsewhere = existing?.talkgroups.orEmpty()
                            .mapValues { (system, ids) -> ids.filterNot { it in known[system].orEmpty() } }
                            .filterValues { it.isNotEmpty() }
                        val all = (here.keys + elsewhere.keys).associateWith { here[it].orEmpty() + elsewhere[it].orEmpty() }
                        onSave(PresetEdit(name.trim(), icon, extra, onFeed, all))
                    },
                ) { Text("Save", color = if (ready) RdioPalette.Accent else RdioPalette.TextSoft) }
            }
        }
    }

    if (confirmDelete && existing != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            confirmButton = { TextButton(onClick = onDelete) { Text("Delete", color = RdioPalette.Red) } },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("Cancel", color = RdioPalette.TextMuted) }
            },
            title = { Text("Delete preset?") },
            text = { Text("\"${existing.name}\" will be removed.") },
            containerColor = RdioPalette.BgElevated,
            titleContentColor = RdioPalette.TextMain,
            textContentColor = RdioPalette.TextMuted,
        )
    }
}

@Composable
private fun Heading(text: String) {
    Text(
        text,
        color = RdioPalette.TextMuted,
        style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp),
        modifier = Modifier.padding(top = 14.dp, bottom = 6.dp),
    )
}

@Composable
private fun NameField(value: String, onChange: (String) -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(RdioPalette.Surface)
            .border(1.dp, RdioPalette.BorderSubtle, shape)
            .padding(horizontal = 12.dp, vertical = 11.dp),
    ) {
        if (value.isEmpty()) Text("Enter a name", color = RdioPalette.TextSoft, fontSize = 15.sp)
        BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            textStyle = TextStyle(color = RdioPalette.TextMain, fontSize = 15.sp),
            cursorBrush = SolidColor(RdioPalette.Accent),
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Preset name" },
        )
    }
}

@Composable
private fun IconPicker(chosen: String?, onPick: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        PresetIcons.chunked(ICONS_PER_ROW).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
            .height(42.dp)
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
            modifier = Modifier.size(22.dp),
        )
    }
}

@Composable
private fun Mode(title: String, text: String, chosen: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier
            .clip(shape)
            .background(if (chosen) RdioPalette.AccentSoft else RdioPalette.BgElevated)
            .border(1.dp, if (chosen) RdioPalette.Accent else RdioPalette.BorderSubtle, shape)
            .semantics { selected = chosen }
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(title, color = RdioPalette.TextMain, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Text(text, color = RdioPalette.TextMuted, style = TextStyle(fontSize = 12.sp, lineHeight = 15.sp))
    }
}
