package com.devsstream.pos.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PricingTest {
    private fun PricedOrder.item(id: String) = itemDiscounts.single { it.promotionId == id }.amount

    @Test fun `TC-05 unit prices`() {
        assertEquals(bdt("410"), unitPrice(X, catalog))
        assertEquals(bdt("310"), unitPrice(Y, catalog))
        assertEquals(bdt("180"), unitPrice(Z, catalog))
    }

    @Test fun `TC-06 happy hour with coupon`() {
        val order = priceOrder(tc06Lines, catalog, "DEVS10", at("2026-11-20T15:30:00"))
        assertEquals(bdt("120"), order.item("P1"))
        assertEquals(bdt("82"), order.item("P2"))
        assertEquals(bdt("1158"), order.subtotal)
        assertEquals(Discount("C1", "Coupon DEVS10", bdt("115.80")), order.orderDiscount)
        assertEquals(CouponStatus.APPLIED, order.couponStatus)
        assertEquals(bdt("52.11"), order.vat)
        assertEquals(bdt("1094.31"), order.exactTotal)
        assertEquals(bdt("1094"), order.payable)
    }

    @Test fun `TC-07 happy hour is over at exactly 17 00 and the coupon is capped`() {
        val order = priceOrder(tc06Lines, catalog, "DEVS10", at("2026-11-20T17:00:00"))
        assertEquals(0L, order.item("P2"))
        assertEquals(bdt("1240"), order.subtotal)
        assertEquals(bdt("120"), order.orderDiscount?.amount)
        assertEquals(bdt("56"), order.vat)
        assertEquals(bdt("1176"), order.payable)
    }

    @Test fun `TC-08 expired coupon falls back to the threshold discount`() {
        val order = priceOrder(tc06Lines, catalog, "DEVS10", at("2026-12-01T15:30:00"))
        assertEquals(CouponStatus.EXPIRED, order.couponStatus)
        assertEquals("T1", order.orderDiscount?.promotionId)
        assertEquals(bdt("80"), order.orderDiscount?.amount)
        assertEquals(bdt("53.90"), order.vat)
        assertEquals(bdt("1132"), order.payable)
    }

    @Test fun `happy hour boundaries`() {
        val line = listOf(OrderLine(Selection("latte", "regular"), 1))
        fun p2(time: String) = priceOrder(line, catalog, null, at("2026-11-20T$time")).item("P2")
        assertEquals(0L, p2("14:59:59"))
        assertEquals(bdt("22"), p2("15:00:00"))
        assertEquals(bdt("22"), p2("16:59:59"))
        assertEquals(0L, p2("17:00:00"))
    }

    @Test fun `coupon is valid until the last second of November`() {
        val status = { t: String -> priceOrder(tc06Lines, catalog, "DEVS10", at(t)).couponStatus }
        assertEquals(CouponStatus.APPLIED, status("2026-11-30T23:59:59"))
        assertEquals(CouponStatus.EXPIRED, status("2026-12-01T00:00:00"))
    }

    @Test fun `bakery free units are the cheapest over the whole order`() {
        fun p1(croissants: Int, brownies: Int) = priceOrder(
            listOf(OrderLine(Selection("croissant"), croissants), OrderLine(Selection("brownie"), brownies)),
            catalog, null, at("2026-11-20T10:00:00"),
        ).item("P1")
        assertEquals(0L, p1(1, 1))
        assertEquals(bdt("120"), p1(2, 1))
        assertEquals(bdt("270"), p1(5, 1)) // two free: one brownie, then one croissant
    }

    @Test fun `T1 starts at exactly 1000 and wins a tie`() {
        // Food only, so neither P1 nor P2 can interfere with the subtotal.
        fun priced(subtotal: String, coupon: String?): PricedOrder {
            val product = Product("p", "P", "FOOD", bdt(subtotal))
            return priceOrder(
                listOf(OrderLine(Selection("p"), 1)),
                catalog.copy(products = listOf(product)), coupon, at("2026-11-20T10:00:00"),
            )
        }
        assertNull(priced("999.99", null).orderDiscount)
        assertEquals("T1", priced("1000", null).orderDiscount?.promotionId)
        assertEquals("C1", priced("1000", "devs10").orderDiscount?.promotionId)

        // A tie needs a threshold discount equal to 10% of 1,000.
        val tie = catalog.copy(
            products = listOf(Product("p", "P", "FOOD", bdt("1000"))),
            promotions = catalog.promotions.map {
                if (it is Promotion.Threshold) it.copy(amountOff = bdt("100")) else it
            },
        )
        val order = priceOrder(listOf(OrderLine(Selection("p"), 1)), tie, "DEVS10", at("2026-11-20T10:00:00"))
        assertEquals("T1", order.orderDiscount?.promotionId)
        assertEquals(CouponStatus.BEATEN_BY_BETTER_DISCOUNT, order.couponStatus)
    }

    @Test fun `unknown coupon changes nothing`() {
        val order = priceOrder(tc06Lines, catalog, "NOPE", at("2026-11-20T15:30:00"))
        assertEquals(CouponStatus.UNKNOWN, order.couponStatus)
        assertEquals("T1", order.orderDiscount?.promotionId)
    }

    @Test fun `percentages round half up to a poisha`() {
        assertEquals(4703L, 94050L.percentHalfUp(500)) // 47.025 -> 47.03
        assertEquals(1L, 10L.percentHalfUp(500))       // 0.5 poisha -> 1
        assertEquals(0L, 9L.percentHalfUp(500))        // 0.45 poisha -> 0
    }

    @Test fun `payable rounds half up to whole BDT`() {
        assertEquals(bdt("1094"), bdt("1094.49").roundHalfUpToBdt())
        assertEquals(bdt("1095"), bdt("1094.50").roundHalfUpToBdt())
    }

    @Test fun `empty order costs nothing`() {
        assertEquals(0L, priceOrder(emptyList(), catalog, "DEVS10", at("2026-11-20T15:30:00")).payable)
    }

    @Test fun `money text`() {
        assertEquals("1,094.31", 109431L.formatBdt())
        assertEquals("0.05", 5L.formatBdt())
        assertEquals("1,234,567.00", 123456700L.formatBdt())
        assertEquals(60050L, parseBdt("600.5"))
        assertNull(parseBdt("-1"))
        assertNull(parseBdt("1.234"))
    }
}
