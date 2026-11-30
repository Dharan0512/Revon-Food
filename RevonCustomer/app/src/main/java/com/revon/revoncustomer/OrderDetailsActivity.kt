package com.revon.revoncustomer

import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.functions.FirebaseFunctions
import com.revon.revoncustomer.data.Money
import com.revon.revoncustomer.data.Order
import com.revon.revoncustomer.data.OrderStatus
import com.revon.revoncustomer.ui.Reorder
import com.revon.revoncustomer.ui.RevonActivity
import com.revon.revoncustomer.ui.StateView
import com.revon.revoncustomer.ui.TimelineView
import com.revon.revoncustomer.ui.applyInsets
import com.revon.revoncustomer.ui.comfortableWidth
import com.revon.revoncustomer.ui.billDivider
import com.revon.revoncustomer.ui.billLine
import com.revon.revoncustomer.ui.fillSkeleton
import com.revon.revoncustomer.ui.friendly
import com.revon.revoncustomer.ui.heading
import com.revon.revoncustomer.ui.orderDate
import com.revon.revoncustomer.ui.show
import com.revon.revoncustomer.ui.snack
import java.util.Locale

/** Live order tracking, delivery code and cancellation. */
class OrderDetailsActivity : RevonActivity() {

    private val auth = FirebaseAuth.getInstance()
    private val db = FirebaseFirestore.getInstance()
    private val functions = FirebaseFunctions.getInstance("asia-south1")

    private lateinit var timeline: TimelineView
    private lateinit var otpContainer: View
    private lateinit var otpCodeText: TextView
    private lateinit var otpMessageText: TextView
    private lateinit var otpButton: MaterialButton
    private lateinit var cancelButton: MaterialButton

