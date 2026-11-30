package com.revon.revoncustomer.ui

import android.content.Intent
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.revon.revoncustomer.CartActivity
import com.revon.revoncustomer.R
import com.revon.revoncustomer.data.Cart
import com.revon.revoncustomer.data.Money

/** The floating cart summary, the same on every browsing screen. */
internal fun AppCompatActivity.bindCartBar() {
    val bar = findViewById<View>(R.id.cartBar)
    val count = findViewById<TextView>(R.id.cartBarCount)
    var shown = -1
    Cart.state.observe(this) { cart ->
        val visible = cart.count > 0
        if (visible && bar.visibility != View.VISIBLE && animationsOn) {
            bar.alpha = 0f
            bar.translationY = dp(24).toFloat()
            bar.animate().alpha(1f).translationY(0f).setDuration(220).start()
        }
        bar.show(visible)
        count.text = cart.count.toString()
        findViewById<TextView>(R.id.cartBarTotal).text = Money.rupees(cart.total)
        findViewById<TextView>(R.id.cartBarName).text = cart.restaurantName.ifBlank { "Your cart" }
        bar.contentDescription = "View cart, ${cart.count} items, ${Money.rupees(cart.total)}"
        if (shown >= 0 && shown != cart.count) count.pulse()
        shown = cart.count
    }
    bar.setOnClickListener { startActivity(Intent(this, CartActivity::class.java)) }
}
