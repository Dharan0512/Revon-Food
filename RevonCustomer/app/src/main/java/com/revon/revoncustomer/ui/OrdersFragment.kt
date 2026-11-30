package com.revon.revoncustomer.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.chip.Chip
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.revon.revoncustomer.HomeActivity
import com.revon.revoncustomer.OrderDetailsActivity
import com.revon.revoncustomer.R
import com.revon.revoncustomer.data.Money
import com.revon.revoncustomer.data.Order
import com.revon.revoncustomer.data.OrderStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal fun orderDate(ms: Long?): String =
    ms?.let { SimpleDateFormat("d MMM yyyy, h:mm a", Locale.getDefault()).format(Date(it)) } ?: "Just now"

internal fun TextView.bindStatus(status: OrderStatus) {
    text = status.title
    val (background, color) = when (status) {
        OrderStatus.DELIVERED -> R.drawable.bg_badge_success to R.color.revon_success
        OrderStatus.CANCELLED, OrderStatus.REJECTED -> R.drawable.bg_badge_error to R.color.revon_error
        else -> R.drawable.bg_badge_yellow to R.color.revon_ink
    }
    setBackgroundResource(background)
    setTextColor(context.color(color))
}

internal fun openOrder(context: Context, id: String) =
    context.startActivity(Intent(context, OrderDetailsActivity::class.java).putExtra("orderId", id))

/** Loading blocks for list screens. */
internal fun LinearLayout.fillSkeleton(rows: Int, heightDp: Int) {
    if (childCount > 0) return
    repeat(rows) {
        addView(SkeletonView(context), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, context.dp(heightDp))
            .apply { topMargin = context.dp(12) })
    }
}

/** Two or more pill tabs above a list. */
internal fun LinearLayout.pillTabs(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    removeAllViews()
    labels.forEachIndexed { i, label ->
        addView((LayoutInflater.from(context).inflate(R.layout.view_chip, this, false) as Chip).apply {
            text = label
            isChecked = i == selected
            setOnClickListener { onSelect(i) }
        })
    }
}

class OrderAdapter(private val onAction: (Order) -> Unit) : ListAdapter<Order, OrderAdapter.Holder>(
    object : DiffUtil.ItemCallback<Order>() {
        override fun areItemsTheSame(a: Order, b: Order) = a.id == b.id
        override fun areContentsTheSame(a: Order, b: Order) = a == b
    }
) {
    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val restaurant: TextView = view.findViewById(R.id.orderRestaurant)
        val status: TextView = view.findViewById(R.id.orderStatus)
        val date: TextView = view.findViewById(R.id.orderDate)
        val progress: LinearProgressIndicator = view.findViewById(R.id.orderProgress)
        val items: TextView = view.findViewById(R.id.orderItems)
        val total: TextView = view.findViewById(R.id.orderTotal)
        val action: TextView = view.findViewById(R.id.orderAction)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder(
        LayoutInflater.from(parent.context).inflate(R.layout.item_order, parent, false)
    )

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val order = getItem(position)
        holder.restaurant.text = order.restaurantName
        holder.status.bindStatus(order.status)
        holder.date.text = "${orderDate(order.createdAtMs)}  •  #${order.shortId}"
        holder.progress.show(order.status.isActive && order.status.step >= 0)
        holder.progress.setProgressCompat(order.status.step.coerceAtLeast(0), animationsOn)
        holder.items.text = order.itemsText.ifBlank { "Items unavailable" }
        holder.total.text = Money.rupees(order.total)
        holder.action.text = if (order.status.isActive) "Track" else "Reorder"
        holder.action.contentDescription =
            if (order.status.isActive) "Track order from ${order.restaurantName}" else "Reorder from ${order.restaurantName}"
        holder.action.setOnClickListener {
            if (order.status.isActive) openOrder(it.context, order.id) else onAction(order)
        }
        holder.itemView.setOnClickListener { openOrder(it.context, order.id) }
    }
}

class OrdersFragment : Fragment(R.layout.fragment_list), HomeActivity.Tab {
    private val home get() = requireActivity() as HomeActivity
    private val adapter = OrderAdapter { Reorder.start(requireActivity(), it) }
    private var tab = 0
    private var chosen = false

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        view.findViewById<TextView>(R.id.listTitle).apply { text = "Your orders"; heading(this) }
        view.findViewById<RecyclerView>(R.id.listRecycler).apply {
            layoutManager = GridLayoutManager(context, columns(context).coerceAtMost(2))
            adapter = this@OrdersFragment.adapter
        }
        view.findViewById<LinearLayout>(R.id.listSkeleton).fillSkeleton(4, 170)
        home.catalog.orders.observe(viewLifecycleOwner) { render() }
        home.catalog.ordersError.observe(viewLifecycleOwner) { render() }
    }

    override fun scrollToTop() { view?.findViewById<RecyclerView>(R.id.listRecycler)?.smoothScrollToPosition(0) }

    private fun render() {
        val root = view ?: return
        val orders = home.catalog.orders.value
        val error = home.catalog.ordersError.value
        val state = root.findViewById<StateView>(R.id.listState)
        root.findViewById<View>(R.id.listSkeleton).show(orders == null && error == null)
        val active = orders.orEmpty().filter { it.status.isActive }
        val past = orders.orEmpty().filterNot { it.status.isActive }
        if (!chosen && orders != null) tab = if (active.isEmpty() && past.isNotEmpty()) 1 else 0
        root.findViewById<LinearLayout>(R.id.listTabs).pillTabs(
            listOf("Active" + if (active.isEmpty()) "" else " (${active.size})", "Past"), tab
        ) { tab = it; chosen = true; render() }
        val shown = if (tab == 0) active else past
        adapter.submitList(shown)
        val message = orders == null && error != null || orders != null && shown.isEmpty()
        state.show(message)
        if (!message) return
        if (orders == null) state.set(R.drawable.art_offline, "Orders could not load", error.orEmpty(), "Try again") { home.catalog.startOrders() }
        else if (tab == 0) state.set(R.drawable.art_empty_orders, "No active orders", "When you order, you can follow it here.", "Find food") { home.openTab(R.id.navHome) }
        else state.set(R.drawable.art_empty_orders, "No past orders yet", "Your order history will appear here.", "Find food") { home.openTab(R.id.navHome) }
    }
}
