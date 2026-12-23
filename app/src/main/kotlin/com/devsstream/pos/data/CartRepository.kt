package com.devsstream.pos.data

import androidx.room.withTransaction
import com.devsstream.pos.domain.OrderLine
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class Cart(val lines: List<OrderLine> = emptyList(), val coupon: String? = null)

/** The cart is stored in Room so that it also survives a killed app. */
@Singleton
class CartRepository @Inject constructor(private val db: PosDatabase) {
    private val dao = db.catalogAndCart()

    val cart: Flow<Cart> = dao.observeCart().map(::decode)

    suspend fun current(): Cart = decode(dao.cart())

    suspend fun add(line: OrderLine) = update { cart ->
        val index = cart.lines.indexOfFirst { it.selection == line.selection }
        if (index < 0) {
            cart.copy(lines = cart.lines + line)
        } else {
            val merged = line.copy(quantity = cart.lines[index].quantity + line.quantity)
            cart.copy(lines = cart.lines.toMutableList().also { it[index] = merged })
        }
    }

    /** A quantity of 0 removes the line. */
    suspend fun setQuantity(line: OrderLine, quantity: Int) = update { cart ->
        cart.copy(
            lines = cart.lines.mapNotNull {
                if (it.selection != line.selection) it else it.copy(quantity = quantity).takeIf { quantity > 0 }
            }
        )
    }

    suspend fun setCoupon(code: String) = update { it.copy(coupon = code.trim().ifEmpty { null }) }

    private suspend fun update(change: (Cart) -> Cart) = db.withTransaction {
        dao.saveCart(CartEntity(json = Json.encodeToString(change(current()))))
    }

    private fun decode(json: String?): Cart = json?.let { Json.decodeFromString<Cart>(it) } ?: Cart()
}
