package com.revon.revoncustomer

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MetadataChanges
import com.revon.revoncustomer.data.Cart
import com.revon.revoncustomer.data.CartLine
import com.revon.revoncustomer.data.CartRules
import com.revon.revoncustomer.data.Dish
import com.revon.revoncustomer.data.Money
import com.revon.revoncustomer.ui.CartActions
import com.revon.revoncustomer.ui.FoodMarkView
import com.revon.revoncustomer.ui.RevonActivity
import com.revon.revoncustomer.ui.StateView
import com.revon.revoncustomer.ui.StepperView
import com.revon.revoncustomer.ui.applyInsets
import com.revon.revoncustomer.ui.comfortableWidth
import com.revon.revoncustomer.ui.billDivider
import com.revon.revoncustomer.ui.billLine
import com.revon.revoncustomer.ui.fallbackArt
import com.revon.revoncustomer.ui.friendly
import com.revon.revoncustomer.ui.heading
import com.revon.revoncustomer.ui.openRestaurant
import com.revon.revoncustomer.ui.photo
import com.revon.revoncustomer.ui.show
import com.revon.revoncustomer.ui.snack

/** The cart, checked continuously against the live menu. */
class CartActivity : RevonActivity() {

    private val db = FirebaseFirestore.getInstance()
    private lateinit var itemsContainer: LinearLayout
    private lateinit var checkoutButton: MaterialButton
    private var listeners: List<ListenerRegistration> = emptyList()
    private var listeningTo: String? = null
    private var menu: Map<String, Dish>? = null
    private var restaurantOpen: Boolean? = null
    private var loadError: String? = null

