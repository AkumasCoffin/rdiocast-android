@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package xyz.forcequit.rdiocast.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import xyz.forcequit.rdiocast.data.protocol.patchNames
import xyz.forcequit.rdiocast.ui.components.PatchLine
import xyz.forcequit.rdiocast.data.protocol.SearchOptions
import xyz.forcequit.rdiocast.data.protocol.SearchResultCall
import xyz.forcequit.rdiocast.data.protocol.SearchResults
import xyz.forcequit.rdiocast.data.protocol.SystemDto
import xyz.forcequit.rdiocast.data.repository.DownloadEvent
import xyz.forcequit.rdiocast.ui.ScannerViewModel
import xyz.forcequit.rdiocast.ui.components.callTitle
import xyz.forcequit.rdiocast.ui.components.ledTextColor
import xyz.forcequit.rdiocast.ui.theme.RdioPalette
import xyz.forcequit.rdiocast.ui.theme.ledColor

private const val PAGE_SIZE = 100
private const val LIVE_REFRESH_MS = 4_000L

private data class SearchFilters(
    val system: SystemDto? = null,
    val talkgroup: Int? = null,
    val tag: String? = null,
    /** Local midnight of the chosen day. */
    val date: Date? = null,
    val sortDescending: Boolean = true,
) {
    fun activeCount(): Int = listOfNotNull(system, talkgroup, tag, date).size
    fun cleared(): SearchFilters = SearchFilters(sortDescending = sortDescending)
}

