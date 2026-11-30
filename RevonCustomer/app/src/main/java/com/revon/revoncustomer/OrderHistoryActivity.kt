
package com.revon.revoncustomer

import android.graphics.Color
import android.os.Bundle
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import java.text.SimpleDateFormat
import java.util.Locale
import android.content.Intent

class OrderHistoryActivity : AppCompatActivity() {

    private val auth = FirebaseAuth.getInstance()
    private val db = FirebaseFirestore.getInstance()

    private lateinit var statusText: TextView
    private lateinit var ordersContainer: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge()
        setContentView(R.layout.activity_order_history)

        val root = findViewById<LinearLayout>(R.id.orderHistoryRoot)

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

        statusText = findViewById(R.id.ordersStatusText)
        ordersContainer = findViewById(R.id.ordersContainer)

        findViewById<TextView>(R.id.ordersBackButton)
            .setOnClickListener { finish() }

        loadOrders()
    }

    private fun loadOrders() {

        val user = auth.currentUser

        if (user == null) {
            statusText.text = "Please sign in to view your orders."
            return
        }

        statusText.text = "Loading your orders..."
        ordersContainer.removeAllViews()

        db.collection("orders")
            .whereEqualTo("customerId", user.uid)
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .get()
            .addOnSuccessListener { documents ->

                ordersContainer.removeAllViews()

                if (documents.isEmpty) {
                    statusText.text = "You haven't placed any orders yet."
                    return@addOnSuccessListener
                }

                statusText.text =
                    "${documents.size()} order(s) found"

                for (document in documents) {

                    val restaurantName =
                        document.getString("restaurantName")
                            ?: "Restaurant"

                    val orderStatus =
                        document.getString("orderStatus")
                            ?: "unknown"

                    val paymentMethod =
                        document.getString("paymentMethod")
                            ?: "Unknown"

                    val total =
                        document.getDouble("total") ?: 0.0

                    val createdAt =
                        document.getTimestamp("createdAt")?.toDate()

                    val dateText = if (createdAt != null) {
                        SimpleDateFormat(
                            "dd MMM yyyy, hh:mm a",
                            Locale.getDefault()
                        ).format(createdAt)
                    } else {
                        "Date unavailable"
                    }

                    val itemLines =
                        (document.get("items") as? List<*>)
                            ?.mapNotNull { item ->
                                val map = item as? Map<*, *>
                                    ?: return@mapNotNull null

                                val name =
                                    map["name"] as? String ?: "Item"

                                val quantity =
                                    (map["quantity"] as? Number)
                                        ?.toInt() ?: 0

                                "$name × $quantity"
                            }
                            ?.joinToString("\n")
                            ?: "Items unavailable"

                    val card = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(18, 18, 18, 18)
                        setBackgroundColor(Color.rgb(255, 248, 214))

                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        ).apply {
                            bottomMargin = 16
                        }
                    }


                    card.isClickable = true
                    card.isFocusable = true

                    card.setOnClickListener {
                        val intent = Intent(
                            this,
                            OrderDetailsActivity::class.java
                        )

                        intent.putExtra("orderId", document.id)

                        startActivity(intent)
                    }


                    fun addLine(
                        value: String,
                        size: Float = 15f,
                        bold: Boolean = false
                    ) {
                        val textView = TextView(this).apply {
                            text = value
                            textSize = size
                            setTextColor(Color.BLACK)

                            if (bold) {
                                setTypeface(
                                    null,
                                    android.graphics.Typeface.BOLD
                                )
                            }

                            setPadding(0, 5, 0, 5)
                        }

                        card.addView(textView)
                    }

                    addLine(restaurantName, 19f, true)
                    addLine(dateText, 13f)
                    addLine("Status: $orderStatus", 15f, true)
                    addLine(itemLines)
                    addLine(
                        "Total: ₹${String.format(Locale.US, "%.2f", total)}",
                        17f,
                        true
                    )
                    addLine("Payment: $paymentMethod", 14f)
                    addLine("Order ID: ${document.id}", 11f)

                    ordersContainer.addView(card)
                }
            }
            .addOnFailureListener { error ->

                statusText.text =
                    "Unable to load orders: " +
                            (error.localizedMessage ?: "Unknown error")
            }
    }
}
