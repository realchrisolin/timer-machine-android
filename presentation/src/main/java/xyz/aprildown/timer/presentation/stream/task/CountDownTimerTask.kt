package xyz.aprildown.timer.presentation.stream.task

import xyz.aprildown.timer.presentation.stream.StreamState

internal class CountDownTimerTask(master: TaskMaster, countDownTime: Long) : Task(master) {
    private val clock = SecondClock { shown ->
        displayed = shown
        master.onTick(this, currentTime)
        tick()
    }
    private var exactRemaining = countDownTime
    private var displayed = displayedRemainingMillis(countDownTime)

    override val currentTime: Long get() = displayed

    override fun start() {
        super.start()
        clock.start(exactRemaining, onFinish = ::finish)
    }

    override fun pause() {
        exactRemaining = clock.pause()
        displayed = displayedRemainingMillis(exactRemaining)
        super.pause()
    }

    override fun forceStop() {
        clock.cancel()
        super.forceStop()
    }

    override fun adjust(amount: Long, add: Boolean) {
        val base = if (taskState.isRunning) clock.remaining() else exactRemaining
        exactRemaining = (if (add) base + amount else amount).coerceAtLeast(0L)
        displayed = displayedRemainingMillis(exactRemaining)
        if (taskState.isRunning) {
            clock.start(exactRemaining, onFinish = ::finish)
        }
        master.onTick(this, currentTime)
        tick()
    }

    private fun finish() {
        exactRemaining = 0L
        displayed = 0L
        taskState = StreamState.RESET
        master.onTaskDone(this)
    }
}
