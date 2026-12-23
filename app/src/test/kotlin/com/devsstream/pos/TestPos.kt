package com.devsstream.pos

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.devsstream.pos.backend.FailureMode
import com.devsstream.pos.backend.FakePosApi
import com.devsstream.pos.backend.MemoryServerStateStore
import com.devsstream.pos.data.CartRepository
import com.devsstream.pos.data.CatalogRepository
import com.devsstream.pos.data.FullOrder
import com.devsstream.pos.data.OrderRepository
import com.devsstream.pos.data.OrderStatus
import com.devsstream.pos.data.Outcome
import com.devsstream.pos.data.PosDatabase
import com.devsstream.pos.domain.Catalog
import com.devsstream.pos.domain.MonotonicClock
import com.devsstream.pos.domain.OrderLine
import com.devsstream.pos.domain.Product
import com.devsstream.pos.domain.SHOP_ZONE
import com.devsstream.pos.domain.Selection
import com.devsstream.pos.domain.TimeAnchor
import com.devsstream.pos.domain.TimeAnchorStore
import com.devsstream.pos.domain.TrustedClock
import com.devsstream.pos.domain.parseBdt
import com.devsstream.pos.payment.CardGateway
import com.devsstream.pos.payment.PaymentCoordinator
import com.devsstream.pos.platform.Connectivity
import com.devsstream.pos.sync.SyncEngine
import com.devsstream.pos.sync.SyncScheduler
import com.devsstream.terminal.LegacyCardTerminal
import java.time.Instant
import java.time.LocalDateTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.withTimeout

fun at(dhaka: String): Instant = LocalDateTime.parse(dhaka).atZone(SHOP_ZONE).toInstant()
fun bdt(amount: String): Long = parseBdt(amount)!!

val tc06Lines = listOf(
    OrderLine(Selection("latte", "large", mapOf("oat" to 1, "extra-shot" to 1, "vanilla" to 1)), 2),
    OrderLine(Selection("croissant"), 2),
    OrderLine(Selection("brownie"), 2),
)

class SwitchableNetwork : Connectivity {
    override val online = MutableStateFlow(true)
}

/** The parts that live outside the app process: disk, server, network, terminal, uptime. */
class World(serverTime: String = "2026-11-20T15:30:00") {
    val context: Context = ApplicationProvider.getApplicationContext()
    val dbName = "test-${System.nanoTime()}.db"
    var elapsed = 100_000L
    val monotonic = object : MonotonicClock {
        override fun elapsedMillis() = elapsed
        override fun bootId() = 1
    }
    val anchors = object : TimeAnchorStore {
        var saved: TimeAnchor? = null
        override fun load() = saved
        override fun save(anchor: TimeAnchor) { saved = anchor }
    }
    val network = SwitchableNetwork()

    /** The cashier's phone clock: 19 November, 09:00. Nothing but the fake server may read it. */
    val phoneClock = at("2026-11-19T09:00:00").toEpochMilli()

    val api = FakePosApi(
        MemoryServerStateStore(), monotonic, { phoneClock },
        isOnline = { network.online.value }, latencyMillis = 0L..0L,
    ).apply {
        failureMode = FailureMode.NEVER
        setServerTime(at(serverTime))
    }
    val terminal = LegacyCardTerminal()
}

/** One app process. Call [kill], then create a new one on the same [World] to relaunch. */
class AppProcess(
    val world: World,
    terminal: LegacyCardTerminal = world.terminal,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val db = Room.databaseBuilder(world.context, PosDatabase::class.java, world.dbName).build()
    val clock = TrustedClock(world.monotonic, world.anchors)
    val orders = OrderRepository(db, clock)
    val cart = CartRepository(db)
    val catalog = CatalogRepository(db, world.api, clock, orders)
    val engine = SyncEngine(db, world.api, clock, world.network)
    val payments = PaymentCoordinator(db, orders, CardGateway(terminal), NoSync, scope)
    val dao = db.orders()

    /** Ids of non-seed sales, oldest first. */
    suspend fun sales(): List<FullOrder> =
        dao.observeSales().first().filterNot { it.order.clientOrderId.startsWith("seed-") }.reversed()

    /** Leaves only the sales made by the test waiting for upload. */
    suspend fun startWithSyncedSeeds() {
        catalog.refresh()
        db.openHelper.writableDatabase.execSQL("UPDATE orders SET status = 'SYNCED', serverOrderNo = 'S-SEED'")
    }

    suspend fun openOrder(lines: List<OrderLine>, coupon: String? = null): String {
        cart.setCoupon(coupon.orEmpty())
        lines.forEach { cart.add(it) }
        return (orders.open(cart.current(), catalog.current()!!) as Outcome.Ok).value
    }

    /** An order with exactly this payable (no VAT, no promotions), to hit the terminal's cases. */
    suspend fun openPayable(amount: String): String {
        catalog.refresh()
        val special = Catalog(7, 0, listOf(Product("p", "P", "FOOD", bdt(amount))))
        cart.add(OrderLine(Selection("p"), 1))
        return (orders.open(cart.current(), special) as Outcome.Ok).value
    }

    /** Returns once the terminal has really been charged; the result comes later. */
    suspend fun charge(orderId: String, amount: String): String {
        val ref = (payments.chargeCard(orderId, bdt(amount)) as Outcome.Ok).value
        withTimeout(5_000) { while (world.terminal.attempts(ref) == 0) delay(5) }
        return ref
    }

    suspend fun cashSale(vararg lines: OrderLine): String {
        val id = openOrder(lines.toList())
        check(payments.payCash(id, bdt("100000")) is Outcome.Ok)
        return id
    }

    suspend fun awaitOrder(id: String, condition: (FullOrder) -> Boolean): FullOrder =
        withTimeout(20_000) { dao.observeOrder(id).first { it != null && condition(it) }!! }

    suspend fun kill() {
        scope.coroutineContext.job.cancelAndJoin()
        db.close()
    }

    private object NoSync : SyncScheduler {
        override fun orderAdded() = Unit
        override fun syncNow() = Unit
    }
}

val FullOrder.isPaid get() = order.status != OrderStatus.OPEN && order.status != OrderStatus.CANCELLED
