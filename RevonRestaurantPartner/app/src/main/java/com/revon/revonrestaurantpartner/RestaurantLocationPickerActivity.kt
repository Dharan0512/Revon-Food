
package com.revon.revonrestaurantpartner

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.OnMapReadyCallback
import com.google.android.gms.maps.SupportMapFragment
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.tasks.CancellationTokenSource
import java.util.Locale

class RestaurantLocationPickerActivity :
    AppCompatActivity(), OnMapReadyCallback {

    companion object {
        const val EXTRA_LATITUDE = "latitude"
        const val EXTRA_LONGITUDE = "longitude"

        private const val STATE_LATITUDE = "selectedLatitude"
        private const val STATE_LONGITUDE = "selectedLongitude"
    }

    private var googleMap: GoogleMap? = null

    private lateinit var selectedLatitudeText: TextView
    private lateinit var selectedLongitudeText: TextView
    private lateinit var locationStatusText: TextView
    private lateinit var currentLocationButton: Button
    private lateinit var confirmLocationButton: Button

    private val fusedLocationClient by lazy {
        LocationServices.getFusedLocationProviderClient(this)
    }

    private var selectedLocation: LatLng? = null
    private var restoredLocation: LatLng? = null
    private var locationRequest: CancellationTokenSource? = null
    private var userMovedMap = false
    private var locating = false

    private val locationPermissionLauncher =
        registerForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions()
        ) {
            if (hasLocationPermission()) {
                enableMyLocationLayer()
                moveToCurrentLocation()
            } else {
                locationStatusText.text =
                    "Location permission denied. Move the map manually."
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContentView(
            R.layout.activity_restaurant_location_picker
        )

        selectedLatitudeText =
            findViewById(R.id.selectedLatitudeText)

        selectedLongitudeText =
            findViewById(R.id.selectedLongitudeText)

        locationStatusText =
            findViewById(R.id.locationStatusText)

        currentLocationButton =
            findViewById(R.id.currentLocationButton)

        confirmLocationButton =
            findViewById(R.id.confirmLocationButton)

        // Align the crosshair with the actual map center.
        findViewById<ImageView>(
            R.id.centerLocationPin
        ).translationY = 0f

        confirmLocationButton.isEnabled = false
        currentLocationButton.isEnabled = false

        if (savedInstanceState?.containsKey(
                STATE_LATITUDE
            ) == true
        ) {
            restoredLocation = LatLng(
                savedInstanceState.getDouble(STATE_LATITUDE),
                savedInstanceState.getDouble(STATE_LONGITUDE)
            )
        } else if (
            intent.hasExtra(EXTRA_LATITUDE) &&
            intent.hasExtra(EXTRA_LONGITUDE)
        ) {
            restoredLocation = LatLng(
                intent.getDoubleExtra(EXTRA_LATITUDE, 0.0),
                intent.getDoubleExtra(EXTRA_LONGITUDE, 0.0)
            )
        }

        val mapFragment =
            supportFragmentManager.findFragmentById(
                R.id.restaurantMapFragment
            ) as SupportMapFragment

        mapFragment.getMapAsync(this)

        currentLocationButton.setOnClickListener {
            requestCurrentLocation()
        }

        confirmLocationButton.setOnClickListener {
            confirmSelectedLocation()
        }
    }

    override fun onMapReady(map: GoogleMap) {

        googleMap = map

        map.mapType = GoogleMap.MAP_TYPE_NORMAL

        map.uiSettings.isZoomControlsEnabled = true
        map.uiSettings.isCompassEnabled = true
        map.uiSettings.isMyLocationButtonEnabled = false
        map.uiSettings.isTiltGesturesEnabled = false

        currentLocationButton.isEnabled = true

        val initialLocation = restoredLocation
            ?: LatLng(13.0827, 80.2707)

        val initialZoom =
            if (restoredLocation != null) 18f else 12f

        map.moveCamera(
            CameraUpdateFactory.newLatLngZoom(
                initialLocation,
                initialZoom
            )
        )

        map.setOnCameraMoveStartedListener { reason ->

            confirmLocationButton.isEnabled = false

            if (
                reason ==
                GoogleMap.OnCameraMoveStartedListener
                    .REASON_GESTURE
            ) {
                userMovedMap = true
                cancelLocationRequest()
            }

            locationStatusText.text =
                "Adjusting restaurant location..."
        }

        map.setOnCameraIdleListener {

            val center = map.cameraPosition.target

            if (
                userMovedMap ||
                selectedLocation != null ||
                restoredLocation != null
            ) {
                updateSelectedLocation(center)
            }
        }

        map.setOnMapClickListener { position ->

            userMovedMap = true
            cancelLocationRequest()

            map.animateCamera(
                CameraUpdateFactory.newLatLng(position)
            )
        }

        if (hasLocationPermission()) {
            enableMyLocationLayer()
        }

        if (restoredLocation != null) {

            updateSelectedLocation(initialLocation)

        } else {

            locationStatusText.text =
                "Finding your location. You can also move the map manually."

            requestCurrentLocation()
        }
    }

    private fun hasLocationPermission(): Boolean {

        val fineLocation =
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED

        val coarseLocation =
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.ACCESS_COARSE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED

        return fineLocation || coarseLocation
    }

    private fun requestCurrentLocation() {

        if (hasLocationPermission()) {

            enableMyLocationLayer()
            moveToCurrentLocation()

        } else {

            locationPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    @SuppressLint("MissingPermission")
    private fun enableMyLocationLayer() {

        if (hasLocationPermission()) {
            googleMap?.isMyLocationEnabled = true
        }
    }

    @SuppressLint("MissingPermission")
    private fun moveToCurrentLocation() {

        if (!hasLocationPermission()) return

        cancelLocationRequest()

        userMovedMap = false
        locating = true

        currentLocationButton.isEnabled = false
        confirmLocationButton.isEnabled = false

        locationStatusText.text =
            "Detecting your current location..."

        val request = CancellationTokenSource()
        locationRequest = request

        fusedLocationClient.getCurrentLocation(
            Priority.PRIORITY_HIGH_ACCURACY,
            request.token
        ).addOnSuccessListener { location ->

            if (
                isFinishing ||
                isDestroyed ||
                locationRequest !== request
            ) return@addOnSuccessListener

            locationRequest = null
            locating = false
            currentLocationButton.isEnabled = true

            if (location != null) {

                val position = LatLng(
                    location.latitude,
                    location.longitude
                )

                selectedLocation = position

                googleMap?.animateCamera(
                    CameraUpdateFactory.newLatLngZoom(
                        position,
                        18f
                    )
                )

                // Do not rely on the map's idle event, which may never fire
                // if the map fails to load.
                updateSelectedLocation(position)

            } else {

                showLocationUnavailable()
            }

        }.addOnFailureListener {

            if (
                isFinishing ||
                isDestroyed ||
                locationRequest !== request
            ) return@addOnFailureListener

            locationRequest = null
            locating = false
            currentLocationButton.isEnabled = true

            showLocationUnavailable()
        }
    }

    private fun cancelLocationRequest() {

        val request = locationRequest
        locationRequest = null

        request?.cancel()

        locating = false
        currentLocationButton.isEnabled = googleMap != null
    }

    private fun showLocationUnavailable() {

        locationStatusText.text =
            "Unable to detect GPS location. Enable location services or select manually."

        confirmLocationButton.isEnabled =
            selectedLocation != null
    }

    private fun updateSelectedLocation(position: LatLng) {

        selectedLocation = position

        selectedLatitudeText.text = String.format(
            Locale.US,
            "Latitude: %.6f",
            position.latitude
        )

        selectedLongitudeText.text = String.format(
            Locale.US,
            "Longitude: %.6f",
            position.longitude
        )

        locationStatusText.text =
            "Position the pin at your restaurant entrance and confirm."

        confirmLocationButton.isEnabled = !locating
    }

    private fun confirmSelectedLocation() {

        val location = selectedLocation ?: return

        val resultIntent = Intent().apply {

            putExtra(
                EXTRA_LATITUDE,
                location.latitude
            )

            putExtra(
                EXTRA_LONGITUDE,
                location.longitude
            )
        }

        setResult(RESULT_OK, resultIntent)

        finish()
    }

    override fun onSaveInstanceState(outState: Bundle) {

        selectedLocation?.let {

            outState.putDouble(
                STATE_LATITUDE,
                it.latitude
            )

            outState.putDouble(
                STATE_LONGITUDE,
                it.longitude
            )
        }

        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {

        locationRequest?.cancel()
        locationRequest = null
        googleMap = null

        super.onDestroy()
    }
}
