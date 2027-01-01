package xyz.forcequit.rdiocast.audio

import android.media.AudioManager
import android.media.ToneGenerator

/** What a button press sounds like. */
enum class TapTone(internal val sound: Int, internal val lengthMs: Int) {
    /** An action with no on or off. */
    Tap(ToneGenerator.TONE_PROP_BEEP, 35),

    /** Switching something on. */
    Up(ToneGenerator.TONE_PROP_ACK, 120),

    /** Switching something off. */
    Down(ToneGenerator.TONE_DTMF_1, 70),

    /** The button can't be used right now. */
    Blocked(ToneGenerator.TONE_PROP_NACK, 180),
}

/** Short feedback tones for button presses. Call from the main thread. */
class TapSounds {
    // The system can refuse a generator when it is out of audio tracks. Taps are
    // silent then.
    private var generator: ToneGenerator? =
        runCatching { ToneGenerator(AudioManager.STREAM_SYSTEM, VOLUME) }.getOrNull()

    fun play(tone: TapTone) {
        val tones = generator ?: return
        tones.stopTone()
        tones.startTone(tone.sound, tone.lengthMs)
    }

    fun release() {
        generator?.release()
        generator = null
    }

    private companion object {
        const val VOLUME = 60
    }
}
