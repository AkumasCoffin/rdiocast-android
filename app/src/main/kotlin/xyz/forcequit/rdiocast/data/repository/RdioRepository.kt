package xyz.forcequit.rdiocast.data.repository

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import xyz.forcequit.rdiocast.data.client.ConnectionState
import xyz.forcequit.rdiocast.data.client.RdioClient
import xyz.forcequit.rdiocast.data.client.RdioCredentials
import xyz.forcequit.rdiocast.data.prefs.ConnectionProfileDto
import xyz.forcequit.rdiocast.data.prefs.PresetDto
import xyz.forcequit.rdiocast.data.prefs.SettingsStore
import xyz.forcequit.rdiocast.data.protocol.CallDto
import xyz.forcequit.rdiocast.data.protocol.ConfigDto
import xyz.forcequit.rdiocast.data.protocol.PatchUpdate
import xyz.forcequit.rdiocast.data.protocol.SearchOptions
import xyz.forcequit.rdiocast.data.protocol.SearchResults
import xyz.forcequit.rdiocast.data.protocol.ServerVersion
import xyz.forcequit.rdiocast.data.protocol.SystemDto
import xyz.forcequit.rdiocast.data.protocol.SystemMessageDto
import xyz.forcequit.rdiocast.data.protocol.SystemMessagesPayload
import xyz.forcequit.rdiocast.data.protocol.Wire
import java.util.UUID

/**
 * Glues the [RdioClient] to persisted settings and exposes a stable
 * observable surface to the UI and the audio service.
 */
