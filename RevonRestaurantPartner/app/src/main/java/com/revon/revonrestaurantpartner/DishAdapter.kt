package com.revon.revonrestaurantpartner

import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.format.DateUtils
import android.text.style.ForegroundColorSpan
import android.text.style.StrikethroughSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide

/** One row as drawn. Everything the card shows is here, so DiffUtil sees every change. */
data class DishRow(
    val dish: Dish, val selecting: Boolean, val selected: Boolean, val busy: Boolean
)

class DishAdapter(private val actions: Actions) :
    ListAdapter<DishRow, DishAdapter.Holder>(Diff) {

    interface Actions {
        fun onChangeByOne(dish: Dish, increase: Boolean)
        fun onStock(dish: Dish)
        fun onEdit(dish: Dish)
        fun onMore(dish: Dish, anchor: View)
        fun onToggleSelected(dish: Dish)
        fun onStartSelecting(dish: Dish)
    }

    object Diff : DiffUtil.ItemCallback<DishRow>() {
        override fun areItemsTheSame(a: DishRow, b: DishRow) = a.dish.itemId == b.dish.itemId
        override fun areContentsTheSame(a: DishRow, b: DishRow) = a == b
    }

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val check: CheckBox = view.findViewById(R.id.dishCheck)
        val image: ImageView = view.findViewById(R.id.dishImage)
        val name: TextView = view.findViewById(R.id.dishName)
        val meta: TextView = view.findViewById(R.id.dishMeta)
        val price: TextView = view.findViewById(R.id.dishPrice)
        val more: TextView = view.findViewById(R.id.dishMore)
        val status: TextView = view.findViewById(R.id.dishStatus)
        val schedule: TextView = view.findViewById(R.id.dishSchedule)
        val stock: TextView = view.findViewById(R.id.dishStock)
        val updated: TextView = view.findViewById(R.id.dishUpdated)
        val actions: View = view.findViewById(R.id.dishActions)
        val minus: View = view.findViewById(R.id.dishMinus)
        val plus: View = view.findViewById(R.id.dishPlus)
        val setStock: View = view.findViewById(R.id.dishSetStock)
        val edit: View = view.findViewById(R.id.dishEdit)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder(
        LayoutInflater.from(parent.context).inflate(R.layout.item_menu_dish, parent, false)
    )

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val row = getItem(position)
        val dish = row.dish
        val context = holder.itemView.context

        holder.name.text = dish.name.ifBlank { "Unnamed dish" }
        holder.meta.text = listOf(
            dish.category.ifBlank { "No category" }, dish.foodType.label, dish.sku
        ).filter { it.isNotBlank() }.joinToString("  •  ")
        holder.price.text = priceText(dish, ContextCompat.getColor(context, R.color.menu_text_muted))
        holder.status.text = dish.status.label
        holder.status.setTextColor(ContextCompat.getColor(context, dish.status.color))
        holder.schedule.text =
            if (dish.manuallyEnabled && !dish.inSchedule) "Outside serving hours" else ""
        holder.stock.text = dish.stockText
        holder.updated.text = dish.updatedAtMs?.let {
            val now = System.currentTimeMillis()
            // Also covers a device clock slightly behind the server's.
            if (now - it < DateUtils.MINUTE_IN_MILLIS) "Updated just now"
            else "Updated " + DateUtils.getRelativeTimeSpanString(it, now, DateUtils.MINUTE_IN_MILLIS)
        } ?: "Not updated yet"

        if (dish.imageUrl.isBlank()) {
            Glide.with(holder.image).clear(holder.image)
            holder.image.setImageResource(R.drawable.menu_dish_placeholder)
        } else {
            Glide.with(holder.image).load(dish.imageUrl)
                .placeholder(R.drawable.menu_dish_placeholder)
                .error(R.drawable.menu_dish_placeholder)
                .centerCrop().into(holder.image)
        }

        holder.check.visibility = if (row.selecting) View.VISIBLE else View.GONE
        holder.check.isChecked = row.selected
        holder.check.contentDescription = "Select ${dish.name}"
        holder.check.setOnClickListener { actions.onToggleSelected(dish) }
        holder.actions.visibility = if (row.selecting) View.GONE else View.VISIBLE
        holder.more.visibility = if (row.selecting) View.GONE else View.VISIBLE
        holder.itemView.setOnClickListener(
            if (row.selecting) View.OnClickListener { actions.onToggleSelected(dish) } else null
        )
        holder.itemView.isClickable = row.selecting
        holder.itemView.setOnLongClickListener {
            if (!row.selecting) actions.onStartSelecting(dish)
            true
        }

        val enabled = !row.busy
        holder.itemView.alpha = if (row.busy) 0.6f else 1f
        holder.minus.isEnabled = enabled && dish.trackStock && dish.availableQuantity > 0
        holder.plus.isEnabled = enabled && dish.trackStock
        holder.setStock.isEnabled = enabled
        holder.edit.isEnabled = enabled
        holder.more.isEnabled = enabled
        holder.minus.contentDescription = "Remove one ${dish.name}"
        holder.plus.contentDescription = "Add one ${dish.name}"
        holder.setStock.contentDescription = "Update stock of ${dish.name}"
        holder.edit.contentDescription = "Edit ${dish.name}"
        holder.more.contentDescription = "More actions for ${dish.name}"
        holder.minus.setOnClickListener { actions.onChangeByOne(dish, false) }
        holder.plus.setOnClickListener { actions.onChangeByOne(dish, true) }
        holder.setStock.setOnClickListener { actions.onStock(dish) }
        holder.edit.setOnClickListener { actions.onEdit(dish) }
        holder.more.setOnClickListener { actions.onMore(dish, it) }
    }

    private fun priceText(dish: Dish, muted: Int): CharSequence {
        if (dish.discountedPrice == null) return MenuRules.rupees(dish.price)
        val text = SpannableStringBuilder(MenuRules.rupees(dish.price)).append("  ")
        val start = text.length
        text.append(MenuRules.rupees(dish.listPrice))
        text.setSpan(StrikethroughSpan(), start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        text.setSpan(ForegroundColorSpan(muted), start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return text
    }
}
