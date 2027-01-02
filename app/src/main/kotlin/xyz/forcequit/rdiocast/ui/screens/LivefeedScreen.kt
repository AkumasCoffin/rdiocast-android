package xyz.forcequit.rdiocast.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import xyz.forcequit.rdiocast.data.protocol.patchNames
import xyz.forcequit.rdiocast.ui.components.PatchLine
import xyz.forcequit.rdiocast.audio.QueuedCall
import xyz.forcequit.rdiocast.data.protocol.ConfigDto
import xyz.forcequit.rdiocast.data.protocol.SystemDto
import xyz.forcequit.rdiocast.data.protocol.TalkgroupDto
import xyz.forcequit.rdiocast.ui.ScannerViewModel
import xyz.forcequit.rdiocast.ui.components.callTitle
import xyz.forcequit.rdiocast.ui.components.ledTextColor
import xyz.forcequit.rdiocast.ui.components.LcdPanel
import xyz.forcequit.rdiocast.ui.components.LcdText
import xyz.forcequit.rdiocast.ui.components.StatusLight
import xyz.forcequit.rdiocast.ui.components.PresetStrip
import xyz.forcequit.rdiocast.ui.components.TopBar
import xyz.forcequit.rdiocast.ui.components.SystemMessageStrip
import xyz.forcequit.rdiocast.ui.theme.RdioPalette
import xyz.forcequit.rdiocast.ui.theme.ledColor
import xyz.forcequit.rdiocast.util.parseIsoInstant
import java.text.SimpleDateFormat
import java.util.Locale

