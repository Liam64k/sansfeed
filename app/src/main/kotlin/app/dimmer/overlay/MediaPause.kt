package app.dimmer.overlay

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.util.Log

/**
 * Pauses whatever is playing by holding audio focus, and gives it back so it can carry on.
 *
 * An app that starts a video while the pause screen is already up takes the focus for itself.
 * That is taken back a few times, then left alone. A phone call or alarm only borrows the
 * focus, and is never interrupted. Nothing here starts playback: an app decides that itself when
 * it gets the focus back.
 */
internal class MediaPause(context: Context) {
    private val audio: AudioManager? = attempt("Audio") { context.getSystemService(AudioManager::class.java) }
    private val handler = Handler(Looper.getMainLooper())
    private var held: AudioFocusRequest? = null
    private var retakes = 0

    fun start() {
        // A release from the last pause may still be on its way.
        handler.removeCallbacksAndMessages(null)
        if (held != null) return
        retakes = 0
        request()
    }

    fun stop() {
        handler.removeCallbacksAndMessages(null)
        val request = held ?: return
        held = null
        attempt("Giving audio focus back") { audio?.abandonAudioFocusRequest(request) }
    }

    /** For "Not now": a video must not start again in the moment before Home or Back is pressed. */
    fun stopSoon() {
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed(::stop, LEAVE_MILLIS)
    }

    private fun request() {
        // Ringing, a phone call or a call in another app.
        val audio = audio ?: return
        if (attempt("Audio mode") { audio.mode } != AudioManager.MODE_NORMAL) return
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build(),
            )
            .setOnAudioFocusChangeListener(::onFocusChange, handler)
            .build()
        held = request
        if (attempt("Audio focus") { audio.requestAudioFocus(request) } != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            Log.w(TAG, "Audio focus refused")
        }
    }

    private fun onFocusChange(change: Int) {
        if (change != AudioManager.AUDIOFOCUS_LOSS || held == null || retakes >= MAX_RETAKES) return
        retakes++
        handler.postDelayed({ if (held != null) request() }, RETAKE_DELAY_MILLIS)
    }

    private companion object {
        const val TAG = "MediaPause"
        const val MAX_RETAKES = 5
        const val RETAKE_DELAY_MILLIS = 200L
        const val LEAVE_MILLIS = 1000L
    }
}
