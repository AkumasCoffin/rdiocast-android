package xyz.forcequit.rdiocast.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import xyz.forcequit.rdiocast.audio.QueuedCall
import xyz.forcequit.rdiocast.data.protocol.CallDto
import xyz.forcequit.rdiocast.data.protocol.ConfigDto
import xyz.forcequit.rdiocast.data.protocol.SystemDto
import xyz.forcequit.rdiocast.data.protocol.TalkgroupDto
import xyz.forcequit.rdiocast.data.repository.HoldState
import xyz.forcequit.rdiocast.ui.ScannerViewModel
import xyz.forcequit.rdiocast.ui.components.LcdBigText
import xyz.forcequit.rdiocast.ui.components.callTitle
import xyz.forcequit.rdiocast.ui.components.ledTextColor
import xyz.forcequit.rdiocast.ui.components.LcdPanel
import xyz.forcequit.rdiocast.ui.components.LcdSpacerSmall
import xyz.forcequit.rdiocast.ui.components.LcdText
import xyz.forcequit.rdiocast.ui.components.RdioButton
import xyz.forcequit.rdiocast.ui.components.RdioButtonState
import xyz.forcequit.rdiocast.ui.components.RdioClickTone
import xyz.forcequit.rdiocast.ui.components.StatusBar
import xyz.forcequit.rdiocast.ui.components.SystemMessageStrip
import xyz.forcequit.rdiocast.ui.theme.RdioPalette
import xyz.forcequit.rdiocast.ui.theme.ledColor
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun LivefeedScreen(
    vm: ScannerViewModel,
    onOpenSelector: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenConnections: () -> Unit,
) {
    val config by vm.config.collectAsStateWithLifecycle()
    val playing by vm.playing.collectAsStateWithLifecycle()
    val queue by vm.queue.collectAsStateWithLifecycle()
    val history by vm.history.collectAsStateWithLifecycle()
    val paused by vm.paused.collectAsStateWithLifecycle()
    val held by vm.held.collectAsStateWithLifecycle()
    val active by vm.livefeedActive.collectAsStateWithLifecycle()
    val livefeedEnabled by vm.livefeedEnabled.collectAsStateWithLifecycle()
    val avoided by vm.avoided.collectAsStateWithLifecycle()
    val transcripts by vm.transcripts.collectAsStateWithLifecycle()
    val systemMessages by vm.systemMessages.collectAsStateWithLifecycle()
    val closedSystemMessages by vm.closedSystemMessages.collectAsStateWithLifecycle()
    val delayMs by vm.delayMs.collectAsStateWithLifecycle()
    val jumpFlashMs by vm.jumpFlashMs.collectAsStateWithLifecycle()
    val autoJump by vm.autoJump.collectAsStateWithLifecycle()
    val autoJumpThreshold by vm.autoJumpThreshold.collectAsStateWithLifecycle()

    val branding = config?.branding?.takeIf { it.isNotBlank() } ?: "Rdiocast"
    val profiles by vm.profiles.collectAsStateWithLifecycle()
    val lastProfileId by vm.lastProfileId.collectAsStateWithLifecycle()
    val activeProfileName = remember(profiles, lastProfileId) {
        profiles.firstOrNull { it.id == lastProfileId }?.name
    }

    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }
    val timeFmt = remember { SimpleDateFormat("h:mm:ss a", Locale.getDefault()) }
    val dateFmt = remember { SimpleDateFormat("MM/dd", Locale.getDefault()) }

    val currentSys: SystemDto? = config?.systems?.firstOrNull { it.id == playing?.call?.system }
    val currentTg: TalkgroupDto? = currentSys?.talkgroups?.firstOrNull { it.id == playing?.call?.talkgroup }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 640.dp)
            .padding(horizontal = 16.dp)
            .padding(top = 20.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Talkgroup color wins over the system's, matching the webapp. The
        // second color resolves the same way and falls back to the first, so
        // a one-color call lights both lightbar modules in that color.
        val ledName = currentTg?.led ?: currentSys?.led
        val led2Name = currentTg?.led2 ?: currentSys?.led2 ?: ledName
        StatusBar(
            branding = branding,
            ledOn = playing != null,
            ledColor = ledColor(ledName),
            paused = paused,
            dualLed = config?.dualLed == true,
            ledColor2 = ledColor(led2Name),
            wigWag = config?.wigWagLed == true,
            onSwitchConnection = onOpenConnections,
            connectionLabel = activeProfileName ?: "Connections",
        )

        // System and maintenance messages from the server, above the display
        // as in the webapp. Nothing is drawn when there are none.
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
            // server on every CAL. 4s matches the webapp's poll floor.
            delay(4000)
            if (transcripts[id].isNullOrBlank()) {
                vm.requestTranscript(id)
            }
        }

        LcdPanel(Modifier.fillMaxWidth().weight(1f)) {
            val currentCall: @Composable () -> Unit = {
                Column(Modifier.fillMaxWidth()) {
                    DisplayRows(
                        now = now,
                        timeFmt = timeFmt,
                        dateFmt = dateFmt,
                        queueSize = queue.size,
                        delayMs = delayMs,
                        jumpFlashMs = jumpFlashMs,
                        playing = playing,
                        system = currentSys,
                        talkgroup = currentTg,
                        held = held,
                        transcript = activeTranscript,
                    )
                }
            }
            BoxWithConstraints(Modifier.fillMaxSize()) {
                if (maxHeight < 420.dp) {
                    // Landscape or a small window: the current call scrolls
                    // with the list, or the list would have no room left.
                    HistoryList(history, timeFmt, playing?.call?.id, config, transcripts, Modifier.fillMaxSize(), currentCall)
                } else {
                    val currentMax = maxHeight * 0.65f
                    Column(Modifier.fillMaxSize()) {
                        // A very long transcript scrolls here instead of
                        // pushing the call list off the screen.
                        Box(Modifier.heightIn(max = currentMax).verticalScroll(rememberScrollState())) {
                            currentCall()
                        }
                        Spacer(Modifier.height(10.dp))
                        HistoryList(history, timeFmt, playing?.call?.id, config, transcripts, Modifier.weight(1f))
                    }
                }
            }
        }

        val hasCallContext = playing != null || history.isNotEmpty()
        val liveState = when {
            !livefeedEnabled -> RdioButtonState.Off
            active -> RdioButtonState.On
            else -> RdioButtonState.Partial
        }
        var showControls by rememberSaveable { mutableStateOf(false) }
        QuickBar(
            liveState = liveState,
            livefeedEnabled = livefeedEnabled,
            paused = paused,
            onLiveFeed = vm::toggleLivefeed,
            onPause = vm::togglePause,
            onSkip = vm::skip,
            onMore = { showControls = true },
        )

        if (showControls) ControlsSheet(onDismiss = { showControls = false }) {
            ControlGrid(
                livefeedEnabled = livefeedEnabled,
                liveState = liveState,
                paused = paused,
                held = held,
                hasCallContext = hasCallContext,
                anyAvoided = avoided.isNotEmpty(),
                autoJump = autoJump,
                autoJumpSuspended = autoJump && held != HoldState.None,
                autoJumpThreshold = autoJumpThreshold,
                onLiveFeed = vm::toggleLivefeed,
                onHoldSys = vm::holdSystem,
                onHoldTg = vm::holdTalkgroup,
                onReplay = vm::replayLast,
                onSkip = vm::skip,
                onAvoid = vm::avoidCurrent,
                onPause = vm::togglePause,
                onSelectTg = { showControls = false; onOpenSelector() },
                onSearch = { showControls = false; onOpenSearch() },
                onClearAvoids = vm::clearAvoids,
                onAutoJump = vm::toggleAutoJump,
                onAutoJumpThreshold = vm::setAutoJumpThreshold,
            )
        }
    }
}

