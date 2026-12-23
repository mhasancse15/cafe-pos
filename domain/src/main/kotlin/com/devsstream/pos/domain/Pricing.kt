package com.devsstream.pos.domain

import java.time.Instant
import kotlinx.serialization.Serializable

@Serializable
data class OrderLine(val selection: Selection, val quantity: Int)

/** A priced line keeps names and prices as they were, so it never needs the catalog again. */
@Serializable
data class PricedLine(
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

@Serializable
data class PricedOption(val id: String, val name: String, val quantity: Int, val unitPrice: Long)

/** A discount that was considered; [amount] is a positive number that is subtracted. */
@Serializable
data class Discount(val promotionId: String, val name: String, val amount: Long)

enum class CouponStatus { NONE, APPLIED, BEATEN_BY_BETTER_DISCOUNT, EXPIRED, UNKNOWN }

data class PricedOrder(
    val lines: List<PricedLine>,
    /** P1 and P2: one entry per item promotion in the catalog, also when the amount is 0. */
    val itemDiscounts: List<Discount>,
    val subtotal: Long,
    /** T1 or C1, whichever won; null when neither applies. */
    val orderDiscount: Discount?,
    val couponStatus: CouponStatus,
    val discountedSubtotal: Long,
    val vat: Long,
    /** Discounted subtotal + VAT, before rounding to whole BDT. */
    val exactTotal: Long,
    val payable: Long,
)

/**
 * Prices a whole order. Pure: the same input always gives the same output, and the time is an
 * argument, so the engine cannot read a clock by accident.
 *
 * Lines must already pass [validate]; an unknown product, size or option throws.
 */
fun priceOrder(
    lines: List<OrderLine>,
    catalog: Catalog,
    coupon: String?,
    serverTime: Instant,
): PricedOrder {
    // Step 1: line totals
    val priced = lines.map { priceLine(it, catalog) }

    // Steps 2 and 3: item promotions, each calculated on the original line prices
    val itemDiscounts = catalog.promotions.mapNotNull { promotion ->
        when (promotion) {
            is Promotion.CheapestFree ->
                Discount(promotion.id, promotion.name, cheapestFree(priced, promotion))
            is Promotion.TimeWindowPercent ->
                Discount(promotion.id, promotion.name, timeWindowPercent(priced, promotion, serverTime))
            is Promotion.Threshold, is Promotion.Coupon -> null
        }
    }

    // Step 4: subtotal. It cannot go below zero even if a future catalog stacks big discounts.
    val subtotal = (priced.sumOf { it.total } - itemDiscounts.sumOf { it.amount }).coerceAtLeast(0)

    // Step 5: one order discount
    val (orderDiscount, couponStatus) = bestOrderDiscount(catalog, subtotal, coupon, serverTime)
    val discounted = subtotal - (orderDiscount?.amount ?: 0)

    // Step 6: VAT, then the only rounding to whole BDT
    val vat = discounted.percentHalfUp(catalog.vatBasisPoints)
    return PricedOrder(
        lines = priced,
        itemDiscounts = itemDiscounts,
        subtotal = subtotal,
        orderDiscount = orderDiscount,
        couponStatus = couponStatus,
        discountedSubtotal = discounted,
        vat = vat,
        exactTotal = discounted + vat,
        payable = (discounted + vat).roundHalfUpToBdt(),
    )
}

/** Price of one unit: base + size + options. */
fun unitPrice(selection: Selection, catalog: Catalog): Long = priceLine(OrderLine(selection, 1), catalog).unitPrice

private fun priceLine(line: OrderLine, catalog: Catalog): PricedLine {
    require(line.quantity > 0) { "Line quantity must be positive" }
    val selection = line.selection
    val product = requireNotNull(catalog.product(selection.productId)) {
        "Unknown product ${selection.productId}"
    }
    val size = selection.sizeId?.let { id ->
        requireNotNull(product.sizes.find { it.id == id }) { "Unknown size $id" }
    }
    val productOptions = catalog.groupsOf(product).flatMap { it.options }
    val options = selection.options.filterValues { it != 0 }.map { (id, quantity) ->
        val option = requireNotNull(productOptions.find { it.id == id }) { "Unknown option $id" }
        PricedOption(option.id, option.name, quantity, option.price)
    }
    val unitPrice = product.basePrice + (size?.priceDelta ?: 0) + options.sumOf { it.unitPrice * it.quantity }
    return PricedLine(
        productId = product.id,
        productName = product.name,
        category = product.category,
        sizeId = size?.id,
        sizeName = size?.name,
        options = options,
        quantity = line.quantity,
        unitPrice = unitPrice,
        total = unitPrice * line.quantity,
    )
}

/** Counts units over the whole order, so 2 croissants + 1 brownie also earn a free unit. */
private fun cheapestFree(lines: List<PricedLine>, promotion: Promotion.CheapestFree): Long {
    var freeUnits = lines.filter { it.category == promotion.category }.sumOf { it.quantity } / promotion.groupSize
    var discount = 0L
    for (line in lines.filter { it.category == promotion.category }.sortedBy { it.unitPrice }) {
        val freeHere = minOf(freeUnits, line.quantity)
        discount += freeHere * line.unitPrice
        freeUnits -= freeHere
    }
    return discount
}

/** The percentage is taken (and rounded) on each line total, as the rule says. */
private fun timeWindowPercent(
    lines: List<PricedLine>,
    promotion: Promotion.TimeWindowPercent,
    serverTime: Instant,
): Long {
    val time = serverTime.shopTime()
    if (time < promotion.from || time >= promotion.until) return 0
    return lines.filter { it.category == promotion.category }
        .sumOf { it.total.percentHalfUp(promotion.basisPoints) }
}

private fun bestOrderDiscount(
    catalog: Catalog,
    subtotal: Long,
    couponCode: String?,
    serverTime: Instant,
): Pair<Discount?, CouponStatus> {
    val threshold = catalog.promotions.filterIsInstance<Promotion.Threshold>()
        .filter { subtotal >= it.minSubtotal }
        .map { Discount(it.id, it.name, minOf(it.amountOff, subtotal)) }
        .maxByOrNull { it.amount }

    val code = couponCode?.trim().orEmpty()
    if (code.isEmpty()) return threshold to CouponStatus.NONE

    val coupon = catalog.promotions.filterIsInstance<Promotion.Coupon>()
        .find { it.code.equals(code, ignoreCase = true) }
        ?: return threshold to CouponStatus.UNKNOWN
    if (!serverTime.isBefore(coupon.validBefore)) return threshold to CouponStatus.EXPIRED

    val couponDiscount = Discount(
        coupon.id,
        coupon.name,
        minOf(subtotal.percentHalfUp(coupon.basisPoints), coupon.cap),
    )
    // ">=" keeps the threshold discount (T1) on a tie.
    return if (threshold != null && threshold.amount >= couponDiscount.amount) {
        threshold to CouponStatus.BEATEN_BY_BETTER_DISCOUNT
    } else {
        couponDiscount to CouponStatus.APPLIED
    }
}
