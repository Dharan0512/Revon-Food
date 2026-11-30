package com.revon.revonrestaurantpartner

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.Menu
import android.view.View
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.textfield.MaterialAutoCompleteTextView
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout

class MenuInventoryActivity : AppCompatActivity(), DishAdapter.Actions {

    private lateinit var restaurantId: String
    private lateinit var list: RecyclerView
    private lateinit var skeleton: LinearLayout
    private lateinit var messagePanel: View
    private lateinit var messageTitle: TextView
    private lateinit var messageText: TextView
    private lateinit var messageAction: MaterialButton
    private lateinit var categoryFilter: MaterialButton
    private lateinit var stockFilter: MaterialButton
    private lateinit var selectButton: MaterialButton
    private lateinit var pager: View
    private lateinit var pageText: TextView
    private lateinit var bulkBar: View
    private lateinit var bulkCount: TextView

    private val adapter = DishAdapter(this)
    private val summaryValues = mutableListOf<TextView>()
    private val selected = linkedSetOf<String>()
    private val busy = mutableSetOf<String>()

    private var menu: RestaurantMenu? = null
    private var loadVersion = 0
    private var query = ""
    private var category: String? = null
    private var stock = StockFilter.ALL
    private var page = 0
    private var selecting = false

    private val leaveSelection = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = stopSelecting()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        restaurantId = intent.getStringExtra("restaurantId").orEmpty()
        if (!MenuApi.validRestaurantId(restaurantId)) {
            Toast.makeText(this, "Restaurant session missing. Please sign in again.", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        enableDarkEdgeToEdge()
        setContentView(R.layout.activity_menu_inventory)
        applySystemBarPadding()

        list = findViewById(R.id.menuList)
        skeleton = findViewById(R.id.menuSkeleton)
        messagePanel = findViewById(R.id.menuMessagePanel)
        messageTitle = findViewById(R.id.menuMessageTitle)
        messageText = findViewById(R.id.menuMessageText)
        messageAction = findViewById(R.id.menuMessageAction)
        categoryFilter = findViewById(R.id.menuCategoryFilter)
        stockFilter = findViewById(R.id.menuStockFilter)
        selectButton = findViewById(R.id.menuSelectButton)
        pager = findViewById(R.id.menuPager)
        pageText = findViewById(R.id.menuPageText)
        bulkBar = findViewById(R.id.menuBulkBar)
        bulkCount = findViewById(R.id.menuBulkCount)

        savedInstanceState?.let {
            query = it.getString("query").orEmpty()
            category = it.getString("category")
            stock = StockFilter.entries.getOrElse(it.getInt("stock")) { StockFilter.ALL }
            page = it.getInt("page")
            selecting = it.getBoolean("selecting")
            selected.addAll(it.getStringArrayList("selected").orEmpty())
        }

        val widthDp = resources.configuration.screenWidthDp
        val columns = when {
            widthDp >= 1000 -> 3
            widthDp >= 600 -> 2
            else -> 1
        }
        list.layoutManager = GridLayoutManager(this, columns)
        list.adapter = adapter
        fillSkeleton(skeleton, 4, 150)
        buildSummary(if (widthDp >= 600) 5 else 3)

        findViewById<View>(R.id.menuBackButton).setOnClickListener {
            onBackPressedDispatcher.onBackPressed()
        }
        findViewById<View>(R.id.menuHistoryButton).setOnClickListener { openHistory(null) }
        findViewById<View>(R.id.menuAddButton).setOnClickListener { openEditor(null) }
        findViewById<TextView>(R.id.menuSearch).doAfterTextChanged {
            val text = it?.toString().orEmpty()
            if (text != query) {
                query = text
                page = 0
                render()
            }
        }
        categoryFilter.setOnClickListener { chooseCategory() }
        stockFilter.setOnClickListener { chooseStock() }
        selectButton.setOnClickListener {
            if (selecting) stopSelecting() else startSelecting(null)
        }
        findViewById<View>(R.id.menuPrevious).setOnClickListener { showPage(page - 1) }
        findViewById<View>(R.id.menuNext).setOnClickListener { showPage(page + 1) }
        findViewById<View>(R.id.menuBulkSelectPage).setOnClickListener { selectPage() }
        findViewById<View>(R.id.menuBulkEnable).setOnClickListener { confirmBulkAvailability(true) }
        findViewById<View>(R.id.menuBulkDisable).setOnClickListener { confirmBulkAvailability(false) }
        findViewById<View>(R.id.menuBulkStock).setOnClickListener {
            if (hasSelection()) showStockDialog(selectedDishes())
        }
        findViewById<View>(R.id.menuBulkCategory).setOnClickListener { showBulkCategory() }
        onBackPressedDispatcher.addCallback(this, leaveSelection)
    }

    override fun onResume() {
        super.onResume()
        if (::list.isInitialized) load()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("query", query)
        outState.putString("category", category)
        outState.putInt("stock", stock.ordinal)
        outState.putInt("page", page)
        outState.putBoolean("selecting", selecting)
        outState.putStringArrayList("selected", ArrayList(selected))
        super.onSaveInstanceState(outState)
    }

    // ------------------------------------------------------------------ loading

    private fun load() {
        val version = ++loadVersion
        if (menu == null) {
            messagePanel.visibility = View.GONE
            skeleton.visibility = View.VISIBLE
        }
        MenuApi.call("getRestaurantMenu", mapOf("restaurantId" to restaurantId))
            .addOnSuccessListener { response ->
                if (version != loadVersion || isFinishing || isDestroyed) return@addOnSuccessListener
                val loaded = RestaurantMenu.from(response)
                if (loaded == null) {
                    showLoadError("Unexpected server response. Please try again.")
                    return@addOnSuccessListener
                }
                menu = loaded
                selected.retainAll(loaded.dishes.map { it.itemId }.toSet())
                if (category != null && category !in loaded.categories) category = null
                render()
            }
            .addOnFailureListener { error ->
                if (version != loadVersion || isFinishing || isDestroyed) return@addOnFailureListener
                if (MenuApi.isAccessError(error)) {
                    Toast.makeText(this, MenuApi.message(error), Toast.LENGTH_LONG).show()
                    finish()
                } else {
                    showLoadError(MenuApi.message(error))
                }
            }
    }

    private fun showLoadError(message: String) {
        skeleton.visibility = View.GONE
        if (menu != null) {
            // Keep showing the last loaded menu, but never silently as if it were fresh.
            snack("Menu not refreshed. $message", "Retry") { load() }
            return
        }
        showMessage("Unable to load the menu", message, "Try Again") { load() }
    }

    // ---------------------------------------------------------------- rendering

    private fun buildSummary(columns: Int) {
        val grid = findViewById<GridLayout>(R.id.menuSummary)
        grid.columnCount = columns
        val cards = listOf(
            "Total Dishes" to StockFilter.ALL, "Available" to StockFilter.AVAILABLE,
            "Out of Stock" to StockFilter.OUT_OF_STOCK,
            "Unavailable / Hidden" to StockFilter.UNAVAILABLE, "Low Stock" to StockFilter.LOW_STOCK
        )
        // On phones the five cards fill two rows: three, then two wider ones.
        val span = if (columns == 5) listOf(1, 1, 1, 1, 1) else listOf(2, 2, 2, 3, 3)
        if (columns != 5) grid.columnCount = 6
        cards.forEachIndexed { index, (label, filter) ->
            val value = TextView(this).apply {
                text = "—"
                textSize = 24f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(ContextCompat.getColor(context, R.color.menu_accent))
                gravity = Gravity.CENTER
            }
            summaryValues.add(value)
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setBackgroundResource(R.drawable.menu_card_background)
                setPadding(dp(6), dp(10), dp(6), dp(10))
                isClickable = true
                isFocusable = true
                addView(value)
                addView(TextView(context).apply {
                    text = label
                    textSize = 12f
                    gravity = Gravity.CENTER
                    setTextColor(ContextCompat.getColor(context, R.color.menu_text))
                })
                setOnClickListener {
                    stock = filter
                    page = 0
                    render()
                }
            }
            grid.addView(card, GridLayout.LayoutParams(
                GridLayout.spec(GridLayout.UNDEFINED, GridLayout.FILL),
                GridLayout.spec(GridLayout.UNDEFINED, span[index], GridLayout.FILL, span[index].toFloat())
            ).apply {
                width = 0
                setMargins(dp(3), dp(3), dp(3), dp(3))
            })
        }
    }

