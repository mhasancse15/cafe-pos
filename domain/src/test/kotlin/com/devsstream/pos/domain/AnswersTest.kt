package com.devsstream.pos.domain

import com.devsstream.pos.backend.FakeData
import com.devsstream.pos.backend.SeedOrder
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Prints every number quoted in ANSWERS.md:
 * ./gradlew :domain:test --tests '*AnswersTest*' --rerun
 */
class AnswersTest {
    private val seeds = FakeData.seedOrders()
    private val priced = seeds.associateWith { priceOrder(it.lines, catalog, it.coupon, it.serverTime) }

    private fun cardPart(seed: SeedOrder) = seed.cardAmount ?: priced.getValue(seed).payable

    @Test fun `Q1 payable per order and day total`() {
        priced.forEach { (seed, order) -> println("Q1 ${seed.id}: ${order.payable.formatBdt()}") }
        val total = priced.values.sumOf { it.payable }
        println("Q1 total: ${total.formatBdt()}")
        assertEquals(
            listOf("347", "876", "988", "1213", "520", "970").map(::bdt),
            priced.values.map { it.payable },
        )
        assertEquals(bdt("4914"), total)
    }

    @Test fun `Q2 cash and card totals`() {
        val card = seeds.sumOf { cardPart(it) }
        val cash = priced.values.sumOf { it.payable } - card
        println("Q2 cash: ${cash.formatBdt()}  card: ${card.formatBdt()}")
        assertEquals(bdt("2325"), cash)
        assertEquals(bdt("2589"), card)
    }

    @Test fun `Q3 top item`() {
        val units = seeds.flatMap { it.lines }
            .groupBy { it.selection.productId }
            .mapValues { (_, lines) -> lines.sumOf { it.quantity } }
        println("Q3 units: $units")
        assertEquals("croissant" to 9, units.maxBy { it.value }.toPair())
    }

    @Test fun `Q4 working for O3`() {
        val order = priced.entries.single { it.key.id == "O3" }.value
        order.lines.forEach {
            println("Q4 ${it.productName}: ${it.unitPrice.formatBdt()} x ${it.quantity} = ${it.total.formatBdt()}")
        }
        order.itemDiscounts.forEach { println("Q4 ${it.promotionId}: ${it.amount.formatBdt()}") }
        println("Q4 subtotal ${order.subtotal.formatBdt()}, ${order.orderDiscount}, ${order.couponStatus}")
        println("Q4 discounted ${order.discountedSubtotal.formatBdt()}, VAT ${order.vat.formatBdt()}")
        println("Q4 exact ${order.exactTotal.formatBdt()}, payable ${order.payable.formatBdt()}")
        assertEquals(bdt("47.03"), order.vat)
        assertEquals(bdt("987.53"), order.exactTotal)
    }

    @Test fun `Q6 TC-06 with one more brownie`() {
        val lines = tc06Lines.dropLast(1) + OrderLine(Selection("brownie"), 3)
        val order = priceOrder(lines, catalog, "DEVS10", at("2026-11-20T15:30:00"))
        println("Q6 discounts ${order.itemDiscounts}")
        println("Q6 subtotal ${order.subtotal.formatBdt()}, ${order.orderDiscount}, VAT ${order.vat.formatBdt()}")
        println("Q6 exact ${order.exactTotal.formatBdt()}, payable ${order.payable.formatBdt()}")
        assertEquals(bdt("120"), order.itemDiscounts.single { it.promotionId == "P1" }.amount)
        assertEquals(bdt("1216"), order.payable)
    }
}
