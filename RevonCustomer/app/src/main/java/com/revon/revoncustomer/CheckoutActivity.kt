package com.revon.revoncustomer

import android.app.AlertDialog
import android.content.Intent
import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.location.Location
import android.location.Geocoder
import android.location.Address
import android.os.SystemClock
import android.os.Build
import java.io.IOException
import kotlin.concurrent.thread
import android.location.LocationListener
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.firebase.firestore.FirebaseFirestore
import java.util.Locale
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.functions.FirebaseFunctionsException
import java.util.UUID

class CheckoutActivity : AppCompatActivity() {

    private val db = FirebaseFirestore.getInstance()
    private lateinit var selectedLocationText: TextView
    private var selectedNickname = ""
    private var selectedArea = ""
    private var selectedLatitude: Double? = null
    private var selectedLongitude: Double? = null


    private lateinit var statusText: TextView
    private lateinit var totalText: TextView
    private lateinit var itemsContainer: LinearLayout
    private lateinit var addressInput: EditText
    private lateinit var placeOrderButton: Button
    private lateinit var currentLocationButton: Button
    private lateinit var locationMessage: TextView
    private lateinit var locationManager: LocationManager
    private val locationHandler = Handler(Looper.getMainLooper())
    private val locationListeners = mutableListOf<LocationListener>()
    private var locationTimeout: Runnable? = null
    private var detectingLocation = false
    private var detectedLocation: Location? = null
    private var locationLookupVersion = 0

