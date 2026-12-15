package xyz.aprildown.timer.presentation.stream.task

import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * Remaining time shown to the user, in whole milliseconds.
 * Second N stays up until fewer than N seconds remain. Truncating with
 * [Long.div] alone would drop the opening second after the first millisecond,
 * and rounding to the nearest second skips a label when a callback is a few
 * hundred milliseconds early or late.
 */
internal fun displayedRemainingMillis(remainingMillis: Long): Long {
    if (remainingMillis <= 0L) return 0L
    return ((remainingMillis + 999L) / 1000L) * 1000L
}

/** How long until [displayedRemainingMillis] decreases. Never zero while time remains. */
internal fun millisUntilDisplayChange(remainingMillis: Long): Long {
    if (remainingMillis <= 0L) return 0L
    val intoSecond = remainingMillis % 1000L
    return if (intoSecond == 0L) 1000L else intoSecond
}

internal interface DelayedPoster {
    fun post(runnable: Runnable)
    fun postDelayed(delayMillis: Long, runnable: Runnable)
    fun removeCallbacks(runnable: Runnable)
}

internal class MainThreadPoster : DelayedPoster {
    private val handler = Handler(Looper.getMainLooper())

    override fun post(runnable: Runnable) {
        handler.post(runnable)
    }

    override fun postDelayed(delayMillis: Long, runnable: Runnable) {
        handler.postDelayed(runnable, delayMillis)
    }

    override fun removeCallbacks(runnable: Runnable) {
        handler.removeCallbacks(runnable)
    }
}

/**
 * Wakes on whole-second boundaries of a countdown that ends at a fixed
 * [SystemClock.elapsedRealtime] deadline. The next wake is posted before
 * [onSecond] runs, so listener work cannot shrink or skip the interval.
 * A late wake publishes the current second once. It does not replay the
 * seconds it missed. Callers that need every crossed second keep their own
 * cursor.
 */
internal class SecondClock(
    private val poster: DelayedPoster = MainThreadPoster(),
    private val now: () -> Long = { SystemClock.elapsedRealtime() },
    private val onSecond: (Long) -> Unit,
) {
    private var endAt = 0L
    private var running = false
    private var lastShown = Long.MIN_VALUE
    private var onFinish: (() -> Unit)? = null
    private val tick = Runnable { onClock() }

    fun start(remainingMillis: Long, onFinish: () -> Unit) {
        cancel()
        this.onFinish = onFinish
        endAt = now() + remainingMillis.coerceAtLeast(0L)
        running = true
        lastShown = Long.MIN_VALUE
        // Posted, not run inline, so the caller can finish step setup before the first cue.
        poster.post(tick)
    }

    fun remaining(): Long = (endAt - now()).coerceAtLeast(0L)

    fun pause(): Long {
        val left = remaining()
        cancel()
        return left
    }

    fun cancel() {
        running = false
        poster.removeCallbacks(tick)
    }

    private fun onClock() {
        if (!running) return
        val left = remaining()
        if (left <= 0L) {
            running = false
            val finish = onFinish
            onFinish = null
            finish?.invoke()
            return
        }
        poster.postDelayed(millisUntilDisplayChange(left), tick)
        val shown = displayedRemainingMillis(left)
        if (shown == lastShown) return
        lastShown = shown
        onSecond(shown)
    }
}

/**
 * Counts up from an accumulated elapsed time. Ticks land on whole seconds of
 * that elapsed time, and a late wake does not move the seconds that follow.
 */
internal class ElapsedClock(
    private val poster: DelayedPoster = MainThreadPoster(),
    private val now: () -> Long = { SystemClock.elapsedRealtime() },
    private val onSecond: (Long) -> Unit,
) {
    private var accumulated = 0L
    private var segmentStart = 0L
    private var running = false
    private var lastShown = Long.MIN_VALUE
    private val tick = Runnable { onClock() }

    fun start(alreadyElapsed: Long) {
        cancel()
        accumulated = alreadyElapsed.coerceAtLeast(0L)
        segmentStart = now()
        running = true
        lastShown = Long.MIN_VALUE
        poster.post(tick)
    }

    fun elapsed(): Long {
        if (!running) return accumulated
        return accumulated + (now() - segmentStart)
    }

    fun pause(): Long {
        val total = elapsed()
        cancel()
        accumulated = total
        return total
    }

    fun cancel() {
        running = false
        poster.removeCallbacks(tick)
    }

    private fun onClock() {
        if (!running) return
        val elapsed = accumulated + (now() - segmentStart)
        val intoSecond = elapsed % 1000L
        val delay = if (intoSecond == 0L) 1000L else 1000L - intoSecond
        poster.postDelayed(delay, tick)
        val shown = elapsed / 1000L * 1000L
        if (shown == lastShown) return
        lastShown = shown
        onSecond(shown)
    }
}
