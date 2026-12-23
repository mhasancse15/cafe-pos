package com.devsstream.pos

import com.devsstream.pos.backend.FailureMode
import com.devsstream.pos.data.OrderStatus
import com.devsstream.pos.domain.OrderLine
import com.devsstream.pos.domain.Selection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SyncTest {
    private val world = World()
    private val app = AppProcess(world)
    private val brownie = OrderLine(Selection("brownie"), 1)
    private val latte = OrderLine(Selection("latte", "regular"), 1)

    private suspend fun AppProcess.statuses() = sales().map { it.order.status }

    @Test fun `TC-14 three offline sales are sent in creation order`() = runBlocking {
        app.startWithSyncedSeeds()
        world.network.online.value = false
        val ids = List(3) { app.cashSale(brownie) }

        assertFalse(app.engine.syncPending())
        assertEquals(List(3) { OrderStatus.PENDING }, app.statuses())
        assertEquals(listOf(0, 0, 0), app.sales().map { it.order.syncAttempts })

        world.network.online.value = true
        assertTrue(app.engine.syncPending())
        assertEquals(ids, world.api.orders().map { it.clientOrderId })
        assertEquals(List(3) { OrderStatus.SYNCED }, app.statuses())
        assertEquals(
            listOf("T1-20261120-0007", "T1-20261120-0008", "T1-20261120-0009"),
            world.api.orders().map { it.receiptNo },
        )
    }

    @Test fun `TC-15 killed after the server saved - the retry is a duplicate`() = runBlocking {
        app.startWithSyncedSeeds()
        val id = app.cashSale(brownie)
        world.api.failureMode = FailureMode.HANG_AFTER_SAVE
        val upload = CoroutineScope(Dispatchers.Default).launch { app.engine.syncPending() }
        while (world.api.orders().isEmpty()) delay(10)
        upload.cancelAndJoin()
        app.kill()

        world.api.failureMode = FailureMode.NEVER
        val relaunched = AppProcess(world)
        val pending = relaunched.sales().single().order
        assertEquals(OrderStatus.PENDING, pending.status)
        assertTrue(relaunched.engine.syncPending())
        assertEquals(listOf(id), world.api.orders().map { it.clientOrderId })
        assertEquals("S-00001", relaunched.sales().single().order.serverOrderNo)
        assertTrue(world.api.postOrder(world.api.orders().single()).duplicate)
    }

    @Test fun `HTTP 500 after save is retried and gives one server order`() = runBlocking {
        app.startWithSyncedSeeds()
        app.cashSale(brownie)
        world.api.failureMode = FailureMode.ALWAYS_500_AFTER_SAVE
        assertFalse(app.engine.syncPending())
        assertEquals("HTTP 500", app.sales().single().order.lastSyncError)
        world.api.failureMode = FailureMode.NEVER
        assertTrue(app.engine.syncPending())
        assertEquals(1, world.api.orders().size)
    }

    @Test fun `TC-16 five failures, then Retry works`() = runBlocking {
        app.startWithSyncedSeeds()
        val id = app.cashSale(brownie)
        world.api.failureMode = FailureMode.ALWAYS_IO_ERROR
        repeat(4) { assertFalse(app.engine.syncPending()) }
        assertEquals(OrderStatus.PENDING, app.sales().single().order.status)
        app.engine.syncPending()

        val failed = app.sales().single()
        assertEquals(OrderStatus.FAILED, failed.order.status)
        assertEquals(5, failed.order.syncAttempts)
        assertEquals(1, failed.lines.size)
        assertEquals(1, failed.payments.size)

        world.api.failureMode = FailureMode.NEVER
        app.dao.retry(id)
        assertTrue(app.engine.syncPending())
        assertEquals(OrderStatus.SYNCED, app.sales().single().order.status)
    }

    @Test fun `a failed order does not block the next one`() = runBlocking {
        app.startWithSyncedSeeds()
        app.cashSale(brownie)
        world.api.failureMode = FailureMode.ALWAYS_IO_ERROR
        repeat(5) { app.engine.syncPending() }
        app.cashSale(latte)
        world.api.failureMode = FailureMode.NEVER
        assertTrue(app.engine.syncPending())
        assertEquals(listOf(OrderStatus.FAILED, OrderStatus.SYNCED), app.statuses())
    }

    @Test fun `D5 a new catalog does not change orders that are already paid`() = runBlocking {
        app.startWithSyncedSeeds()
        world.api.setServerTime(at("2026-11-20T10:00:00"))
        app.catalog.refresh()
        repeat(3) { app.cashSale(latte) }
        world.api.bumpCatalogToV2()
        app.catalog.refresh()
        app.cashSale(latte)

        assertTrue(app.engine.syncPending())
        assertEquals(
            listOf(22_000L, 22_000L, 22_000L, 24_000L),
            world.api.orders().map { it.lines.single().unitPrice },
        )
        assertEquals(listOf(1, 1, 1, 2), world.api.orders().map { it.catalogVersion })
    }

    @Test fun `TC-18 summary for 20 November matches ANSWERS and updates with a new sale`() = runBlocking {
        app.catalog.refresh()
        app.catalog.refresh() // seeding again adds nothing
        val totals = app.dao.observeTotals("2026-11-20").first()
        assertEquals(bdt("4914"), totals.payable)
        assertEquals(6, totals.orders)
        assertEquals(6, totals.unsynced)
        assertEquals(bdt("2325"), totals.cash)
        assertEquals(bdt("2589"), totals.card)
        val top = app.dao.observeTopItem("2026-11-20").first()!!
        assertEquals("Croissant" to 9, top.name to top.units)

        app.engine.syncPending()
        app.cashSale(brownie) // 120 + 5% = 126
        val after = app.dao.observeTotals("2026-11-20").first { it.orders == 7 }
        assertEquals(bdt("5040"), after.payable)
        assertEquals(1, after.unsynced)
        assertEquals(bdt("2451"), after.cash)
    }
}
