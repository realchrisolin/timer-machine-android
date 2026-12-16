package xyz.aprildown.timer.presentation.stream.task

import android.os.SystemClock

/**
 * You must call [TaskManager.interfere] to move on.
 */
internal class StopwatchTask(
    master: TaskMaster,
    deferClock: Boolean = false,
    private val poster: DelayedPoster = MainThreadPoster(),
    now: () -> Long = { SystemClock.elapsedRealtime() },
) : Task(master) {
    private val clock = ElapsedClock(poster, now) { shown ->
        displayed = shown
        master.onTick(this, currentTime)
        tick()
    }
    private var exactElapsed = 0L
    private var displayed = 0L
    private var clockReleased = !deferClock
    private val heldPublish = Runnable {
        if (clockReleased || !taskState.isRunning) return@Runnable
        master.onTick(this, currentTime)
    }

    override val currentTime: Long get() = displayed

    override fun start() {
        super.start()
        if (!clockReleased) {
            poster.post(heldPublish)
            return
        }
        clock.start(exactElapsed)
    }

    override fun releaseDeferredClock() {
        if (clockReleased || !taskState.isRunning) return
        clockReleased = true
        poster.removeCallbacks(heldPublish)
        clock.start(exactElapsed)
    }

    override fun pause() {
        if (clockReleased) {
            exactElapsed = clock.pause()
            displayed = exactElapsed / 1000L * 1000L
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
        val base = if (taskState.isRunning && clockReleased) clock.elapsed() else exactElapsed
        exactElapsed = (if (add) base + amount else amount).coerceAtLeast(0L)
        displayed = exactElapsed / 1000L * 1000L
        if (taskState.isRunning && clockReleased) {
            clock.start(exactElapsed)
        }
        master.onTick(this, currentTime)
        if (clockReleased) tick()
    }
}
