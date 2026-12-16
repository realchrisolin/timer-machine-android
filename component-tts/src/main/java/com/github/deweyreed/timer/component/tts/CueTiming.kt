package com.github.deweyreed.timer.component.tts

import java.util.concurrent.ConcurrentHashMap

/**
 * Index of the queued cue that should play.
 * A cue that has already waited longer than [lateAfterMs] is dropped when a
 * newer cue is waiting behind it. The newest cue is kept even if it is late.
 * Returns -1 when [queued] is empty.
 */
/**
 * A route that has been idle longer than [warmForMs] clips the start of the
 * next utterance while it opens. [lastAudibleAtMs] is 0 before anything has
 * played.
 */
internal fun outputIsCold(nowMs: Long, lastAudibleAtMs: Long, warmForMs: Long): Boolean {
    if (lastAudibleAtMs <= 0L) return true
    return nowMs - lastAudibleAtMs > warmForMs
}

internal fun <T> firstCueToPlay(
    now: Long,
    queued: List<T>,
    lateAfterMs: Long = 1_000L,
    enqueuedAt: (T) -> Long,
): Int {
    if (queued.isEmpty()) return -1
    var index = 0
    while (index < queued.lastIndex && now - enqueuedAt(queued[index]) > lateAfterMs) {
        index++
    }
    return index
}

internal object SpeechDurationCache {
    private val durations = ConcurrentHashMap<String, Long>()

    fun durationOf(key: String, load: () -> Long): Long {
        durations[key]?.let { return it }
        val loaded = load()
        if (loaded > 0L) durations[key] = loaded
        return loaded
    }
}
