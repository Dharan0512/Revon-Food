package com.revon.revoncustomer.data

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

/** Everything the discovery screens derive from real restaurants, menus and orders. */

enum class FoodCategory(val label: String, private val words: List<String>) {
    BIRYANI("Biryani", listOf("biryani", "biriyani", "pulao")),
    PIZZA("Pizza", listOf("pizza")),
    BURGER("Burgers", listOf("burger")),
    SOUTH_INDIAN("South Indian", listOf("south indian", "dosa", "idli", "idly", "vada", "pongal", "uttapam", "sambar", "parotta", "appam")),
    CHINESE("Chinese", listOf("chinese", "noodle", "fried rice", "manchurian", "schezwan", "momo")),
    CHICKEN("Chicken", listOf("chicken", "tandoori", "kebab", "kabab")),
    HEALTHY("Healthy", listOf("salad", "healthy", "sprout", "bowl")),
    DESSERT("Desserts", listOf("dessert", "cake", "ice cream", "sweet", "gulab", "halwa", "pastry", "brownie")),
    BEVERAGE("Beverages", listOf("beverage", "drink", "coffee", "tea", "juice", "shake", "lassi", "soda", "mojito"));

    fun matches(dish: Dish): Boolean {
        val text = "${dish.name} ${dish.category}".lowercase(Locale.ROOT)
        return words.any { Regex("\\b${Regex.escape(it)}").containsMatchIn(text) }
    }
}

enum class SortBy(val label: String) {
    RELEVANCE("Recommended"), DISTANCE("Nearest first"), PRICE("Price: low to high"),
    RATING("Highest rated"), TIME("Fastest delivery")
}

data class Filters(
    val openNow: Boolean = false, val pureVeg: Boolean = false, val offers: Boolean = false,
    val cuisines: Set<String> = emptySet(), val maxPrice: Int? = null, val minRating: Double? = null,
    val maxMinutes: Int? = null, val sort: SortBy = SortBy.RELEVANCE
) {
    val sheetCount: Int
        get() = cuisines.size + listOf(maxPrice, minRating, maxMinutes).count { it != null }
    val isEmpty: Boolean get() = this == Filters(sort = sort)
}

data class Place(val restaurant: Restaurant, val dishes: List<Dish>) {
    val sellable: List<Dish> get() = if (restaurant.isOpen) dishes.filter { it.maxQuantity > 0 } else emptyList()
    val coverUrl: String
        get() = restaurant.imageUrl.ifBlank { dishes.firstOrNull { it.imageUrl.isNotBlank() }?.imageUrl.orEmpty() }
    val isPureVeg: Boolean get() = dishes.isNotEmpty() && dishes.all { it.foodType == FoodType.VEG }
    val bestDiscount: Int? get() = sellable.mapNotNull { it.discountPercent }.maxOrNull()
    val typicalPrice: Double?
        get() = dishes.map { it.price }.sorted().let { if (it.isEmpty()) null else it[it.size / 2] }
}

object Catalog {
    const val BUDGET_LIMIT = 150

    fun places(restaurants: List<Restaurant>, menus: Map<String, List<Dish>>): List<Place> =
        restaurants.map { Place(it, menus[it.id].orEmpty()) }

    /** Open places first, then nearest: the order people can actually use. */
    fun popular(places: List<Place>): List<Place> = places.sortedWith(
        compareByDescending<Place> { it.restaurant.isOpen }
            .thenByDescending { p -> p.dishes.sumOf { it.sold } }
            .thenBy { it.restaurant.distanceKm ?: Double.MAX_VALUE }
    )

    private fun sellable(places: List<Place>) = places.flatMap { it.sellable }

    fun offers(places: List<Place>): List<Dish> =
        sellable(places).filter { it.discountPercent != null }.sortedByDescending { it.discountPercent }

    fun bestsellers(places: List<Place>): List<Dish> =
        sellable(places).filter { it.sold > 0 }.sortedByDescending { it.sold }

    fun budget(places: List<Place>): List<Dish> =
        sellable(places).filter { it.price > 0 && it.price <= BUDGET_LIMIT }.sortedBy { it.price }

    fun topRated(places: List<Place>): List<Place> =
        places.filter { (it.restaurant.rating ?: 0.0) >= 4.0 }.sortedByDescending { it.restaurant.rating }

    fun categories(places: List<Place>): List<FoodCategory> {
        val dishes = places.flatMap { it.dishes }
        return FoodCategory.entries.filter { c -> dishes.any(c::matches) }
    }

