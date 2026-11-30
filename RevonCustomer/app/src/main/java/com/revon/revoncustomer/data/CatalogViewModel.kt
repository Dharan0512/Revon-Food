package com.revon.revoncustomer.data

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import com.revon.revoncustomer.ui.friendly

enum class Phase { NEEDS_LOCATION, LOADING, READY, EMPTY, OFFLINE, ERROR }

data class CatalogState(
    val phase: Phase = Phase.NEEDS_LOCATION, val message: String = "",
    val places: List<Place> = emptyList(), val menusReady: Boolean = false
)

/**
 * Nearby restaurants and their menus. As before: approved restaurants only, within 5 km,
 * and nothing shown until the server (not the local cache) has confirmed it. Menus here
 * are for browsing; the restaurant, cart and checkout screens verify again.
 */
class CatalogViewModel : ViewModel() {
    private val db = FirebaseFirestore.getInstance()
    private val handler = Handler(Looper.getMainLooper())
    private val live = MutableLiveData(CatalogState())
    val state: LiveData<CatalogState> get() = live

    private val liveOrders = MutableLiveData<List<Order>?>(null)
    /** Null until loaded. */
    val orders: LiveData<List<Order>?> get() = liveOrders
    private val liveOrdersError = MutableLiveData<String?>(null)
    val ordersError: LiveData<String?> get() = liveOrdersError

    private var restaurantListener: ListenerRegistration? = null
    private var orderListener: ListenerRegistration? = null
    private var version = 0
    private var origin: Pair<Double, Double>? = null
    private var restaurants: List<Restaurant> = emptyList()
    private val menus = HashMap<String, List<Dish>>()
    private val menuTimes = HashMap<String, Long>()
    private val menuLoading = HashSet<String>()

    fun start(latitude: Double, longitude: Double) {
        stopRestaurants()
        val request = version
        val here = latitude to longitude
        if (origin != here || live.value?.phase != Phase.READY) live.value = CatalogState(Phase.LOADING)
        origin = here
        // Stuck on the cache means there is no connection to confirm anything with.
        handler.postDelayed({
            if (request == version && live.value?.phase == Phase.LOADING) live.value = CatalogState(Phase.OFFLINE)
        }, 9_000)

        restaurantListener = db.collection("restaurants").whereEqualTo("isApproved", true)
            .addSnapshotListener(MetadataChanges.INCLUDE) { documents, error ->
                if (request != version) return@addSnapshotListener
                if (error != null || documents == null) {
                    Log.e("RevonRestaurants", "Restaurant listener failed", error)
                    live.value = CatalogState(Phase.ERROR, error?.friendly() ?: "Please try again.")
                    return@addSnapshotListener
                }
                // Do not treat cached availability as live status.
                if (documents.metadata.isFromCache) return@addSnapshotListener
                var missing = 0
                restaurants = documents.mapNotNull { doc ->
                    val r = Restaurant.from(doc.id, doc.data)
                    if (r.latitude == null || r.longitude == null) {
                        missing++
                        return@mapNotNull null
                    }
                    val distance = Geo.distanceKm(latitude, longitude, r.latitude, r.longitude)
                    r.copy(distanceKm = distance).takeIf { distance <= MAX_DISTANCE_KM }
                }.sortedBy { it.distanceKm }
                if (restaurants.isEmpty()) {
                    live.value = CatalogState(
                        Phase.EMPTY,
                        if (missing > 0) "No nearby restaurants have a confirmed location yet. Try another delivery location."
                        else "We could not find a restaurant within 5 km. Try another delivery location."
                    )
                } else {
                    publish()
                    loadMenus(request, false)
                }
            }
    }

    fun refresh() {
        if (restaurantListener != null && restaurants.isNotEmpty()) loadMenus(version, true)
        else origin?.let { start(it.first, it.second) }
    }