    private fun filtered(): List<Dish> =
        MenuRules.filter(menu?.dishes.orEmpty(), query, category, stock)

    private fun render() {
        val loaded = menu ?: return
        skeleton.visibility = View.GONE
        val s = loaded.summary
        listOf(s.total, s.available, s.outOfStock, s.unavailable, s.lowStock)
            .forEachIndexed { i, value -> summaryValues[i].text = value.toString() }
        categoryFilter.text = category ?: "All categories"
        stockFilter.text = stock.label
        selectButton.text = if (selecting) "Done" else "Select"
        selectButton.isEnabled = loaded.dishes.isNotEmpty()

        val matches = filtered()
        val pages = MenuRules.pageCount(matches.size)
        page = page.coerceIn(0, pages - 1)
        val visible = MenuRules.page(matches, page)
        adapter.submitList(visible.map {
            DishRow(it, selecting, it.itemId in selected, it.itemId in busy)
        })
        list.visibility = if (visible.isEmpty()) View.GONE else View.VISIBLE
        when {
            loaded.dishes.isEmpty() -> showMessage(
                "Your menu is empty", "Add your first dish so customers can start ordering.",
                "Add New Dish"
            ) { openEditor(null) }
            matches.isEmpty() -> showMessage(
                "No dishes match", "Try a different search or clear the filters.", "Clear Filters"
            ) { clearFilters() }
            else -> messagePanel.visibility = View.GONE
        }

        pager.visibility = if (pages > 1) View.VISIBLE else View.GONE
        val first = page * MenuRules.PAGE_SIZE + 1
        pageText.text = "$first–${first + visible.size - 1} of ${matches.size}"
        findViewById<View>(R.id.menuPrevious).isEnabled = page > 0
        findViewById<View>(R.id.menuNext).isEnabled = page < pages - 1

        bulkBar.visibility = if (selecting) View.VISIBLE else View.GONE
        bulkCount.text = "${selected.size} selected"
        leaveSelection.isEnabled = selecting
    }