    /** Dishes from past orders that can be ordered again right now, most recent first. */
    fun orderAgain(places: List<Place>, orders: List<Order>): List<Dish> {
        val byKey = sellable(places).associateBy { it.restaurantId to it.id }
        return orders.sortedByDescending { it.createdAtMs ?: 0 }
            .flatMap { o -> o.lines.map { o.restaurantId to it.itemId } }
            .distinct().mapNotNull(byKey::get)
    }

    /** Ranked by what this customer ordered or saved; falls back to popularity and photos. */
    fun recommended(places: List<Place>, orders: List<Order>, favourites: Set<String>): List<Dish> {
        val all = places.flatMap { it.dishes }.associateBy { it.restaurantId to it.id }
        val liked = orders.flatMap { o -> o.lines.mapNotNull { all[o.restaurantId to it.itemId] } } +
            all.values.filter { it.id in favourites }
        val categoryScore = liked.groupingBy { it.category.lowercase(Locale.ROOT) }.eachCount()
        val placeScore = liked.groupingBy { it.restaurantId }.eachCount()
        return sellable(places).sortedWith(
            compareByDescending<Dish> {
                2 * (categoryScore[it.category.lowercase(Locale.ROOT)] ?: 0) + (placeScore[it.restaurantId] ?: 0)
            }.thenByDescending { it.imageUrl.isNotBlank() }.thenByDescending { it.sold }
                .thenBy { it.displayOrder }.thenBy { it.name }
        )
    }

    // ------------------------------------------------------------------ search

    private fun words(query: String) =
        query.lowercase(Locale.ROOT).split(Regex("\\s+")).filter { it.isNotEmpty() }

    fun matches(dish: Dish, query: String): Boolean {
        val text = "${dish.name} ${dish.category} ${dish.description}".lowercase(Locale.ROOT)
        return words(query).all { it in text }
    }

    fun searchDishes(places: List<Place>, query: String): List<Dish> =
        if (words(query).isEmpty()) emptyList() else places.flatMap { it.dishes }
            .filter { matches(it, query) }
            .sortedWith(
                compareByDescending<Dish> { it.maxQuantity > 0 }
                    .thenByDescending { it.name.startsWith(query.trim(), ignoreCase = true) }
                    .thenByDescending { it.sold }.thenBy { it.name }
            )

    fun searchPlaces(places: List<Place>, query: String): List<Place> {
        val words = words(query)
        return if (words.isEmpty()) places else places.filter { p ->
            val text = "${p.restaurant.name} ${p.restaurant.cuisine}".lowercase(Locale.ROOT)
            words.all { it in text } || p.dishes.any { matches(it, query) }
        }
    }

    fun suggestions(places: List<Place>, query: String): List<String> {
        val q = query.trim()
        if (q.length < 2) return emptyList()
        return (places.map { it.restaurant.name } + places.flatMap { it.restaurant.cuisines } +
            places.flatMap { p -> p.dishes.map { it.name } })
            .filter { it.contains(q, ignoreCase = true) && !it.equals(q, ignoreCase = true) }
            .distinctBy { it.lowercase(Locale.ROOT) }
            .sortedByDescending { it.startsWith(q, ignoreCase = true) }.take(5)
    }

    // ----------------------------------------------------------------- filters

    fun cuisines(places: List<Place>): List<String> =
        places.flatMap { it.restaurant.cuisines }.distinctBy { it.lowercase(Locale.ROOT) }.sorted()

    fun hasRatings(places: List<Place>) = places.any { it.restaurant.rating != null }
    fun hasTimes(places: List<Place>) = places.any { it.restaurant.deliveryMinutes != null }

    fun apply(places: List<Place>, f: Filters): List<Place> {
        val kept = places.filter { p ->
            val r = p.restaurant
            (!f.openNow || r.isOpen) && (!f.pureVeg || p.isPureVeg) &&
                (!f.offers || p.bestDiscount != null) &&
                (f.cuisines.isEmpty() || r.cuisines.any { c -> f.cuisines.any { it.equals(c, true) } }) &&
                (f.maxPrice == null || p.typicalPrice?.let { it <= f.maxPrice } == true) &&
                (f.minRating == null || (r.rating ?: 0.0) >= f.minRating) &&
                (f.maxMinutes == null || r.deliveryMinutes?.let { it <= f.maxMinutes } == true)
        }
        return when (f.sort) {
            SortBy.RELEVANCE -> popular(kept)
            SortBy.DISTANCE -> kept.sortedBy { it.restaurant.distanceKm ?: Double.MAX_VALUE }
            SortBy.PRICE -> kept.sortedBy { it.typicalPrice ?: Double.MAX_VALUE }
            SortBy.RATING -> kept.sortedByDescending { it.restaurant.rating ?: 0.0 }
            SortBy.TIME -> kept.sortedBy { it.restaurant.deliveryMinutes ?: Int.MAX_VALUE }
        }
    }

