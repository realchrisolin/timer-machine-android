package com.github.deweyreed.timer.component.tts

import android.app.Application
import android.content.Context
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.text.format.DateUtils
import androidx.core.content.getSystemService
import androidx.core.net.toUri
import androidx.core.os.postDelayed
import com.github.deweyreed.tools.anko.longToast
import com.github.deweyreed.tools.helper.HandlerHelper
import kotlinx.coroutines.Dispatchers
import xyz.aprildown.timer.app.base.R
import xyz.aprildown.timer.app.base.data.PreferenceData
import xyz.aprildown.timer.app.base.data.PreferenceData.isTtsBakeryOpen
import xyz.aprildown.timer.app.base.data.PreferenceData.storedAudioFocusType
import xyz.aprildown.timer.app.base.data.PreferenceData.storedAudioTypeValue
import xyz.aprildown.timer.app.base.data.PreferenceData.useBakedCount
import xyz.aprildown.timer.app.base.media.AudioFocusManager
import xyz.aprildown.timer.app.base.media.RingtonePreviewKlaxon
import xyz.aprildown.timer.app.base.media.getMediaDuration
import xyz.aprildown.timer.domain.utils.fireAndForget
import xyz.aprildown.tools.helper.safeSharedPreference
import java.io.File

/**
 * Speaks timer cues.
 *
 * A countdown digit waits behind audio that is already playing. A voice prompt
 * stops the current clip and drops digits already queued, then digits that
 * arrive while that prompt is resolved or spoken wait and play afterwards.
 * Digits that would start after the prompt has handed the player to music are
 * dropped instead.
 *
 * In-flight work captures [epoch]. It is ignored once a newer prompt, a stop,
 * or an audio-focus loss has moved the epoch on.
 *
 * The speech engine is created and used on a background thread. Building it
 * from a timer tick blocks the clock.
 *
 * Focus is taken before the first sample. A route that has gone idle gets
 * silence on that same stream first, and the silence stays up until speech
 * replaces it. Starting the words while the route is still opening plays them
 * into a closed device, so the listener hears the middle of the step name.
 */
object TtsSpeaker : WelcomingTextToSpeech.Listener, AudioManager.OnAudioFocusChangeListener {

    private class Cue(
        val text: CharSequence,
        val streamType: Int,
        val enqueuedAt: Long,
        val epoch: Int,
        val queued: Boolean,
    )

    private class ResolvedSpeech(
        val uri: Uri?,
        val durationMs: Long,
        val scheduleBake: Boolean,
    )

    private var application: Application? = null

    @Volatile
    private var textToSpeech: WelcomingTextToSpeech? = null

    private var nullableSpeechHandler: Handler? = null
    private val speechHandler: Handler
        get() {
            var handler = nullableSpeechHandler
            if (handler == null) {
                val thread = HandlerThread("timer-tts")
                thread.start()
                handler = Handler(thread.looper)
                nullableSpeechHandler = handler
            }
            return handler
        }

    private var oneShot = false
    private var onDone: (() -> Unit)? = null

    private val countdown = ArrayDeque<Cue>()
    private var epoch = 0

    @Volatile
    private var playToken = 0
    private var playing = false
    private var playingQueued = false
    private var lastAudibleAtMs = 0L
    private val outputLeadIn = SpeechOutputLeadIn()

    private var audioManager: AudioManager? = null
    private var audioManagerCleanHandler: Handler? = null

    private var nullableCleanHandler: Handler? = null
    private val cleanHandler: Handler
        get() {
            var nch = nullableCleanHandler
            if (nch == null) {
                nch = Handler(Looper.getMainLooper())
                nullableCleanHandler = nch
            }
            return nch
        }

    private var fallbackForToken = 0
    private val playbackFallback = Runnable { onClipFinished(fallbackForToken) }

    /**
     * Creates the engine without speaking. Safe to call from the timer thread.
     */
    fun preload(context: Context) {
        rememberApplication(context)
        val app = application ?: return
        speechHandler.post { ensureEngine(app) }
    }

