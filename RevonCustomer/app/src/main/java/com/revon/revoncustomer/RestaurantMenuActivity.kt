package com.revon.revoncustomer

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearSmoothScroller
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.AppBarLayout
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.tabs.TabLayout
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MetadataChanges
import com.revon.revoncustomer.data.Cart
import com.revon.revoncustomer.data.Catalog
import com.revon.revoncustomer.data.Dish
import com.revon.revoncustomer.data.FavouritesStore
import com.revon.revoncustomer.data.FoodType
import com.revon.revoncustomer.data.Place
import com.revon.revoncustomer.data.Restaurant
import com.revon.revoncustomer.ui.DishRowAdapter
import com.revon.revoncustomer.ui.DishSheet
import com.revon.revoncustomer.ui.RevonActivity
import com.revon.revoncustomer.ui.SingleViewAdapter
import com.revon.revoncustomer.ui.StateView
import com.revon.revoncustomer.ui.applyInsets
import com.revon.revoncustomer.ui.bindCartBar
import com.revon.revoncustomer.ui.bindHeart
import com.revon.revoncustomer.ui.columns
import com.revon.revoncustomer.ui.dp
import com.revon.revoncustomer.ui.fallbackArt
import com.revon.revoncustomer.ui.fillSkeleton
import com.revon.revoncustomer.ui.friendly
import com.revon.revoncustomer.ui.heading
import com.revon.revoncustomer.ui.photo
import com.revon.revoncustomer.ui.pulse
import com.revon.revoncustomer.ui.show
import com.revon.revoncustomer.ui.textView
import java.util.Locale

/** One restaurant with its live menu: availability and stock change on screen as they change. */
class RestaurantMenuActivity : RevonActivity() {

    private val db = FirebaseFirestore.getInstance()
    private val handler = Handler(Looper.getMainLooper())
    private var restaurantId = ""
    private var restaurant: Restaurant? = null
    private var dishes: List<Dish>? = null
    private var listeners: List<ListenerRegistration> = emptyList()
    private var openDish: String? = null
    private var vegOnly = false
    private var query = ""

