package com.revon.revoncustomer.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogTest {
    private fun rest(id: String, open: Boolean = true, vararg x: Pair<String, Any?>) = Restaurant.from(
        id, mapOf("name" to "R $id", "cuisine" to "South Indian, Chinese", "isOpen" to open) + x
    )

    private fun dish(id: String, rid: String = "r1", vararg x: Pair<String, Any?>) = Dish.from(
        id, rid, "R $rid", mapOf("name" to "Dish $id", "price" to 100, "isAvailable" to true) + x
    )!!

    private fun order(id: String, at: Long, vararg items: String) = Order.from(
        id, mapOf("restaurantId" to "r1", "orderStatus" to "delivered",
            "items" to items.map { mapOf("itemId" to it, "name" to it, "quantity" to 1) }), at, at
    )

    private fun places(vararg d: Dish, open: Boolean = true) =
        Catalog.places(listOf(rest("r1", open)), d.groupBy { it.restaurantId })

    @Test fun legacyDishParsesWithoutStockFields() {
        val d = dish("a", "r1", "isVeg" to true)
        assertEquals(FoodType.VEG, d.foodType)
        assertEquals(50, d.maxQuantity)
        assertFalse(d.soldOut)
        assertNull(d.discountPercent)
    }

    @Test fun unsellableDocumentsAreDropped() {
        assertNull(Dish.from("a", "r", "R", mapOf("name" to "", "price" to 1)))
        assertNull(Dish.from("a", "r", "R", mapOf("name" to "x")))
        assertNull(Dish.from("a", "r", "R", mapOf("name" to "x", "price" to Double.NaN)))
        assertNull(Dish.from("a", "r", "R", mapOf("name" to "x", "price" to -1)))
    }

    @Test fun stockLimitsQuantity() {
        val d = dish("a", "r1", "trackStock" to true, "availableQuantity" to 3, "lowStockThreshold" to 5)
        assertEquals(3, d.maxQuantity)
        assertEquals(3, d.onlyLeft)
        assertEquals(0, dish("b", "r1", "isAvailable" to false).maxQuantity)
        assertTrue(dish("c", "r1", "trackStock" to true, "availableQuantity" to 0).soldOut)
        assertEquals(50, dish("d", "r1", "trackStock" to true, "availableQuantity" to 900).maxQuantity)
    }

    @Test fun zeroRatingMeansUnrated() {
        assertNull(rest("a", true, "rating" to 0.0).rating)
        assertNull(rest("a", true, "deliveryTimeMinutes" to 0).deliveryMinutes)
        assertEquals(4.5, rest("a", true, "rating" to 4.5).rating!!, 0.0)
    }

    @Test fun sectionsUseOnlyWhatCanBeOrdered() {
        val p = places(
            dish("a", "r1", "price" to 80, "listPrice" to 100, "soldQuantity" to 4),
            dish("b", "r1", "price" to 50, "listPrice" to 100, "isAvailable" to false, "soldQuantity" to 9),
            dish("c", "r1", "price" to 151)
        )
        assertEquals(listOf("a"), Catalog.offers(p).map { it.id })
        assertEquals(20, Catalog.offers(p).single().discountPercent)
        assertEquals(listOf("a"), Catalog.bestsellers(p).map { it.id })
        assertEquals(listOf("a"), Catalog.budget(p).map { it.id })
        assertTrue(Catalog.topRated(p).isEmpty())
        assertTrue(Catalog.offers(places(dish("a", "r1", "listPrice" to 200), open = false)).isEmpty())
    }

    @Test fun orderAgainIsMostRecentFirstAndStillAvailable() {
        val p = places(dish("a"), dish("b"), dish("c", "r1", "isAvailable" to false))
        assertEquals(listOf("b", "a"), Catalog.orderAgain(p, listOf(order("1", 1, "a", "c"), order("2", 2, "b"))).map { it.id })
    }

    @Test fun recommendationsFollowHistory() {
        val p = places(dish("a", "r1", "category" to "Pizza"), dish("b", "r1", "category" to "Dosa"), dish("c", "r1", "category" to "Dosa"))
        assertEquals("b", Catalog.recommended(p, listOf(order("1", 1, "c")), emptySet()).first().id)
        assertEquals("a", Catalog.recommended(p, emptyList(), setOf("a")).first().id)
    }

    @Test fun categoriesMatchWholeWordStarts() {
        assertTrue(FoodCategory.SOUTH_INDIAN.matches(dish("a", "r1", "name" to "Masala Dosa")))
        assertFalse(FoodCategory.BEVERAGE.matches(dish("a", "r1", "name" to "Steak")))
        assertEquals(listOf(FoodCategory.BIRYANI, FoodCategory.CHICKEN), Catalog.categories(places(dish("a", "r1", "name" to "Chicken Biryani"))))
    }

    @Test fun searchCoversDishesRestaurantsAndCuisines() {
        val p = places(dish("a", "r1", "name" to "Masala Dosa"), dish("b", "r1", "name" to "Idli"))
        assertEquals(listOf("a"), Catalog.searchDishes(p, " dosa masala ").map { it.id })
        assertEquals(1, Catalog.searchPlaces(p, "chinese").size)
        assertEquals(0, Catalog.searchPlaces(p, "sushi").size)
        assertEquals(listOf("Masala Dosa"), Catalog.suggestions(p, "mas"))
        assertTrue(Catalog.searchDishes(p, "  ").isEmpty())
    }

    @Test fun everyFilterNarrows() {
        val veg = Place(rest("v", true, "rating" to 4.6, "deliveryTimeMinutes" to 20, "cuisine" to "Italian"), listOf(dish("a", "v", "isVeg" to true, "price" to 90, "listPrice" to 100)))
        val non = Place(rest("n", false), listOf(dish("b", "n", "price" to 400)))
        val all = listOf(non, veg)
        fun ids(f: Filters) = Catalog.apply(all, f).map { it.restaurant.id }
        assertEquals(listOf("v", "n"), ids(Filters()))
        for (f in listOf(Filters(openNow = true), Filters(pureVeg = true), Filters(offers = true), Filters(cuisines = setOf("italian")),
            Filters(maxPrice = 200), Filters(minRating = 4.0), Filters(maxMinutes = 30))) assertEquals("$f", listOf("v"), ids(f))
        assertEquals(listOf("v", "n"), ids(Filters(sort = SortBy.PRICE)))
        assertEquals(3, Filters(cuisines = setOf("a", "b"), maxPrice = 1).sheetCount)
        assertEquals(listOf("a"), Catalog.applyToDishes(all.flatMap { it.dishes }, all, Filters(openNow = true)).map { it.id })
    }

    @Test fun cartIsCheckedAgainstTheLiveMenu() {
        val menu = listOf(
            dish("ok", "r1", "price" to 80, "listPrice" to 100), dish("few", "r1", "trackStock" to true, "availableQuantity" to 1),
            dish("off", "r1", "isAvailable" to false), dish("gone", "r1", "isAvailable" to false, "trackStock" to true, "availableQuantity" to 0)
        ).associateBy { it.id }
        fun saved(id: String, q: Int) = Triple(id, q, "Old" to 10.0)
        val ok = CartRules.check(listOf(saved("ok", 2)), menu, true)
        assertTrue(ok.canCheckout)
        assertEquals(160.0, ok.subtotal, 0.0)
        assertEquals(40.0, ok.savings, 0.0)
        val bad = CartRules.check(listOf(saved("few", 2), saved("off", 1), saved("gone", 1), saved("x", 1), saved("ok", 51)), menu, true)
        assertEquals(listOf("Only 1 left", "Currently unavailable", "Sold out", "No longer on the menu", "You can order up to 50"), bad.lines.map { it.problem })
        assertFalse(bad.canCheckout)
        assertFalse(CartRules.check(listOf(saved("ok", 1)), menu, false).canCheckout)
        assertFalse(CartRules.check(emptyList(), menu, true).canCheckout)
    }

    @Test fun moneyDoesNotDrift() {
        assertEquals(0.3, Money.sum(listOf(0.1, 0.2)), 0.0)
        assertEquals(59.97, Money.times(19.99, 3), 0.0)
        assertEquals("₹149", Money.rupees(149.0))
        assertEquals("₹99.50", Money.rupees(99.5))
    }

    @Test fun orderStatusesMapAndEnd() {
        assertEquals(7, OrderStatus.timeline.size)
        assertEquals(OrderStatus.REJECTED, OrderStatus.from("rejected"))
        assertEquals(OrderStatus.ACCEPTED, OrderStatus.from("confirmed"))
        assertFalse(OrderStatus.from("cancelled").isActive)
        assertTrue(OrderStatus.from("accepted").canCancel)
        assertFalse(OrderStatus.from("preparing").canCancel)
        assertEquals(OrderStatus.UNKNOWN, OrderStatus.from("new_future_state"))
    }

    @Test fun addressRules() {
        val good = "12 Long Enough Street, Chennai 600001"
        assertNull(AddressText.problem(good, ""))
        assertTrue(AddressText.problem("short 600001", "") != null)
        assertTrue(AddressText.problem("12 Long Enough Street, Chennai", "gate 600001") != null)
        assertTrue(AddressText.problem(good, "x".repeat(480)) != null)
        assertEquals(good, AddressText.combine(" $good ", " "))
        assertEquals("$good\nInstructions: Ring twice", AddressText.combine(good, "Ring twice"))
    }
}
