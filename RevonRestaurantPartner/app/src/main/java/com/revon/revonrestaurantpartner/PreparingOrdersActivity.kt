
package com.revon.revonrestaurantpartner

import android.graphics.Color
import android.os.Bundle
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
import java.util.Locale

class PreparingOrdersActivity : AppCompatActivity() {

    private val auth = FirebaseAuth.getInstance()
    private val db = FirebaseFirestore.getInstance()
    private val functions = FirebaseFunctions.getInstance("asia-south1")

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
        setContentView(R.layout.activity_preparing_orders)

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
            findViewById(R.id.preparingOrdersContainer)

        subtitleText =
            findViewById(R.id.preparingOrdersSubtitle)

        messageText =
            findViewById(R.id.preparingOrdersMessage)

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

        subtitleText.text = "Loading preparing orders..."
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
                    subtitleText.text = "Unable to load orders"
                    messageText.text =
                        "Unable to read restaurant orders."
                    return@addOnSuccessListener
                }

                ordersContainer.removeAllViews()

                var preparingCount = 0

                for (entry in orders) {

                    val order = entry as? Map<*, *> ?: continue

                    if (order["orderStatus"] != "preparing") {
                        continue
                    }

                    preparingCount++
                    addOrderCard(order)
                }

                subtitleText.text =
                    "$preparingCount order(s) currently preparing"

                messageText.text =
                    if (preparingCount == 0) {
                        "No orders currently being prepared."
                    } else {
                        "Showing preparing orders from Firebase."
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

            setPadding(
                18.dp(),
                18.dp(),
                18.dp(),
                18.dp()
            )

            setBackgroundColor(
                Color.parseColor("#1D1D1D")
            )
        }

        val cardParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            bottomMargin = 14.dp()
        }

        val orderId =
            order["orderId"] as? String ?: ""

        val total =
            (order["total"] as? Number)?.toDouble() ?: 0.0

        val address =
            order["deliveryAddress"] as? String ?: ""

        val orderTitle = createText(
            "ORDER ${orderId.takeLast(8)}",
            17f,
            "#FDD103",
            true
        )

        val statusText = createText(
            "Status: PREPARING",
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
            "Total: ₹${String.format(Locale.US, "%.2f", total)}",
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


        val readyButton = android.widget.Button(this).apply {

            text = "Mark Ready for Pickup"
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
                markReadyForPickup(orderId, this)
            }
        }


        card.addView(orderTitle)
        card.addView(statusText)
        card.addView(itemsText)
        card.addView(totalText)
        card.addView(addressText)
        card.addView(readyButton)

        ordersContainer.addView(card, cardParams)
    }


    private fun markReadyForPickup(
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
            .setTitle("Ready for Pickup")
            .setMessage(
                "Confirm that this order is prepared and ready for pickup?"
            )
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Confirm") { _, _ ->

                button.isEnabled = false
                button.text = "Updating..."

                val requestData = hashMapOf(
                    "restaurantId" to restaurantId,
                    "orderId" to orderId
                )

                functions
                    .getHttpsCallable("markOrderReadyForPickup")
                    .call(requestData)
                    .addOnSuccessListener { result ->

                        if (isFinishing || isDestroyed) {
                            return@addOnSuccessListener
                        }

                        val response = result.data as? Map<*, *>

                        val updated =
                            response?.get("success") == true &&
                                    response["orderStatus"] == "ready_for_pickup" &&
                                    response["orderId"] == orderId

                        if (updated) {

                            Toast.makeText(
                                this,
                                "Order marked ready for pickup!",
                                Toast.LENGTH_LONG
                            ).show()

                            // Reload orders so the completed
                            // preparation disappears from this screen.
                            loadOrders()

                        } else {

                            button.isEnabled = true
                            button.text = "Mark Ready for Pickup"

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
                        button.text = "Mark Ready for Pickup"

                        Toast.makeText(
                            this,
                            "Unable to update order: ${error.localizedMessage}",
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

            val item = entry as? Map<*, *>
                ?: return@mapNotNull null

            val name =
                item["name"] as? String ?: "Item"

            val quantity =
                (item["quantity"] as? Number)?.toInt() ?: 0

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

            setTextColor(
                Color.parseColor(colorHex)
            )

            setPadding(0, 0, 0, 12.dp())

            if (bold) {
                setTypeface(
                    null,
                    android.graphics.Typeface.BOLD
                )
            }
        }
    }

    private fun Int.dp(): Int =
        (this * resources.displayMetrics.density).toInt()
}
