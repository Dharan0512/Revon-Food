
package com.revon.revoncustomer

import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.firebase.firestore.FirebaseFirestore
import android.widget.Button
import android.widget.Toast
import android.content.Intent
import androidx.activity.result.contract.ActivityResultContracts

class RestaurantMenuActivity : AppCompatActivity() {

    private lateinit var menuContainer: LinearLayout
    private lateinit var restaurantNameText: TextView

    private val db = FirebaseFirestore.getInstance()
    private val cartItems = mutableMapOf<String, Int>()
    private val cartNames = mutableMapOf<String, String>()
    private val cartPrices = mutableMapOf<String, Double>()

    private val cartLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->

        if (result.resultCode == RESULT_OK) {
            val data = result.data ?: return@registerForActivityResult

            val ids = data.getStringArrayListExtra("itemIds")
                ?: arrayListOf()

            val names = data.getStringArrayListExtra("itemNames")
                ?: arrayListOf()

            val prices = data.getDoubleArrayExtra("itemPrices")
                ?: doubleArrayOf()

            val quantities = data.getIntArrayExtra("itemQuantities")
                ?: intArrayOf()

            cartItems.clear()
            cartNames.clear()
            cartPrices.clear()

            val count = minOf(
                ids.size, names.size, prices.size, quantities.size
            )

            for (index in 0 until count) {
                if (quantities[index] > 0) {
                    cartItems[ids[index]] = quantities[index]
                    cartNames[ids[index]] = names[index]
                    cartPrices[ids[index]] = prices[index]
                }
            }

            saveCart()
            updateCartButton()
            refreshMenuQuantities()
        }
    }


    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge()
        setContentView(R.layout.activity_restaurant_menu)

        ViewCompat.setOnApplyWindowInsetsListener(
            findViewById(R.id.menuRoot)
        ) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars()
            )

            view.setPadding(
                bars.left,
                bars.top,
                bars.right,
                bars.bottom
            )

            insets
        }

        menuContainer = findViewById(R.id.menuContainer)
        restaurantNameText = findViewById(R.id.restaurantNameText)

        findViewById<Button>(R.id.viewCartButton).setOnClickListener {
            openCart()
        }

        findViewById<TextView>(R.id.backButton).setOnClickListener {
            finish()
        }

        val restaurantId = intent.getStringExtra("restaurantId")
        val restaurantName = intent.getStringExtra("restaurantName")

        restaurantNameText.text = restaurantName ?: "Restaurant"

        if (restaurantId.isNullOrBlank()) {
            showStatus("Restaurant information missing")
            return
        }

        restoreCart()
        loadMenu(restaurantId)
    }

    private fun loadMenu(restaurantId: String) {

        showStatus("Loading menu...")

        db.collection("restaurants")
            .document(restaurantId)
            .collection("menuItems")
            .get()
            .addOnSuccessListener { documents ->

                menuContainer.removeAllViews()

                if (documents.isEmpty) {
                    showStatus("No menu items available yet")
                    return@addOnSuccessListener
                }

                for (document in documents) {

                    val name =
                        document.getString("name") ?: "Food Item"

                    val description =
                        document.getString("description") ?: ""

                    val price =
                        document.getDouble("price") ?: 0.0

                    val available =
                        document.getBoolean("isAvailable") ?: false

                    val isVeg =
                        document.getBoolean("isVeg") ?: false

                    val card = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(
                            18.dp(), 18.dp(), 18.dp(), 18.dp()
                        )
                        setBackgroundColor(
                            Color.rgb(247, 247, 247)
                        )
                    }

                    val nameView = TextView(this).apply {
                        text = name
                        textSize = 19f
                        setTextColor(Color.BLACK)
                        setTypeface(null, Typeface.BOLD)
                    }

                    val descriptionView = TextView(this).apply {
                        text = description
                        textSize = 14f
                        setTextColor(Color.DKGRAY)
                    }

                    val priceView = TextView(this).apply {
                        text = "₹${String.format("%.2f", price)}"
                        textSize = 17f
                        setTextColor(Color.BLACK)
                        setTypeface(null, Typeface.BOLD)
                    }

                    val availabilityView = TextView(this).apply {
                        text = (
                                if (isVeg) "Veg" else "Non-veg"
                                ) + " • " + (
                                if (available) "Available"
                                else "Unavailable"
                                )
                        textSize = 13f
                        setTextColor(Color.DKGRAY)
                    }


                    val addButton = Button(this).apply {
                        text = if ((cartItems[document.id] ?: 0) > 0) {
                            "Added (${cartItems[document.id]})"
                        } else {
                            "Add to Cart"
                        }
                        isAllCaps = false
                        setTextColor(Color.BLACK)
                        backgroundTintList =
                            android.content.res.ColorStateList.valueOf(
                                Color.rgb(253, 209, 3)
                            )

                        isEnabled = available

                        setOnClickListener {
                            val itemId = document.id

                            val currentQuantity = cartItems[itemId] ?: 0
                            val newQuantity = currentQuantity + 1

                            cartItems[itemId] = newQuantity
                            updateCartButton()

                            cartNames[itemId] = name
                            cartPrices[itemId] = price

                            saveCart()

                            text = "Added ($newQuantity)"

                            Toast.makeText(
                                this@RestaurantMenuActivity,
                                "$name added to cart",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }


                    card.addView(nameView)
                    card.addView(descriptionView)
                    card.addView(priceView)
                    card.addView(availabilityView)
                    card.addView(addButton)

                    val params = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        bottomMargin = 12.dp()
                    }

                    menuContainer.addView(card, params)
                }

            }
            .addOnFailureListener { error ->

                Log.e(
                    "RevonMenu",
                    "Menu loading failed",
                    error
                )

                showStatus(
                    "Unable to load menu: " +
                            (error.localizedMessage ?: "Unknown error")
                )
            }
    }

    private fun showStatus(message: String) {
        menuContainer.removeAllViews()

        val status = TextView(this).apply {
            text = message
            textSize = 15f
            gravity = android.view.Gravity.CENTER
            setPadding(20.dp(), 24.dp(), 20.dp(), 24.dp())
            setTextColor(Color.DKGRAY)
        }

        menuContainer.addView(status)
    }

    private fun Int.dp(): Int {
        return (this * resources.displayMetrics.density).toInt()
    }


    private fun openCart() {

        val ids = ArrayList<String>()
        val names = ArrayList<String>()
        val prices = ArrayList<Double>()
        val quantities = ArrayList<Int>()

        for ((itemId, quantity) in cartItems) {
            if (quantity > 0) {
                ids.add(itemId)
                names.add(cartNames[itemId] ?: "Food Item")
                prices.add(cartPrices[itemId] ?: 0.0)
                quantities.add(quantity)
            }
        }

        val intent = Intent(this, CartActivity::class.java)

        intent.putStringArrayListExtra("itemIds", ids)
        intent.putStringArrayListExtra("itemNames", names)
        intent.putExtra("itemPrices", prices.toDoubleArray())
        intent.putExtra("itemQuantities", quantities.toIntArray())

        cartLauncher.launch(intent)
    }


    private fun saveCart() {

        val restaurantId = intent.getStringExtra("restaurantId")
            ?: return

        val items = cartItems.mapNotNull { (itemId, quantity) ->

            val name = cartNames[itemId]
            val price = cartPrices[itemId]

            if (quantity > 0 && name != null && price != null) {
                CartStorage.Item(
                    id = itemId,
                    name = name,
                    price = price,
                    quantity = quantity
                )
            } else {
                null
            }
        }

        if (items.isEmpty()) {
            CartStorage.clear(this)
        } else {
            CartStorage.save(this, restaurantId, items)
        }
    }


    private fun restoreCart() {

        val currentRestaurantId =
            intent.getStringExtra("restaurantId") ?: return

        val savedRestaurantId =
            CartStorage.getRestaurantId(this)

        if (savedRestaurantId != currentRestaurantId) {
            return
        }

        val savedItems = CartStorage.load(this)

        cartItems.clear()
        cartNames.clear()
        cartPrices.clear()

        for (item in savedItems) {
            cartItems[item.id] = item.quantity
            cartNames[item.id] = item.name
            cartPrices[item.id] = item.price
        }

        updateCartButton()
    }




    private fun updateCartButton() {
        val totalQuantity = cartItems.values.sum()

        val button = findViewById<Button>(R.id.viewCartButton)

        button.text = if (totalQuantity > 0) {
            "View Cart ($totalQuantity)"
        } else {
            "View Cart"
        }
    }

    private fun refreshMenuQuantities() {
        val restaurantId = intent.getStringExtra("restaurantId")
            ?: return

        loadMenu(restaurantId)
    }


}
