package com.github.deweyreed.timer.component.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CueTimingTest {

    @Test
    fun dropsALateCueWhenANewerOneIsWaiting() {
        val queuedAt = listOf(0L, 10L, 20L)
        assertEquals(
            2,
            firstCueToPlay(now = 2_000L, queued = queuedAt) { it },
        )
    }

    @Test
    fun keepsAFreshQueueInOrder() {
        val queuedAt = listOf(1_500L, 1_600L)
        assertEquals(
            0,
            firstCueToPlay(now = 1_700L, queued = queuedAt) { it },
        )
    }

    @Test
    fun aRouteThatHasNotPlayedIsCold() {
        assertTrue(outputIsCold(nowMs = 5_000L, lastAudibleAtMs = 0L, warmForMs = 2_500L))
    }

    @Test
    fun aRouteStaysWarmThroughTheFollowingSecond() {
        assertFalse(outputIsCold(nowMs = 3_500L, lastAudibleAtMs = 1_000L, warmForMs = 2_500L))
    }

    @Test
    fun aRouteGoesColdOnceTheWarmWindowHasPassed() {
        assertTrue(outputIsCold(nowMs = 3_501L, lastAudibleAtMs = 1_000L, warmForMs = 2_500L))
    }

    @Test
    fun keepsTheOnlyCueEvenWhenItIsLate() {
        assertEquals(0, firstCueToPlay(now = 5_000L, queued = listOf(0L)) { it })
        assertEquals(-1, firstCueToPlay(now = 0L, queued = emptyList<Long>()) { it })
    }
}