    private fun showMessage(title: String, text: String, action: String, onClick: () -> Unit) {
        messagePanel.visibility = View.VISIBLE
        list.visibility = View.GONE
        messageTitle.text = title
        messageText.text = text
        messageAction.text = action
        messageAction.setOnClickListener { onClick() }
    }

    private fun clearFilters() {
        category = null
        stock = StockFilter.ALL
        page = 0
        findViewById<TextView>(R.id.menuSearch).text = ""
        render()
    }

    private fun showPage(target: Int) {
        page = target
        render()
        list.scrollToPosition(0)
    }

    private fun chooseCategory() {
        val categories = menu?.categories ?: return
        PopupMenu(this, categoryFilter).apply {
            menu.add(Menu.NONE, -1, 0, "All categories")
            categories.forEachIndexed { i, name -> menu.add(Menu.NONE, i, i + 1, name) }
            setOnMenuItemClickListener {
                category = categories.getOrNull(it.itemId)
                page = 0
                render()
                true
            }
        }.show()
    }

    private fun chooseStock() {
        if (menu == null) return
        PopupMenu(this, stockFilter).apply {
            StockFilter.entries.forEach { menu.add(Menu.NONE, it.ordinal, it.ordinal, it.label) }
            setOnMenuItemClickListener {
                stock = StockFilter.entries[it.itemId]
                page = 0
                render()
                true
            }
        }.show()
    }