    private fun rememberApplication(context: Context) {
        if (application == null) {
            application = context.applicationContext as Application
        }
        cancelScheduledClean()
    }

    private fun ensureEngine(app: Application): WelcomingTextToSpeech {
        check(Looper.myLooper() === nullableSpeechHandler?.looper) {
            "TextToSpeech must be used on the timer-tts thread"
        }
        var engine = textToSpeech
        if (engine == null) {
            engine = WelcomingTextToSpeech(application = app, listener = this)
            textToSpeech = engine
        }
        return engine
    }

    private fun stopEngine() {
        nullableSpeechHandler?.post { textToSpeech?.stop() }
    }

    private fun shutdownEngine() {
        val handler = nullableSpeechHandler
        if (handler == null) {
            textToSpeech = null
            return
        }
        handler.post {
            val engine = textToSpeech
            textToSpeech = null
            engine?.shutdown()
        }
    }

    fun speak(
        context: Context,
        text: CharSequence,
        oneShot: Boolean,
        queue: Boolean = false,
        onDone: (() -> Unit)? = null,
    ) {
        rememberApplication(context)
        if (text.isBlank()) return

        val streamType = checkNotNull(application).storedAudioTypeValue
        if (!queue) {
            epoch++
            countdown.clear()
            stopPlayback()
            this.oneShot = oneShot
            this.onDone = onDone
        }
        val cue = Cue(
            text = text,
            streamType = streamType,
            enqueuedAt = SystemClock.elapsedRealtime(),
            epoch = epoch,
            queued = queue,
        )
        if (queue && playing) {
            countdown.addLast(cue)
        } else {
            begin(cue)
        }
    }

    fun stopCurrentSpeaking() {
        epoch++
        countdown.clear()
        stopPlayback()
        oneShot = false
        onDone = null
        abandonAudioFocus()
        scheduleClean()
    }

    override fun onInitFailed(status: Int) {
        failEngine(status)
    }

    override fun onError(errorCode: Int, utteranceId: String?) {
        if (utteranceId == null || utteranceId != playToken.toString()) return
        failEngine(errorCode)
    }

    private fun failEngine(errorCode: Int) {
        epoch++
        countdown.clear()
        stopPlayback()
        application?.run {
            longToast(getString(R.string.tts_error_template, errorCode.toString()))
        }
        shutdownEngine()
        oneShot = false
        application = null
        abandonAudioFocus()
        // The step clock is waiting on this callback. Dropping it here leaves
        // the countdown frozen after a failed prompt.
        handoffDone()
    }

    override fun onStart(utteranceId: String?) {
        if (utteranceId != playToken.toString()) return
        markOutputAudible()
        // Speech is now feeding the route. Drop the silence underneath it.
        speechHandler.post { outputLeadIn.stop() }
        onPlaybackStarted()
    }

    override fun onDone(utteranceId: String?) {
        val token = utteranceId?.toIntOrNull() ?: return
        onClipFinished(token)
    }

    private fun onPlaybackStarted() {
        holdAudioFocus()
    }

    private fun holdAudioFocus() {
        // A cue that just finished posts the release half a second later.
        // The next step name often starts inside that window. Dropping focus
        // then hands the route back to whatever else was playing.
        audioManagerCleanHandler?.removeCallbacksAndMessages(null)
        if (audioManager != null) return
        val context = application ?: return
        requestAudioFocus(
            context = context,
            audioFocusType = context.storedAudioFocusType,
            streamType = context.storedAudioTypeValue,
        )
    }

    private fun markOutputAudible() {
        lastAudibleAtMs = SystemClock.elapsedRealtime()
    }

    private fun outputIsColdNow(): Boolean {
        return outputIsCold(
            nowMs = SystemClock.elapsedRealtime(),
            lastAudibleAtMs = lastAudibleAtMs,
            warmForMs = OUTPUT_WARM_MS,
        )
    }

