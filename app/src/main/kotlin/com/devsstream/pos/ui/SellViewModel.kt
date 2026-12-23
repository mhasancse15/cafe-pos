package com.devsstream.pos.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.devsstream.pos.data.Cart
import com.devsstream.pos.data.CartRepository
import com.devsstream.pos.data.CatalogRepository
import com.devsstream.pos.data.OrderRepository
import com.devsstream.pos.data.Outcome
import com.devsstream.pos.domain.Catalog
import com.devsstream.pos.domain.OrderLine
import com.devsstream.pos.domain.PricedOrder
import com.devsstream.pos.domain.TrustedClock
import com.devsstream.pos.domain.TrustedTime
import com.devsstream.pos.domain.Violation
import com.devsstream.pos.domain.priceOrder
import com.devsstream.pos.domain.validate
import com.devsstream.pos.platform.Connectivity
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class CartLine(val line: OrderLine, val name: String, val violations: List<Violation>)

data class SellState(
    val catalog: Catalog,
    val cart: List<CartLine>,
    val coupon: String?,
    val time: TrustedTime,
    val online: Boolean,
    /** Null when the cart is empty or has an item that is no longer valid. */
    val preview: PricedOrder?,
)

@HiltViewModel
class SellViewModel @Inject constructor(
    private val catalogs: CatalogRepository,
    private val carts: CartRepository,
    private val orders: OrderRepository,
    clock: TrustedClock,
    connectivity: Connectivity,
) : ViewModel() {

    private val everySecond = flow { while (true) { emit(clock.now()); delay(1_000) } }

    val message = MutableStateFlow<String?>(null)

    /** Null until the first catalog has arrived. */
    val state: StateFlow<SellState?> =
        combine(catalogs.catalog, carts.cart, everySecond, connectivity.online, ::toState)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private fun toState(catalog: Catalog?, cart: Cart, time: TrustedTime?, online: Boolean): SellState? {
        if (catalog == null || time == null) return null
        val lines = cart.lines.map {
            CartLine(
                it,
                catalog.product(it.selection.productId)?.name ?: it.selection.productId,
                validate(it.selection, catalog),
            )
        }
        val canPrice = lines.isNotEmpty() && lines.all { it.violations.isEmpty() }
        return SellState(
            catalog, lines, cart.coupon, time, online,
            if (canPrice) priceOrder(cart.lines, catalog, cart.coupon, time.instant) else null,
        )
    }

    fun add(line: OrderLine) = viewModelScope.launch { carts.add(line) }

    fun setQuantity(line: OrderLine, quantity: Int) = viewModelScope.launch { carts.setQuantity(line, quantity) }

    fun setCoupon(code: String) = viewModelScope.launch { carts.setCoupon(code) }

    fun pay() = viewModelScope.launch {
        val catalog = catalogs.current() ?: return@launch
        val result = orders.open(carts.current(), catalog)
        message.value = (result as? Outcome.Rejected)?.message
    }
}
