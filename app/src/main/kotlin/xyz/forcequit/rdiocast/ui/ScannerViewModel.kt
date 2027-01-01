package xyz.forcequit.rdiocast.ui

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import xyz.forcequit.rdiocast.RdioApplication
import xyz.forcequit.rdiocast.data.client.ConnectionState
import xyz.forcequit.rdiocast.data.prefs.ConnectionProfileDto
import xyz.forcequit.rdiocast.data.prefs.PresetDto
import xyz.forcequit.rdiocast.data.protocol.PatchUpdate
import xyz.forcequit.rdiocast.data.protocol.ConfigDto
import xyz.forcequit.rdiocast.data.protocol.SearchOptions
import xyz.forcequit.rdiocast.data.protocol.SearchResults
import xyz.forcequit.rdiocast.data.protocol.SystemMessageDto
import xyz.forcequit.rdiocast.data.repository.DownloadEvent
import xyz.forcequit.rdiocast.data.repository.HoldState
import xyz.forcequit.rdiocast.data.repository.onIn
import xyz.forcequit.rdiocast.data.repository.presetsInUse
import xyz.forcequit.rdiocast.ui.screens.PresetEdit

class ScannerViewModel(app: Application) : AndroidViewModel(app) {
    private val rdioApp = app as RdioApplication
    private val repo get() = rdioApp.repository
    private val player get() = rdioApp.audio
    private val downloader get() = rdioApp.downloader

    val state: StateFlow<ConnectionState> = repo.state
    val config: StateFlow<ConfigDto?> = repo.config
    val listeners = repo.listeners
    val livefeedActive = repo.livefeedActive
    val livefeedEnabled: StateFlow<Boolean> = repo.livefeedEnabled
    val held: StateFlow<HoldState> = repo.held
    val paused: StateFlow<Boolean> = repo.paused
    val avoided: StateFlow<Set<Pair<Int, Int>>> = repo.avoided

    val queue = player.queue
    val playing = player.playing
    val isPlaying = player.isPlaying
    val history = player.history

    /** How far behind live (ms): queued calls + remaining of the current call. */
    val delayMs: StateFlow<Long> = player.delayMs
    /** Delay shed by the latest auto-jump(s), for the LCD "-m:ss" flash. */
    val jumpFlashMs: StateFlow<Long> = player.jumpFlashMs

    val autoJump: StateFlow<Boolean> =
        rdioApp.settings.autoJump.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val autoJumpThreshold: StateFlow<Int> =
        rdioApp.settings.autoJumpThreshold.stateIn(viewModelScope, SharingStarted.Eagerly, 5)

    val searchResults: StateFlow<SearchResults?> = repo.searchResults
    val searching: StateFlow<Boolean> = repo.searching
    val downloads: SharedFlow<DownloadEvent> = downloader.events

    /**
     * Live (callId → transcript) map populated from both inline CAL fields
     * and async TRX pushes/replies. Screens look up by id so the same
     * piece of state hydrates the LCD, history rows, and search rows.
     */
    val transcripts: StateFlow<Map<Long, String>> = repo.transcripts

    /** Calls the server later found to be patched, by call id. */
    val patchUpdates: StateFlow<Map<Long, PatchUpdate>> = repo.patchUpdates

    /** What the server's System Messages plugin is showing, in display order. */
    val systemMessages: StateFlow<List<SystemMessageDto>> = repo.systemMessages

    /**
     * The messages this listener has closed on the server now connected to,
     * as [SystemMessageDto.token]s. Stored per server, because message ids are
     * only unique within one.
     */
    val closedSystemMessages: StateFlow<Set<String>> =
        combine(rdioApp.settings.closedSystemMessages, rdioApp.settings.serverUrl) { closed, url ->
            val prefix = "$url|"
            closed.filter { it.startsWith(prefix) }.map { it.removePrefix(prefix) }.toSet()
        }.stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    fun closeSystemMessage(message: SystemMessageDto) = setSystemMessageClosed(message, true)

    fun reopenSystemMessage(message: SystemMessageDto) = setSystemMessageClosed(message, false)

    private fun setSystemMessageClosed(message: SystemMessageDto, closed: Boolean) {
        viewModelScope.launch {
            // The saved address of the server in use — the same value the set
            // above is filtered by — not the text in the Connect form.
            val url = rdioApp.settings.serverUrl.first()
            rdioApp.settings.setSystemMessageClosed("$url|${message.token}", closed)
        }
    }

    /** Ask the server for a transcript by call id (no-op if id <= 0). */
    fun requestTranscript(id: Long) = repo.requestTranscript(id)

