
package com.revon.revonrestaurantpartner

import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.functions.FirebaseFunctionsException
import android.content.Intent
import androidx.activity.result.contract.ActivityResultContracts

class RestaurantRegistrationActivity : AppCompatActivity() {

    private val auth = FirebaseAuth.getInstance()
    private val functions = FirebaseFunctions.getInstance("asia-south1")

    private lateinit var restaurantNameInput: EditText
    private lateinit var ownerNameInput: EditText
    private lateinit var restaurantPhoneInput: EditText
    private lateinit var restaurantAddressInput: EditText
    private lateinit var restaurantCuisineInput: EditText
    private lateinit var submitButton: Button
    private lateinit var statusText: TextView

    private var submitting = false


    private lateinit var selectRestaurantLocationButton: Button
    private lateinit var selectedRestaurantLocationText: TextView

    private var selectedLatitude: Double? = null
    private var selectedLongitude: Double? = null

    private val locationPickerLauncher =
        registerForActivityResult(
            ActivityResultContracts.StartActivityForResult()
        ) { result ->

            if (result.resultCode == RESULT_OK) {

                val data = result.data

                if (
                    data != null &&
                    data.hasExtra(
                        RestaurantLocationPickerActivity.EXTRA_LATITUDE
                    ) &&
                    data.hasExtra(
                        RestaurantLocationPickerActivity.EXTRA_LONGITUDE
                    )
                ) {

                    val latitude = data.getDoubleExtra(
                        RestaurantLocationPickerActivity.EXTRA_LATITUDE,
                        Double.NaN
                    )

                    val longitude = data.getDoubleExtra(
                        RestaurantLocationPickerActivity.EXTRA_LONGITUDE,
                        Double.NaN
                    )

                    if (
                        latitude in -90.0..90.0 &&
                        longitude in -180.0..180.0
                    ) {

                        selectedLatitude = latitude
                        selectedLongitude = longitude

                        selectedRestaurantLocationText.text =
                            "Location selected successfully\n" +
                                    "Latitude: $latitude\n" +
                                    "Longitude: $longitude"

                        selectedRestaurantLocationText.setTextColor(
                            android.graphics.Color.parseColor("#4CAF50")
                        )

                        selectRestaurantLocationButton.text =
                            "CHANGE RESTAURANT LOCATION"
                    }
                }
            }
        }


    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_restaurant_registration)

        restaurantNameInput = findViewById(R.id.restaurantNameInput)
        ownerNameInput = findViewById(R.id.ownerNameInput)
        restaurantPhoneInput = findViewById(R.id.restaurantPhoneInput)
        restaurantAddressInput = findViewById(R.id.restaurantAddressInput)
        restaurantCuisineInput = findViewById(R.id.restaurantCuisineInput)
        submitButton = findViewById(R.id.submitRestaurantButton)
        statusText = findViewById(R.id.registrationStatusText)


        selectRestaurantLocationButton =
            findViewById(R.id.selectRestaurantLocationButton)

        selectedRestaurantLocationText =
            findViewById(R.id.selectedRestaurantLocationText)


        if (
            savedInstanceState != null &&
            savedInstanceState.containsKey("selectedLatitude") &&
            savedInstanceState.containsKey("selectedLongitude")
        ) {

            val latitude =
                savedInstanceState.getDouble("selectedLatitude")

            val longitude =
                savedInstanceState.getDouble("selectedLongitude")

            if (
                latitude in -90.0..90.0 &&
                longitude in -180.0..180.0
            ) {

                selectedLatitude = latitude
                selectedLongitude = longitude

                selectedRestaurantLocationText.text =
                    "Location selected successfully\n" +
                            "Latitude: $latitude\n" +
                            "Longitude: $longitude"

                selectedRestaurantLocationText.setTextColor(
                    android.graphics.Color.parseColor("#4CAF50")
                )

                selectRestaurantLocationButton.text =
                    "CHANGE RESTAURANT LOCATION"
            }
        }


        selectRestaurantLocationButton.setOnClickListener {

            val intent = Intent(
                this,
                RestaurantLocationPickerActivity::class.java
            )

            val latitude = selectedLatitude
            val longitude = selectedLongitude

            if (latitude != null && longitude != null) {

                intent.putExtra(
                    RestaurantLocationPickerActivity.EXTRA_LATITUDE,
                    latitude
                )

                intent.putExtra(
                    RestaurantLocationPickerActivity.EXTRA_LONGITUDE,
                    longitude
                )
            }

            locationPickerLauncher.launch(intent)
        }


        if (auth.currentUser == null) {
            statusText.text = "Please sign in with Google first."
            submitButton.isEnabled = false
            return
        }

        submitButton.setOnClickListener {
            submitRegistration()
        }
    }

    private fun submitRegistration() {
        if (submitting) return

        val user = auth.currentUser

        if (user == null) {
            statusText.text = "Your session has expired. Please sign in again."
            return
        }

        val name = restaurantNameInput.text.toString().trim()
        val ownerName = ownerNameInput.text.toString().trim()
        val phone = restaurantPhoneInput.text.toString().trim()
        val address = restaurantAddressInput.text.toString().trim()
        val cuisine = restaurantCuisineInput.text.toString().trim()

        if (name.length !in 2..250) {
            restaurantNameInput.error = "Enter a valid restaurant name"
            restaurantNameInput.requestFocus()
            return
        }

        if (ownerName.length !in 2..250) {
            ownerNameInput.error = "Enter a valid owner name"
            ownerNameInput.requestFocus()
            return
        }

        if (!phone.matches(Regex("^[6-9][0-9]{9}$"))) {
            restaurantPhoneInput.error = "Enter a valid 10-digit mobile number"
            restaurantPhoneInput.requestFocus()
            return
        }

        if (address.length !in 2..250) {
            restaurantAddressInput.error = "Enter a complete address (maximum 250 characters)"
            restaurantAddressInput.requestFocus()
            return
        }

        if (cuisine.length !in 2..250) {
            restaurantCuisineInput.error = "Enter a valid cuisine"
            restaurantCuisineInput.requestFocus()
            return
        }


        val latitude = selectedLatitude
        val longitude = selectedLongitude

        if (
            latitude == null ||
            longitude == null ||
            latitude !in -90.0..90.0 ||
            longitude !in -180.0..180.0
        ) {
            statusText.text =
                "Please select your restaurant location."

            selectRestaurantLocationButton.requestFocus()
            return
        }

        val registration = hashMapOf<String, Any>(
            "name" to name,
            "ownerName" to ownerName,
            "phone" to phone,
            "address" to address,
            "cuisine" to cuisine,
            "latitude" to latitude,
            "longitude" to longitude
        )


        submitting = true
        submitButton.isEnabled = false
        submitButton.text = "SUBMITTING..."
        statusText.text = "Submitting your restaurant application..."

        functions
            .getHttpsCallable("submitRestaurantRegistration")
            .call(registration)
            .addOnSuccessListener { result ->
                if (isFinishing || isDestroyed) return@addOnSuccessListener

                val response = result.data as? Map<*, *>

                if (response?.get("success") == true &&
                    response["registrationStatus"] == "pending"
                ) {
                    statusText.text =
                        "Application submitted successfully!\nAwaiting Super Admin approval."

                    submitButton.text = "APPLICATION SUBMITTED"
                    submitButton.isEnabled = false
                } else {
                    resetSubmitButton()
                    statusText.text = "Unexpected server response. Please try again."
                }
            }
            .addOnFailureListener { error ->
                if (isFinishing || isDestroyed) return@addOnFailureListener

                resetSubmitButton()

                val firebaseError = error as? FirebaseFunctionsException

                statusText.text = when (firebaseError?.code) {
                    FirebaseFunctionsException.Code.ALREADY_EXISTS ->
                        "A restaurant is already linked to this Google account."

                    FirebaseFunctionsException.Code.UNAUTHENTICATED ->
                        "Please sign in with Google again."

                    FirebaseFunctionsException.Code.INVALID_ARGUMENT ->
                        firebaseError.message ?: "Please check your details."

                    else ->
                        "Submission failed: ${error.localizedMessage}"
                }
            }
    }


    override fun onSaveInstanceState(outState: Bundle) {

        val latitude = selectedLatitude
        val longitude = selectedLongitude

        if (latitude != null && longitude != null) {

            outState.putDouble(
                "selectedLatitude",
                latitude
            )

            outState.putDouble(
                "selectedLongitude",
                longitude
            )
        }

        super.onSaveInstanceState(outState)
    }

    private fun resetSubmitButton() {
        submitting = false
        submitButton.isEnabled = true
        submitButton.text = "SUBMIT FOR APPROVAL"
    }
}
