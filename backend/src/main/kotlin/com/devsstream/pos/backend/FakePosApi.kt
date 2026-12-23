package com.devsstream.pos.backend

import com.devsstream.pos.domain.Catalog
import com.devsstream.pos.domain.MonotonicClock
import java.io.IOException
import java.time.Instant
import kotlin.random.Random
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.serialization.Serializable

/** What the server remembers. Saved outside the app's own database so it survives a killed app. */
@Serializable
data class ServerState(
    val clockMillis: Long,
    val clockElapsedMillis: Long,
    val clockBootId: Int,
    val catalogVersion: Int = 1,
    val orders: List<OrderDto> = emptyList(),
)

interface ServerStateStore {
    fun load(): ServerState?
    fun save(state: ServerState)
}

class MemoryServerStateStore : ServerStateStore {
    private var state: ServerState? = null
    override fun load() = state
    override fun save(state: ServerState) { this.state = state }
}

enum class FailureMode {
    /** Appendix C: 20% IOException, and a further 10% HTTP 500 after the order was saved. */
    RANDOM,
    NEVER,
    ALWAYS_IO_ERROR,
    ALWAYS_500_AFTER_SAVE,

    /** The order is saved but the response never arrives. Kill the app here to see TC-15. */
    HANG_AFTER_SAVE,
}

/** The Appendix C server. The functions below the API calls are test hooks. */
class FakePosApi(
    private val store: ServerStateStore,
    private val monotonic: MonotonicClock,
    /** Read once per boot to start the server's own clock; later changes have no effect. */
    private val realTimeMillis: () -> Long,
    private val isOnline: () -> Boolean = { true },
    private val random: Random = Random.Default,
    private val latencyMillis: LongRange = 300L..2_000L,
) : PosApi, OrderEvents {

    @Volatile var failureMode: FailureMode = FailureMode.RANDOM

    private val events = MutableSharedFlow<OrderSaved>(replay = 0, extraBufferCapacity = 64)
    override val orderSaved = events.asSharedFlow()

    override suspend fun getCatalog(): CatalogResponse {
        call()
        return CatalogResponse(catalog(state().catalogVersion), serverTime())
    }

    override suspend fun postOrder(order: OrderDto): PostOrderResponse {
        val roll = call()
        val response = saveOnce(order)
        val fail500 = when (failureMode) {
            FailureMode.RANDOM -> roll in IO_ERROR_RATE..<(IO_ERROR_RATE + HTTP_500_RATE)
            FailureMode.ALWAYS_500_AFTER_SAVE -> true
            else -> false
        }
        if (fail500) throw HttpException(500)
        if (failureMode == FailureMode.HANG_AFTER_SAVE) awaitCancellation()
        return response
    }

    /** Latency and connection errors, shared by every call. Returns the roll used for the 500s. */
    private suspend fun call(): Double {
        if (!isOnline()) throw IOException("No network")
        delay(random.nextLong(latencyMillis.first, latencyMillis.last + 1))
        val roll = random.nextDouble()
        val fail = when (failureMode) {
            FailureMode.RANDOM -> roll < IO_ERROR_RATE
            FailureMode.ALWAYS_IO_ERROR -> true
            else -> false
        }
        if (fail) throw IOException("Connection lost")
        return roll
    }

    @Synchronized
    private fun saveOnce(order: OrderDto): PostOrderResponse {
        val state = state()
        val existing = state.orders.indexOfFirst { it.clientOrderId == order.clientOrderId }
        if (existing >= 0) return PostOrderResponse(orderNo(existing), serverTime(), duplicate = true)

        store.save(state.copy(orders = state.orders + order))
        val number = orderNo(state.orders.size)
        events.tryEmit(OrderSaved(order.clientOrderId, number))
        return PostOrderResponse(number, serverTime(), duplicate = false)
    }

    private fun orderNo(index: Int) = "S-%05d".format(index + 1)

    // ---- Test hooks ----

    @Synchronized
    fun serverTime(): Instant {
        val state = state()
        return Instant.ofEpochMilli(state.clockMillis + monotonic.elapsedMillis() - state.clockElapsedMillis)
    }

    @Synchronized
    fun setServerTime(time: Instant) {
        store.save(
            state().copy(
                clockMillis = time.toEpochMilli(),
                clockElapsedMillis = monotonic.elapsedMillis(),
                clockBootId = monotonic.bootId(),
            )
        )
    }

    @Synchronized
    fun bumpCatalogToV2() = store.save(state().copy(catalogVersion = 2))

    /** Orders the server has, in the order it received them. */
    @Synchronized
    fun orders(): List<OrderDto> = state().orders

    private fun catalog(version: Int): Catalog {
        val v1 = FakeData.catalogV1()
        if (version == 1) return v1
        return v1.copy(
            version = version,
            products = v1.products.map { it.copy(basePrice = V2_BASE_PRICES[it.id] ?: it.basePrice) },
        )
    }

    private fun state(): ServerState {
        val saved = store.load()
        if (saved != null && saved.clockBootId == monotonic.bootId()) return saved
        // First start, or the phone was rebooted: a real server would simply have kept running.
        val clock = realTimeMillis() + SERVER_AHEAD_MILLIS
        val elapsed = monotonic.elapsedMillis()
        val fresh = saved?.copy(clockMillis = clock, clockElapsedMillis = elapsed, clockBootId = monotonic.bootId())
            ?: ServerState(clock, elapsed, monotonic.bootId())
        store.save(fresh)
        return fresh
    }

    private companion object {
        const val IO_ERROR_RATE = 0.20
        const val HTTP_500_RATE = 0.10
        const val SERVER_AHEAD_MILLIS = 150_000L
        val V2_BASE_PRICES = mapOf("latte" to 24_000L)
    }
}
