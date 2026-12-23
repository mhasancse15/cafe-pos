package com.devsstream.pos.backend

import com.devsstream.pos.domain.MonotonicClock
import java.io.IOException
import java.time.Instant
import kotlin.random.Random
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FakePosApiTest {
    private var elapsed = 1_000L
    private var phoneClock = 1_000_000L
    private val monotonic = object : MonotonicClock {
        override fun elapsedMillis() = elapsed
        override fun bootId() = 1
    }
    private val store = MemoryServerStateStore()

    private fun api(random: Random = Random(1)) =
        FakePosApi(store, monotonic, { phoneClock }, random = random)

    private fun order(id: String) = OrderDto(
        id, "T1-20261120-0001", "2026-11-20", Instant.EPOCH, Instant.EPOCH, true, 1, null,
        emptyList(), emptyList(), null, 0, 0, 0, emptyList(),
    )

    @Test fun `server clock is 150 s ahead and ignores the phone clock`() {
        val api = api()
        assertEquals(1_150_000L, api.serverTime().toEpochMilli())
        phoneClock = 0
        elapsed += 10_000
        assertEquals(1_160_000L, api.serverTime().toEpochMilli())
        assertEquals(1_160_000L, api().serverTime().toEpochMilli()) // app restart
    }

    @Test fun `the same client id never creates a second order`() = runTest {
        val api = api().apply { failureMode = FailureMode.NEVER }
        val first = api.postOrder(order("a"))
        val second = api.postOrder(order("a"))
        assertFalse(first.duplicate)
        assertTrue(second.duplicate)
        assertEquals(first.serverOrderNo, second.serverOrderNo)
        assertEquals(1, api.orders().size)
    }

    @Test fun `HTTP 500 happens after the order was saved`() = runTest {
        val api = api().apply { failureMode = FailureMode.ALWAYS_500_AFTER_SAVE }
        assertEquals(500, (runCatching { api.postOrder(order("a")) }.exceptionOrNull() as HttpException).code)
        assertEquals(1, api.orders().size)
    }

    @Test fun `failure rates are about 20 and 10 percent`() = runTest {
        val api = api()
        val results = (1..2_000).map { runCatching { api.postOrder(order("same")) }.exceptionOrNull() }
        assertEquals(0.20, results.count { it is IOException } / 2_000.0, 0.03)
        assertEquals(0.10, results.count { it is HttpException } / 2_000.0, 0.03)
    }

    @Test fun `catalog version 2 changes the latte price only`() = runTest {
        val api = api().apply { failureMode = FailureMode.NEVER }
        val v1 = api.getCatalog().catalog
        api.bumpCatalogToV2()
        val v2 = api.getCatalog().catalog
        assertEquals(2, v2.version)
        assertEquals(24_000L, v2.product("latte")?.basePrice)
        assertEquals(v1.products - v1.product("latte")!!, v2.products - v2.product("latte")!!)
    }
}
