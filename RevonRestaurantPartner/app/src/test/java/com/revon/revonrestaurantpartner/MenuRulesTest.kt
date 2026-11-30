package com.revon.revonrestaurantpartner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MenuRulesTest {
    private fun dish(vararg values: Pair<String, Any?>) = Dish.from(
        mapOf(
            "itemId" to "a", "name" to "Chicken Biryani", "category" to "Biryani", "sku" to "CB1",
            "foodType" to "nonveg", "price" to 250, "listPrice" to 250, "trackStock" to true,
            "availableQuantity" to 15, "soldQuantity" to 5, "status" to "in_stock",
            "manuallyEnabled" to true, "orderable" to true
        ) + values
    )

    @Test fun parsesTheServerDish() {
        val dish = dish("variants" to listOf(mapOf("name" to "Half", "price" to 150.5)), "updatedAtMs" to 1764500000000L)
        assertEquals("15 left  •  5 sold  •  20 total", dish.stockText)
        assertEquals(listOf(DishOption("Half", 150.5)), dish.variants)
        assertNull(dish.discountedPrice)
        assertEquals(1764500000000L, dish.updatedAtMs)
    }

    @Test fun rejectsAnUnknownMenuResponse() {
        assertNull(RestaurantMenu.from(mapOf("success" to true)))
        assertNull(RestaurantMenu.from(mapOf("summary" to mapOf("total" to 1))))
    }

    @Test fun filtersBySearchCategoryAndStock() {
        val all = listOf(
            dish(), dish("itemId" to "b", "name" to "Idli", "category" to "Breakfast", "sku" to "", "status" to "low_stock"),
            dish("itemId" to "c", "name" to "Dosa", "category" to "Breakfast", "sku" to "", "status" to "unavailable", "orderable" to false)
        )
        fun ids(q: String = "", c: String? = null, s: StockFilter = StockFilter.ALL) =
            MenuRules.filter(all, q, c, s).map { it.itemId }
        assertEquals(listOf("a"), ids(q = " cb1 "))
        assertEquals(listOf("b", "c"), ids(c = "Breakfast"))
        assertEquals(listOf("b"), ids(c = "Breakfast", s = StockFilter.LOW_STOCK))
        assertEquals(listOf("a", "b"), ids(s = StockFilter.AVAILABLE))
        assertEquals(emptyList<String>(), ids(q = "pizza"))
    }

    @Test fun pages() {
        val list = (1..41).toList()
        assertEquals(3, MenuRules.pageCount(41))
        assertEquals(2, MenuRules.pageCount(40))
        assertEquals(1, MenuRules.pageCount(0))
        assertEquals(listOf(41), MenuRules.page(list, 2))
    }

    @Test fun validatesPricesLikeTheServer() {
        assertEquals(99.5, MenuRules.price("99.50")!!, 0.0)
        assertEquals(100.0, MenuRules.price(" 100.000 ")!!, 0.0)
        for (bad in listOf("", "abc", "0", "-1", "10.999", "100001", "NaN")) assertNull(bad, MenuRules.price(bad))
        assertEquals(0.0, MenuRules.price("0", allowZero = true)!!, 0.0)
        assertNull(MenuRules.whole("1.5", 100))
        assertNull(MenuRules.whole("101", 100))
    }

    @Test fun formatsMoney() {
        assertEquals("₹250", MenuRules.rupees(250.0))
        assertEquals("₹199.50", MenuRules.rupees(199.5))
        assertEquals("199.5", MenuRules.plain(199.5))
        assertEquals("100", MenuRules.plain(100.0))
    }

    /** Keys must match MEAL_WINDOWS on the server, which refuses any other. */
    @Test fun mealWindowsMatchTheServer() {
        assertEquals(listOf("breakfast", "lunch", "dinner", "midnight"), MealWindow.entries.map { it.key })
        assertEquals("Midnight (11 pm–7 am)", MealWindow.MIDNIGHT.label)
        assertEquals(listOf("midnight"), dish("mealWindows" to listOf("midnight")).mealWindows)
    }

    @Test fun restaurantIdsAreChecked() {
        assertTrue(MenuApi.validRestaurantId("restaurant_001"))
        assertFalse(MenuApi.validRestaurantId("a/b"))
        assertFalse(MenuApi.validRestaurantId(""))
    }
}