@Composable
fun SearchScreen(
    vm: ScannerViewModel,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val config by vm.config.collectAsStateWithLifecycle()
    val systems = config?.systems.orEmpty()
    // Tag dropdown follows the server's `tagsToggle` option. When it's off,
    // the dropdown is hidden entirely.
    val tagsEnabled = config?.tagsToggle == true
    val tags = remember(config, tagsEnabled) {
        if (tagsEnabled) config?.tags?.keys?.sorted().orEmpty() else emptyList()
    }

    // Plain collectAsState (not lifecycle-gated): when the composable is first
    // created during a navigation animation, the StateFlow update can land in
    // the brief window before lifecycle reaches STARTED; the gated variant can
    // silently miss it.
    val resultsOrNull by vm.searchResults.collectAsState()
    val searching by vm.searching.collectAsState()
    val results = resultsOrNull ?: SearchResults()
    val transcripts by vm.transcripts.collectAsStateWithLifecycle()
    val patchUpdates by vm.patchUpdates.collectAsStateWithLifecycle()
    val playing by vm.playing.collectAsStateWithLifecycle()
    val isPlaying by vm.isPlaying.collectAsStateWithLifecycle()

    var filters by remember { mutableStateOf(SearchFilters()) }
    var offset by remember { mutableIntStateOf(0) }

    fun runCurrentSearch() {
        vm.runSearch(
            SearchOptions(
                limit = PAGE_SIZE,
                offset = offset,
                sort = if (filters.sortDescending) -1 else 1,
                system = filters.system?.id,
                talkgroup = filters.talkgroup,
                tag = filters.tag,
                // The server reads one day forwards from this instant when
                // sorting oldest first and one day back from it otherwise.
                date = filters.date
                    ?.let { if (filters.sortDescending) dayOffset(it, 1) else it }
                    ?.let(::formatRfc3339),
            )
        )
    }

    LaunchedEffect(filters, offset) { runCurrentSearch() }

    // Up to Android 9 saving to Downloads needs the listener's permission.
    var waitingDownload by remember { mutableStateOf<Long?>(null) }
    val askStorage = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val id = waitingDownload
        waitingDownload = null
        if (granted && id != null) {
            vm.downloadSearchResult(id)
        } else if (!granted) {
            Toast.makeText(context, "Rdiocast needs storage access to save calls", Toast.LENGTH_LONG).show()
        }
    }

    fun download(id: Long) {
        val allowed = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q || ContextCompat.checkSelfPermission(
            context, Manifest.permission.WRITE_EXTERNAL_STORAGE,
        ) == PackageManager.PERMISSION_GRANTED
        if (allowed) {
            vm.downloadSearchResult(id)
        } else {
            waitingDownload = id
            askStorage.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }

    // Live refresh: re-run the current search whenever new calls land
    // on the feed, at most once every few seconds however many calls come
    // in. Not a debounce: on a busy server the calls never stop for long
    // enough, and the list would never refresh. Disabled while the
    // user has paginated past the first page so they're not yanked
    // back to fresh-but-different rows mid-scroll.
    LaunchedEffect(filters, offset) {
        if (offset != 0) return@LaunchedEffect
        vm.liveCallTick
            .conflate()
            .collect {
                delay(LIVE_REFRESH_MS)
                runCurrentSearch()
            }
    }

    LaunchedEffect(Unit) {
        vm.downloads.collect { evt ->
            val msg = when (evt) {
                is DownloadEvent.Saved -> "Saved ${evt.fileName}"
                is DownloadEvent.Failed -> "Download failed: ${evt.reason}"
            }
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        }
    }

    val total = results.count
    val currentPage by remember(offset) { derivedStateOf { offset / PAGE_SIZE } }
    val pageCount = if (total == 0) 1 else ((total + PAGE_SIZE - 1) / PAGE_SIZE)

    fun change(f: SearchFilters) {
        filters = f
        offset = 0
    }

    val listState = rememberLazyListState()
    LaunchedEffect(filters, offset) { listState.scrollToItem(0) }

    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val closeFilters: () -> Unit = { scope.launch { drawer.close() } }
    BackHandler(enabled = drawer.isOpen, onBack = closeFilters)

    ModalNavigationDrawer(
        drawerState = drawer,
        // Swipe closes the panel, but never opens it over the list.
        gesturesEnabled = drawer.isOpen,
        drawerContent = {
            ModalDrawerSheet(
                modifier = Modifier.width(318.dp),
                drawerShape = RectangleShape,
                drawerContainerColor = RdioPalette.BgElevated,
            ) {
                FiltersPanel(
                    systems = systems,
                    tags = tags,
                    filters = filters,
                    onChange = ::change,
                    dateRange = results.dateStart?.let(::parseIso) to results.dateStop?.let(::parseIso),
                    onClose = closeFilters,
                )
            }
        },
    ) {
        Column(Modifier.fillMaxSize()) {
            TopAppBar(
                title = { Text("Search Calls") },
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
                    titleContentColor = RdioPalette.TextMain,
                ),
            )
            FilterBar(
                filters = filters,
                onOpen = { scope.launch { drawer.open() } },
                onChange = ::change,
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    Modifier
                        .clickable { change(filters.copy(sortDescending = !filters.sortDescending)) }
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    SmallText(if (filters.sortDescending) "Newest first" else "Oldest first")
                    Icon(
                        if (filters.sortDescending) Icons.Default.ArrowDownward else Icons.Default.ArrowUpward,
                        contentDescription = null,
                        tint = RdioPalette.TextMuted,
                        modifier = Modifier.size(13.dp),
                    )
                }
                Spacer(Modifier.weight(1f))
                SmallText("%,d call%s".format(total, if (total == 1) "" else "s"))
            }
            // Fixed height, so the list doesn't jump each time a search runs.
            Box(Modifier.fillMaxWidth().height(2.dp).background(RdioPalette.BorderSubtle.copy(alpha = 0.4f))) {
                if (searching) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxSize(),
                        color = RdioPalette.Accent,
                        trackColor = Color.Transparent,
                    )
                }
            }

            if (results.results.isEmpty()) {
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    Text(
                        if (searching || resultsOrNull == null) "Loading calls…" else "No calls match these filters",
                        color = RdioPalette.TextMuted,
                    )
                }
            } else {
                LazyColumn(state = listState, modifier = Modifier.fillMaxWidth().weight(1f)) {
                    items(results.results, key = { it.id }) { found ->
                        val call = patchUpdates[found.id]
                            ?.let { found.copy(talkgroup = it.talkgroup, patches = it.patches) } ?: found
                        val isThisPlaying = playing?.call?.id == call.id && isPlaying
                        ResultRow(
                            call = call,
                            systems = systems,
                            transcript = transcripts[call.id],
                            isPlaying = isThisPlaying,
                            onRequestTranscript = { vm.requestTranscript(call.id) },
                            onPlay = {
                                if (isThisPlaying) vm.stopAudio() else vm.playSearchResult(call.id)
                            },
                            onDownload = { download(call.id) },
                        )
                        HorizontalDivider(color = RdioPalette.BorderSubtle.copy(alpha = 0.4f))
                    }
                }
            }

            HorizontalDivider(color = RdioPalette.BorderSubtle)
            Row(
                Modifier.fillMaxWidth().background(RdioPalette.BgElevated).padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PageButton("Previous", enabled = offset > 0) { offset = (offset - PAGE_SIZE).coerceAtLeast(0) }
                SmallText("%,d / %,d".format(currentPage + 1, pageCount))
                PageButton("Next", enabled = offset + PAGE_SIZE < total) { offset += PAGE_SIZE }
            }
        }
    }
}

