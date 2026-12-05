package com.revon.revonrestaurantpartner

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.closeSoftKeyboard
import androidx.test.espresso.action.ViewActions.replaceText
import androidx.test.espresso.action.ViewActions.scrollTo
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.RootMatchers.isPlatformPopup
import androidx.test.espresso.matcher.ViewMatchers.hasSibling
import androidx.test.espresso.matcher.ViewMatchers.isChecked
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.isNotChecked
import androidx.test.espresso.matcher.ViewMatchers.isNotEnabled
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
import org.hamcrest.Matchers.allOf
import org.hamcrest.Matchers.containsString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Drives the real screens against local Firebase emulators. Run from an Android emulator:
 *   cd backend && npm run emulators      (one terminal)
 *   ./gradlew connectedDebugAndroidTest  (another)
 * The default FirebaseApp is replaced with project demo-revon, so live data is unreachable.
 */
@RunWith(AndroidJUnit4::class)
class MenuInventoryFlowTest {

    companion object {
        private const val HOST = "10.0.2.2"
        private const val R_ID = "rest_ui"
        private lateinit var uid: String

        @BeforeClass @JvmStatic fun connect() {
            val context = ApplicationProvider.getApplicationContext<android.content.Context>()
            FirebaseApp.getApps(context).toList().forEach { it.delete() }
            FirebaseApp.initializeApp(
                context,
                FirebaseOptions.Builder().setProjectId("demo-revon").setApiKey("A" + "0".repeat(38))
                    .setApplicationId("1:1:android:demo").setStorageBucket("demo-revon.appspot.com").build()
            )
            FirebaseAuth.getInstance().useEmulator(HOST, 9099)
            FirebaseFirestore.getInstance().useEmulator(HOST, 8080)
            FirebaseFunctions.getInstance("asia-south1").useEmulator(HOST, 5001)
            val token = """{"sub":"ui-owner","email":"owner@example.com","email_verified":true,"name":"Test Owner"}"""
            uid = Tasks.await(
                FirebaseAuth.getInstance().signInWithCredential(GoogleAuthProvider.getCredential(token, null))
            ).user!!.uid
        }

        private fun http(method: String, path: String, body: String? = null): String {
            val connection = URL("http://$HOST:8080$path").openConnection() as HttpURLConnection
            connection.requestMethod = method
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("Authorization", "Bearer owner")
            if (body != null) {
                connection.doOutput = true
                connection.outputStream.use { it.write(body.toByteArray()) }
            }
            assertTrue("$method $path -> ${connection.responseCode}", connection.responseCode < 300)
            return connection.inputStream.bufferedReader().readText()
        }
        private const val DOCS = "/v1/projects/demo-revon/databases/(default)/documents"
    }

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val requestIds = "req_" + System.currentTimeMillis()
    private var sequence = 0

    @Before fun seed() {
        http("DELETE", "/emulator/v1/projects/demo-revon/databases/(default)/documents")
        setOwner(uid)
    }

    private fun setOwner(owner: String, approved: Boolean = true) {
        val name = "projects/demo-revon/databases/(default)/documents/restaurants/$R_ID"
        http(
            "POST", "$DOCS:commit",
            """{"writes":[{"update":{"name":"$name","fields":{"ownerUid":{"stringValue":"$owner"},"name":{"stringValue":"Test Kitchen"},"isApproved":{"booleanValue":$approved},"isOpen":{"booleanValue":true}}}}]}"""
        )
    }

    /** Token documents the server's push code reads for this restaurant. */
    private fun tokens(): String = http("GET", "$DOCS/restaurants/$R_ID/notificationTokens")

    private fun addDish(name: String, quantity: Int?, vararg extra: Pair<String, Any?>): String =
        Tasks.await(
            MenuApi.call(
                "saveMenuItem", mapOf(
                    "restaurantId" to R_ID, "requestId" to "${requestIds}_${sequence++}",
                    "dish" to mapOf(
                        "name" to name, "category" to "Biryani", "foodType" to "nonveg", "listPrice" to 250,
                        "manuallyEnabled" to true, "lowStockThreshold" to 5, "availableQuantity" to quantity
                    ) + extra
                )
            )
        ).str("itemId")

    private fun menu() = RestaurantMenu.from(
        Tasks.await(MenuApi.call("getRestaurantMenu", mapOf("restaurantId" to R_ID)))
    )!!