/** The controls people reach for most, always on screen. MORE opens the rest. */
@Composable
private fun QuickBar(
    liveState: RdioButtonState,
    livefeedEnabled: Boolean,
    paused: Boolean,
    onLiveFeed: () -> Unit,
    onPause: () -> Unit,
    onSkip: () -> Unit,
    onMore: () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val m = Modifier.weight(1f)
        // Four across is narrow, so no glow: it would cover the labels.
        LiveFeedButton(liveState, livefeedEnabled, onLiveFeed, m, pulse = false)
        PauseButton(paused, onPause, m, pulse = false)
        RdioButton(label = "SKIP\nNEXT", onClick = onSkip, modifier = m, tone = RdioClickTone.Activate)
        RdioButton(label = "MORE", onClick = onMore, modifier = m, accent = true)
    }
}

@Composable
private fun LiveFeedButton(
    state: RdioButtonState,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
    pulse: Boolean = true,
) {
    RdioButton(
        label = "LIVE\nFEED",
        onClick = onClick,
        modifier = modifier,
        state = state,
        tone = if (enabled) RdioClickTone.Deactivate else RdioClickTone.Activate,
        pulse = pulse,
    )
}

@Composable
private fun PauseButton(paused: Boolean, onClick: () -> Unit, modifier: Modifier, pulse: Boolean = true) {
    RdioButton(
        label = "PAUSE",
        onClick = onClick,
        modifier = modifier,
        state = if (paused) RdioButtonState.On else RdioButtonState.Off,
        tone = if (paused) RdioClickTone.Activate else RdioClickTone.Deactivate,
        pulse = pulse,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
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

@Composable
private fun DisplayRows(
    now: Long,
    timeFmt: SimpleDateFormat,
    dateFmt: SimpleDateFormat,
    queueSize: Int,
    delayMs: Long,
    jumpFlashMs: Long,
    playing: QueuedCall?,
    system: SystemDto?,
    talkgroup: TalkgroupDto?,
    held: HoldState,
    transcript: String?,
) {
    val call: CallDto? = playing?.call
    Row(Modifier.fillMaxWidth().heightIn(min = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        LcdText(timeFmt.format(Date(now)), modifier = Modifier.weight(1f))
        LcdText("Queue: $queueSize")
        val delayText = formatDelayMs(delayMs)
        if (delayText.isNotEmpty()) {
            Spacer(Modifier.width(8.dp))
            LcdText(
                text = "Delay: $delayText",
                size = 12f,
                weight = FontWeight.SemiBold,
                color = RdioPalette.Accent,
            )
            val removedText = formatDelayMs(jumpFlashMs)
            if (removedText.isNotEmpty()) {
                Spacer(Modifier.width(6.dp))
                LcdText(
                    text = "-$removedText",
                    size = 12f,
                    weight = FontWeight.Bold,
                    color = RdioPalette.Red,
                )
            }
        }
    }
    LcdSpacerSmall()
    // Current call: system tag (in the call's LED colour) and hold/patch flags,
    // then the name on its own line, then the short label, tag and time.
    val callColor = ledColor(talkgroup?.led ?: system?.led)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(Modifier.weight(1f)) {
            SystemTag(
                label = system?.label ?: playing?.systemLabel ?: call?.let { "System ${it.system}" } ?: "—",
                color = if (call == null) RdioPalette.TextMuted else callColor,
            )
        }
        if (held is HoldState.Talkgroup || held is HoldState.System) {
            HoldFlag(text = if (held is HoldState.System) "HOLD SYS" else "HOLD TG")
        }
        if (call?.patches?.isNotEmpty() == true) HoldFlag(text = "PATCH")
    }
    Spacer(Modifier.height(4.dp))
    val shortLabel = talkgroup?.label ?: playing?.talkgroupLabel ?: call?.let { "TG ${it.talkgroup}" }
    LcdBigText(
        talkgroup?.name?.ifBlank { null } ?: playing?.talkgroupName?.ifBlank { null } ?: shortLabel ?: "Idle",
    )
    val callTime = call?.dateTime?.let(::parseIso)
        ?.let { "${dateFmt.format(it)} ${timeFmt.format(it)}" }
    LcdText(
        text = listOfNotNull(shortLabel, talkgroup?.tag, callTime)
            .filter { it.isNotBlank() }
            .joinToString(" · ")
            .ifEmpty { "—" },
        size = 13f,
        muted = true,
        maxLines = Int.MAX_VALUE,
    )
    LcdSpacerSmall()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        StatBox("FREQ", formatFrequency(call?.frequency), Modifier.weight(1f))
        StatBox("TGID", "${call?.talkgroup ?: 0}", Modifier.weight(1f))
        StatBox("UID", call?.source?.toString() ?: "—", Modifier.weight(1f))
    }
    Spacer(Modifier.height(10.dp))
    TranscriptPanel(
        transcript = transcript,
        ledColor = callColor,
    )
}

/**
 * Live-transcript panel under the call info, mirroring the webapp's
 * live-transcript box. Reserves two lines of vertical space so the
 * LCD layout doesn't shift when text arrives, shows an "—" placeholder
 * when empty, and uses the active system / talkgroup LED color as the
 * left-border tint.
 */
@Composable
private fun TranscriptPanel(
    transcript: String?,
    ledColor: Color,
) {
    val text = transcript?.trim().orEmpty()
    val hasText = text.isNotBlank()
    val borderTint = if (hasText) ledColor.copy(alpha = 0.55f) else Color(0x33FFFFFF)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(Color(0x33000000), RoundedCornerShape(6.dp))
            .border(1.dp, borderTint, RoundedCornerShape(6.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        LcdText(
            text = "TRANSCRIPT",
            size = 9f,
            weight = FontWeight.Bold,
            color = if (hasText) ledColor else RdioPalette.TextMuted,
        )
        if (hasText) {
            // No maxLines cap: long transcripts should show in full so the
            // user can read everything Whisper returned without scrolling
            // to a different screen.
            Text(
                text = text,
                color = RdioPalette.TextMain,
                style = TextStyle(
                    fontSize = 13.sp,
                    lineHeight = 17.sp,
                    fontWeight = FontWeight.Normal,
                ),
                minLines = 2,
            )
        } else {
            Text(
                text = "—",
                color = RdioPalette.TextSoft,
                style = TextStyle(
                    fontSize = 13.sp,
                    lineHeight = 17.sp,
                    fontWeight = FontWeight.Normal,
                ),
                minLines = 2,
            )
        }
    }
}

/** System name as a small tag tinted with the call's LED colour. */
@Composable
private fun SystemTag(label: String, color: Color) {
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

@Composable
private fun StatBox(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(6.dp))
            .background(CardFill)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        LcdText(text = label, size = 9.5f, muted = true, lineHeight = 13f)
        LcdText(text = value, size = 12.5f, lineHeight = 17f)
    }
}

private val CardFill = Color(0x0AFFFFFF)

@Composable
private fun HoldFlag(text: String) {
    Box(
        Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(Color(0x4DEF4444))
            .border(width = 1.dp, color = Color(0x80EF4444), shape = RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 1.dp),
    ) {
        LcdText(
            text = text,
            size = 10f,
            weight = FontWeight.Bold,
            color = Color(0xFFFCA5A5),
        )
    }
}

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
                text = parseIso(item.call.dateTime)?.let(timeFmt::format).orEmpty(),
                size = 11f,
                muted = true,
            )
        }
        Text(
            text = callTitle(name, label),
            color = if (replaying) RdioPalette.Accent else RdioPalette.TextMain,
            style = TextStyle(fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium),
        )
        if (transcript.isNotEmpty()) {
            Text(
                text = transcript,
                color = if (replaying) RdioPalette.Accent.copy(alpha = 0.85f) else RdioPalette.TextMuted,
                style = TextStyle(fontSize = 11.5.sp, lineHeight = 15.sp),
            )
        }
    }
}