    private val locationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        if (permissions.values.any { it }) {
            detectCurrentLocation()
        } else {
            locationMessage.text = "Location permission denied. You can still enter your address manually."
        }
    }

    private var verifiedSubtotal = 0.0
    private var checkoutValid = false
    private var deliveryQuoteReady = false
    private var quotedFee = 0.0
    private var quotedMeters = 0
    private var quoteVersion = 0

    private val functions = FirebaseFunctions.getInstance("asia-south1")

    private var submissionId: String = UUID.randomUUID().toString()
    private var submittingOrder = false
    private var orderCompleted = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        submissionId = savedInstanceState
            ?.getString("submissionId")
            ?: UUID.randomUUID().toString()

        orderCompleted = savedInstanceState
            ?.getBoolean("orderCompleted")
            ?: false

        enableEdgeToEdge()
        setContentView(R.layout.activity_checkout)

        ViewCompat.setOnApplyWindowInsetsListener(
            findViewById(R.id.checkoutRoot)
        ) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars()
            )
            view.setPadding(
                bars.left, bars.top, bars.right, bars.bottom
            )
            insets
        }

        statusText = findViewById(R.id.checkoutStatus)
        totalText = findViewById(R.id.checkoutTotalText)
        itemsContainer = findViewById(R.id.checkoutItemsContainer)
        addressInput = findViewById(R.id.deliveryAddressInput)
        placeOrderButton = findViewById(R.id.placeOrderButton)
        locationManager = getSystemService(LOCATION_SERVICE) as LocationManager
        currentLocationButton = findViewById(R.id.useCurrentLocationButton)
        currentLocationButton.isEnabled = true
        currentLocationButton.text = "Use My Current Location"
        currentLocationButton.text = "Change Delivery Location on Home"
        currentLocationButton.setOnClickListener { goToHomeForLocation() }
        findViewById<Button>(R.id.selectLocationOnMapButton).apply {
            isEnabled = true
            text = "Choose Saved Place / Map on Home"
            setOnClickListener { goToHomeForLocation() }
        }
        selectedLocationText = findViewById(R.id.checkoutSelectedLocationText)
        refreshSelectedLocation()

        // Show GPS feedback separately, without overwriting checkout verification status.
        val addressParent = addressInput.parent as LinearLayout
        locationMessage = TextView(this).apply {
            text = "The selected Home location is used for delivery. Enter the exact house address below."
            textSize = 14f
            setTextColor(Color.DKGRAY)
            setPadding(0, 12, 0, 12)
        }
        addressParent.addView(locationMessage, addressParent.indexOfChild(addressInput))

        findViewById<TextView>(R.id.checkoutBackButton)
            .setOnClickListener { finish() }

        placeOrderButton.setOnClickListener {
            confirmAndSubmitOrder()
        }

        validateCheckout()
    }

    override fun onResume() {
        super.onResume()
        if (::selectedLocationText.isInitialized) {
            val oldLat = selectedLatitude
            val oldLng = selectedLongitude
            refreshSelectedLocation()
            if (oldLat != selectedLatitude || oldLng != selectedLongitude) {
                deliveryQuoteReady = false
                if (checkoutValid) loadDeliveryQuote()
            }
        }
    }

    private fun goToHomeForLocation() {
        Toast.makeText(this, "Choose a place on Home, then return to Checkout", Toast.LENGTH_LONG).show()
        val intent = Intent(this, HomeActivity::class.java)
        startActivity(intent)
    }

    private fun refreshSelectedLocation() {
        val prefs = getSharedPreferences("revon_delivery_location", MODE_PRIVATE)
        selectedNickname = prefs.getString("nickname", "").orEmpty()
        selectedArea = prefs.getString("area", "").orEmpty()
        selectedLatitude = prefs.getString("latitude", null)?.toDoubleOrNull()
        selectedLongitude = prefs.getString("longitude", null)?.toDoubleOrNull()
        val valid = !selectedNickname.isBlank() && !selectedArea.isBlank() &&
                selectedLatitude?.let { it in -90.0..90.0 } == true &&
                selectedLongitude?.let { it in -180.0..180.0 } == true
        selectedLocationText.text = if (valid) {
            "📍 Selected: $selectedNickname\n$selectedArea\nVerify this is the correct house/location."
        } else {
            "⚠ No saved delivery location selected. Return to Home and select a location first."
        }
    }

    private fun confirmAndSubmitOrder() {
        if (!checkoutValid || !deliveryQuoteReady || submittingOrder || orderCompleted) {
            Toast.makeText(this, "Wait for the delivery quote before ordering", Toast.LENGTH_LONG).show()
            return
        }
        refreshSelectedLocation()
        if (selectedNickname.isBlank() || selectedArea.isBlank() ||
            selectedLatitude == null || selectedLongitude == null) {
            Toast.makeText(this, "Select your delivery location on Home first", Toast.LENGTH_LONG).show()
            return
        }
        val address = addressInput.text.toString().trim()
        if (address.length !in 20..500) {
            addressInput.error = "Enter full house/flat number, building, street, area, city and PIN (20–500 characters)"
            addressInput.requestFocus()
            return
        }
        if (!Regex("\\b[1-9][0-9]{5}\\b").containsMatchIn(address)) {
            addressInput.error = "Include your 6-digit PIN code in the full address"
            addressInput.requestFocus()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Confirm delivery destination and payment")
            .setMessage("Saved place: $selectedNickname\nArea: $selectedArea\n\nFull address:\n$address\n\nRoad distance: ${"%.2f".format(Locale.US, quotedMeters / 1000.0)} km\nFood: ₹${money(verifiedSubtotal)}\nDelivery: ₹${money(quotedFee)}\nCOD total: ₹${money(verifiedSubtotal + quotedFee)}\n\nConfirm the correct house and amount.")
            .setNegativeButton("Edit address", null)
            .setPositiveButton("Yes, place order") { _, _ ->
                val prefs = getSharedPreferences("revon_delivery_location", MODE_PRIVATE)
                if (prefs.getString("latitude", null)?.toDoubleOrNull() != selectedLatitude ||
                    prefs.getString("longitude", null)?.toDoubleOrNull() != selectedLongitude ||
                    prefs.getString("nickname", null) != selectedNickname) {
                    Toast.makeText(this, "Location changed. Review and confirm again.", Toast.LENGTH_LONG).show()
                } else if (deliveryQuoteReady) submitOrder()
            }
            .show()
    }

    private fun requestCurrentLocation() {
        val fineGranted = ContextCompat.checkSelfPermission(
            this, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarseGranted = ContextCompat.checkSelfPermission(
            this, Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (fineGranted || coarseGranted) {
            detectCurrentLocation()
        } else {
            locationPermissionLauncher.launch(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            )
        }
    }

    private fun detectCurrentLocation() {
        if (detectingLocation) return
        val fineGranted = ContextCompat.checkSelfPermission(
            this, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarseGranted = ContextCompat.checkSelfPermission(
            this, Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!fineGranted && !coarseGranted) {
            locationMessage.text = "Location permission is required. You can enter your address manually."
            return
        }

        val providers = mutableListOf<String>()
        if (locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
            providers.add(LocationManager.NETWORK_PROVIDER)
        }
        if (fineGranted && locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
            providers.add(LocationManager.GPS_PROVIDER)
        }
        if (providers.isEmpty()) {
            locationMessage.text = "Location services are unavailable. Enable Location or enter your address manually."
            return
        }

        locationLookupVersion++
        // Use a recent cached fix only; older positions could be the wrong delivery area.
        val recent = providers.mapNotNull { provider ->
            try { locationManager.getLastKnownLocation(provider) }
            catch (_: SecurityException) { null }
            catch (_: IllegalArgumentException) { null }
        }.filter { location ->
            val ageMs = SystemClock.elapsedRealtimeNanos() / 1_000_000L -
                    location.elapsedRealtimeNanos / 1_000_000L
            ageMs in 0..120_000L && location.accuracy > 0f && location.accuracy <= 500f
        }.minByOrNull { it.accuracy }
        if (recent != null) {
            detectedLocation = recent
            locationMessage.text = "Location found. Identifying your area..."
            showReadableLocation(recent)
            return
        }

        detectingLocation = true
        currentLocationButton.isEnabled = false
        locationMessage.text = "Finding your location using GPS and network..."
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                if (!detectingLocation) return
                stopLocationDetection()
                detectedLocation = location
                locationMessage.text = "Location found. Identifying your area..."
                showReadableLocation(location)
            }
            override fun onProviderDisabled(provider: String) {
                // Other providers may still return a fix; wait for timeout.
            }
        }
        var registered = false
        for (provider in providers) {
            try {
                locationManager.requestLocationUpdates(
                    provider, 0L, 0f, listener, Looper.getMainLooper()
                )
                registered = true
            } catch (_: SecurityException) {
                // Continue with another permitted provider.
            } catch (_: IllegalArgumentException) {
                // Continue with another available provider.
            }
        }
        if (registered) locationListeners.add(listener)
        if (!registered) {
            stopLocationDetection()
            locationMessage.text = "Unable to access location services. Enter your address manually."
            return
        }
        val timeout = Runnable {
            stopLocationDetection()
            locationMessage.text = "Could not detect your location. Try again near a window or enter your address manually."
        }
        locationTimeout = timeout
        locationHandler.postDelayed(timeout, 30000L)
    }

    // Convert GPS coordinates to a readable address without showing raw coordinates.
    // This is display-only; the customer still enters the complete delivery address.
    private fun showReadableLocation(location: Location) {
        val version = ++locationLookupVersion
        if (!Geocoder.isPresent()) {
            locationMessage.text = "Location detected, but address lookup is unavailable. Enter your complete delivery address below."
            return
        }
        val geocoder = Geocoder(this, Locale.getDefault())

        fun display(addresses: List<Address>?) {
            if (version != locationLookupVersion || isFinishing || isDestroyed) return
            val address = addresses?.firstOrNull()
            if (address == null) {
                locationMessage.text = "Location detected, but the address could not be identified. Enter your complete delivery address below."
                return
            }
            val parts = listOfNotNull(
                address.thoroughfare?.takeIf { it.isNotBlank() },
                address.subLocality?.takeIf { it.isNotBlank() },
                address.locality?.takeIf { it.isNotBlank() },
                address.adminArea?.takeIf { it.isNotBlank() },
                address.postalCode?.takeIf { it.isNotBlank() }
            ).distinct()
            val readable = parts.joinToString(", ").ifBlank {
                address.getAddressLine(0).orEmpty()
            }
            locationMessage.text = if (readable.isNotBlank()) {
                "Detected area: $readable\nPlease verify this location and enter your flat, building, landmark and full delivery address below."
            } else {
                "Location detected, but street details are unavailable. Enter your complete delivery address below."
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            try {
                geocoder.getFromLocation(location.latitude, location.longitude, 1,
                    object : Geocoder.GeocodeListener {
                        override fun onGeocode(addresses: MutableList<Address>) {
                            runOnUiThread { display(addresses) }
                        }
                        override fun onError(errorMessage: String?) {
                            runOnUiThread { display(null) }
                        }
                    }
                )
            } catch (error: Exception) {
                display(null)
            }
        } else {
            thread(name = "revon-address-lookup") {
                @Suppress("DEPRECATION")
                val addresses = try {
                    geocoder.getFromLocation(location.latitude, location.longitude, 1)
                } catch (error: IOException) {
                    null
                } catch (error: IllegalArgumentException) {
                    null
                }
                runOnUiThread { display(addresses) }
            }
        }
    }

    private fun stopLocationDetection() {
        locationListeners.distinct().forEach { locationManager.removeUpdates(it) }
        locationListeners.clear()
        locationTimeout?.let { locationHandler.removeCallbacks(it) }
        locationTimeout = null
        detectingLocation = false
        currentLocationButton.isEnabled = true
    }

    override fun onStop() {
        locationLookupVersion++
        if (detectingLocation) {
            stopLocationDetection()
            locationMessage.text = "Location detection stopped. Tap again to retry."
        }
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("submissionId", submissionId)
        outState.putBoolean("orderCompleted", orderCompleted)
        super.onSaveInstanceState(outState)
    }

    private fun validateCheckout() {

        if (orderCompleted) {
            checkoutValid = false
            placeOrderButton.isEnabled = false
            statusText.text = "Order already placed successfully"
            return
        }

        checkoutValid = false
        deliveryQuoteReady = false
        ++quoteVersion
        placeOrderButton.isEnabled = false
        verifiedSubtotal = 0.0
        itemsContainer.removeAllViews()
        totalText.text = "Verified subtotal: —"
        statusText.text = "Checking restaurant and menu prices..."

        val restaurantId = CartStorage.getRestaurantId(this)
        val savedItems = CartStorage.load(this)

        if (restaurantId.isNullOrBlank() || savedItems.isEmpty()) {
            showError("Your cart is empty")
            return
        }

        if (savedItems.any {
                it.id.isBlank() || it.quantity <= 0 || it.quantity > 50
            } || savedItems.map { it.id }.distinct().size != savedItems.size
        ) {
            showError("Invalid cart. Please review your items.")
            return
        }

        val restaurantRef = db.collection("restaurants")
            .document(restaurantId)

        restaurantRef.get(com.google.firebase.firestore.Source.SERVER)
            .addOnSuccessListener { restaurant ->

                if (!restaurant.exists() ||
                    restaurant.getBoolean("isApproved") != true
                ) {
                    showError("Restaurant is not available")
                    return@addOnSuccessListener
                }

                if (restaurant.getBoolean("isOpen") != true) {
                    showError("Restaurant is currently closed")
                    return@addOnSuccessListener
                }

                restaurantRef.collection("menuItems")
                    .get(com.google.firebase.firestore.Source.SERVER)
                    .addOnSuccessListener { menuDocuments ->

                        val menuById =
                            menuDocuments.documents.associateBy { it.id }

                        var subtotal = 0.0
                        val displayLines = mutableListOf<String>()

                        for (savedItem in savedItems) {

                            val menuItem = menuById[savedItem.id]

                            if (menuItem == null ||
                                menuItem.getBoolean("isAvailable") != true
                            ) {
                                showError(
                                    "An item is unavailable. Please review your cart."
                                )
                                return@addOnSuccessListener
                            }

                            val price = menuItem.getDouble("price")
                            val name = menuItem.getString("name")

                            if (price == null ||
                                !price.isFinite() ||
                                price < 0.0 ||
                                name.isNullOrBlank()
                            ) {
                                showError("Invalid menu data")
                                return@addOnSuccessListener
                            }

                            val lineTotal = price * savedItem.quantity
                            subtotal += lineTotal

                            displayLines.add(
                                "$name × ${savedItem.quantity}  —  " +
                                        "₹${money(lineTotal)}"
                            )
                        }

                        if (!subtotal.isFinite()) {
                            showError("Invalid order total")
                            return@addOnSuccessListener
                        }

                        verifiedSubtotal = subtotal
                        checkoutValid = true

                        displayLines.forEach { line ->
                            val itemText = TextView(this).apply {
                                text = line
                                textSize = 16f
                                setTextColor(Color.BLACK)
                                setPadding(0, 12, 0, 12)
                            }
                            itemsContainer.addView(itemText)
                        }

                        totalText.text =
                            "Verified subtotal: ₹${money(verifiedSubtotal)}"

                        statusText.text =
                            "Restaurant and menu prices verified"

                        loadDeliveryQuote()

                    }
                    .addOnFailureListener { error ->
                        showError(
                            "Menu verification failed: " +
                                    (error.localizedMessage ?: "Unknown error")
                        )
                    }

            }
            .addOnFailureListener { error ->
                showError(
                    "Restaurant verification failed: " +
                            (error.localizedMessage ?: "Unknown error")
                )
            }
    }

    private fun showError(message: String) {
        ++quoteVersion
        deliveryQuoteReady = false
        checkoutValid = false
        placeOrderButton.isEnabled = false
        statusText.text = message
        totalText.text = "Verified subtotal: —"
        itemsContainer.removeAllViews()
    }

    private fun loadDeliveryQuote() {
        val restaurantId = CartStorage.getRestaurantId(this)
        refreshSelectedLocation()
        val lat = selectedLatitude
        val lng = selectedLongitude
        val version = ++quoteVersion
        deliveryQuoteReady = false
        placeOrderButton.isEnabled = false
        if (!checkoutValid || restaurantId.isNullOrBlank() || lat == null || lng == null ||
            selectedNickname.isBlank() || selectedArea.isBlank()) {
            statusText.text = "Choose a saved delivery location on Home to calculate delivery."
            return
        }
        statusText.text = "Calculating road distance and delivery fee..."
        functions.getHttpsCallable("getDeliveryQuote")
            .call(mapOf("restaurantId" to restaurantId,
                "deliveryLocation" to mapOf("latitude" to lat, "longitude" to lng)))
            .addOnSuccessListener { result ->
                if (version != quoteVersion || orderCompleted || isFinishing) return@addOnSuccessListener
                val response = result.data as? Map<*, *>
                val fee = (response?.get("deliveryFee") as? Number)?.toDouble()
                val meters = (response?.get("roadDistanceMeters") as? Number)?.toInt()
                if (fee == null || meters == null || fee < 0 || meters !in 0..5000 ||
                    response["eligible"] != true) {
                    statusText.text = "Delivery quote unavailable. Please retry checkout."
                    return@addOnSuccessListener
                }
                quotedFee = fee
                quotedMeters = meters
                deliveryQuoteReady = true
                totalText.text = "Food: ₹${money(verifiedSubtotal)}  |  Delivery: ₹${money(fee)}\nCOD total: ₹${money(verifiedSubtotal + fee)}"
                statusText.text = "Delivery available • ${"%.2f".format(Locale.US, meters / 1000.0)} km by road"
                placeOrderButton.isEnabled = checkoutValid
            }
            .addOnFailureListener { error ->
                if (version != quoteVersion || isFinishing) return@addOnFailureListener
                deliveryQuoteReady = false
                placeOrderButton.isEnabled = false
                statusText.text = "Delivery unavailable: ${error.localizedMessage ?: "Road distance could not be calculated"}"
                totalText.text = "Food subtotal: ₹${money(verifiedSubtotal)} | Delivery unavailable"
            }
    }

    private fun money(value: Double): String {
        return String.format(Locale.US, "%.2f", value)
    }


    private fun submitOrder() {

        if (!checkoutValid || !deliveryQuoteReady || submittingOrder || orderCompleted) {
            return
        }

        val address = addressInput.text.toString().trim()

        if (address.length < 20 || address.length > 500) {
            addressInput.error =
                "Enter a complete delivery address (20–500 characters)"
            return
        }

        val restaurantId = CartStorage.getRestaurantId(this)
        val savedItems = CartStorage.load(this)

        if (restaurantId.isNullOrBlank() || savedItems.isEmpty()) {
            showError("Your cart is empty")
            return
        }

        val items = savedItems.map { item ->
            mapOf(
                "itemId" to item.id,
                "quantity" to item.quantity
            )
        }

        // The map pin chosen on Home is the delivery destination, not a new GPS fix.
        val latitude = selectedLatitude
        val longitude = selectedLongitude
        if (latitude == null || longitude == null ||
            !latitude.isFinite() || !longitude.isFinite() ||
            latitude !in -90.0..90.0 || longitude !in -180.0..180.0 ||
            selectedNickname.isBlank() || selectedArea.isBlank()) {
            Toast.makeText(this, "Select a valid delivery location on Home.", Toast.LENGTH_LONG).show()
            return
        }
        val latestPrefs = getSharedPreferences("revon_delivery_location", MODE_PRIVATE)
        if (latestPrefs.getString("latitude", null)?.toDoubleOrNull() != latitude ||
            latestPrefs.getString("longitude", null)?.toDoubleOrNull() != longitude ||
            latestPrefs.getString("nickname", null) != selectedNickname) {
            Toast.makeText(this, "Location changed. Please review checkout again.", Toast.LENGTH_LONG).show()
            refreshSelectedLocation()
            return
        }

        val requestData = hashMapOf<String, Any>(
            "restaurantId" to restaurantId,
            "deliveryAddress" to address,
            "deliveryLocation" to mapOf(
                "latitude" to latitude,
                "longitude" to longitude,
                "nickname" to selectedNickname,
                "area" to selectedArea
            ),
            "submissionId" to submissionId,
            "items" to items
        )

        submittingOrder = true
        placeOrderButton.isEnabled = false
        statusText.text = "Placing your order securely..."

        functions
            .getHttpsCallable("placeOrder")
            .call(requestData)
            .addOnSuccessListener { result ->

                submittingOrder = false

                val response = result.data as? Map<*, *>
                val orderId = response?.get("orderId") as? String
                val total = response?.get("total") as? Number

                if (orderId.isNullOrBlank()) {
                    statusText.text = "Invalid server response"
                    placeOrderButton.isEnabled = checkoutValid && deliveryQuoteReady
                    return@addOnSuccessListener
                }

                orderCompleted = true
                placeOrderButton.isEnabled = false
                addressInput.isEnabled = false

                // Clear the saved cart only after server confirmation.
                CartStorage.clear(this)
                setResult(RESULT_OK)

                val totalMessage = if (total != null) {
                    "₹${money(total.toDouble())}"
                } else {
                    "Confirmed"
                }

                statusText.text =
                    "Order placed successfully!\n" +
                            "Order ID: $orderId\n" +
                            "Total: $totalMessage\n" +
                            "Payment: Cash on Delivery"

                Toast.makeText(
                    this,
                    "REVON order placed successfully!",
                    Toast.LENGTH_LONG
                ).show()
            }
            .addOnFailureListener { error ->

                submittingOrder = false
                placeOrderButton.isEnabled = checkoutValid && deliveryQuoteReady

                val message =
                    if (error is FirebaseFunctionsException) {
                        "${error.code}: ${error.message}"
                    } else {
                        error.localizedMessage ?: "Unknown error"
                    }

                statusText.text =
                    "Order could not be confirmed: $message"

                Toast.makeText(
                    this,
                    "Order not confirmed. You may retry.",
                    Toast.LENGTH_LONG
                ).show()
            }
    }

}
