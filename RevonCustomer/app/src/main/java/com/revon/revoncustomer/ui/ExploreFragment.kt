package com.revon.revoncustomer.ui

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.revon.revoncustomer.HomeActivity
import com.revon.revoncustomer.R
import com.revon.revoncustomer.data.Cart
import com.revon.revoncustomer.data.Catalog
import com.revon.revoncustomer.data.CatalogState
import com.revon.revoncustomer.data.FavouritesStore
import com.revon.revoncustomer.data.Filters
import com.revon.revoncustomer.data.FoodCategory
import com.revon.revoncustomer.data.Phase
import com.revon.revoncustomer.data.Place
import com.revon.revoncustomer.data.RecentSearches
import com.revon.revoncustomer.data.SortBy

class ExploreFragment : Fragment(R.layout.fragment_explore), HomeActivity.Tab {
    private val home get() = requireActivity() as HomeActivity
    private lateinit var search: EditText
    private lateinit var chips: LinearLayout
    private lateinit var list: RecyclerView
    private lateinit var stateView: StateView
    private lateinit var hints: LinearLayout

    private var filters = Filters()
    private var category: FoodCategory? = null
    private var open: Map<String, Boolean> = emptyMap()

    private val dishAdapter = DishRowAdapter(true) { dish ->
        remember()
        openRestaurant(requireContext(), dish.restaurantId, dish.restaurantName, dish.id)
    }
    private val placeAdapter = PlaceAdapter()
    private lateinit var dishTitle: TextView
    private lateinit var placeTitle: TextView
    private lateinit var dishHeader: SingleViewAdapter
    private lateinit var placeHeader: SingleViewAdapter
    private lateinit var hintHeader: SingleViewAdapter

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val context = requireContext()
        savedInstanceState?.let { s ->
            filters = Filters(
                s.getBoolean("open"), s.getBoolean("veg"), s.getBoolean("offers"),
                s.getStringArrayList("cuisines").orEmpty().toSet(), s.getInt("price").takeIf { it > 0 },
                s.getDouble("rating").takeIf { it > 0 }, s.getInt("minutes").takeIf { it > 0 },
                SortBy.entries[s.getInt("sort")]
            )
            category = s.getString("category")?.let(FoodCategory::valueOf)
        }
        heading(view.findViewById(R.id.exploreTitle))
        search = view.findViewById(R.id.exploreSearch)
        chips = view.findViewById(R.id.exploreChips)
        list = view.findViewById(R.id.exploreList)
        stateView = view.findViewById(R.id.exploreState)
        hints = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        dishTitle = title()
        placeTitle = title()
        hintHeader = SingleViewAdapter { hints }
        dishHeader = SingleViewAdapter { dishTitle }
        placeHeader = SingleViewAdapter { placeTitle }