    fun applyToDishes(dishes: List<Dish>, places: List<Place>, f: Filters): List<Dish> {
        val byId = places.associateBy { it.restaurant.id }
        return dishes.filter { d ->
            val r = byId[d.restaurantId]?.restaurant
            (!f.openNow || r?.isOpen == true) && (!f.pureVeg || d.foodType == FoodType.VEG) &&
                (!f.offers || d.discountPercent != null) &&
                (f.cuisines.isEmpty() || r?.cuisines?.any { c -> f.cuisines.any { it.equals(c, true) } } == true) &&
                (f.maxPrice == null || d.price <= f.maxPrice) &&
                (f.minRating == null || (r?.rating ?: 0.0) >= f.minRating) &&
                (f.maxMinutes == null || r?.deliveryMinutes?.let { it <= f.maxMinutes } == true)
        }
    }

    /** Menu in category sections, in the order the restaurant set. */
    fun sections(dishes: List<Dish>): List<Pair<String, List<Dish>>> = dishes
        .sortedWith(compareBy<Dish> { it.displayOrder }.thenBy { it.name })
        .groupBy { it.category.ifBlank { "Menu" } }.toList()
}

data class CartLine(
    val id: String, val name: String, val quantity: Int, val price: Double, val listPrice: Double,
    val dish: Dish?, val problem: String?
) {
    val total: Double get() = Money.times(price, quantity)
}

data class CartCheck(val lines: List<CartLine>, val blocker: String?) {
    val subtotal: Double get() = Money.sum(lines.map { it.total })
    val savings: Double
        get() = Money.sum(lines.map { Money.times((it.listPrice - it.price).coerceAtLeast(0.0), it.quantity) })
    val canCheckout: Boolean get() = blocker == null && lines.isNotEmpty() && lines.all { it.problem == null }
}

object CartRules {
    const val MAX_LINES = 30 // The server accepts at most 30 different dishes.

    /** Saved cart against the live menu. [restaurantOpen] is null while it is still unknown. */
    fun check(
        saved: List<Triple<String, Int, Pair<String, Double>>>, menu: Map<String, Dish>, restaurantOpen: Boolean?
    ): CartCheck {
        val lines = saved.map { (id, quantity, info) ->
            val dish = menu[id]
            val problem = when {
                dish == null -> "No longer on the menu"
                dish.soldOut -> "Sold out"
                !dish.available -> "Currently unavailable"
                quantity > dish.maxQuantity ->
                    if (dish.trackStock && dish.quantity < Dish.MAX_PER_DISH) "Only ${dish.maxQuantity} left"
                    else "You can order up to ${Dish.MAX_PER_DISH}"
                else -> null
            }
            CartLine(
                id, dish?.name ?: info.first, quantity, dish?.price ?: info.second,
                dish?.listPrice ?: info.second, dish, problem
            )
        }
        val blocker = when {
            restaurantOpen == false -> "This restaurant is closed right now. Your cart is saved."
            lines.size > MAX_LINES -> "You can order up to $MAX_LINES different dishes at once."
            else -> null
        }
        return CartCheck(lines, blocker)
    }
}

object Money {
    fun times(price: Double, quantity: Int): Double =
        BigDecimal.valueOf(price).multiply(BigDecimal(quantity)).setScale(2, RoundingMode.HALF_UP).toDouble()

    fun sum(values: List<Double>): Double =
        values.fold(BigDecimal.ZERO) { a, b -> a + BigDecimal.valueOf(b) }.setScale(2, RoundingMode.HALF_UP).toDouble()

    fun rupees(value: Double): String = "₹" + String.format(Locale.US, "%,.2f", value).removeSuffix(".00")
}

/** Delivery instructions travel inside the address, the only text field placeOrder accepts. */
object AddressText {
    const val MAX = 500
    private val pin = Regex("\\b[1-9][0-9]{5}\\b")

    fun problem(address: String, instructions: String): String? = when {
        address.trim().length < 20 -> "Enter house number, building, street, area, city and PIN"
        !pin.containsMatchIn(address) -> "Include your 6-digit PIN code"
        combine(address, instructions).length > MAX -> "Address and instructions are too long"
        else -> null
    }

    fun combine(address: String, instructions: String): String {
        val note = instructions.trim()
        return if (note.isEmpty()) address.trim() else "${address.trim()}\nInstructions: $note"
    }
}
