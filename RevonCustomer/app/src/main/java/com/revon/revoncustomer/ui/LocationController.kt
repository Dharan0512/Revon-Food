package com.revon.revoncustomer.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.Log
import android.view.MotionEvent
import android.view.ViewGroup
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.ImageView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputLayout
import com.revon.revoncustomer.R
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

data class DeliveryPlace(val nickname: String, val area: String, val latitude: Double, val longitude: Double)

/** The selected place and saved places, in the preference file the app has always used. */
object DeliveryLocation {
    const val PREFS = "revon_delivery_location"
    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun selected(context: Context): DeliveryPlace? {
        val p = prefs(context)
        val lat = p.getString("latitude", null)?.toDoubleOrNull()?.takeIf { it in -90.0..90.0 } ?: return null
        val lng = p.getString("longitude", null)?.toDoubleOrNull()?.takeIf { it in -180.0..180.0 } ?: return null
        val area = p.getString("area", null)?.takeIf { it.isNotBlank() } ?: return null
        return DeliveryPlace(p.getString("nickname", null).orEmpty(), area, lat, lng)
    }

    fun select(context: Context, place: DeliveryPlace) = prefs(context).edit()
        .putString("latitude", place.latitude.toString()).putString("longitude", place.longitude.toString())
        .putString("area", place.area).putString("nickname", place.nickname).apply()

    fun saved(context: Context): List<DeliveryPlace> = try {
        val array = JSONArray(prefs(context).getString("saved_places", "[]"))
        (0 until array.length()).map { i ->
            array.getJSONObject(i).let {
                DeliveryPlace(it.optString("nickname", "Place"), it.optString("area"), it.getDouble("latitude"), it.getDouble("longitude"))
            }
        }
    } catch (_: Exception) {
        emptyList()
    }

    fun save(context: Context, places: List<DeliveryPlace>) {
        val array = JSONArray()
        places.forEach {
            array.put(JSONObject().put("nickname", it.nickname).put("area", it.area)
                .put("latitude", it.latitude).put("longitude", it.longitude))
        }
        prefs(context).edit().putString("saved_places", array.toString()).apply()
    }
}

/**
 * Choosing where to deliver. The steps and checks are the ones HomeActivity had: confirm on
 * every fresh start, name each place, GPS / map pin / address search / coordinates.
 * Create it before the activity starts, because it registers a permission request.
 */
class LocationController(private val activity: AppCompatActivity, private val onApplied: (DeliveryPlace) -> Unit) {

    private val locationManager by lazy { activity.getSystemService(Context.LOCATION_SERVICE) as LocationManager }
    private val handler = Handler(Looper.getMainLooper())
    private var listener: LocationListener? = null
    private var timeout: Runnable? = null
    private var detecting = false
    private var version = 0
    private var progress: RevonSheet? = null

