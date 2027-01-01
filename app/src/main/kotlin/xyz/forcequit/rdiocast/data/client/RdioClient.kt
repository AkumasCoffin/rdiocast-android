package xyz.forcequit.rdiocast.data.client

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.JsonElement
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import android.util.Log
import xyz.forcequit.rdiocast.data.protocol.PatchUpdate
import xyz.forcequit.rdiocast.data.protocol.CallDto
import xyz.forcequit.rdiocast.data.protocol.ConfigDto
import xyz.forcequit.rdiocast.data.protocol.Incoming
import xyz.forcequit.rdiocast.data.protocol.LivefeedMap
import xyz.forcequit.rdiocast.data.protocol.SearchOptions
import xyz.forcequit.rdiocast.data.protocol.SearchResults
import xyz.forcequit.rdiocast.data.protocol.ServerVersion
import xyz.forcequit.rdiocast.data.protocol.Wire
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

sealed interface ConnectionState {
    data object Disconnected : ConnectionState
    data object Connecting : ConnectionState
    data object Authenticating : ConnectionState
    data object Connected : ConnectionState
    data object AuthFailed : ConnectionState
    data object Expired : ConnectionState
    data object TooMany : ConnectionState
    data object InvalidUrl : ConnectionState
    data class Error(val message: String) : ConnectionState
}

data class RdioCredentials(val baseUrl: String, val accessCode: String? = null)

/**
 * WebSocket client that speaks rdio-scanner's array-framed JSON protocol.
 *
 * Upgrade endpoint is the root path. HTTP(S) URLs are rewritten to ws/wss.
 */