    private inline fun <reified T : android.app.Activity> launch(vararg extras: Pair<String, String>): ActivityScenario<T> =
        ActivityScenario.launch(
            Intent(ApplicationProvider.getApplicationContext(), T::class.java).apply {
                putExtra("restaurantId", R_ID)
                extras.forEach { putExtra(it.first, it.second) }
            }
        )

    private fun eventually(what: String, check: () -> Boolean) {
        val end = System.currentTimeMillis() + 20_000
        var last: Throwable? = null
        while (System.currentTimeMillis() < end) {
            try { if (check()) return } catch (e: Throwable) { last = e }
            Thread.sleep(200)
        }
        throw AssertionError("Timed out: $what", last)
    }

    private fun seen(text: String) = eventually("see \"$text\"") {
        onView(withText(containsString(text))).check(matches(isDisplayed())); true
    }

    private fun shot(name: String) {
        Thread.sleep(700)
        val folder = File(instrumentation.targetContext.getExternalFilesDir(null), "shots").apply { mkdirs() }
        val bitmap = instrumentation.uiAutomation.takeScreenshot()
        val width = instrumentation.targetContext.resources.configuration.screenWidthDp
        File(folder, "${name}_$width.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 90, it) }
    }

    @Test fun listSummaryFiltersAndQuickStock() {
        addDish("Chicken Biryani", 6, "discountedPrice" to 220, "displayOrder" to 1)
        addDish("Mutton Biryani", 0, "displayOrder" to 2)
        addDish("Filter Coffee", null, "category" to "Drinks", "foodType" to "veg", "listPrice" to 30, "displayOrder" to 3)
        addDish("Hidden Special", 9, "manuallyEnabled" to false, "displayOrder" to 4)
        launch<MenuInventoryActivity>().use { scenario ->
            seen("Chicken Biryani")
            shot("list")
            scenario.onActivity { activity ->
                val grid = activity.findViewById<android.widget.GridLayout>(R.id.menuSummary)
                val values = (0 until grid.childCount).map {
                    ((grid.getChildAt(it) as android.view.ViewGroup).getChildAt(0) as TextView).text.toString()
                }
                assertEquals(listOf("4", "2", "1", "1", "0"), values)
            }
            // 6 -> 5 reaches the threshold: Low Stock.
            onView(withContentDescription("Remove one Chicken Biryani")).perform(click())
            eventually("stock is 5") { menu().dishes.first { it.name == "Chicken Biryani" }.availableQuantity == 5 }
            seen("5 left")
            assertEquals(StockStatus.LOW_STOCK, menu().dishes.first { it.name == "Chicken Biryani" }.status)
            onView(withId(R.id.menuSearch)).perform(replaceText("coffee"), closeSoftKeyboard())
            seen("Filter Coffee")
            scenario.onActivity { assertEquals(1, it.findViewById<RecyclerView>(R.id.menuList).adapter!!.itemCount) }
            onView(withContentDescription("Add one Filter Coffee")).check(matches(isNotEnabled()))
            onView(withId(R.id.menuSearch)).perform(replaceText("zzz"), closeSoftKeyboard())
            seen("No dishes match")
            shot("no_match")
        }
    }

    @Test fun stockDialogValidatesAndRecordsTheReason() {
        val id = addDish("Chicken Biryani", 6)
        launch<MenuInventoryActivity>().use {
            seen("Chicken Biryani")
            onView(withContentDescription("Update stock of Chicken Biryani")).perform(click())
            onView(withId(R.id.stockModeDecrease)).perform(click())
            onView(withId(R.id.stockQuantity)).perform(replaceText("7"), closeSoftKeyboard())
            onView(withText("Save")).perform(click())
            onView(withText("Only 6 left")).check(matches(isDisplayed()))
            shot("stock_dialog")
            onView(withId(R.id.stockQuantity)).perform(replaceText("6"), closeSoftKeyboard())
            onView(withId(R.id.stockReason)).perform(replaceText("Wastage or spoilage"), closeSoftKeyboard())
            onView(withText("Save")).perform(click())
            eventually("out of stock") { menu().dishes.single().status == StockStatus.OUT_OF_STOCK }
            eventually("badge") {
                onView(withId(R.id.dishStatus)).check(matches(withText("Out of Stock"))); true
            }
        }
        launch<InventoryHistoryActivity>("itemId" to id, "itemName" to "Chicken Biryani").use {
            seen("Wastage or spoilage")
            seen("6 → 0")
            eventually("partner name") {
                onView(allOf(withId(R.id.entryBy), hasSibling(withText("Wastage or spoilage"))))
                    .check(matches(withText(containsString("By Test Owner")))); true
            }
            onView(withId(R.id.historyDish)).check(matches(withText("Chicken Biryani")))
            shot("history")
        }
    }

    @Test fun disabledDishStaysDisabledUntilSwitchedBackOn() {
        addDish("Chicken Biryani", 6)
        launch<MenuInventoryActivity>().use {
            seen("Chicken Biryani")
            onView(withContentDescription("More actions for Chicken Biryani")).perform(click())
            shot("more_menu")
            onView(withText("Mark unavailable")).inRoot(isPlatformPopup()).perform(click())
            eventually("disabled") { menu().dishes.single().status == StockStatus.UNAVAILABLE }
            eventually("idle") { onView(withContentDescription("Add one Chicken Biryani")).perform(click()); true }
            eventually("replenished") { menu().dishes.single().availableQuantity == 7 }
            assertEquals(StockStatus.UNAVAILABLE, menu().dishes.single().status)
            eventually("menu opens") {
                onView(withContentDescription("More actions for Chicken Biryani")).perform(click())
                onView(withText("Mark available")).inRoot(isPlatformPopup()).perform(click()); true
            }
            eventually("enabled") { menu().dishes.single().orderable }
        }
    }

    @Test fun bulkChangesAskFirst() {
        addDish("Dish A", 3)
        addDish("Dish B", 3)
        launch<MenuInventoryActivity>().use {
            seen("Dish A")
            onView(withId(R.id.menuSelectButton)).perform(click())
            onView(withId(R.id.menuBulkSelectPage)).perform(click())
            seen("2 selected")
            shot("bulk")
            onView(withId(R.id.menuBulkDisable)).perform(click())
            seen("Mark 2 dishes unavailable?")
            shot("bulk_confirm")
            assertEquals(0, menu().summary.unavailable)
            onView(withText("Apply")).perform(click())
            eventually("both disabled") { menu().summary.unavailable == 2 }
        }
    }

    @Test fun deleteAsksThenArchives() {
        addDish("Chicken Biryani", 6)
        launch<MenuInventoryActivity>().use {
            seen("Chicken Biryani")
            onView(withContentDescription("More actions for Chicken Biryani")).perform(click())
            onView(withText("Delete dish")).inRoot(isPlatformPopup()).perform(click())
            seen("Delete Chicken Biryani?")
            onView(withText("Delete")).perform(click())
            seen("Your menu is empty")
            shot("empty")
        }
        assertTrue(http("GET", "$DOCS/restaurants/$R_ID/archivedMenuItems").contains("Chicken Biryani"))
    }

    @Test fun addsADishWithAnImageThroughTheForm() {
        val source = File(instrumentation.targetContext.cacheDir, "pick.jpg")
        Bitmap.createBitmap(1600, 1000, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(200, 90, 30)) }
            .compress(Bitmap.CompressFormat.JPEG, 95, source.outputStream())
        launch<DishEditorActivity>().use { scenario ->
            eventually("form") { onView(withId(R.id.editorPickImage)).check(matches(isDisplayed())); true }
            shot("editor_top")
            onView(withId(R.id.editorSave)).perform(scrollTo(), click())
            eventually("field error") { onView(withText("Enter at least 2 characters")).check(matches(isDisplayed())); true }
            shot("editor_errors")
            // The system photo picker is outside the app; hand its result to the same code.
            scenario.onActivity {
                DishEditorActivity::class.java.getDeclaredMethod("prepareImage", Uri::class.java)
                    .apply { isAccessible = true }.invoke(it, Uri.fromFile(source))
            }
            eventually("preview") {
                var text = ""
                scenario.onActivity { text = it.findViewById<TextView>(R.id.editorImageStatus).text.toString() }
                text.startsWith("New image ready")
            }
            onView(withId(R.id.editorImage)).perform(scrollTo())
            shot("editor_preview")
            onView(withId(R.id.dishNameInput)).perform(scrollTo(), replaceText("Paneer Roll"), closeSoftKeyboard())
            onView(withId(R.id.dishCategoryInput)).perform(scrollTo(), replaceText("Rolls"), closeSoftKeyboard())
            onView(withId(R.id.dishFoodVeg)).perform(scrollTo(), click())
            onView(withId(R.id.dishPriceInput)).perform(scrollTo(), replaceText("120"), closeSoftKeyboard())
            onView(withId(R.id.dishDiscountInput)).perform(scrollTo(), replaceText("150"), closeSoftKeyboard())
            onView(withId(R.id.dishQuantityInput)).perform(scrollTo(), replaceText("12"), closeSoftKeyboard())
            onView(withId(R.id.dishAddVariant)).perform(scrollTo(), click())
            onView(withId(R.id.optionName)).perform(scrollTo(), replaceText("Large"), closeSoftKeyboard())
            onView(withId(R.id.optionPrice)).perform(scrollTo(), replaceText("180"), closeSoftKeyboard())
            shot("editor_variants")
            onView(withId(R.id.editorSave)).perform(scrollTo(), click())
            eventually("discount error") { onView(withText("Must be lower than the price")).check(matches(isDisplayed())); true }
            onView(withId(R.id.dishDiscountInput)).perform(scrollTo(), replaceText("99.50"), closeSoftKeyboard())
            onView(withId(R.id.editorSave)).perform(scrollTo(), click())
            eventually("saved") { menu().dishes.size == 1 }
        }
        val dish = menu().dishes.single()
        assertEquals(99.5, dish.price, 0.0)
        assertEquals(120.0, dish.listPrice, 0.0)
        assertEquals(12, dish.availableQuantity)
        assertEquals(listOf(DishOption("Large", 180.0)), dish.variants)
        assertTrue(dish.imageUrl, dish.imageUrl.contains("menuImages"))
        // The stored file is a JPEG and is served by its token, from the emulator.
        val served = URL(dish.imageUrl.replace("https://firebasestorage.googleapis.com", "http://$HOST:9199")).readBytes()
        assertTrue(served.size in 500..400_000 && served[0] == 0xff.toByte() && served[1] == 0xd8.toByte())
    }

