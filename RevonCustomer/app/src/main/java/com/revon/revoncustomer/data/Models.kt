package com.revon.revoncustomer.data

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Plain models parsed from Firestore maps. No Android types, so they are unit-testable. */

enum class FoodType(val label: String) { VEG("Veg"), NON_VEG("Non-veg"), EGG("Egg") }

data class DishOption(val name: String, val price: Double)

data class Restaurant(
    val id: String, val name: String, val cuisine: String, val address: String,
    val description: String, val isOpen: Boolean, val latitude: Double?, val longitude: Double?,
    val rating: Double?, val deliveryMinutes: Int?, val imageUrl: String, val distanceKm: Double?
) {
    val cuisines: List<String>
        get() = cuisine.split(',', '/', '|', '&', '•').map { it.trim() }.filter { it.isNotEmpty() }

    companion object {
        fun from(id: String, m: Map<String, Any?>) = Restaurant(
            id = id, name = m.text("name").ifBlank { "Restaurant" }, cuisine = m.text("cuisine"),
            address = m.text("address"), description = m.text("description"),
            isOpen = m["isOpen"] == true,
            latitude = m.number("latitude")?.takeIf { it in -90.0..90.0 },
            longitude = m.number("longitude")?.takeIf { it in -180.0..180.0 },
            // Zero means "never rated", not a rating of zero.
            rating = m.number("rating")?.takeIf { it > 0.0 && it <= 5.0 },
            deliveryMinutes = m.number("deliveryTimeMinutes")?.toInt()?.takeIf { it > 0 },
            imageUrl = m.text("imageUrl").ifBlank { m.text("coverImageUrl") }, distanceKm = null
        )
    }
}

data class Dish(
    val id: String, val restaurantId: String, val restaurantName: String, val name: String,
    val description: String, val price: Double, val listPrice: Double, val category: String,
    val foodType: FoodType, val imageUrl: String, val prepMinutes: Int?, val available: Boolean,
    val trackStock: Boolean, val quantity: Int, val sold: Int, val lowThreshold: Int,
    val displayOrder: Int, val variants: List<DishOption>, val addOns: List<DishOption>
) {
    /** The server refuses more than 50 of one dish, and more than is in stock. */
    val maxQuantity: Int
        get() = if (!available) 0 else if (trackStock) min(MAX_PER_DISH, quantity) else MAX_PER_DISH

    val soldOut: Boolean get() = trackStock && quantity <= 0

    val discountPercent: Int?
        get() = if (listPrice > price && listPrice > 0)
            ((1 - price / listPrice) * 100).roundToInt().takeIf { it >= 1 } else null

    val onlyLeft: Int? get() = quantity.takeIf { available && trackStock && it in 1..lowThreshold }

    companion object {
        const val MAX_PER_DISH = 50

        /** Null when the document cannot be sold: no name, or a price the server rejects. */
        fun from(id: String, restaurantId: String, restaurantName: String, m: Map<String, Any?>): Dish? {
            val name = m.text("name").trim()
            val price = m.number("price")
            if (name.isEmpty() || price == null || !price.isFinite() || price < 0) return null
            val quantity = m.number("availableQuantity")
            return Dish(
                id = id, restaurantId = restaurantId, restaurantName = restaurantName, name = name,
                description = m.text("description").trim(), price = price,
                listPrice = m.number("listPrice") ?: price, category = m.text("category").trim(),
                foodType = when (m.text("foodType")) {
                    "veg" -> FoodType.VEG
                    "egg" -> FoodType.EGG
                    "nonveg" -> FoodType.NON_VEG
                    else -> if (m["isVeg"] == true) FoodType.VEG else FoodType.NON_VEG
                },
                imageUrl = m.text("imageUrl"), prepMinutes = m.number("prepMinutes")?.toInt(),
                available = m["isAvailable"] == true,
                trackStock = m["trackStock"] == true && quantity != null,
                quantity = quantity?.toInt()?.coerceAtLeast(0) ?: 0,
                sold = m.number("soldQuantity")?.toInt()?.coerceAtLeast(0) ?: 0,
                lowThreshold = m.number("lowStockThreshold")?.toInt()?.coerceAtLeast(0) ?: 0,
                displayOrder = m.number("displayOrder")?.toInt() ?: 0,
                variants = options(m["variants"]), addOns = options(m["addOns"])
            )
        }

        private fun options(value: Any?): List<DishOption> = (value as? List<*>).orEmpty().mapNotNull {
            val o = it as? Map<*, *> ?: return@mapNotNull null
            val name = o["name"] as? String ?: return@mapNotNull null
            DishOption(name, (o["price"] as? Number)?.toDouble() ?: 0.0)
        }
    }
}

