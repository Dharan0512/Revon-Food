package com.revon.revoncustomer

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.view.View
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.UiController
import androidx.test.espresso.ViewAction
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.closeSoftKeyboard
import androidx.test.espresso.action.ViewActions.replaceText
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isCompletelyDisplayed
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.isEnabled
import androidx.test.espresso.matcher.ViewMatchers.withContentDescription
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.gms.tasks.Tasks
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.functions.FirebaseFunctions
import com.revon.revoncustomer.ui.DeliveryLocation
import com.revon.revoncustomer.ui.DeliveryPlace
import org.hamcrest.Matchers.allOf
import org.hamcrest.Matchers.containsString
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Drives the real screens against local Firebase emulators (Auth, Firestore, Functions).
 * The default FirebaseApp is replaced with project demo-revon, so live data is unreachable.
 */
@RunWith(AndroidJUnit4::class)
class CustomerFlowTest {

    companion object {
        private const val HOST = "10.0.2.2"
        private const val ROOT = "projects/demo-revon/databases/(default)/documents"
        private val OWN = listOf(DeliveryLocation.PREFS, "revon_cart")
        private lateinit var uid: String
        private val context: Context get() = ApplicationProvider.getApplicationContext()

        @BeforeClass @JvmStatic fun connect() {
            FirebaseApp.getApps(context).toList().forEach { it.delete() }
            FirebaseApp.initializeApp(context, FirebaseOptions.Builder().setProjectId("demo-revon")
                .setApiKey("A" + "0".repeat(38)).setApplicationId("1:1:android:demo").build())
            FirebaseAuth.getInstance().useEmulator(HOST, 9099)
            FirebaseFirestore.getInstance().useEmulator(HOST, 8080)
            // Wiping the emulator between tests confuses cached resume tokens, so keep none.
            FirebaseFirestore.getInstance().firestoreSettings = com.google.firebase.firestore.FirebaseFirestoreSettings
                .Builder(FirebaseFirestore.getInstance().firestoreSettings)
                .setLocalCacheSettings(com.google.firebase.firestore.MemoryCacheSettings.newBuilder().build()).build()
            FirebaseFunctions.getInstance("asia-south1").useEmulator(HOST, 5001)
            connectUser()
        }

        private fun connectUser() {
            val token = """{"sub":"ui-customer","email":"customer@example.com","email_verified":true,"name":"Test Customer"}"""
            uid = Tasks.await(FirebaseAuth.getInstance().signInWithCredential(GoogleAuthProvider.getCredential(token, null))).user!!.uid
        }

        private fun http(method: String, path: String, body: String? = null): String {
            val c = URL("http://$HOST:8080$path").openConnection() as HttpURLConnection
            c.requestMethod = method
            c.setRequestProperty("Content-Type", "application/json")
            c.setRequestProperty("Authorization", "Bearer owner")
            if (body != null) {
                c.doOutput = true
                c.outputStream.use { it.write(body.toByteArray()) }
            }
            assertTrue("$method $path -> ${c.responseCode}", c.responseCode < 300)
            return c.inputStream.bufferedReader().readText()
        }

        private fun value(v: Any?): JSONObject = when (v) {
            is Boolean -> JSONObject().put("booleanValue", v)
            is Int -> JSONObject().put("integerValue", v.toString())
            is Double -> JSONObject().put("doubleValue", v)
            is List<*> -> JSONObject().put("arrayValue", JSONObject().put("values", JSONArray(v.map(::value))))
            is Map<*, *> -> JSONObject().put("mapValue", JSONObject().put("fields", fields(v)))
            is Time -> JSONObject().put("timestampValue", v.iso)
            else -> JSONObject().put("stringValue", v.toString())
        }

        private class Time(val iso: String)
        private fun fields(m: Map<*, *>) = JSONObject().apply { m.forEach { (k, v) -> put(k as String, value(v)) } }

        private fun set(path: String, data: Map<String, Any?>, merge: Boolean = false) {
            val write = JSONObject().put("update", JSONObject().put("name", "$ROOT/$path").put("fields", fields(data)))
            if (merge) write.put("updateMask", JSONObject().put("fieldPaths", JSONArray(data.keys.toList())))
            http("POST", "/v1/$ROOT:commit", JSONObject().put("writes", JSONArray().put(write)).toString())
        }

        private fun get(path: String) = JSONObject(http("GET", "/v1/$ROOT/$path")).getJSONObject("fields")
    }

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private var savedPrefs: Map<String, Map<String, *>> = emptyMap()

