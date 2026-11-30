package com.revon.revoncustomer.ui

import android.app.Activity
import android.content.Intent
import android.view.View
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import com.revon.revoncustomer.CartActivity
import com.revon.revoncustomer.data.Cart
import com.revon.revoncustomer.data.Dish
import com.revon.revoncustomer.data.Order

/** Puts a past order back in the cart, using only what the server says is orderable now. */
internal object Reorder {
    fun start(activity: Activity, order: Order) {
        val host = activity.findViewById<View>(android.R.id.content)
        val ref = FirebaseFirestore.getInstance().collection("restaurants").document(order.restaurantId.ifBlank { "unknown" })
        val bar = host.snack("Checking what is available…")
        ref.get(Source.SERVER).addOnSuccessListener { restaurant ->
            if (restaurant.getBoolean("isOpen") != true || restaurant.getBoolean("isApproved") != true) {
                bar.dismiss()
                host.snack("${order.restaurantName} is closed right now.")
                return@addOnSuccessListener
            }
            ref.collection("menuItems").get(Source.SERVER).addOnSuccessListener { menu ->
                bar.dismiss()
                if (activity.isFinishing || activity.isDestroyed) return@addOnSuccessListener
                val name = restaurant.getString("name") ?: order.restaurantName
                val byId = menu.documents.mapNotNull { Dish.from(it.id, order.restaurantId, name, it.data.orEmpty()) }.associateBy { it.id }
                val lines = order.lines.mapNotNull { line -> byId[line.itemId]?.takeIf { it.maxQuantity > 0 }?.let { it to line.quantity.coerceIn(1, it.maxQuantity) } }
                if (lines.isEmpty()) {
                    host.snack("None of these dishes can be ordered right now.")
                    return@addOnSuccessListener
                }
                val missing = order.lines.size - lines.size
                fun fill() {
                    Cart.clear(activity)
                    lines.forEach { (dish, quantity) -> Cart.setQuantity(activity, dish, quantity) }
                    activity.startActivity(Intent(activity, CartActivity::class.java).apply {
                        if (missing > 0) putExtra("notice", "$missing dish${if (missing == 1) " is" else "es are"} no longer available.")
                    })
                }
                if (Cart.current.items.isEmpty()) fill() else MaterialAlertDialogBuilder(activity)
                    .setTitle("Replace your cart?")
                    .setMessage("Reordering will replace the dishes in your cart.")
                    .setNegativeButton("Keep cart", null)
                    .setPositiveButton("Replace") { _, _ -> fill() }.show()
            }.addOnFailureListener { bar.dismiss(); host.snack("The menu could not be checked. Please try again.") }
        }.addOnFailureListener { bar.dismiss(); host.snack("The restaurant could not be checked. Please try again.") }
    }
}
