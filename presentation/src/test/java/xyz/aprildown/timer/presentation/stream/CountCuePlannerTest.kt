package xyz.aprildown.timer.presentation.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CountCuePlannerTest {

    @Test
    fun speaksTheLastSecondsOnceEach() {
        val planner = CountCuePlanner(count = 3, countUp = false, totalMillis = 10_000L)
        assertEquals(emptyList<String>(), planner.onNewTime(10_000L).spoken)
        assertEquals(emptyList<String>(), planner.onNewTime(4_000L).spoken)
        assertTrue(planner.onNewTime(4_000L).let { it == CountCue.NONE })
        assertEquals(listOf("3"), planner.onNewTime(3_000L).spoken)
        assertEquals(listOf("2"), planner.onNewTime(2_000L).spoken)
        assertEquals(listOf("1"), planner.onNewTime(1_000L).spoken)
        assertEquals(emptyList<String>(), planner.onNewTime(0L).spoken)
    }

    @Test
    fun aSkippedSampleSpeaksEveryCrossedSecond() {
        val planner = CountCuePlanner(count = 5, countUp = false, totalMillis = 10_000L)
        planner.onNewTime(6_000L)
        assertEquals(listOf("5", "4", "3"), planner.onNewTime(3_000L).spoken)
    }

    @Test
    fun theFirstSampleInsideTheWindowCatchesUp() {
        val planner = CountCuePlanner(count = 3, countUp = false, totalMillis = 10_000L)
        assertEquals(listOf("3", "2", "1"), planner.onNewTime(1_000L).spoken)
    }

    @Test
    fun duplicateSecondDoesNotSpeakAgain() {
        val planner = CountCuePlanner(count = 3, countUp = false, totalMillis = 10_000L)
        assertEquals(listOf("3"), planner.onNewTime(3_000L).spoken)
        val again = planner.onNewTime(3_400L)
        assertFalse(again.preload)
        assertEquals(emptyList<String>(), again.spoken)
    }

    @Test
    fun preloadsOneSecondBeforeTheCount() {
        val planner = CountCuePlanner(count = 3, countUp = false, totalMillis = 10_000L)
        assertFalse(planner.onNewTime(5_000L).preload)
        assertTrue(planner.onNewTime(4_000L).preload)
        assertFalse(planner.onNewTime(3_000L).preload)
    }

    @Test
    fun countUpSpeaksElapsedSecondsInsideTheWindow() {
        val planner = CountCuePlanner(count = 3, countUp = true, totalMillis = 10_000L)
        assertEquals(emptyList<String>(), planner.onNewTime(6_000L).spoken)
        assertEquals(listOf("7", "8"), planner.onNewTime(8_000L).spoken)
        assertEquals(listOf("9"), planner.onNewTime(9_000L).spoken)
    }
}
