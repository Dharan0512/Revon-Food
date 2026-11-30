package com.revon.revoncustomer.ui

import android.content.Context
import android.view.Gravity
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import com.google.android.material.imageview.ShapeableImageView
import com.google.android.material.shape.ShapeAppearanceModel
import com.revon.revoncustomer.R
import com.revon.revoncustomer.data.Cart
import com.revon.revoncustomer.data.Dish
import com.revon.revoncustomer.data.FavouritesStore
import com.revon.revoncustomer.data.Money

/** Dish details. Variants and add-ons are information only: the server cannot take them yet. */
internal object DishSheet {
    fun show(context: Context, dish: Dish, open: Boolean) {
        val sheet = RevonSheet(context, "")
        val image = ShapeableImageView(context).apply {
            shapeAppearanceModel = ShapeAppearanceModel.builder(context, R.style.Shape_Revon_Large, 0).build()
            setBackgroundColor(context.color(R.color.revon_soft))
        }
        sheet.add(image, 0, context.dp(220))
        image.photo(dish.imageUrl, dish.fallbackArt)
        sheet.add(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(FoodMarkView(context).apply { type = dish.foodType }, LinearLayout.LayoutParams(context.dp(18), context.dp(18)))
            addView(context.textView(listOfNotNull(dish.foodType.label, dish.category.ifBlank { null }, dish.prepMinutes?.let { "$it min to prepare" })
                .joinToString("  •  "), R.style.Text_Revon_Caption),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = context.dp(8) })
            addView(ImageView(context).apply {
                val pad = context.dp(12)
                setPadding(pad, pad, pad, pad)
                setBackgroundResource(R.drawable.bg_icon_button)
                bindHeart(this, dish.id in FavouritesStore.current.dishes, dish.name)
                setOnClickListener {
                    bindHeart(this, FavouritesStore.toggleDish(context, dish.id), dish.name)
                    pulse()
                }
            }, LinearLayout.LayoutParams(context.dp(48), context.dp(48)))
        }, 12)
        sheet.add(context.textView(dish.name, R.style.Text_Revon_Title).apply { heading(this) }, 2)
        sheet.add(context.textView(dish.priceText(context), R.style.Text_Revon_Heading), 4)
        if (dish.description.isNotBlank()) sheet.add(context.textView(dish.description, R.style.Text_Revon_Body, R.color.revon_muted_strong), 10)
        fun options(title: String, values: List<com.revon.revoncustomer.data.DishOption>) {
            if (values.isEmpty()) return
            sheet.add(context.textView(title, R.style.Text_Revon_Subtitle), 16)
            sheet.add(context.textView(values.joinToString("\n") { "${it.name}  ·  ${Money.rupees(it.price)}" }, R.style.Text_Revon_Body, R.color.revon_muted_strong), 4)
        }
        options("Also comes in", dish.variants)
        options("Add-ons", dish.addOns)
        if (dish.variants.isNotEmpty() || dish.addOns.isNotEmpty()) {
            sheet.add(context.textView("Choosing these in the app is not available yet.", R.style.Text_Revon_Caption), 6)
        }
        val orderable = open && dish.maxQuantity > 0
        if (orderable) {
            dish.onlyLeft?.let { sheet.add(context.textView("Only $it left", R.style.Text_Revon_Caption, R.color.revon_error), 12) }
            val stepper = StepperView(context).apply { prominent = true }
            fun bind() = stepper.bind(dish.name, Cart.current.quantity(dish.restaurantId, dish.id), dish.maxQuantity)
            bind()
            stepper.onChange = { CartActions.change(stepper, dish, it, open) }
            val observer = androidx.lifecycle.Observer<com.revon.revoncustomer.data.CartState> { bind() }
            Cart.state.observeForever(observer)
            sheet.dialog.setOnDismissListener { Cart.state.removeObserver(observer) }
            sheet.add(stepper, 16, context.dp(54))
        } else {
            sheet.add(context.textView(
                if (dish.soldOut) "Sold out" else if (dish.maxQuantity == 0) "Unavailable right now" else "The restaurant is closed right now",
                R.style.Text_Revon_Label, R.color.revon_error
            ).apply {
                gravity = Gravity.CENTER
                setBackgroundResource(R.drawable.bg_error_soft)
                minHeight = context.dp(54)
            }, 16)
        }
        sheet.show()
    }
}
