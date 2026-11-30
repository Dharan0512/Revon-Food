package com.revon.revoncustomer.ui

import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.revon.revoncustomer.HomeActivity
import com.revon.revoncustomer.R
import com.revon.revoncustomer.data.Cart
import com.revon.revoncustomer.data.FavouritesStore
import com.revon.revoncustomer.data.Phase

class FavouritesFragment : Fragment(R.layout.fragment_list), HomeActivity.Tab {
    private val home get() = requireActivity() as HomeActivity
    private var tab = 0
    private var open: Map<String, Boolean> = emptyMap()
    private val places = PlaceAdapter()
    private val dishes = DishRowAdapter(true) { openRestaurant(requireContext(), it.restaurantId, it.restaurantName, it.id) }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        tab = savedInstanceState?.getInt("tab") ?: tab
        view.findViewById<TextView>(R.id.listTitle).apply { text = "Favourites"; heading(this) }
        view.findViewById<RecyclerView>(R.id.listRecycler).apply {
            layoutManager = GridLayoutManager(context, columns(context))
            itemAnimator = null
        }
        view.findViewById<LinearLayout>(R.id.listSkeleton).fillSkeleton(3, 200)
        dishes.isOpen = { open[it.restaurantId] == true }
        home.catalog.state.observe(viewLifecycleOwner) { render() }
        FavouritesStore.state.observe(viewLifecycleOwner) { render() }
        Cart.state.observe(viewLifecycleOwner) { dishes.onCartChanged() }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("tab", tab)
        super.onSaveInstanceState(outState)
    }

    override fun scrollToTop() { view?.findViewById<RecyclerView>(R.id.listRecycler)?.smoothScrollToPosition(0) }

    private fun render() {
        val root = view ?: return
        val state = home.catalog.state.value ?: return
        val saved = FavouritesStore.current
        open = state.places.associate { it.restaurant.id to it.restaurant.isOpen }
        val foundPlaces = state.places.filter { it.restaurant.id in saved.restaurants }
        val foundDishes = state.places.flatMap { it.dishes }.filter { it.id in saved.dishes }
        root.findViewById<LinearLayout>(R.id.listTabs).pillTabs(listOf("Restaurants", "Dishes"), tab) { tab = it; render() }
        val list = root.findViewById<RecyclerView>(R.id.listRecycler)
        val wanted = if (tab == 0) places else dishes
        if (list.adapter !== wanted) list.adapter = wanted
        places.submitList(foundPlaces)
        dishes.submitList(foundDishes)
        val savedCount = if (tab == 0) saved.restaurants.size else saved.dishes.size
        val shown = if (tab == 0) foundPlaces.size else foundDishes.size
        val loading = savedCount > 0 && shown == 0 && (state.phase == Phase.LOADING || state.phase == Phase.READY && !state.menusReady)
        root.findViewById<View>(R.id.listSkeleton).show(loading)
        val view = root.findViewById<StateView>(R.id.listState)
        view.show(shown == 0 && !loading)
        val what = if (tab == 0) "restaurants" else "dishes"
        if (savedCount == 0) view.set(R.drawable.art_empty_heart, "No favourite $what yet", "Tap the heart on $what you love to keep them here.", "Discover food") { home.openTab(R.id.navHome) }
        else view.set(R.drawable.art_pin, "Not near this location", "Your favourite $what do not deliver to the place you selected.", "Change location") { home.location.showOptions() }
    }
}