@Composable
private fun SmallText(text: String) {
    Text(text, color = RdioPalette.TextMuted, style = LocalTextStyle.current.copy(fontSize = 12.sp))
}

@Composable
private fun PageButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    TextButton(onClick = onClick, enabled = enabled) {
        Text(label, color = if (enabled) RdioPalette.Accent else RdioPalette.TextSoft, fontSize = 13.sp)
    }
}

/** Filters button, then a removable chip for each filter that is on. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterBar(
    filters: SearchFilters,
    onOpen: () -> Unit,
    onChange: (SearchFilters) -> Unit,
) {
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val shape = RoundedCornerShape(7.dp)
        val count = filters.activeCount()
        val tint = if (count > 0) RdioPalette.Accent else RdioPalette.TextMain
        Row(
            Modifier
                .clip(shape)
                .background(RdioPalette.Surface)
                .border(1.dp, if (count > 0) RdioPalette.Accent else RdioPalette.BorderSubtle, shape)
                .clickable(onClick = onOpen)
                .heightIn(min = 36.dp)
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Default.Tune, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
            Text("Filters", color = tint, fontSize = 13.sp)
            if (count > 0) CountBadge(count)
        }
        filters.system?.let { FilterChip(it.label) { onChange(filters.copy(system = null, talkgroup = null)) } }
        filters.talkgroup?.let { id ->
            val tg = filters.system?.talkgroups?.firstOrNull { it.id == id }
            FilterChip(tg?.let(::talkgroupDisplay) ?: "TG $id") { onChange(filters.copy(talkgroup = null)) }
        }
        filters.date?.let { FilterChip(dayLabel(it)) { onChange(filters.copy(date = null)) } }
        filters.tag?.let { FilterChip(it) { onChange(filters.copy(tag = null)) } }
    }
}

@Composable
private fun CountBadge(count: Int) {
    Text(
        "$count",
        color = RdioPalette.BgElevated,
        fontSize = 10.sp,
        lineHeight = 15.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.background(RdioPalette.Accent, CircleShape).padding(horizontal = 5.dp),
    )
}

@Composable
private fun FilterChip(label: String, onRemove: () -> Unit) {
    Row(
        Modifier
            .clip(CircleShape)
            .background(RdioPalette.BgElevatedSoft)
            .border(1.dp, RdioPalette.BorderSubtle, CircleShape)
            .clickable(onClickLabel = "Remove filter", onClick = onRemove)
            .heightIn(min = 36.dp)
            .padding(start = 12.dp, end = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            color = RdioPalette.TextMain,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        Icon(Icons.Default.Close, contentDescription = null, tint = RdioPalette.TextMuted, modifier = Modifier.size(13.dp))
    }
}

private const val COLLAPSED_OPTIONS = 6

/** Filters sheet. Each choice applies straight away; Done only closes it. */
@Composable
private fun FiltersPanel(
    systems: List<SystemDto>,
    tags: List<String>,
    filters: SearchFilters,
    onChange: (SearchFilters) -> Unit,
    dateRange: Pair<Date?, Date?>,
    onClose: () -> Unit,
) {
    var allSystems by remember { mutableStateOf(false) }
    var allTalkgroups by remember(filters.system) { mutableStateOf(false) }
    var allTags by remember { mutableStateOf(false) }
    var query by remember(filters.system) { mutableStateOf("") }
    var pickDate by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("FILTERS", color = RdioPalette.TextMain, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            if (filters.activeCount() > 0) CountBadge(filters.activeCount())
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onClose) {
                Icon(Icons.Default.Close, contentDescription = "Close filters", tint = RdioPalette.TextMuted)
            }
        }
        HorizontalDivider(color = RdioPalette.BorderSubtle)

        LazyColumn(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 14.dp)) {
            item {
                SectionTitle("Sort")
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    QuickOption("Newest first", filters.sortDescending) { onChange(filters.copy(sortDescending = true)) }
                    QuickOption("Oldest first", !filters.sortDescending) { onChange(filters.copy(sortDescending = false)) }
                }
            }
            item {
                SectionTitle("Date")
                val today = localDay(Date())
                val yesterday = dayOffset(today, -1)
                val other = filters.date?.takeIf { it != today && it != yesterday }
                fun toggle(day: Date) = onChange(filters.copy(date = day.takeIf { it != filters.date }))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    QuickOption("Today", filters.date == today) { toggle(today) }
                    QuickOption("Yesterday", filters.date == yesterday) { toggle(yesterday) }
                    QuickOption(other?.let(::dayLabel) ?: "Pick a date", other != null) { pickDate = true }
                }
            }
            item { SectionTitle("System") }
            val shownSystems = if (allSystems) systems else systems.take(COLLAPSED_OPTIONS)
            items(shownSystems, key = { "s${it.id}" }) { system ->
                val on = filters.system?.id == system.id
                OptionRow(system.label, null, on) {
                    onChange(filters.copy(system = system.takeIf { !on }, talkgroup = null))
                }
            }
            if (systems.size > COLLAPSED_OPTIONS) item {
                MoreOptions(allSystems, "Show all ${systems.size} systems") { allSystems = !allSystems }
            }

            item { SectionTitle("Talkgroup") }
            val talkgroups = filters.system?.talkgroups.orEmpty()
            if (filters.system == null) {
                item { SmallText("Pick a system first.") }
            } else {
                item { OptionSearch(query, "Filter talkgroups…") { query = it } }
                val matches = talkgroups.filter {
                    query.isBlank() || it.label.contains(query.trim(), true) || it.name.contains(query.trim(), true)
                }
                val collapse = query.isBlank() && !allTalkgroups
                items(if (collapse) matches.take(COLLAPSED_OPTIONS) else matches, key = { "t${it.id}" }) { tg ->
                    val on = filters.talkgroup == tg.id
                    OptionRow(tg.label, tg.name.takeIf { it != tg.label }, on) {
                        onChange(filters.copy(talkgroup = tg.id.takeIf { !on }))
                    }
                }
                if (matches.isEmpty()) item { SmallText("No talkgroups match.") }
                if (query.isBlank() && talkgroups.size > COLLAPSED_OPTIONS) item {
                    MoreOptions(allTalkgroups, "Show all ${talkgroups.size} talkgroups") { allTalkgroups = !allTalkgroups }
                }
            }

            // Only when the server's tagsToggle option is on, otherwise
            // `tags` arrives empty.
            if (tags.isNotEmpty()) {
                item { SectionTitle("Tag") }
                items(if (allTags) tags else tags.take(COLLAPSED_OPTIONS), key = { "g$it" }) { tag ->
                    val on = filters.tag == tag
                    OptionRow(tag, null, on) { onChange(filters.copy(tag = tag.takeIf { !on })) }
                }
                if (tags.size > COLLAPSED_OPTIONS) item {
                    MoreOptions(allTags, "Show all ${tags.size} tags") { allTags = !allTags }
                }
            }
            item { Spacer(Modifier.height(12.dp)) }
        }

        HorizontalDivider(color = RdioPalette.BorderSubtle)
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = { onChange(filters.cleared()) }, enabled = filters.activeCount() > 0) {
                Text("Clear all", color = if (filters.activeCount() > 0) RdioPalette.TextMain else RdioPalette.TextSoft)
            }
            Button(
                onClick = onClose,
                colors = ButtonDefaults.buttonColors(containerColor = RdioPalette.Accent, contentColor = Color.White),
                shape = RoundedCornerShape(8.dp),
            ) { Text("Done") }
        }
    }

    if (pickDate) {
        DateDialog(
            initial = filters.date,
            minDate = dateRange.first,
            maxDate = dateRange.second,
            onDismiss = { pickDate = false },
            onPick = {
                onChange(filters.copy(date = it))
                pickDate = false
            },
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text.uppercase(),
        color = RdioPalette.TextMuted,
        fontSize = 11.sp,
        letterSpacing = 0.7.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 16.dp, bottom = 6.dp),
    )
}

