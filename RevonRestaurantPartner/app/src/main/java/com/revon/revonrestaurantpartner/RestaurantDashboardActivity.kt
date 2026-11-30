
package com.revon.revonrestaurantpartner

import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import android.content.res.ColorStateList
import android.graphics.Color
import androidx.appcompat.app.AlertDialog

class RestaurantDashboardActivity : AppCompatActivity() {

    private val auth = FirebaseAuth.getInstance()
    private val db = FirebaseFirestore.getInstance()
    private val functions =
        com.google.firebase.functions.FirebaseFunctions.getInstance(
            "asia-south1"
        )

    private lateinit var restaurantId: String

    private lateinit var restaurantNameText: TextView
    private lateinit var restaurantStatusText: TextView
    private lateinit var messageText: TextView
    private lateinit var incomingOrdersButton: Button
    private lateinit var toggleRestaurantButton: Button
    private lateinit var operatingStatusDescription: TextView

    private var currentRestaurantOpenStatus: Boolean? = null
    private var isUpdatingOperatingStatus = false
    private var isRestaurantVerified = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        restaurantId = intent.getStringExtra("restaurantId").orEmpty()
        if (restaurantId.isBlank() || !Regex("^[A-Za-z0-9_-]{1,100}$").matches(restaurantId)) {
            Toast.makeText(this, "Restaurant session missing. Please sign in again.", Toast.LENGTH_LONG).show()
            finish()
            return
        }

        enableEdgeToEdge()
        setContentView(R.layout.activity_restaurant_dashboard)

        val root = findViewById<android.view.View>(
            android.R.id.content
        )

        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val systemBars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars()
            )

            view.setPadding(
                systemBars.left,
                systemBars.top,
                systemBars.right,
                systemBars.bottom
            )

            insets
        }

        restaurantNameText =
            findViewById(R.id.dashboardRestaurantName)

        restaurantStatusText =
            findViewById(R.id.dashboardRestaurantStatus)

        messageText =
            findViewById(R.id.dashboardMessage)

        incomingOrdersButton =
            findViewById(R.id.dashboardIncomingOrdersButton)

        toggleRestaurantButton = findViewById(
            R.id.dashboardToggleRestaurantButton
        )

        operatingStatusDescription = findViewById(
            R.id.dashboardOperatingStatusDescription
        )

        toggleRestaurantButton.isEnabled = false

        toggleRestaurantButton.text = "Checking Status..."

        operatingStatusDescription.text =
            "Checking restaurant availability..."

        toggleRestaurantButton.setOnClickListener {

            showOperatingStatusConfirmation()
        }