    private lateinit var list: RecyclerView
    private lateinit var tabs: TabLayout
    private lateinit var stateView: StateView
    private val sections = mutableListOf<Pair<String, DishRowAdapter>>()
    private var concat = ConcatAdapter()
    private var syncingTabs = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_restaurant_menu)
        applyInsets(findViewById(R.id.screenHeader), findViewById(R.id.menuBottom))
        bindCartBar()
        restaurantId = intent.getStringExtra("restaurantId").orEmpty()
        val name = intent.getStringExtra("restaurantName") ?: "Restaurant"
        openDish = if (savedInstanceState == null) intent.getStringExtra("dishId") else null
        vegOnly = savedInstanceState?.getBoolean("veg") ?: false

        list = findViewById(R.id.menuContainer)
        tabs = findViewById(R.id.menuTabs)
        stateView = findViewById(R.id.menuState)
        findViewById<View>(R.id.screenBack).setOnClickListener { finish() }
        findViewById<TextView>(R.id.menuName).apply { text = name; heading(this) }
        findViewById<TextView>(R.id.screenTitle).apply { text = name; alpha = 0f }
        findViewById<LinearLayout>(R.id.menuSkeleton).fillSkeleton(4, 120)
        findViewById<ImageView>(R.id.menuCover).photo("")
        findViewById<AppBarLayout>(R.id.menuAppBar).addOnOffsetChangedListener { _, offset ->
            findViewById<View>(R.id.screenTitle).alpha = ((-offset - dp(190)) / dp(60).toFloat()).coerceIn(0f, 1f)
        }
        findViewById<ImageView>(R.id.screenAction).apply {
            visibility = View.VISIBLE
            bindHeart(this, restaurantId in FavouritesStore.current.restaurants, name)
            setOnClickListener {
                bindHeart(this, FavouritesStore.toggleRestaurant(this@RestaurantMenuActivity, restaurantId), name)
                pulse()
            }
        }
        val span = columns(this).coerceAtMost(2)
        list.layoutManager = GridLayoutManager(this, span).apply {
            spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                override fun getSpanSize(position: Int): Int {
                    val wrapped = concat.getWrappedAdapterAndPosition(position)
                    val adapter = wrapped.first
                    val local = wrapped.second
                    // Headers, and a last dish with no neighbour, take the whole row.
                    val alone = adapter.itemCount % span == 1 && local == adapter.itemCount - 1
                    return if (adapter is SingleViewAdapter || (span > 1 && alone)) span else 1
                }
            }
        }
        list.itemAnimator = null
        list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) = followScroll()
        })
        findViewById<EditText>(R.id.menuSearch).doAfterTextChanged {
            query = it?.toString().orEmpty().trim()
            renderMenu()
        }
        findViewById<Chip>(R.id.menuVeg).apply {
            isChecked = vegOnly
            setOnCheckedChangeListener { _, on -> vegOnly = on; renderMenu() }
        }
        tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) { if (!syncingTabs) scrollToSection(tab.position) }
            override fun onTabReselected(tab: TabLayout.Tab) = scrollToSection(tab.position)
            override fun onTabUnselected(tab: TabLayout.Tab) = Unit
        })
        Cart.state.observe(this) { sections.forEach { it.second.onCartChanged() } }

        if (restaurantId.isBlank()) showProblem("Restaurant not found", "Go back and choose a restaurant again.", null)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("veg", vegOnly)
        super.onSaveInstanceState(outState)
    }

    override fun onStart() {
        super.onStart()
        if (restaurantId.isNotBlank()) listen()
    }

    override fun onStop() {
        handler.removeCallbacksAndMessages(null)
        listeners.forEach { it.remove() }
        listeners = emptyList()
        super.onStop()
    }

    private fun listen() {
        listeners.forEach { it.remove() }
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({
            if (dishes == null) showProblem("You seem to be offline", "We could not confirm this menu. Check your connection.", "Try again")
        }, 9_000)
        val ref = db.collection("restaurants").document(restaurantId)
        listeners = listOf(
            ref.addSnapshotListener(MetadataChanges.INCLUDE) { doc, error ->
                if (error != null) {
                    Log.e("RevonMenu", "Restaurant listener failed", error)
                    showProblem("This restaurant could not load", error.friendly(), "Try again")
                    return@addSnapshotListener
                }
                if (doc == null || doc.metadata.isFromCache) return@addSnapshotListener
                if (!doc.exists() || doc.getBoolean("isApproved") != true) {
                    restaurant = null
                    showProblem("No longer available", "This restaurant is not on Revon right now.", null)
                    return@addSnapshotListener
                }
                restaurant = Restaurant.from(doc.id, doc.data.orEmpty())
                renderInfo()
                renderMenu()
            },
            ref.collection("menuItems").addSnapshotListener(MetadataChanges.INCLUDE) { docs, error ->
                if (error != null) {
                    Log.e("RevonMenu", "Menu listener failed", error)
                    showProblem("The menu could not load", error.friendly(), "Try again")
                    return@addSnapshotListener
                }
                // Availability and stock are only trusted when they come from the server.
                if (docs == null || docs.metadata.isFromCache) return@addSnapshotListener
                val name = restaurant?.name ?: intent.getStringExtra("restaurantName") ?: "Restaurant"
                val next = docs.mapNotNull { Dish.from(it.id, restaurantId, name, it.data) }
                if (next == dishes && sections.isNotEmpty()) return@addSnapshotListener
                dishes = next
                if (Cart.current.restaurantId == restaurantId) Cart.refresh(this, next.associateBy { it.id }, name)
                renderInfo()
                renderMenu()
            }
        )
    }

    private fun showProblem(title: String, message: String, action: String?) {
        findViewById<View>(R.id.menuSkeleton).show(false)
        findViewById<View>(R.id.menuPinned).show(false)
        list.show(false)
        stateView.show(true)
        // Bring the message and its button into view on small screens.
        findViewById<AppBarLayout>(R.id.menuAppBar).setExpanded(false, true)
        stateView.set(R.drawable.art_offline, title, message, action) {
            stateView.show(false)
            findViewById<AppBarLayout>(R.id.menuAppBar).setExpanded(true, true)
            findViewById<View>(R.id.menuSkeleton).show(true)
            listen()
        }
    }

    private fun renderInfo() {
        val r = restaurant ?: return
        val place = Place(r, dishes.orEmpty())
        findViewById<TextView>(R.id.menuName).text = r.name
        findViewById<TextView>(R.id.screenTitle).text = r.name
        findViewById<ImageView>(R.id.menuCover).photo(place.coverUrl, place.dishes.firstOrNull()?.fallbackArt ?: R.drawable.art_dish)
        findViewById<TextView>(R.id.menuCuisine).apply { text = r.cuisines.joinToString(", "); show(text.isNotBlank()) }
        findViewById<TextView>(R.id.menuDescription).apply { text = r.description; show(r.description.isNotBlank()) }
        findViewById<TextView>(R.id.menuAddress).apply { text = r.address; show(r.address.isNotBlank()) }
        findViewById<View>(R.id.menuClosed).show(!r.isOpen)
        val facts = findViewById<ChipGroup>(R.id.menuFacts)
        facts.removeAllViews()
        listOfNotNull(
            if (r.isOpen) "Open now" else null,
            r.rating?.let { String.format(Locale.US, "★ %.1f", it) },
            r.deliveryMinutes?.let { "$it min" },
            "Pure veg".takeIf { place.isPureVeg },
            place.bestDiscount?.let { "Up to $it% off" }
        ).forEach { fact ->
            facts.addView(textView(fact, R.style.Text_Revon_Caption, if (fact == "Open now") R.color.revon_success else R.color.revon_ink).apply {
                setBackgroundResource(
                    when {
                        fact == "Open now" -> R.drawable.bg_badge_success
                        fact.endsWith("off") -> R.drawable.bg_badge_yellow
                        else -> R.drawable.bg_badge_soft
                    }
                )
                setPadding(dp(10), dp(6), dp(10), dp(6))
            })
        }
        facts.show(facts.childCount > 0)
    }

    private fun renderMenu() {
        val r = restaurant ?: return
        val all = dishes ?: return
        handler.removeCallbacksAndMessages(null)
        findViewById<View>(R.id.menuSkeleton).show(false)
        findViewById<View>(R.id.menuPinned).show(all.isNotEmpty())
        val shown = all.filter { (!vegOnly || it.foodType == FoodType.VEG) && (query.isEmpty() || Catalog.matches(it, query)) }
        list.show(shown.isNotEmpty())
        stateView.show(shown.isEmpty())
        if (all.isEmpty()) stateView.set(R.drawable.art_dish, "Menu coming soon", "${r.name} has not added any dishes yet.")
        else if (shown.isEmpty()) stateView.set(R.drawable.art_empty_search, "No dishes match", "Try another search or turn off Veg only.", "Show full menu") {
            findViewById<EditText>(R.id.menuSearch).setText("")
            findViewById<Chip>(R.id.menuVeg).isChecked = false
        }
        // Dishes that can be ordered come first inside each section.
        val next = Catalog.sections(shown).map { (title, list) -> title to list.sortedByDescending { it.maxQuantity > 0 } }
        if (next.map { it.first } != sections.map { it.first }) rebuild(next.map { it.first })
        next.forEachIndexed { i, (_, list) -> sections[i].second.submitList(list) }
        sections.forEach { (_, adapter) -> adapter.notifyItemRangeChanged(0, adapter.itemCount, Unit) }

        openDish?.let { id ->
            openDish = null
            all.firstOrNull { it.id == id }?.let { showDish(it) }
        }
    }

    private fun showDish(dish: Dish) {
        if (!isFinishing && !isDestroyed) DishSheet.show(this, dish, restaurant?.isOpen == true)
    }

    private fun rebuild(titles: List<String>) {
        sections.clear()
        concat = ConcatAdapter()
        titles.forEach { title ->
            val adapter = DishRowAdapter(false) { dish -> showDish(dishes?.firstOrNull { it.id == dish.id } ?: dish) }
            adapter.isOpen = { restaurant?.isOpen == true }
            concat.addAdapter(SingleViewAdapter {
                textView(title, R.style.Text_Revon_Title).apply {
                    setPadding(dp(20), dp(22), dp(20), dp(2))
                    heading(this)
                }
            })
            concat.addAdapter(adapter)
            sections.add(title to adapter)
        }
        list.adapter = concat
        syncingTabs = true
        tabs.removeAllTabs()
        titles.forEach { tabs.addTab(tabs.newTab().setText(it)) }
        syncingTabs = false
        tabs.show(titles.size > 1)
    }

    private fun sectionStart(index: Int): Int = sections.take(index).sumOf { 1 + it.second.itemCount }

    private fun scrollToSection(index: Int) {
        if (index !in sections.indices) return
        findViewById<AppBarLayout>(R.id.menuAppBar).setExpanded(false, true)
        val scroller = object : LinearSmoothScroller(this) {
            override fun getVerticalSnapPreference() = SNAP_TO_START
        }
        scroller.targetPosition = sectionStart(index)
        list.layoutManager?.startSmoothScroll(scroller)
    }

    /** The highlighted category follows the list while the customer scrolls. */
    private fun followScroll() {
        if (list.scrollState == RecyclerView.SCROLL_STATE_IDLE || list.layoutManager?.isSmoothScrolling == true) return
        val first = (list.layoutManager as GridLayoutManager).findFirstVisibleItemPosition()
        val index = sections.indices.lastOrNull { sectionStart(it) <= first } ?: return
        if (tabs.selectedTabPosition != index) {
            syncingTabs = true
            tabs.selectTab(tabs.getTabAt(index))
            syncingTabs = false
        }
    }
}
