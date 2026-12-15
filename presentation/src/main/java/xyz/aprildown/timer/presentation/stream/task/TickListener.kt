package xyz.aprildown.timer.presentation.stream.task

internal interface TickListener {
    /**
     * [newTime] is a whole number of milliseconds. A second is delivered once.
     * A repeated callback for the same second should be ignored.
     */
    fun onNewTime(newTime: Long)
}