@Composable
private fun QuickOption(label: String, on: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(7.dp)
    Box(
        Modifier
            .clip(shape)
            .border(1.dp, if (on) RdioPalette.Accent else RdioPalette.BorderSubtle, shape)
            .selectable(selected = on, onClick = onClick)
            .heightIn(min = 36.dp)
            .padding(horizontal = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (on) RdioPalette.Accent else RdioPalette.TextMain, fontSize = 12.5.sp)
    }
}

@Composable
private fun OptionRow(label: String, hint: String?, on: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(6.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (on) RdioPalette.Accent.copy(alpha = 0.10f) else Color.Transparent)
            .selectable(selected = on, onClick = onClick)
            .heightIn(min = 40.dp)
            .padding(horizontal = 6.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val tick = RoundedCornerShape(4.dp)
        Box(
            Modifier
                .size(16.dp)
                .background(if (on) RdioPalette.Accent else Color.Transparent, tick)
                .border(1.dp, if (on) RdioPalette.Accent else RdioPalette.TextSoft, tick),
        ) {
            if (on) Icon(Icons.Default.Check, contentDescription = null, tint = RdioPalette.BgElevated)
        }
        Column(Modifier.weight(1f)) {
            Text(label, color = RdioPalette.TextMain, fontSize = 13.sp, lineHeight = 17.sp)
            if (!hint.isNullOrBlank()) {
                Text(hint, color = RdioPalette.TextMuted, fontSize = 11.sp, lineHeight = 14.sp)
            }
        }
    }
}

