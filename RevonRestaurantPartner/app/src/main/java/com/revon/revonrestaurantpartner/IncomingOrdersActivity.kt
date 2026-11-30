
package com.revon.revonrestaurantpartner

import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import com.google.firebase.functions.FirebaseFunctions

class IncomingOrdersActivity : AppCompatActivity() {

    private val auth = FirebaseAuth.getInstance()
    private val db = FirebaseFirestore.getInstance()

    private val functions =
        FirebaseFunctions.getInstance("asia-south1")

    private lateinit var restaurantId: String

    private lateinit var ordersContainer: LinearLayout
    private lateinit var subtitleText: TextView
    private lateinit var messageText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        restaurantId = intent.getStringExtra("restaurantId").orEmpty()
        if (restaurantId.isBlank() || !Regex("^[A-Za-z0-9_-]{1,100}$").matches(restaurantId)) {
            Toast.makeText(this, "Restaurant session missing. Please sign in again.", Toast.LENGTH_LONG).show()
            finish()
            return
        }

        enableEdgeToEdge()
        setContentView(R.layout.activity_incoming_orders)

        val root = findViewById<android.view.View>(
            android.R.id.content
        )

        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars()
            )

            view.setPadding(
                bars.left,
                bars.top,
                bars.right,
                bars.bottom
            )

            insets
        }

        ordersContainer =
            findViewById(R.id.incomingOrdersContainer)

        subtitleText =
            findViewById(R.id.incomingOrdersSubtitle)

        messageText =
            findViewById(R.id.incomingOrdersMessage)

        verifyAndLoadOrders()
    }

    private fun verifyAndLoadOrders() {
        val user = auth.currentUser

        if (user == null) {
            Toast.makeText(
                this,
                "Please sign in first.",
                Toast.LENGTH_LONG
            ).show()
            finish()
            return
        }

        db.collection("restaurants")
            .document(restaurantId)
            .get(Source.SERVER)
            .addOnSuccessListener { document ->

                if (isFinishing || isDestroyed) {
                    return@addOnSuccessListener
                }

                val currentUid = auth.currentUser?.uid

                val authorized =
                    document.exists() &&
                            currentUid == user.uid &&
                            document.getString("ownerUid") == user.uid &&
                            document.getBoolean("isApproved") == true

                if (!authorized) {
                    messageText.text =
                        "Restaurant ownership verification failed."
                    finish()
                    return@addOnSuccessListener
                }

                loadOrders()
            }
            .addOnFailureListener { error ->
                if (isFinishing || isDestroyed) {
                    return@addOnFailureListener
                }

                messageText.text =
                    "Verification failed: ${error.localizedMessage}"
            }
    }

    private fun loadOrders() {
        subtitleText.text = "Loading incoming orders..."
        messageText.text = ""

        functions
            .getHttpsCallable("getRestaurantOrders")
            .call(mapOf("restaurantId" to restaurantId))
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

                ordersContainer.removeAllViews()

                var incomingCount = 0

                for (entry in orders) {
                    val order = entry as? Map<*, *> ?: continue

                    if (order["orderStatus"] != "placed") {
                        continue
                    }

                    incomingCount++
                    addOrderCard(order)
                }

                subtitleText.text =
                    "$incomingCount order(s) waiting for acceptance"

                messageText.text =
                    if (incomingCount == 0) {
                        "No new orders right now."
                    } else {
                        "Showing the latest incoming orders."
                    }
            }
            .addOnFailureListener { error ->

                if (isFinishing || isDestroyed) {
                    return@addOnFailureListener
                }

                subtitleText.text = "Unable to load orders"
                messageText.text =
                    error.localizedMessage ?: "Unknown error"
            }
    }

    private fun addOrderCard(order: Map<*, *>) {

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18.dp(), 18.dp(), 18.dp(), 18.dp())
            setBackgroundColor(Color.parseColor("#1D1D1D"))
        }

        val cardParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            bottomMargin = 14.dp()
        }

        val orderId = order["orderId"] as? String ?: ""
        val total = (order["total"] as? Number)?.toDouble() ?: 0.0
        val address = order["deliveryAddress"] as? String ?: ""

        val orderTitle = createText(
            "ORDER ${orderId.takeLast(8)}",
            17f,
            "#FDD103",
            true
        )

        val statusText = createText(
            "Status: PLACED",
            14f,
            "#FFFFFF",
            false
        )

        val itemsText = createText(
            formatItems(order["items"]),
            16f,
            "#FFFFFF",
            false
        )

        val totalText = createText(
            "Total: ₹${String.format(java.util.Locale.US, "%.2f", total)}",
            19f,
            "#FDD103",
            true
        )

        val addressText = createText(
            "Delivery Address:\n$address",
            13f,
            "#AAAAAA",
            false
        )


        val acceptButton = android.widget.Button(this).apply {

            text = "Accept Order"
            isAllCaps = false
            textSize = 16f

            setTextColor(
                Color.parseColor("#101010")
            )

            backgroundTintList =
                android.content.res.ColorStateList.valueOf(
                    Color.parseColor("#FDD103")
                )

            setOnClickListener {
                acceptOrder(orderId, this)
            }
        }


        val rejectButton = android.widget.Button(this).apply {
            text = "Reject Order"
            isAllCaps = false
            textSize = 16f
            setTextColor(Color.WHITE)
            backgroundTintList = android.content.res.ColorStateList.valueOf(
                Color.parseColor("#B3261E")
            )
            setOnClickListener {
                showRejectionReasons(orderId, acceptButton, this)
            }
        }

        card.addView(orderTitle)
        card.addView(statusText)
        card.addView(itemsText)
        card.addView(totalText)
        card.addView(addressText)
        card.addView(acceptButton)
        card.addView(rejectButton)

        ordersContainer.addView(card, cardParams)
    }


    private fun acceptOrder(
        orderId: String,
        button: android.widget.Button
    ) {

        if (orderId.isBlank()) {
            Toast.makeText(
                this,
                "Invalid order ID.",
                Toast.LENGTH_LONG
            ).show()
            return
        }

        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Accept Order")
            .setMessage(
                "Are you sure you want to accept this order?"
            )
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Accept") { _, _ ->

                button.isEnabled = false
                button.text = "Accepting..."

                val requestData = hashMapOf(
                    "restaurantId" to restaurantId,
                    "orderId" to orderId
                )

                functions
                    .getHttpsCallable("acceptRestaurantOrder")
                    .call(requestData)
                    .addOnSuccessListener { result ->

                        if (isFinishing || isDestroyed) {
                            return@addOnSuccessListener
                        }

                        val response =
                            result.data as? Map<*, *>

                        val accepted =
                            response?.get("success") == true &&
                                    response["orderStatus"] == "accepted" &&
                                    response["orderId"] == orderId

                        if (accepted) {

                            Toast.makeText(
                                this,
                                "Order accepted successfully!",
                                Toast.LENGTH_LONG
                            ).show()

                            // Reload orders so accepted orders
                            // disappear from Incoming Orders.
                            loadOrders()

                        } else {

                            button.isEnabled = true
                            button.text = "Accept Order"

                            Toast.makeText(
                                this,
                                "Unexpected server response.",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                    .addOnFailureListener { error ->

                        if (isFinishing || isDestroyed) {
                            return@addOnFailureListener
                        }

                        button.isEnabled = true
                        button.text = "Accept Order"

                        Toast.makeText(
                            this,
                            "Unable to accept order: ${error.localizedMessage}",
                            Toast.LENGTH_LONG
                        ).show()
                    }
            }
            .show()
    }


    private fun showRejectionReasons(
        orderId: String,
        acceptButton: android.widget.Button,
        rejectButton: android.widget.Button
    ) {
        if (orderId.isBlank()) {
            Toast.makeText(this, "Invalid order ID.", Toast.LENGTH_LONG).show()
            return
        }

        val reasons = arrayOf(
            "Item unavailable",
            "Restaurant too busy",
            "Closing soon",
            "Other"
        )
        var selectedIndex = -1

        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Reject Order")
            .setSingleChoiceItems(reasons, -1) { _, which ->
                selectedIndex = which
            }
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Continue") { _, _ ->
                if (selectedIndex !in reasons.indices) {
                    Toast.makeText(this, "Please select a reason.", Toast.LENGTH_LONG).show()
                } else {
                    confirmRejection(orderId, reasons[selectedIndex], acceptButton, rejectButton)
                }
            }
            .show()
    }

    private fun confirmRejection(
        orderId: String,
        reason: String,
        acceptButton: android.widget.Button,
        rejectButton: android.widget.Button
    ) {
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Confirm Rejection")
            .setMessage("Reject this order?\n\nReason: $reason\n\nThis action cannot be undone.")
            .setNegativeButton("Go Back", null)
            .setPositiveButton("Reject Order") { _, _ ->
                acceptButton.isEnabled = false
                rejectButton.isEnabled = false
                rejectButton.text = "Rejecting..."

                val requestData = hashMapOf(
                    "restaurantId" to restaurantId,
                    "orderId" to orderId,
                    "reason" to reason
                )

                functions.getHttpsCallable("rejectRestaurantOrder")
                    .call(requestData)
                    .addOnSuccessListener { result ->
                        if (isFinishing || isDestroyed) return@addOnSuccessListener
                        val response = result.data as? Map<*, *>
                        val rejected = response?.get("success") == true &&
                                response["orderStatus"] == "rejected" &&
                                response["orderId"] == orderId &&
                                response["rejectionReason"] == reason

                        if (rejected) {
                            Toast.makeText(this, "Order rejected successfully.", Toast.LENGTH_LONG).show()
                            loadOrders()
                        } else {
                            acceptButton.isEnabled = true
                            rejectButton.isEnabled = true
                            rejectButton.text = "Reject Order"
                            Toast.makeText(this, "Unexpected server response.", Toast.LENGTH_LONG).show()
                        }
                    }
                    .addOnFailureListener { error ->
                        if (isFinishing || isDestroyed) return@addOnFailureListener
                        acceptButton.isEnabled = true
                        rejectButton.isEnabled = true
                        rejectButton.text = "Reject Order"
                        Toast.makeText(
                            this,
                            "Unable to reject order: ${error.localizedMessage}",
                            Toast.LENGTH_LONG
                        ).show()
                    }
            }
            .show()
    }

    private fun formatItems(itemsValue: Any?): String {
        val items = itemsValue as? List<*>
            ?: return "No item details"

        return items.mapNotNull { entry ->
            val item = entry as? Map<*, *> ?: return@mapNotNull null
            val name = item["name"] as? String ?: "Item"
            val quantity = (item["quantity"] as? Number)?.toInt() ?: 0
            "$name × $quantity"
        }.joinToString("\n")
    }

    private fun createText(
        value: String,
        textSizeSp: Float,
        colorHex: String,
        bold: Boolean
    ): TextView {
        return TextView(this).apply {
            text = value
            textSize = textSizeSp
            setTextColor(Color.parseColor(colorHex))
            setPadding(0, 0, 0, 12.dp())

            if (bold) {
                setTypeface(null, android.graphics.Typeface.BOLD)
            }
        }
    }

    private fun Int.dp(): Int =
        (this * resources.displayMetrics.density).toInt()
}
