package com.revon.revoncustomer

import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import androidx.appcompat.app.AlertDialog
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.functions.FirebaseFunctions
import java.text.SimpleDateFormat
import java.util.Locale

class OrderDetailsActivity : AppCompatActivity() {

    private val auth = FirebaseAuth.getInstance()
    private val db = FirebaseFirestore.getInstance()
    private val functions = FirebaseFunctions.getInstance("asia-south1")

    private lateinit var otpContainer: LinearLayout
    private lateinit var otpCodeText: TextView
    private lateinit var otpMessageText: TextView
    private lateinit var otpButton: Button
    private var currentOrderId: String? = null
    private var isOutForDelivery = false
    private var otpRequestInProgress = false
    private var cancellationInProgress = false
    private lateinit var cancelButton: Button

    private var orderListener: ListenerRegistration? = null

    private lateinit var statusText: TextView
    private lateinit var restaurantNameText: TextView
    private lateinit var orderIdText: TextView
    private lateinit var dateText: TextView
    private lateinit var orderStatusText: TextView
    private lateinit var trackingContainer: LinearLayout
    private lateinit var itemsContainer: LinearLayout
    private lateinit var addressText: TextView
    private lateinit var paymentMethodText: TextView
    private lateinit var paymentStatusText: TextView
    private lateinit var totalText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge()
        setContentView(R.layout.activity_order_details)

        val root = findViewById<LinearLayout>(
            R.id.orderDetailsRoot
        )

