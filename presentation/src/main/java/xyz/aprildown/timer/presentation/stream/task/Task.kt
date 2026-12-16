package xyz.aprildown.timer.presentation.stream.task

import androidx.annotation.CallSuper
import xyz.aprildown.timer.presentation.stream.StreamState

internal abstract class Task(protected val master: TaskMaster) {

    private val tickListeners = mutableListOf<TickListener>()

    var taskState: StreamState =
        StreamState.RESET
        internal set
    open val currentTime: Long = 0L

    fun addTickListener(listener: TickListener) {
        tickListeners.add(listener)
    }

    protected fun tick() {
        tickListeners.forEach { it.onNewTime(currentTime) }
    }

    @CallSuper
    open fun start() {
        taskState = StreamState.RUNNING
    }

    @CallSuper
    open fun pause() {
        taskState = StreamState.PAUSED
    }

    @CallSuper
    open fun forceStop() {
        taskState = StreamState.RESET
    }

    /**
     * @param add True to add amount to the current time. False to set current time to amount
     */
    abstract fun adjust(amount: Long, add: Boolean)

    /**
     * Starts a clock that was waiting for a voice prompt. No-op once the clock
     * is running, or when this step has no prompt to wait for.
     */
    open fun releaseDeferredClock() = Unit
}
