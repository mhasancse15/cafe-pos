package com.devsstream.pos.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.devsstream.pos.data.FullOrder
import com.devsstream.pos.data.OrderStatus
import com.devsstream.pos.domain.CouponStatus
import com.devsstream.pos.domain.Discount
import com.devsstream.pos.domain.PricedOption
import com.devsstream.pos.domain.PricedOrder
import com.devsstream.pos.domain.SHOP_ZONE
import com.devsstream.pos.domain.TrustedClock
import com.devsstream.pos.domain.TrustedTime
import com.devsstream.pos.domain.businessDay
import com.devsstream.pos.domain.formatBdt
import java.time.Instant
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

private val timeFormat = DateTimeFormatter.ofPattern("d MMM yyyy HH:mm:ss")

private val shortFormat = DateTimeFormatter.ofPattern("d MMM, HH:mm")

fun Instant.formatShopTime(): String = atZone(SHOP_ZONE).format(timeFormat)

fun Instant.formatShort(): String = atZone(SHOP_ZONE).format(shortFormat)

fun plural(count: Int, noun: String): String = "$count $noun" + if (count == 1) "" else "s"

fun TrustedClock.everySecond(): Flow<TrustedTime?> = flow { while (true) { emit(now()); delay(1_000) } }

/** Today's business day; it moves on at midnight in Dhaka. Null until the server time is known. */
fun TrustedClock.businessDays(): Flow<String?> =
    everySecond().map { it?.instant?.businessDay()?.toString() }.distinctUntilChanged()

@Composable
fun OnlineChip(online: Boolean) =
    if (online) StatusChip("Online", Tone.SUCCESS) else StatusChip("Offline", Tone.WARNING)

@Composable
fun AmountRow(label: String, amount: Long, bold: Boolean = false) {
    val style = if (bold) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(label, Modifier.weight(1f), style = style)
        Text(amount.formatBdt(), style = style)
    }
}

@Composable
fun ErrorText(text: String) =
    Text(text, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)

fun itemLabel(product: String, size: String?, options: List<PricedOption>): String = buildString {
    append(product)
    if (size != null) append(" $size")
    options.forEach {
        append(", ${it.name}")
        if (it.quantity > 1) append(" x${it.quantity}")
    }
}

/** What both a cart preview and a saved order can show. */
data class Breakdown(
    val lines: List<Pair<String, Long>>,
    val itemDiscounts: List<Discount>,
    val subtotal: Long,
    val orderDiscount: Discount?,
    val couponStatus: CouponStatus,
    val vat: Long,
    val payable: Long,
)

fun PricedOrder.breakdown() = Breakdown(
    lines.map { lineLabel(it.productName, it.sizeName, it.options, it.unitPrice, it.quantity) to it.total },
    itemDiscounts, subtotal, orderDiscount, couponStatus, vat, payable,
)

fun FullOrder.breakdown() = Breakdown(
    lines.sortedBy { it.position }
        .map { lineLabel(it.productName, it.sizeName, it.options, it.unitPrice, it.quantity) to it.total },
    order.itemDiscounts, order.subtotal, order.orderDiscount, order.couponStatus, order.vat, order.payable,
)

private fun lineLabel(name: String, size: String?, options: List<PricedOption>, unit: Long, quantity: Int) =
    "${itemLabel(name, size, options)}  (${unit.formatBdt()} x $quantity)"

@Composable
fun BreakdownView(breakdown: Breakdown, showLines: Boolean = true) {
    if (showLines) {
        breakdown.lines.forEach { (label, total) -> AmountRow(label, total) }
        RowDivider()
    }
    breakdown.itemDiscounts.forEach { AmountRow("${it.promotionId} ${it.name}", -it.amount) }
    AmountRow("Subtotal", breakdown.subtotal)
    val discount = breakdown.orderDiscount
    AmountRow(
        if (discount == null) "Order discount" else "${discount.promotionId} ${discount.name}",
        -(discount?.amount ?: 0),
    )
    couponMessage(breakdown.couponStatus)?.let { ErrorText(it) }
    AmountRow("VAT", breakdown.vat)
    RowDivider()
    AmountRow("Payable (BDT)", breakdown.payable, bold = true)
}

private fun couponMessage(status: CouponStatus): String? = when (status) {
    CouponStatus.NONE, CouponStatus.APPLIED -> null
    CouponStatus.BEATEN_BY_BETTER_DISCOUNT -> "Coupon not used: the other discount is as good or better"
    CouponStatus.EXPIRED -> "Coupon rejected: it has expired"
    CouponStatus.UNKNOWN -> "Coupon rejected: unknown code"
}

fun statusLabel(status: OrderStatus): String = when (status) {
    OrderStatus.OPEN -> "Not paid yet"
    OrderStatus.PENDING -> "Waiting to sync"
    OrderStatus.SYNCED -> "Synced"
    OrderStatus.FAILED -> "Upload failed"
    OrderStatus.CANCELLED -> "Cancelled"
}

fun statusTone(status: OrderStatus): Tone = when (status) {
    OrderStatus.OPEN, OrderStatus.CANCELLED -> Tone.NEUTRAL
    OrderStatus.PENDING -> Tone.WARNING
    OrderStatus.SYNCED -> Tone.SUCCESS
    OrderStatus.FAILED -> Tone.ERROR
}