    private fun begin(cue: Cue) {
        val app = application
        if (app == null) {
            playing = false
            return
        }
        val token = ++playToken
        playing = true
        playingQueued = cue.queued
        val capturedEpoch = cue.epoch
        fireAndForget(Dispatchers.IO) {
            val resolved = resolveSpeech(app, cue.text)
            HandlerHelper.post {
                if (capturedEpoch != epoch) return@post
                if (!cue.queued) {
                    // A countdown clip can grab the player while this lookup runs.
                    stopPlayback()
                    val fresh = ++playToken
                    playing = true
                    playingQueued = false
                    startResolved(cue, resolved, fresh)
                } else if (token == playToken) {
                    startResolved(cue, resolved, token)
                }
            }
        }
    }

    private fun resolveSpeech(app: Application, text: CharSequence): ResolvedSpeech {
        return try {
            val bakeryOpen = app.safeSharedPreference.isTtsBakeryOpen
            val uri = getBakedCountUri(app, text)
                ?: if (bakeryOpen) {
                    TtsBakery.getSpeechFile(app, text.toString())?.toUri()
                } else {
                    null
                }
            val duration = if (uri == null) {
                0L
            } else {
                SpeechDurationCache.durationOf(uri.toString()) {
                    uri.getMediaDuration(app)
                }
            }
            ResolvedSpeech(
                uri = uri,
                durationMs = duration,
                scheduleBake = uri == null && bakeryOpen,
            )
        } catch (_: Exception) {
            ResolvedSpeech(uri = null, durationMs = 0L, scheduleBake = false)
        }
    }

    private fun startResolved(cue: Cue, resolved: ResolvedSpeech, token: Int) {
        val uri = resolved.uri
        if (uri != null) {
            startBaked(uri, cue.streamType, resolved.durationMs, token)
        } else {
            startLive(cue.text, cue.streamType, token, resolved.scheduleBake)
        }
    }

    private fun startBaked(uri: Uri, streamType: Int, durationMs: Long, token: Int) {
        val app = application ?: return
        holdAudioFocus()
        val cold = outputIsColdNow()
        speechHandler.post {
            if (token != playToken) return@post
            if (cold) {
                outputLeadIn.open(streamType)
                outputLeadIn.awaitAudible(OUTPUT_LEAD_IN_MS, OUTPUT_LEAD_IN_TIMEOUT_MS)
            }
            if (token != playToken) {
                outputLeadIn.stop()
                return@post
            }
            val leadInGeneration = outputLeadIn.currentGeneration()
            HandlerHelper.post {
                if (token != playToken) {
                    speechHandler.post { outputLeadIn.stop() }
                    return@post
                }
                // The player must not request focus. This speaker already holds it,
                // and a second listener pauses the clip when another app ducks us.
                RingtonePreviewKlaxon.start(
                    context = app,
                    uri = uri,
                    loop = false,
                    audioFocusType = 0,
                    streamType = streamType,
                    onEnded = { onClipFinished(token) },
                )
                onPlaybackStarted()
                val timeout = if (durationMs > 0L) {
                    durationMs + PLAYBACK_SLACK_MS
                } else {
                    UNKNOWN_PLAYBACK_TIMEOUT_MS
                }
                armFallback(token, timeout)
                markOutputAudible()
                if (cold) {
                    speechHandler.postDelayed(OUTPUT_HANDOFF_MS) {
                        outputLeadIn.stopIfCurrent(leadInGeneration)
                    }
                }
            }
        }
    }

    private fun startLive(
        text: CharSequence,
        streamType: Int,
        token: Int,
        scheduleBake: Boolean,
    ) {
        val app = application
        if (app == null) {
            countdown.clear()
            finishIdle()
            return
        }
        holdAudioFocus()
        armFallback(token, LIVE_PLAYBACK_TIMEOUT_MS)
        val cold = outputIsColdNow()
        speechHandler.post {
            if (token != playToken) return@post
            ensureEngine(app)
            if (cold) {
                outputLeadIn.open(streamType)
                outputLeadIn.awaitAudible(OUTPUT_LEAD_IN_MS, OUTPUT_LEAD_IN_TIMEOUT_MS)
            }
            if (token != playToken) {
                outputLeadIn.stop()
                return@post
            }
            ensureEngine(app).speak(text, streamType, token.toString())
            if (scheduleBake) {
                TtsBakery.scheduleBaking(app, text.toString())
            }
        }
    }