    /**
     * Fields server-side plugins attached to calls, keyed by call id, in the
     * same shape as [transcripts] so screens look them up the same way.
     *
     * A server's plugins are not known when this app is built, so nothing here
     * consumes these yet — they are surfaced so a plugin-backed feature can be
     * added without another protocol change.
     */
    val pluginCallFields: StateFlow<Map<Long, Map<String, JsonElement>>> = repo.pluginCallFields

    /** Websocket commands contributed by plugins. */
    val pluginMessages = repo.pluginMessages

    /** Sends a plugin-defined command over the existing connection. */
    fun sendPluginMessage(command: String, payload: JsonElement? = null) =
        repo.sendPluginMessage(command, payload)

    /**
     * Tick stream the Search screen subscribes to so its result list
     * refreshes on every incoming live call. The screen debounces it
     * before re-issuing the search request, so a burst of CALs costs
     * one extra LCL roundtrip, not one per call.
     */
    val liveCallTick = repo.liveCallTick

    val selection: StateFlow<Map<Int, Map<Int, Boolean>>> =
        rdioApp.settings.selection.stateIn(
            viewModelScope, SharingStarted.Eagerly, emptyMap()
        )

    val presets: StateFlow<List<PresetDto>> =
        rdioApp.settings.presets.stateIn(
            viewModelScope, SharingStarted.Eagerly, emptyList()
        )

