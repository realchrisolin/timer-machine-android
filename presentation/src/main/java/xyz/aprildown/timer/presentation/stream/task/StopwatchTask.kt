package xyz.aprildown.timer.presentation.stream.task

/**
 * You must call [TaskManager.interfere] to move on.
 */
internal class StopwatchTask(master: TaskMaster) : Task(master) {
    private val clock = ElapsedClock { shown ->
        displayed = shown
        master.onTick(this, currentTime)
        tick()
    }
    private var exactElapsed = 0L
    private var displayed = 0L

    override val currentTime: Long get() = displayed

    override fun start() {
        super.start()
        clock.start(exactElapsed)
    }

    override fun pause() {
        exactElapsed = clock.pause()
        displayed = exactElapsed / 1000L * 1000L
        super.pause()
    }

    override fun forceStop() {
        clock.cancel()
        super.forceStop()
    }

    override fun adjust(amount: Long, add: Boolean) {
        val base = if (taskState.isRunning) clock.elapsed() else exactElapsed
        exactElapsed = (if (add) base + amount else amount).coerceAtLeast(0L)
        displayed = exactElapsed / 1000L * 1000L
        if (taskState.isRunning) {
            clock.start(exactElapsed)
        }
        master.onTick(this, currentTime)
        tick()
    }
}
