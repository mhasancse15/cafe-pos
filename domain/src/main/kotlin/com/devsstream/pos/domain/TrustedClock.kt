package com.devsstream.pos.domain

import java.time.Instant

/** Time since boot. It ignores changes to the phone's clock and restarts from 0 on reboot. */
interface MonotonicClock {
    fun elapsedMillis(): Long

    /** Changes on every reboot. */
    fun bootId(): Int
}

/** One saved pair: "when the monotonic clock said [elapsedMillis], the server said [serverMillis]". */
data class TimeAnchor(
    val serverMillis: Long,
    val elapsedMillis: Long,
    val bootId: Int,
    /** False when the anchor is an estimate made after a reboot, not a server response. */
    val verified: Boolean,
)

interface TimeAnchorStore {
    fun load(): TimeAnchor?
    fun save(anchor: TimeAnchor)
}

data class TrustedTime(val instant: Instant, val verified: Boolean)

/** Server time without a network. See D1 in DECISIONS.md. */
class TrustedClock(private val monotonic: MonotonicClock, private val store: TimeAnchorStore) {

    /** Call with the serverTime of every response, as soon as it arrives. */
    @Synchronized
    fun sync(serverTime: Instant) {
        store.save(
            TimeAnchor(serverTime.toEpochMilli(), monotonic.elapsedMillis(), monotonic.bootId(), verified = true)
        )
    }

    /** Null only when this install has never reached the server. */
    @Synchronized
    fun now(): TrustedTime? {
        val saved = store.load() ?: return null
        val anchor = if (saved.bootId == monotonic.bootId()) saved else anchorAfterReboot(saved)
        val elapsed = monotonic.elapsedMillis() - anchor.elapsedMillis
        return TrustedTime(Instant.ofEpochMilli(anchor.serverMillis + elapsed), anchor.verified)
    }

    /**
     * Moves the anchor forward to now. Done regularly so that after a reboot the estimate
     * starts from a recent time.
     */
    @Synchronized
    fun checkpoint() {
        val now = now() ?: return
        store.save(
            TimeAnchor(now.instant.toEpochMilli(), monotonic.elapsedMillis(), monotonic.bootId(), now.verified)
        )
    }

    /** At least the last time we saw, plus the time since boot. The time spent off is unknown. */
    private fun anchorAfterReboot(saved: TimeAnchor): TimeAnchor =
        TimeAnchor(saved.serverMillis, elapsedMillis = 0, monotonic.bootId(), verified = false)
            .also(store::save)
}
