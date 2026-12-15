package com.github.deweyreed.timer.component.tts

import java.util.concurrent.ConcurrentHashMap

/**
 * Index of the queued cue that should play.
 * A cue that has already waited longer than [lateAfterMs] is dropped when a
 * newer cue is waiting behind it. The newest cue is kept even if it is late.
 * Returns -1 when [queued] is empty.
 */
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
