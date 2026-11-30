package com.revon.revonrestaurantpartner

import java.math.BigDecimal
import java.util.Locale

enum class StockStatus(val key: String, val label: String, val color: Int) {
    IN_STOCK("in_stock", "In Stock", R.color.menu_status_in_stock),
    LOW_STOCK("low_stock", "Low Stock", R.color.menu_status_low_stock),
    OUT_OF_STOCK("out_of_stock", "Out of Stock", R.color.menu_status_out_of_stock),
    UNAVAILABLE("unavailable", "Unavailable", R.color.menu_status_unavailable);

    companion object {
        fun from(key: String) = entries.firstOrNull { it.key == key } ?: UNAVAILABLE
    }
}

enum class FoodType(val key: String, val label: String) {
    VEG("veg", "Veg"), NON_VEG("nonveg", "Non-Veg"), EGG("egg", "Egg");

    companion object {
        fun from(key: String) = entries.firstOrNull { it.key == key } ?: NON_VEG
    }
}

/** Serving hours mirror MEAL_WINDOWS in backend/src/menuInventory.ts. */
enum class MealWindow(val key: String, val label: String) {
    BREAKFAST("breakfast", "Breakfast (7–11 am)"),
    LUNCH("lunch", "Lunch (11 am–4 pm)"),
    DINNER("dinner", "Dinner (6–11 pm)"),
    MIDNIGHT("midnight", "Midnight (11 pm–7 am)")
}

enum class StockFilter(val label: String) {
    ALL("All stock"), AVAILABLE("Available now"), IN_STOCK("In stock"), LOW_STOCK("Low stock"),
    OUT_OF_STOCK("Out of stock"), UNAVAILABLE("Unavailable"), UNTRACKED("Stock not set");

    fun matches(dish: Dish): Boolean = when (this) {
        ALL -> true
        AVAILABLE -> dish.orderable
        IN_STOCK -> dish.status == StockStatus.IN_STOCK
        LOW_STOCK -> dish.status == StockStatus.LOW_STOCK
        OUT_OF_STOCK -> dish.status == StockStatus.OUT_OF_STOCK
        UNAVAILABLE -> dish.status == StockStatus.UNAVAILABLE
        UNTRACKED -> !dish.trackStock
    }
}

data class DishOption(val name: String, val price: Double)

data class Dish(
    val itemId: String, val name: String, val description: String, val category: String,
    val sku: String, val foodType: FoodType, val price: Double, val listPrice: Double,
    val discountedPrice: Double?, val imageUrl: String, val imagePath: String,
    val prepMinutes: Int?, val trackStock: Boolean, val availableQuantity: Int,
    val soldQuantity: Int, val lowStockThreshold: Int, val displayOrder: Int,
    val manuallyEnabled: Boolean, val variants: List<DishOption>, val addOns: List<DishOption>,
    val mealWindows: List<String>, val status: StockStatus, val inSchedule: Boolean,
    val orderable: Boolean, val updatedAtMs: Long?
) {
    val stockText: String
        get() = if (trackStock) {
            "$availableQuantity left  •  $soldQuantity sold  •  ${availableQuantity + soldQuantity} total"
        } else {
            "Stock not set – sold without a limit"
        }

    companion object {
        fun from(m: Map<*, *>) = Dish(
            itemId = m.str("itemId"), name = m.str("name"), description = m.str("description"),
            category = m.str("category"), sku = m.str("sku"),
            foodType = FoodType.from(m.str("foodType")),
            price = m.num("price") ?: 0.0, listPrice = m.num("listPrice") ?: 0.0,
            discountedPrice = m.num("discountedPrice"),
            imageUrl = m.str("imageUrl"), imagePath = m.str("imagePath"),
            prepMinutes = m.num("prepMinutes")?.toInt(),
            trackStock = m["trackStock"] == true,
            availableQuantity = m.num("availableQuantity")?.toInt() ?: 0,
            soldQuantity = m.num("soldQuantity")?.toInt() ?: 0,
            lowStockThreshold = m.num("lowStockThreshold")?.toInt() ?: 0,
            displayOrder = m.num("displayOrder")?.toInt() ?: 0,
            manuallyEnabled = m["manuallyEnabled"] == true,
            variants = options(m["variants"]), addOns = options(m["addOns"]),
            mealWindows = (m["mealWindows"] as? List<*>)?.mapNotNull { it as? String }.orEmpty(),
            status = StockStatus.from(m.str("status")), inSchedule = m["inSchedule"] != false,
            orderable = m["orderable"] == true, updatedAtMs = m.num("updatedAtMs")?.toLong()
        )

        private fun options(value: Any?): List<DishOption> = value.rows().map {
            DishOption(it.str("name"), it.num("price") ?: 0.0)
        }
    }
}

