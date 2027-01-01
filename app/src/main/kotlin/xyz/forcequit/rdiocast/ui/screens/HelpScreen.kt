@file:OptIn(ExperimentalMaterial3Api::class)

package xyz.forcequit.rdiocast.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import xyz.forcequit.rdiocast.ui.components.ButtonLight
import xyz.forcequit.rdiocast.ui.components.ButtonPicture
import xyz.forcequit.rdiocast.ui.theme.RdioPalette

private class HelpEntry(
    val title: String,
    val text: String,
    /** The button as it looks on the live feed, if the entry is about one. */
    val button: String? = null,
    val light: ButtonLight = ButtonLight.None,
    val accent: Boolean = false,
)

private class HelpSection(val title: String, val entries: List<HelpEntry>)

// Change these along with the controls they describe.
private val Sections = listOf(
    HelpSection(
        "BUTTON LIGHTS",
        listOf(
            HelpEntry("Green", "On.", light = ButtonLight.Green),
            HelpEntry("Red", "Off.", light = ButtonLight.Red),
            HelpEntry(
                "Yellow",
                "On, but not doing anything yet. Live Feed is waiting for the server, or Auto Jump is waiting for a hold to end.",
                light = ButtonLight.Amber,
            ),
        ),
    ),
    HelpSection(
        "PLAYBACK",
        listOf(
            HelpEntry(
                "Live Feed",
                "Starts or stops new calls coming in. Stopping it also clears the queue. It is off each time you connect, unless you start from a pinned preset.",
                "LIVE\nFEED", ButtonLight.Green,
            ),
            HelpEntry(
                "Pause",
                "Pauses the sound. New calls wait in the queue until you press it again.",
                "PAUSE", ButtonLight.Red,
            ),
            HelpEntry("Skip Next", "Ends this call and plays the next one waiting.", "SKIP\nNEXT"),
            HelpEntry("Replay Last", "Plays the current call again, or the last one you heard.", "REPLAY\nLAST"),
        ),
    ),
    HelpSection(
        "THIS CALL",
        listOf(
            HelpEntry(
                "Hold System",
                "Only lets in new calls from the same system. Press again to stop holding.",
                "HOLD\nSYS", ButtonLight.Red,
            ),
            HelpEntry(
                "Hold Talkgroup",
                "Only lets in new calls from the same talkgroup. Press again to stop holding.",
                "HOLD\nTG", ButtonLight.Red,
            ),
            HelpEntry(
                "Avoid",
                "Skips this call and mutes its talkgroup until you clear it or connect again.",
                "AVOID",
            ),
            HelpEntry(
                "Clear Avoids",
                "Unmutes every avoided talkgroup. Only shows when there is one.",
                "CLEAR\nAVOIDS",
            ),
        ),
    ),
    HelpSection(
        "FIND",
        listOf(
            HelpEntry("More", "Opens all the controls, including the ones below.", "MORE", accent = true),
            HelpEntry(
                "Search Call",
                "Finds past calls by date, system, talkgroup or tag. Play one, or save it to Download/Rdiocast.",
                "SEARCH\nCALL",
            ),
            HelpEntry(
                "Select Talkgroups",
                "Picks what the Live Feed plays. Tap a group to open it. Turning one off also drops its calls from the queue. Every talkgroup is on again each time you connect, so save your picks as a preset to reuse them.",
                "SELECT\nTG",
            ),
        ),
    ),
    HelpSection(
        "PRESETS",
        listOf(
            HelpEntry("Make one", "In Select Talkgroups, press New. Pick its talkgroups, then give it a name and an icon."),
            HelpEntry("Switch to it", "A tap plays only that preset's talkgroups and turns off the rest. Use this for your main one."),
            HelpEntry("Add or remove", "A tap turns that preset's talkgroups on or off and leaves the others alone. Use this for extras."),
            HelpEntry("On the live feed", "Presets sit under the display, or along the top when the phone is on its side. They are green while they are on. Press Edit in Select Talkgroups to show icons, names or both there, and to change or delete a preset."),
            HelpEntry("On the connection card", "Pin one preset to a connection while making or editing it. Its button on the card connects and starts the Live Feed with only that preset."),
        ),
    ),
    HelpSection(
        "CATCH UP",
        listOf(
            HelpEntry(
                "Auto Jump",
                "Drops the oldest waiting calls when you fall too far behind, even while paused. It waits during a hold.",
                "AUTO\nJUMP", ButtonLight.Green,
            ),
            HelpEntry("Jump at", "How far behind you can get before Auto Jump steps in, from 1 to 10 minutes."),
        ),
    ),
    HelpSection(
        "ON THE SCREEN",
        listOf(
            HelpEntry("Top left button", "Goes back to your connections. The feed keeps playing."),
            HelpEntry("Top right light", "Lights up in the call's colour while it plays, and fades in and out while paused."),
            HelpEntry("Queue and Delay", "How many calls are waiting, and how long it takes to catch up."),
            HelpEntry("FREQ, TGID, UID", "Frequency in Hz, talkgroup number, and the ID of the radio that is talking."),
            HelpEntry("PATCH", "This call went to more than one talkgroup. The others are listed after it. You hear it if any of them is on."),
            HelpEntry("Transcript", "What was said, as text, if the server makes transcripts."),
        ),
    ),
)

/** Explains the live feed's buttons, settings and display. */
@Composable
fun HelpScreen(onBack: () -> Unit) {
    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text("Help") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = RdioPalette.TextMain,
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    scrolledContainerColor = Color.Transparent,
                    titleContentColor = RdioPalette.TextMain,
                ),
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .widthIn(max = 640.dp)
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Sections.forEach { Section(it) }
        }
    }
}

@Composable
private fun Section(section: HelpSection) {
    val shape = RoundedCornerShape(12.dp)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            section.title,
            modifier = Modifier.semantics { heading() },
            style = TextStyle(
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.sp,
                color = RdioPalette.TextMuted,
            ),
        )
        Column(
            Modifier
                .fillMaxWidth()
                .background(RdioPalette.BgElevated, shape)
                .border(1.dp, RdioPalette.BorderSubtle, shape)
                .padding(horizontal = 12.dp, vertical = 2.dp),
        ) {
            section.entries.forEachIndexed { i, entry ->
                if (i > 0) HorizontalDivider(color = RdioPalette.BorderSubtleSoft)
                Entry(entry)
            }
        }
    }
}

@Composable
private fun Entry(entry: HelpEntry) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 10.dp).semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val lightColor = entry.light.color
        if (entry.button != null) {
            ButtonPicture(entry.button, entry.light, entry.accent, Modifier.width(84.dp))
        } else if (lightColor != null) {
            Box(Modifier.padding(horizontal = 4.dp).size(10.dp).background(lightColor, CircleShape))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                entry.title,
                style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = RdioPalette.TextMain),
            )
            Text(
                entry.text,
                style = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, color = RdioPalette.TextMuted),
            )
        }
    }
}
