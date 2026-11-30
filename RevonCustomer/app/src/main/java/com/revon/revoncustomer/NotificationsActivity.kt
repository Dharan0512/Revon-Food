package com.revon.revoncustomer

import android.os.Bundle
import android.text.format.DateUtils
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.lifecycle.ViewModelProvider
import com.revon.revoncustomer.data.CatalogViewModel
import com.revon.revoncustomer.data.OrderStatus
import com.revon.revoncustomer.ui.RevonActivity
import com.revon.revoncustomer.ui.StateView
import com.revon.revoncustomer.ui.applyInsets
import com.revon.revoncustomer.ui.comfortableWidth
import com.revon.revoncustomer.ui.fillSkeleton
import com.revon.revoncustomer.ui.heading
import com.revon.revoncustomer.ui.openOrder
import com.revon.revoncustomer.ui.sheetRow

/** The latest update of each real order, newest first. */
class NotificationsActivity : RevonActivity() {
    private lateinit var model: CatalogViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_simple)
        findViewById<View>(R.id.simpleContent).comfortableWidth()
        applyInsets(findViewById(R.id.screenHeader), findViewById(R.id.simpleContent))
        findViewById<TextView>(R.id.screenTitle).apply { text = "Notifications"; heading(this) }
        findViewById<View>(R.id.screenBack).setOnClickListener { finish() }
        model = ViewModelProvider(this)[CatalogViewModel::class.java]
        model.orders.observe(this) { render() }
        model.ordersError.observe(this) { render() }
    }

    override fun onStart() {
        super.onStart()
        model.startOrders()
    }

    override fun onStop() {
        model.stop()
        super.onStop()
    }

    private fun render() {
        val content = findViewById<LinearLayout>(R.id.simpleContent)
        content.removeAllViews()
        val orders = model.orders.value
        val error = model.ordersError.value
        when {
            orders == null && error == null -> content.fillSkeleton(5, 64)
            orders == null -> content.addView(StateView(this).apply {
                set(R.drawable.art_offline, "Updates could not load", error.orEmpty(), "Try again") { model.startOrders() }
            })
            orders.isEmpty() -> content.addView(StateView(this).apply {
                set(R.drawable.art_empty_orders, "No notifications yet", "Updates about your orders will appear here.")
            })
            else -> orders.sortedByDescending { it.updatedAtMs ?: it.createdAtMs ?: 0 }.take(40).forEach { order ->
                val icon = when (order.status) {
                    OrderStatus.DELIVERED -> R.drawable.ic_check
                    OrderStatus.CANCELLED, OrderStatus.REJECTED -> R.drawable.ic_close
                    OrderStatus.ON_THE_WAY, OrderStatus.PICKED_UP -> R.drawable.ic_rider
                    OrderStatus.PREPARING -> R.drawable.ic_pot
                    else -> R.drawable.ic_receipt
                }
                val time = (order.updatedAtMs ?: order.createdAtMs)?.let {
                    DateUtils.getRelativeTimeSpanString(it, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
                } ?: ""
                content.addView(sheetRow(this, icon, "${order.status.title}  ·  ${order.restaurantName}",
                    "${order.status.message}\n$time") { openOrder(this, order.id) })
            }
        }
    }
}
