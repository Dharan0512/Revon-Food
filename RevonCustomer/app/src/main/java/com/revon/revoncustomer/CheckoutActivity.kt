package com.revon.revoncustomer

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.functions.FirebaseFunctionsException
import com.revon.revoncustomer.data.AddressText
import com.revon.revoncustomer.data.Cart
import com.revon.revoncustomer.data.CartCheck
import com.revon.revoncustomer.data.CartRules
import com.revon.revoncustomer.data.Dish
import com.revon.revoncustomer.data.Money
import com.revon.revoncustomer.data.SavedAddresses
import com.revon.revoncustomer.ui.DeliveryLocation
import com.revon.revoncustomer.ui.DeliveryPlace
import com.revon.revoncustomer.ui.LocationController
import com.revon.revoncustomer.ui.RevonActivity
import com.revon.revoncustomer.ui.RevonSheet
import com.revon.revoncustomer.ui.applyInsets
import com.revon.revoncustomer.ui.comfortableWidth
import com.revon.revoncustomer.ui.billDivider
import com.revon.revoncustomer.ui.billLine
import com.revon.revoncustomer.ui.friendly
import com.revon.revoncustomer.ui.heading
import com.revon.revoncustomer.ui.openOrder
import com.revon.revoncustomer.ui.pulse
import com.revon.revoncustomer.ui.sheetRow
import com.revon.revoncustomer.ui.show
import com.revon.revoncustomer.ui.snack
import java.util.Locale
import java.util.UUID

/**
 * Checkout. Prices, availability and the delivery fee are verified with the server before
 * the order can be placed, and placeOrder verifies everything again.
 */
class CheckoutActivity : RevonActivity() {

    private val db = FirebaseFirestore.getInstance()
    private val functions = FirebaseFunctions.getInstance("asia-south1")

    private lateinit var location: LocationController
    private lateinit var statusText: TextView
    private lateinit var addressInput: TextInputEditText
    private lateinit var noteInput: TextInputEditText
    private lateinit var placeOrderButton: MaterialButton

    private var place: DeliveryPlace? = null
    private var check: CartCheck? = null
    private var checkoutValid = false
    private var deliveryQuoteReady = false
    private var quotedFee = 0.0
    private var quotedMeters = 0
    private var quoteVersion = 0

