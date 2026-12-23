package com.devsstream.pos.domain

import kotlinx.serialization.Serializable

/** What the cashier picked for one item. [options] maps option id to quantity. */
@Serializable
data class Selection(
    val productId: String,
    val sizeId: String? = null,
    val options: Map<String, Int> = emptyMap(),
)

/** [ruleId] is the id of the group or rule that was broken, or "size" / "product" / "option". */
data class Violation(val ruleId: String, val message: String)

/** Returns every violation, not just the first. An empty list means the item can be added. */
fun validate(selection: Selection, product: Product, catalog: Catalog): List<Violation> = buildList {
    val picked = selection.options.filterValues { it != 0 }
    val groups = catalog.groupsOf(product)

    addAll(sizeViolations(selection.sizeId, product))

    // Options that do not exist on this product, e.g. milk in an iced tea or an option removed
    // from a newer catalog.
    val allowed = groups.flatMap { group -> group.options.map { it.id } }.toSet()
    (picked.keys - allowed).forEach {
        add(Violation("option", "${catalog.optionName(it)} is not available for ${product.name}"))
    }
    picked.filterValues { it < 0 }.keys.forEach {
        add(Violation("option", "${catalog.optionName(it)} has an invalid quantity"))
    }

    groups.forEach { addAll(limitViolations(it, picked)) }

    catalog.requires.forEach { rule ->
        if (rule.option in picked && rule.anyOf.none { it in picked }) {
            add(
                Violation(
                    rule.id,
                    "${catalog.optionName(rule.option)} requires " +
                        rule.anyOf.joinToString(" or ") { catalog.optionName(it) },
                )
            )
        }
    }
    catalog.excludes.forEach { rule ->
        val clashes = rule.with.filter { it in picked }
        if (rule.option in picked && clashes.isNotEmpty()) {
            add(
                Violation(
                    rule.id,
                    "${catalog.optionName(rule.option)} cannot be combined with " +
                        clashes.joinToString(" or ") { catalog.optionName(it) },
                )
            )
        }
    }
}

/** Same rules for a stored selection whose product may no longer exist in a newer catalog. */
fun validate(selection: Selection, catalog: Catalog): List<Violation> {
    val product = catalog.product(selection.productId)
        ?: return listOf(Violation("product", "This product is no longer in the catalog"))
    return validate(selection, product, catalog)
}

private fun sizeViolations(sizeId: String?, product: Product): List<Violation> = when {
    product.sizes.isEmpty() && sizeId != null ->
        listOf(Violation("size", "${product.name} has no sizes"))
    product.sizes.isNotEmpty() && sizeId == null ->
        listOf(Violation("size", "Choose a size for ${product.name}"))
    product.sizes.isNotEmpty() && product.sizes.none { it.id == sizeId } ->
        listOf(Violation("size", "This size is not available for ${product.name}"))
    else -> emptyList()
}

private fun limitViolations(group: ModifierGroup, picked: Map<String, Int>): List<Violation> = buildList {
    val inGroup = group.options.filter { it.id in picked }
    val units = inGroup.sumOf { picked.getValue(it.id) }

    if (group.max != null && units > group.max) {
        add(Violation(group.id, "${group.name}: at most ${group.max} in total"))
    }
    if (group.maxDistinct != null && inGroup.size > group.maxDistinct) {
        add(Violation(group.id, "${group.name}: at most ${group.maxDistinct} different"))
    }
    if (group.maxPerOption != null) {
        inGroup.filter { picked.getValue(it.id) > group.maxPerOption }.forEach {
            add(Violation(group.id, "${it.name}: at most ${group.maxPerOption} each"))
        }
    }
}