        val left = root.paddingLeft
        val top = root.paddingTop
        val right = root.paddingRight
        val bottom = root.paddingBottom

        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars()
            )

            view.setPadding(
                left + bars.left,
                top + bars.top,
                right + bars.right,
                bottom + bars.bottom
            )

            insets
        }

        findViewById<TextView>(
            R.id.orderDetailsBackButton
        ).setOnClickListener {
            finish()
        }

        statusText = findViewById(R.id.orderDetailsStatusText)
        restaurantNameText = findViewById(R.id.orderDetailsRestaurantName)
        orderIdText = findViewById(R.id.orderDetailsOrderId)
        dateText = findViewById(R.id.orderDetailsDate)
        orderStatusText = findViewById(R.id.orderDetailsOrderStatus)
        trackingContainer = findViewById(R.id.orderTrackingContainer)
        itemsContainer = findViewById(R.id.orderDetailsItemsContainer)
        addressText = findViewById(R.id.orderDetailsAddress)
        paymentMethodText = findViewById(R.id.orderDetailsPaymentMethod)
        paymentStatusText = findViewById(R.id.orderDetailsPaymentStatus)
        totalText = findViewById(R.id.orderDetailsTotal)

        otpContainer = findViewById(R.id.orderDeliveryOtpContainer)
        otpCodeText = findViewById(R.id.orderDeliveryOtpCode)
        otpMessageText = findViewById(R.id.orderDeliveryOtpMessage)
        otpContainer.visibility = View.GONE

        otpButton = Button(this).apply {
            text = "Get Delivery OTP"
            setOnClickListener { requestDeliveryOtp() }
        }
        otpContainer.addView(otpButton)

        cancelButton = Button(this).apply {
            text = "Cancel Order"
            visibility = View.GONE
            setOnClickListener { confirmCancellation() }
        }
        root.addView(cancelButton)

        val orderId = intent.getStringExtra("orderId")

        if (orderId.isNullOrBlank()) {
            statusText.text = "Order ID is missing."
            return
        }

        currentOrderId = orderId
        observeOrder(orderId)
    }

    private fun observeOrder(orderId: String) {

        val user = auth.currentUser

        if (user == null) {
            statusText.text = "Please sign in to view this order."
            return
        }

        statusText.text = "Loading order details..."

        orderListener = db.collection("orders")
            .document(orderId)
            .addSnapshotListener { document, error ->

                if (error != null) {
                    statusText.text =
                        "Unable to load order: " +
                                (error.localizedMessage ?: "Unknown error")
                    return@addSnapshotListener
                }

                if (document == null || !document.exists()) {
                    statusText.text = "Order not found."
                    return@addSnapshotListener
                }

                // Additional client-side check.
                // Firestore Security Rules enforce access on the server.
                if (document.getString("customerId") != user.uid) {
                    statusText.text = "Access denied."
                    return@addSnapshotListener
                }

                statusText.text = ""

                restaurantNameText.text =
                    document.getString("restaurantName")
                        ?: "Restaurant"

                orderIdText.text = "Order ID: ${document.id}"

                val createdAt =
                    document.getTimestamp("createdAt")?.toDate()

                dateText.text = if (createdAt != null) {
                    SimpleDateFormat(
                        "dd MMM yyyy, hh:mm a",
                        Locale.getDefault()
                    ).format(createdAt)
                } else {
                    "Date unavailable"
                }

                val orderStatus =
                    document.getString("orderStatus")
                        ?: "unknown"

                orderStatusText.text =
                    "Status: ${orderStatus.replaceFirstChar {
                        it.uppercase()
                    }}"

                renderTracking(orderStatus)
                updateCancellationButton(orderStatus)
                updateOtpSection(orderStatus)

                addressText.text =
                    document.getString("deliveryAddress")
                        ?: "Address unavailable"

                paymentMethodText.text =
                    "Payment Method: " +
                            (document.getString("paymentMethod")
                                ?: "Unknown")

                paymentStatusText.text =
                    "Payment Status: " +
                            (document.getString("paymentStatus")
                                ?: "Unknown")

                val total =
                    document.getDouble("total") ?: 0.0

                totalText.text = String.format(
                    Locale.US,
                    "Total: ₹%.2f",
                    total
                )

                renderItems(
                    document.get("items") as? List<*>
                )
            }
    }

    private fun updateCancellationButton(status: String) {
        cancelButton.visibility = if (status == "placed" || status == "accepted") {
            View.VISIBLE
        } else {
            View.GONE
        }
        cancelButton.isEnabled = !cancellationInProgress
    }

    private fun confirmCancellation() {
        if (cancellationInProgress || cancelButton.visibility != View.VISIBLE) return
        AlertDialog.Builder(this)
            .setTitle("Cancel this order?")
            .setMessage("This action cannot be undone. You can cancel only before food preparation starts.")
            .setNegativeButton("Keep Order", null)
            .setPositiveButton("Cancel Order") { _, _ -> cancelOrder() }
            .show()
    }

    private fun cancelOrder() {
        val orderId = currentOrderId ?: return
        if (cancellationInProgress || auth.currentUser == null) return
        cancellationInProgress = true
        cancelButton.isEnabled = false
        statusText.text = "Cancelling order..."
        functions.getHttpsCallable("cancelCustomerOrder")
            .call(mapOf("orderId" to orderId))
            .addOnCompleteListener { task ->
                cancellationInProgress = false
                if (isFinishing || isDestroyed || currentOrderId != orderId) {
                    return@addOnCompleteListener
                }
                if (task.isSuccessful) {
                    statusText.text = "Order cancelled successfully."
                    cancelButton.visibility = View.GONE
                } else {
                    statusText.text = "Cancellation failed: " +
                            (task.exception?.localizedMessage ?: "Please try again.")
                    // Live Firestore listener will decide whether cancellation remains allowed.
                    db.collection("orders").document(orderId).get()
                        .addOnSuccessListener { snapshot ->
                            if (!isFinishing && !isDestroyed) {
                                updateCancellationButton(snapshot.getString("orderStatus") ?: "")
                            }
                        }
                }
            }
    }

    private fun updateOtpSection(status: String) {
        val available = status == "out_for_delivery"
        if (!available) {
            isOutForDelivery = false
            otpContainer.visibility = View.GONE
            otpCodeText.text = "••••••"
            otpButton.visibility = View.VISIBLE
            otpMessageText.text = "Share this code with the delivery partner only after receiving your food."
            return
        }

        if (!isOutForDelivery) {
            otpCodeText.text = "••••••"
            otpButton.visibility = View.VISIBLE
            otpMessageText.text = "Tap below to generate your delivery OTP. Share it only after receiving your food."
        }
        isOutForDelivery = true
        otpContainer.visibility = View.VISIBLE
    }

    private fun requestDeliveryOtp() {
        val orderId = currentOrderId ?: return
        if (!isOutForDelivery || otpRequestInProgress) return
        if (auth.currentUser == null) {
            otpMessageText.text = "Please sign in to request your OTP."
            return
        }

        otpRequestInProgress = true
        otpButton.isEnabled = false
        otpMessageText.text = "Generating secure delivery OTP..."

        functions.getHttpsCallable("requestDeliveryOtp")
            .call(mapOf("orderId" to orderId))
            .addOnCompleteListener { task ->
                otpRequestInProgress = false
                otpButton.isEnabled = true

                if (isFinishing || isDestroyed || !isOutForDelivery ||
                    currentOrderId != orderId) return@addOnCompleteListener

                if (!task.isSuccessful) {
                    otpMessageText.text = "Could not get OTP: " +
                            (task.exception?.localizedMessage ?: "Please try again.")
                    return@addOnCompleteListener
                }

                val data = task.result?.data as? Map<*, *>
                val otp = data?.get("otp") as? String
                if (otp == null || !Regex("^[0-9]{6}$").matches(otp)) {
                    otpMessageText.text = "Invalid OTP response. Please try again."
                    return@addOnCompleteListener
                }

                otpCodeText.text = otp
                otpMessageText.text =
                    "Share this OTP only after receiving your food. It expires in 30 minutes."
                otpButton.text = "Generate New OTP"
            }
    }

    private fun renderItems(items: List<*>?) {

        itemsContainer.removeAllViews()

        if (items.isNullOrEmpty()) {
            addText(
                itemsContainer,
                "No item details available.",
                15f
            )
            return
        }

        for (entry in items) {

            val item = entry as? Map<*, *> ?: continue

            val name = item["name"] as? String ?: "Item"

            val quantity =
                (item["quantity"] as? Number)?.toInt() ?: 0

            val line = "$name × $quantity"

            addText(
                itemsContainer,
                line,
                16f
            )
        }
    }

    private fun renderTracking(status: String) {

        trackingContainer.removeAllViews()

        val steps = listOf(
            "Order Placed",
            "Restaurant Accepted",
            "Preparing Food",
            "Ready for Pickup",
            "Picked Up",
            "Out for Delivery",
            "Delivered"
        )

        val normalized = status.lowercase(Locale.US)

        val currentStep = when (normalized) {
            "placed" -> 0
            "accepted", "confirmed" -> 1
            "preparing" -> 2
            "ready_for_pickup" -> 3
            "picked_up" -> 4
            "out_for_delivery" -> 5
            "delivered" -> 6
            else -> -1
        }

        if (normalized == "cancelled" ||
            normalized == "canceled"
        ) {
            addText(
                trackingContainer,
                "✕ Order Cancelled",
                17f,
                Color.RED,
                true
            )
            return
        }

        if (currentStep == -1) {
            addText(
                trackingContainer,
                "Current status: $status",
                16f
            )
            return
        }

        steps.forEachIndexed { index, step ->

            val completed = index <= currentStep

            val prefix = if (completed) "✓" else "○"

            val color = if (completed) {
                Color.rgb(20, 130, 65)
            } else {
                Color.GRAY
            }

            addText(
                trackingContainer,
                "$prefix  $step",
                16f,
                color,
                completed
            )
        }
    }

    private fun addText(
        container: LinearLayout,
        value: String,
        size: Float,
        color: Int = Color.BLACK,
        bold: Boolean = false
    ) {
        val textView = TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            setPadding(0, 12, 0, 12)

            if (bold) {
                setTypeface(null, Typeface.BOLD)
            }

            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        container.addView(textView)
    }

    override fun onDestroy() {
        orderListener?.remove()
        super.onDestroy()
    }
}