// Enable navigation to the read-only Incoming Orders screen.
// The new screen independently verifies restaurant ownership,
// and the Cloud Function authorizes order retrieval.

        incomingOrdersButton.isEnabled = true

        incomingOrdersButton.setOnClickListener {
            val intent = android.content.Intent(
                this,
                IncomingOrdersActivity::class.java
            )

            intent.putExtra("restaurantId", restaurantId)
            startActivity(intent)
        }


        val acceptedOrdersButton = findViewById<Button>(
            R.id.dashboardAcceptedOrdersButton
        )

        acceptedOrdersButton.setOnClickListener {
            val intent = android.content.Intent(
                this,
                AcceptedOrdersActivity::class.java
            )

            intent.putExtra("restaurantId", restaurantId)
            startActivity(intent)
        }


        val preparingOrdersButton = findViewById<Button>(
            R.id.dashboardPreparingOrdersButton
        )

        preparingOrdersButton.setOnClickListener {
            val intent = android.content.Intent(
                this,
                PreparingOrdersActivity::class.java
            )

            intent.putExtra("restaurantId", restaurantId)
            startActivity(intent)
        }


        val readyPickupButton = findViewById<Button>(
            R.id.dashboardReadyPickupButton
        )

        readyPickupButton.setOnClickListener {
            val intent = android.content.Intent(
                this,
                ReadyForPickupOrdersActivity::class.java
            )

            intent.putExtra("restaurantId", restaurantId)
            startActivity(intent)
        }


        findViewById<Button>(
            R.id.dashboardMenuInventoryButton
        ).setOnClickListener {
            val intent = android.content.Intent(
                this,
                MenuInventoryActivity::class.java
            )

            intent.putExtra("restaurantId", restaurantId)
            startActivity(intent)
        }



        messageText.text =
            "Loading restaurant dashboard..."
    }

    private fun loadRestaurantDetails() {

        val user = auth.currentUser

        if (user == null) {
            showMessage("Please sign in first.")
            finish()
            return
        }

        isRestaurantVerified = false

        currentRestaurantOpenStatus = null

        renderRestaurantOperatingStatus()

        restaurantNameText.text = "Loading restaurant..."

        db.collection("restaurants")
            .document(restaurantId)
            .get(Source.SERVER)
            .addOnSuccessListener { document ->

                if (isFinishing || isDestroyed) {
                    return@addOnSuccessListener
                }

                val currentUser = auth.currentUser

                val isOwner =
                    document.exists() &&
                            currentUser != null &&
                            currentUser.uid == user.uid &&
                            document.getString("ownerUid") == user.uid

                val isApproved =
                    document.getBoolean("isApproved") == true

                if (!isOwner || !isApproved) {

                    showMessage(
                        "Access denied. Restaurant ownership not verified."
                    )

                    finish()
                    return@addOnSuccessListener
                }

                val restaurantName =
                    document.getString("name") ?: "Restaurant"

                restaurantNameText.text = restaurantName

                currentRestaurantOpenStatus =
                    document.getBoolean("isOpen") == true

                isRestaurantVerified = true

                renderRestaurantOperatingStatus()

                messageText.text =
                    "Restaurant verified. Order management will be connected next."
                loadRestaurantOrders()
            }
            .addOnFailureListener { error ->

                if (isFinishing || isDestroyed) {
                    return@addOnFailureListener
                }

                showMessage(
                    "Unable to load restaurant: ${error.localizedMessage}"
                )

                finish()
            }
    }


    private fun loadRestaurantOrders() {

        val user = auth.currentUser

        if (user == null) {
            return
        }

        val requestData = hashMapOf(
            "restaurantId" to restaurantId
        )

        functions
            .getHttpsCallable("getRestaurantOrders")
            .call(requestData)
            .addOnSuccessListener { result ->

                if (isFinishing || isDestroyed) {
                    return@addOnSuccessListener
                }

                val response = result.data as? Map<*, *>

                val orders = response?.get("orders") as? List<*>

                if (orders == null) {
                    messageText.text =
                        "Unable to read restaurant orders."
                    return@addOnSuccessListener
                }

                var newOrders = 0
                var preparingOrders = 0

                for (entry in orders) {

                    val order = entry as? Map<*, *> ?: continue

                    when (order["orderStatus"] as? String) {
                        "placed" -> newOrders++
                        "preparing" -> preparingOrders++
                    }
                }

                findViewById<TextView>(
                    R.id.dashboardNewOrdersCount
                ).text = newOrders.toString()

                findViewById<TextView>(
                    R.id.dashboardPreparingCount
                ).text = preparingOrders.toString()

                messageText.text =
                    "Orders loaded successfully from Firebase."

            }
            .addOnFailureListener { error ->

                if (isFinishing || isDestroyed) {
                    return@addOnFailureListener
                }

                messageText.text =
                    "Unable to load orders: ${error.localizedMessage}"
            }
    }

    private fun showMessage(message: String) {
        Toast.makeText(
            this,
            message,
            Toast.LENGTH_LONG
        ).show()
    }




    override fun onResume() {
        super.onResume()

        if (
            !::toggleRestaurantButton.isInitialized ||
            !::restaurantId.isInitialized ||
            isFinishing ||
            isDestroyed ||
            isUpdatingOperatingStatus
        ) {
            return
        }

        loadRestaurantDetails()
    }

    private fun updateRestaurantOperatingStatus(
        requestedStatus: Boolean
    ) {

        if (
            !isRestaurantVerified ||
            isUpdatingOperatingStatus ||
            currentRestaurantOpenStatus == null ||
            isFinishing ||
            isDestroyed
        ) {
            return
        }

        val user = auth.currentUser

        if (user == null) {
            showMessage("Please sign in again.")
            finish()
            return
        }

        isUpdatingOperatingStatus = true

        renderRestaurantOperatingStatus()

        messageText.text =
            if (requestedStatus) {
                "Opening restaurant..."
            } else {
                "Closing restaurant..."
            }

        val requestData = hashMapOf(
            "restaurantId" to restaurantId,
            "isOpen" to requestedStatus
        )

        functions
            .getHttpsCallable("setRestaurantOpenStatus")
            .call(requestData)
            .addOnSuccessListener { result ->

                if (isFinishing || isDestroyed) {
                    return@addOnSuccessListener
                }

                if (auth.currentUser?.uid != user.uid) {
                    finish()
                    return@addOnSuccessListener
                }

                val response = result.data as? Map<*, *>

                val success =
                    response?.get("success") == true

                val returnedRestaurantId =
                    response?.get("restaurantId") as? String

                val returnedStatus =
                    response?.get("isOpen") as? Boolean

                if (
                    !success ||
                    returnedRestaurantId != restaurantId ||
                    returnedStatus == null ||
                    returnedStatus != requestedStatus
                ) {

                    isUpdatingOperatingStatus = false
                    isRestaurantVerified = false
                    currentRestaurantOpenStatus = null

                    renderRestaurantOperatingStatus()

                    showMessage(
                        "Unable to verify restaurant status. Refreshing..."
                    )

                    loadRestaurantDetails()

                    return@addOnSuccessListener
                }

                currentRestaurantOpenStatus = returnedStatus

                isUpdatingOperatingStatus = false

                isRestaurantVerified = false

                renderRestaurantOperatingStatus()

                val successMessage =
                    if (returnedStatus) {
                        "Restaurant opened successfully."
                    } else {
                        "Restaurant closed successfully."
                    }

                messageText.text = successMessage

                showMessage(successMessage)

                loadRestaurantDetails()
            }
            .addOnFailureListener { error ->

                if (isFinishing || isDestroyed) {
                    return@addOnFailureListener
                }

                isUpdatingOperatingStatus = false
                isRestaurantVerified = false
                currentRestaurantOpenStatus = null

                renderRestaurantOperatingStatus()

                showMessage(
                    "Unable to update restaurant status: " +
                            (error.localizedMessage ?: "Unknown error")
                )

                loadRestaurantDetails()
            }
    }

    private fun showOperatingStatusConfirmation() {

        if (
            !isRestaurantVerified ||
            isUpdatingOperatingStatus ||
            isFinishing ||
            isDestroyed
        ) {
            return
        }

        val currentStatus =
            currentRestaurantOpenStatus ?: return

        val requestedStatus = !currentStatus

        val dialogTitle =
            if (requestedStatus) {
                "Open Restaurant?"
            } else {
                "Close Restaurant?"
            }

        val dialogMessage =
            if (requestedStatus) {
                "Your restaurant will become available " +
                        "to accept new customer orders."
            } else {
                "Your restaurant will stop accepting new orders.\n\n" +
                        "Existing orders can continue processing."
            }

        val confirmText =
            if (requestedStatus) {
                "Open Restaurant"
            } else {
                "Close Restaurant"
            }

        val dialog = AlertDialog.Builder(this)
            .setTitle(dialogTitle)
            .setMessage(dialogMessage)
            .setNegativeButton("Cancel", null)
            .setPositiveButton(confirmText) { _, _ ->

                if (
                    isRestaurantVerified &&
                    !isUpdatingOperatingStatus &&
                    currentRestaurantOpenStatus == currentStatus
                ) {

                    // Temporary confirmation test.
                    // Cloud Function integration comes next.

                    updateRestaurantOperatingStatus(requestedStatus)
                }
            }
            .create()

        dialog.show()

        dialog.getButton(
            AlertDialog.BUTTON_POSITIVE
        ).setTextColor(
            Color.parseColor(
                if (requestedStatus) "#FDD103"
                else "#FF5252"
            )
        )
    }

    private fun renderRestaurantOperatingStatus() {

        val isOpen = currentRestaurantOpenStatus

        if (!isRestaurantVerified || isOpen == null) {

            restaurantStatusText.text = "CHECKING STATUS..."

            restaurantStatusText.setTextColor(
                Color.parseColor("#FDD103")
            )

            operatingStatusDescription.text =
                "Checking restaurant availability..."



            toggleRestaurantButton.text = "Checking Status..."

            toggleRestaurantButton.isEnabled = false

            return
        }

        if (isOpen) {

            restaurantStatusText.text = "OPEN"

            restaurantStatusText.setTextColor(
                Color.parseColor("#4CAF50")
            )

            operatingStatusDescription.text =
                "Your restaurant is accepting new orders."

            toggleRestaurantButton.text = "Close Restaurant"

            toggleRestaurantButton.backgroundTintList =
                ColorStateList.valueOf(
                    Color.parseColor("#FF5252")
                )

        } else {

            restaurantStatusText.text = "CLOSED"

            restaurantStatusText.setTextColor(
                Color.parseColor("#FF5252")
            )

            operatingStatusDescription.text =
                "Your restaurant is not accepting new orders."

            toggleRestaurantButton.text = "Open Restaurant"

            toggleRestaurantButton.backgroundTintList =
                ColorStateList.valueOf(
                    Color.parseColor("#FDD103")
                )
        }

        toggleRestaurantButton.isEnabled =
            !isUpdatingOperatingStatus

        if (isUpdatingOperatingStatus) {

            toggleRestaurantButton.text = "Updating Status..."
        }
    }



}
