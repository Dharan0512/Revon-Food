
package com.revon.revoncustomer

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.util.Locale
import android.content.Intent
import androidx.activity.result.contract.ActivityResultContracts

class CartActivity : AppCompatActivity() {

    private lateinit var cartItemsContainer: LinearLayout
    private lateinit var cartTotalText: TextView
    private lateinit var checkoutButton: Button

    private data class CartItem(
        val id: String,
        val name: String,
        val price: Double,
        var quantity: Int
    )

    private val cartItems = mutableListOf<CartItem>()


    private val checkoutLauncher =
        registerForActivityResult(
            ActivityResultContracts.StartActivityForResult()
        ) { result ->

            if (result.resultCode == RESULT_OK) {

                cartItems.clear()

                CartStorage.clear(this)

                renderCart()

                Toast.makeText(
                    this,
                    "Order placed. Cart cleared.",
                    Toast.LENGTH_SHORT
                ).show()

                returnUpdatedCart()
            }
        }


    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge()
        setContentView(R.layout.activity_cart)

        ViewCompat.setOnApplyWindowInsetsListener(
            findViewById(R.id.cartRoot)
        ) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars()
            )
            view.setPadding(
                bars.left, bars.top, bars.right, bars.bottom
            )
            insets
        }

        cartItemsContainer = findViewById(R.id.cartItemsContainer)
        cartTotalText = findViewById(R.id.cartTotalText)
        checkoutButton = findViewById(R.id.checkoutButton)

        findViewById<TextView>(R.id.cartBackButton)
            .setOnClickListener { returnUpdatedCart() }

        val ids = intent.getStringArrayListExtra("itemIds")
            ?: arrayListOf()

        val names = intent.getStringArrayListExtra("itemNames")
            ?: arrayListOf()

        val prices = intent.getDoubleArrayExtra("itemPrices")
            ?: doubleArrayOf()

        val quantities = intent.getIntArrayExtra("itemQuantities")
            ?: intArrayOf()

        val count = minOf(
            ids.size, names.size, prices.size, quantities.size
        )

        for (index in 0 until count) {
            if (quantities[index] > 0) {
                cartItems.add(
                    CartItem(
                        ids[index],
                        names[index],
                        prices[index],
                        quantities[index]
                    )
                )
            }
        }

        checkoutButton.setOnClickListener {

            // Save the latest quantities before opening checkout.
            val restaurantId = CartStorage.getRestaurantId(this)

            if (restaurantId.isNullOrBlank()) {
                Toast.makeText(
                    this,
                    "Restaurant information missing",
                    Toast.LENGTH_SHORT
                ).show()
                return@setOnClickListener
            }

            val savedItems = cartItems.map {
                CartStorage.Item(
                    id = it.id,
                    name = it.name,
                    price = it.price,
                    quantity = it.quantity
                )
            }

            CartStorage.save(this, restaurantId, savedItems)

            val intent = Intent(this, CheckoutActivity::class.java)
            checkoutLauncher.launch(intent)
        }

        renderCart()

        onBackPressedDispatcher.addCallback(this,
            object : androidx.activity.OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    returnUpdatedCart()
                }
            }
        )
    }

    private fun renderCart() {
        cartItemsContainer.removeAllViews()

        for (item in cartItems) {

            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(16.dp(), 16.dp(), 16.dp(), 16.dp())
                setBackgroundColor(Color.rgb(247, 247, 247))
            }

            val title = TextView(this).apply {
                text = item.name
                textSize = 18f
                setTextColor(Color.BLACK)
                setTypeface(null, Typeface.BOLD)
            }

            val price = TextView(this).apply {
                text = "₹${money(item.price)} each"
                textSize = 15f
                setTextColor(Color.DKGRAY)
            }

            val quantityRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }

            val minusButton = Button(this).apply {
                text = "−"
                backgroundTintList =
                    ColorStateList.valueOf(Color.LTGRAY)
                setTextColor(Color.BLACK)
            }

            val quantityText = TextView(this).apply {
                text = item.quantity.toString()
                textSize = 20f
                gravity = android.view.Gravity.CENTER
                setTextColor(Color.BLACK)
                minWidth = 60.dp()
            }

            val plusButton = Button(this).apply {
                text = "+"
                backgroundTintList =
                    ColorStateList.valueOf(
                        Color.rgb(253, 209, 3)
                    )
                setTextColor(Color.BLACK)
            }

            minusButton.setOnClickListener {
                item.quantity--
                if (item.quantity <= 0) {
                    cartItems.remove(item)
                }
                renderCart()
            }

            plusButton.setOnClickListener {
                item.quantity++
                renderCart()
            }

            quantityRow.addView(minusButton)
            quantityRow.addView(quantityText)
            quantityRow.addView(plusButton)

            card.addView(title)
            card.addView(price)
            card.addView(quantityRow)

            val params = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = 12.dp()
            }

            cartItemsContainer.addView(card, params)
        }

        if (cartItems.isEmpty()) {
            val emptyText = TextView(this).apply {
                text = "Your cart is empty"
                textSize = 17f
                setTextColor(Color.GRAY)
            }
            cartItemsContainer.addView(emptyText)
        }

        val total = cartItems.sumOf {
            it.price * it.quantity
        }

        cartTotalText.text = "Total: ₹${money(total)}"
        checkoutButton.isEnabled = cartItems.isNotEmpty()
    }

    private fun money(value: Double): String {
        return String.format(Locale.US, "%.2f", value)
    }

    private fun Int.dp(): Int {
        return (this * resources.displayMetrics.density).toInt()
    }


    private fun returnUpdatedCart() {

        if (CartStorage.getRestaurantId(this) == null &&
            CartStorage.load(this).isEmpty()
        ) {
            cartItems.clear()
        }

        val result = Intent().apply {
            putStringArrayListExtra(
                "itemIds",
                ArrayList(cartItems.map { it.id })
            )
            putStringArrayListExtra(
                "itemNames",
                ArrayList(cartItems.map { it.name })
            )
            putExtra(
                "itemPrices",
                cartItems.map { it.price }.toDoubleArray()
            )
            putExtra(
                "itemQuantities",
                cartItems.map { it.quantity }.toIntArray()
            )
        }

        setResult(RESULT_OK, result)
        finish()
    }

}
