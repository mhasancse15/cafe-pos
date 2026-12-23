package com.devsstream.pos.domain

import java.time.Instant
import java.time.LocalTime
import java.time.OffsetDateTime
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/**
 * Everything the shop can change without an app release. The engine and the UI only know these
 * *shapes*; ids, prices, limits and percentages are always data.
 */
@Serializable
data class Catalog(
    val version: Int,
    val vatBasisPoints: Long,
    val products: List<Product>,
    val groups: List<ModifierGroup> = emptyList(),
    val requires: List<RequiresRule> = emptyList(),
    val excludes: List<ExcludesRule> = emptyList(),
    val promotions: List<Promotion> = emptyList(),
) {
    fun product(id: String): Product? = products.find { it.id == id }

    /** Only the groups this product lists; ids with no matching group are ignored. */
    fun groupsOf(product: Product): List<ModifierGroup> =
        product.groupIds.mapNotNull { id -> groups.find { it.id == id } }

    fun optionName(id: String): String =
        groups.firstNotNullOfOrNull { group -> group.options.find { it.id == id } }?.name ?: id
}

@Serializable
data class Product(
    val id: String,
    val name: String,
    val category: String,
    val basePrice: Long,
    val sizes: List<Size> = emptyList(),
    val groupIds: List<String> = emptyList(),
)

@Serializable
data class Size(val id: String, val name: String, val priceDelta: Long)

/** A null limit means "no such limit". Option ids are unique across the whole catalog. */
@Serializable
data class ModifierGroup(
    val id: String,
    val name: String,
    val max: Int? = null,
    val maxDistinct: Int? = null,
    val maxPerOption: Int? = null,
    val options: List<Option>,
)

@Serializable
data class Option(val id: String, val name: String, val price: Long)

/** [option] needs at least one of [anyOf]. */
@Serializable
data class RequiresRule(val id: String, val option: String, val anyOf: List<String>)

/** [option] cannot be combined with any of [with]. */
@Serializable
data class ExcludesRule(val id: String, val option: String, val with: List<String>)

@Serializable
sealed interface Promotion {
    val id: String
    val name: String

    /** For every [groupSize] units of [category] in the order, the cheapest unit is free. */
    @Serializable
    @SerialName("cheapestFree")
    data class CheapestFree(
        override val id: String,
        override val name: String,
        val category: String,
        val groupSize: Int,
    ) : Promotion

    /** [basisPoints] off every [category] line while the shop's time is in [from, until). */
    @Serializable
    @SerialName("timeWindowPercent")
    data class TimeWindowPercent(
        override val id: String,
        override val name: String,
        val category: String,
        val basisPoints: Long,
        @Serializable(LocalTimeSerializer::class) val from: LocalTime,
        @Serializable(LocalTimeSerializer::class) val until: LocalTime,
    ) : Promotion

    /** [amountOff] when the subtotal is at least [minSubtotal]. Competes with [Coupon]. */
    @Serializable
    @SerialName("threshold")
    data class Threshold(
        override val id: String,
        override val name: String,
        val minSubtotal: Long,
        val amountOff: Long,
    ) : Promotion

    /** [basisPoints] of the subtotal, at most [cap], strictly before [validBefore]. */
    @Serializable
    @SerialName("coupon")
    data class Coupon(
        override val id: String,
        override val name: String,
        val code: String,
        val basisPoints: Long,
        val cap: Long,
        @Serializable(InstantSerializer::class) val validBefore: Instant,
    ) : Promotion
}

object LocalTimeSerializer : KSerializer<LocalTime> {
    override val descriptor = PrimitiveSerialDescriptor("LocalTime", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: LocalTime) = encoder.encodeString(value.toString())
    override fun deserialize(decoder: Decoder): LocalTime = LocalTime.parse(decoder.decodeString())
}

/** Reads ISO-8601 with any offset, e.g. 2026-12-01T00:00:00+06:00; writes UTC. */
object InstantSerializer : KSerializer<Instant> {
    override val descriptor = PrimitiveSerialDescriptor("Instant", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: Instant) = encoder.encodeString(value.toString())
    override fun deserialize(decoder: Decoder): Instant =
        OffsetDateTime.parse(decoder.decodeString()).toInstant()
}
