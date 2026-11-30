package com.revon.revoncustomer.data

import android.content.Context
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.google.firebase.auth.FirebaseAuth
import org.json.JSONArray

private fun prefs(context: Context, name: String) = context.applicationContext.getSharedPreferences(
    "${name}_${FirebaseAuth.getInstance().currentUser?.uid ?: "guest"}", Context.MODE_PRIVATE
)

data class Favourites(val restaurants: Set<String> = emptySet(), val dishes: Set<String> = emptySet())

/** Kept on this device per signed-in customer: the backend has no favourites. */
object FavouritesStore {
    private val live = MutableLiveData(Favourites())
    val state: LiveData<Favourites> get() = live
    val current: Favourites get() = live.value ?: Favourites()

    fun load(context: Context) {
        val p = prefs(context, "revon_favourites")
        live.value = Favourites(
            p.getStringSet("restaurants", emptySet()).orEmpty().toSet(),
            p.getStringSet("dishes", emptySet()).orEmpty().toSet()
        )
    }

    /** Returns whether it is now a favourite. */
    fun toggleRestaurant(context: Context, id: String): Boolean {
        val next = current.restaurants.toggle(id)
        save(context, current.copy(restaurants = next))
        return id in next
    }

    fun toggleDish(context: Context, id: String): Boolean {
        val next = current.dishes.toggle(id)
        save(context, current.copy(dishes = next))
        return id in next
    }

    private fun Set<String>.toggle(id: String) = if (id in this) this - id else this + id

    private fun save(context: Context, value: Favourites) {
        prefs(context, "revon_favourites").edit()
            .putStringSet("restaurants", value.restaurants).putStringSet("dishes", value.dishes).apply()
        live.value = value
    }
}

object RecentSearches {
    fun get(context: Context): List<String> = try {
        val array = JSONArray(prefs(context, "revon_searches").getString("recent", "[]"))
        (0 until array.length()).map(array::getString)
    } catch (_: Exception) {
        emptyList()
    }

    fun add(context: Context, query: String) {
        val value = query.trim()
        if (value.length < 2) return
        val next = (listOf(value) + get(context).filterNot { it.equals(value, true) }).take(6)
        prefs(context, "revon_searches").edit().putString("recent", JSONArray(next).toString()).apply()
    }

    fun clear(context: Context) = prefs(context, "revon_searches").edit().clear().apply()
}

/** The last full address typed for each saved place, so it need not be retyped. */
object SavedAddresses {
    fun get(context: Context, place: String): String =
        prefs(context, "revon_addresses").getString(place, "").orEmpty()

    fun set(context: Context, place: String, address: String) =
        prefs(context, "revon_addresses").edit().putString(place, address).apply()
}
