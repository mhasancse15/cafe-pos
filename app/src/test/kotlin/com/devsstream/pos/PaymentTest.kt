package com.devsstream.pos

import com.devsstream.pos.data.OrderStatus
import com.devsstream.pos.data.Outcome
import com.devsstream.pos.data.PaymentState
import com.devsstream.pos.data.PaymentType
import com.devsstream.terminal.LegacyCardTerminal
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Tenders, recovery after a kill, and guards. See [TerminalCasesTest] for the odd callbacks. */
@RunWith(RobolectricTestRunner::class)
class PaymentTest {
    private val world = World()
    private val app = AppProcess(world)

    private suspend fun openTc06(): String {
        app.catalog.refresh()
        return app.openOrder(tc06Lines, "DEVS10")
    }

    @Test fun `TC-09 a wrong phone clock changes neither the price nor the day`() = runBlocking {
        val id = openTc06()
        assertEquals(Outcome.Ok(Unit), app.payments.payCash(id, bdt("1100")))
        val order = app.dao.order(id)!!.order
        assertEquals(bdt("1094"), order.payable)
        assertEquals("2026-11-20", order.businessDay)
        assertEquals("T1-20261120-0007", order.receiptNo) // the six seed orders come first
    }

    @Test fun `TC-10 card 600 then cash 500 gives change 6`() = runBlocking {
        val id = openTc06()
        val ref = app.charge(id, "600")
        val partly = app.awaitOrder(id) { it.unresolvedCard == null }
        assertEquals(OrderStatus.OPEN, partly.order.status)
        assertEquals(bdt("494"), partly.remaining)

        assertTrue(app.payments.payCash(id, bdt("493")) is Outcome.Rejected)
        app.payments.payCash(id, bdt("500"))

        val paid = app.sales().single()
        assertEquals(OrderStatus.PENDING, paid.order.status)
        assertEquals(2, paid.payments.size)
        val cash = paid.payments.single { it.type == PaymentType.CASH }
        assertEquals(bdt("494"), cash.amount)
        assertEquals(bdt("6"), cash.change)
        assertEquals(1, world.terminal.attempts(ref))
    }

    @Test fun `TC-17 killed while waiting - the relaunch asks the terminal and does not charge`() = runBlocking {
        app.catalog.refresh()
        val id = app.openOrder(tc06Lines, "DEVS10")
        val ref = app.charge(id, "1094")
        app.kill()

        val relaunched = AppProcess(world)
        val paid = relaunched.awaitOrder(id) { it.isPaid }
        assertEquals(bdt("1094"), paid.paid)
        assertEquals(1, paid.payments.size)
        assertEquals(1, world.terminal.attempts(ref))
    }

    @Test fun `TC-17 the terminal forgot the ref - the cashier decides and nothing is charged`() = runBlocking {
        val id = openTc06()
        app.charge(id, "1094")
        app.kill()

        // The simulated terminal lives in our process, so a real kill also clears its memory.
        val emptyTerminal = LegacyCardTerminal()
        val relaunched = AppProcess(world, emptyTerminal)
        val unknown = relaunched.awaitOrder(id) { it.unresolvedCard?.state == PaymentState.UNKNOWN }
        val ref = unknown.unresolvedCard!!.ref
        assertTrue(relaunched.payments.payCash(id, bdt("2000")) is Outcome.Rejected)
        assertTrue(relaunched.payments.chargeCard(id, bdt("1094")) is Outcome.Rejected)
        assertTrue(relaunched.orders.cancel(id) is Outcome.Rejected)

        relaunched.payments.resolveFromSlip(ref, approved = true)
        assertTrue(relaunched.dao.order(id)!!.isPaid)
        assertEquals(0, emptyTerminal.attempts(ref))
        assertEquals(1, world.terminal.attempts(ref))
    }

    @Test fun `not charged according to the slip - a new attempt gets a new ref`() = runBlocking {
        val id = openTc06()
        val firstRef = (app.orders.beginCard(id, bdt("1094")) as Outcome.Ok).value // killed before app.charge()
        app.payments.recheck(firstRef)
        app.payments.resolveFromSlip(firstRef, approved = false)
        val secondRef = app.charge(id, "1094")
        app.awaitOrder(id) { it.isPaid }
        assertNotEquals(firstRef, secondRef)
        assertEquals(0, world.terminal.attempts(firstRef))
        assertEquals(1, world.terminal.attempts(secondRef))
    }

    @Test fun `double taps create one order and one charge`() = runBlocking {
        val id = openTc06()
        assertEquals(Outcome.Ok(id), app.orders.open(app.cart.current(), app.catalog.current()!!))
        app.charge(id, "600")
        assertTrue(app.payments.chargeCard(id, bdt("600")) is Outcome.Rejected)
        assertTrue(app.payments.payCash(id, bdt("2000")) is Outcome.Rejected)
        assertEquals(1, app.awaitOrder(id) { it.unresolvedCard == null }.payments.size)
    }

    @Test fun `cancel keeps the cart, and is refused after a part payment`() = runBlocking {
        val id = openTc06()
        app.orders.cancel(id)
        assertEquals(3, app.cart.current().lines.size)
        assertTrue(app.sales().isEmpty())

        val second = app.openOrder(emptyList(), "DEVS10")
        app.charge(second, "600")
        app.awaitOrder(second) { it.unresolvedCard == null }
        assertTrue(app.orders.cancel(second) is Outcome.Rejected)
    }

    @Test fun `prices are frozen when the order is opened, the day is the day it was paid`() = runBlocking {
        val lateWorld = World("2026-11-20T23:59:30")
        val late = AppProcess(lateWorld)
        late.catalog.refresh()
        val id = late.openOrder(tc06Lines)
        lateWorld.elapsed += 60_000
        late.payments.payCash(id, bdt("5000"))
        assertEquals("T1-20261121-0001", late.dao.order(id)!!.order.receiptNo)
    }
}