    /** Ids of the presets that match what is on now. */
    val presetsInUse: StateFlow<Set<String>> =
        combine(config, selection, presets) { cfg, selected, all ->
            val systems = cfg?.systems.orEmpty()
            presetsInUse(all, systems, selected.onIn(systems))
        }.stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    /** The presets to show on the live feed. Ones made on another server have nothing to play here. */
    val feedPresets: StateFlow<List<PresetDto>> =
        combine(config, presets) { cfg, all ->
            val systems = cfg?.systems.orEmpty()
            all.filter { it.onFeed && it.onIn(systems).isNotEmpty() }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val presetIcons: StateFlow<Boolean> =
        rdioApp.settings.presetIcons.stateIn(viewModelScope, SharingStarted.Eagerly, true)
    val presetNames: StateFlow<Boolean> =
        rdioApp.settings.presetNames.stateIn(viewModelScope, SharingStarted.Eagerly, true)

    val profiles: StateFlow<List<ConnectionProfileDto>> =
        rdioApp.settings.profiles.stateIn(
            viewModelScope, SharingStarted.Eagerly, emptyList()
        )

    val lastProfileId: StateFlow<String?> =
        rdioApp.settings.lastProfileId.stateIn(
            viewModelScope, SharingStarted.Eagerly, null
        )

    /** Id of the preset pinned to the card of the connection in use. */
    val pinnedPreset: StateFlow<String?> =
        combine(profiles, lastProfileId) { all, id -> all.firstOrNull { it.id == id }?.pinnedPreset }
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _serverUrl = MutableStateFlow("")
    val serverUrl: StateFlow<String> = _serverUrl.asStateFlow()
    private val _accessCode = MutableStateFlow("")
    val accessCode: StateFlow<String> = _accessCode.asStateFlow()

    /**
     * Flips to true the first time this VM observes a [ConnectionState.Connected]
     * value, and never resets except on an explicit [disconnect]. Drives the
     * resume-time auto-retry: cold starts (flag still false) keep showing
     * the Connect picker, but a warm return where the socket died in the
     * background (flag true, state Disconnected/Error) re-fires the saved-
     * credentials connect so the user doesn't have to re-tap their profile.
     */
    private var hadLiveSession = false

    /**
     * Whether the next [ConnectionState.Connected] should open the live feed.
     * Set when the listener picks a server, or when a dropped connection
     * takes them off the feed. Otherwise a reconnect in the background would
     * pull them off the connection screen they went back to.
     */
    var openFeedOnConnect = false

    init {
        viewModelScope.launch {
            _serverUrl.value = rdioApp.settings.serverUrl.first()
            _accessCode.value = rdioApp.settings.accessCode.first()
        }
        state.onEach { s ->
            if (s == ConnectionState.Connected) hadLiveSession = true
        }.launchIn(viewModelScope)
    }

    fun onServerUrl(value: String) { _serverUrl.value = value }
    fun onAccessCode(value: String) { _accessCode.value = value }

    fun connect() {
        val url = _serverUrl.value
        val code = _accessCode.value
        viewModelScope.launch { repo.connect(url, code) }
    }

    fun tryReconnect() {
        viewModelScope.launch { repo.connectWithSavedCredentials() }
    }

    /**
     * Called from the activity's ON_RESUME. Re-triggers a connect when we
     * had a working session earlier in this process but the socket has
     * since dropped — covers two real-world cases:
     *   1) Doze froze the [RdioClient.scheduleReconnect] backoff so the
     *      retry timer never fired, and we'd otherwise sit on [Error]
     *      forever until the user taps a profile manually.
     *   2) The Activity briefly went away (e.g. screen-off) without the
     *      process being killed; state oscillated to Error mid-cycle.
     * Cold starts (hadLiveSession == false) still land on the picker —
     * intentional UX for multi-profile setups.
     */
    fun onActivityResumed() {
        if (!hadLiveSession) return
        val current = state.value
        val needsRetry = current is ConnectionState.Error ||
            current == ConnectionState.Disconnected
        if (!needsRetry) return
        viewModelScope.launch { repo.connectWithSavedCredentials() }
    }

    fun disconnect() {
        // Explicit user-initiated disconnect — clear the resume-time auto-
        // retry intent so we don't immediately reconnect against the user's
        // wishes when the activity next resumes.
        hadLiveSession = false
        openFeedOnConnect = false
        repo.disconnect()
        player.stopAndClear()
    }

    /** Plays a connection's pinned preset, connecting first if need be. */
    fun playPinned(profile: ConnectionProfileDto, preset: PresetDto) {
        if (profile.id != lastProfileId.value || state.value != ConnectionState.Connected) {
            connectProfile(profile, startWith = preset)
            return
        }
        // Either of these could leave the preset silent.
        repo.releaseHold()
        repo.setPaused(false)
        viewModelScope.launch { repo.playOnly(preset) }
    }

    /** With [startWith], the feed starts by itself once connected, playing only that preset. */
    fun connectProfile(profile: ConnectionProfileDto, startWith: PresetDto? = null) {
        Log.d(TAG, "connectProfile: id=${profile.id}, name='${profile.name}', currentState=${state.value}")
        openFeedOnConnect = true
        viewModelScope.launch {
            // Tear down all per-session state from the previous profile before
            // opening the new socket. The system / talkgroup IDs that hold,
            // pause, and avoid track only make sense for the server they
            // came from — carrying them across a profile switch leaves the
            // UI in an inconsistent state and the audio player still trying
            // to decode the previous server's call.
            player.stopAndClear()
            player.clearHistory()
            repo.releaseHold()
            repo.setPaused(false)
            repo.clearAvoids()
            repo.resetLivefeed()
            // Drop cached transcripts so a row from the new server can't
            // accidentally pick up the old server's text under a colliding
            // call id.
            repo.clearTranscripts()
            // Same reasoning for the cached search payload — without this,
            // opening Search after a profile switch briefly renders the
            // previous server's rows resolved against the new server's
            // config, and LazyColumn key collisions corrupt the layout.
            repo.clearSearchResults()
            // Wipe the saved talkgroup selection + init flag so the new
            // profile's first CFG re-seeds every talkgroup to ON. Without
            // this, on/off toggles from the previous server would leak
            // into the new catalog by id.
            rdioApp.settings.resetSelection()
            repo.startWith = startWith
            Log.d(TAG, "connectProfile: state cleared, handing off to repo.connectProfile")
            repo.connectProfile(profile)
            Log.d(TAG, "connectProfile: repo.connectProfile returned, state=${state.value}")
        }
    }

    companion object {
        private const val TAG = "ScannerVM"
    }

    fun saveProfile(
        name: String,
        url: String,
        accessCode: String,
        editing: ConnectionProfileDto? = null,
    ) {
        if (name.isBlank() || url.isBlank()) return
        val profile = ConnectionProfileDto(
            id = editing?.id ?: repo.newProfileId(),
            name = name.trim(),
            serverUrl = url.trim(),
            accessCode = accessCode.trim(),
            createdAt = editing?.createdAt ?: System.currentTimeMillis(),
            pinnedPreset = editing?.pinnedPreset,
        )
        viewModelScope.launch { repo.saveProfile(profile) }
    }

    fun deleteProfile(id: String) {
        // Without its row there would be no way left to end the session.
        if (id == lastProfileId.value) disconnect()
        viewModelScope.launch { repo.deleteProfile(id) }
    }

    fun toggleTalkgroup(system: Int, talkgroup: Int, active: Boolean) {
        viewModelScope.launch {
            repo.updateSelection { current ->
                val next = current.toMutableMap()
                val inner = next[system]?.toMutableMap() ?: mutableMapOf()
                inner[talkgroup] = active
                next[system] = inner
                next
            }
        }
    }

    /**
     * Flips every talkgroup of a selector section at once.
     *
     * A section may hold only some of a system's talkgroups, so the others in
     * that system are left as they are. Everything goes through a single
     * updateSelection, so the section is one persisted write and one livefeed
     * frame instead of one per talkgroup.
     */
    fun setTalkgroups(pairs: List<Pair<Int, Int>>, active: Boolean) {
        if (pairs.isEmpty()) return
        viewModelScope.launch {
            repo.updateSelection { current ->
                val next = current.toMutableMap()
                pairs.groupBy({ it.first }, { it.second }).forEach { (system, talkgroupIds) ->
                    val inner = next[system]?.toMutableMap() ?: mutableMapOf()
                    talkgroupIds.forEach { inner[it] = active }
                    next[system] = inner
                }
                next
            }
        }
    }

    fun setAll(active: Boolean) {
        val cfg = config.value ?: return
        viewModelScope.launch {
            repo.setSelection(
                cfg.systems.associate { sys ->
                    sys.id to sys.talkgroups.associate { tg -> tg.id to active }
                }
            )
        }
    }

    // ----- scanner buttons -----

    fun toggleLivefeed() {
        val next = !livefeedEnabled.value
        repo.setLivefeedEnabled(next)
        if (!next) {
            // Stopping the livefeed clears the queue and halts audio.
            player.stopAndClear()
            repo.setPaused(false)
        }
    }

    fun holdTalkgroup() {
        if (held.value is HoldState.Talkgroup) {
            repo.releaseHold()
            return
        }
        val cur = playing.value ?: history.value.firstOrNull() ?: return
        repo.holdTalkgroup(cur.call.system, cur.call.talkgroup)
    }

    fun holdSystem() {
        if (held.value is HoldState.System) {
            repo.releaseHold()
            return
        }
        val cur = playing.value ?: history.value.firstOrNull() ?: return
        repo.holdSystem(cur.call.system)
    }

    fun releaseHold() = repo.releaseHold()

    fun togglePause() {
        repo.setPaused(!paused.value)
    }

    fun skip() = player.skip()

    fun toggleAutoJump() {
        viewModelScope.launch { rdioApp.settings.setAutoJump(!autoJump.value) }
    }

    fun setAutoJumpThreshold(minutes: Int) {
        viewModelScope.launch { rdioApp.settings.setAutoJumpThreshold(minutes) }
    }

    /** Plays the current call again, or the last one heard when idle. */
    fun replayLast() {
        val target = playing.value ?: history.value.firstOrNull() ?: return
        player.replay(target)
        // The listener asked to hear it, so PAUSE goes off as well.
        repo.setPaused(false)
    }

    /** AVOID the current (or most-recent) talkgroup and skip whatever's playing. */
    fun avoidCurrent() {
        val cur = playing.value ?: history.value.firstOrNull() ?: return
        repo.avoid(cur.call.system, cur.call.talkgroup)
        val avoided = repo.avoided.value
        player.dropWaiting { call ->
            (call.patches + call.talkgroup).any { (call.system to it) !in avoided }
        }
        if (playing.value != null) player.skip()
    }

    fun unavoid(system: Int, talkgroup: Int) {
        repo.unavoid(system, talkgroup)
    }

    fun clearAvoids() = repo.clearAvoids()

    fun stopAudio() = player.stopAndClear()

    // ----- presets -----

    fun savePreset(edit: PresetEdit, editing: PresetDto? = null) {
        val preset = PresetDto(
            id = editing?.id ?: repo.newPresetId(),
            name = edit.name,
            talkgroups = edit.talkgroups,
            createdAt = editing?.createdAt ?: System.currentTimeMillis(),
            icon = edit.icon,
            extra = edit.extra,
            onFeed = edit.onFeed,
        )
        val profile = lastProfileId.value
        val wasPinned = pinnedPreset.value == preset.id
        viewModelScope.launch {
            repo.savePreset(preset)
            if (profile != null && edit.pinned != wasPinned) {
                repo.pinPreset(profile, if (edit.pinned) preset.id else null)
            }
        }
    }

    fun deletePreset(id: String) {
        viewModelScope.launch { repo.deletePreset(id) }
    }

    fun tapPreset(preset: PresetDto) {
        viewModelScope.launch { repo.tapPreset(preset) }
    }

    fun setPresetLook(icons: Boolean, names: Boolean) {
        viewModelScope.launch { rdioApp.settings.setPresetLook(icons, names) }
    }

    // ----- search -----

    fun runSearch(opts: SearchOptions) {
        repo.searchCalls(opts)
    }

    fun playSearchResult(id: Long) {
        repo.requestCall(id, flag = "p")
    }

    fun downloadSearchResult(id: Long) {
        repo.requestCall(id, flag = "d")
    }
}