    private fun onClipFinished(token: Int) {
        if (token != playToken) return
        markOutputAudible()
        val wasQueued = playingQueued
        releaseOutput()
        playing = false
        val handoffToMusic = onDone != null
        if (wasQueued || (!handoffToMusic && countdown.isNotEmpty())) {
            playingQueued = true
            playNextQueued()
        } else {
            countdown.clear()
            finishIdle()
        }
    }

    private fun playNextQueued() {
        val now = SystemClock.elapsedRealtime()
        val waiting = countdown.toList()
        val index = firstCueToPlay(now = now, queued = waiting) { it.enqueuedAt }
        if (index < 0) {
            finishIdle()
            return
        }
        repeat(index + 1) { countdown.removeFirst() }
        begin(waiting[index])
    }

    private fun finishIdle() {
        playToken++
        playing = false
        playingQueued = false
        if (oneShot) {
            oneShot = false
            abandonAudioFocus()
        }
        handoffDone()
        scheduleClean()
    }

    /**
     * Stops the current clip and invalidates its completion. Does not move
     * [epoch], so a voice lookup that already captured the current epoch can
     * still start when it finishes.
     */
    private fun stopPlayback() {
        playToken++
        playing = false
        playingQueued = false
        releaseOutput()
    }

    private fun releaseOutput() {
        cancelFallback()
        nullableSpeechHandler?.post { outputLeadIn.stop() }
        stopEngine()
        application?.let { RingtonePreviewKlaxon.stop(it) }
    }

    private fun armFallback(token: Int, delayMs: Long) {
        fallbackForToken = token
        HandlerHelper.remove(playbackFallback)
        HandlerHelper.postDelayed(delayMs, playbackFallback)
    }

    private fun cancelFallback() {
        HandlerHelper.remove(playbackFallback)
    }

    private fun requestAudioFocus(
        context: Context,
        audioFocusType: Int,
        streamType: Int,
    ) {
        var am = audioManager
        if (am == null) {
            am = context.getSystemService() ?: return
            audioManager = am
        }
        audioManagerCleanHandler?.removeCallbacksAndMessages(null)
        audioManagerCleanHandler = null
        AudioFocusManager.requestAudioFocus(
            audioManager = am,
            focusGain = audioFocusType,
            streamType = streamType,
            listener = this,
        )
    }

    private fun abandonAudioFocus() {
        var handler = audioManagerCleanHandler
        if (handler == null) {
            handler = Handler(Looper.getMainLooper())
            audioManagerCleanHandler = handler
        } else {
            handler.removeCallbacksAndMessages(null)
        }

        handler.postDelayed(500) {
            val am = audioManager ?: return@postDelayed
            AudioFocusManager.abandonAudioFocus(audioManager = am, listener = this)
            audioManager = null
        }
    }

    override fun onAudioFocusChange(focusChange: Int) {
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                // Ducking is intentionally ignored. Stopping here dropped the
                // rest of a countdown whenever music lowered our volume.
                epoch++
                countdown.clear()
                stopPlayback()
                oneShot = false
                val done = takeFinishedCallback()
                scheduleClean()
                // Speak the rest of the step after focus is gone, instead of
                // leaving a voice-gated clock waiting on a prompt that stopped.
                done?.invoke()
            }
        }
    }

    private fun takeFinishedCallback(): (() -> Unit)? {
        val done = onDone
        onDone = null
        return done
    }

    private fun handoffDone() {
        takeFinishedCallback()?.invoke()
    }

    private fun scheduleClean() {
        if (textToSpeech == null && onDone == null && audioManager == null) return
        cancelScheduledClean()
        cleanHandler.postDelayed(DateUtils.MINUTE_IN_MILLIS) {
            clean()
        }
    }

    fun clean() {
        cancelScheduledClean()
        epoch++
        countdown.clear()
        stopPlayback()
        shutdownEngine()
        oneShot = false
        onDone = null
        application = null
        abandonAudioFocus()
        nullableCleanHandler = null
    }

    private fun cancelScheduledClean() {
        if (nullableCleanHandler == null) return
        cleanHandler.removeCallbacksAndMessages(null)
    }
}