    private fun dish(rid: String, id: String, name: String, price: Int, vararg extra: Pair<String, Any?>) = set(
        "restaurants/$rid/menuItems/$id", mapOf("name" to name, "price" to price, "listPrice" to price, "isAvailable" to true,
            "manuallyEnabled" to true, "description" to "Freshly made and full of flavour", "category" to "Mains", "foodType" to "nonveg") + extra
    )

    @Before fun seed() {
        http("DELETE", "/emulator/v1/projects/demo-revon/databases/(default)/documents")
        set("customers/$uid", mapOf("uid" to uid, "name" to "Test Customer", "email" to "customer@example.com", "phone" to "+919876543210", "photoUrl" to "", "phoneVerified" to false, "status" to "active"))
        val here = mapOf("latitude" to 12.8268, "longitude" to 80.2315, "isApproved" to true, "isOpen" to true, "ownerUid" to "owner")
        set("restaurants/a", here + mapOf("name" to "Anjappar Kitchen", "cuisine" to "South Indian, Biryani", "address" to "12 Beach Road, Chennai"))
        set("restaurants/b", here + mapOf("name" to "Green Leaf", "cuisine" to "Italian", "rating" to 4.6, "deliveryTimeMinutes" to 25, "latitude" to 12.83))
        set("restaurants/c", here + mapOf("name" to "Night Owl Diner", "cuisine" to "Chinese", "isOpen" to false, "latitude" to 12.835))
        set("restaurants/d", here + mapOf("name" to "Far Away Foods", "latitude" to 13.2))
        set("restaurants/e", here + mapOf("name" to "Not Approved", "isApproved" to false))
        dish("a", "biryani", "Chicken Biryani", 220, "listPrice" to 250, "category" to "Biryani", "trackStock" to true, "availableQuantity" to 5, "lowStockThreshold" to 5, "soldQuantity" to 12, "displayOrder" to 1)
        dish("a", "dosa", "Masala Dosa", 90, "category" to "South Indian", "foodType" to "veg", "displayOrder" to 2)
        dish("a", "mutton", "Mutton Chukka", 320, "trackStock" to true, "availableQuantity" to 0, "isAvailable" to false, "displayOrder" to 3)
        dish("a", "coffee", "Filter Coffee", 40, "category" to "Beverages", "foodType" to "veg", "displayOrder" to 4)
        dish("b", "pizza", "Margherita Pizza", 280, "category" to "Pizza", "foodType" to "veg", "variants" to listOf(mapOf("name" to "Large", "price" to 400)))
        dish("b", "salad", "Garden Salad", 140, "category" to "Salads", "foodType" to "veg")
        dish("c", "noodles", "Hakka Noodles", 160, "category" to "Noodles")
        savedPrefs = OWN.associateWith { context.getSharedPreferences(it, Context.MODE_PRIVATE).all.toMap() }
        OWN.forEach { context.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().commit() }
        DeliveryLocation.select(context, DeliveryPlace("Home", "Kelambakkam, Chennai", 12.8268, 80.2315))
        CartStorage.clear(context)
        listOf("revon_favourites", "revon_searches", "revon_addresses").forEach {
            context.getSharedPreferences("${it}_$uid", Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    /** This device may hold someone's real places and cart: put them back. */
    @After fun restore() = savedPrefs.forEach { (name, values) ->
        context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().apply {
            values.forEach { (k, v) -> putString(k, v as? String) }
        }.commit()
    }

    // ------------------------------------------------------------------ helpers

    private inline fun <reified T : android.app.Activity> launch(vararg extras: Pair<String, String>): ActivityScenario<T> =
        ActivityScenario.launch(Intent(context, T::class.java).apply { extras.forEach { putExtra(it.first, it.second) } })

    private fun eventually(what: String, check: () -> Unit) {
        val end = System.currentTimeMillis() + 20_000
        var last: Throwable? = null
        while (System.currentTimeMillis() < end) {
            try { check(); return } catch (e: Throwable) { last = e }
            Thread.sleep(200)
        }
        shot("FAIL_" + what.filter(Char::isLetterOrDigit).take(24))
        throw AssertionError("Timed out: $what", last)
    }

    private fun seen(text: String) = eventually("see \"$text\"") { onView(first(allOf(withText(containsString(text)), isDisplayed()))).check(matches(isDisplayed())) }
    private fun tap(text: String) = eventually("tap \"$text\"") { onView(first(allOf(withText(text), isDisplayed()))).perform(click()) }
    private fun tapDesc(text: String) = eventually("tap [$text]") { onView(first(allOf(withContentDescription(text), isDisplayed()))).perform(click()) }

    private fun first(matcher: org.hamcrest.Matcher<View>) = object : org.hamcrest.TypeSafeMatcher<View>() {
        var found: View? = null
        override fun describeTo(d: org.hamcrest.Description) { d.appendText("first "); matcher.describeTo(d) }
        override fun matchesSafely(v: View): Boolean {
            if (found == null && matcher.matches(v)) found = v
            return found === v
        }
    }

    /** Scrolls a nested child into view, which scrollTo() cannot do inside NestedScrollView. */
    private val reveal = object : ViewAction {
        override fun getConstraints(): org.hamcrest.Matcher<View> = org.hamcrest.Matchers.any(View::class.java)
        override fun getDescription() = "reveal"
        override fun perform(c: UiController, v: View) {
            v.requestRectangleOnScreen(android.graphics.Rect(0, 0, v.width, v.height), true)
            c.loopMainThreadForAtLeast(300)
        }
    }

    private fun tapChip(text: String) = eventually("chip $text") { onView(first(allOf(withText(text), org.hamcrest.Matchers.instanceOf(com.google.android.material.chip.Chip::class.java)))).perform(reveal, click()) }

    /** Small screens and large text push the menu below the fold. */
    private fun ActivityScenario<RestaurantMenuActivity>.toMenu() {
        seen("Biryani")
        onActivity { it.findViewById<com.google.android.material.appbar.AppBarLayout>(R.id.menuAppBar).setExpanded(false, false) }
    }

    private fun home(): ActivityScenario<HomeActivity> {
        val scenario = launch<HomeActivity>()
        seen("Deliver here?")
        tap("Yes, deliver here")
        seen("What are you craving?")
        eventually("restaurants") { onView(withText("Popular near you")).perform(reveal) }
        seen("Anjappar Kitchen")
        scenario.onActivity { a -> a.findViewById<androidx.core.widget.NestedScrollView>(R.id.homeScroll).scrollTo(0, 0) }
        return scenario
    }

    private fun shot(name: String) {
        Thread.sleep(800)
        val folder = File(context.getExternalFilesDir(null), "shots").apply { mkdirs() }
        val width = context.resources.configuration.screenWidthDp
        File(folder, "${name}_$width.png").outputStream().use {
            instrumentation.uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG, 90, it)
        }
    }

    private fun stock(id: String) = get("restaurants/a/menuItems/$id").getJSONObject("availableQuantity").getInt("integerValue")

    private fun orders(): JSONArray = JSONObject(http("GET", "/v1/$ROOT/orders")).optJSONArray("documents") ?: JSONArray()

    private fun seedOrder(id: String, status: String, vararg extra: Pair<String, Any?>) = set("orders/$id", mapOf(
        "customerId" to uid, "restaurantId" to "a", "restaurantName" to "Anjappar Kitchen", "orderStatus" to status,
        "items" to listOf(mapOf("itemId" to "dosa", "name" to "Masala Dosa", "quantity" to 2, "unitPrice" to 90, "lineTotal" to 180)),
        "subtotal" to 180, "deliveryFee" to 25, "platformFee" to 0, "total" to 205, "paymentMethod" to "COD", "paymentStatus" to "pending",
        "deliveryAddress" to "12 Long Enough Street, Chennai 600001", "roadDistanceMeters" to 1200,
        "createdAt" to Time("2026-11-29T12:00:00Z"), "updatedAt" to Time("2026-11-29T12:30:00Z")) + extra)

    // -------------------------------------------------------------------- tests

    @Test fun homeShowsOnlyRealNearbyFood() {
        home().use { s ->
            seen("What are you craving?")
            shot("home")
            s.onActivity { a ->
                val text = mutableListOf<String>()
                fun walk(v: View) {
                    if (v is TextView && v.isShown) text.add(v.text.toString())
                    if (v is android.view.ViewGroup) (0 until v.childCount).forEach { walk(v.getChildAt(it)) }
                }
                walk(a.findViewById(R.id.mainContent))
                for (t in listOf("Popular near you", "Dishes to try", "Bestsellers", "Under ₹150", "Top rated", "Offers for you", "All restaurants")) assertTrue("$t in $text", t in text)
                for (t in listOf("Order again", "Recommended for you", "Far Away Foods", "Not Approved", "Mutton Chukka", "Hakka Noodles")) assertFalse(t, t in text)
                assertTrue("12% OFF" in text)
            }
            onView(withText("Dishes to try")).perform(reveal); shot("home_dishes")
            onView(withText("All restaurants")).perform(reveal); shot("home_all")
        }
    }

    @Test fun locationIsConfirmedOnEveryFreshStart() {
        context.getSharedPreferences(DeliveryLocation.PREFS, Context.MODE_PRIVATE).edit().clear().commit()
        launch<HomeActivity>().use {
            seen("Where should we deliver?")
            shot("location_first")
            tap("Choose location")
            seen("Use my current location")
            shot("location_options")
            tap("Enter coordinates")
            eventually("typed") { onView(allOf(isDisplayed(), hint("Latitude (e.g. 12.826853)"))).perform(replaceText("12.8268"), closeSoftKeyboard()) }
            eventually("typed") { onView(hint("Longitude (e.g. 80.231512)")).perform(reveal, replaceText("80.2315"), closeSoftKeyboard()) }
            tap("Use location")
            seen("Name this place")
            tap("Save and deliver here")
            seen("Enter 2–40 characters")
            eventually("named") { onView(allOf(isDisplayed(), hint("Home, Parents' house, Office…"))).perform(replaceText("Office"), closeSoftKeyboard()) }
            tap("Save and deliver here")
            eventually("restaurants") { onView(withText("Popular near you")).perform(reveal) }
            seen("Anjappar Kitchen")
        }
        assertEquals("Office", DeliveryLocation.selected(context)!!.nickname)
        assertEquals(1, DeliveryLocation.saved(context).size)
    }

    private fun hint(text: String) = object : org.hamcrest.TypeSafeMatcher<View>() {
        override fun describeTo(d: org.hamcrest.Description) { d.appendText("field $text") }
        override fun matchesSafely(v: View) = v is android.widget.EditText &&
            generateSequence(v.parent) { it.parent }.filterIsInstance<com.google.android.material.textfield.TextInputLayout>().firstOrNull()?.hint == text
    }

    @Test fun searchAndFiltersWork() {
        home().use { s ->
            onView(withId(R.id.navExplore)).perform(click())
            seen("Restaurants near you")
            shot("explore")
            onView(withId(R.id.exploreSearch)).perform(replaceText("dosa"), closeSoftKeyboard())
            seen("Masala Dosa")
            shot("explore_search")
            onView(withId(R.id.exploreSearch)).perform(replaceText("sushi"), closeSoftKeyboard())
            seen("Nothing matches")
            shot("explore_empty")
            tap("Clear search")
            seen("Restaurants near you")
            fun names(): List<String> {
                var list = emptyList<String>()
                s.onActivity { a ->
                    val rv = a.findViewById<RecyclerView>(R.id.exploreList)
                    val concat = rv.adapter as androidx.recyclerview.widget.ConcatAdapter
                    list = concat.adapters.filterIsInstance<com.revon.revoncustomer.ui.PlaceAdapter>().single().currentList.map { it.restaurant.name }
                }
                return list
            }
            eventually("all three") { assertEquals(setOf("Anjappar Kitchen", "Green Leaf", "Night Owl Diner"), names().toSet()) }
            tapChip("Open now")
            eventually("open only") { assertEquals(setOf("Anjappar Kitchen", "Green Leaf"), names().toSet()) }
            tapChip("Pure veg")
            eventually("veg only") { assertEquals(listOf("Green Leaf"), names()) }
            tapChip("Pure veg"); tapChip("Open now"); tapChip("Filters")
            seen("Cuisine")
            shot("filters")
            tapChip("Chinese"); eventually("results") { onView(withText("Show results")).perform(reveal, click()) }
            eventually("cuisine") { assertEquals(listOf("Night Owl Diner"), names()) }
            shot("explore_filtered")
        }
    }

    @Test fun stockChangesAppearLiveAndLimitOrdering() {
        launch<RestaurantMenuActivity>("restaurantId" to "a", "restaurantName" to "Anjappar Kitchen").use {
            seen("Biryani")
            shot("restaurant")
            it.toMenu()
            seen("Only 5 left")
            tapDesc("Add Chicken Biryani to cart")
            seen("View cart")
            set("restaurants/a/menuItems/biryani", mapOf("availableQuantity" to 1), merge = true)
            seen("Only 1 left")
            tapDesc("Add one more Chicken Biryani")
            seen("Only 1 of Chicken Biryani left.")
            shot("restaurant_cart")
            set("restaurants/a/menuItems/biryani", mapOf("availableQuantity" to 0, "isAvailable" to false), merge = true)
            seen("Sold out")
            shot("restaurant_soldout")
            set("restaurants/a", mapOf("isOpen" to false), merge = true)
            it.onActivity { a -> a.findViewById<com.google.android.material.appbar.AppBarLayout>(R.id.menuAppBar).setExpanded(true, false) }
            seen("Closed right now.")
        }
    }

    @Test fun closedRestaurantCanBeBrowsedButNotOrdered() {
        launch<RestaurantMenuActivity>("restaurantId" to "c", "restaurantName" to "Night Owl Diner").use {
            seen("Closed right now.")
            shot("restaurant_closed")
            it.onActivity { a -> a.findViewById<com.google.android.material.appbar.AppBarLayout>(R.id.menuAppBar).setExpanded(false, false) }
            seen("Hakka Noodles")
            onView(withText("Closed")).check(matches(isDisplayed()))
        }
    }

    @Test fun dishSheetAndSecondRestaurantPrompt() {
        launch<RestaurantMenuActivity>("restaurantId" to "a", "restaurantName" to "Anjappar Kitchen").use {
            it.toMenu()
            tapDesc("Add Chicken Biryani to cart")
            seen("View cart")
        }
        launch<RestaurantMenuActivity>("restaurantId" to "b", "restaurantName" to "Green Leaf", "dishId" to "pizza").use {
            seen("Also comes in")
            seen("Choosing these in the app is not available yet.")
            shot("dish_sheet")
            onView(allOf(withContentDescription("Add Margherita Pizza to cart"), isCompletelyDisplayed())).perform(click())
            seen("Start a new cart?")
            seen("Anjappar Kitchen")
            shot("replace_cart")
            tap("Keep cart")
            assertEquals("a", CartStorage.getRestaurantId(context))
        }
    }

    @Test fun orderFromCartToTrackingAndCancelRestoresStock() {
        CartStorage.save(context, "a", listOf(CartStorage.Item("biryani", "Chicken Biryani", 1.0, 2), CartStorage.Item("dosa", "Masala Dosa", 90.0, 1)), "Anjappar Kitchen")
        launch<CartActivity>().use {
            // The stale saved price of 1 is replaced by the live price.
            seen("₹530")
            seen("Offer savings")
            shot("cart")
            eventually("ready") { onView(withId(R.id.checkoutButton)).check(matches(isEnabled())) }
            onView(withId(R.id.checkoutButton)).perform(click())
            seen("km by road")
            onView(withId(R.id.placeOrderButton)).perform(click())
            seen("Enter house number, building, street, area, city and PIN")
            onView(withId(R.id.deliveryAddressInput)).perform(replaceText("12 Long Enough Street, Kelambakkam, Chennai 600001"), closeSoftKeyboard())
            onView(withId(R.id.checkoutNote)).perform(replaceText("Ring twice"), closeSoftKeyboard())
            shot("checkout")
            onView(withId(R.id.checkoutBill)).perform(reveal); shot("checkout_bill")
            onView(withId(R.id.placeOrderButton)).perform(click())
            seen("Confirm your order")
            shot("checkout_confirm")
            tap("Yes, place order")
            seen("Order placed")
            shot("order_placed")
            assertEquals(1, orders().length())
            val order = orders().getJSONObject(0).getJSONObject("fields")
            assertEquals("555", order.getJSONObject("total").let { it.optString("integerValue").ifEmpty { it.getDouble("doubleValue").toInt().toString() } })
            assertEquals("12 Long Enough Street, Kelambakkam, Chennai 600001\nInstructions: Ring twice", order.getJSONObject("deliveryAddress").getString("stringValue"))
            assertEquals("Home", order.getJSONObject("deliveryLocation").getJSONObject("mapValue").getJSONObject("fields").getJSONObject("nickname").getString("stringValue"))
            assertEquals(3, stock("biryani"))
            assertTrue(CartStorage.load(context).isEmpty())
            tap("Track order")
            seen("Waiting for the restaurant to accept")
            shot("tracking_placed")
            onView(withId(R.id.orderCancel)).perform(reveal)
            onView(withId(R.id.orderCancel)).perform(click())
            seen("Cancel this order?")
            eventually("confirm") { onView(allOf(withText("Cancel order"), withId(android.R.id.button1))).perform(click()) }
            seen("Order cancelled")
            eventually("stock restored") { assertEquals(5, stock("biryani")) }
            shot("tracking_cancelled")
        }
    }

    @Test fun cartBlocksWhatCannotBeOrdered() {
        CartStorage.save(context, "a", listOf(CartStorage.Item("biryani", "Chicken Biryani", 220.0, 9), CartStorage.Item("mutton", "Mutton Chukka", 320.0, 1)), "Anjappar Kitchen")
        launch<CartActivity>().use {
            seen("Only 5 left")
            seen("Sold out")
            onView(withId(R.id.checkoutButton)).check(matches(org.hamcrest.Matchers.not(isEnabled())))
            shot("cart_problems")
            tapDesc("Remove Mutton Chukka")
            seen("Mutton Chukka removed")
            tapDesc("Remove one Chicken Biryani")
            eventually("ready") { onView(withId(R.id.checkoutButton)).check(matches(isEnabled())) }
            assertEquals(5, CartStorage.load(context).single().quantity)
        }
        assertEquals(0, orders().length())
    }

    @Test fun serverRefusalIsShownAndNothingIsOrdered() {
        CartStorage.save(context, "a", listOf(CartStorage.Item("biryani", "Chicken Biryani", 220.0, 2)), "Anjappar Kitchen")
        launch<CheckoutActivity>().use {
            seen("km by road")
            onView(withId(R.id.deliveryAddressInput)).perform(replaceText("12 Long Enough Street, Kelambakkam, Chennai 600001"), closeSoftKeyboard())
            // Someone else takes the stock after this screen checked it.
            set("restaurants/a/menuItems/biryani", mapOf("availableQuantity" to 1), merge = true)
            onView(withId(R.id.placeOrderButton)).perform(click())
            tap("Yes, place order")
            seen("Order not placed. Only 1 of Chicken Biryani left")
            shot("checkout_refused")
        }
        assertEquals(0, orders().length())
        assertEquals(2, CartStorage.load(context).single().quantity)
    }

    @Test fun trackingFollowsEveryStatus() {
        seedOrder("ord_one", "preparing")
        launch<OrderDetailsActivity>("orderId" to "ord_one").use {
            seen("Your food is being prepared")
            shot("tracking_preparing")
            onView(withId(R.id.orderCancel)).check(matches(org.hamcrest.Matchers.not(isDisplayed())))
            set("orders/ord_one", mapOf("orderStatus" to "out_for_delivery", "deliveryStatus" to "out_for_delivery", "deliveryPartnerId" to "rider1"), merge = true)
            seen("Delivery code")
            tap("Get delivery code")
            eventually("code") {
                onView(withId(R.id.orderDeliveryOtpCode)).check { v, _ -> assertTrue(Regex("[0-9]{6}").matches((v as TextView).text)) }
            }
            shot("tracking_otp")
            set("orders/ord_one", mapOf("orderStatus" to "delivered"), merge = true)
            seen("Enjoy your meal")
            onView(withId(R.id.orderDeliveryOtpContainer)).check(matches(org.hamcrest.Matchers.not(isDisplayed())))
        }
        seedOrder("ord_two", "rejected", "rejectionReason" to "Restaurant too busy")
        launch<OrderDetailsActivity>("orderId" to "ord_two").use {
            seen("Reason: Restaurant too busy")
            shot("tracking_rejected")
        }
        seedOrder("ord_other", "placed", "customerId" to "someone-else")
        launch<OrderDetailsActivity>("orderId" to "ord_other").use { seen("This order could not load") }
    }

    @Test fun ordersReorderFavouritesAndProfile() {
        seedOrder("ord_active", "preparing")
        seedOrder("ord_past", "delivered", "items" to listOf(
            mapOf("itemId" to "dosa", "name" to "Masala Dosa", "quantity" to 2, "lineTotal" to 180), mapOf("itemId" to "mutton", "name" to "Mutton Chukka", "quantity" to 1, "lineTotal" to 320)))
        home().use {
            eventually("order again") { onView(withText("Order again")).perform(reveal) }
            onView(withText("Recommended for you")).perform(reveal)
            eventually("heart") { onView(first(allOf(withContentDescription("Add Anjappar Kitchen to favourites")))).perform(reveal, click()) }
            onView(withId(R.id.navOrders)).perform(click())
            seen("2 × Masala Dosa")
            shot("orders")
            tap("Past")
            seen("Delivered")
            shot("orders_past")
            onView(withId(R.id.navFavourites)).perform(click())
            seen("Anjappar Kitchen")
            shot("favourites")
            tap("Dishes")
            seen("No favourite dishes yet")
            shot("favourites_empty")
            onView(withId(R.id.navProfile)).perform(click())
            seen("Test Customer")
            shot("profile")
            onView(withId(R.id.navOrders)).perform(click())
            tap("Past")
            tapDesc("Reorder from Anjappar Kitchen")
            seen("1 dish is no longer available.")
            seen("Masala Dosa")
        }
        assertEquals(listOf("dosa" to 2), CartStorage.load(context).map { it.id to it.quantity })
        launch<NotificationsActivity>().use { seen("Preparing"); shot("notifications") }
        launch<ProfileActivity>().use {
            seen("+919876543210")
            shot("account")
            tap("Name")
            seen("Your name")
            eventually("typed") { onView(allOf(isDisplayed(), hint("Name"))).perform(replaceText("New Name"), closeSoftKeyboard()) }
            tap("Save")
            eventually("name saved") { assertEquals("New Name", get("customers/$uid").getJSONObject("name").getString("stringValue")) }
        }
        launch<MobileNumberActivity>().use {
            seen("Your mobile number")
            onView(withId(R.id.mobilePhone)).perform(replaceText("12345"), closeSoftKeyboard())
            tap("Save and continue")
            seen("Enter a valid mobile number for this country")
            shot("mobile")
        }
    }

    @Test fun rotationKeepsTheConfirmedPlaceAndTab() {
        home().use { s ->
            onView(withId(R.id.navFavourites)).perform(click())
            seen("No favourite restaurants yet")
            s.recreate()
            seen("No favourite restaurants yet")
            onView(withId(R.id.navHome)).perform(click())
            eventually("restaurants") { onView(withText("Popular near you")).perform(reveal) }
            seen("Anjappar Kitchen")
        }
    }

    /** Stores a picture in the local storage emulator and returns its download URL. */
    private fun picture(name: String, color: Int): String {
        val bytes = java.io.ByteArrayOutputStream().also {
            Bitmap.createBitmap(900, 600, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }.compress(Bitmap.CompressFormat.JPEG, 90, it)
        }.toByteArray()
        val c = URL("http://$HOST:9199/v0/b/demo-revon.appspot.com/o?name=$name.jpg").openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.doOutput = true
        c.setRequestProperty("Content-Type", "image/jpeg")
        c.setRequestProperty("Authorization", "Bearer owner")
        c.outputStream.use { it.write(bytes) }
        val token = JSONObject(c.inputStream.bufferedReader().readText()).getString("downloadTokens")
        return "http://$HOST:9199/v0/b/demo-revon.appspot.com/o/$name.jpg?alt=media&token=$token"
    }

    @Test fun photosBrokenPhotosAndLongText() {
        val long = "Grandmother's Slow Cooked Extra Spicy Chettinad Pepper Chicken Biryani With Raita"
        dish("a", "biryani", long, 1220, "listPrice" to 1250, "category" to "Biryani", "imageUrl" to picture("one", 0xFFB5562B.toInt()), "soldQuantity" to 3, "displayOrder" to 1)
        dish("a", "dosa", "Masala Dosa", 90, "listPrice" to 120, "category" to "South Indian", "foodType" to "veg", "imageUrl" to picture("two", 0xFF3E7C4F.toInt()), "displayOrder" to 2)
        dish("b", "pizza", "Margherita Pizza", 280, "listPrice" to 300, "foodType" to "veg", "category" to "Pizza", "imageUrl" to "http://$HOST:9199/v0/b/demo-revon.appspot.com/o/missing.jpg?alt=media")
        set("restaurants/a", mapOf("name" to "The Very Long Named Anjappar Family Kitchen And Bakery", "cuisine" to "South Indian, Biryani, Chettinad, Tandoor, Desserts"), merge = true)
        launch<HomeActivity>().use {
            tap("Yes, deliver here")
            seen("What are you craving?")
            shot("photos_home")
            onView(withText("All restaurants")).perform(reveal)
            shot("photos_home_all")
        }
        launch<RestaurantMenuActivity>("restaurantId" to "a", "restaurantName" to "The Very Long Named Anjappar Family Kitchen And Bakery").use {
            shot("photos_restaurant")
            it.toMenu()
            tapDesc("Add $long to cart")
            seen("View cart")
        }
        launch<CartActivity>().use { seen("₹1,220"); shot("photos_cart") }
    }

    @Test fun emptyRestaurantAndNoNearbyPlaces() {
        set("restaurants/f", mapOf("name" to "Brand New Cafe", "isApproved" to true, "isOpen" to true, "latitude" to 12.8268, "longitude" to 80.2315, "ownerUid" to "x"))
        launch<RestaurantMenuActivity>("restaurantId" to "f", "restaurantName" to "Brand New Cafe").use { seen("Menu coming soon"); shot("restaurant_empty") }
        DeliveryLocation.select(context, DeliveryPlace("Remote", "Nowhere", 20.0, 70.0))
        launch<HomeActivity>().use { tap("Yes, deliver here"); seen("No restaurants here yet"); shot("home_none") }
        launch<CartActivity>().use { seen("Your cart is empty"); shot("cart_empty") }
    }

    @Test fun welcomeScreen() {
        FirebaseAuth.getInstance().signOut()
        try {
            launch<MainActivity>().use { seen("Continue with Google"); shot("welcome") }
        } finally {
            connectUser()
        }
    }

    @Test fun offlineIsExplainedAndRecovers() {
        val db = FirebaseFirestore.getInstance()
        Tasks.await(db.disableNetwork())
        try {
            launch<HomeActivity>().use {
                tap("Yes, deliver here")
                seen("You seem to be offline")
                shot("home_offline")
                Tasks.await(db.enableNetwork())
                tap("Try again")
                seen("What are you craving?")
            }
            Tasks.await(db.disableNetwork())
            launch<RestaurantMenuActivity>("restaurantId" to "a", "restaurantName" to "Anjappar Kitchen").use {
                // Cached dishes must not become orderable.
                seen("You seem to be offline")
                shot("restaurant_offline")
                Tasks.await(db.enableNetwork())
                tap("Try again")
                eventually("menu") { it.toMenu(); seen("Chicken Biryani") }
            }
        } finally {
            Tasks.await(db.enableNetwork())
        }
    }
}