    private fun loadMenus(request: Int, force: Boolean) {
        val now = SystemClock.elapsedRealtime()
        for (r in restaurants.take(MAX_MENUS)) {
            val age = menuTimes[r.id]?.let { now - it }
            if (r.id in menuLoading || (!force && age != null && age < MENU_FRESH_MS)) continue
            loadMenu(request, r, 0)
        }
    }

    /**
     * Server only: the default source can quietly answer with an empty cache on a bad
     * connection, which would make a restaurant look as if it had no dishes. Requests that
     * fail, or never answer, are tried again.
     */
    private fun loadMenu(request: Int, r: Restaurant, attempt: Int) {
        menuLoading.add(r.id)
        var settled = false
        fun settle(menu: List<Dish>?) {
            if (settled) return
            settled = true
            menuLoading.remove(r.id)
            if (request != version) return
            if (menu == null && attempt < MENU_RETRIES) {
                menuLoading.add(r.id)
                handler.postDelayed({ loadMenu(request, r, attempt + 1) }, 1_000L * (attempt + 1))
            }
            publish()
        }
        handler.postDelayed({
            if (!settled) Log.w("RevonMenu", "Menu request for ${r.id} did not answer, attempt $attempt")
            settle(null)
        }, MENU_TIMEOUT_MS)
        // Identical queries share one server request, so a stalled one would stall its retry
        // too. A slightly different limit (above any menu's size) makes each attempt its own.
        db.collection("restaurants").document(r.id).collection("menuItems").limit(MAX_DISHES + attempt)
            .get(Source.SERVER)
            .addOnCompleteListener { task ->
                if (!task.isSuccessful) Log.w("RevonMenu", "Menu unavailable for ${r.id}, attempt $attempt", task.exception)
                val menu = if (task.isSuccessful) task.result.documents.mapNotNull {
                    Dish.from(it.id, r.id, r.name, it.data.orEmpty())
                } else null
                if (menu != null) {
                    // A late answer is still a good answer.
                    menus[r.id] = menu
                    menuTimes[r.id] = SystemClock.elapsedRealtime()
                    if (settled && request == version) publish()
                }
                settle(menu)
            }
    }

    private fun publish() {
        val next = CatalogState(
            Phase.READY, "", Catalog.places(restaurants, menus),
            restaurants.take(MAX_MENUS).none { it.id in menuLoading }
        )
        if (next != live.value) live.value = next
    }

    fun startOrders() {
        val user = FirebaseAuth.getInstance().currentUser
        stopOrders()
        if (user == null) {
            liveOrdersError.value = "Please sign in to see your orders."
            return
        }
        liveOrdersError.value = null
        orderListener = db.collection("orders").whereEqualTo("customerId", user.uid)
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .addSnapshotListener { documents, error ->
                if (error != null || documents == null) {
                    Log.e("RevonOrders", "Order listener failed", error)
                    liveOrdersError.value = error?.friendly() ?: "Please try again."
                    return@addSnapshotListener
                }
                liveOrdersError.value = null
                liveOrders.value = documents.map {
                    Order.from(
                        it.id, it.data, it.getTimestamp("createdAt")?.toDate()?.time,
                        it.getTimestamp("updatedAt")?.toDate()?.time
                    )
                }
            }
    }

    private fun stopRestaurants() {
        version++
        handler.removeCallbacksAndMessages(null)
        // Pending retries were just dropped, so nothing may stay marked as loading.
        menuLoading.clear()
        restaurantListener?.remove()
        restaurantListener = null
    }

    private fun stopOrders() {
        orderListener?.remove()
        orderListener = null
    }

    fun stop() {
        stopRestaurants()
        stopOrders()
    }

    override fun onCleared() = stop()

    private companion object {
        const val MAX_DISTANCE_KM = 5.0
        const val MAX_MENUS = 15
        const val MAX_DISHES = 500L // The partner app allows at most 500.
        const val MENU_RETRIES = 3
        const val MENU_TIMEOUT_MS = 5_000L
        const val MENU_FRESH_MS = 3 * 60_000L
    }
}