    // ------------------------------------------------------------ server actions

    /**
     * Runs one change. The same data, and so the same request ID, is used for a retry:
     * the server then applies a stock change once even if the first reply was lost.
     */
    private fun runAction(
        name: String, data: Map<String, Any?>, itemIds: Collection<String>,
        success: String, onDone: () -> Unit = {}
    ) {
        if (itemIds.any { it in busy }) return
        busy.addAll(itemIds)
        render()
        MenuApi.call(name, data + ("restaurantId" to restaurantId))
            .addOnSuccessListener {
                if (isFinishing || isDestroyed) return@addOnSuccessListener
                busy.removeAll(itemIds.toSet())
                onDone()
                render()
                snack(success)
                load()
            }
            .addOnFailureListener { error ->
                if (isFinishing || isDestroyed) return@addOnFailureListener
                busy.removeAll(itemIds.toSet())
                render()
                if (MenuApi.canRetry(error)) {
                    snack(MenuApi.message(error), "Retry") {
                        runAction(name, data, itemIds, success, onDone)
                    }
                } else {
                    snack(MenuApi.message(error))
                }
                load()
            }
    }

    private fun adjust(
        dishes: List<Dish>, mode: String, quantity: Int, reason: String, success: String,
        onDone: () -> Unit = {}
    ) = runAction(
        "adjustMenuStock",
        mapOf(
            "requestId" to MenuApi.newRequestId(), "mode" to mode, "reason" to reason,
            "items" to dishes.map { mapOf("itemId" to it.itemId, "quantity" to quantity) }
        ),
        dishes.map { it.itemId }, success, onDone
    )

    private fun setAvailability(dishes: List<Dish>, enabled: Boolean, onDone: () -> Unit = {}) = runAction(
        "setMenuItemsAvailability",
        mapOf("itemIds" to dishes.map { it.itemId }, "manuallyEnabled" to enabled),
        dishes.map { it.itemId },
        when {
            !enabled -> if (dishes.size == 1) "${dishes[0].name} is now unavailable." else "${dishes.size} dishes marked unavailable."
            dishes.size > 1 -> "${dishes.size} dishes marked available."
            dishes[0].trackStock && dishes[0].availableQuantity == 0 ->
                "${dishes[0].name} is enabled. Add stock so customers can order it."
            else -> "${dishes[0].name} is now available."
        },
        onDone
    )

    override fun onChangeByOne(dish: Dish, increase: Boolean) = adjust(
        listOf(dish), if (increase) "increase" else "decrease", 1, "Quick adjustment",
        if (increase) "Added 1 to ${dish.name}." else "Removed 1 from ${dish.name}."
    )

    override fun onStock(dish: Dish) = showStockDialog(listOf(dish))
    override fun onEdit(dish: Dish) = openEditor(dish)

    override fun onMore(dish: Dish, anchor: View) {
        val popup = PopupMenu(this, anchor)
        fun add(title: String, action: () -> Unit) {
            popup.menu.add(title).setOnMenuItemClickListener { action(); true }
        }
        add(if (dish.manuallyEnabled) "Mark unavailable" else "Mark available") {
            setAvailability(listOf(dish), !dish.manuallyEnabled)
        }
        if (!dish.trackStock || dish.availableQuantity > 0) {
            add("Mark out of stock") { confirmMarkOut(dish) }
        }
        add("Update stock") { onStock(dish) }
        add("Stock history") { openHistory(dish) }
        add("Delete dish") { confirmDelete(dish) }
        popup.show()
    }