@Composable
fun LivefeedScreen(
    vm: ScannerViewModel,
    onOpenSelector: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenConnections: () -> Unit,
    onOpenHelp: () -> Unit,
) {
    val config by vm.config.collectAsStateWithLifecycle()
    val playing by vm.playing.collectAsStateWithLifecycle()
    val queue by vm.queue.collectAsStateWithLifecycle()
    val history by vm.history.collectAsStateWithLifecycle()
    val paused by vm.paused.collectAsStateWithLifecycle()
    val held by vm.held.collectAsStateWithLifecycle()
    val transcripts by vm.transcripts.collectAsStateWithLifecycle()
    val systemMessages by vm.systemMessages.collectAsStateWithLifecycle()
    val closedSystemMessages by vm.closedSystemMessages.collectAsStateWithLifecycle()
    val feedPresets by vm.feedPresets.collectAsStateWithLifecycle()
    val presetsInUse by vm.presetsInUse.collectAsStateWithLifecycle()
    val presetIcons by vm.presetIcons.collectAsStateWithLifecycle()
    val presetNames by vm.presetNames.collectAsStateWithLifecycle()
    val delayMs by vm.delayMs.collectAsStateWithLifecycle()
    val jumpFlashMs by vm.jumpFlashMs.collectAsStateWithLifecycle()

    val branding = config?.branding?.takeIf { it.isNotBlank() } ?: "Rdiocast"
    val profiles by vm.profiles.collectAsStateWithLifecycle()
    val lastProfileId by vm.lastProfileId.collectAsStateWithLifecycle()
    val activeProfileName = remember(profiles, lastProfileId) {
        profiles.firstOrNull { it.id == lastProfileId }?.name
    }

    val timeFmt = remember { SimpleDateFormat("h:mm:ss a", Locale.getDefault()) }
    val dateFmt = remember { SimpleDateFormat("MM/dd", Locale.getDefault()) }

    val currentSys: SystemDto? = config?.systems?.firstOrNull { it.id == playing?.call?.system }
    val currentTg: TalkgroupDto? = currentSys?.talkgroups?.firstOrNull { it.id == playing?.call?.talkgroup }

    // On its side there is width to spare and no height: the call, the call
    // list and the buttons go next to each other.
    val window = LocalConfiguration.current
    val wide = window.screenWidthDp >= SIDE_BY_SIDE_DP && window.screenWidthDp > window.screenHeightDp

    // Big text or a smaller phone has no room for the call list in its own column.
    val ownList = window.screenWidthDp / window.fontScale.coerceAtLeast(1f) >= OWN_LIST_DP

    val presetStrip: @Composable () -> Unit = {
        PresetStrip(feedPresets, presetsInUse, presetIcons, presetNames, onTap = vm::tapPreset)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .padding(top = if (wide) 8.dp else 20.dp, bottom = if (wide) 6.dp else 12.dp),
        verticalArrangement = Arrangement.spacedBy(if (wide) 8.dp else 14.dp),
    ) {
        // Talkgroup color wins over the system's. The
        // second color resolves the same way and falls back to the first, so
        // a one-color call lights both lightbar modules in that color.
        val ledName = currentTg?.led ?: currentSys?.led
        val led2Name = currentTg?.led2 ?: currentSys?.led2 ?: ledName
        TopBar(
            title = branding,
            connectionName = activeProfileName,
            light = StatusLight(
                color = ledColor(ledName),
                secondColor = ledColor(led2Name),
                playing = playing != null,
                paused = paused,
                dual = config?.dualLed == true,
                alternating = config?.wigWagLed == true,
            ),
            onOpenConnections = onOpenConnections,
            onOpenHelp = onOpenHelp,
            middle = presetStrip.takeIf { wide && feedPresets.isNotEmpty() },
        )

        // System and maintenance messages from the server, above the display.
        // Nothing is drawn when there are none.
        SystemMessageStrip(
            messages = systemMessages,
            closed = closedSystemMessages,
            onClose = vm::closeSystemMessage,
            onReopen = vm::reopenSystemMessage,
        )

        // Live-transcript lookup: prefer the cache (latest TRX wins),
        // fall back to whatever came inline on the CAL.
        val activeTranscript = playing?.call?.let {
            transcripts[it.id]?.takeIf { t -> t.isNotBlank() } ?: it.transcript
        }

        // Kick a one-shot TRX request for the playing call whenever the
        // server hasn't given us a transcript yet. Repository handles
        // dedup; the server replies via the same TRX flow. Triggered on
        // call-id change so each new call gets exactly one initial ask.
        val playingId = playing?.call?.id
        LaunchedEffect(playingId, activeTranscript) {
            val id = playingId ?: return@LaunchedEffect
            if (id <= 0) return@LaunchedEffect
            if (activeTranscript?.isNotBlank() == true) return@LaunchedEffect
            // Tiny delay so Whisper has a head start vs. spamming the
            // server on every CAL.
            delay(4000)
            if (transcripts[id].isNullOrBlank()) {
                vm.requestTranscript(id)
            }
        }

        val currentCall: @Composable (Modifier) -> Unit = { modifier ->
            CurrentCall(
                playing = playing,
                system = currentSys,
                talkgroup = currentTg,
                color = ledColor(ledName),
                queued = queue.size,
                delayMs = delayMs,
                jumpedMs = jumpFlashMs,
                held = held,
                transcript = activeTranscript,
                timeFmt = timeFmt,
                dateFmt = dateFmt,
                modifier = modifier,
                ownColumn = wide && ownList,
            )
        }
        val callList: @Composable (Modifier, (@Composable () -> Unit)?) -> Unit = { modifier, header ->
            HistoryList(history, timeFmt, playing?.call?.id, config, transcripts, modifier, header)
        }

        if (wide) {
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LcdPanel(Modifier.weight(1f).fillMaxHeight()) {
                    if (ownList) Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        // The list is the wider one. The call fills its column's height.
                        BoxWithConstraints(Modifier.weight(0.8f).fillMaxHeight()) {
                            val column = maxHeight
                            Box(Modifier.verticalScroll(rememberScrollState())) {
                                currentCall(Modifier.heightIn(min = column))
                            }
                        }
                        callList(Modifier.weight(1f).fillMaxHeight(), null)
                    } else {
                        callList(Modifier.fillMaxSize()) { currentCall(Modifier) }
                    }
                }
                LivefeedControls(
                    vm = vm,
                    onOpenSelector = onOpenSelector,
                    onOpenSearch = onOpenSearch,
                    modifier = Modifier.width((window.screenWidthDp.dp / 4).coerceIn(190.dp, 320.dp)).fillMaxHeight(),
                    stacked = true,
                )
            }
            return@Column
        }

        LcdPanel(Modifier.fillMaxWidth().weight(1f)) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                if (maxHeight < 420.dp) {
                    // A small window: the current call scrolls
                    // with the list, or the list would have no room left.
                    callList(Modifier.fillMaxSize()) { currentCall(Modifier) }
                } else {
                    val currentMax = maxHeight * 0.65f
                    Column(Modifier.fillMaxSize()) {
                        // A very long transcript scrolls here instead of
                        // pushing the call list off the screen.
                        Box(Modifier.heightIn(max = currentMax).verticalScroll(rememberScrollState())) {
                            currentCall(Modifier)
                        }
                        Spacer(Modifier.height(10.dp))
                        callList(Modifier.weight(1f), null)
                    }
                }
            }
        }

        presetStrip()

        LivefeedControls(
            vm = vm,
            onOpenSelector = onOpenSelector,
            onOpenSearch = onOpenSearch,
        )
    }
}

