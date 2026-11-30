package com.revon.revoncustomer.data

import android.content.Context
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.revon.revoncustomer.CartStorage

data class CartState(
    val restaurantId: String? = null, val restaurantName: String = "",
    val items: List<CartStorage.Item> = emptyList()
) {
    val count: Int get() = items.sumOf { it.quantity }
    val total: Double get() = Money.sum(items.map { Money.times(it.price, it.quantity) })
    fun quantity(restaurantId: String, dishId: String): Int =
        if (restaurantId != this.restaurantId) 0 else items.firstOrNull { it.id == dishId }?.quantity ?: 0
}

/** The one cart, kept in CartStorage and observed by every screen. Main thread only. */
object Cart {
    private val live = MutableLiveData(CartState())
    val state: LiveData<CartState> get() = live
    val current: CartState get() = live.value ?: CartState()

    fun load(context: Context) {
        val items = CartStorage.load(context)
        live.value = CartState(
            CartStorage.getRestaurantId(context).takeIf { items.isNotEmpty() },
            CartStorage.getRestaurantName(context).orEmpty(), items
        )
    }

    /** True when adding from this restaurant would throw away another restaurant's cart. */
    fun conflictsWith(restaurantId: String): Boolean =
        current.items.isNotEmpty() && current.restaurantId != restaurantId

    fun setQuantity(context: Context, dish: Dish, quantity: Int) {
        val keep = if (conflictsWith(dish.restaurantId)) emptyList() else current.items
        val wanted = quantity.coerceAtLeast(0)
        val item = CartStorage.Item(dish.id, dish.name, dish.price, wanted)
        val items = if (keep.any { it.id == dish.id }) keep.map { if (it.id == dish.id) item else it } else keep + item
        store(context, dish.restaurantId, dish.restaurantName, items)
    }

    fun setQuantity(context: Context, dishId: String, quantity: Int) {
        val id = current.restaurantId ?: return
        store(context, id, current.restaurantName, current.items.map {
            if (it.id == dishId) it.copy(quantity = quantity.coerceAtLeast(0)) else it
        })
    }

    fun restore(context: Context, state: CartState) {
        state.restaurantId?.let { store(context, it, state.restaurantName, state.items) }
    }

    /** Names and prices follow the live menu; the server has the final say on price anyway. */
    fun refresh(context: Context, menu: Map<String, Dish>, restaurantName: String) {
        val id = current.restaurantId ?: return
        val items = current.items.map { item ->
            menu[item.id]?.let { item.copy(name = it.name, price = it.price) } ?: item
        }
        if (items != current.items || restaurantName != current.restaurantName) store(context, id, restaurantName, items)
    }

    fun clear(context: Context) {
        CartStorage.clear(context)
        live.value = CartState()
    }

    private fun store(context: Context, restaurantId: String, name: String, items: List<CartStorage.Item>) {
        val kept = items.filter { it.quantity > 0 }
        if (kept.isEmpty()) {
            clear(context)
            return
        }
        CartStorage.save(context, restaurantId, kept, name)
        live.value = CartState(restaurantId, name, kept)
    }
}
