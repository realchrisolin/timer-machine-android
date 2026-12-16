package xyz.aprildown.timer.presentation.stream

/**
 * Which countdown word to speak for one timer sample.
 *
 * The word is the second the clock is showing. A sample that jumps ahead does
 * not replay the seconds it skipped: those words would play in a burst and
 * would no longer match the clock. A repeated sample of the same second
 * returns nothing.
 */
internal class CountCuePlanner(
    private val count: Int,
    private val countUp: Boolean,
    private val totalMillis: Long,
) {
    private var previousGate: Long? = null
    private var warmed = false

    fun onNewTime(newTimeMillis: Long): CountCue {
        val gate = if (countUp) {
            (totalMillis - newTimeMillis) / 1000L
        } else {
            newTimeMillis / 1000L
        }
        val previous = previousGate
        if (previous == gate) return CountCue.NONE
        previousGate = gate

        val preload = !warmed && gate <= count + 1L
        if (preload) warmed = true

        return CountCue(preload = preload, spoken = spokenSeconds(previous, gate))
    }

    private fun spokenSeconds(previous: Long?, gate: Long): List<String> {
        if (count <= 0 || gate < 1L || gate > count.toLong() || previous == gate) {
            return emptyList()
        }
        val value = if (countUp) totalMillis / 1000L - gate else gate
        if (value < 0L) return emptyList()
        return listOf(value.toString())
    }
}

internal data class CountCue(
    val preload: Boolean,
    val spoken: List<String>,
) {
    companion object {
        val NONE = CountCue(preload = false, spoken = emptyList())
    }
}