@Composable
private fun ControlGrid(
    livefeedEnabled: Boolean,
    liveState: RdioButtonState,
    paused: Boolean,
    held: HoldState,
    hasCallContext: Boolean,
    anyAvoided: Boolean,
    autoJump: Boolean,
    autoJumpSuspended: Boolean,
    autoJumpThreshold: Int,
    onLiveFeed: () -> Unit,
    onHoldSys: () -> Unit,
    onHoldTg: () -> Unit,
    onReplay: () -> Unit,
    onSkip: () -> Unit,
    onAvoid: () -> Unit,
    onPause: () -> Unit,
    onSelectTg: () -> Unit,
    onSearch: () -> Unit,
    onClearAvoids: () -> Unit,
    onAutoJump: () -> Unit,
    onAutoJumpThreshold: (Int) -> Unit,
) {
    val row: @Composable (List<@Composable (Modifier) -> Unit>) -> Unit = { buttons ->
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            buttons.forEach { btn -> btn(Modifier.weight(1f)) }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        row(listOf(
            { m -> LiveFeedButton(liveState, livefeedEnabled, onLiveFeed, m) },
            { m ->
                RdioButton(
                    label = "HOLD\nSYS",
                    onClick = onHoldSys,
                    modifier = m,
                    state = if (held is HoldState.System) RdioButtonState.On else RdioButtonState.Off,
                    enabled = hasCallContext || held is HoldState.System,
                    tone = if (held is HoldState.System) RdioClickTone.Deactivate else RdioClickTone.Activate,
                )
            },
            { m ->
                RdioButton(
                    label = "HOLD\nTG",
                    onClick = onHoldTg,
                    modifier = m,
                    state = if (held is HoldState.Talkgroup) RdioButtonState.On else RdioButtonState.Off,
                    enabled = hasCallContext || held is HoldState.Talkgroup,
                    tone = if (held is HoldState.Talkgroup) RdioClickTone.Deactivate else RdioClickTone.Activate,
                )
            },
        ))
        row(listOf(
            { m ->
                RdioButton(
                    label = "REPLAY\nLAST",
                    onClick = onReplay,
                    modifier = m,
                    enabled = hasCallContext && !paused,
                    tone = RdioClickTone.Activate,
                )
            },
            { m ->
                RdioButton(
                    label = "SKIP\nNEXT",
                    onClick = onSkip,
                    modifier = m,
                    tone = RdioClickTone.Activate,
                )
            },
            { m ->
                RdioButton(
                    label = "AVOID",
                    onClick = onAvoid,
                    modifier = m,
                    enabled = hasCallContext,
                    tone = RdioClickTone.Activate,
                )
            },
        ))
        row(listOf(
            { m -> RdioButton(label = "SEARCH\nCALL", onClick = onSearch, modifier = m) },
            { m -> PauseButton(paused, onPause, m) },
            { m -> RdioButton(label = "SELECT\nTG", onClick = onSelectTg, modifier = m) },
        ))
        // Auto-jump toggle + threshold slider. Off = red, suspended-by-hold =
        // yellow, active = green. The slider dims when auto-jump is off.
        val autoJumpState = when {
            !autoJump -> RdioButtonState.Off
            autoJumpSuspended -> RdioButtonState.Partial
            else -> RdioButtonState.On
        }
        var sliderPos by remember(autoJumpThreshold) {
            mutableFloatStateOf(autoJumpThreshold.toFloat())
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RdioButton(
                label = "AUTO\nJUMP",
                onClick = onAutoJump,
                modifier = Modifier.weight(1f),
                state = autoJumpState,
                tone = if (autoJump) RdioClickTone.Deactivate else RdioClickTone.Activate,
            )
            Column(
                modifier = Modifier
                    .weight(2f)
                    .alpha(if (autoJump) 1f else 0.4f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                LcdText(
                    text = "JUMP AT  ${sliderPos.roundToInt()} MIN",
                    size = 11f,
                    muted = true,
                    weight = FontWeight.SemiBold,
                )
                Slider(
                    value = sliderPos,
                    onValueChange = { sliderPos = it },
                    onValueChangeFinished = { onAutoJumpThreshold(sliderPos.roundToInt()) },
                    valueRange = 1f..10f,
                    steps = 8,
                    colors = SliderDefaults.colors(
                        thumbColor = RdioPalette.Accent,
                        activeTrackColor = RdioPalette.Accent,
                    ),
                )
            }
        }
        if (anyAvoided) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                RdioButton(
                    label = "CLEAR\nAVOIDS",
                    onClick = onClearAvoids,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.weight(2f))
            }
        }
    }
}

/** Formats a delay in ms as M:SS (or H:MM:SS past an hour). Empty when <= 0. */
private fun formatDelayMs(ms: Long): String {
    val total = (ms / 1000).toInt()
    if (total <= 0) return ""
    val hours = total / 3600
    val minutes = (total % 3600) / 60
    val seconds = total % 60
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%d:%02d".format(minutes, seconds)
    }
}

private fun parseIso(iso: String): Date? = xyz.forcequit.rdiocast.util.parseIsoInstant(iso)

private fun formatFrequency(f: Double?): String {
    if (f == null || f == 0.0) return "0"
    // server sends Hz; webapp shows the raw number
    return f.toLong().toString()
}