    @Test fun editsADishAndGuardsUnsavedChanges() {
        val id = addDish("Chicken Biryani", 6)
        launch<DishEditorActivity>("itemId" to id).use {
            eventually("form") { onView(withId(R.id.dishNameInput)).perform(scrollTo()).check(matches(withText("Chicken Biryani"))); true }
            onView(withId(R.id.dishPriceInput)).perform(scrollTo(), replaceText("275"), closeSoftKeyboard())
            onView(withId(R.id.editorBack)).perform(scrollTo(), click())
            seen("Discard changes?")
            onView(withText("Keep Editing")).perform(click())
            onView(withId(R.id.editorSave)).perform(scrollTo(), click())
            eventually("updated") { menu().dishes.single().price == 275.0 }
            assertEquals(6, menu().dishes.single().availableQuantity)
        }
    }

    @Test fun anotherOwnersRestaurantIsRefused() {
        setOwner("someone-else")
        val scenario = launch<MenuInventoryActivity>()
        eventually("screen closes") { scenario.state == androidx.lifecycle.Lifecycle.State.DESTROYED }
    }

    @Test fun pagesThroughALongMenu() {
        repeat(21) { addDish("Dish %02d".format(it + 1), 9, "displayOrder" to it) }
        launch<MenuInventoryActivity>().use { scenario ->
            seen("1–20 of 21")
            onView(withId(R.id.menuNext)).perform(click())
            seen("21–21 of 21")
            seen("Dish 21")
            onView(withId(R.id.menuNext)).check(matches(isNotEnabled()))
            // Rotation keeps the page.
            scenario.recreate()
            seen("21–21 of 21")
        }
    }

