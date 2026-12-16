package com.github.deweyreed.timer.component.tts

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.SystemClock
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Plays silence on the cue's stream so the output route is already open when
 * speech starts. The first samples of a new route are otherwise discarded, and
 * the listener hears the middle of the step name.
 *
 * The silence keeps running until [stop]. Synthesis can take a moment, and
 * releasing the route in that gap clips the utterance again.
 */
internal class SpeechOutputLeadIn {

    @Volatile
    private var generation = 0

    @Volatile
    private var stopRequested = false

    @Volatile
    private var playedFrames = 0

    private var sampleRate = 0
    private var worker: Thread? = null

    fun open(streamType: Int) {
        stop()
        stopRequested = false
        playedFrames = 0
        sampleRate = 0
        val generationAtStart = ++generation
        val ready = CountDownLatch(1)
        val thread = Thread({
            var track: AudioTrack? = null
            try {
                track = buildTrack(streamType) ?: return@Thread
                sampleRate = track.sampleRate
                track.play()
                ready.countDown()
                val silence = ByteArray(SILENCE_CHUNK_BYTES)
                while (!stopRequested && generation == generationAtStart) {
                    val wrote = track.write(silence, 0, silence.size, AudioTrack.WRITE_BLOCKING)
                    if (wrote < 0) break
                    playedFrames = track.playbackHeadPosition
                }
            } catch (_: IllegalStateException) {
                // The route can disappear between cues. Speech still starts.
            } finally {
                ready.countDown()
                releaseTrack(track)
            }
        }, "timer-tts-lead")
        thread.isDaemon = true
        worker = thread
        thread.start()
        ready.await(READY_TIMEOUT_MS, TimeUnit.MILLISECONDS)
    }

    /**
     * Returns once the route has consumed [minimumMs] of silence, or when
     * [timeoutMs] has passed. A route that never reports progress still gets
     * the timeout's worth of audio before speech starts.
     */
    fun awaitAudible(minimumMs: Long, timeoutMs: Long) {
        val rate = sampleRate
        if (rate <= 0) return
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (!stopRequested && SystemClock.elapsedRealtime() < deadline) {
            val playedMs = playedFrames.toLong() * 1_000 / rate
            if (playedMs >= minimumMs) return
            Thread.sleep(POLL_MS)
        }
    }

    fun stop() {
        generation++
        stopRequested = true
        worker?.join(JOIN_MS)
        worker = null
    }

    fun stopIfCurrent(generation: Int) {
        if (this.generation != generation) return
        stop()
    }

    fun currentGeneration(): Int = generation

    private fun buildTrack(streamType: Int): AudioTrack? {
        val channel = AudioFormat.CHANNEL_OUT_MONO
        val encoding = AudioFormat.ENCODING_PCM_16BIT
        val min = AudioTrack.getMinBufferSize(SAMPLE_RATE, channel, encoding)
        if (min <= 0) return null
        return try {
            AudioTrack.Builder()
                .setAudioAttributes(audioAttributesFor(streamType))
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(SAMPLE_RATE)
                        .setEncoding(encoding)
                        .setChannelMask(channel)
                        .build()
                )
                .setBufferSizeInBytes(min * 2)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: UnsupportedOperationException) {
            null
        }
    }

    private fun releaseTrack(track: AudioTrack?) {
        if (track == null) return
        try {
            track.pause()
            track.flush()
            track.release()
        } catch (_: IllegalStateException) {
            // Already released by a route change.
        }
    }
}

internal fun audioAttributesFor(streamType: Int): AudioAttributes {
    val usage = when (streamType) {
        AudioManager.STREAM_ALARM -> AudioAttributes.USAGE_ALARM
        AudioManager.STREAM_NOTIFICATION -> AudioAttributes.USAGE_NOTIFICATION
        AudioManager.STREAM_RING -> AudioAttributes.USAGE_NOTIFICATION_RINGTONE
        AudioManager.STREAM_VOICE_CALL -> AudioAttributes.USAGE_VOICE_COMMUNICATION
        AudioManager.STREAM_SYSTEM -> AudioAttributes.USAGE_ASSISTANCE_SONIFICATION
        else -> AudioAttributes.USAGE_MEDIA
    }
    val contentType = if (streamType == AudioManager.STREAM_MUSIC) {
        AudioAttributes.CONTENT_TYPE_SPEECH
    } else {
        AudioAttributes.CONTENT_TYPE_SONIFICATION
    }
    return AudioAttributes.Builder()
        .setUsage(usage)
        .setContentType(contentType)
        .build()
}

private const val SAMPLE_RATE = 48_000
private const val SILENCE_CHUNK_BYTES = 2_048
private const val POLL_MS = 20L
private const val READY_TIMEOUT_MS = 1_000L
private const val JOIN_MS = 500L
