package com.revon.revondeliverypartner

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.ViewGroup
import android.widget.*
import androidx.appcompat.app.AppCompatActivity

class RiderOrdersActivity : AppCompatActivity() {
    private lateinit var list: LinearLayout
    private lateinit var note: TextView
    private var history = false
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        history = intent.getBooleanExtra("history", false)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(20, 24, 20, 16); setBackgroundColor(Color.rgb(10,10,10)) }
        root.addView(TextView(this).apply { text = if (history) "DELIVERY HISTORY" else "MY DELIVERIES"; textSize = 25f; setTextColor(Color.rgb(253,209,3)) })
        val refresh = Button(this).apply { text = "REFRESH"; setOnClickListener { load() } }
        root.addView(refresh)
        note = TextView(this).apply { setTextColor(Color.WHITE); text = "Loading..." }
        root.addView(note)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(ScrollView(this).apply { addView(list) }, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        load()
    }
    private fun load() {
        note.text = "Loading orders..."; list.removeAllViews()
        RiderApi.call("getMyDeliveryOrders").addOnSuccessListener { result ->
            val rows = RiderApi.rows(RiderApi.map(result.data)["orders"])
                .filter { (RiderApi.str(it,"deliveryStatus") == "delivered") == history }
            note.text = if (rows.isEmpty()) "No ${if (history) "completed" else "active"} deliveries" else "${rows.size} deliveries"
            rows.forEach { order ->
                val id = RiderApi.str(order, "orderId")
                val label = "${RiderApi.str(order, "restaurantName")}\n${RiderApi.str(order, "deliveryStatus").replace('_',' ').uppercase()}\n${RiderApi.str(order, "itemCount")} items"
                list.addView(Button(this).apply {
                    text = label; isAllCaps = false
                    setOnClickListener { startActivity(Intent(this@RiderOrdersActivity, RiderOrderDetailActivity::class.java).putExtra("orderId", id)) }
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
        }.addOnFailureListener { note.text = "Unable to load orders: ${it.localizedMessage}" }
    }
    override fun onResume() { super.onResume(); if (::list.isInitialized) load() }
}