    private val permission = activity.registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted ->
        if (granted.values.any { it }) detect()
        else toast("Location permission denied. You can search or use the map instead.")
    }

    private val alive: Boolean get() = !activity.isFinishing && !activity.isDestroyed
    private fun toast(message: String) = Toast.makeText(activity, message, Toast.LENGTH_LONG).show()

    /** Shown each time Home is freshly opened. Calls [onConfirmed] or lets the customer choose. */
    fun confirmOnStart(onConfirmed: (DeliveryPlace) -> Unit) {
        val place = DeliveryLocation.selected(activity)
        if (place == null) {
            RevonSheet(activity, "Where should we deliver?", "Choose your delivery location to see restaurants near you.", false)
                .add(artwork())
                .button("Choose location") { showOptions(); true }.show()
            return
        }
        RevonSheet(activity, "Deliver here?", "Check that this is the right place before you order.", false)
            .add(placeCard(place), 16)
            .button("Yes, deliver here") { onConfirmed(place); true }
            .button("Saved places", "outline") { showSaved(); true }
            .button("Change location", "text") { showOptions(); true }
            .show()
    }

    private fun artwork() = ImageView(activity).apply {
        setImageResource(R.drawable.art_pin)
        adjustViewBounds = true
        maxHeight = activity.dp(120)
    }

    private fun placeCard(place: DeliveryPlace) = sheetRow(
        activity, R.drawable.ic_pin, place.nickname.ifBlank { "Unnamed location" }, place.area,
        android.widget.Space(activity)
    ) {}.apply {
        isClickable = false
        isFocusable = false
        setBackgroundResource(R.drawable.bg_soft)
        val pad = activity.dp(14)
        setPadding(pad, pad, pad, pad)
    }

    fun showOptions() {
        if (!alive) return
        RevonSheet(activity, "Delivery location")
            .row(R.drawable.ic_gps, "Use my current location", "Using GPS") { requestGps() }
            .row(R.drawable.ic_search, "Search area or address") { showSearch() }
            .row(R.drawable.ic_map, "Choose on map", "Drag the pin to the exact spot") { showMap() }
            .row(R.drawable.ic_heart, "Saved places") { showSaved() }
            .row(R.drawable.ic_pin, "Enter coordinates", "For testing") { showCoordinates() }
            .show()
    }

    // ------------------------------------------------------------- saved places

    fun showSaved() {
        if (!alive) return
        val places = DeliveryLocation.saved(activity)
        if (places.isEmpty()) {
            RevonSheet(activity, "No saved places yet", "Add your first place using GPS, the map or address search.")
                .button("Add a place") { showOptions(); true }.show()
            return
        }
        val sheet = RevonSheet(activity, "Saved places", "Choose the correct delivery place.")
        places.forEach { place ->
            val delete = ImageView(activity).apply {
                setImageResource(R.drawable.ic_trash)
                contentDescription = "Delete ${place.nickname}"
                val pad = activity.dp(13)
                setPadding(pad, pad, pad, pad)
                setBackgroundResource(R.drawable.bg_row_ripple)
                minimumWidth = activity.dp(48)
                setOnClickListener {
                    sheet.dialog.dismiss()
                    confirmDelete(place)
                }
            }
            sheet.row(R.drawable.ic_pin, place.nickname, place.area, delete) { confirmSaved(place) }
        }
        sheet.button("Add another place", "outline") { showOptions(); true }.show()
    }

    private fun confirmSaved(place: DeliveryPlace) {
        RevonSheet(activity, "Deliver to ${place.nickname}?", "Check that this is the right house or location.")
            .add(placeCard(place), 16)
            .button("Deliver here") { apply(place); true }
            .button("Back", "text") { showSaved(); true }.show()
    }

    private fun confirmDelete(place: DeliveryPlace) {
        MaterialAlertDialogBuilder(activity)
            .setTitle("Delete ${place.nickname}?")
            .setMessage("This removes the saved shortcut, not your previous orders.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete") { _, _ ->
                DeliveryLocation.save(activity, DeliveryLocation.saved(activity) - place)
                showSaved()
            }.show()
    }

    /** Naming is required, so nearby houses cannot be mixed up. */
    private fun nameAndApply(latitude: Double, longitude: Double, area: String) {
        if (!alive) return
        val field = field("Home, Parents' house, Office…", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS)
        RevonSheet(activity, "Name this place", "$area\n\nGive it a name you will recognise. The full house address is asked at checkout.")
            .add(field, 12)
            .button("Save and deliver here") {
                val name = field.editText!!.text.toString().trim()
                field.error = when {
                    name.length !in 2..40 -> "Enter 2–40 characters"
                    DeliveryLocation.saved(activity).any { it.nickname.equals(name, true) } -> "You already use this name"
                    else -> null
                }
                if (field.error == null) {
                    val place = DeliveryPlace(name, area, latitude, longitude)
                    DeliveryLocation.save(activity, DeliveryLocation.saved(activity) + place)
                    apply(place)
                }
                field.error == null
            }.show()
    }

    private fun apply(place: DeliveryPlace) {
        ++version
        stopDetection()
        DeliveryLocation.select(activity, place)
        onApplied(place)
    }

    // -------------------------------------------------------------------- search

    private fun showSearch() {
        val field = field("Area, street, city or PIN code", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS)
        RevonSheet(activity, "Search address", "Enter an area or a complete address. You can confirm the result before using it.")
            .add(field, 12)
            .button("Search") {
                val query = field.editText!!.text.toString().trim()
                field.error = if (query.isBlank()) "Enter an area or address" else null
                if (query.isNotBlank()) search(query)
                query.isNotBlank()
            }.show()
    }

    private fun search(query: String) {
        val mine = ++version
        showProgress("Searching for $query…")
        Thread {
            val address = try {
                @Suppress("DEPRECATION")
                Geocoder(activity, Locale.getDefault()).getFromLocationName(query, 1)?.firstOrNull()
            } catch (error: Exception) {
                Log.w("RevonLocation", "Address search failed", error)
                null
            }
            activity.runOnUiThread {
                if (!alive || mine != version) return@runOnUiThread
                hideProgress()
                if (address == null) {
                    RevonSheet(activity, "Location not found", "Try a more specific address with city and PIN code, or choose the spot on the map.")
                        .button("Search again") { showSearch(); true }
                        .button("Choose on map", "outline") { showMap(); true }.show()
                } else {
                    val display = address.getAddressLine(0) ?: query
                    RevonSheet(activity, "Is this the right area?", display)
                        .button("Use this location") { nameAndApply(address.latitude, address.longitude, display); true }
                        .button("Try again", "text") { showSearch(); true }.show()
                }
            }
        }.start()
    }

    private fun showCoordinates() {
        val signed = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
        val lat = field("Latitude (e.g. 12.826853)", signed)
        val lng = field("Longitude (e.g. 80.231512)", signed)
        RevonSheet(activity, "Enter coordinates", "For testing, or when you know the exact pin. This is not the written house address.")
            .add(lat, 12).add(lng, 8)
            .button("Use location") {
                val a = lat.editText!!.text.toString().trim().toDoubleOrNull()
                val b = lng.editText!!.text.toString().trim().toDoubleOrNull()
                lat.error = if (a == null || a !in -90.0..90.0) "Enter a valid latitude" else null
                lng.error = if (b == null || b !in -180.0..180.0) "Enter a valid longitude" else null
                val ok = lat.error == null && lng.error == null
                if (ok) nameAndApply(a!!, b!!, String.format(Locale.US, "%.6f, %.6f", a, b))
                ok
            }.show()
    }

    // ----------------------------------------------------------------------- map

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    private fun showMap() {
        val start = DeliveryLocation.selected(activity)
        val startLat = start?.latitude ?: 12.826853
        val startLng = start?.longitude ?: 80.231512
        var ready = false
        val status = activity.textView("Loading map…", R.style.Text_Revon_Caption)
        val map = WebView(activity).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            setBackgroundColor(Color.WHITE)
            // The sheet must not scroll while the map is being dragged.
            setOnTouchListener { v, event ->
                if (event.action == MotionEvent.ACTION_DOWN) v.parent.requestDisallowInterceptTouchEvent(true)
                false
            }
        }
        val html = """
            <!doctype html><html><head>
            <meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1">
            <link rel="stylesheet" href="https://cdn.jsdelivr.net/npm/leaflet@1.9.4/dist/leaflet.css">
            <style>
              html,body{margin:0;padding:0;width:100%;height:100%;overflow:hidden}
              #map{position:fixed;inset:0;width:100vw;height:100vh;background:#f8f8f6}
            </style></head><body>
            <div id="map"></div>
            <script src="https://cdn.jsdelivr.net/npm/leaflet@1.9.4/dist/leaflet.js"></script>
            <script>
            var map=null,pin=null;
            function init(){
              if(typeof L==='undefined')return;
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
        map.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                handler.postDelayed({
                    map.evaluateJavascript("typeof pin !== 'undefined' && pin !== null") { result ->
                        ready = result == "true"
                        status.text = if (ready) "Move the map or drag the pin to your delivery point"
                        else "The map could not load. Try again, or search for your address."
                    }
                }, 2000L)
            }
        }
        map.loadDataWithBaseURL("https://cdn.jsdelivr.net/", html, "text/html", "UTF-8", null)
        val sheet = RevonSheet(activity, "Choose on map").add(status, 4).add(map, 12, activity.dp(400))
        sheet.button("Use this pin") {
            if (!ready) {
                toast("The map is not ready yet.")
            } else {
                map.evaluateJavascript("selectedPoint()") { result ->
                    try {
                        val point = JSONObject(org.json.JSONTokener(result).nextValue() as? String ?: "")
                        val lat = point.getDouble("lat")
                        val lng = point.getDouble("lng")
                        if (lat !in -90.0..90.0 || lng !in -180.0..180.0) error("Invalid point")
                        sheet.dialog.dismiss()
                        nameAndApply(lat, lng, String.format(Locale.US, "Map pin: %.6f, %.6f", lat, lng))
                    } catch (_: Exception) {
                        toast("Could not read the pin. Please retry.")
                    }
                }
            }
            false
        }
        sheet.dialog.setOnDismissListener {
            (map.parent as? ViewGroup)?.removeView(map)
            map.destroy()
        }
        sheet.show()
    }

    // ----------------------------------------------------------------------- GPS

    private fun granted(name: String) =
        ContextCompat.checkSelfPermission(activity, name) == PackageManager.PERMISSION_GRANTED

    private fun hasPermission() = granted(Manifest.permission.ACCESS_FINE_LOCATION) ||
        granted(Manifest.permission.ACCESS_COARSE_LOCATION)

    private fun requestGps() {
        if (detecting) return
        if (hasPermission()) detect()
        else permission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }

    private fun detect() {
        if (!hasPermission() || detecting) return
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).filter {
            try { locationManager.isProviderEnabled(it) } catch (_: Exception) { false }
        }
        if (providers.isEmpty()) {
            toast("Please turn on Location in your phone settings.")
            return
        }
        ++version
        detecting = true
        showProgress("Finding your location…")
        try {
            // A fresh recent cached fix is faster than waiting for a new GPS fix.
            val cached = providers.mapNotNull { locationManager.getLastKnownLocation(it) }
                .filter { System.currentTimeMillis() - it.time in 0..120_000L }.minByOrNull { it.accuracy }
            if (cached != null) {
                detected(cached)
                return
            }
            val l = object : LocationListener {
                override fun onLocationChanged(location: Location) = detected(location)
                override fun onProviderDisabled(provider: String) = Unit
                override fun onProviderEnabled(provider: String) = Unit
                @Deprecated("Deprecated in Android")
                override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
            }
            listener = l
            providers.forEach { locationManager.requestLocationUpdates(it, 1000L, 0f, l, Looper.getMainLooper()) }
        } catch (error: Exception) {
            Log.e("RevonLocation", "Unable to request location", error)
            stopDetection()
            toast("Your location could not be found. Try searching instead.")
            return
        }
        timeout = Runnable {
            if (detecting) {
                stopDetection()
                toast("Try again outdoors or with Wi-Fi on.")
            }
        }.also { handler.postDelayed(it, 30_000L) }
    }

    private fun detected(location: Location) {
        if (!detecting) return
        stopDetection()
        val mine = version
        val fallback = String.format(Locale.US, "%.6f, %.6f", location.latitude, location.longitude)
        showProgress("Getting the area name…")
        Thread {
            val area = try {
                @Suppress("DEPRECATION")
                val a = Geocoder(activity, Locale.getDefault()).getFromLocation(location.latitude, location.longitude, 1)?.firstOrNull()
                listOfNotNull(a?.subLocality, a?.locality, a?.adminArea).filter { it.isNotBlank() }.distinct()
                    .joinToString(", ").ifBlank { fallback }
            } catch (error: Exception) {
                Log.w("RevonLocation", "Reverse geocoding unavailable", error)
                fallback
            }
            activity.runOnUiThread {
                if (!alive || mine != version) return@runOnUiThread
                hideProgress()
                nameAndApply(location.latitude, location.longitude, area)
            }
        }.start()
    }

    fun stopDetection() {
        detecting = false
        listener?.let { locationManager.removeUpdates(it) }
        listener = null
        timeout?.let(handler::removeCallbacks)
        timeout = null
        hideProgress()
    }

    private fun showProgress(message: String) {
        hideProgress()
        if (!alive) return
        progress = RevonSheet(activity, message).add(
            com.google.android.material.progressindicator.LinearProgressIndicator(activity).apply { isIndeterminate = true }, 16
        ).also { sheet ->
            // Closing it cancels the lookup.
            sheet.dialog.setOnCancelListener {
                ++version
                stopDetection()
            }
            sheet.show()
        }
    }

    private fun hideProgress() {
        progress?.dialog?.dismiss()
        progress = null
    }

    private fun field(hint: String, type: Int): TextInputLayout =
        (activity.layoutInflater.inflate(R.layout.view_field, null) as TextInputLayout).apply {
            this.hint = hint
            (editText as EditText).inputType = type
        }
}
