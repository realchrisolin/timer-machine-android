package xyz.aprildown.timer.presentation.stream.task

import android.os.SystemClock
import xyz.aprildown.timer.presentation.stream.StreamState

internal class CountDownTimerTask(
    master: TaskMaster,
    countDownTime: Long,
    deferClock: Boolean = false,
    private val poster: DelayedPoster = MainThreadPoster(),
    now: () -> Long = { SystemClock.elapsedRealtime() },
) : Task(master) {
    private val clock = SecondClock(poster, now) { shown ->
        displayed = shown
        master.onTick(this, currentTime)
        tick()
    }
    private var exactRemaining = countDownTime
    private var displayed = displayedRemainingMillis(countDownTime)
    private var clockReleased = !deferClock
    private val heldPublish = Runnable {
        if (clockReleased || !taskState.isRunning) return@Runnable
        master.onTick(this, currentTime)
    }

    override val currentTime: Long get() = displayed

    override fun start() {
        super.start()
        if (!clockReleased) {
            // Show the full step while the name is spoken. Cue listeners stay
            // quiet until the clock itself starts.
            poster.post(heldPublish)
            return
        }
        clock.start(exactRemaining, onFinish = ::finish)
    }

    override fun releaseDeferredClock() {
        if (clockReleased || !taskState.isRunning) return
        clockReleased = true
        poster.removeCallbacks(heldPublish)
        clock.start(exactRemaining, onFinish = ::finish)
    }

    override fun pause() {
        if (clockReleased) {
            exactRemaining = clock.pause()
            displayed = displayedRemainingMillis(exactRemaining)
        }
        poster.removeCallbacks(heldPublish)
        super.pause()
    }

    override fun forceStop() {
        poster.removeCallbacks(heldPublish)
        clock.cancel()
        super.forceStop()
    }

    override fun adjust(amount: Long, add: Boolean) {
        val base = if (taskState.isRunning && clockReleased) clock.remaining() else exactRemaining
        exactRemaining = (if (add) base + amount else amount).coerceAtLeast(0L)
        displayed = displayedRemainingMillis(exactRemaining)
        if (taskState.isRunning && clockReleased) {
            clock.start(exactRemaining, onFinish = ::finish)
        }
        master.onTick(this, currentTime)
        if (clockReleased) tick()
    }

    private fun finish() {
        exactRemaining = 0L
        displayed = 0L
        taskState = StreamState.RESET
        master.onTaskDone(this)
    }
}
