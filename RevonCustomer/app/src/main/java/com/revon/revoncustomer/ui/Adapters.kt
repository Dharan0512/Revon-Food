package com.revon.revoncustomer.ui

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.revon.revoncustomer.R
import com.revon.revoncustomer.RestaurantMenuActivity
import com.revon.revoncustomer.data.Cart
import com.revon.revoncustomer.data.CartRules
import com.revon.revoncustomer.data.Dish
import com.revon.revoncustomer.data.FavouritesStore
import com.revon.revoncustomer.data.FoodCategory
import com.revon.revoncustomer.data.Place
import java.util.Locale

internal fun openRestaurant(context: Context, id: String, name: String, dishId: String? = null) {
    context.startActivity(Intent(context, RestaurantMenuActivity::class.java).apply {
        putExtra("restaurantId", id)
        putExtra("restaurantName", name)
        dishId?.let { putExtra("dishId", it) }
    })
}

internal val FoodCategory.art: Int
    get() = when (this) {
        FoodCategory.BIRYANI -> R.drawable.art_biryani
        FoodCategory.PIZZA -> R.drawable.art_pizza
        FoodCategory.BURGER -> R.drawable.art_burger
        FoodCategory.SOUTH_INDIAN -> R.drawable.art_south_indian
        FoodCategory.CHINESE -> R.drawable.art_chinese
        FoodCategory.CHICKEN -> R.drawable.art_chicken
        FoodCategory.HEALTHY -> R.drawable.art_healthy
        FoodCategory.DESSERT -> R.drawable.art_dessert
        FoodCategory.BEVERAGE -> R.drawable.art_beverage
    }

/** A dish without a photo still gets a fitting illustration. */
internal val Dish.fallbackArt: Int
    get() = FoodCategory.entries.firstOrNull { it.matches(this) }?.art ?: R.drawable.art_dish

/** Every quantity change goes through here, so limits and the one-restaurant rule always apply. */
internal object CartActions {
    fun change(host: View, dish: Dish, wanted: Int, open: Boolean) {
        val context = host.context
        val now = Cart.current.quantity(dish.restaurantId, dish.id)
        if (wanted > now) {
            val refusal = when {
                !open -> "${dish.restaurantName} is closed right now."
                dish.soldOut -> "${dish.name} is sold out."
                dish.maxQuantity == 0 -> "${dish.name} is unavailable right now."
                wanted > dish.maxQuantity ->
                    if (dish.trackStock && dish.quantity < Dish.MAX_PER_DISH) "Only ${dish.maxQuantity} of ${dish.name} left."
                    else "You can order up to ${Dish.MAX_PER_DISH} of one dish."
                now == 0 && !Cart.conflictsWith(dish.restaurantId) && Cart.current.items.size >= CartRules.MAX_LINES ->
                    "You can order up to ${CartRules.MAX_LINES} different dishes at once."
                else -> null
            }
            if (refusal != null) {
                host.snack(refusal)
                return
            }
        }
        if (wanted > 0 && Cart.conflictsWith(dish.restaurantId)) {
            val other = Cart.current.restaurantName.ifBlank { "another restaurant" }
            MaterialAlertDialogBuilder(context)
                .setTitle("Start a new cart?")
                .setMessage("Your cart has dishes from $other. Adding this will replace them with ${dish.restaurantName}.")
                .setNegativeButton("Keep cart", null)
                .setPositiveButton("Start new") { _, _ -> Cart.setQuantity(context, dish, wanted) }
                .show()
            return
        }
        Cart.setQuantity(context, dish, wanted)
    }
}

/** Small parent for lists whose steppers follow the cart without redrawing photos. */
abstract class DishListAdapter<VH : RecyclerView.ViewHolder> : ListAdapter<Dish, VH>(Diff) {
    var isOpen: (Dish) -> Boolean = { true }

    object Diff : DiffUtil.ItemCallback<Dish>() {
        override fun areItemsTheSame(a: Dish, b: Dish) = a.id == b.id && a.restaurantId == b.restaurantId
        override fun areContentsTheSame(a: Dish, b: Dish) = a == b
    }

