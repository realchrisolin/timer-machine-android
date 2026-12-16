package xyz.aprildown.timer.presentation.stream.task

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeferredClockTest {

    @Test
    fun voiceHoldsTheCountdownUntilThePromptFinishes() {
        val harness = Harness()
        val cues = mutableListOf<Long>()
        val task = CountDownTimerTask(
            master = harness.master,
            countDownTime = 5_000L,
            deferClock = true,
            poster = harness.poster,
            now = harness::now,
        )
        task.addTickListener(object : TickListener {
            override fun onNewTime(newTime: Long) {
                cues += newTime
            }
        })

        task.start()
        harness.drain()

        assertEquals(listOf(5_000L), harness.master.ticks)
        assertTrue(cues.isEmpty())
        assertNull(harness.poster.nextDelay())

        task.releaseDeferredClock()
        harness.drain()

        assertEquals(listOf(5_000L), cues)
        harness.advance(1_000L)
        assertEquals(listOf(5_000L, 4_000L), cues)
    }

    @Test
    fun pausingDuringThePromptDoesNotSpendTheStep() {
        val harness = Harness()
        val cues = mutableListOf<Long>()
        val task = CountDownTimerTask(
            master = harness.master,
            countDownTime = 5_000L,
            deferClock = true,
            poster = harness.poster,
            now = harness::now,
        )
        task.addTickListener(object : TickListener {
            override fun onNewTime(newTime: Long) {
                cues += newTime
            }
        })

        task.start()
        harness.drain()
        task.pause()

        assertEquals(5_000L, task.currentTime)
        task.releaseDeferredClock()
        harness.drain()
        assertTrue(cues.isEmpty())

        task.start()
        harness.drain()
        assertTrue(cues.isEmpty())
        assertEquals(5_000L, task.currentTime)
    }

    @Test
    fun aStepWithoutVoiceStartsCountingImmediately() {
        val harness = Harness()
        val cues = mutableListOf<Long>()
        val task = CountDownTimerTask(
            master = harness.master,
            countDownTime = 5_000L,
            poster = harness.poster,
            now = harness::now,
        )
        task.addTickListener(object : TickListener {
            override fun onNewTime(newTime: Long) {
                cues += newTime
            }
        })

        task.start()
        harness.drain()

        assertEquals(listOf(5_000L), cues)
    }

    private class Harness {
        var now = 0L
        val master = RecordingMaster()
        val poster = ManualPoster { now }

        fun drain() = poster.drain(now)

        fun advance(ms: Long) {
            now += ms
            poster.drain(now)
        }
    }

    private class RecordingMaster : TaskMaster {
        val ticks = mutableListOf<Long>()

        override fun onTick(task: Task, time: Long) {
            ticks += time
        }

        override fun onTaskDone(task: Task) = Unit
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
    }
}