@Composable
private fun MoreOptions(expanded: Boolean, showAll: String, onClick: () -> Unit) {
    Text(
        if (expanded) "Show fewer" else showAll,
        color = RdioPalette.Accent,
        fontSize = 12.5.sp,
        modifier = Modifier.clickable(onClick = onClick).padding(horizontal = 6.dp, vertical = 10.dp),
    )
}

@Composable
private fun OptionSearch(value: String, placeholder: String, onChange: (String) -> Unit) {
    val shape = RoundedCornerShape(7.dp)
    BasicTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        textStyle = LocalTextStyle.current.copy(color = RdioPalette.TextMain, fontSize = 13.sp),
        cursorBrush = SolidColor(RdioPalette.Accent),
        modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
        decorationBox = { field ->
            Box(
                Modifier
                    .border(1.dp, RdioPalette.BorderSubtle, shape)
                    .heightIn(min = 40.dp)
                    .padding(horizontal = 11.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (value.isEmpty()) Text(placeholder, color = RdioPalette.TextSoft, fontSize = 13.sp)
                field()
            }
        },
    )
}

@Composable
private fun DateDialog(
    initial: Date?,
    minDate: Date?,
    maxDate: Date?,
    onDismiss: () -> Unit,
    onPick: (Date) -> Unit,
) {
    val state = rememberDatePickerState(
        initialSelectedDateMillis = localDayToPicker(initial ?: Date()),
        yearRange = run {
            val cal = Calendar.getInstance()
            val currentYear = cal.get(Calendar.YEAR)
            val minYear = minDate?.let { cal.time = it; cal.get(Calendar.YEAR) } ?: (currentYear - 5)
            val maxYear = maxDate?.let { cal.time = it; cal.get(Calendar.YEAR) } ?: currentYear
            // The selected day has to be inside the range or the picker throws, and
            // today isn't when the newest call is from last year.
            cal.time = initial ?: Date()
            val selected = cal.get(Calendar.YEAR)
            minOf(minYear, selected)..maxOf(maxYear, selected)
        },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            Button(
                onClick = {
                    val millis = state.selectedDateMillis ?: return@Button
                    onPick(pickerToLocalDay(millis))
                },
                colors = ButtonDefaults.buttonColors(containerColor = RdioPalette.Accent),
            ) { Text("OK") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = RdioPalette.TextMuted) }
        },
        colors = androidx.compose.material3.DatePickerDefaults.colors(
            containerColor = RdioPalette.BgElevated,
        ),
    ) {
        DatePicker(
            state = state,
            showModeToggle = true,
            colors = androidx.compose.material3.DatePickerDefaults.colors(
                containerColor = RdioPalette.BgElevated,
                titleContentColor = RdioPalette.TextMain,
                headlineContentColor = RdioPalette.TextMain,
                weekdayContentColor = RdioPalette.TextMuted,
                subheadContentColor = RdioPalette.TextMuted,
                yearContentColor = RdioPalette.TextMain,
                currentYearContentColor = RdioPalette.Accent,
                selectedYearContentColor = Color.White,
                selectedYearContainerColor = RdioPalette.Accent,
                dayContentColor = RdioPalette.TextMain,
                selectedDayContentColor = Color.White,
                selectedDayContainerColor = RdioPalette.Accent,
                todayContentColor = RdioPalette.Accent,
                todayDateBorderColor = RdioPalette.Accent,
            ),
        )
    }
}