/** Narrower than this, the buttons don't fit beside the display. */
private const val SIDE_BY_SIDE_DP = 560

/** From here the call list fits beside the current call as well. */
private const val OWN_LIST_DP = 680

/** System name as a small tag tinted with the call's LED colour. */
@Composable
internal fun SystemTag(label: String, color: Color) {
    val shape = RoundedCornerShape(5.dp)
    Box(
        Modifier
            .clip(shape)
            .background(color.copy(alpha = 0.11f))
            .border(1.dp, color.copy(alpha = 0.47f), shape)
            .padding(horizontal = 7.dp, vertical = 1.dp),
    ) {
        LcdText(
            text = label,
            size = 11f,
            weight = FontWeight.Medium,
            color = ledTextColor(color),
            maxLines = Int.MAX_VALUE,
        )
    }
}

internal val CardFill = Color(0x0AFFFFFF)

@Composable
private fun HistoryList(
    history: List<QueuedCall>,
    timeFmt: SimpleDateFormat,
    currentId: Long?,
    config: ConfigDto?,
    transcripts: Map<Long, String>,
    modifier: Modifier = Modifier,
    header: (@Composable () -> Unit)? = null,
) {
    val listState = rememberLazyListState()
    val topId = history.firstOrNull()?.call?.id

    // Stay on the newest call unless the user has scrolled down. Whether we
    // follow is decided only when a scroll ends: LazyColumn keeps its place by
    // item key, so checking the position as calls arrive loses the top when
    // several land close together.
    var followTop by remember { mutableStateOf(true) }
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }.collect { scrolling ->
            if (!scrolling) {
                followTop = listState.firstVisibleItemIndex == 0 &&
                    listState.firstVisibleItemScrollOffset < 64
            }
        }
    }
    LaunchedEffect(topId) {
        if (followTop) listState.requestScrollToItem(0)
    }

    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxWidth()
            .drawWithContent {
                drawContent()
                // Custom scrollbar: only paint when content overflows.
                // Thumb height ≈ viewport / content, position scales with
                // first-visible item + offset.
                val info = listState.layoutInfo
                val totalItems = info.totalItemsCount
                val visible = info.visibleItemsInfo
                if (totalItems == 0 || visible.isEmpty()) return@drawWithContent
                if (totalItems <= visible.size) return@drawWithContent
                val avgItem = visible.sumOf { it.size }.toFloat() / visible.size
                if (avgItem <= 0f) return@drawWithContent
                val totalHeight = avgItem * totalItems
                val viewport = size.height
                if (totalHeight <= viewport) return@drawWithContent
                val thumbH = (viewport * viewport / totalHeight).coerceAtLeast(24f)
                val scrolled = listState.firstVisibleItemIndex * avgItem +
                    listState.firstVisibleItemScrollOffset
                val progress = (scrolled / (totalHeight - viewport)).coerceIn(0f, 1f)
                val thumbY = progress * (viewport - thumbH)
                val trackWidth = 3f
                drawRoundRect(
                    color = Color(0x33FFFFFF),
                    topLeft = Offset(size.width - trackWidth - 1f, 0f),
                    size = Size(trackWidth, viewport),
                    cornerRadius = CornerRadius(trackWidth / 2f, trackWidth / 2f),
                )
                drawRoundRect(
                    color = Color(0xCCFCA5A5),
                    topLeft = Offset(size.width - trackWidth - 1f, thumbY),
                    size = Size(trackWidth, thumbH),
                    cornerRadius = CornerRadius(trackWidth / 2f, trackWidth / 2f),
                )
            },
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        if (header != null) {
            // Same room for the scrollbar as the cards below.
            item(key = "current") { Box(Modifier.padding(end = 7.dp)) { header() } }
        }
        if (history.isEmpty()) {
            item(key = "empty") { LcdText(text = "No calls yet", size = 12f, muted = true) }
        }
        items(history, key = { it.call.id }) { item ->
            val system = config?.systems?.firstOrNull { it.id == item.call.system }
            val talkgroup = system?.talkgroups?.firstOrNull { it.id == item.call.talkgroup }
            HistoryCard(
                item = item,
                timeFmt = timeFmt,
                color = ledColor(talkgroup?.led ?: system?.led),
                patchedTo = system.patchNames(item.call.talkgroup, item.call.patches),
                replaying = currentId != null && item.call.id == currentId,
                transcripts = transcripts,
            )
        }
    }
}

