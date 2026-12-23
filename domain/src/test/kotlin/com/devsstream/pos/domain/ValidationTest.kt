package com.devsstream.pos.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ValidationTest {
    private fun ids(selection: Selection, c: Catalog = catalog) = validate(selection, c).map { it.ruleId }

    @Test fun `TC-01 a latte needs a size`() {
        assertEquals(listOf("size"), ids(Selection("latte")))
    }

    @Test fun `TC-02 at most two shots`() {
        val violations = validate(Selection("americano", "regular", mapOf("extra-shot" to 3)), catalog)
        assertEquals(listOf(Violation("shots", "Shots: at most 2 in total")), violations)
    }

    @Test fun `TC-03 hazelnut requires oat or almond`() {
        val violations = validate(Selection("latte", "regular", mapOf("hazelnut" to 1)), catalog)
        assertEquals(listOf(Violation("R1", "Hazelnut requires Oat or Almond")), violations)
    }

    @Test fun `TC-04 every violation is listed`() {
        val selection = Selection(
            "latte", "large",
            mapOf("almond" to 1, "caramel" to 1, "hazelnut" to 1, "vanilla" to 1),
        )
        assertEquals(
            listOf(
                Violation("syrup", "Syrup: at most 2 different"),
                Violation("R2", "Almond cannot be combined with Caramel"),
            ),
            validate(selection, catalog),
        )
    }

    @Test fun `valid selections have no violations`() {
        listOf(X, Y, Z, Selection("croissant")).forEach { assertEquals(emptyList<String>(), ids(it)) }
    }

    @Test fun `milk max is total units over all options`() {
        assertEquals(listOf("milk"), ids(Selection("latte", "large", mapOf("oat" to 1, "almond" to 1))))
        assertEquals(listOf("milk"), ids(Selection("latte", "large", mapOf("oat" to 2))))
    }

    @Test fun `max per option`() {
        assertEquals(listOf("syrup"), ids(Selection("latte", "large", mapOf("vanilla" to 2))))
    }

    @Test fun `a group applies only to products that list it`() {
        assertEquals(listOf("option"), ids(Selection("iced-tea", "large", mapOf("oat" to 1))))
    }

    @Test fun `size on a product without sizes, and an unknown size`() {
        assertEquals(listOf("size"), ids(Selection("brownie", "large")))
        assertEquals(listOf("size"), ids(Selection("latte", "huge")))
    }

    @Test fun `options with quantity zero count as not picked`() {
        assertTrue(ids(Selection("latte", "large", mapOf("hazelnut" to 0, "oat" to 0))).isEmpty())
    }

    @Test fun `negative quantities are rejected`() {
        assertEquals(listOf("option"), ids(Selection("latte", "large", mapOf("extra-shot" to -1))))
    }

    @Test fun `product missing from the catalog`() {
        assertEquals(listOf("product"), ids(Selection("gone")))
    }

    @Test fun `limits and rules come from the catalog, not from code`() {
        val other = Catalog(
            version = 9,
            vatBasisPoints = 0,
            products = listOf(Product("pizza", "Pizza", "HOT", 100, groupIds = listOf("top"))),
            groups = listOf(
                ModifierGroup("top", "Toppings", max = 3, options = listOf(Option("a", "A", 1), Option("b", "B", 1)))
            ),
            requires = listOf(RequiresRule("RX", "a", listOf("b"))),
        )
        assertEquals(listOf("top", "RX"), ids(Selection("pizza", options = mapOf("a" to 4)), other))
        assertEquals(emptyList<String>(), ids(Selection("pizza", options = mapOf("a" to 2, "b" to 1)), other))
    }
}