data class OrderLine(val itemId: String, val name: String, val quantity: Int, val lineTotal: Double?)

data class Order(
    val id: String, val restaurantId: String, val restaurantName: String, val status: OrderStatus,
    val lines: List<OrderLine>, val subtotal: Double?, val deliveryFee: Double?,
    val platformFee: Double?, val total: Double, val address: String, val paymentMethod: String,
    val paymentStatus: String, val rejectionReason: String, val createdAtMs: Long?,
    val updatedAtMs: Long?, val distanceMeters: Int?
) {
    val shortId: String get() = id.takeLast(8).uppercase()
    val itemsText: String get() = lines.joinToString(", ") { "${it.quantity} × ${it.name}" }

    companion object {
        fun from(id: String, m: Map<String, Any?>, createdAtMs: Long?, updatedAtMs: Long?) = Order(
            id = id, restaurantId = m.text("restaurantId"),
            restaurantName = m.text("restaurantName").ifBlank { "Restaurant" },
            status = OrderStatus.from(m.text("orderStatus")),
            lines = (m["items"] as? List<*>).orEmpty().mapNotNull { entry ->
                val item = entry as? Map<*, *> ?: return@mapNotNull null
                OrderLine(
                    item["itemId"] as? String ?: "", item["name"] as? String ?: "Item",
                    (item["quantity"] as? Number)?.toInt() ?: 0,
                    (item["lineTotal"] as? Number)?.toDouble()
                )
            },
            subtotal = m.number("subtotal"), deliveryFee = m.number("deliveryFee"),
            platformFee = m.number("platformFee"), total = m.number("total") ?: 0.0,
            address = m.text("deliveryAddress"), paymentMethod = m.text("paymentMethod"),
            paymentStatus = m.text("paymentStatus"), rejectionReason = m.text("rejectionReason"),
            createdAtMs = createdAtMs, updatedAtMs = updatedAtMs,
            distanceMeters = m.number("roadDistanceMeters")?.toInt()
        )
    }
}

/** [step] is the position in the seven-step timeline, or -1 when the order ended early. */
enum class OrderStatus(val step: Int, val title: String, val message: String) {
    PLACED(0, "Order placed", "Waiting for the restaurant to accept"),
    ACCEPTED(1, "Accepted", "The restaurant has accepted your order"),
    PREPARING(2, "Preparing", "Your food is being prepared"),
    READY(3, "Ready for pickup", "Your order is packed and waiting for a rider"),
    PICKED_UP(4, "Picked up", "Your rider has collected the order"),
    ON_THE_WAY(5, "Out for delivery", "Your rider is on the way to you"),
    DELIVERED(6, "Delivered", "Enjoy your meal"),
    CANCELLED(-1, "Cancelled", "This order was cancelled"),
    REJECTED(-1, "Not accepted", "The restaurant could not take this order"),
    UNKNOWN(-1, "Updating", "Checking the latest status");

    val isActive: Boolean get() = this != DELIVERED && this != CANCELLED && this != REJECTED
    val canCancel: Boolean get() = this == PLACED || this == ACCEPTED

    companion object {
        val timeline: List<OrderStatus> = entries.filter { it.step >= 0 }.sortedBy { it.step }

        fun from(value: String): OrderStatus = when (value.lowercase()) {
            "placed" -> PLACED
            "accepted", "confirmed" -> ACCEPTED
            "preparing" -> PREPARING
            "ready_for_pickup" -> READY
            "picked_up" -> PICKED_UP
            "out_for_delivery" -> ON_THE_WAY
            "delivered" -> DELIVERED
            "cancelled", "canceled" -> CANCELLED
            "rejected" -> REJECTED
            else -> UNKNOWN
        }
    }
}

object Geo {
    /** Straight-line distance, as before. Road eligibility is decided at checkout. */
    fun distanceKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2.0) + cos(Math.toRadians(lat1)) *
            cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2.0)
        return 6371.0 * 2.0 * asin(min(1.0, sqrt(a)))
    }
}

internal fun Map<String, Any?>.text(key: String): String = this[key] as? String ?: ""
internal fun Map<String, Any?>.number(key: String): Double? = (this[key] as? Number)?.toDouble()
