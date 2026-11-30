package com.revon.revonrestaurantpartner

import android.os.Bundle
import android.view.LayoutInflater
import android.view.Menu
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.util.Pair
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.datepicker.MaterialDatePicker
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class InventoryHistoryActivity : AppCompatActivity() {

    private lateinit var restaurantId: String
    private lateinit var skeleton: LinearLayout
    private lateinit var list: RecyclerView
    private lateinit var messagePanel: View
    private lateinit var message: TextView
    private lateinit var retry: View
    private lateinit var more: MaterialButton
    private lateinit var dishButton: MaterialButton
    private lateinit var datesButton: MaterialButton

    private val entries = mutableListOf<StockEntry>()
    private val adapter = EntryAdapter(entries)
    private var itemId: String? = null
    private var itemName: String? = null
    private var dates: kotlin.Pair<Long, Long>? = null // UTC midnights, both inclusive
    private var cursor: String? = null
    private var loadVersion = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        restaurantId = intent.getStringExtra("restaurantId").orEmpty()
        if (!MenuApi.validRestaurantId(restaurantId)) {
            Toast.makeText(this, "Restaurant session missing. Please sign in again.", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        val state = savedInstanceState ?: intent.extras
        itemId = state?.getString("itemId")
        itemName = state?.getString("itemName")
        savedInstanceState?.getLongArray("dates")?.let { dates = it[0] to it[1] }

        enableDarkEdgeToEdge()
        setContentView(R.layout.activity_inventory_history)
        applySystemBarPadding()
        skeleton = findViewById(R.id.historySkeleton)
        list = findViewById(R.id.historyList)
        messagePanel = findViewById(R.id.historyMessagePanel)
        message = findViewById(R.id.historyMessage)
        retry = findViewById(R.id.historyRetry)
        more = findViewById(R.id.historyMore)
        dishButton = findViewById(R.id.historyDish)
        datesButton = findViewById(R.id.historyDates)

        fillSkeleton(skeleton, 6, 84)
        list.layoutManager =
            GridLayoutManager(this, if (resources.configuration.screenWidthDp >= 840) 2 else 1)
        list.adapter = adapter
        findViewById<View>(R.id.historyBack).setOnClickListener { finish() }
        retry.setOnClickListener { load(true) }
        more.setOnClickListener { load(false) }
        dishButton.setOnClickListener { chooseDish() }
        datesButton.setOnClickListener { chooseDates() }
        findViewById<View>(R.id.historyClear).setOnClickListener {
            itemId = null
            itemName = null
            dates = null
            load(true)
        }
        load(true)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("itemId", itemId)
        outState.putString("itemName", itemName)
        dates?.let { outState.putLongArray("dates", longArrayOf(it.first, it.second)) }
        super.onSaveInstanceState(outState)
    }

    private fun load(reset: Boolean) {
        val version = ++loadVersion
        renderFilters()
        if (reset) {
            cursor = null
            entries.clear()
            adapter.notifyDataSetChanged()
            skeleton.visibility = View.VISIBLE
            messagePanel.visibility = View.GONE
            more.visibility = View.GONE
        }
        more.isEnabled = false
        val request = mutableMapOf<String, Any?>("restaurantId" to restaurantId)
        itemId?.let { request["itemId"] = it }
        cursor?.let { request["cursor"] = it }
        dates?.let { (from, to) ->
            request["fromMs"] = localMidnight(from, 0).toDouble()
            request["toMs"] = localMidnight(to, 1).toDouble()
        }
        MenuApi.call("getStockHistory", request)
            .addOnSuccessListener { response ->
                if (version != loadVersion || isFinishing || isDestroyed) return@addOnSuccessListener
                skeleton.visibility = View.GONE
                val start = entries.size
                entries.addAll(response["entries"].rows().map(StockEntry::from))
                adapter.notifyItemRangeInserted(start, entries.size - start)
                cursor = response["nextCursor"] as? String
                more.isEnabled = true
                more.visibility = if (cursor != null) View.VISIBLE else View.GONE
                if (entries.isEmpty()) {
                    showMessage(
                        if (itemId == null && dates == null) "No stock changes yet. They appear here when you update stock or customers order."
                        else "No stock changes match these filters.", false
                    )
                }
            }
            .addOnFailureListener { error ->
                if (version != loadVersion || isFinishing || isDestroyed) return@addOnFailureListener
                skeleton.visibility = View.GONE
                more.isEnabled = true
                when {
                    MenuApi.isAccessError(error) -> {
                        Toast.makeText(this, MenuApi.message(error), Toast.LENGTH_LONG).show()
                        finish()
                    }
                    entries.isEmpty() -> showMessage(MenuApi.message(error), true)
                    else -> Toast.makeText(this, MenuApi.message(error), Toast.LENGTH_LONG).show()
                }
            }
    }

    private fun showMessage(text: String, canRetry: Boolean) {
        message.text = text
        retry.visibility = if (canRetry) View.VISIBLE else View.GONE
        messagePanel.visibility = View.VISIBLE
    }

    private fun renderFilters() {
        dishButton.text = itemName ?: "All dishes"
        val format = SimpleDateFormat("d MMM", Locale.getDefault()).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        datesButton.text = dates?.let { (from, to) ->
            if (from == to) format.format(Date(from)) else "${format.format(Date(from))} – ${format.format(Date(to))}"
        } ?: "All dates"
        findViewById<View>(R.id.historyClear).visibility =
            if (itemId != null || dates != null) View.VISIBLE else View.GONE
    }

    private fun chooseDish() {
        dishButton.isEnabled = false
        MenuApi.call("getRestaurantMenu", mapOf("restaurantId" to restaurantId))
            .addOnCompleteListener { task ->
                if (isFinishing || isDestroyed) return@addOnCompleteListener
                dishButton.isEnabled = true
                val dishes = task.takeIf { it.isSuccessful }?.result?.let(RestaurantMenu::from)?.dishes
                if (dishes == null) {
                    Toast.makeText(this, "Unable to load dishes. Please try again.", Toast.LENGTH_LONG).show()
                    return@addOnCompleteListener
                }
                val sorted = dishes.sortedBy { it.name.lowercase() }
                PopupMenu(this, dishButton).apply {
                    menu.add(Menu.NONE, -1, 0, "All dishes")
                    sorted.forEachIndexed { i, dish -> menu.add(Menu.NONE, i, i + 1, dish.name) }
                    setOnMenuItemClickListener {
                        val dish = sorted.getOrNull(it.itemId)
                        itemId = dish?.itemId
                        itemName = dish?.name
                        load(true)
                        true
                    }
                }.show()
            }
    }

    private fun chooseDates() {
        if (supportFragmentManager.findFragmentByTag("dates") != null) return
        val picker = MaterialDatePicker.Builder.dateRangePicker()
            .setTitleText("Show changes between")
            .setTheme(com.google.android.material.R.style.ThemeOverlay_Material3_MaterialCalendar)
            .apply { dates?.let { setSelection(Pair(it.first, it.second)) } }
            .build()
        picker.addOnPositiveButtonClickListener {
            val from = it.first
            val to = it.second
            if (from != null && to != null) {
                dates = from to to
                load(true)
            }
        }
        picker.show(supportFragmentManager, "dates")
    }

    /** The picker returns UTC midnights; history is filtered by the partner's own days. */
    private fun localMidnight(utcMidnight: Long, plusDays: Int): Long {
        val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = utcMidnight }
        return Calendar.getInstance().apply {
            clear()
            set(utc[Calendar.YEAR], utc[Calendar.MONTH], utc[Calendar.DAY_OF_MONTH])
            add(Calendar.DAY_OF_MONTH, plusDays)
        }.timeInMillis
    }

    private class EntryAdapter(private val entries: List<StockEntry>) :
        RecyclerView.Adapter<EntryAdapter.Holder>() {

        private val time = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault())

        class Holder(view: View) : RecyclerView.ViewHolder(view) {
            val name: TextView = view.findViewById(R.id.entryName)
            val reason: TextView = view.findViewById(R.id.entryReason)
            val by: TextView = view.findViewById(R.id.entryBy)
            val difference: TextView = view.findViewById(R.id.entryDifference)
            val quantities: TextView = view.findViewById(R.id.entryQuantities)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder(
            LayoutInflater.from(parent.context).inflate(R.layout.item_stock_entry, parent, false)
        )

        override fun getItemCount() = entries.size

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val entry = entries[position]
            holder.name.text = entry.itemName
            holder.reason.text = entry.reason
            holder.by.text = "By ${entry.updatedBy}\n" +
                (entry.createdAtMs?.let { time.format(Date(it)) } ?: "Time unavailable")
            holder.difference.text =
                if (entry.difference > 0) "+${entry.difference}" else entry.difference.toString().replace("-", "−")
            holder.difference.setTextColor(
                ContextCompat.getColor(
                    holder.itemView.context,
                    when {
                        entry.difference > 0 -> R.color.menu_status_in_stock
                        entry.difference < 0 -> R.color.menu_status_out_of_stock
                        else -> R.color.menu_text_muted
                    }
                )
            )
            holder.quantities.text = "${entry.previous} → ${entry.next}"
        }
    }
}