    fun onCartChanged() = notifyItemRangeChanged(0, itemCount, CART)

    protected fun bindStepper(stepper: StepperView, dish: Dish) {
        stepper.bind(dish.name, Cart.current.quantity(dish.restaurantId, dish.id), dish.maxQuantity)
        stepper.onChange = { CartActions.change(stepper, dish, it, isOpen(dish)) }
    }

    override fun onBindViewHolder(holder: VH, position: Int, payloads: MutableList<Any>) {
        if (payloads.isNotEmpty() && payloads.all { it === CART }) bindCart(holder, getItem(position))
        else onBindViewHolder(holder, position)
    }

    abstract fun bindCart(holder: VH, dish: Dish)

    private companion object { val CART = Any() }
}

class DishTileAdapter(private val onClick: (Dish) -> Unit) : DishListAdapter<DishTileAdapter.Holder>() {
    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val image: ImageView = view.findViewById(R.id.tileImage)
        val offer: TextView = view.findViewById(R.id.tileOffer)
        val stepper: StepperView = view.findViewById(R.id.tileStepper)
        val mark: FoodMarkView = view.findViewById(R.id.tileMark)
        val name: TextView = view.findViewById(R.id.tileName)
        val restaurant: TextView = view.findViewById(R.id.tileRestaurant)
        val price: TextView = view.findViewById(R.id.tilePrice)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_dish_tile, parent, false)
        (view.layoutParams as ViewGroup.MarginLayoutParams).setMargins(parent.context.dp(6), 0, parent.context.dp(6), 0)
        return Holder(view)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val dish = getItem(position)
        holder.image.photo(dish.imageUrl, dish.fallbackArt)
        holder.offer.show(dish.discountPercent != null)
        holder.offer.text = "${dish.discountPercent}% OFF"
        holder.mark.type = dish.foodType
        holder.name.text = dish.name
        holder.restaurant.text = dish.restaurantName
        holder.price.text = dish.priceText(holder.itemView.context)
        holder.itemView.setOnClickListener { onClick(dish) }
        bindCart(holder, dish)
    }

    override fun bindCart(holder: Holder, dish: Dish) = bindStepper(holder.stepper, dish)
}

class DishRowAdapter(private val showRestaurant: Boolean, private val onClick: (Dish) -> Unit) :
    DishListAdapter<DishRowAdapter.Holder>() {

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val image: ImageView = view.findViewById(R.id.rowImage)
        val badge: TextView = view.findViewById(R.id.rowBadge)
        val stepper: StepperView = view.findViewById(R.id.rowStepper)
        val unavailable: TextView = view.findViewById(R.id.rowUnavailable)
        val mark: FoodMarkView = view.findViewById(R.id.rowMark)
        val name: TextView = view.findViewById(R.id.rowName)
        val restaurant: TextView = view.findViewById(R.id.rowRestaurant)
        val price: TextView = view.findViewById(R.id.rowPrice)
        val description: TextView = view.findViewById(R.id.rowDescription)
        val left: TextView = view.findViewById(R.id.rowLeft)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder(
        LayoutInflater.from(parent.context).inflate(R.layout.item_dish_row, parent, false)
    )

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val dish = getItem(position)
        val orderable = dish.maxQuantity > 0 && isOpen(dish)
        holder.image.photo(dish.imageUrl, dish.fallbackArt)
        // Grey photo and no "Add": clearly not orderable, without hiding what it is.
        holder.image.colorFilter = if (dish.maxQuantity > 0) null else
            ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
        holder.image.alpha = if (dish.maxQuantity > 0) 1f else 0.55f
        holder.mark.type = dish.foodType
        holder.badge.show(dish.discountPercent != null && dish.maxQuantity > 0)
        holder.badge.setBackgroundResource(R.drawable.bg_badge_yellow)
        holder.badge.text = "${dish.discountPercent}% OFF"
        holder.name.text = dish.name
        holder.name.alpha = if (dish.maxQuantity > 0) 1f else 0.6f
        holder.restaurant.show(showRestaurant)
        holder.restaurant.text = dish.restaurantName
        holder.price.text = dish.priceText(holder.itemView.context)
        holder.description.show(dish.description.isNotBlank())
        holder.description.text = dish.description
        holder.left.show(dish.onlyLeft != null)
        holder.left.text = "Only ${dish.onlyLeft} left"
        holder.stepper.show(orderable)
        holder.unavailable.show(!orderable)
        holder.unavailable.text = when {
            dish.soldOut -> "Sold out"
            dish.maxQuantity == 0 -> "Unavailable"
            else -> "Closed"
        }
        holder.itemView.setOnClickListener { onClick(dish) }
        bindCart(holder, dish)
    }

    override fun bindCart(holder: Holder, dish: Dish) = bindStepper(holder.stepper, dish)
}