        dishAdapter.isOpen = { open[it.restaurantId] == true }
        val concat = ConcatAdapter(hintHeader, dishHeader, dishAdapter, placeHeader, placeAdapter)
        val span = columns(context)
        list.layoutManager = GridLayoutManager(context, span).apply {
            spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                override fun getSpanSize(position: Int): Int {
                    val adapter = concat.getWrappedAdapterAndPosition(position).first
                    return if (adapter is SingleViewAdapter) span else 1
                }
            }
        }
        list.adapter = concat
        list.itemAnimator = null

        search.doAfterTextChanged {
            view.findViewById<View>(R.id.exploreClear).show(!it.isNullOrEmpty())
            render()
        }
        search.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_SEARCH) {
                remember()
                keyboard(false)
            }
            true
        }
        view.findViewById<View>(R.id.exploreClear).setOnClickListener { search.setText("") }
        home.catalog.state.observe(viewLifecycleOwner) { render() }
        Cart.state.observe(viewLifecycleOwner) { dishAdapter.onCartChanged() }
        FavouritesStore.state.observe(viewLifecycleOwner) {
            placeAdapter.notifyItemRangeChanged(0, placeAdapter.itemCount, Unit)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("open", filters.openNow)
        outState.putBoolean("veg", filters.pureVeg)
        outState.putBoolean("offers", filters.offers)
        outState.putStringArrayList("cuisines", ArrayList(filters.cuisines))
        outState.putInt("price", filters.maxPrice ?: 0)
        outState.putDouble("rating", filters.minRating ?: 0.0)
        outState.putInt("minutes", filters.maxMinutes ?: 0)
        outState.putInt("sort", filters.sort.ordinal)
        outState.putString("category", category?.name)
        super.onSaveInstanceState(outState)
    }

    override fun scrollToTop() = list.smoothScrollToPosition(0)

    /** Called by the shell when another screen sends the customer here. */
    fun open(filters: Filters, category: FoodCategory?, focusSearch: Boolean) {
        this.filters = filters
        this.category = category
        search.setText("")
        render()
        list.scrollToPosition(0)
        if (focusSearch) {
            search.requestFocus()
            search.post { if (isResumed) keyboard(true) }
        }
    }

    private fun keyboard(show: Boolean) {
        val controller = WindowCompat.getInsetsController(requireActivity().window, search)
        if (show) controller.show(WindowInsetsCompat.Type.ime()) else {
            controller.hide(WindowInsetsCompat.Type.ime())
            search.clearFocus()
        }
    }

    private fun remember() = RecentSearches.add(requireContext(), search.text.toString())

    private fun title() = requireContext().textView("", R.style.Text_Revon_Heading).apply {
        setPadding(context.dp(6), context.dp(14), context.dp(6), context.dp(6))
        heading(this)
    }

    // ---------------------------------------------------------------- rendering

    private fun render() {
        if (view == null) return
        val state = home.catalog.state.value ?: CatalogState()
        renderChips(state)
        if (state.phase != Phase.READY) {
            hintHeader.visible = false
            dishHeader.visible = false
            placeHeader.visible = false
            dishAdapter.submitList(emptyList())
            placeAdapter.submitList(emptyList())
            stateView.show(true)
            when (state.phase) {
                Phase.LOADING -> stateView.set(R.drawable.art_empty_search, "Finding restaurants", "Checking which kitchens are open near you…")
                Phase.NEEDS_LOCATION -> stateView.set(R.drawable.art_pin, "Choose a location first", "We need to know where to deliver before you explore.", "Choose location") { home.location.showOptions() }
                Phase.EMPTY -> stateView.set(R.drawable.art_empty_search, "No restaurants here yet", state.message, "Change location") { home.location.showOptions() }
                else -> stateView.set(R.drawable.art_offline, "You seem to be offline", "Check your connection and try again.", "Try again") { home.catalog.refresh() }
            }
            return
        }
        open = state.places.associate { it.restaurant.id to it.restaurant.isOpen }
        val query = search.text.toString().trim()
        val cat = category
        val source = if (cat == null) state.places else state.places.filter { p -> p.dishes.any(cat::matches) }
        val places = Catalog.apply(Catalog.searchPlaces(source, query), filters)
        val found = when {
            query.isNotEmpty() -> Catalog.searchDishes(state.places, query)
            cat != null -> state.places.flatMap { it.dishes }.sortedByDescending { it.maxQuantity > 0 }
            filters.offers -> Catalog.offers(state.places)
            else -> emptyList()
        }.filter { cat == null || cat.matches(it) }
        val dishes = Catalog.applyToDishes(found, state.places, filters).take(40)

        renderHints(state, query)
        dishTitle.text = if (cat != null && query.isEmpty()) cat.label else "Dishes"
        placeTitle.text = if (query.isEmpty() && cat == null && filters.isEmpty) "Restaurants near you" else "Restaurants"
        dishHeader.visible = dishes.isNotEmpty()
        placeHeader.visible = places.isNotEmpty()
        dishAdapter.submitList(dishes)
        placeAdapter.submitList(places)
        val nothing = dishes.isEmpty() && places.isEmpty()
        stateView.show(nothing)
        if (nothing) {
            val searching = query.isNotEmpty()
            stateView.set(
                R.drawable.art_empty_search, "Nothing matches",
                if (searching) "We could not find “$query” near you." else "No restaurant fits all of these filters.",
                if (searching && filters.isEmpty && cat == null) "Clear search" else "Clear filters"
            ) {
                filters = Filters()
                category = null
                search.setText("")
                render()
            }
        }
    }

    /** Suggestions while typing; recent and popular searches while the box is empty. */
    private fun renderHints(state: CatalogState, query: String) {
        hints.removeAllViews()
        if (query.isNotEmpty()) {
            group("Suggestions", Catalog.suggestions(state.places, query), R.drawable.ic_search)
        } else if (category == null && filters.isEmpty) {
            group("Recent searches", RecentSearches.get(requireContext()), R.drawable.ic_history, "Clear") {
                RecentSearches.clear(requireContext())
                render()
            }
            group("Popular near you", Catalog.categories(state.places).take(6).map { it.label }, R.drawable.ic_fire)
        }
        hintHeader.visible = hints.childCount > 0
    }

    private fun group(title: String, values: List<String>, icon: Int, action: String? = null, onAction: () -> Unit = {}) {
        if (values.isEmpty()) return
        val context = requireContext()
        hints.addView(LinearLayout(context).apply {
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(context.dp(6), context.dp(8), context.dp(6), 0)
            addView(context.textView(title, R.style.Text_Revon_Caption), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (action != null) addView(context.textView(action, R.style.Text_Revon_Caption, R.color.revon_ink).apply {
                minimumHeight = context.dp(48)
                gravity = android.view.Gravity.CENTER
                setPadding(context.dp(12), 0, context.dp(4), 0)
                setBackgroundResource(R.drawable.bg_row_ripple)
                contentDescription = "$action $title"
                setOnClickListener { onAction() }
            })
        })
        hints.addView(ChipGroup(context).apply {
            setPadding(context.dp(4), 0, context.dp(4), 0)
            values.forEach { value ->
                addView(chip(value, false).apply {
                    setChipIconResource(icon)
                    isChipIconVisible = true
                    chipIconSize = context.dp(16).toFloat()
                    isCheckable = false
                    setOnClickListener {
                        val found = FoodCategory.entries.firstOrNull { it.label == value }
                        if (found != null && title == "Popular near you") {
                            category = found
                            render()
                        } else {
                            search.setText(value)
                            search.setSelection(value.length)
                            remember()
                            keyboard(false)
                        }
                    }
                })
            }
        })
    }

    private fun chip(label: String, checked: Boolean): Chip =
        (layoutInflater.inflate(R.layout.view_chip, chips, false) as Chip).apply {
            text = label
            isChecked = checked
        }

    private fun renderChips(state: CatalogState) {
        chips.removeAllViews()
        fun add(label: String, checked: Boolean, onClick: () -> Unit) = chips.addView(chip(label, checked).apply {
            setOnClickListener {
                onClick()
                render()
            }
        })
        category?.let { add("${it.label}  ✕", true) { category = null } }
        add(if (filters.sheetCount > 0) "Filters · ${filters.sheetCount}" else "Filters", filters.sheetCount > 0) { showFilters(state.places) }
        add(if (filters.sort == SortBy.RELEVANCE) "Sort" else filters.sort.label, filters.sort != SortBy.RELEVANCE) { showSort(state.places) }
        add("Open now", filters.openNow) { filters = filters.copy(openNow = !filters.openNow) }
        add("Pure veg", filters.pureVeg) { filters = filters.copy(pureVeg = !filters.pureVeg) }
        add("Offers", filters.offers) { filters = filters.copy(offers = !filters.offers) }
    }

    private fun sorts(places: List<Place>) = SortBy.entries.filter {
        (it != SortBy.RATING || Catalog.hasRatings(places)) && (it != SortBy.TIME || Catalog.hasTimes(places))
    }

    private fun showSort(places: List<Place>) {
        val sheet = RevonSheet(requireContext(), "Sort by")
        sorts(places).forEach { option ->
            val tick = android.widget.ImageView(requireContext()).apply {
                setImageResource(R.drawable.ic_check)
                visibility = if (filters.sort == option) View.VISIBLE else View.INVISIBLE
            }
            sheet.row(R.drawable.ic_sort, option.label, null, tick) {
                filters = filters.copy(sort = option)
                render()
            }
        }
        sheet.show()
    }

    /** Only offers choices the nearby restaurants have data for. */
    private fun showFilters(places: List<Place>) {
        val context = requireContext()
        var draft = filters
        val sheet = RevonSheet(context, "Filters")
        fun <T> choices(title: String, values: List<Pair<String, T>>, isOn: (T) -> Boolean, toggle: (T) -> Unit) {
            if (values.isEmpty()) return
            sheet.add(context.textView(title, R.style.Text_Revon_Subtitle), 18)
            val group = ChipGroup(context)
            fun draw() {
                group.removeAllViews()
                values.forEach { (label, value) ->
                    group.addView(chip(label, isOn(value)).apply {
                        setOnClickListener { toggle(value); draw() }
                    })
                }
            }
            draw()
            sheet.add(group, 4)
        }
        choices("Cuisine", Catalog.cuisines(places).map { it to it }, { it in draft.cuisines }) {
            draft = draft.copy(cuisines = if (it in draft.cuisines) draft.cuisines - it else draft.cuisines + it)
        }
        choices("Typical dish price", listOf("Under ₹100" to 100, "Under ₹200" to 200, "Under ₹300" to 300), { draft.maxPrice == it }) {
            draft = draft.copy(maxPrice = if (draft.maxPrice == it) null else it)
        }
        if (Catalog.hasRatings(places)) choices("Rating", listOf("4.5+" to 4.5, "4.0+" to 4.0, "3.5+" to 3.5), { draft.minRating == it }) {
            draft = draft.copy(minRating = if (draft.minRating == it) null else it)
        }
        if (Catalog.hasTimes(places)) choices("Delivery time", listOf("Under 20 min" to 20, "Under 30 min" to 30, "Under 45 min" to 45), { draft.maxMinutes == it }) {
            draft = draft.copy(maxMinutes = if (draft.maxMinutes == it) null else it)
        }
        sheet.button("Show results") { filters = draft; render(); true }
            .button("Clear all", "text") {
                filters = Filters(openNow = filters.openNow, pureVeg = filters.pureVeg, offers = filters.offers, sort = filters.sort)
                render()
                true
            }.show()
    }
}