    private fun confirmMarkOut(dish: Dish) {
        MaterialAlertDialogBuilder(this)
            .setTitle("Mark out of stock?")
            .setMessage("${dish.name} will be set to 0 and customers cannot order it until you add stock.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Mark Out of Stock") { _, _ ->
                adjust(listOf(dish), "mark_out", 0, "Marked out of stock", "${dish.name} is out of stock.")
            }
            .show()
    }

    private fun confirmDelete(dish: Dish) {
        MaterialAlertDialogBuilder(this)
            .setTitle("Delete ${dish.name}?")
            .setMessage("It will be removed from your menu and the customer app. Past orders and stock history are kept.\n\nTo hide it for now, choose Mark unavailable instead.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete") { _, _ ->
                runAction("archiveMenuItem", mapOf("itemId" to dish.itemId), listOf(dish.itemId),
                    "${dish.name} was deleted.")
            }
            .show()
    }

    private fun showStockDialog(dishes: List<Dish>) {
        val single = dishes.singleOrNull()
        val view = layoutInflater.inflate(R.layout.dialog_stock, null)
        val modes = view.findViewById<RadioGroup>(R.id.stockMode)
        val quantity = view.findViewById<TextInputEditText>(R.id.stockQuantity)
        val quantityLayout = view.findViewById<TextInputLayout>(R.id.stockQuantityLayout)
        val reason = view.findViewById<MaterialAutoCompleteTextView>(R.id.stockReason)
        val reasonLayout = view.findViewById<TextInputLayout>(R.id.stockReasonLayout)
        view.findViewById<TextView>(R.id.stockCurrent).text = single?.stockText
            ?: "The same change is applied to all ${dishes.size} selected dishes."
        modes.check(R.id.stockModeSet)
        if (dishes.any { !it.trackStock }) {
            // Nothing to add to or remove from until a starting quantity is set.
            view.findViewById<View>(R.id.stockModeIncrease).isEnabled = false
            view.findViewById<View>(R.id.stockModeDecrease).isEnabled = false
        }
        reason.suggest(
            listOf("New stock prepared", "Stock count correction", "Wastage or spoilage", "Sold outside the app")
        )
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(single?.let { "Update stock: ${it.name}" } ?: "Update stock")
            .setView(view)
            .setNegativeButton("Cancel", null)
            .setPositiveButton(if (single != null) "Save" else "Continue", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val mode = when (modes.checkedRadioButtonId) {
                    R.id.stockModeIncrease -> "increase"
                    R.id.stockModeDecrease -> "decrease"
                    else -> "set"
                }
                val amount = MenuRules.whole(quantity.text.toString(), 100_000)
                val why = reason.text.toString().trim()
                quantityLayout.error = when {
                    amount == null -> "Enter a whole number"
                    mode != "set" && amount == 0 -> "Enter at least 1"
                    mode == "decrease" && dishes.any { it.availableQuantity < amount } ->
                        if (single != null) "Only ${single.availableQuantity} left" else "Some dishes have less than $amount left"
                    else -> null
                }
                reasonLayout.error = if (why.length < 3) "Choose or type a reason" else null
                if (amount == null || quantityLayout.error != null || reasonLayout.error != null) {
                    return@setOnClickListener
                }
                dialog.dismiss()
                if (single != null) {
                    adjust(dishes, mode, amount, why, "Stock of ${single.name} updated.")
                } else {
                    val what = when (mode) {
                        "increase" -> "Add $amount to"
                        "decrease" -> "Remove $amount from"
                        else -> "Set the quantity to $amount for"
                    }
                    confirmBulk("$what ${dishes.size} dishes?", dishes) {
                        adjust(dishes, mode, amount, why, "Stock updated for ${dishes.size} dishes.") { stopSelecting() }
                    }
                }
            }
        }
        dialog.show()
    }

    // ------------------------------------------------------------ bulk selection

    private fun startSelecting(dish: Dish?) {
        selecting = true
        dish?.let { selected.add(it.itemId) }
        render()
    }

    private fun stopSelecting() {
        selecting = false
        selected.clear()
        render()
    }

    override fun onStartSelecting(dish: Dish) = startSelecting(dish)

    override fun onToggleSelected(dish: Dish) {
        if (!selected.remove(dish.itemId)) {
            if (selected.size >= MAX_BULK) snack("Select at most $MAX_BULK dishes at a time.")
            else selected.add(dish.itemId)
        }
        render()
    }

    private fun selectPage() {
        val ids = MenuRules.page(filtered(), page).map { it.itemId }
        if (selected.containsAll(ids)) {
            selected.removeAll(ids.toSet())
        } else {
            ids.filter { it !in selected }.take(MAX_BULK - selected.size).forEach { selected.add(it) }
            if (!selected.containsAll(ids)) snack("Select at most $MAX_BULK dishes at a time.")
        }
        render()
    }

    private fun selectedDishes(): List<Dish> =
        menu?.dishes.orEmpty().filter { it.itemId in selected }

    private fun hasSelection(): Boolean {
        if (selected.isEmpty()) snack("Select at least one dish first.")
        return selected.isNotEmpty()
    }

    private fun confirmBulk(title: String, dishes: List<Dish>, action: () -> Unit) {
        val names = dishes.take(5).joinToString("\n") { "• ${it.name}" } +
            if (dishes.size > 5) "\n…and ${dishes.size - 5} more" else ""
        MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setMessage(names)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Apply") { _, _ -> action() }
            .show()
    }

    private fun confirmBulkAvailability(enabled: Boolean) {
        if (!hasSelection()) return
        val dishes = selectedDishes()
        confirmBulk("Mark ${dishes.size} dishes ${if (enabled) "available" else "unavailable"}?", dishes) {
            setAvailability(dishes, enabled) { stopSelecting() }
        }
    }

    private fun showBulkCategory() {
        if (!hasSelection()) return
        val dishes = selectedDishes()
        val view = layoutInflater.inflate(R.layout.dialog_category, null)
        val input = view.findViewById<MaterialAutoCompleteTextView>(R.id.categoryInput)
        val layout = view.findViewById<TextInputLayout>(R.id.categoryLayout)
        input.suggest(menu?.categories.orEmpty())
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle("Change category")
            .setView(view)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Continue", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val name = input.text.toString().trim()
                if (name.length !in 2..50) {
                    layout.error = "Enter 2–50 characters"
                    return@setOnClickListener
                }
                dialog.dismiss()
                confirmBulk("Move ${dishes.size} dishes to $name?", dishes) {
                    runAction(
                        "setMenuItemsCategory",
                        mapOf("itemIds" to dishes.map { it.itemId }, "category" to name),
                        dishes.map { it.itemId }, "${dishes.size} dishes moved to $name."
                    ) { stopSelecting() }
                }
            }
        }
        dialog.show()
    }

    // --------------------------------------------------------------- navigation

    private fun openEditor(dish: Dish?) {
        startActivity(Intent(this, DishEditorActivity::class.java).apply {
            putExtra("restaurantId", restaurantId)
            dish?.let { putExtra("itemId", it.itemId) }
        })
    }

    private fun openHistory(dish: Dish?) {
        startActivity(Intent(this, InventoryHistoryActivity::class.java).apply {
            putExtra("restaurantId", restaurantId)
            dish?.let {
                putExtra("itemId", it.itemId)
                putExtra("itemName", it.name)
            }
        })
    }

    private fun snack(message: String, action: String? = null, onAction: () -> Unit = {}) {
        Snackbar.make(
            findViewById(R.id.menuCoordinator), message,
            if (action == null) Snackbar.LENGTH_LONG else Snackbar.LENGTH_INDEFINITE
        ).apply {
            setTextMaxLines(4)
            if (action != null) {
                setAction(action) { onAction() }
                duration = 8000
            }
        }.show()
    }

    private companion object {
        const val MAX_BULK = 50
    }
}
