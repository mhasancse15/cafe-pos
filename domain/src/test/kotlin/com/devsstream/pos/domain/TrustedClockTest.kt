package com.devsstream.pos.domain

import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrustedClockTest {
    private class FakeMonotonic(var elapsed: Long = 5_000, var boot: Int = 1) : MonotonicClock {
        override fun elapsedMillis() = elapsed
        override fun bootId() = boot
    }

    private class MemoryStore : TimeAnchorStore {
        var anchor: TimeAnchor? = null
        override fun load() = anchor
        override fun save(anchor: TimeAnchor) { this.anchor = anchor }
    }

    private val monotonic = FakeMonotonic()
    private val store = MemoryStore()
    private val clock = TrustedClock(monotonic, store)
    private val start = at("2026-11-20T15:30:00")

    @Test fun `unknown before the first response`() = assertNull(clock.now())

    @Test fun `advances with elapsed time only`() {
        clock.sync(start)
        monotonic.elapsed += 60_000
        assertEquals(TrustedTime(start.plusSeconds(60), verified = true), clock.now())
    }

    @Test fun `survives an app restart`() {
        clock.sync(start)
        monotonic.elapsed += 10_000
        assertEquals(start.plusSeconds(10), TrustedClock(monotonic, store).now()?.instant)
    }

    @Test fun `after a reboot it continues from the last checkpoint and says so`() {
        clock.sync(start)
        monotonic.elapsed += Duration.ofHours(2).toMillis()
        clock.checkpoint()

        monotonic.boot = 2
        monotonic.elapsed = 30_000
        val now = clock.now()!!
        assertEquals(start.plus(Duration.ofHours(2)).plusSeconds(30), now.instant)
        assertFalse(now.verified)

        clock.sync(start.plus(Duration.ofHours(9)))
        assertTrue(clock.now()!!.verified)
    }

    @Test fun `repeated reads and checkpoints after a reboot do not drift`() {
        clock.sync(start)
        monotonic.boot = 2
        monotonic.elapsed = 30_000
        repeat(3) { clock.now(); clock.checkpoint() }
        assertEquals(start.plusSeconds(30), clock.now()?.instant)
        assertFalse(clock.now()!!.verified)
    }

    @Test fun `business day is the Dhaka day`() {
        assertEquals("2026-11-20", at("2026-11-20T00:00:00").businessDay().toString()) // 19 Nov in UTC
        assertEquals("2026-11-20", at("2026-11-20T23:59:59").businessDay().toString())
    }
}
