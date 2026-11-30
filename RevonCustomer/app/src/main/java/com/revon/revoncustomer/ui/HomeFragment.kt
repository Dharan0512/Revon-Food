package com.revon.revoncustomer.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.widget.NestedScrollView
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import androidx.viewpager2.widget.MarginPageTransformer
import androidx.viewpager2.widget.ViewPager2
import com.bumptech.glide.Glide
import com.google.firebase.auth.FirebaseAuth
import com.revon.revoncustomer.HomeActivity
import com.revon.revoncustomer.NotificationsActivity
import com.revon.revoncustomer.R
import com.revon.revoncustomer.data.Cart
import com.revon.revoncustomer.data.Catalog
import com.revon.revoncustomer.data.CatalogState
import com.revon.revoncustomer.data.Dish
import com.revon.revoncustomer.data.FavouritesStore
import com.revon.revoncustomer.data.Filters
import com.revon.revoncustomer.data.Order
import com.revon.revoncustomer.data.Phase
import com.revon.revoncustomer.data.Place
import com.revon.revoncustomer.data.SortBy

class HomeFragment : Fragment(R.layout.fragment_home), HomeActivity.Tab {
    private val home get() = requireActivity() as HomeActivity
    private lateinit var sections: LinearLayout
    private lateinit var stateView: StateView
    private lateinit var refresh: SwipeRefreshLayout
    private var builtKeys: List<String> = emptyList()
    private val dishLists = mutableMapOf<String, DishTileAdapter>()
    private val placeLists = mutableMapOf<String, PlaceAdapter>()
    private var offerAdapter: OfferAdapter? = null
    private var dots: LinearLayout? = null
    private var categoryAdapter: CategoryAdapter? = null
    private var open: Map<String, Boolean> = emptyMap()

