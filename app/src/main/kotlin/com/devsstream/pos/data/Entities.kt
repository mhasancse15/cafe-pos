package com.devsstream.pos.data

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import com.devsstream.pos.domain.CouponStatus
import com.devsstream.pos.domain.Discount
import com.devsstream.pos.domain.PricedOption
import java.time.Instant

/** See D2 in DECISIONS.md for the transitions. */
enum class OrderStatus { OPEN, PENDING, SYNCED, FAILED, CANCELLED }

enum class PaymentType { CARD, CASH }

enum class PaymentState { CHARGING, APPROVED, DECLINED, UNKNOWN }

/** Prices are frozen when the order is opened. All money is in poisha. */
@Entity(
    tableName = "orders",
    indices = [Index("clientOrderId", unique = true), Index("receiptNo", unique = true), Index("businessDay")],
)
data class OrderEntity(
    /** Creation order; uploads follow it. */
    @PrimaryKey(autoGenerate = true) val seq: Long = 0,
    val clientOrderId: String,
    val status: OrderStatus,
    val pricedAt: Instant,
    val timeVerified: Boolean,
    val catalogVersion: Int,
    val couponCode: String?,
    val couponStatus: CouponStatus,
    val itemDiscounts: List<Discount>,
    val orderDiscount: Discount?,
    val subtotal: Long,
    val discountedSubtotal: Long,
    val vat: Long,
    val payable: Long,
    // Set when the order is fully paid
    val paidAt: Instant? = null,
    /** yyyy-MM-dd in Asia/Dhaka, by server time. */
    val businessDay: String? = null,
    val receiptNo: String? = null,
    // Upload
    val syncAttempts: Int = 0,
    val lastSyncError: String? = null,
    val serverOrderNo: String? = null,
)

@Entity(
    tableName = "order_lines",
    primaryKeys = ["clientOrderId", "position"],
    foreignKeys = [ForeignKey(OrderEntity::class, ["clientOrderId"], ["clientOrderId"])],
)
data class OrderLineEntity(
    val clientOrderId: String,
    val position: Int,
    val productId: String,
    val productName: String,
    val category: String,
    val sizeId: String?,
    val sizeName: String?,
    val options: List<PricedOption>,
    val quantity: Int,
    val unitPrice: Long,
    val total: Long,
)

@Entity(
    tableName = "payments",
    foreignKeys = [ForeignKey(OrderEntity::class, ["clientOrderId"], ["clientOrderId"])],
    indices = [Index("clientOrderId")],
)
data class PaymentEntity(
    /** For cards this is the ref given to the terminal. */
    @PrimaryKey val ref: String,
    val clientOrderId: String,
    val type: PaymentType,
    val state: PaymentState,
    val amount: Long,
    val createdAt: Instant,
    val tendered: Long? = null,
    val change: Long? = null,
    val authCode: String? = null,
    val declineReason: String? = null,
)

@Entity(tableName = "receipt_counters")
data class ReceiptCounterEntity(@PrimaryKey val businessDay: String, val last: Int)

/** Single-row tables: the cached catalog and the cart being built. */
@Entity(tableName = "catalog")
data class CatalogEntity(@PrimaryKey val id: Int = 1, val json: String)

@Entity(tableName = "cart")
data class CartEntity(@PrimaryKey val id: Int = 1, val json: String)

data class FullOrder(
    @Embedded val order: OrderEntity,
    @Relation(parentColumn = "clientOrderId", entityColumn = "clientOrderId")
    val lines: List<OrderLineEntity>,
    @Relation(parentColumn = "clientOrderId", entityColumn = "clientOrderId")
    val payments: List<PaymentEntity>,
) {
    val paid: Long get() = payments.filter { it.state == PaymentState.APPROVED }.sumOf { it.amount }
    val remaining: Long get() = order.payable - paid

    /** A card payment whose result we do not know yet. At most one can exist. */
    val unresolvedCard: PaymentEntity?
        get() = payments.find { it.state == PaymentState.CHARGING || it.state == PaymentState.UNKNOWN }
}
