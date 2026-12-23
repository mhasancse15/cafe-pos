package com.devsstream.pos.backend

import com.devsstream.pos.domain.Catalog
import com.devsstream.pos.domain.Discount
import com.devsstream.pos.domain.InstantSerializer
import com.devsstream.pos.domain.PricedLine
import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

/** The server, as the app sees it. */
interface PosApi {
    /** Throws [java.io.IOException] on network errors. */
    suspend fun getCatalog(): CatalogResponse

    /** Idempotent on [OrderDto.clientOrderId]. Throws IOException or [HttpException]. */
    suspend fun postOrder(order: OrderDto): PostOrderResponse
}

/** Stands in for a WebSocket: the server pushes an event for every order it has saved. */
interface OrderEvents {
    val orderSaved: Flow<OrderSaved>
}

data class OrderSaved(val clientOrderId: String, val serverOrderNo: String)

class HttpException(val code: Int) : Exception("HTTP $code")

data class CatalogResponse(val catalog: Catalog, val serverTime: Instant)

@Serializable
data class PostOrderResponse(
    val serverOrderNo: String,
    @Serializable(InstantSerializer::class) val serverTime: Instant,
    val duplicate: Boolean,
)

/** Everything the server needs, as it was sold. Money is in poisha. */
@Serializable
data class OrderDto(
    val clientOrderId: String,
    val receiptNo: String,
    val businessDay: String,
    @Serializable(InstantSerializer::class) val pricedAt: Instant,
    @Serializable(InstantSerializer::class) val paidAt: Instant,
    val timeVerified: Boolean,
    val catalogVersion: Int,
    val couponCode: String?,
    val lines: List<PricedLine>,
    val itemDiscounts: List<Discount>,
    val orderDiscount: Discount?,
    val subtotal: Long,
    val vat: Long,
    val payable: Long,
    val payments: List<PaymentDto>,
)

@Serializable
data class PaymentDto(
    val ref: String,
    val type: String,
    val amount: Long,
    val tendered: Long?,
    val change: Long?,
    val authCode: String?,
)