class RdioClient(
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val networkMonitor: NetworkMonitor? = null,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _state = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    val state: StateFlow<ConnectionState> = _state.asStateFlow()

    private val _version = MutableStateFlow<ServerVersion?>(null)
    val version: StateFlow<ServerVersion?> = _version.asStateFlow()

    private val _config = MutableStateFlow<ConfigDto?>(null)
    val config: StateFlow<ConfigDto?> = _config.asStateFlow()

    private val _listeners = MutableStateFlow(0)
    val listeners: StateFlow<Int> = _listeners.asStateFlow()

    private val _livefeedActive = MutableStateFlow(false)
    val livefeedActive: StateFlow<Boolean> = _livefeedActive.asStateFlow()

    private val _calls = MutableSharedFlow<Pair<CallDto, String?>>(
        replay = 0, extraBufferCapacity = 32,
    )
    val calls: SharedFlow<Pair<CallDto, String?>> = _calls.asSharedFlow()

    private val _searchResults = MutableStateFlow<SearchResults?>(null)
    val searchResults: StateFlow<SearchResults?> = _searchResults.asStateFlow()

    private val _searching = MutableStateFlow(false)
    val searching: StateFlow<Boolean> = _searching.asStateFlow()

    private val _transcripts = MutableSharedFlow<Pair<Long, String>>(
        replay = 0, extraBufferCapacity = 64,
    )
    /**
     * Stream of (callId, transcriptText) tuples sourced from server TRX
     * frames — both direct replies to [requestTranscript] and unsolicited
     * pushes when a backend Whisper run finishes.
     */
    val transcripts: SharedFlow<Pair<Long, String>> = _transcripts.asSharedFlow()

    private val _patchUpdates = MutableSharedFlow<PatchUpdate>(
        replay = 0, extraBufferCapacity = 64,
    )
    val patchUpdates: SharedFlow<PatchUpdate> = _patchUpdates.asSharedFlow()

    private val _pluginMessages = MutableSharedFlow<Pair<String, JsonElement?>>(
        replay = 0, extraBufferCapacity = 64,
    )

    /**
     * Stream of (command, payload) pairs for websocket commands contributed by
     * server-side plugins.
     *
     * A server's command set is no longer fixed at this app's compile time, so
     * anything unrecognised is surfaced here instead of dropped. Nothing
     * consumes it yet; it exists so plugin-backed features can be added to the
     * app without another protocol change.
     */
    val pluginMessages: SharedFlow<Pair<String, JsonElement?>> = _pluginMessages.asSharedFlow()

    /** Sends a plugin-defined command over the existing connection. */
    fun sendPluginMessage(command: String, payload: JsonElement? = null) {
        webSocket?.send(Wire.encode(command, payload))
    }

    private var credentials: RdioCredentials? = null
    @Volatile
    private var webSocket: WebSocket? = null
    private var reconnectJob: Job? = null
    private var reconnectAttempts = 0
    private val shouldReconnect = AtomicBoolean(false)
    private var pendingLivefeed: LivefeedMap? = null

    /** Codes sent on this socket since the server last accepted one. */
    private var pinsSent = 0

    /** Whether the server has let this session in at least once. */
    private var wasConnected = false
    /**
     * Bumped for every open attempt. Each Listener captures the generation
     * it was created at; stale listeners (still alive on an orphaned socket
     * that hasn't finished closing) compare and early-return, so a ghost
     * connection can't deliver the same CAL frame alongside the live one.
     */
    private val generation = AtomicInteger(0)

    /**
     * Calls, transcripts and plugin frames on their way to their flows. One
     * queue with one reader, so they come out in the order they arrived.
     */
    private val deliveries = Channel<Delivery>(Channel.UNLIMITED)

    private class Delivery(val gen: Int, val emit: suspend () -> Unit)

    init {
        scope.launch {
            for (delivery in deliveries) {
                // Dropped if connect() has since moved on to another server.
                if (delivery.gen == generation.get()) delivery.emit()
            }
        }
    }

    /** Takes the wake locks [connect] had to skip if the permission came later. */
    fun holdWakeLocks() {
        if (shouldReconnect.get()) networkMonitor?.acquireWifiLock()
    }

    fun connect(creds: RdioCredentials) {
        Log.d(TAG, "connect: url=${creds.baseUrl}, hadAccessCode=${creds.accessCode != null}")
        credentials = creds
        shouldReconnect.set(true)
        reconnectAttempts = 0
        wasConnected = false
        // The repository sends the livefeed map again once the new config
        // arrives, if the livefeed is on. Keeping the old one would start it
        // on its own, with another server's talkgroups.
        pendingLivefeed = null
        // Pin the Wi-Fi radio awake for the lifetime of this session. Samsung
        // (and most OEMs) put Wi-Fi into power-save when the screen turns off
        // — without the lock, our OkHttp ping schedule gets starved between
        // DTIM intervals even though we have an FGS.
        networkMonitor?.acquireWifiLock()
        // Defensively close any prior socket + pending reconnect: prevents two
        // parallel WS connections from both feeding the same SharedFlow, which
        // would make every incoming CAL play twice. Bump generation BEFORE
        // closing so the old Listener's onClosed sees gen != current() and
        // bails — otherwise it could race a Disconnected emit AFTER we set
        // state below.
        reconnectJob?.cancel()
        reconnectJob = null
        generation.incrementAndGet()
        webSocket?.close(1000, "reconnect with new credentials")
        webSocket = null
        // Force a real Connected → Disconnected → Connecting → Connected
        // transition on profile switch. Without this, profile-A's state
        // never leaves Connected (close fires onClosed but it short-circuits
        // on stale generation; openSocket only sets Connecting → Connected),
        // so the LaunchedEffect(state) in Navigation.kt never sees a
        // transition to react to and the back stack ends up in a bad shape
        // — observable as "tapping connection 2 kicks me out of the app"
        // on multi-profile setups (#1).
        _state.value = ConnectionState.Disconnected
        _config.value = null
        _version.value = null
        _livefeedActive.value = false
        _listeners.value = 0
        _searching.value = false
        Log.d(TAG, "connect: state -> Disconnected, calling openSocket()")
        openSocket()
    }

    fun disconnect() = end(ConnectionState.Disconnected)

    /** Closes the session for good and lets the radio sleep again. */
    private fun end(finalState: ConnectionState) {
        shouldReconnect.set(false)
        reconnectJob?.cancel()
        reconnectJob = null
        // Invalidate the current listener so any frames still in flight on the
        // socket that's about to close are ignored and can't re-emit.
        generation.incrementAndGet()
        webSocket?.close(1000, "client disconnect")
        webSocket = null
        _state.value = finalState
        _config.value = null
        _version.value = null
        _livefeedActive.value = false
        _listeners.value = 0
        _searching.value = false
        // Release the Wi-Fi radio so the OS can power-save it again.
        networkMonitor?.releaseWifiLock()
    }

    fun setLivefeedMap(map: LivefeedMap) {
        pendingLivefeed = map
        send(Wire.livefeedMap(map))
    }

    /** Stops the live feed but keeps the connection open. */
    fun clearLivefeed() {
        pendingLivefeed = null
        send(Wire.clearLivefeed())
    }

    fun requestCall(id: Long, flag: String? = null) {
        send(Wire.call(id, flag))
    }

    fun search(opts: SearchOptions) {
        _searching.value = true
        if (!send(Wire.listCall(opts))) {
            // Couldn't send — clear the flag immediately so the UI doesn't hang.
            _searching.value = false
        }
    }

    /**
     * Drop the cached search payload. Called on profile switch so the
     * Search screen can't briefly render profile-A's rows against
     * profile-B's config (and LazyColumn keys can't collide across
     * profiles that happen to share call ids).
     */
    fun clearSearchResults() {
        _searchResults.value = null
        _searching.value = false
    }

    fun requestConfig() {
        send(Wire.config())
    }

    /**
     * Ask the server for the transcript of [id]. Resolution arrives
     * asynchronously through the [transcripts] flow — there's no
     * synchronous response. Safe to call multiple times; the server
     * deduplicates and the flow consumer (repo) handles ordering.
     */
    fun requestTranscript(id: Long) {
        send(Wire.transcript(id))
    }

    fun shutdown() {
        disconnect()
        scope.cancel()
    }

    private fun send(frame: String): Boolean {
        val ws = webSocket ?: return false
        return ws.send(frame)
    }

    private fun openSocket() {
        val creds = credentials ?: run {
            Log.w(TAG, "openSocket: no credentials, bailing")
            return
        }
        val url = toWsUrl(creds.baseUrl) ?: run {
            Log.w(TAG, "openSocket: invalid url")
            end(ConnectionState.InvalidUrl)
            return
        }
        // Guard against any lingering socket that wasn't torn down — force
        // close before opening so there's only ever one live WS at a time.
        webSocket?.close(1000, "reopen")
        webSocket = null
        val gen = generation.incrementAndGet()
        _state.value = ConnectionState.Connecting

        // If we know the system has no internet network right now (e.g.
        // app just resumed and the radios are still coming back up),
        // suspend the actual WS open until ConnectivityManager signals
        // availability. Without this gate the OkHttp DNS lookup races the
        // network restoration and throws UnknownHostException, driving
        // scheduleReconnect into long backoff while the user stares at
        // the error.
        val monitor = networkMonitor
        if (monitor != null && !monitor.isNetworkAvailable()) {
            Log.d(TAG, "openSocket: gen=$gen, no network yet — awaiting connectivity")
            scope.launch {
                val ok = monitor.awaitNetwork(timeoutMs = 30_000L)
                // If a newer openSocket() bumped the generation while we
                // were waiting, drop this attempt.
                if (gen != generation.get()) return@launch
                if (!ok) {
                    Log.w(TAG, "openSocket: gen=$gen, network wait timed out")
                    if (shouldReconnect.get()) {
                        _state.value = ConnectionState.Error("waiting for network")
                        scheduleReconnect()
                    } else {
                        _state.value = ConnectionState.Disconnected
                    }
                    return@launch
                }
                Log.d(TAG, "openSocket: gen=$gen, network up — opening WS")
                actuallyOpenSocket(gen, url)
            }
            return
        }

        Log.d(TAG, "openSocket: gen=$gen, url=$url, state -> Connecting")
        actuallyOpenSocket(gen, url)
    }

    private fun actuallyOpenSocket(gen: Int, url: String) {
        pinsSent = 0
        val req = Request.Builder().url(url).build()
        webSocket = httpClient.newWebSocket(req, Listener(gen))
    }

    private fun scheduleReconnect() {
        if (!shouldReconnect.get()) return
        reconnectJob?.cancel()
        val attempt = reconnectAttempts.coerceAtMost(6)
        val delayMs = (1000L shl attempt).coerceAtMost(30_000L)
        reconnectAttempts++
        reconnectJob = scope.launch {
            delay(delayMs)
            openSocket()
        }
    }

    private inner class Listener(private val gen: Int) : WebSocketListener() {
        private fun current(): Boolean = gen == generation.get()

        override fun onOpen(webSocket: WebSocket, response: Response) {
            // Already had this guard but documenting: without it a ghost socket
            // that finally completes its TCP handshake could still rewind
            // state to Authenticating and re-send VER/CFG, racing the live
            // socket's own handshake.
            if (!current()) {
                Log.d(TAG, "Listener[$gen].onOpen: stale (current=${generation.get()}), closing")
                webSocket.close(1000, "stale")
                return
            }
            Log.d(TAG, "Listener[$gen].onOpen: state -> Authenticating, sending VER + CFG")
            _state.value = ConnectionState.Authenticating
            // Ask for version and config (server will prompt PIN if needed).
            webSocket.send(Wire.version())
            webSocket.send(Wire.config())
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            if (!current()) return
            // A frame this build cannot decode is dropped, not thrown. An
            // exception leaving this callback makes OkHttp fail the socket,
            // and the reconnect that follows receives the same frame again —
            // when the frame is the config, that is a loop of about one
            // attempt a second that never connects, with the wake and Wi-Fi
            // locks held throughout.
            val msg = runCatching { Wire.decode(text) }
                .onFailure { Log.w(TAG, "dropping a frame that would not decode: ${it.message}") }
                .getOrNull() ?: return
            handle(msg, gen)
        }

        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
            // Server only sends text frames currently; ignore.
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            // Not the server's own code: a close without one is reported as 1005,
            // which may not be sent.
            webSocket.close(1000, null)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            if (!current()) {
                Log.d(TAG, "Listener[$gen].onClosed: stale code=$code reason='$reason' (current=${generation.get()})")
                return
            }
            this@RdioClient.webSocket = null
            _searching.value = false
            // A close from this side moves the generation on first, so this one
            // is always the server's: even a normal one (1000) is usually a
            // restart.
            if (shouldReconnect.get()) {
                Log.d(TAG, "Listener[$gen].onClosed: code=$code reason='$reason' -> Connecting + reconnect")
                _state.value = ConnectionState.Connecting
                scheduleReconnect()
            } else {
                Log.d(TAG, "Listener[$gen].onClosed: code=$code reason='$reason' -> Disconnected")
                _state.value = ConnectionState.Disconnected
            }
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            if (!current()) {
                Log.d(TAG, "Listener[$gen].onFailure: stale (current=${generation.get()}): ${t.message}")
                return
            }
            this@RdioClient.webSocket = null
            _searching.value = false
            if (shouldReconnect.get()) {
                // DNS resolution failure is almost always transient post-
                // resume: ConnectivityManager said the network is up, but
                // Android's resolver hasn't picked up the new nameservers
                // yet, or the negative cache hasn't expired. Reset the
                // backoff so we retry quickly (1s) instead of drifting
                // toward the 30s plateau on something that'll succeed on
                // the very next attempt.
                if (t is UnknownHostException) {
                    Log.w(TAG, "Listener[$gen].onFailure: UnknownHostException — resetting backoff")
                    reconnectAttempts = 0
                }
                Log.w(TAG, "Listener[$gen].onFailure: ${t.message} -> Error + reconnect", t)
                _state.value = ConnectionState.Error(t.message ?: "connection failed")
                scheduleReconnect()
            } else {
                Log.w(TAG, "Listener[$gen].onFailure: ${t.message} -> Disconnected (no reconnect)", t)
                _state.value = ConnectionState.Disconnected
            }
        }
    }

    private fun deliver(gen: Int, emit: suspend () -> Unit) {
        deliveries.trySend(Delivery(gen, emit))
    }

    private fun handle(msg: Incoming, gen: Int) {
        when (msg) {
            is Incoming.Version -> _version.value = msg.payload

            is Incoming.Config -> {
                Log.d(TAG, "handle: CFG received (${msg.payload.systems.size} systems), state -> Connected")
                pinsSent = 0
                wasConnected = true
                // Only now, not when the socket opens: a server that accepts
                // connections and drops them again must still be backed off from.
                reconnectAttempts = 0
                _config.value = msg.payload
                _state.value = ConnectionState.Connected
                pendingLivefeed?.let { send(Wire.livefeedMap(it)) }
            }

            is Incoming.Call -> {
                deliver(gen) { _calls.emit(msg.payload to msg.flag) }
            }

            is Incoming.Listeners -> _listeners.value = msg.count

            is Incoming.LivefeedAck -> _livefeedActive.value = msg.active

            is Incoming.Search -> {
                _searchResults.value = msg.payload
                _searching.value = false
            }

            is Incoming.Transcript -> {
                Log.d(TAG, "handle: TRX id=${msg.callId} len=${msg.text.length}")
                deliver(gen) { _transcripts.emit(msg.callId to msg.text) }
            }

            is Incoming.Patch -> deliver(gen) { _patchUpdates.emit(msg.payload) }

            Incoming.PinRequested -> {
                val code = credentials?.accessCode
                // The server answers a wrong code by asking again, so without a
                // limit the same code would go back and forth for ever. The
                // second try is for a server that asked twice at once.
                if (!code.isNullOrEmpty() && pinsSent < MAX_PIN_TRIES) {
                    pinsSent++
                    send(Wire.pin(code))
                } else {
                    end(ConnectionState.AuthFailed)
                }
            }

            Incoming.Expired -> end(ConnectionState.Expired)

            Incoming.TooMany -> if (wasConnected) {
                // After a drop the server can still be counting the connection
                // that was lost, so the place comes free again shortly.
                generation.incrementAndGet()
                webSocket?.close(1000, "too many")
                webSocket = null
                _state.value = ConnectionState.Error("too many connections")
                scheduleReconnect()
            } else {
                end(ConnectionState.TooMany)
            }

            is Incoming.Plugin -> {
                deliver(gen) { _pluginMessages.emit(msg.command to msg.payload) }
            }

            is Incoming.Unknown -> Unit
        }
    }

    companion object {
        private const val TAG = "RdioClient"
        private const val MAX_PIN_TRIES = 2

        fun toWsUrl(baseUrl: String): String? {
            val trimmed = baseUrl.trim().trimEnd('/')
            if (trimmed.isEmpty()) return null
            val scheme = trimmed.substringBefore("://", "").lowercase()
            val rest = trimmed.substringAfter("://")
            val secure = when (scheme) {
                "wss", "https" -> true
                "ws", "http", "" -> false
                else -> return null
            }
            // OkHttp throws on an address it can't read, so check it here.
            if ("${if (secure) "https" else "http"}://$rest".toHttpUrlOrNull() == null) return null
            return "${if (secure) "wss" else "ws"}://$rest"
        }

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.SECONDS)
            // 15s app-level WS ping is half of the 30s default — gives us a
            // second probe before the Cloudflare 100s idle ceiling kicks in
            // even if the first ping is deferred by Doze.
            .pingInterval(15, TimeUnit.SECONDS)
            // Kernel-level TCP keepalive on every socket. Runs in the OS
            // network stack on its own clock, so it survives CPU sleep and
            // light-Doze deferrals that throttle the OkHttp ping scheduler.
            // Probes start after 30s idle (well under Cloudflare's 100s) and
            // declare death after 3 unanswered probes at 10s intervals.
            .socketFactory(KeepAliveSocketFactory())
            .retryOnConnectionFailure(true)
            .build()
    }
}
