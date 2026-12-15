package xyz.aprildown.timer.presentation.stream

/**
 * Which countdown words to speak for one timer sample.
 *
 * [onNewTime] may jump ahead by more than one second. Every second inside the
 * count window that the jump crossed is returned, in order, and a repeated
 * sample of the same second returns nothing.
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
        if (count <= 0) return emptyList()
        val from = when {
            previous == null -> if (gate <= count) count.toLong() else return emptyList()
            gate > count && previous > count -> return emptyList()
            else -> minOf(previous - 1, count.toLong())
        }
        val spoken = mutableListOf<String>()
        var second = from
        val end = gate.coerceAtLeast(1L)
        while (second >= end && second >= 1L) {
            if (second <= count) {
                val value = if (countUp) totalMillis / 1000L - second else second
                if (value >= 0L) spoken += value.toString()
            }
            second--
        }
        return spoken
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
