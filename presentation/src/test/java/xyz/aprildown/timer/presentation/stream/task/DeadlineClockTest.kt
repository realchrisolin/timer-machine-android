package xyz.aprildown.timer.presentation.stream.task

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeadlineClockTest {

    @Test
    fun displayedSecondStaysUpUntilThatSecondHasElapsed() {
        assertEquals(10_000L, displayedRemainingMillis(10_000L))
        assertEquals(10_000L, displayedRemainingMillis(9_001L))
        assertEquals(9_000L, displayedRemainingMillis(9_000L))
        assertEquals(9_000L, displayedRemainingMillis(8_500L))
        assertEquals(1_000L, displayedRemainingMillis(1L))
        assertEquals(0L, displayedRemainingMillis(0L))
    }

    @Test
    fun nextWakeIsTheNextWholeSecondBoundary() {
        assertEquals(1_000L, millisUntilDisplayChange(10_000L))
        assertEquals(500L, millisUntilDisplayChange(2_500L))
        assertEquals(1L, millisUntilDisplayChange(1L))
        assertEquals(0L, millisUntilDisplayChange(0L))
    }

    @Test
    fun countdownPublishesEachSecondFromTheDeadline() {
        val harness = Harness()
        var finished = false
        val clock = SecondClock(harness.poster, harness::now) { harness.shown += it }
        clock.start(3_000L) { finished = true }

        harness.drain()
        assertEquals(listOf(3_000L), harness.shown)
        assertEquals(1_000L, harness.poster.nextDelay())

        harness.advance(1_000L)
        harness.advance(1_000L)
        assertEquals(listOf(3_000L, 2_000L, 1_000L), harness.shown)
        assertFalse(finished)

        harness.advance(1_000L)
        assertTrue(finished)
        assertEquals(listOf(3_000L, 2_000L, 1_000L), harness.shown)
    }

    @Test
    fun lateWakeShowsTheTrueSecondAndKeepsTheFollowingBoundary() {
        val harness = Harness()
        val clock = SecondClock(harness.poster, harness::now) { harness.shown += it }
        clock.start(5_000L) {}
        harness.drain()
        assertEquals(listOf(5_000L), harness.shown)

        // The wake due at 1s runs at 2.6s. Seconds 4 and 3 are not both replayed:
        // 2.4s remain, which still displays as 3, and the next wake stays on the deadline.
        harness.advance(2_600L)
        assertEquals(listOf(5_000L, 3_000L), harness.shown)
        assertEquals(400L, harness.poster.nextDelay())

        harness.advance(400L)
        assertEquals(listOf(5_000L, 3_000L, 2_000L), harness.shown)
        assertEquals(1_000L, harness.poster.nextDelay())
    }

    @Test
    fun listenerWorkDoesNotMoveTheNextDeadline() {
        val harness = Harness()
        val clock = SecondClock(harness.poster, harness::now) {
            harness.shown += it
            harness.now += 400L
        }
        clock.start(4_000L) {}
        harness.drain()
        assertEquals(1_000L, harness.poster.scheduledAt())
    }

    @Test
    fun pauseReturnsTheExactRemainingTime() {
        val harness = Harness()
        val clock = SecondClock(harness.poster, harness::now) { harness.shown += it }
        clock.start(5_000L) {}
        harness.drain()
        harness.advance(1_250L)
        val left = clock.pause()
        assertEquals(3_750L, left)
        assertNull(harness.poster.nextDelay())
    }

    @Test
    fun elapsedClockTicksUpOnWholeSeconds() {
        val harness = Harness()
        val clock = ElapsedClock(harness.poster, harness::now) { harness.shown += it }
        clock.start(0L)
        harness.drain()
        assertEquals(listOf(0L), harness.shown)

        harness.advance(1_000L)
        harness.advance(1_000L)
        assertEquals(listOf(0L, 1_000L, 2_000L), harness.shown)

        val elapsed = clock.pause()
        assertEquals(2_000L, elapsed)
    }

    private class Harness {
        var now = 0L
        val shown = mutableListOf<Long>()
        val poster = ManualPoster { now }

        fun drain() = poster.drain(now)

        fun advance(ms: Long) {
            now += ms
            poster.drain(now)
        }
    }

    private class ManualPoster(
        private val now: () -> Long,
    ) : DelayedPoster {
        private class Scheduled(val at: Long, val runnable: Runnable)

        private val tasks = mutableListOf<Scheduled>()

        override fun post(runnable: Runnable) {
            tasks += Scheduled(now(), runnable)
        }

        override fun postDelayed(delayMillis: Long, runnable: Runnable) {
            tasks += Scheduled(now() + delayMillis, runnable)
        }

        override fun removeCallbacks(runnable: Runnable) {
            tasks.removeAll { it.runnable === runnable }
        }

        fun drain(time: Long) {
            while (true) {
                val index = tasks.indexOfFirst { it.at <= time }
                if (index < 0) return
                tasks.removeAt(index).runnable.run()
            }
        }

        fun nextDelay(): Long? {
            val time = now()
            return tasks.minOfOrNull { it.at - time }
        }

        fun scheduledAt(): Long = tasks.minOf { it.at }
    }
}
