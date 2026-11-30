package com.revon.revoncustomer

import android.Manifest
import android.content.Intent
import android.app.AlertDialog
import android.text.InputType
import android.widget.EditText
import android.content.pm.PackageManager
import android.graphics.Color
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebChromeClient
import org.json.JSONObject
import org.json.JSONArray
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import java.util.Locale
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MetadataChanges

class HomeActivity : AppCompatActivity() {

    private lateinit var restaurantContainer: LinearLayout
    private lateinit var restaurantStatus: TextView
    private lateinit var locationText: TextView
    private lateinit var locationManager: LocationManager

    private val db = FirebaseFirestore.getInstance()
    private val maximumDistanceKm = 5.0
    private val handler = Handler(Looper.getMainLooper())
    private var locationListener: LocationListener? = null
    private var locationTimeout: Runnable? = null
    private var detectingLocation = false
    private var selectionVersion = 0
    private var locationConfirmedThisVisit = false

    private var restaurantRequestVersion = 0
    private var restaurantListener: ListenerRegistration? = null

    private var isHomeResumed = false

    private val locationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { permissions ->
            if (permissions.values.any { it }) {
                detectCurrentLocation()
            } else {
                restoreLocationLabel()
                Toast.makeText(this, "Location permission denied. You can retry later.", Toast.LENGTH_LONG).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_home)

        findViewById<TextView>(R.id.ordersNavButton).setOnClickListener {
            startActivity(Intent(this, OrderHistoryActivity::class.java))
        }

        findViewById<TextView>(R.id.profileNavButton).setOnClickListener {
            startActivity(Intent(this, ProfileActivity::class.java))
        }

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.homeRoot)) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        restaurantContainer = findViewById(R.id.restaurantContainer)
        restaurantStatus = findViewById(R.id.restaurantStatus)
        locationText = findViewById(R.id.locationText)
        locationManager = getSystemService(LOCATION_SERVICE) as LocationManager

        // Display previously selected location, if one was detected earlier.
        val prefs = getSharedPreferences("revon_delivery_location", MODE_PRIVATE)
        val savedArea = prefs.getString("area", null)
        if (!savedArea.isNullOrBlank()) {
            locationText.text = "📍 Delivering to: $savedArea\nTap to update location"
        } else {
            locationText.text = "📍 Select delivery location (tap to detect)"
        }
        locationText.setOnClickListener { showLocationOptions() }

        // Require confirmation each time Home is freshly opened.
        showStartupLocationConfirmation()
    }

    private fun showStartupLocationConfirmation() {
        val prefs = getSharedPreferences("revon_delivery_location", MODE_PRIVATE)
        val latitude = prefs.getString("latitude", null)?.toDoubleOrNull()
        val longitude = prefs.getString("longitude", null)?.toDoubleOrNull()
        val area = prefs.getString("area", null)
        val nickname = prefs.getString("nickname", null)
        locationConfirmedThisVisit = false
        showStatus("Confirm your delivery location to see restaurants")
        if (latitude == null || longitude == null || area.isNullOrBlank()) {
            AlertDialog.Builder(this)
                .setTitle("Where should we deliver?")
                .setMessage("Choose your delivery location to see restaurants near you.")
                .setPositiveButton("Select location") { _, _ -> showLocationOptions() }
                .setCancelable(false)
                .show()
        } else {
            AlertDialog.Builder(this)
                .setTitle("Confirm delivery location")
                .setMessage("Saved place: ${nickname ?: "Unnamed location"}\n$area\n\nPlease verify the correct house/location before ordering.")
                .setPositiveButton("Deliver here") { _, _ ->
                    locationConfirmedThisVisit = true
                    restoreLocationLabel()
                    loadRestaurants()
                }
                .setNegativeButton("Change location") { _, _ -> showLocationOptions() }
                .setNeutralButton("Saved places") { _, _ -> showSavedPlaces() }
                .setCancelable(false)
                .show()
        }
    }

    private fun showLocationOptions() {
        AlertDialog.Builder(this)
            .setTitle("Choose delivery location")
            .setItems(arrayOf("Saved places", "Use my current GPS location", "Choose on map (drag pin)", "Search area or address", "Enter coordinates (testing)")) { _, which ->
                when (which) {
                    0 -> showSavedPlaces()
                    1 -> requestLocationPermission()
                    2 -> showMapPicker()
                    3 -> showAddressSearchDialog()
                    4 -> showCoordinatesDialog()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }


    private fun showMapPicker() {
        val prefs = getSharedPreferences("revon_delivery_location", MODE_PRIVATE)
        val startLat = prefs.getString("latitude", null)?.toDoubleOrNull() ?: 12.826853
        val startLng = prefs.getString("longitude", null)?.toDoubleOrNull() ?: 80.231512

        val mapView = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            setBackgroundColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 430.dp()
            )
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(12.dp(), 0, 12.dp(), 0)
        }
        val status = TextView(this).apply {
            text = "Loading interactive map..."
            textSize = 14f
            setPadding(4.dp(), 8.dp(), 4.dp(), 8.dp())
        }
        content.addView(status)
        content.addView(mapView)
        var mapReady = false
        val html = """
            <!doctype html><html><head>
            <meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1">
            <link rel="stylesheet" href="https://cdn.jsdelivr.net/npm/leaflet@1.9.4/dist/leaflet.css">
            <style>
              html,body{margin:0;padding:0;width:100%;height:100%;overflow:hidden}
              #map{position:fixed;inset:0;width:100vw;height:100vh;background:#e7e7e7}
              #tip{position:fixed;z-index:1000;left:8px;right:8px;top:8px;
              background:white;padding:9px;text-align:center;border-radius:7px;
              font:13px sans-serif;box-shadow:0 1px 5px #888}
            </style></head><body>
            <div id="map"></div><div id="tip">Drag the pin or move the map</div>
            <script src="https://cdn.jsdelivr.net/npm/leaflet@1.9.4/dist/leaflet.js"></script>
            <script>
            var map=null,pin=null;
            function init(){
              if(typeof L==='undefined'){
                document.getElementById('tip').textContent='Map library unavailable. Try again or use manual coordinates.';
                return;
              }
              map=L.map('map').setView([$startLat,$startLng],15);
              L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png',
                {maxZoom:19,attribution:'&copy; OpenStreetMap'}).addTo(map);
              pin=L.marker([$startLat,$startLng],{draggable:true}).addTo(map);
              pin.on('dragend',function(){map.panTo(pin.getLatLng());});
              map.on('moveend',function(){pin.setLatLng(map.getCenter());});
              setTimeout(function(){map.invalidateSize(true);},300);
            }
            function selectedPoint(){
              if(!pin)return null;
              var p=pin.getLatLng();return JSON.stringify({lat:p.lat,lng:p.lng});
            }
            window.addEventListener('load',init);
            </script></body></html>
        """.trimIndent()
        mapView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                handler.postDelayed({
                    mapView.evaluateJavascript("typeof pin !== 'undefined' && pin !== null") { result ->
                        mapReady = result == "true"
                        status.text = if (mapReady) "Move the map or drag the pin to select the delivery point" else
                            "Map could not load. Please try again or choose manual coordinates."
                    }
                }, 2000L)
            }
        }
        mapView.loadDataWithBaseURL("https://cdn.jsdelivr.net/", html, "text/html", "UTF-8", null)
        val dialog = AlertDialog.Builder(this)
            .setTitle("Choose delivery point")
            .setView(content)
            .setPositiveButton("Use this pin", null)
            .setNegativeButton("Cancel", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (!mapReady) {
                    Toast.makeText(this, "Map not ready. Use manual coordinates if it cannot load.", Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                mapView.evaluateJavascript("selectedPoint()") { result ->
                    try {
                        val decoded = org.json.JSONTokener(result).nextValue() as? String
                        val point = JSONObject(decoded ?: "")
                        val lat = point.getDouble("lat")
                        val lng = point.getDouble("lng")
                        if (lat !in -90.0..90.0 || lng !in -180.0..180.0) error("Invalid point")
                        dialog.dismiss()
                        saveSelectedLocation(lat, lng,
                            String.format(Locale.US, "Map pin: %.6f, %.6f", lat, lng))
                    } catch (_: Exception) {
                        Toast.makeText(this, "Could not read map pin. Please retry.", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
        dialog.setOnDismissListener { mapView.destroy() }
        dialog.show()
    }

    private fun showAddressSearchDialog() {
        val input = EditText(this).apply {
            hint = "Area, street, city or PIN code"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            setSingleLine(false)
            setPadding(24.dp(), 12.dp(), 24.dp(), 12.dp())
        }
        AlertDialog.Builder(this)
            .setTitle("Search delivery location")
            .setMessage("Enter an area or complete address. Confirm the result before using it.")
            .setView(input)
            .setPositiveButton("Search") { _, _ ->
                val query = input.text.toString().trim()
                if (query.isBlank()) {
                    Toast.makeText(this, "Please enter an area or address", Toast.LENGTH_SHORT).show()
                } else {
                    searchAddress(query)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun searchAddress(query: String) {
        val version = ++selectionVersion
        locationText.text = "📍 Searching for $query..."
        Thread {
            val address = try {
                @Suppress("DEPRECATION")
                Geocoder(this, Locale.getDefault()).getFromLocationName(query, 1)?.firstOrNull()
            } catch (error: Exception) {
                Log.w("RevonLocation", "Address search failed", error)
                null
            }
            runOnUiThread {
                if (isFinishing || isDestroyed || version != selectionVersion) return@runOnUiThread
                if (address == null) {
                    restoreLocationLabel()
                    AlertDialog.Builder(this)
                        .setTitle("Location not found")
                        .setMessage("Try a more specific address with city and PIN code, or enter coordinates for testing. Address search also requires an available geocoding service.")
                        .setPositiveButton("OK", null).show()
                } else {
                    val display = address.getAddressLine(0) ?: query
                    AlertDialog.Builder(this)
                        .setTitle("Confirm delivery location")
                        .setMessage("$display\n\nLatitude: ${address.latitude}\nLongitude: ${address.longitude}\n\nIs this the intended delivery area?")
                        .setPositiveButton("Use this location") { _, _ ->
                            saveSelectedLocation(address.latitude, address.longitude, display)
                        }
                        .setNegativeButton("Try again") { _, _ ->
                            restoreLocationLabel()
                            showAddressSearchDialog()
                        }
                        .setOnCancelListener { restoreLocationLabel() }
                        .show()
                }
            }
        }.start()
    }

    private fun showCoordinatesDialog() {
        val holder = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20.dp(), 8.dp(), 20.dp(), 8.dp())
        }
        val latitudeInput = EditText(this).apply {
            hint = "Latitude (e.g. 12.826853)"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
        }
        val longitudeInput = EditText(this).apply {
            hint = "Longitude (e.g. 80.231512)"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
        }
        holder.addView(latitudeInput)
        holder.addView(longitudeInput)
        val dialog = AlertDialog.Builder(this)
            .setTitle("Enter delivery coordinates")
            .setMessage("For testing or when you know the exact map pin. These are NOT the written house address.")
            .setView(holder)
            .setPositiveButton("Use location", null)
            .setNegativeButton("Cancel", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val lat = latitudeInput.text.toString().trim().toDoubleOrNull()
                val lon = longitudeInput.text.toString().trim().toDoubleOrNull()
                if (lat == null || lon == null || lat !in -90.0..90.0 || lon !in -180.0..180.0) {
                    Toast.makeText(this, "Enter valid latitude and longitude", Toast.LENGTH_LONG).show()
                } else {
                    dialog.dismiss()
                    saveSelectedLocation(lat, lon, String.format(Locale.US, "%.6f, %.6f", lat, lon))
                }
            }
        }
        dialog.show()
    }

    private fun savedPlaces(): JSONArray {
        val raw = getSharedPreferences("revon_delivery_location", MODE_PRIVATE)
            .getString("saved_places", "[]") ?: "[]"
        return try { JSONArray(raw) } catch (_: Exception) { JSONArray() }
    }

    private fun showSavedPlaces() {
        val places = savedPlaces()
        if (places.length() == 0) {
            AlertDialog.Builder(this)
                .setTitle("No saved delivery locations")
                .setMessage("Add your first location using GPS, map or address search.")
                .setPositiveButton("Add location") { _, _ -> showLocationOptions() }
                .setNegativeButton("Cancel", null).show()
            return
        }
        val labels = (0 until places.length()).map { i ->
            val place = places.getJSONObject(i)
            "${place.optString("nickname", "Place")}\n${place.optString("area", "")}"
        }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Choose the correct delivery place")
            .setItems(labels) { _, index ->
                val place = places.getJSONObject(index)
                AlertDialog.Builder(this)
                    .setTitle("Deliver to ${place.optString("nickname")}?")
                    .setMessage("${place.optString("area")}\n\nPlease verify the selected house/location.")
                    .setPositiveButton("Deliver here") { _, _ ->
                        applyLocation(
                            place.getDouble("latitude"), place.getDouble("longitude"),
                            place.getString("area"), place.getString("nickname")
                        )
                    }
                    .setNeutralButton("Delete saved place") { _, _ ->
                        AlertDialog.Builder(this).setTitle("Delete ${place.optString("nickname")}?")
                            .setMessage("This removes the saved shortcut, not previous orders.")
                            .setPositiveButton("Delete") { _, _ ->
                                val updated = JSONArray()
                                for (i in 0 until places.length()) {
                                    if (i != index) updated.put(places.getJSONObject(i))
                                }
                                getSharedPreferences("revon_delivery_location", MODE_PRIVATE)
                                    .edit().putString("saved_places", updated.toString()).apply()
                                showSavedPlaces()
                            }.setNegativeButton("Cancel", null).show()
                    }
                    .setNegativeButton("Back") { _, _ -> showSavedPlaces() }
                    .show()
            }
            .setPositiveButton("Add another location") { _, _ -> showLocationOptions() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun saveSelectedLocation(latitude: Double, longitude: Double, area: String) {
        val input = EditText(this).apply {
            hint = "e.g. Home, Parents' House, Office"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            setSingleLine(true)
            setPadding(24, 18, 24, 18)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Name this delivery location")
            .setMessage("Selected point:\n$area\n\nGive this place a unique nickname so you can distinguish nearby houses. The full house address is still required at checkout.")
            .setView(input)
            .setPositiveButton("Save and use", null)
            .setNegativeButton("Cancel", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val nickname = input.text.toString().trim()
                if (nickname.length !in 2..40) {
                    input.error = "Enter a nickname (2–40 characters)"
                    return@setOnClickListener
                }
                val places = savedPlaces()
                if ((0 until places.length()).any {
                        places.getJSONObject(it).optString("nickname").equals(nickname, ignoreCase = true)
                    }) {
                    input.error = "Nickname already used. Choose a unique name."
                    return@setOnClickListener
                }
                places.put(JSONObject().apply {
                    put("nickname", nickname)
                    put("area", area)
                    put("latitude", latitude)
                    put("longitude", longitude)
                })
                getSharedPreferences("revon_delivery_location", MODE_PRIVATE)
                    .edit().putString("saved_places", places.toString()).apply()
                dialog.dismiss()
                applyLocation(latitude, longitude, area, nickname)
            }
        }
        dialog.show()
    }

    private fun applyLocation(latitude: Double, longitude: Double, area: String, nickname: String) {
        ++selectionVersion
        stopLocationDetection()
        getSharedPreferences("revon_delivery_location", MODE_PRIVATE).edit()
            .putString("latitude", latitude.toString())
            .putString("longitude", longitude.toString())
            .putString("area", area)
            .putString("nickname", nickname)
            .apply()
        locationConfirmedThisVisit = true
        restoreLocationLabel()
        loadRestaurants()
    }

    private fun restoreLocationLabel() {
        val prefs = getSharedPreferences("revon_delivery_location", MODE_PRIVATE)
        val area = prefs.getString("area", null)
        val nickname = prefs.getString("nickname", null)
        locationText.text = if (area.isNullOrBlank()) {
            "📍 Select delivery location (tap to choose)"
        } else {
            "📍 Delivering to: ${nickname ?: "Selected location"}\n$area\nTap to change location"
        }
    }

    private fun requestLocationPermission() {
        if (detectingLocation) return
        val fine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
        val coarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION)
        if (fine == PackageManager.PERMISSION_GRANTED || coarse == PackageManager.PERMISSION_GRANTED) {
            detectCurrentLocation()
        } else {
            locationPermissionLauncher.launch(arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            ))
        }
    }

    private fun detectCurrentLocation() {
        val fine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
        val coarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION)
        if (fine != PackageManager.PERMISSION_GRANTED && coarse != PackageManager.PERMISSION_GRANTED) return
        if (detectingLocation) return

        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .filter { provider ->
                try { locationManager.isProviderEnabled(provider) } catch (_: Exception) { false }
            }
        if (providers.isEmpty()) {
            restoreLocationLabel()
            Toast.makeText(this, "Please enable Location in phone settings", Toast.LENGTH_LONG).show()
            return
        }

        ++selectionVersion
        detectingLocation = true
        locationText.text = "📍 Detecting your location..."

        // A fresh recent cached fix is faster than waiting for a new GPS fix.
        try {
            val cached = providers.mapNotNull { locationManager.getLastKnownLocation(it) }
                .filter { System.currentTimeMillis() - it.time in 0..120_000L }
                .minByOrNull { it.accuracy }
            if (cached != null) {
                onLocationDetected(cached)
                return
            }
        } catch (error: SecurityException) {
            stopLocationDetection()
            restoreLocationLabel()
            return
        }

        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                onLocationDetected(location)
            }
            override fun onProviderDisabled(provider: String) = Unit
            override fun onProviderEnabled(provider: String) = Unit
            @Deprecated("Deprecated in Android")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
        }
        locationListener = listener
        try {
            providers.forEach { provider ->
                locationManager.requestLocationUpdates(provider, 1000L, 0f, listener, Looper.getMainLooper())
            }
        } catch (error: Exception) {
            Log.e("RevonLocation", "Unable to request location", error)
            stopLocationDetection()
            restoreLocationLabel()
            return
        }
        val timeout = Runnable {
            if (detectingLocation) {
                stopLocationDetection()
                restoreLocationLabel()
                Toast.makeText(this, "Try again outdoors or with Wi-Fi enabled", Toast.LENGTH_LONG).show()
            }
        }
        locationTimeout = timeout
        handler.postDelayed(timeout, 30_000L)
    }

    private fun onLocationDetected(location: Location) {
        if (!detectingLocation) return
        stopLocationDetection()
        val latitude = location.latitude
        val longitude = location.longitude
        val version = selectionVersion
        locationText.text = "📍 Location found. Getting area name..."

        Thread {
            val area = try {
                @Suppress("DEPRECATION")
                val address = Geocoder(this, Locale.getDefault())
                    .getFromLocation(latitude, longitude, 1)?.firstOrNull()
                listOfNotNull(address?.subLocality, address?.locality, address?.adminArea)
                    .filter { it.isNotBlank() }.distinct().joinToString(", ")
                    .ifBlank { String.format(Locale.US, "%.6f, %.6f", latitude, longitude) }
            } catch (error: Exception) {
                Log.w("RevonLocation", "Reverse geocoding unavailable", error)
                String.format(Locale.US, "%.6f, %.6f", latitude, longitude)
            }
            runOnUiThread {
                if (isFinishing || isDestroyed || version != selectionVersion) return@runOnUiThread
                saveSelectedLocation(latitude, longitude, area)
                Toast.makeText(this, "Location detected. Verify your delivery area.", Toast.LENGTH_LONG).show()
            }
        }.start()
    }

    private fun stopLocationDetection() {
        detectingLocation = false
        locationListener?.let { locationManager.removeUpdates(it) }
        locationListener = null
        locationTimeout?.let { handler.removeCallbacks(it) }
        locationTimeout = null
    }

    override fun onResume() {
        super.onResume()

        isHomeResumed = true

        if (
            ::restaurantContainer.isInitialized &&
            locationConfirmedThisVisit &&
            !isFinishing &&
            !isDestroyed
        ) {
            loadRestaurants()
        }
    }

    override fun onPause() {

        isHomeResumed = false

        stopRestaurantListener()

        super.onPause()
    }

    override fun onDestroy() {

        stopRestaurantListener()

        stopLocationDetection()

        super.onDestroy()
    }

    private fun stopRestaurantListener() {

        ++restaurantRequestVersion

        restaurantListener?.remove()

        restaurantListener = null
    }


    private fun loadRestaurants() {

        stopRestaurantListener()

        val requestVersion = restaurantRequestVersion

        if (
            isFinishing ||
            isDestroyed ||
            !isHomeResumed
        ) {
            return
        }

        if (!locationConfirmedThisVisit) {
            showStatus(
                "Confirm your delivery location to see restaurants"
            )
            return
        }

        val prefs = getSharedPreferences(
            "revon_delivery_location",
            MODE_PRIVATE
        )

        val latitude = prefs.getString(
            "latitude", null
        )?.toDoubleOrNull()

        val longitude = prefs.getString(
            "longitude", null
        )?.toDoubleOrNull()

        if (
            latitude == null ||
            longitude == null ||
            latitude !in -90.0..90.0 ||
            longitude !in -180.0..180.0
        ) {
            showStatus(
                "📍 Select your delivery location above to find nearby restaurants"
            )
            return
        }

        showStatus("Finding nearby restaurants...")

        restaurantListener = db.collection("restaurants")
            .whereEqualTo("isApproved", true)
            .addSnapshotListener(
                MetadataChanges.INCLUDE
            ) { documents, error ->

                if (
                    isFinishing ||
                    isDestroyed ||
                    !isHomeResumed ||
                    requestVersion != restaurantRequestVersion ||
                    !locationConfirmedThisVisit
                ) {
                    return@addSnapshotListener
                }

                if (error != null) {

                    Log.e(
                        "RevonRestaurants",
                        "Restaurant listener failed",
                        error
                    )

                    showStatus(
                        "Unable to load restaurants: " +
                                (error.localizedMessage ?: "Unknown error")
                    )

                    return@addSnapshotListener
                }

                if (documents == null) {

                    showStatus(
                        "Unable to verify restaurant availability."
                    )

                    return@addSnapshotListener
                }

                // Do not treat cached availability as live status.
                if (documents.metadata.isFromCache) {

                    showStatus(
                        "Connecting to server to verify restaurant availability..."
                    )

                    return@addSnapshotListener
                }

                restaurantContainer.removeAllViews()

                var shown = 0
                var missingCoordinates = 0

                for (document in documents) {

                    val restaurantLat =
                        document.getDouble("latitude")

                    val restaurantLng =
                        document.getDouble("longitude")

                    if (
                        restaurantLat == null ||
                        restaurantLng == null ||
                        restaurantLat !in -90.0..90.0 ||
                        restaurantLng !in -180.0..180.0
                    ) {
                        missingCoordinates++
                        continue
                    }

                    val distance = straightLineDistanceKm(
                        latitude,
                        longitude,
                        restaurantLat,
                        restaurantLng
                    )

                    // Preliminary straight-line distance filtering.
                    // Actual road eligibility is checked at checkout.
                    if (distance > maximumDistanceKm) {
                        continue
                    }

                    shown++

                    val name =
                        document.getString("name")
                            ?: "Restaurant"

                    val cuisine =
                        document.getString("cuisine")
                            ?: ""

                    val rating =
                        document.getDouble("rating")
                            ?: 0.0

                    val deliveryTime =
                        document.getLong("deliveryTimeMinutes")
                            ?: 0L

                    val isOpen =
                        document.getBoolean("isOpen") == true

                    val card = LinearLayout(this).apply {

                        orientation = LinearLayout.VERTICAL

                        setPadding(
                            20.dp(),
                            18.dp(),
                            20.dp(),
                            18.dp()
                        )

                        setBackgroundColor(
                            Color.rgb(247, 247, 247)
                        )
                    }

                    card.setOnClickListener {

                        if (!isOpen) {

                            Toast.makeText(
                                this@HomeActivity,
                                "$name is currently closed.",
                                Toast.LENGTH_SHORT
                            ).show()

                            return@setOnClickListener
                        }

                        val intent = Intent(
                            this@HomeActivity,
                            RestaurantMenuActivity::class.java
                        )

                        intent.putExtra(
                            "restaurantId",
                            document.id
                        )

                        intent.putExtra(
                            "restaurantName",
                            name
                        )

                        startActivity(intent)
                    }

                    val nameView = TextView(this).apply {

                        text = name
                        textSize = 19f

                        setTextColor(Color.BLACK)

                        setTypeface(
                            null,
                            android.graphics.Typeface.BOLD
                        )
                    }

                    val cuisineView = TextView(this).apply {

                        text = cuisine
                        textSize = 14f

                        setTextColor(Color.DKGRAY)
                    }

                    val detailsView = TextView(this).apply {

                        text =
                            "⭐ $rating  •  $deliveryTime min  •  " +
                                    if (isOpen) "OPEN" else "CLOSED"

                        textSize = 14f

                        setTextColor(
                            Color.parseColor(
                                if (isOpen) "#2E7D32"
                                else "#D32F2F"
                            )
                        )

                        setTypeface(
                            null,
                            android.graphics.Typeface.BOLD
                        )
                    }

                    val distanceView = TextView(this).apply {

                        text = String.format(
                            Locale.US,
                            "Approx. %.1f km straight-line distance • Road eligibility checked at checkout later",
                            distance
                        )

                        textSize = 12f

                        setTextColor(Color.DKGRAY)
                    }

                    card.addView(nameView)
                    card.addView(cuisineView)
                    card.addView(detailsView)
                    card.addView(distanceView)

                    val params = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        bottomMargin = 12.dp()
                    }

                    restaurantContainer.addView(
                        card,
                        params
                    )
                }

                if (shown == 0) {

                    showStatus(
                        if (missingCoordinates > 0) {
                            "No nearby restaurants with configured locations. Try another delivery location."
                        } else {
                            "No restaurants found within the initial 5 km search radius. Tap the location above to change it."
                        }
                    )

                } else {

                    restaurantStatus.visibility = View.GONE
                }
            }
    }


    private fun straightLineDistanceKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2.0) + cos(Math.toRadians(lat1)) *
                cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2.0)
        return 6371.0 * 2.0 * asin(min(1.0, sqrt(a)))
    }

    private fun showStatus(message: String) {
        restaurantContainer.removeAllViews()
        restaurantStatus.text = message
        restaurantStatus.visibility = View.VISIBLE
        (restaurantStatus.parent as? android.view.ViewGroup)?.removeView(restaurantStatus)
        restaurantContainer.addView(restaurantStatus)
    }

    private fun Int.dp(): Int = (this * resources.displayMetrics.density).toInt()
}