class PlaceAdapter(private val widthDp: Int? = null) : ListAdapter<Place, PlaceAdapter.Holder>(Diff) {
    object Diff : DiffUtil.ItemCallback<Place>() {
        override fun areItemsTheSame(a: Place, b: Place) = a.restaurant.id == b.restaurant.id
        override fun areContentsTheSame(a: Place, b: Place) = a == b
    }

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val image: ImageView = view.findViewById(R.id.cardImage)
        val offer: TextView = view.findViewById(R.id.cardOffer)
        val heart: ImageView = view.findViewById(R.id.cardHeart)
        val closed: View = view.findViewById(R.id.cardClosed)
        val name: TextView = view.findViewById(R.id.cardName)
        val rating: TextView = view.findViewById(R.id.cardRating)
        val meta: TextView = view.findViewById(R.id.cardMeta)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val c = parent.context
        val view = LayoutInflater.from(c).inflate(R.layout.item_restaurant_card, parent, false)
        (view.layoutParams as ViewGroup.MarginLayoutParams).apply {
            widthDp?.let { width = c.dp(it) }
            if (widthDp != null) setMargins(c.dp(6), 0, c.dp(6), 0) else setMargins(c.dp(6), c.dp(4), c.dp(6), c.dp(16))
        }
        return Holder(view)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val place = getItem(position)
        val r = place.restaurant
        holder.image.photo(place.coverUrl, place.dishes.firstOrNull()?.fallbackArt ?: R.drawable.art_dish)
        holder.image.alpha = if (r.isOpen) 1f else 0.6f
        holder.offer.show(place.bestDiscount != null)
        holder.offer.text = "UP TO ${place.bestDiscount}% OFF"
        holder.closed.show(!r.isOpen)
        holder.name.text = r.name
        holder.rating.show(r.rating != null)
        holder.rating.text = String.format(Locale.US, "★ %.1f", r.rating ?: 0.0)
        holder.meta.text = placeMeta(place)
        bindHeart(holder.heart, r.id in FavouritesStore.current.restaurants, r.name)
        holder.heart.setOnClickListener {
            bindHeart(holder.heart, FavouritesStore.toggleRestaurant(it.context, r.id), r.name)
            holder.heart.pulse()
        }
        holder.itemView.setOnClickListener { openRestaurant(it.context, r.id, r.name) }
    }
}

internal fun placeMeta(place: Place): String = listOfNotNull(
    place.restaurant.cuisines.joinToString(", ").ifBlank { null },
    place.restaurant.deliveryMinutes?.let { "$it min" },
    place.restaurant.distanceKm?.let { if (it < 0.1) "Very close" else String.format(Locale.US, "%.1f km away", it) },
    "Pure veg".takeIf { place.isPureVeg }
).joinToString("  •  ")

internal fun bindHeart(view: ImageView, on: Boolean, name: String) {
    view.setImageResource(if (on) R.drawable.ic_heart_filled else R.drawable.ic_heart)
    view.imageTintList = ColorStateList.valueOf(view.context.color(if (on) R.color.revon_error else R.color.revon_ink))
    view.contentDescription = if (on) "Remove $name from favourites" else "Add $name to favourites"
}

