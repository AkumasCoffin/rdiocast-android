package xyz.forcequit.rdiocast

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import xyz.forcequit.rdiocast.audio.CallPlayer
import xyz.forcequit.rdiocast.audio.TapSounds
import xyz.forcequit.rdiocast.data.client.NetworkMonitor
import xyz.forcequit.rdiocast.data.client.RdioClient
import xyz.forcequit.rdiocast.data.prefs.SettingsStore
import xyz.forcequit.rdiocast.data.repository.HoldState
import xyz.forcequit.rdiocast.data.repository.Downloader
import xyz.forcequit.rdiocast.data.repository.RdioRepository

class RdioApplication : Application() {
    lateinit var settings: SettingsStore
        private set
    lateinit var repository: RdioRepository
        private set
    lateinit var audio: CallPlayer
        private set
    lateinit var click: TapSounds
        private set
    lateinit var downloader: Downloader
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()
        settings = SettingsStore(applicationContext)
        // NetworkMonitor lets the WS reconnect path wait for the system
        // to actually have an internet-capable network before retrying —
        // fixes the post-resume "UNABLE TO RESOLVE HOST" DNS race.
        val networkMonitor = NetworkMonitor(applicationContext)
        val rdioClient = RdioClient(networkMonitor = networkMonitor)
        repository = RdioRepository(settings, rdioClient)
        audio = CallPlayer(applicationContext)
        click = TapSounds()
        downloader = Downloader(applicationContext, repository)

        // Feed the auto-jump toggle, threshold, and hold state into the player
        // at app scope so it works whether or not the UI / AudioService is up.
        settings.autoJump
            .onEach { audio.setAutoJump(it) }
            .launchIn(appScope)
        settings.autoJumpThreshold
            .onEach { audio.setAutoJumpThresholdMin(it) }
            .launchIn(appScope)
        audio.onUnplugged = { repository.setPaused(true) }
        repository.paused
            .onEach { audio.setPaused(it) }
            .launchIn(appScope)
        repository.held
            .onEach { audio.setHoldActive(it != HoldState.None) }
            .launchIn(appScope)

        // A talkgroup that goes off takes its calls with it, or a long queue
        // would keep playing them for minutes.
        var before = emptyMap<Int, Map<Int, Boolean>>()
        settings.selection
            .distinctUntilChanged()
            .onEach { now ->
                audio.dropWaiting { repository.isWanted(it, now) }
                // Only when this change is what turned it off: one played from
                // the search or the history may be off already.
                val playing = audio.playing.value?.call
                if (playing != null && repository.isWanted(playing, before) && !repository.isWanted(playing, now)) {
                    audio.skip()
                }
                before = now
            }
            .launchIn(appScope)
    }

    override fun onTerminate() {
        super.onTerminate()
        audio.release()
        click.release()
        downloader.shutdown()
        repository.shutdown()
    }
}