    private var orderListener: ListenerRegistration? = null
    private var currentOrderId: String? = null
    private var order: Order? = null
    private var isOutForDelivery = false
    private var otpRequestInProgress = false
    private var cancellationInProgress = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_order_details)
        findViewById<View>(R.id.orderDetailsRoot).comfortableWidth()
        applyInsets(findViewById(R.id.screenHeader), findViewById(R.id.orderDetailsRoot))
        findViewById<TextView>(R.id.screenTitle).apply { text = "Your order"; heading(this) }
        heading(findViewById(R.id.orderAddressTitle))
        heading(findViewById(R.id.orderDetailsRestaurantName))
        findViewById<View>(R.id.screenBack).setOnClickListener { finish() }
        findViewById<LinearLayout>(R.id.orderSkeleton).fillSkeleton(3, 150)
        timeline = TimelineView(this)
        findViewById<LinearLayout>(R.id.orderTrackingContainer).addView(timeline)
        otpContainer = findViewById(R.id.orderDeliveryOtpContainer)
        otpCodeText = findViewById(R.id.orderDeliveryOtpCode)
        otpMessageText = findViewById(R.id.orderDeliveryOtpMessage)
        otpButton = findViewById(R.id.orderOtpButton)
        otpButton.setOnClickListener { requestDeliveryOtp() }
        cancelButton = findViewById(R.id.orderCancel)
        cancelButton.setOnClickListener { confirmCancellation() }
        findViewById<View>(R.id.orderReorder).setOnClickListener { order?.let { Reorder.start(this, it) } }

        val orderId = intent.getStringExtra("orderId")
        if (orderId.isNullOrBlank()) {
            showProblem("Order not found", "Go back and choose the order again.")
            return
        }
        currentOrderId = orderId
        observeOrder(orderId)
    }

    override fun onDestroy() {
        orderListener?.remove()
        super.onDestroy()
    }

    private fun showProblem(title: String, message: String) {
        findViewById<View>(R.id.orderSkeleton).show(false)
        findViewById<View>(R.id.orderContent).show(false)
        findViewById<StateView>(R.id.orderState).apply {
            show(true)
            set(R.drawable.art_empty_orders, title, message)
        }
    }

    private fun observeOrder(orderId: String) {
        val user = auth.currentUser
        if (user == null) {
            showProblem("Please sign in", "Sign in to view this order.")
            return
        }
        orderListener = db.collection("orders").document(orderId).addSnapshotListener { document, error ->
            if (error != null) {
                // Keep what is on screen; the next update will replace it.
                if (order == null) showProblem("This order could not load", error.friendly())
                return@addSnapshotListener
            }
            if (document == null || !document.exists()) {
                showProblem("Order not found", "This order is no longer available.")
                return@addSnapshotListener
            }
            // Additional client-side check; Security Rules enforce access on the server.
            if (document.getString("customerId") != user.uid) {
                showProblem("Access denied", "This order belongs to another account.")
                return@addSnapshotListener
            }
            render(Order.from(document.id, document.data.orEmpty(),
                document.getTimestamp("createdAt")?.toDate()?.time, document.getTimestamp("updatedAt")?.toDate()?.time))
        }
    }

    private fun render(current: Order) {
        order = current
        val status = current.status
        findViewById<View>(R.id.orderSkeleton).show(false)
        findViewById<View>(R.id.orderState).show(false)
        findViewById<View>(R.id.orderContent).show(true)
        findViewById<TextView>(R.id.orderDetailsOrderStatus).text = when (status) {
            OrderStatus.CANCELLED -> "Order cancelled"
            OrderStatus.REJECTED -> "Order not accepted"
            else -> status.title
        }
        findViewById<TextView>(R.id.orderDetailsStatusText).text =
            if (status == OrderStatus.REJECTED && current.rejectionReason.isNotBlank()) "Reason: ${current.rejectionReason}. You have not been charged."
            else if (!status.isActive && status != OrderStatus.DELIVERED) "${status.message}. You have not been charged."
            else status.message
        findViewById<ImageView>(R.id.orderHeroIcon).setImageResource(
            when (status) {
                OrderStatus.PLACED -> R.drawable.ic_receipt
                OrderStatus.ACCEPTED -> R.drawable.ic_store
                OrderStatus.PREPARING -> R.drawable.ic_pot
                OrderStatus.READY -> R.drawable.ic_bag
                OrderStatus.PICKED_UP, OrderStatus.ON_THE_WAY -> R.drawable.ic_rider
                OrderStatus.DELIVERED -> R.drawable.ic_check
                OrderStatus.CANCELLED, OrderStatus.REJECTED -> R.drawable.ic_close
                OrderStatus.UNKNOWN -> R.drawable.ic_clock
            }
        )
        val tracking = findViewById<View>(R.id.orderTrackingContainer)
        tracking.show(status.step >= 0)
        if (status.step >= 0) timeline.bind(status)
        updateCancellationButton(status)
        updateOtpSection(status)
        findViewById<View>(R.id.orderReorder).show(!status.isActive)

        findViewById<TextView>(R.id.orderDetailsRestaurantName).text = current.restaurantName
        findViewById<TextView>(R.id.orderDetailsDate).text = orderDate(current.createdAtMs)
        val items = findViewById<LinearLayout>(R.id.orderDetailsItemsContainer)
        items.removeAllViews()
        current.lines.forEach { items.billLine("${it.quantity} × ${it.name}", it.lineTotal?.let(Money::rupees).orEmpty()) }
        val bill = findViewById<LinearLayout>(R.id.orderBill)
        bill.removeAllViews()
        current.subtotal?.let { bill.billLine("Item total", Money.rupees(it)) }
        current.deliveryFee?.let {
            val distance = current.distanceMeters?.let { m -> String.format(Locale.US, " (%.1f km)", m / 1000.0) }.orEmpty()
            bill.billLine("Delivery fee$distance", Money.rupees(it))
        }
        current.platformFee?.takeIf { it > 0 }?.let { bill.billLine("Platform fee", Money.rupees(it)) }
        if (bill.childCount > 0) bill.billDivider()
        bill.billLine("Total", Money.rupees(current.total), strong = true)
        val method = if (current.paymentMethod.equals("COD", true)) "Cash on delivery" else current.paymentMethod
        // "Pending" would be wrong for an order that will never be paid.
        val ended = status == OrderStatus.CANCELLED || status == OrderStatus.REJECTED
        if (method.isNotBlank() && !ended) bill.billLine("Payment", "$method · ${current.paymentStatus.replaceFirstChar { it.uppercase() }}")
        findViewById<TextView>(R.id.orderDetailsAddress).text = current.address.ifBlank { "Address unavailable" }
        findViewById<TextView>(R.id.orderDetailsOrderId).text = "Order ID: ${current.id}"
    }

    private fun updateCancellationButton(status: OrderStatus) {
        cancelButton.show(status.canCancel)
        cancelButton.isEnabled = !cancellationInProgress
        cancelButton.text = if (cancellationInProgress) "Cancelling…" else "Cancel order"
    }

    private fun confirmCancellation() {
        if (cancellationInProgress || cancelButton.visibility != View.VISIBLE) return
        MaterialAlertDialogBuilder(this)
            .setTitle("Cancel this order?")
            .setMessage("This cannot be undone. You can cancel only before the restaurant starts preparing your food.")
            .setNegativeButton("Keep order", null)
            .setPositiveButton("Cancel order") { _, _ -> cancelOrder() }
            .show()
    }

    private fun cancelOrder() {
        val orderId = currentOrderId ?: return
        if (cancellationInProgress || auth.currentUser == null) return
        cancellationInProgress = true
        order?.let { updateCancellationButton(it.status) }
        functions.getHttpsCallable("cancelCustomerOrder").call(mapOf("orderId" to orderId))
            .addOnCompleteListener { task ->
                cancellationInProgress = false
                if (isFinishing || isDestroyed || currentOrderId != orderId) return@addOnCompleteListener
                if (task.isSuccessful) {
                    cancelButton.show(false)
                    cancelButton.snack("Order cancelled.")
                } else {
                    cancelButton.snack("Not cancelled. ${task.exception?.localizedMessage ?: "Please try again."}")
                    // The live listener decides whether cancelling is still possible.
                    order?.let { updateCancellationButton(it.status) }
                }
            }
    }

    private fun updateOtpSection(status: OrderStatus) {
        if (status != OrderStatus.ON_THE_WAY) {
            isOutForDelivery = false
            otpContainer.show(false)
            otpCodeText.text = "••••••"
            return
        }
        if (!isOutForDelivery) {
            otpCodeText.text = "••••••"
            otpMessageText.text = "Get your code when the rider arrives. Share it only after you receive your food."
        }
        isOutForDelivery = true
        otpContainer.show(true)
    }

    private fun requestDeliveryOtp() {
        val orderId = currentOrderId ?: return
        if (!isOutForDelivery || otpRequestInProgress) return
        if (auth.currentUser == null) {
            otpMessageText.text = "Please sign in to get your code."
            return
        }
        otpRequestInProgress = true
        otpButton.isEnabled = false
        otpMessageText.text = "Creating your secure code…"
        functions.getHttpsCallable("requestDeliveryOtp").call(mapOf("orderId" to orderId))
            .addOnCompleteListener { task ->
                otpRequestInProgress = false
                otpButton.isEnabled = true
                if (isFinishing || isDestroyed || !isOutForDelivery || currentOrderId != orderId) return@addOnCompleteListener
                if (!task.isSuccessful) {
                    otpMessageText.text = "Could not get your code. ${task.exception?.localizedMessage ?: "Please try again."}"
                    return@addOnCompleteListener
                }
                val otp = (task.result?.data as? Map<*, *>)?.get("otp") as? String
                if (otp == null || !Regex("^[0-9]{6}$").matches(otp)) {
                    otpMessageText.text = "The code was not valid. Please try again."
                    return@addOnCompleteListener
                }
                otpCodeText.text = otp
                otpCodeText.contentDescription = otp.toList().joinToString(" ")
                otpMessageText.text = "Share this only after you receive your food. It expires in 30 minutes."
                otpButton.text = "Get a new code"
            }
    }
}
