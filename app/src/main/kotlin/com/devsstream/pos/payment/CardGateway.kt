package com.devsstream.pos.payment

import com.devsstream.terminal.LegacyCardTerminal
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

sealed interface CardResult {
    /** [authCode] is null when we learned about the approval from queryStatus. */
    data class Approved(val authCode: String?) : CardResult
    data class Declined(val reason: String) : CardResult

    /** The money may have been taken. Never charge again for this ref. */
    data object Unknown : CardResult
}

/** Turns the callback SDK into suspend functions. See C2 in DECISIONS.md. */
class CardGateway(
    private val terminal: LegacyCardTerminal,
    private val timeoutMillis: Long = 15_000,
) {
    /** Call at most once per [ref], and only after the ref has been saved. */
    suspend fun charge(amount: Long, ref: String): CardResult {
        val result = CompletableDeferred<CardResult>()
        // complete() keeps the first result and ignores the rest, from any thread, also after
        // the waiting coroutine was cancelled.
        terminal.charge(amount, ref, object : LegacyCardTerminal.Callback {
            override fun onApproved(authCode: String) {
                result.complete(CardResult.Approved(authCode))
            }

            override fun onDeclined(reason: String) {
                result.complete(CardResult.Declined(reason))
            }
        })
        return withTimeoutOrNull(timeoutMillis) { result.await() } ?: query(ref)
    }

    /** Never charges. */
    fun query(ref: String): CardResult = when (terminal.queryStatus(ref)) {
        "APPROVED" -> CardResult.Approved(authCode = null)
        "DECLINED" -> CardResult.Declined("DECLINED")
        else -> CardResult.Unknown
    }
}