class RdioRepository(
    internal val settings: SettingsStore,
    private val client: RdioClient = RdioClient(),
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    // Above `init`, whose coroutines use them.
    private val selectionMutex = Mutex()
    private val livefeedMutex = Mutex()

    /**
     * The preset to play as soon as the server being connected to says what it
     * has. Set before every connect, to null when nothing should start by itself.
     */
    @Volatile
    var startWith: PresetDto? = null

    val state: StateFlow<ConnectionState> = client.state
    val version: StateFlow<ServerVersion?> = client.version
    val config: StateFlow<ConfigDto?> = client.config
    val listeners: StateFlow<Int> = client.listeners
    val livefeedActive: StateFlow<Boolean> = client.livefeedActive
    val searchResults: StateFlow<SearchResults?> = client.searchResults
    val searching: StateFlow<Boolean> = client.searching

    /** CALs whose flag is null (default) or "p"; the ones that should play. */
    val playbackCalls: Flow<Pair<CallDto, String?>> =
        client.calls.filter { (_, flag) -> flag != FLAG_DOWNLOAD }

    /** CALs whose flag is "d"; downstream should save these to disk. */
    val downloadedCalls: Flow<CallDto> =
        client.calls.filter { (_, flag) -> flag == FLAG_DOWNLOAD }.map { it.first }

    /**
     * Tick flow that emits Unit on every call ingested via the live feed.
     * SearchScreen subscribes (with debounce) so its result list refreshes
     * as new calls land — otherwise it'd freeze at whatever the last
     * explicit search returned until the user changed a filter.
     */
    val liveCallTick: Flow<Unit> = client.calls.map { Unit }

    private val _held = MutableStateFlow<HoldState>(HoldState.None)
    val held: StateFlow<HoldState> = _held.asStateFlow()

    private val _paused = MutableStateFlow(false)
    val paused: StateFlow<Boolean> = _paused.asStateFlow()

    /** Off until the listener turns it on: connecting alone does not start calls. */
    private val _livefeedEnabled = MutableStateFlow(false)
    val livefeedEnabled: StateFlow<Boolean> = _livefeedEnabled.asStateFlow()

    private val _avoided = MutableStateFlow<Set<Pair<Int, Int>>>(emptySet())
    val avoided: StateFlow<Set<Pair<Int, Int>>> = _avoided.asStateFlow()

    /**
     * In-memory cache of (callId → transcript) pairs. Populated by both
     * the inline transcript on CAL frames and the async TRX flow. Keeps the
     * newest [MAX_CACHED_CALLS]: a feed left on for days would otherwise grow
     * it for ever, and the text is cheap to fetch again.
     */
    private val _transcripts = MutableStateFlow<Map<Long, String>>(emptyMap())
    val transcripts: StateFlow<Map<Long, String>> = _transcripts.asStateFlow()

    /** Corrections the server sent for calls that turned out to be patched, by call id. */
    private val _patchUpdates = MutableStateFlow<Map<Long, PatchUpdate>>(emptyMap())
    val patchUpdates: StateFlow<Map<Long, PatchUpdate>> = _patchUpdates.asStateFlow()

    /** [call] with the talkgroups it is now known to have been received on. */
    fun corrected(call: CallDto): CallDto {
        val update = _patchUpdates.value[call.id] ?: return call
        return call.copy(talkgroup = update.talkgroup, patches = update.patches)
    }

    /**
     * Fields server-side plugins attached to calls, keyed by call id.
     *
     * Cached the same way transcripts are: volatile, process-lifetime, cheap to
     * re-fetch. Kept separate from [transcripts] because a plugin may contribute
     * several fields and none of them are necessarily text.
     */
    private val _pluginCallFields =
        MutableStateFlow<Map<Long, Map<String, JsonElement>>>(emptyMap())
    val pluginCallFields: StateFlow<Map<Long, Map<String, JsonElement>>> =
        _pluginCallFields.asStateFlow()

    /**
     * What the server's System Messages plugin is showing right now, in the
     * order it should be shown. Empty on a server without the plugin, which
     * never sends the frame.
     */
    private val _systemMessages = MutableStateFlow<List<SystemMessageDto>>(emptyList())

    /** Whether a SYM frame has arrived since the list was last asked for. */
    @Volatile
    private var systemMessagesAnswered = false
    private var systemMessagesWait: Job? = null
    val systemMessages: StateFlow<List<SystemMessageDto>> = _systemMessages.asStateFlow()

    /** Websocket commands contributed by plugins, passed straight through. */
    val pluginMessages: SharedFlow<Pair<String, JsonElement?>> = client.pluginMessages

    /** Sends a plugin-defined command over the existing connection. */
    fun sendPluginMessage(command: String, payload: JsonElement? = null) {
        client.sendPluginMessage(command, payload)
    }

    init {
        // Always send a COMPLETE livefeed matrix: every talkgroup in the
        // server's config, with any missing saved entries defaulting to true.
        // Relying on `settings.selection` alone was fragile — if the selection
        // map was partial (stale state, first-load races, config additions),
        // the map sent to the server would drop every missing TG and the
        // server's matrix would end up mostly false.
        combine(config.filterNotNull(), settings.selection) { cfg, sel ->
            buildFullLivefeedMap(cfg, sel)
        }.onEach { fullMap ->
            livefeedMutex.withLock {
                if (_livefeedEnabled.value && fullMap.isNotEmpty()) {
                    client.setLivefeedMap(fullMap)
                }
            }
        }.launchIn(scope)

        // On first config (no saved selection yet), persist all-on so the
        // SelectorScreen shows every TG as enabled.
        config.filterNotNull().onEach { cfg ->
            selectionMutex.withLock {
                if (!settings.selectionInitialized.first()) {
                    val own = startWith?.onIn(cfg.systems).orEmpty()
                    if (own.isNotEmpty()) {
                        settings.setSelection(onlyOn(cfg.systems, own))
                    } else {
                        // Nothing here to start with, so leave the feed for the listener to turn on.
                        startWith = null
                        settings.setSelection(
                            cfg.systems.associate { sys -> sys.id to sys.talkgroups.associate { tg -> tg.id to true } },
                        )
                    }
                }
            }
            if (startWith != null) {
                startWith = null
                setLivefeedEnabled(true)
            }
        }.launchIn(scope)

        // The System Messages plugin pushes its list whenever it changes, and
        // each frame is the whole list, so the newest one simply replaces what
        // was held.
        client.pluginMessages.onEach { (command, payload) ->
            if (command != CMD_SYSTEM_MESSAGES || payload == null) return@onEach
            runCatching {
                Wire.json.decodeFromJsonElement(SystemMessagesPayload.serializer(), payload)
            }.onSuccess { decoded ->
                systemMessagesAnswered = true
                _systemMessages.value = decoded.messages.filter { it.id > 0 && it.title.isNotBlank() }
            }
        }.launchIn(scope)

        // A push only reaches whoever was connected when it was sent, so ask
        // for the list each time a connection is established.
        //
        // The list is kept while the connection is merely being re-made: a
        // dropped socket passes through Error, Connecting and Authenticating
        // on its way back, and emptying the list for that second would blank
        // the strip and close the card under someone reading it. It is dropped
        // when the session is really over, and when a reconnect is not
        // answered — the plugin was switched off, or the server now has none —
        // because nothing else would ever replace it.
        state.onEach { current ->
            when (current) {
                is ConnectionState.Connected -> {
                    // One wait at a time: the wait from a connection that
                    // has since dropped would otherwise run out during this
                    // one and empty a list that is about to be answered.
                    systemMessagesWait?.cancel()
                    systemMessagesAnswered = false
                    client.sendPluginMessage(CMD_SYSTEM_MESSAGES)
                    systemMessagesWait = scope.launch {
                        delay(SYSTEM_MESSAGES_ANSWER_MS)
                        if (!systemMessagesAnswered && state.value is ConnectionState.Connected) {
                            _systemMessages.value = emptyList()
                        }
                    }
                }
                ConnectionState.Disconnected,
                ConnectionState.AuthFailed,
                ConnectionState.Expired,
                ConnectionState.TooMany,
                ConnectionState.InvalidUrl -> _systemMessages.value = emptyList()
                else -> Unit
            }
        }.launchIn(scope)

        // A different server is a different set of messages, however the
        // switch was made.
        settings.serverUrl.distinctUntilChanged().onEach {
            _systemMessages.value = emptyList()
        }.launchIn(scope)

        // Collect every TRX (request reply or push) into the transcript
        // cache. Empty strings are kept as-is — they signal "server has
        // no transcript" so the UI can stop retrying.
        client.transcripts.onEach { (id, text) ->
            _transcripts.update { current ->
                if (current[id] == text) current else current.withNewest(id, text)
            }
        }.launchIn(scope)

        client.patchUpdates.onEach { update ->
            _patchUpdates.update { it.withNewest(update.id, update) }
        }.launchIn(scope)

        // Whenever a CAL arrives carrying an inline transcript, merge it
        // into the same cache so screens have a single source of truth
        // regardless of which path the text came in on.
        client.calls.onEach { (call, _) ->
            val inline = call.transcript?.takeIf { it.isNotBlank() }
            if (inline != null) {
                _transcripts.update { current ->
                    if (current[call.id] == inline) current else current.withNewest(call.id, inline)
                }
            }

            // Same treatment for anything a plugin attached to the call, so a
            // plugin-backed screen has a single source of truth the way the
            // transcript cache already does.
            if (call.extras.isNotEmpty()) {
                _pluginCallFields.update { current ->
                    if (current[call.id] == call.extras) current else current.withNewest(call.id, call.extras)
                }
            }
        }.launchIn(scope)
    }

    /**
     * Ask the server for the transcript of [callId]. Result arrives
     * asynchronously through [transcripts]. Re-requesting an id that's
     * already cached is harmless — the server replies, the value
     * goes through the same merge path, and the StateFlow only emits
     * if the text actually changed.
     */
    fun requestTranscript(callId: Long) {
        if (callId <= 0) return
        client.requestTranscript(callId)
    }

    /**
     * Wipe the in-memory transcript cache. Called on profile switch so
     * a row from profile-B with a coincidentally-matching call id can't
     * surface profile-A's transcript text.
     */
    fun clearTranscripts() {
        _transcripts.value = emptyMap()
        _patchUpdates.value = emptyMap()
        // Plugin fields are scoped to the same server as the transcripts they
        // sit beside, so a profile switch has to drop both.
        _pluginCallFields.value = emptyMap()
    }

    /**
     * Drop any cached search payload held by the client. Used during the
     * profile-switch reset so the Search screen doesn't momentarily render
     * profile-A's results against profile-B's config.
     */
    fun clearSearchResults() = client.clearSearchResults()

    private fun buildFullLivefeedMap(
        cfg: ConfigDto,
        selection: Map<Int, Map<Int, Boolean>>,
    ): Map<Int, Map<Int, Boolean>> = cfg.systems.associate { sys ->
        val innerSel = selection[sys.id].orEmpty()
        sys.id to sys.talkgroups.associate { tg ->
            tg.id to (innerSel[tg.id] ?: true)
        }
    }

    suspend fun connectWithSavedCredentials(): Boolean {
        // Prefer the last-used profile; fall back to the legacy serverUrl/accessCode
        // keys so users upgrading from the pre-profile build keep working.
        val lastId = settings.lastProfileId.first()
        val profiles = settings.currentProfiles()
        val profile = lastId?.let { id -> profiles.firstOrNull { it.id == id } }
            ?: profiles.firstOrNull()
        if (profile != null) {
            connectProfile(profile)
            return true
        }
        val url = settings.serverUrl.first()
        if (url.isBlank()) return false
        val code = settings.accessCode.first()
        client.connect(RdioCredentials(url, code.ifBlank { null }))
        return true
    }

    suspend fun connect(url: String, accessCode: String) {
        settings.setServer(url.trim(), accessCode.trim())
        client.connect(RdioCredentials(url.trim(), accessCode.trim().ifBlank { null }))
    }

    suspend fun connectProfile(profile: ConnectionProfileDto) {
        settings.setActiveProfile(
            url = profile.serverUrl.trim(),
            accessCode = profile.accessCode.trim(),
            profileId = profile.id,
        )
        client.connect(
            RdioCredentials(
                profile.serverUrl.trim(),
                profile.accessCode.trim().ifBlank { null },
            )
        )
    }

    suspend fun saveProfile(profile: ConnectionProfileDto) {
        val existing = settings.currentProfiles().toMutableList()
        val idx = existing.indexOfFirst { it.id == profile.id }
        if (idx >= 0) existing[idx] = profile else existing.add(profile)
        settings.saveProfiles(existing)
    }

    suspend fun deleteProfile(id: String) {
        val existing = settings.currentProfiles()
        settings.saveProfiles(existing.filterNot { it.id == id })
        if (settings.lastProfileId.first() == id) settings.setLastProfileId(null)
    }

    fun newProfileId(): String = UUID.randomUUID().toString()

    fun disconnect() {
        startWith = null
        client.disconnect()
    }

    fun holdWakeLocks() = client.holdWakeLocks()

    // All selection edits funnel through here so back-to-back toggles on the
    // ViewModel can't race each other and lose an intermediate write.
    suspend fun setSelection(map: Map<Int, Map<Int, Boolean>>) {
        selectionMutex.withLock { settings.setSelection(map) }
    }

    /**
     * Atomic read-modify-write of the current selection. Callers pass a
     * transform that receives the latest persisted state; the returned map
     * is written back. Avoids the stale-StateFlow races that happened when
     * the ViewModel read `selection.value` and persisted without locking.
     */
    suspend fun updateSelection(
        transform: (Map<Int, Map<Int, Boolean>>) -> Map<Int, Map<Int, Boolean>>,
    ) {
        selectionMutex.withLock {
            val current = settings.selection.first()
            settings.setSelection(transform(current))
        }
    }

    fun holdTalkgroup(system: Int, talkgroup: Int) {
        _held.value = HoldState.Talkgroup(system, talkgroup)
    }

    fun holdSystem(system: Int) {
        _held.value = HoldState.System(system)
    }

    fun releaseHold() {
        _held.value = HoldState.None
    }

    fun setPaused(value: Boolean) {
        _paused.value = value
    }

    /**
     * Puts the livefeed back to off for a newly chosen server. Automatic
     * reconnects do not call this, so a dropped connection comes back with
     * the livefeed as the listener left it.
     */
    fun resetLivefeed() {
        _livefeedEnabled.value = false
    }

    /** Toggles the livefeed subscription without closing the WebSocket. */
    fun setLivefeedEnabled(enabled: Boolean) {
        _livefeedEnabled.value = enabled
        // Sends whatever the switch says by the time it gets here, so two quick
        // presses can't reach the server in the wrong order.
        scope.launch { livefeedMutex.withLock {
            if (_livefeedEnabled.value) {
                val cfg = config.value
                val sel = settings.selection.first()
                if (cfg != null) {
                    val fullMap = buildFullLivefeedMap(cfg, sel)
                    if (fullMap.isNotEmpty()) client.setLivefeedMap(fullMap)
                }
            } else {
                // Send `[LFM]` with no payload so the server
                // clears its matrix and the connection stays open.
                client.clearLivefeed()
            }
        } }
    }

    fun avoid(system: Int, talkgroup: Int) {
        _avoided.value = _avoided.value + (system to talkgroup)
    }

    fun unavoid(system: Int, talkgroup: Int) {
        _avoided.value = _avoided.value - (system to talkgroup)
    }

    fun clearAvoids() {
        _avoided.value = emptySet()
    }

    /**
     * Whether any talkgroup this call was received on, its own or one it was
     * patched to, is enabled and not avoided. A talkgroup with no saved entry
     * counts as enabled, as in [buildFullLivefeedMap].
     */
    suspend fun isWanted(call: CallDto): Boolean = isWanted(call, settings.selection.first())

    /** The same with these picks in place of the saved ones. */
    fun isWanted(call: CallDto, selection: Map<Int, Map<Int, Boolean>>): Boolean {
        val avoided = _avoided.value
        return (call.patches + call.talkgroup).any { tg ->
            selection.isOn(call.system, tg) && (call.system to tg) !in avoided
        }
    }

    fun requestCall(id: Long, flag: String? = null) {
        client.requestCall(id, flag)
    }

    fun searchCalls(opts: SearchOptions) {
        client.search(opts)
    }

    suspend fun savePreset(preset: PresetDto) {
        val existing = settings.currentPresets().toMutableList()
        val idx = existing.indexOfFirst { it.id == preset.id }
        if (idx >= 0) existing[idx] = preset else existing.add(preset)
        settings.savePresets(existing)
    }

    suspend fun deletePreset(id: String) {
        val existing = settings.currentPresets()
        settings.savePresets(existing.filterNot { it.id == id })
        val profiles = settings.currentProfiles()
        if (profiles.any { it.pinnedPreset == id }) {
            settings.saveProfiles(profiles.map { if (it.pinnedPreset == id) it.copy(pinnedPreset = null) else it })
        }
    }

    /** Puts [preset] on a connection's card in place of any other there. Null takes it off. */
    suspend fun pinPreset(profileId: String, preset: String?) {
        settings.saveProfiles(
            settings.currentProfiles().map { if (it.id == profileId) it.copy(pinnedPreset = preset) else it },
        )
    }

    /** Plays [preset] and nothing else on the server already connected to. */
    suspend fun playOnly(preset: PresetDto) {
        val systems = config.value?.systems ?: return
        val own = preset.onIn(systems)
        if (own.isEmpty()) return
        setSelection(onlyOn(systems, own))
        setLivefeedEnabled(true)
    }

    private fun onlyOn(systems: List<SystemDto>, on: Set<TalkgroupKey>): Map<Int, Map<Int, Boolean>> =
        systems.associate { sys -> sys.id to sys.talkgroups.associate { tg -> tg.id to ((sys.id to tg.id) in on) } }

    /** Switches to [preset], or turns it on or off when it is an extra. */
    suspend fun tapPreset(preset: PresetDto) {
        val systems = config.value?.systems ?: return
        val presets = settings.currentPresets()
        updateSelection { current ->
            onlyOn(systems, afterTap(preset, presets, systems, current.onIn(systems)))
        }
    }

    fun newPresetId(): String = UUID.randomUUID().toString()

    fun shutdown() {
        client.shutdown()
    }

    companion object {
        const val FLAG_PLAY = "p"
        const val FLAG_DOWNLOAD = "d"

        private const val MAX_CACHED_CALLS = 2_000

        /** Adds an entry, dropping the oldest once there are too many. */
        private fun <V> Map<Long, V>.withNewest(id: Long, value: V): Map<Long, V> {
            val next = LinkedHashMap(this)
            next[id] = value
            val oldest = next.keys.iterator()
            while (next.size > MAX_CACHED_CALLS) {
                oldest.next()
                oldest.remove()
            }
            return next
        }

        /** The System Messages plugin's websocket command. */
        const val CMD_SYSTEM_MESSAGES = "SYM"

        /** How long a server is given to answer before it is taken to have no messages. */
        const val SYSTEM_MESSAGES_ANSWER_MS = 5_000L
    }
}

sealed interface HoldState {
    data object None : HoldState
    data class System(val id: Int) : HoldState
    data class Talkgroup(val system: Int, val id: Int) : HoldState

    fun allows(call: CallDto): Boolean = when (this) {
        None -> true
        is System -> call.system == id
        is Talkgroup -> call.system == system && (call.talkgroup == id || id in call.patches)
    }
}