/** One past call: LED-coloured edge, system tag and time, then the name with
 *  its short label, then the transcript. Everything wraps, nothing is cut off. */
@Composable
private fun HistoryCard(
    item: QueuedCall,
    timeFmt: SimpleDateFormat,
    color: Color,
    patchedTo: List<String>,
    replaying: Boolean,
    transcripts: Map<Long, String>,
) {
    val label = item.talkgroupLabel ?: "TG ${item.call.talkgroup}"
    val name = item.talkgroupName?.ifBlank { null } ?: label
    val transcript = (transcripts[item.call.id]?.takeIf { it.isNotBlank() } ?: item.call.transcript)
        ?.trim().orEmpty()
    Column(
        Modifier
            .fillMaxWidth()
            // Room for the scrollbar.
            .padding(end = 7.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(if (replaying) Color(0x22F97316) else CardFill)
            .drawWithContent {
                drawContent()
                drawRect(color, size = Size(3.dp.toPx(), size.height))
            }
            .padding(start = 12.dp, end = 9.dp, top = 7.dp, bottom = 7.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.weight(1f)) {
                SystemTag(item.systemLabel ?: "System ${item.call.system}", color)
            }
            LcdText(
                text = parseIsoInstant(item.call.dateTime)?.let(timeFmt::format).orEmpty(),
                size = 11f,
                muted = true,
            )
        }
        Text(
            text = callTitle(name, label),
            color = if (replaying) RdioPalette.Accent else RdioPalette.TextMain,
            style = TextStyle(fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium),
        )
        PatchLine(patchedTo, size = 11.5f)
        if (transcript.isNotEmpty()) {
            Text(
                text = transcript,
                color = if (replaying) RdioPalette.Accent.copy(alpha = 0.85f) else RdioPalette.TextMuted,
                style = TextStyle(fontSize = 11.5.sp, lineHeight = 15.sp),
            )
        }
    }
}