    private val checkoutLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            Cart.clear(this)
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_cart)
        findViewById<View>(R.id.cartContent).comfortableWidth()
        findViewById<View>(R.id.cartBottom).comfortableWidth()
        applyInsets(findViewById(R.id.screenHeader), findViewById(R.id.cartBottom))
        itemsContainer = findViewById(R.id.cartItemsContainer)
        checkoutButton = findViewById(R.id.checkoutButton)
        findViewById<TextView>(R.id.screenTitle).apply { text = "Your cart"; heading(this) }
        heading(findViewById(R.id.cartBillTitle))
        findViewById<View>(R.id.screenBack).setOnClickListener { finish() }
        findViewById<ImageView>(R.id.screenAction).apply {
            setImageResource(R.drawable.ic_trash)
            contentDescription = "Empty cart"
            setOnClickListener { confirmEmpty() }
        }
        findViewById<View>(R.id.cartRestaurant).setOnClickListener {
            Cart.current.restaurantId?.let { openRestaurant(this, it, Cart.current.restaurantName) }
        }
        checkoutButton.setOnClickListener {
            checkoutLauncher.launch(Intent(this, CheckoutActivity::class.java))
        }
        if (savedInstanceState == null) intent.getStringExtra("notice")?.let { checkoutButton.post { itemsContainer.snack(it) } }
        Cart.state.observe(this) { render() }
    }

    override fun onStart() {
        super.onStart()
        listen()
    }

    override fun onStop() {
        stopListening()
        super.onStop()
    }

    private fun stopListening() {
        listeners.forEach { it.remove() }
        listeners = emptyList()
        listeningTo = null
    }

    private fun listen() {
        val id = Cart.current.restaurantId
        if (id == listeningTo) return
        stopListening()
        if (id == null) return
        listeningTo = id
        menu = null
        restaurantOpen = null
        val ref = db.collection("restaurants").document(id)
        listeners = listOf(
            ref.addSnapshotListener(MetadataChanges.INCLUDE) { doc, error ->
                if (error != null) { failed(error); return@addSnapshotListener }
                if (doc == null || doc.metadata.isFromCache) return@addSnapshotListener
                restaurantOpen = doc.exists() && doc.getBoolean("isApproved") == true && doc.getBoolean("isOpen") == true
                doc.getString("name")?.let { name -> menu?.let { Cart.refresh(this, it, name) } ?: Cart.refresh(this, emptyMap(), name) }
                render()
            },
            ref.collection("menuItems").addSnapshotListener(MetadataChanges.INCLUDE) { docs, error ->
                if (error != null) { failed(error); return@addSnapshotListener }
                if (docs == null || docs.metadata.isFromCache) return@addSnapshotListener
                loadError = null
                val next = docs.mapNotNull { Dish.from(it.id, id, Cart.current.restaurantName, it.data) }.associateBy { it.id }
                menu = next
                Cart.refresh(this, next, Cart.current.restaurantName)
                render()
            }
        )
    }

    private fun failed(error: Exception) {
        Log.e("RevonCart", "Cart check failed", error)
        loadError = "We could not check these dishes. ${error.friendly()}"
        render()
    }

    private fun render() {
        val cart = Cart.current
        if (cart.restaurantId != listeningTo && lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) listen()
        val empty = cart.items.isEmpty()
        val state = findViewById<StateView>(R.id.cartState)
        state.show(empty)
        findViewById<View>(R.id.cartScroll).show(!empty)
        findViewById<View>(R.id.cartBottom).show(!empty)
        findViewById<View>(R.id.screenAction).show(!empty)
        if (empty) {
            state.set(R.drawable.art_empty_bag, "Your cart is empty", "Add something delicious and it will show up here.", "Find food") { finish() }
            return
        }
        findViewById<TextView>(R.id.cartRestaurantName).text = cart.restaurantName.ifBlank { "Your restaurant" }
        val live = menu
        val check = CartRules.check(cart.items.map { Triple(it.id, it.quantity, it.name to it.price) }, live.orEmpty(), restaurantOpen)
        renderLines(check.lines, live != null)

        val notice = findViewById<TextView>(R.id.cartNotice)
        val message = loadError ?: check.blocker ?: "Some dishes need your attention before checkout."
            .takeIf { live != null && check.lines.any { it.problem != null } }
        notice.show(message != null)
        if (notice.text.toString() != message.orEmpty()) notice.text = message

        val bill = findViewById<LinearLayout>(R.id.cartBill)
        bill.removeAllViews()
        bill.billLine("Item total", Money.rupees(Money.sum(listOf(check.subtotal, check.savings))))
        if (check.savings > 0) bill.billLine("Offer savings", "−" + Money.rupees(check.savings), colorId = R.color.revon_success)
        bill.billLine("Delivery fee", "At checkout")
        bill.billDivider()
        bill.billLine("Total before delivery", Money.rupees(check.subtotal), strong = true)
        findViewById<TextView>(R.id.cartTotalText).text = Money.rupees(check.subtotal)

        val ready = live != null && restaurantOpen == true && check.canCheckout
        checkoutButton.isEnabled = ready
        checkoutButton.text = if (live == null && loadError == null) "Checking dishes…" else "Continue to checkout"
    }

    private fun renderLines(lines: List<CartLine>, verified: Boolean) {
        // Reuse rows so a stepper tap does not rebuild the list under the finger.
        while (itemsContainer.childCount > lines.size) itemsContainer.removeViewAt(itemsContainer.childCount - 1)
        lines.forEachIndexed { i, line ->
            val row = itemsContainer.getChildAt(i)
                ?: layoutInflater.inflate(R.layout.item_cart_line, itemsContainer, false).also(itemsContainer::addView)
            val dish = line.dish
            val image = row.findViewById<ImageView>(R.id.lineImage)
            val url = dish?.imageUrl.orEmpty()
            val key = "${line.id}|$url|${dish != null}"
            if (image.tag != key) {
                image.tag = key
                image.photo(url, dish?.fallbackArt ?: R.drawable.art_dish)
            }
            row.findViewById<FoodMarkView>(R.id.lineMark).apply { show(dish != null); dish?.let { type = it.foodType } }
            row.findViewById<TextView>(R.id.lineName).text = line.name
            row.findViewById<TextView>(R.id.linePrice).text = "${Money.rupees(line.price)} each"
            val problem = line.problem.takeIf { verified }
            row.findViewById<TextView>(R.id.lineProblem).apply { show(problem != null); text = problem }
            val gone = verified && (dish == null || dish.maxQuantity == 0)
            row.findViewById<StepperView>(R.id.lineStepper).apply {
                show(!gone)
                bind(line.name, line.quantity, dish?.maxQuantity ?: Dish.MAX_PER_DISH)
                onChange = { wanted -> change(line, wanted) }
            }
            row.findViewById<TextView>(R.id.lineRemove).apply {
                show(gone)
                contentDescription = "Remove ${line.name}"
                setOnClickListener { change(line, 0) }
            }
            row.findViewById<TextView>(R.id.lineTotal).apply { show(!gone); text = Money.rupees(line.total) }
        }
    }

    private fun change(line: CartLine, wanted: Int) {
        val before = Cart.current
        val dish = line.dish
        when {
            wanted <= 0 -> {
                Cart.setQuantity(this, line.id, 0)
                findViewById<View>(R.id.cartRoot).snack("${line.name} removed", "Undo") { Cart.restore(this, before) }
            }
            dish != null && wanted > line.quantity -> CartActions.change(itemsContainer, dish, wanted, restaurantOpen != false)
            // Coming down from too many: jump straight to what can be ordered.
            dish != null && line.quantity > dish.maxQuantity -> Cart.setQuantity(this, line.id, dish.maxQuantity)
            else -> Cart.setQuantity(this, line.id, wanted.coerceAtMost(Dish.MAX_PER_DISH))
        }
    }

    private fun confirmEmpty() {
        MaterialAlertDialogBuilder(this)
            .setTitle("Empty your cart?")
            .setMessage("All dishes will be removed.")
            .setNegativeButton("Keep", null)
            .setPositiveButton("Empty cart") { _, _ -> Cart.clear(this) }
            .show()
    }
}
