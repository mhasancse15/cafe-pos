package com.devsstream.pos.domain

import com.devsstream.pos.backend.FakeData
import java.time.Instant
import java.time.LocalDateTime

val catalog = FakeData.catalogV1()

/** Shop time (Asia/Dhaka), e.g. at("2026-11-20T15:30:00"). */
fun at(dhaka: String): Instant = LocalDateTime.parse(dhaka).atZone(SHOP_ZONE).toInstant()

fun bdt(amount: String): Long = parseBdt(amount)!!

val X = Selection("latte", "large", mapOf("oat" to 1, "extra-shot" to 1, "vanilla" to 1))
val Y = Selection("americano", "regular", mapOf("extra-shot" to 2, "caramel" to 1))
val Z = Selection("iced-tea", "large", mapOf("vanilla" to 1))

/** The order used by TC-06 to TC-09. */
val tc06Lines = listOf(
    OrderLine(X, 2),
    OrderLine(Selection("croissant"), 2),
    OrderLine(Selection("brownie"), 2),
)