/** One result, laid out like the web app's list: LED-coloured edge, time and
 *  system, then the name, then the transcript. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ResultRow(
    call: SearchResultCall,
    systems: List<SystemDto>,
    transcript: String?,
    isPlaying: Boolean,
    onRequestTranscript: () -> Unit,
    onPlay: () -> Unit,
    onDownload: () -> Unit,
) {
    val system = remember(systems, call.system) { systems.firstOrNull { it.id == call.system } }
    val tg = remember(system, call.talkgroup) { system?.talkgroups?.firstOrNull { it.id == call.talkgroup } }
    val when_ = remember(call.dateTime) { parseAndFormat(call.dateTime) }

    // Effective transcript: prefer the live cache (set by inline CAL
    // payload or TRX flow), fall back to whatever the search response
    // shipped inline. If the server flagged hasTranscript but didn't
    // send the text and we don't have it cached yet, fire an async
    // request once per row composition so the row hydrates on its own.
    val effectiveTranscript = transcript?.takeIf { it.isNotBlank() }
        ?: call.transcript?.takeIf { it.isNotBlank() }
    LaunchedEffect(call.id, effectiveTranscript, call.hasTranscript) {
        if (effectiveTranscript == null && call.hasTranscript) {
            onRequestTranscript()
        }
    }
    val led = ledColor(tg?.led ?: system?.led)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (isPlaying) RdioPalette.Accent.copy(alpha = 0.10f) else Color.Transparent)
            .drawBehind { drawRect(led, size = Size(3.dp.toPx(), size.height)) }
            .padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetaText(when_, RdioPalette.TextMuted)
                MetaText((system?.label?.ifBlank { null } ?: "System ${call.system}").uppercase(), ledTextColor(led))
                if (isPlaying) MetaText("PLAYING", RdioPalette.Accent)
            }
            Text(
                callTitle(tg?.let(::talkgroupDisplay) ?: "TG ${call.talkgroup}", tg?.label.orEmpty()),
                color = RdioPalette.TextMain,
                style = TextStyle(fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium),
            )
            PatchLine(system.patchNames(call.talkgroup, call.patches))
            // Shown in full: search is the place to read whole calls.
            val text = effectiveTranscript?.trim().orEmpty()
            Text(
                text.ifEmpty { if (call.hasTranscript) "Loading transcript…" else "No transcript" },
                color = if (text.isEmpty()) RdioPalette.TextSoft else RdioPalette.TextMain.copy(alpha = 0.85f),
                style = TextStyle(fontSize = 12.5.sp, lineHeight = 17.sp),
            )
        }
        IconButton(onClick = onPlay) {
            if (isPlaying) {
                Icon(Icons.Default.Stop, contentDescription = "Stop", tint = RdioPalette.Accent)
            } else {
                Icon(Icons.Default.PlayArrow, contentDescription = "Play", tint = RdioPalette.Accent)
            }
        }
        IconButton(onClick = onDownload, modifier = Modifier.size(40.dp)) {
            Icon(
                Icons.Default.Download,
                contentDescription = "Download",
                tint = RdioPalette.TextMuted,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun MetaText(text: String, color: Color) {
    Text(
        text,
        color = color,
        style = TextStyle(fontSize = 11.sp, lineHeight = 15.sp, fontFamily = FontFamily.Monospace),
    )
}

/**
 * Prefer the descriptive talkgroup name on the Search screen — matches what
 * a user is likely scanning for. Falls back to the short label, then the id.
 */