data class MenuSummary(
    val total: Int, val available: Int, val outOfStock: Int, val unavailable: Int, val lowStock: Int
)

data class RestaurantMenu(
    val dishes: List<Dish>, val categories: List<String>, val summary: MenuSummary
) {
    companion object {
        /** Null when the response is not one this app understands. */
        fun from(response: Map<*, *>): RestaurantMenu? {
            val summary = response["summary"] as? Map<*, *> ?: return null
            if (response["dishes"] !is List<*>) return null
            fun count(key: String) = summary.num(key)?.toInt() ?: 0
            return RestaurantMenu(
                response["dishes"].rows().map(Dish::from),
                (response["categories"] as? List<*>)?.mapNotNull { it as? String }.orEmpty(),
                MenuSummary(
                    count("total"), count("available"), count("outOfStock"),
                    count("unavailable"), count("lowStock")
                )
            )
        }
    }
}

data class StockEntry(
    val id: String, val itemName: String, val previous: Int, val next: Int, val difference: Int,
    val reason: String, val updatedBy: String, val createdAtMs: Long?
) {
    companion object {
        fun from(m: Map<*, *>) = StockEntry(
            m.str("id"), m.str("itemName"),
            m.num("previousQuantity")?.toInt() ?: 0, m.num("newQuantity")?.toInt() ?: 0,
            m.num("difference")?.toInt() ?: 0, m.str("reason"), m.str("updatedByName"),
            m.num("createdAtMs")?.toLong()
        )
    }
}

object MenuRules {
    const val PAGE_SIZE = 20
    private val MAX_PRICE = BigDecimal(100_000)

    fun filter(
        dishes: List<Dish>, query: String, category: String?, stock: StockFilter
    ): List<Dish> {
        val words = query.trim()
        return dishes.filter { dish ->
            (category == null || dish.category == category) && stock.matches(dish) &&
                (words.isEmpty() || listOf(dish.name, dish.sku, dish.category)
                    .any { it.contains(words, ignoreCase = true) })
        }
    }

    fun pageCount(size: Int): Int = maxOf(1, (size + PAGE_SIZE - 1) / PAGE_SIZE)

    fun <T> page(list: List<T>, page: Int): List<T> = list.drop(page * PAGE_SIZE).take(PAGE_SIZE)

    /** The server rejects more than two decimals, so the form does too. */
    fun price(text: String, allowZero: Boolean = false): Double? {
        val value = text.trim().toBigDecimalOrNull() ?: return null
        if (value.stripTrailingZeros().scale() > 2 || value > MAX_PRICE) return null
        if (value.signum() < 0 || (!allowZero && value.signum() == 0)) return null
        return value.toDouble()
    }

    fun whole(text: String, max: Int): Int? = text.trim().toIntOrNull()?.takeIf { it in 0..max }

    fun rupees(value: Double): String =
        "₹" + String.format(Locale.US, "%.2f", value).removeSuffix(".00")

    fun plain(value: Double): String =
        BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()
}

internal fun Map<*, *>.str(key: String): String = this[key] as? String ?: ""
internal fun Map<*, *>.num(key: String): Double? = (this[key] as? Number)?.toDouble()
internal fun Any?.rows(): List<Map<*, *>> =
    (this as? List<*>)?.mapNotNull { it as? Map<*, *> }.orEmpty()