    @Test fun listRendersAStoredImage() {
        val output = java.io.ByteArrayOutputStream()
        Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(30, 140, 60)) }
            .compress(Bitmap.CompressFormat.JPEG, 90, output)
        val upload = Tasks.await(
            MenuApi.call(
                "uploadMenuItemImage", mapOf(
                    "restaurantId" to R_ID,
                    "base64" to android.util.Base64.encodeToString(output.toByteArray(), android.util.Base64.NO_WRAP)
                )
            )
        )
        val id = addDish("Pictured Dish", 9, "imagePath" to upload.str("imagePath"))
        // Same path and token, but on the local storage emulator instead of Google's host.
        val local = upload.str("imageUrl").replace("https://firebasestorage.googleapis.com", "http://$HOST:9199")
        http(
            "POST", "$DOCS:commit",
            """{"writes":[{"update":{"name":"projects/demo-revon/databases/(default)/documents/restaurants/$R_ID/menuItems/$id","fields":{"imageUrl":{"stringValue":"$local"}}},"updateMask":{"fieldPaths":["imageUrl"]}}]}"""
        )
        launch<MenuInventoryActivity>().use { scenario ->
            eventually("image drawn") {
                var shown = false
                scenario.onActivity {
                    val view = it.findViewById<android.widget.ImageView>(R.id.dishImage)
                    shown = (view?.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap != null
                }
                shown
            }
            shot("list_image")
        }
    }

    @Test fun dashboardOpensTheModuleAndOrderScreensStillLoad() {
        launch<RestaurantDashboardActivity>().use {
            eventually("orders loaded") {
                onView(withId(R.id.dashboardMessage)).perform(scrollTo())
                    .check(matches(withText(containsString("Orders loaded successfully")))); true
            }
            onView(withId(R.id.dashboardMenuInventoryButton)).perform(scrollTo())
            shot("dashboard")
            onView(withId(R.id.dashboardMenuInventoryButton)).perform(click())
            seen("Your menu is empty")
        }
        launch<IncomingOrdersActivity>().use { seen("0 order(s) waiting for acceptance") }
        launch<AcceptedOrdersActivity>().use { seen("0 order(s) waiting to start preparing") }
        launch<PreparingOrdersActivity>().use { seen("0 order(s)") }
        launch<ReadyForPickupOrdersActivity>().use { seen("0 order(s)") }
    }

    @Test fun midnightCanBeChosenAndStaysChosen() {
        val id = addDish("Night Dosa", 6, "mealWindows" to listOf("breakfast"))
        launch<DishEditorActivity>("itemId" to id).use {
            eventually("form") { onView(withId(R.id.dishMealBreakfast)).perform(scrollTo()).check(matches(isChecked())); true }
            onView(withId(R.id.dishMealMidnight)).perform(scrollTo()).check(matches(isNotChecked()))
            onView(withId(R.id.dishMealMidnight)).perform(click())
            onView(withId(R.id.dishMealBreakfast)).perform(scrollTo(), click())
            onView(withId(R.id.dishMealMidnight)).perform(scrollTo())
            shot("editor_midnight")
            onView(withId(R.id.editorSave)).perform(scrollTo(), click())
            eventually("saved") { menu().dishes.single().mealWindows == listOf("midnight") }
        }
        launch<DishEditorActivity>("itemId" to id).use {
            eventually("reopened") { onView(withId(R.id.dishMealMidnight)).perform(scrollTo()).check(matches(isChecked())); true }
            onView(withId(R.id.dishMealBreakfast)).perform(scrollTo()).check(matches(isNotChecked()))
            // Unticking it counts as an unsaved change.
            onView(withId(R.id.dishMealMidnight)).perform(scrollTo(), click())
            onView(withId(R.id.editorBack)).perform(scrollTo(), click())
            seen("Discard changes?")
        }
    }

    @Test fun refreshedTokenGoesToTheVerifiedRestaurant() {
        val context = instrumentation.targetContext
        PartnerSession.clear(context)
        // Opening the sign-in screen verifies the owner and remembers the restaurant.
        launch<MainActivity>().use {
            eventually("verified") { PartnerSession.restaurantFor(context, uid) == R_ID }
        }
        val token = "test-token_" + "a".repeat(40)
        PartnerSession.onTokenRefreshed(context, token)
        eventually("registered") { tokens().contains(token) }
        val hash = java.security.MessageDigest.getInstance("SHA-256").digest(token.toByteArray())
            .joinToString("") { "%02x".format(it) }
        assertTrue(tokens().contains("notificationTokens/$hash"))
        assertTrue(tokens().contains(uid))
    }

    @Test fun nothingIsRegisteredWithoutAVerifiedRestaurant() {
        val context = instrumentation.targetContext
        // Another account's saved restaurant must not be used.
        PartnerSession.save(context, "someone-else", R_ID)
        PartnerSession.onTokenRefreshed(context, "test-token_" + "b".repeat(40))
        // An unapproved restaurant is forgotten at the next sign-in check.
        setOwner(uid, approved = false)
        PartnerSession.save(context, uid, R_ID)
        launch<MainActivity>().use {
            eventually("forgotten") { PartnerSession.restaurantFor(context, uid) == null }
        }
        PartnerSession.onTokenRefreshed(context, "test-token_" + "c".repeat(40))
        Thread.sleep(3000)
        assertTrue(!tokens().contains("test-token_"))
        PartnerSession.clear(context)
    }
}