private fun talkgroupDisplay(tg: xyz.forcequit.rdiocast.data.protocol.TalkgroupDto): String =
    tg.name.ifBlank { null } ?: tg.label.ifBlank { null } ?: "TG ${tg.id}"

private fun parseIso(iso: String): Date? = xyz.forcequit.rdiocast.util.parseIsoInstant(iso)

/** Time only for today's calls, with the date in front for older ones. */
private fun parseAndFormat(iso: String): String {
    val parsed = parseIso(iso) ?: return iso
    val pattern = if (localDay(parsed) == localDay(Date())) "h:mm:ss a" else "d MMM h:mm:ss a"
    return SimpleDateFormat(pattern, Locale.getDefault()).format(parsed)
}

private fun dayLabel(day: Date): String {
    val today = localDay(Date())
    return when (day) {
        today -> "Today"
        dayOffset(today, -1) -> "Yesterday"
        else -> SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(day)
    }
}

private fun localDay(date: Date): Date = Calendar.getInstance().apply {
    time = date
    set(Calendar.HOUR_OF_DAY, 0)
    set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
}.time

private fun dayOffset(day: Date, days: Int): Date = Calendar.getInstance().apply {
    time = day
    add(Calendar.DAY_OF_YEAR, days)
}.time

// Material's date picker works in UTC midnights, the rest of the screen in
// local ones. Copy the calendar day across rather than the instant.
private fun pickerToLocalDay(millis: Long): Date =
    copyDay(Date(millis), TimeZone.getTimeZone("UTC"), TimeZone.getDefault())

private fun localDayToPicker(date: Date): Long =
    copyDay(date, TimeZone.getDefault(), TimeZone.getTimeZone("UTC")).time

private fun copyDay(date: Date, from: TimeZone, to: TimeZone): Date {
    val source = Calendar.getInstance(from).apply { time = date }
    return Calendar.getInstance(to).apply {
        clear()
        set(source.get(Calendar.YEAR), source.get(Calendar.MONTH), source.get(Calendar.DAY_OF_MONTH))
    }.time
}

private fun formatRfc3339(date: Date): String {
    val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
    fmt.timeZone = TimeZone.getTimeZone("UTC")
    return fmt.format(date)
}