    // One ID per checkout makes a retried order safe: the server returns the first one.
    private var submissionId: String = UUID.randomUUID().toString()
    private var submittingOrder = false
    private var orderCompleted = false
    private var completedOrderId = ""
    private var completedTotal = 0.0
    private var retry: (() -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        submissionId = savedInstanceState?.getString("submissionId") ?: submissionId
        orderCompleted = savedInstanceState?.getBoolean("orderCompleted") ?: false
        completedOrderId = savedInstanceState?.getString("completedOrderId").orEmpty()
        completedTotal = savedInstanceState?.getDouble("completedTotal") ?: 0.0
        location = LocationController(this) {
            refreshSelectedLocation()
            loadDeliveryQuote()
        }
        setContentView(R.layout.activity_checkout)
        findViewById<View>(R.id.checkoutScroll).comfortableWidth()
        findViewById<View>(R.id.checkoutBottom).comfortableWidth()
        findViewById<View>(R.id.checkoutDone).comfortableWidth()
        applyInsets(findViewById(R.id.screenHeader), findViewById(R.id.checkoutBottom))

        statusText = findViewById(R.id.checkoutStatus)
        addressInput = findViewById(R.id.deliveryAddressInput)
        noteInput = findViewById(R.id.checkoutNote)
        placeOrderButton = findViewById(R.id.placeOrderButton)
        findViewById<TextView>(R.id.screenTitle).apply { text = "Checkout"; heading(this) }
        listOf(R.id.checkoutDeliverTitle, R.id.checkoutContactTitle, R.id.checkoutPaymentTitle, R.id.checkoutSummaryTitle, R.id.checkoutDoneTitle)
            .forEach { heading(findViewById(it)) }
        findViewById<View>(R.id.screenBack).setOnClickListener { onBackPressedDispatcher.onBackPressed() }
        findViewById<View>(R.id.checkoutPlace).setOnClickListener { if (!submittingOrder) location.showOptions() }
        addressInput.doAfterTextChanged { findViewById<TextInputLayout>(R.id.checkoutAddressLayout).error = null }
        placeOrderButton.setOnClickListener { retry?.invoke() ?: confirmAndSubmitOrder() }
        findViewById<View>(R.id.checkoutTrack).setOnClickListener {
            openOrder(this, completedOrderId)
            finish()
        }
        findViewById<View>(R.id.checkoutClose).setOnClickListener { goHome() }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                // Leaving mid-submission would hide whether the order went through.
                if (submittingOrder) statusText.snack("Please wait while we place your order.")
                else if (orderCompleted) goHome()
                else finish()
            }
        })
        refreshSelectedLocation()
        if (orderCompleted) {
            setResult(RESULT_OK)
            showCompleted()
        } else {
            loadContact()
            validateCheckout()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("submissionId", submissionId)
        outState.putBoolean("orderCompleted", orderCompleted)
        outState.putString("completedOrderId", completedOrderId)
        outState.putDouble("completedTotal", completedTotal)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        val before = place
        refreshSelectedLocation()
        if (!orderCompleted && before != place) {
            deliveryQuoteReady = false
            if (checkoutValid) loadDeliveryQuote()
        }
        if (!orderCompleted) loadContact()
    }

    override fun onDestroy() {
        location.stopDetection()
        super.onDestroy()
    }

    private fun goHome() {
        startActivity(Intent(this, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        finish()
    }

    private fun refreshSelectedLocation() {
        val next = DeliveryLocation.selected(this)?.takeIf { it.nickname.isNotBlank() }
        if (next != place || findViewById<TextView>(R.id.checkoutPlaceName).text.isEmpty()) {
            place = next
            findViewById<TextView>(R.id.checkoutPlaceName).text = next?.nickname ?: "Choose a delivery place"
            findViewById<TextView>(R.id.checkoutPlaceArea).text = next?.area ?: "We need a saved place to calculate delivery"
            findViewById<View>(R.id.checkoutPlace).contentDescription =
                "Delivery place: ${next?.nickname ?: "none"}. ${next?.area.orEmpty()}. Change"
            // The written address belongs to the place, so it changes with it.
            addressInput.setText(next?.let { SavedAddresses.get(this, it.nickname) }.orEmpty())
        }
    }

    private fun loadContact() {
        val user = FirebaseAuth.getInstance().currentUser ?: return
        db.collection("customers").document(user.uid).get().addOnSuccessListener { doc ->
            if (isFinishing || isDestroyed) return@addOnSuccessListener
            findViewById<LinearLayout>(R.id.checkoutContact).apply {
                removeAllViews()
                addView(sheetRow(context, R.drawable.ic_user, doc.getString("name").orEmpty().ifBlank { "Add your name" },
                    doc.getString("phone").orEmpty().ifBlank { "Add your mobile number" }) {
                    startActivity(Intent(this@CheckoutActivity, ProfileActivity::class.java))
                })
            }
        }
    }

    // -------------------------------------------------------------- verification

    private fun validateCheckout() {
        checkoutValid = false
        deliveryQuoteReady = false
        retry = null
        ++quoteVersion
        placeOrderButton.isEnabled = false
        placeOrderButton.text = "Place order"
        statusText.text = "Checking restaurant and menu prices…"

        val restaurantId = CartStorage.getRestaurantId(this)
        val savedItems = CartStorage.load(this)
        if (restaurantId.isNullOrBlank() || savedItems.isEmpty()) {
            showError("Your cart is empty", false)
            return
        }
        if (savedItems.any { it.id.isBlank() || it.quantity <= 0 || it.quantity > Dish.MAX_PER_DISH } ||
            savedItems.map { it.id }.distinct().size != savedItems.size) {
            showError("Please review the items in your cart.", false)
            return
        }
        val restaurantRef = db.collection("restaurants").document(restaurantId)
        restaurantRef.get(Source.SERVER).addOnSuccessListener { restaurant ->
            if (isFinishing || isDestroyed) return@addOnSuccessListener
            if (!restaurant.exists() || restaurant.getBoolean("isApproved") != true) {
                showError("This restaurant is not available.", false)
                return@addOnSuccessListener
            }
            if (restaurant.getBoolean("isOpen") != true) {
                showError("This restaurant is closed right now.", false)
                return@addOnSuccessListener
            }
            restaurantRef.collection("menuItems").get(Source.SERVER).addOnSuccessListener { documents ->
                if (isFinishing || isDestroyed) return@addOnSuccessListener
                val name = restaurant.getString("name").orEmpty()
                val menu = documents.documents.mapNotNull { Dish.from(it.id, restaurantId, name, it.data.orEmpty()) }.associateBy { it.id }
                val result = CartRules.check(savedItems.map { Triple(it.id, it.quantity, it.name to it.price) }, menu, true)
                val problem = result.lines.firstOrNull { it.problem != null }
                if (!result.canCheckout) {
                    showError(result.blocker ?: "${problem?.name}: ${problem?.problem?.lowercase()}. Please update your cart.", false)
                    return@addOnSuccessListener
                }
                check = result
                checkoutValid = true
                renderSummary()
                loadDeliveryQuote()
            }.addOnFailureListener { showError("Menu prices could not be checked. ${it.friendly()}", true) }
        }.addOnFailureListener { showError("The restaurant could not be checked. ${it.friendly()}", true) }
    }

    private fun showError(message: String, canRetry: Boolean) {
        if (isFinishing || isDestroyed) return
        ++quoteVersion
        deliveryQuoteReady = false
        checkoutValid = false
        statusText.text = message
        offer(if (canRetry) "Try again" else "Back to cart") { if (canRetry) validateCheckout() else finish() }
    }

    private fun offer(label: String, action: () -> Unit) {
        retry = {
            retry = null
            action()
        }
        placeOrderButton.text = label
        placeOrderButton.isEnabled = true
    }

    private fun renderSummary() {
        val current = check ?: return
        val items = findViewById<LinearLayout>(R.id.checkoutItemsContainer)
        items.removeAllViews()
        current.lines.forEach { items.billLine("${it.quantity} × ${it.name}", Money.rupees(it.total)) }
        val bill = findViewById<LinearLayout>(R.id.checkoutBill)
        bill.removeAllViews()
        bill.billLine("Item total", Money.rupees(Money.sum(listOf(current.subtotal, current.savings))))
        if (current.savings > 0) bill.billLine("Offer savings", "−" + Money.rupees(current.savings), colorId = R.color.revon_success)
        bill.billLine("Delivery fee", if (deliveryQuoteReady) Money.rupees(quotedFee) else "—")
        bill.billDivider()
        bill.billLine("To pay in cash", if (deliveryQuoteReady) Money.rupees(total()) else "—", strong = true)
    }

    private fun total() = Money.sum(listOf(check?.subtotal ?: 0.0, quotedFee))

    private fun loadDeliveryQuote() {
        val restaurantId = CartStorage.getRestaurantId(this)
        val version = ++quoteVersion
        deliveryQuoteReady = false
        retry = null
        placeOrderButton.isEnabled = false
        placeOrderButton.text = "Place order"
        if (!checkoutValid || restaurantId.isNullOrBlank()) return
        renderSummary()
        val target = place
        if (target == null) {
            statusText.text = "Choose a delivery place to calculate the delivery fee."
            offer("Choose delivery place") { location.showOptions() }
            return
        }
        statusText.text = "Calculating road distance and delivery fee…"
        functions.getHttpsCallable("getDeliveryQuote")
            .call(mapOf("restaurantId" to restaurantId,
                "deliveryLocation" to mapOf("latitude" to target.latitude, "longitude" to target.longitude)))
            .addOnSuccessListener { result ->
                if (version != quoteVersion || orderCompleted || isFinishing || isDestroyed) return@addOnSuccessListener
                val response = result.data as? Map<*, *>
                val fee = (response?.get("deliveryFee") as? Number)?.toDouble()
                val meters = (response?.get("roadDistanceMeters") as? Number)?.toInt()
                if (fee == null || meters == null || fee < 0 || meters !in 0..5000 || response["eligible"] != true) {
                    statusText.text = "The delivery fee could not be calculated."
                    offer("Try again") { loadDeliveryQuote() }
                    return@addOnSuccessListener
                }
                quotedFee = fee
                quotedMeters = meters
                deliveryQuoteReady = true
                renderSummary()
                statusText.text = String.format(Locale.US, "Delivers here  •  %.1f km by road", meters / 1000.0)
                placeOrderButton.isEnabled = checkoutValid
                placeOrderButton.text = "Place order  •  ${Money.rupees(total())}"
            }
            .addOnFailureListener { error ->
                if (version != quoteVersion || isFinishing || isDestroyed) return@addOnFailureListener
                deliveryQuoteReady = false
                statusText.text = "Delivery unavailable: ${error.localizedMessage ?: "road distance could not be calculated"}"
                offer("Try again") { loadDeliveryQuote() }
            }
    }

    // ---------------------------------------------------------------- submission

    private fun fullAddress() = AddressText.combine(addressInput.text.toString(), noteInput.text.toString())

    private fun addressProblem(): Boolean {
        val problem = AddressText.problem(addressInput.text.toString(), noteInput.text.toString())
        findViewById<TextInputLayout>(R.id.checkoutAddressLayout).error = problem
        if (problem != null) {
            addressInput.requestFocus()
            findViewById<View>(R.id.checkoutScroll).scrollTo(0, 0)
        }
        return problem != null
    }

    private fun confirmAndSubmitOrder() {
        if (!checkoutValid || !deliveryQuoteReady || submittingOrder || orderCompleted) return
        refreshSelectedLocation()
        val target = place ?: return loadDeliveryQuote()
        if (addressProblem()) return
        val sheet = RevonSheet(this, "Confirm your order")
        sheet.add(sheetRow(this, R.drawable.ic_pin, target.nickname, fullAddress(), android.widget.Space(this)) {}.apply {
            isClickable = false
            isFocusable = false
        }, 8)
        sheet.add(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            billLine("Food", Money.rupees(check?.subtotal ?: 0.0))
            billLine(String.format(Locale.US, "Delivery (%.1f km)", quotedMeters / 1000.0), Money.rupees(quotedFee))
            billDivider()
            billLine("Pay in cash", Money.rupees(total()), strong = true)
        }, 12)
        sheet.button("Yes, place order") {
            if (DeliveryLocation.selected(this) != target) statusText.snack("Your location changed. Please review and confirm again.")
            else if (deliveryQuoteReady) submitOrder()
            true
        }.button("Edit details", "text") { true }.show()
    }

    private fun submitOrder() {
        if (!checkoutValid || !deliveryQuoteReady || submittingOrder || orderCompleted || addressProblem()) return
        val restaurantId = CartStorage.getRestaurantId(this)
        val savedItems = CartStorage.load(this)
        // The place chosen on the map is the destination, not a new GPS fix.
        val target = place
        if (restaurantId.isNullOrBlank() || savedItems.isEmpty()) {
            showError("Your cart is empty", false)
            return
        }
        if (target == null || target.area.isBlank()) {
            statusText.snack("Choose a delivery place first.")
            return
        }
        SavedAddresses.set(this, target.nickname, addressInput.text.toString().trim())
        val requestData = hashMapOf<String, Any>(
            "restaurantId" to restaurantId,
            "deliveryAddress" to fullAddress(),
            "deliveryLocation" to mapOf(
                "latitude" to target.latitude,
                "longitude" to target.longitude,
                "nickname" to target.nickname,
                "area" to target.area
            ),
            "submissionId" to submissionId,
            "items" to savedItems.map { mapOf("itemId" to it.id, "quantity" to it.quantity) }
        )
        setSubmitting(true)
        functions.getHttpsCallable("placeOrder").call(requestData)
            .addOnSuccessListener { result ->
                setSubmitting(false)
                val response = result.data as? Map<*, *>
                val orderId = response?.get("orderId") as? String
                if (orderId.isNullOrBlank()) {
                    statusText.text = "We could not confirm your order. You may retry safely."
                    return@addOnSuccessListener
                }
                orderCompleted = true
                completedOrderId = orderId
                completedTotal = (response["total"] as? Number)?.toDouble() ?: total()
                // Clear the saved cart only after server confirmation.
                Cart.clear(this)
                setResult(RESULT_OK)
                showCompleted()
            }
            .addOnFailureListener { error ->
                setSubmitting(false)
                val refused = (error as? FirebaseFunctionsException)?.code == FirebaseFunctionsException.Code.FAILED_PRECONDITION
                // Without an answer we cannot say it failed; the same submission ID makes retrying safe.
                statusText.text = if (refused) "Order not placed. ${error.localizedMessage.orEmpty()}"
                else "We could not confirm your order: ${error.localizedMessage ?: "no connection"}. You can retry safely."
                // Stock, price or opening changed: verify again instead of inviting a blind retry.
                if (refused) offer("Check again") { validateCheckout() }
            }
    }

    private fun setSubmitting(value: Boolean) {
        submittingOrder = value
        if (isDestroyed) return
        placeOrderButton.isEnabled = !value && checkoutValid && deliveryQuoteReady
        placeOrderButton.text = if (value) "Placing your order…" else "Place order  •  ${Money.rupees(total())}"
        addressInput.isEnabled = !value
        noteInput.isEnabled = !value
        if (value) statusText.text = "Please keep this screen open"
    }

    private fun showCompleted() {
        findViewById<View>(R.id.checkoutScroll).show(false)
        findViewById<View>(R.id.checkoutBottom).show(false)
        findViewById<View>(R.id.checkoutDone).show(true)
        findViewById<TextView>(R.id.screenTitle).text = ""
        findViewById<View>(R.id.checkoutDoneIcon).pulse()
        findViewById<TextView>(R.id.checkoutDoneText).text =
            "Order #${completedOrderId.takeLast(8).uppercase()}\nPay ${Money.rupees(completedTotal)} in cash when it arrives."
    }
}
