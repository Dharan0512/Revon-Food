package com.revon.revondeliverypartner

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

class RiderOrderDetailActivity : AppCompatActivity() {
    private lateinit var body: TextView
    private lateinit var action: Button
    private lateinit var secondary: Button
    private lateinit var navigation: Button
    private val id by lazy { intent.getStringExtra("orderId").orEmpty() }
    private var current: Map<*, *> = emptyMap<String, Any>()
    private var details: Map<*, *> = emptyMap<String, Any>()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(20,24,20,20); setBackgroundColor(Color.rgb(10,10,10)) }
        root.addView(TextView(this).apply { text = "REVON DELIVERY"; textSize = 25f; setTextColor(Color.rgb(253,209,3)) })
        body = TextView(this).apply { setTextColor(Color.WHITE); textSize = 16f; setPadding(0,20,0,20) }
        root.addView(body)
        action = Button(this); secondary = Button(this); navigation = Button(this)
        root.addView(action); root.addView(secondary); root.addView(navigation)
        root.addView(Button(this).apply { text = "REFRESH"; setOnClickListener { load() } })
        setContentView(ScrollView(this).apply { addView(root) })
        if (id.isBlank()) { finish(); return }
        load()
    }
    private fun load() {
        body.text = "Loading delivery..."; action.isEnabled = false; secondary.isEnabled = false
        RiderApi.call("getMyDeliveryOrders").addOnSuccessListener { result ->
            current = RiderApi.rows(RiderApi.map(result.data)["orders"]).firstOrNull { RiderApi.str(it,"orderId") == id } ?: emptyMap<String, Any>()
            if (current.isEmpty()) { body.text = "Delivery not found or no longer assigned"; return@addOnSuccessListener }
            RiderApi.call("getRiderDeliveryDetails", mapOf("orderId" to id))
                .addOnSuccessListener { details = RiderApi.map(it.data); render() }
                .addOnFailureListener { details = emptyMap<String, Any>(); render(); Toast.makeText(this, "Delivery address unavailable until backend detail function is deployed", Toast.LENGTH_LONG).show() }
        }.addOnFailureListener { body.text = "Unable to load: ${it.localizedMessage}" }
    }
    private fun render() {
        val state = RiderApi.str(current,"deliveryStatus")
        val restaurant = RiderApi.str(current,"restaurantName")
        val address = RiderApi.str(details,"deliveryAddress")
        val pickup = RiderApi.str(details,"pickupAddress")
        val items = RiderApi.rows(details["items"]).joinToString("\n") { "${RiderApi.str(it,"quantity")} × ${RiderApi.str(it,"name")}" }
        body.text = "Order: $id\nRestaurant: $restaurant\nStatus: ${state.replace('_',' ')}\n\nPICKUP\n${pickup.ifBlank { "Restaurant address not available" }}\n\nDROP\n${address.ifBlank { "Customer address not available" }}\n\nITEMS\n$items\n\nPayment: ${RiderApi.str(details,"paymentMethod")}\nAmount: ${RiderApi.str(details,"total")}"
        action.isEnabled = true; secondary.isEnabled = false
        when (state) {
            "assigned" -> {
                action.text = "CONFIRM FOOD PICKUP"; action.setOnClickListener { confirm("Confirm that you collected the food?", "confirmDeliveryPickup") }
                secondary.isEnabled = true; secondary.text = "UNABLE TO PICK UP"; secondary.setOnClickListener { confirm("Release this delivery for reassignment?", "unableToPickupDelivery") }
            }
            "picked_up" -> { action.text = "START DELIVERY JOURNEY"; action.setOnClickListener { confirm("Start delivery journey?", "startDeliveryJourney") } }
            "out_for_delivery" -> { action.text = "COMPLETE WITH CUSTOMER OTP"; action.setOnClickListener { requestOtp() } }
            else -> { action.text = "NO ACTION AVAILABLE"; action.isEnabled = false }
        }
        navigation.isEnabled = true; navigation.text = if (state == "assigned") "NAVIGATE TO RESTAURANT" else "NAVIGATE TO CUSTOMER"
        navigation.setOnClickListener {
            val target = if (state == "assigned") pickup.ifBlank { restaurant } else address
            if (target.isBlank()) { Toast.makeText(this,"Navigation address unavailable",Toast.LENGTH_SHORT).show(); return@setOnClickListener }
            val uri = Uri.parse("https://www.google.com/maps/dir/?api=1&destination=" + Uri.encode(target))
            startActivity(Intent(Intent.ACTION_VIEW, uri))
        }
    }
    private fun confirm(message: String, function: String) {
        AlertDialog.Builder(this).setMessage(message).setNegativeButton("CANCEL", null).setPositiveButton("CONFIRM") { _, _ ->
            action.isEnabled = false; secondary.isEnabled = false
            RiderApi.call(function, mapOf("orderId" to id)).addOnSuccessListener { load() }
                .addOnFailureListener { Toast.makeText(this, it.localizedMessage, Toast.LENGTH_LONG).show(); load() }
        }.show()
    }
    private fun requestOtp() {
        val field = EditText(this).apply { hint = "6-digit OTP from customer"; inputType = 2; filters = arrayOf(android.text.InputFilter.LengthFilter(6)) }
        AlertDialog.Builder(this).setTitle("Verify customer OTP").setView(field).setNegativeButton("CANCEL", null).setPositiveButton("COMPLETE") { _, _ ->
            val otp = field.text.toString()
            if (!otp.matches(Regex("[0-9]{6}"))) { Toast.makeText(this,"Enter six digits",Toast.LENGTH_SHORT).show(); return@setPositiveButton }
            action.isEnabled = false
            RiderApi.call("completeDeliveryOrder", mapOf("orderId" to id, "otp" to otp)).addOnSuccessListener { Toast.makeText(this,"Delivery completed",Toast.LENGTH_LONG).show(); load() }
                .addOnFailureListener { Toast.makeText(this,it.localizedMessage,Toast.LENGTH_LONG).show(); load() }
        }.show()
    }
}