class CategoryAdapter(private val onClick: (FoodCategory) -> Unit) :
    ListAdapter<FoodCategory, CategoryAdapter.Holder>(object : DiffUtil.ItemCallback<FoodCategory>() {
        override fun areItemsTheSame(a: FoodCategory, b: FoodCategory) = a == b
        override fun areContentsTheSame(a: FoodCategory, b: FoodCategory) = true
    }) {
    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val art: ImageView = view.findViewById(R.id.categoryArt)
        val name: TextView = view.findViewById(R.id.categoryName)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder(
        LayoutInflater.from(parent.context).inflate(R.layout.item_category, parent, false).apply {
            (layoutParams as ViewGroup.MarginLayoutParams).setMargins(context.dp(6), 0, context.dp(6), 0)
        }
    )

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val category = getItem(position)
        holder.art.setImageResource(category.art)
        holder.name.text = category.label
        holder.itemView.setOnClickListener { onClick(category) }
    }
}

/** Offer slides: real discounted dishes, or one brand slide when there are none. */
class OfferAdapter(private val onBrand: () -> Unit) : ListAdapter<Dish, OfferAdapter.Holder>(DishListAdapter.Diff) {
    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val image: ImageView = view.findViewById(R.id.offerImage)
        val art: ImageView = view.findViewById(R.id.offerArt)
        val block: View = view.findViewById(R.id.offerBlock)
        val scrim: View = view.findViewById(R.id.offerScrim)
        val badge: TextView = view.findViewById(R.id.offerBadge)
        val title: TextView = view.findViewById(R.id.offerTitle)
        val text: TextView = view.findViewById(R.id.offerText)
        val action: TextView = view.findViewById(R.id.offerAction)
    }

    override fun getItemCount() = maxOf(1, super.getItemCount())

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder(
        LayoutInflater.from(parent.context).inflate(R.layout.item_offer, parent, false)
    )

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val dish = currentList.getOrNull(position)
        val context = holder.itemView.context
        val photo = !dish?.imageUrl.isNullOrBlank()
        holder.scrim.show(photo)
        // Large text needs the whole card; otherwise the words stay clear of the art.
        val art = !photo && context.resources.configuration.fontScale <= 1.15f
        holder.art.show(art)
        (holder.block.layoutParams as ViewGroup.MarginLayoutParams).marginEnd = context.dp(if (art) 136 else 0)
        holder.block.requestLayout()
        holder.art.setImageResource(dish?.fallbackArt ?: R.drawable.art_biryani)
        if (dish == null) {
            holder.image.setImageDrawable(null)
            holder.badge.show(false)
            holder.title.text = "Good food,\nclose by."
            holder.text.text = "Fresh from the kitchens around you"
            holder.action.text = "Explore restaurants"
            holder.itemView.setOnClickListener { onBrand() }
            return
        }
        if (dish.imageUrl.isBlank()) holder.image.setImageDrawable(null) else holder.image.photo(dish.imageUrl)
        holder.badge.show(true)
        holder.badge.text = "${dish.discountPercent}% OFF"
        holder.title.text = dish.name
        holder.text.text = android.text.SpannableStringBuilder("${dish.restaurantName}  •  ").append(dish.priceText(context, R.color.revon_disabled))
        holder.action.text = "Order now"
        holder.itemView.setOnClickListener { openRestaurant(context, dish.restaurantId, dish.restaurantName, dish.id) }
    }
}

/** One fixed view inside a ConcatAdapter. */
class SingleViewAdapter(private val create: (ViewGroup) -> View) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    var visible = true
        set(value) {
            if (field == value) return
            field = value
            if (value) notifyItemInserted(0) else notifyItemRemoved(0)
        }

    override fun getItemCount() = if (visible) 1 else 0
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val view = create(parent)
        (view.parent as? ViewGroup)?.removeView(view)
        if (view.layoutParams == null) view.layoutParams =
            RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        return object : RecyclerView.ViewHolder(view) {}.apply { setIsRecyclable(false) }
    }
    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) = Unit
}
