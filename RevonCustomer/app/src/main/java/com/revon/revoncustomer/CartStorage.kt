
package com.revon.revoncustomer

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

object CartStorage {

    data class Item(
        val id: String,
        val name: String,
        val price: Double,
        val quantity: Int
    )

    private const val PREFS_NAME = "revon_cart"
    private const val KEY_ITEMS = "cart_items"
    private const val KEY_RESTAURANT_ID = "restaurant_id"
    private const val KEY_RESTAURANT_NAME = "restaurant_name"

    fun save(
        context: Context,
        restaurantId: String,
        items: List<Item>,
        restaurantName: String? = null
    ) {
        val prefs = context.getSharedPreferences(
            PREFS_NAME,
            Context.MODE_PRIVATE
        )

        val jsonArray = JSONArray()

        items.filter { it.quantity > 0 }.forEach { item ->
            val json = JSONObject().apply {
                put("id", item.id)
                put("name", item.name)
                put("price", item.price)
                put("quantity", item.quantity)
            }
            jsonArray.put(json)
        }

        prefs.edit()
            .putString(KEY_RESTAURANT_ID, restaurantId)
            .putString(KEY_ITEMS, jsonArray.toString())
            .apply()

        if (!restaurantName.isNullOrBlank()) {
            prefs.edit().putString(KEY_RESTAURANT_NAME, restaurantName).apply()
        }
    }

    fun load(context: Context): List<Item> {
        val prefs = context.getSharedPreferences(
            PREFS_NAME,
            Context.MODE_PRIVATE
        )

        val savedJson = prefs.getString(KEY_ITEMS, "[]") ?: "[]"
        val items = mutableListOf<Item>()

        try {
            val array = JSONArray(savedJson)

            for (index in 0 until array.length()) {
                val json = array.getJSONObject(index)

                val quantity = json.optInt("quantity", 0)

                if (quantity > 0) {
                    items.add(
                        Item(
                            id = json.getString("id"),
                            name = json.getString("name"),
                            price = json.getDouble("price"),
                            quantity = quantity
                        )
                    )
                }
            }
        } catch (e: Exception) {
            android.util.Log.e(
                "RevonCart",
                "Unable to read saved cart",
                e
            )
        }

        return items
    }

    fun getRestaurantId(context: Context): String? {
        return context.getSharedPreferences(
            PREFS_NAME,
            Context.MODE_PRIVATE
        ).getString(KEY_RESTAURANT_ID, null)
    }

    /** Null for carts saved before this key existed. */
    fun getRestaurantName(context: Context): String? {
        return context.getSharedPreferences(
            PREFS_NAME,
            Context.MODE_PRIVATE
        ).getString(KEY_RESTAURANT_NAME, null)
    }

    fun clear(context: Context) {
        context.getSharedPreferences(
            PREFS_NAME,
            Context.MODE_PRIVATE
        ).edit().clear().apply()
    }
}