    private class Section(
        val key: String, val title: String, val subtitle: String? = null,
        val dishes: List<Dish>? = null, val places: List<Place>? = null, val grid: Boolean = false,
        val seeAll: (() -> Unit)? = null
    )

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        sections = view.findViewById(R.id.homeSections)
        stateView = view.findViewById(R.id.homeState)
        refresh = view.findViewById(R.id.homeRefresh)
        builtKeys = emptyList()
        refresh.setColorSchemeResources(R.color.revon_ink)
        refresh.setOnRefreshListener { home.catalog.refresh(); refresh.postDelayed({ refresh.isRefreshing = false }, 900) }
        view.findViewById<View>(R.id.homeLocation).setOnClickListener { home.location.showOptions() }
        view.findViewById<View>(R.id.homeSearch).setOnClickListener { home.explore(focusSearch = true) }
        view.findViewById<View>(R.id.homeBell).setOnClickListener {
            startActivity(Intent(requireContext(), NotificationsActivity::class.java))
        }
        view.findViewById<ImageView>(R.id.homeAvatar).apply {
            setOnClickListener { home.openTab(R.id.navProfile) }
            FirebaseAuth.getInstance().currentUser?.photoUrl?.let {
                setPadding(0, 0, 0, 0)
                scaleType = ImageView.ScaleType.CENTER_CROP
                Glide.with(this).load(it).circleCrop().error(R.drawable.ic_user).into(this)
            }
        }
        showLocation()
        home.catalog.state.observe(viewLifecycleOwner) { render(it, home.catalog.orders.value) }
        home.catalog.orders.observe(viewLifecycleOwner) { orders ->
            home.catalog.state.value?.let { render(it, orders) }
        }
        Cart.state.observe(viewLifecycleOwner) { dishLists.values.forEach { it.onCartChanged() } }
        FavouritesStore.state.observe(viewLifecycleOwner) {
            placeLists.values.forEach { it.notifyItemRangeChanged(0, it.itemCount, Unit) }
        }
    }

    override fun scrollToTop() { view?.findViewById<NestedScrollView>(R.id.homeScroll)?.smoothScrollTo(0, 0) }

    fun showLocation() {
        val text = view?.findViewById<TextView>(R.id.homeLocationText) ?: return
        val place = DeliveryLocation.selected(requireContext())
        text.text = place?.let { listOf(it.nickname, it.area).filter(String::isNotBlank).joinToString(" · ") }
            ?: "Choose delivery location"
        view?.findViewById<View>(R.id.homeLocation)?.contentDescription = "Delivery location: ${text.text}. Change"
    }

    private fun render(state: CatalogState, orders: List<Order>?) {
        open = state.places.associate { it.restaurant.id to it.restaurant.isOpen }
        when (state.phase) {
            Phase.READY -> {
                stateView.show(false)
                renderSections(state, orders.orEmpty())
            }
            Phase.LOADING -> showSkeleton()
            else -> {
                clearSections()
                stateView.show(true)
                when (state.phase) {
                    Phase.NEEDS_LOCATION -> stateView.set(R.drawable.art_pin, "Where are you today?",
                        "Choose a delivery location to see the restaurants that deliver to you.", "Choose location") { home.location.showOptions() }
                    Phase.EMPTY -> stateView.set(R.drawable.art_empty_search, "No restaurants here yet", state.message, "Change location") { home.location.showOptions() }
                    Phase.OFFLINE -> stateView.set(R.drawable.art_offline, "You seem to be offline",
                        "We could not confirm which restaurants are open. Check your connection.", "Try again") { home.catalog.refresh() }
                    else -> stateView.set(R.drawable.art_offline, "Something went wrong", state.message, "Try again") { home.catalog.refresh() }
                }
            }
        }
    }

    private fun clearSections() {
        sections.removeAllViews()
        builtKeys = emptyList()
        dishLists.clear()
        placeLists.clear()
        offerAdapter = null
        categoryAdapter = null
    }

    private fun showSkeleton() {
        if (builtKeys == listOf("skeleton")) return
        clearSections()
        stateView.show(false)
        builtKeys = listOf("skeleton")
        val context = requireContext()
        fun block(height: Int, top: Int) = sections.addView(SkeletonView(context), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, context.dp(height)
        ).apply { setMargins(context.dp(20), context.dp(top), context.dp(20), 0) })
        block(196, 20); block(96, 24); block(24, 32); block(200, 14); block(200, 18)
        sections.contentDescription = "Finding restaurants near you"
    }

    private fun renderSections(state: CatalogState, orders: List<Order>) {
        val places = state.places
        val limit = 10
        val offers = Catalog.offers(places).take(6)
        val categories = Catalog.categories(places)
        val again = Catalog.orderAgain(places, orders).take(limit)
        val personal = orders.isNotEmpty() || FavouritesStore.current.dishes.isNotEmpty()
        val recommended = Catalog.recommended(places, orders, FavouritesStore.current.dishes)
            .filterNot { it in again }.take(limit)
        val list = buildList {
            add(Section("popular", "Popular near you", "Open kitchens around you", places = Catalog.popular(places).take(8)) {
                home.explore()
            })
            if (again.isNotEmpty()) add(Section("again", "Order again", "Your recent dishes, ready when you are", dishes = again))
            if (recommended.isNotEmpty()) add(Section(
                "recommended", if (personal) "Recommended for you" else "Dishes to try",
                if (personal) "Picked from what you order and save" else "From restaurants near you", dishes = recommended))
            val best = Catalog.bestsellers(places).take(limit)
            if (best.isNotEmpty()) add(Section("best", "Bestsellers", "Ordered the most around you", dishes = best))
            val budget = Catalog.budget(places).take(limit)
            if (budget.isNotEmpty()) add(Section("budget", "Under ₹${Catalog.BUDGET_LIMIT}", "Good food, small price", dishes = budget))
            val top = Catalog.topRated(places).take(8)
            if (top.isNotEmpty()) add(Section("top", "Top rated", "Loved by customers", places = top) {
                home.explore(Filters(minRating = 4.0, sort = SortBy.RATING))
            })
            if (offers.isNotEmpty()) add(Section("offers", "Offers for you", "Lower prices right now", dishes = Catalog.offers(places).take(limit)) {
                home.explore(Filters(offers = true))
            })
            add(Section("all", "All restaurants", "${places.size} within 5 km", places = Catalog.popular(places), grid = true))
        }
        val keys = listOf("hero") + (if (categories.isEmpty()) emptyList() else listOf("categories")) + list.map { it.key }
        if (keys != builtKeys) build(keys, list)
        offerAdapter?.submitList(offers) { updateDots(0) }
        categoryAdapter?.submitList(categories)
        list.forEach { s ->
            dishLists[s.key]?.submitList(s.dishes)
            placeLists[s.key]?.submitList(s.places)
        }
    }

    private fun build(keys: List<String>, list: List<Section>) {
        clearSections()
        sections.contentDescription = null
        builtKeys = keys
        sections.addView(hero())
        if ("categories" in keys) {
            categoryAdapter = CategoryAdapter { home.explore(category = it) }
            sections.addView(sectionView("What are you craving?", null, null).also {
                horizontal(it.findViewById(R.id.sectionList), categoryAdapter!!)
            })
        }
        list.forEach { s ->
            val view = sectionView(s.title, s.subtitle, s.seeAll)
            val recycler = view.findViewById<RecyclerView>(R.id.sectionList)
            if (s.dishes != null) {
                val adapter = DishTileAdapter { openRestaurant(requireContext(), it.restaurantId, it.restaurantName, it.id) }
                adapter.isOpen = { open[it.restaurantId] == true }
                dishLists[s.key] = adapter
                horizontal(recycler, adapter)
            } else if (s.grid) {
                val adapter = PlaceAdapter()
                placeLists[s.key] = adapter
                recycler.layoutManager = GridLayoutManager(requireContext(), columns(requireContext()))
                recycler.isNestedScrollingEnabled = false
                recycler.adapter = adapter
            } else {
                val adapter = PlaceAdapter(280)
                placeLists[s.key] = adapter
                horizontal(recycler, adapter)
            }
            sections.addView(view)
        }
    }

    private fun sectionView(title: String, subtitle: String?, seeAll: (() -> Unit)?): View {
        val view = layoutInflater.inflate(R.layout.view_section, sections, false)
        view.findViewById<TextView>(R.id.sectionTitle).apply { text = title; heading(this) }
        view.findViewById<TextView>(R.id.sectionSubtitle).apply { text = subtitle; show(subtitle != null) }
        view.findViewById<TextView>(R.id.sectionAction).apply {
            show(seeAll != null)
            contentDescription = "See all, $title"
            setOnClickListener { seeAll?.invoke() }
        }
        return view
    }

    private fun horizontal(list: RecyclerView, adapter: RecyclerView.Adapter<*>) {
        list.layoutManager = LinearLayoutManager(requireContext(), RecyclerView.HORIZONTAL, false)
        list.adapter = adapter
        list.itemAnimator = null
        ViewCompat.setNestedScrollingEnabled(list, false)
    }

    private fun hero(): View {
        val context = requireContext()
        val wide = resources.configuration.screenWidthDp >= 600
        val adapter = OfferAdapter { home.explore() }
        offerAdapter = adapter
        val pager = ViewPager2(context).apply {
            this.adapter = adapter
            offscreenPageLimit = 1
            (getChildAt(0) as RecyclerView).apply {
                val side = context.dp(if (wide) 90 else 14)
                setPadding(side, 0, side, 0)
                clipToPadding = false
                overScrollMode = View.OVER_SCROLL_NEVER
            }
            setPageTransformer(MarginPageTransformer(0))
            registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
                override fun onPageSelected(position: Int) = updateDots(position)
            })
        }
        dots = LinearLayout(context).apply { gravity = android.view.Gravity.CENTER }
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(pager, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, context.dp(if (wide) 250 else 206) +
                // Larger text needs a taller card, or the button is cut off.
                context.dp(((resources.configuration.fontScale - 1f).coerceAtLeast(0f) * 170).toInt()))
                .apply { topMargin = context.dp(18) })
            addView(dots, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, context.dp(8)).apply { topMargin = context.dp(12) })
        }
    }

    private fun updateDots(selected: Int) {
        val row = dots ?: return
        val count = offerAdapter?.itemCount ?: 0
        row.show(count > 1)
        row.removeAllViews()
        repeat(if (count > 1) count else 0) { i ->
            row.addView(View(row.context).apply {
                setBackgroundResource(if (i == selected) R.drawable.bg_badge_ink else R.drawable.bg_handle)
            }, LinearLayout.LayoutParams(row.context.dp(if (i == selected) 20 else 6), row.context.dp(6)).apply {
                marginStart = row.context.dp(3)
                marginEnd = row.context.dp(3)
            })
        }
    }
}

internal fun columns(context: android.content.Context): Int = when {
    context.resources.configuration.screenWidthDp >= 1000 -> 3
    context.resources.configuration.screenWidthDp >= 600 -> 2
    else -> 1
}
