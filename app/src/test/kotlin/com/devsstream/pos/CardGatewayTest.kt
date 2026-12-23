package com.devsstream.pos

import com.devsstream.pos.payment.CardGateway
import com.devsstream.pos.payment.CardResult
import com.devsstream.terminal.LegacyCardTerminal
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** Checkpoint C2, cases (a) to (d). */
@OptIn(ExperimentalCoroutinesApi::class)
class CardGatewayTest {
    private val callback = slot<LegacyCardTerminal.Callback>()
    private val terminal = mockk<LegacyCardTerminal> {
        every { charge(any(), any(), capture(callback)) } returns Unit
    }
    private val gateway = CardGateway(terminal)

    @Test fun `a - one callback`() = runTest {
        val result = async { gateway.charge(100, "ref") }
        runCurrent()
        callback.captured.onDeclined("INSUFFICIENT_FUNDS")
        assertEquals(CardResult.Declined("INSUFFICIENT_FUNDS"), result.await())
        verify(exactly = 0) { terminal.queryStatus(any()) }
    }

    @Test fun `b - only the first of two callbacks counts`() = runTest {
        val result = async { gateway.charge(100, "ref") }
        runCurrent()
        callback.captured.onApproved("AUTH-1")
        callback.captured.onApproved("AUTH-2")
        assertEquals(CardResult.Approved("AUTH-1"), result.await())
        callback.captured.onApproved("AUTH-3") // and one after we returned
    }

    @Test fun `c - no callback asks for the status after 15 seconds`() = runTest {
        val expected = mapOf(
            "APPROVED" to CardResult.Approved(null),
            "DECLINED" to CardResult.Declined("DECLINED"),
            "NOT_FOUND" to CardResult.Unknown,
        )
        expected.forEach { (status, result) ->
            every { terminal.queryStatus("ref") } returns status
            val start = currentTime
            assertEquals(result, gateway.charge(100, "ref"))
            assertEquals(15_000, currentTime - start)
        }
    }

    @Test fun `d - a callback after cancellation is harmless`() = runTest {
        val result = async { gateway.charge(100, "ref") }
        runCurrent()
        result.cancelAndJoin()
        callback.captured.onApproved("AUTH-1")
        verify(exactly = 1) { terminal.charge(any(), any(), any()) }
    }
}
