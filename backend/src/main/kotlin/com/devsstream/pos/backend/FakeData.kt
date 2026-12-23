package com.devsstream.pos.backend

import com.devsstream.pos.domain.Catalog
import com.devsstream.pos.domain.InstantSerializer
import com.devsstream.pos.domain.OrderLine
import java.time.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * An Appendix B order. [cardAmount] in poisha; null means "the whole payable by card".
 * No prices here: the engine computes them.
 */
@Serializable
data class SeedOrder(
    val id: String,
    @Serializable(InstantSerializer::class) val serverTime: Instant,
    val lines: List<OrderLine>,
    val coupon: String?,
    val cardAmount: Long?,
    val paysRestInCash: Boolean,
)

/** The JSON files the fake server is loaded with. Replace catalog_v1.json to change the menu. */
object FakeData {
    private val json = Json { ignoreUnknownKeys = true }

    fun catalogV1(): Catalog = json.decodeFromString(read("catalog_v1.json"))

    fun seedOrders(): List<SeedOrder> = json.decodeFromString(read("seed_orders.json"))

    private fun read(name: String): String =
        checkNotNull(javaClass.getResourceAsStream("/fakeapi/$name")) { "Missing $name" }
            .bufferedReader().use { it.readText() }
}
