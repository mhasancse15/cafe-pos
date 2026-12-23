package com.devsstream.pos

import com.devsstream.pos.data.OrderStatus
import com.devsstream.pos.data.PaymentState
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The amounts the terminal treats specially, with the real SDK and in real time: its callbacks
 * come from a real thread. A class of its own so it runs next to the other tests.
 */
@RunWith(RobolectricTestRunner::class)
class TerminalCasesTest {
    private val world = World()
    private val app = AppProcess(world)

    @Test fun `TC-11 declined card leaves the order open for another tender`() = runBlocking {
        app.catalog.refresh()
        val id = app.openOrder(tc06Lines, "DEVS10")
        val ref = app.charge(id, "1013")
        val declined = app.awaitOrder(id) { it.unresolvedCard == null }
        assertEquals(OrderStatus.OPEN, declined.order.status)
        assertEquals("INSUFFICIENT_FUNDS", declined.payments.single().declineReason)
        assertEquals(bdt("1094"), declined.remaining)
        assertNull(declined.order.receiptNo)

        app.payments.payCash(id, bdt("1094"))
        assertTrue(app.dao.order(id)!!.isPaid)
        assertEquals(1, world.terminal.attempts(ref))
    }

    @Test fun `TC-12 lost callback is settled by the status after 15 s`() = runBlocking {
        val id = app.openPayable("1077")
        val start = System.nanoTime()
        val ref = app.charge(id, "1077")
        val paid = app.awaitOrder(id) { it.isPaid }
        val seconds = (System.nanoTime() - start) / 1e9
        assertTrue("took $seconds s", seconds >= 14.9)
        assertEquals(PaymentState.APPROVED, paid.payments.single().state)
        assertEquals(1, world.terminal.attempts(ref))
    }

    @Test fun `TC-13 two callbacks make one payment and one order`() = runBlocking {
        val id = app.openPayable("1055")
        val ref = app.charge(id, "1055")
        app.awaitOrder(id) { it.isPaid }
        delay(1_500) // the second callback comes one second after the first
        val sale = app.sales().single()
        assertEquals(1, sale.payments.size)
        assertEquals("T1-20261120-0007", sale.order.receiptNo)
        assertEquals(1, world.terminal.attempts(ref))
    }
}