private class WelcomingTextToSpeech(
    private val application: Application,
    private val listener: Listener,
) : TextToSpeech.OnInitListener {

    interface Listener {
        fun onInitFailed(status: Int)
        fun onError(errorCode: Int, utteranceId: String?)
        fun onStart(utteranceId: String?)
        fun onDone(utteranceId: String?)
    }

    private val textToSpeech = TextToSpeech(application, this).also { tts ->
        tts.setOnUtteranceProgressListener(
            object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    HandlerHelper.post { listener.onStart(utteranceId) }
                }

                override fun onDone(utteranceId: String?) {
                    HandlerHelper.post { listener.onDone(utteranceId) }
                }

                @Suppress("OVERRIDE_DEPRECATION")
                override fun onError(utteranceId: String?) {
                    onErrorCompat(utteranceId, TextToSpeech.ERROR)
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    onErrorCompat(utteranceId, errorCode)
                }

                private fun onErrorCompat(utteranceId: String?, errorCode: Int) {
                    HandlerHelper.post { listener.onError(errorCode, utteranceId) }
                }
            }
        )
    }

    private var initialized = false
    private var pendingText: CharSequence? = null
    private var pendingStreamType = AudioManager.STREAM_MUSIC
    private var pendingUtteranceId: String? = null

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) {
            // onInit may be called in the constructor of TextToSpeech
            HandlerHelper.post {
                stop()
                listener.onInitFailed(status)
            }
            return
        }
        initialized = true

        val text = pendingText
        val utteranceId = pendingUtteranceId
        if (text != null && utteranceId != null) {
            speak(text, pendingStreamType, utteranceId)
        }
    }

    fun speak(text: CharSequence, streamType: Int, utteranceId: String) {
        if (text.isBlank()) return
        if (!initialized) {
            pendingText = text
            pendingStreamType = streamType
            pendingUtteranceId = utteranceId
            return
        }
        pendingText = null
        pendingUtteranceId = null
        textToSpeech.setAudioAttributes(audioAttributesFor(streamType))
        textToSpeech.speak(
            text,
            TextToSpeech.QUEUE_FLUSH,
            Bundle().apply {
                putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, streamType)
            },
            utteranceId,
        )
    }

    fun stop() {
        pendingText = null
        pendingUtteranceId = null
        textToSpeech.stop()
    }

    fun shutdown() {
        stop()
        textToSpeech.shutdown()
    }
}

private fun getBakedCountUri(context: Context, content: CharSequence): Uri? {
    if (content.length > 2) return null
    if ((content.toString().toIntOrNull() ?: -1) !in 0..20) return null
    if (!context.safeSharedPreference.useBakedCount) return null

    val folder = File(context.filesDir, PreferenceData.BAKED_COUNT_NAME)
    val file = File(folder, "$content.mp3")
    if (!file.exists()) return null

    return file.toUri()
}

private const val PLAYBACK_SLACK_MS = 1_500L
private const val UNKNOWN_PLAYBACK_TIMEOUT_MS = 15_000L
private const val LIVE_PLAYBACK_TIMEOUT_MS = 60_000L

/** Silence played into a route that has gone idle, before the words start. */
private const val OUTPUT_LEAD_IN_MS = 600L

/** Give up waiting for the route to report progress and speak anyway. */
private const val OUTPUT_LEAD_IN_TIMEOUT_MS = 1_200L

/** How long a route stays open after the last audible sample. */
private const val OUTPUT_WARM_MS = 2_500L

/** Keep baked-clip silence up until that player is actually writing audio. */
private const val OUTPUT_HANDOFF_MS = 400L
