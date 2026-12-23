package com.devsstream.pos.data

import androidx.room.withTransaction
import com.devsstream.pos.backend.SeedOrder
import com.devsstream.pos.domain.Catalog
import com.devsstream.pos.domain.PricedOrder
import com.devsstream.pos.domain.TrustedClock
import com.devsstream.pos.domain.TrustedTime
import com.devsstream.pos.domain.businessDay
import com.devsstream.pos.domain.formatBdt
import com.devsstream.pos.domain.priceOrder
import com.devsstream.pos.domain.validate
import com.devsstream.pos.payment.CardResult
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** Either a value or a message for the cashier. */
sealed interface Outcome<out T> {
    data class Ok<T>(val value: T) : Outcome<T>
    data class Rejected(val message: String) : Outcome<Nothing>
}

/**
 * Every change to an order or a payment goes through here, each in one transaction.
 * This class never talks to the terminal or the server.
 */
@Singleton
class OrderRepository @Inject constructor(
    private val db: PosDatabase,
    private val clock: TrustedClock,
) {
    private val orders = db.orders()

    /** Freezes the prices and saves the order and its lines as OPEN. */
    suspend fun open(cart: Cart, catalog: Catalog): Outcome<String> = db.withTransaction {
        orders.openOrder()?.let { return@withTransaction Outcome.Ok(it.order.clientOrderId) } // double tap
        val now = clock.now() ?: return@withTransaction Outcome.Rejected("Connect once to get the server time")
        if (cart.lines.isEmpty()) return@withTransaction Outcome.Rejected("The cart is empty")
        if (cart.lines.any { validate(it.selection, catalog).isNotEmpty() }) {
            return@withTransaction Outcome.Rejected("Fix the items marked in the cart first")
        }
        val priced = priceOrder(cart.lines, catalog, cart.coupon, now.instant)
        val id = UUID.randomUUID().toString()
        insert(id, priced, catalog.version, cart.coupon, now)
        Outcome.Ok(id)
    }

    /** Cash always covers everything that is left, so it always completes the order (D4). */
    suspend fun payCash(orderId: String, tendered: Long): Outcome<Unit> = db.withTransaction {
        val full = payableOrder(orderId) ?: return@withTransaction NOT_PAYABLE
        if (tendered < full.remaining) {
            return@withTransaction Outcome.Rejected("Cash must cover ${full.remaining.formatBdt()}")
        }
        val now = requireNotNull(clock.now())
        orders.insertPayment(cashPayment(orderId, full.remaining, tendered, now))
        completeIfCovered(orderId, now)
        Outcome.Ok(Unit)
    }

    /**
     * Saves a CHARGING payment and returns its new ref. The terminal may be charged only after
     * this has committed, and only once per ref.
     */
    suspend fun beginCard(orderId: String, amount: Long): Outcome<String> = db.withTransaction {
        val full = payableOrder(orderId) ?: return@withTransaction NOT_PAYABLE
        if (amount <= 0 || amount % 100 != 0L || amount > full.remaining) {
            return@withTransaction Outcome.Rejected(
                "Card amount must be whole BDT, from 1 to ${full.remaining.formatBdt()}"
            )
        }
        val ref = "T1-${UUID.randomUUID()}"
        orders.insertPayment(
            PaymentEntity(
                ref, orderId, PaymentType.CARD, PaymentState.CHARGING, amount,
                createdAt = requireNotNull(clock.now()).instant,
            )
        )
        Outcome.Ok(ref)
    }

    /** Safe to call more than once: a payment that is already settled does not change. */
    suspend fun settleCard(ref: String, result: CardResult): Unit = db.withTransaction {
        val payment = orders.payment(ref) ?: return@withTransaction
        if (payment.state != PaymentState.CHARGING && payment.state != PaymentState.UNKNOWN) {
            return@withTransaction
        }
        orders.updatePayment(
            when (result) {
                is CardResult.Approved ->
                    payment.copy(state = PaymentState.APPROVED, authCode = result.authCode)
                is CardResult.Declined ->
                    payment.copy(state = PaymentState.DECLINED, declineReason = result.reason)
                CardResult.Unknown -> payment.copy(state = PaymentState.UNKNOWN)
            }
        )
        completeIfCovered(payment.clientOrderId, requireNotNull(clock.now()))
    }

    /** Only possible while no money has moved, or may have moved. The cart is still there. */
    suspend fun cancel(orderId: String): Outcome<Unit> = db.withTransaction {
        val full = payableOrder(orderId) ?: return@withTransaction NOT_PAYABLE
        if (full.paid > 0) return@withTransaction Outcome.Rejected("Part of this order is already paid")
        orders.updateOrder(full.order.copy(status = OrderStatus.CANCELLED))
        Outcome.Ok(Unit)
    }

    /**
     * Loads the Appendix B orders as past sales, priced by the engine. They do not go to the
     * terminal: O4 is 1,213 BDT, which the simulated terminal would decline today.
     */
    suspend fun seed(seeds: List<SeedOrder>, catalog: Catalog): Unit = db.withTransaction {
        for (seed in seeds.sortedBy { it.serverTime }) {
            val id = "seed-${seed.id}"
            val sellable = seed.lines.all { validate(it.selection, catalog).isEmpty() }
            if (!sellable || orders.order(id) != null) continue

            val time = TrustedTime(seed.serverTime, verified = true)
            val priced = priceOrder(seed.lines, catalog, seed.coupon, seed.serverTime)
            insert(id, priced, catalog.version, seed.coupon, time)

            val card = minOf(seed.cardAmount ?: priced.payable, priced.payable)
            val cash = priced.payable - card
            if (card > 0) {
                orders.insertPayment(
                    PaymentEntity(
                        "$id-card", id, PaymentType.CARD, PaymentState.APPROVED, card, seed.serverTime,
                        authCode = "SEED",
                    )
                )
            }
            if (cash > 0) orders.insertPayment(cashPayment(id, cash, cash, time))
            complete(requireNotNull(orders.order(id)).order, time)
        }
    }

    /** An OPEN order with no card payment in doubt, or null. */
    private suspend fun payableOrder(orderId: String): FullOrder? =
        orders.order(orderId)?.takeIf { it.order.status == OrderStatus.OPEN && it.unresolvedCard == null }

    private suspend fun completeIfCovered(orderId: String, now: TrustedTime) {
        val full = requireNotNull(orders.order(orderId))
        if (full.order.status != OrderStatus.OPEN || full.remaining > 0) return
        complete(full.order, now)
        db.catalogAndCart().clearCart()
        clock.checkpoint()
    }

    private suspend fun complete(order: OrderEntity, now: TrustedTime) {
        val day = now.instant.businessDay()
        orders.updateOrder(
            order.copy(
                status = OrderStatus.PENDING,
                paidAt = now.instant,
                timeVerified = order.timeVerified && now.verified,
                businessDay = day.toString(),
                receiptNo = nextReceiptNo(day),
            )
        )
    }

    private suspend fun nextReceiptNo(day: LocalDate): String {
        val next = (orders.lastReceipt(day.toString()) ?: 0) + 1
        orders.saveReceiptCounter(ReceiptCounterEntity(day.toString(), next))
        return "$TERMINAL_ID-${day.format(DateTimeFormatter.BASIC_ISO_DATE)}-${next.toString().padStart(4, '0')}"
    }

    private fun cashPayment(orderId: String, amount: Long, tendered: Long, now: TrustedTime) = PaymentEntity(
        ref = "cash-${UUID.randomUUID()}",
        clientOrderId = orderId,
        type = PaymentType.CASH,
        state = PaymentState.APPROVED,
        amount = amount,
        createdAt = now.instant,
        tendered = tendered,
        change = tendered - amount,
    )

    private suspend fun insert(
        id: String, priced: PricedOrder, catalogVersion: Int, coupon: String?, now: TrustedTime,
    ) {
        orders.insertOrder(
            OrderEntity(
                clientOrderId = id,
                status = OrderStatus.OPEN,
                pricedAt = now.instant,
                timeVerified = now.verified,
                catalogVersion = catalogVersion,
                couponCode = coupon,
                couponStatus = priced.couponStatus,
                itemDiscounts = priced.itemDiscounts,
                orderDiscount = priced.orderDiscount,
                subtotal = priced.subtotal,
                discountedSubtotal = priced.discountedSubtotal,
                vat = priced.vat,
                payable = priced.payable,
            )
        )
        orders.insertLines(
            priced.lines.mapIndexed { index, line ->
                OrderLineEntity(
                    id, index, line.productId, line.productName, line.category, line.sizeId,
                    line.sizeName, line.options, line.quantity, line.unitPrice, line.total,
                )
            }
        )
    }

    private companion object {
        const val TERMINAL_ID = "T1"
        val NOT_PAYABLE = Outcome.Rejected("This order cannot be changed right now")
    }
}
