package com.revon.revoncustomer

import android.os.Bundle
import android.view.View
import androidx.activity.OnBackPressedCallback
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import com.google.android.material.navigation.NavigationBarView
import com.google.firebase.auth.FirebaseAuth
import com.revon.revoncustomer.data.CatalogViewModel
import com.revon.revoncustomer.data.Filters
import com.revon.revoncustomer.data.FoodCategory
import com.revon.revoncustomer.ui.DeliveryLocation
import com.revon.revoncustomer.ui.DeliveryPlace
import com.revon.revoncustomer.ui.ExploreFragment
import com.revon.revoncustomer.ui.FavouritesFragment
import com.revon.revoncustomer.ui.HomeFragment
import com.revon.revoncustomer.ui.LocationController
import com.revon.revoncustomer.ui.OrdersFragment
import com.revon.revoncustomer.ui.ProfileFragment
import com.revon.revoncustomer.ui.RevonActivity
import com.revon.revoncustomer.ui.bindCartBar

/** App shell: five tabs over one catalog, started only after the delivery place is confirmed. */
class HomeActivity : RevonActivity() {

    lateinit var catalog: CatalogViewModel
        private set
    lateinit var location: LocationController
        private set
    private lateinit var nav: NavigationBarView
    private var confirmed = false
    private var resumed = false
    private var pendingExplore: (ExploreFragment) -> Unit = {}

    private val backToHome = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            nav.selectedItemId = R.id.navHome
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        catalog = ViewModelProvider(this)[CatalogViewModel::class.java]
        location = LocationController(this) { place ->
            confirmed = true
            onPlace(place)
        }
        setContentView(R.layout.activity_home)
        val content = findViewById<View>(R.id.mainContent)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(android.R.id.content)) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.updatePadding(left = bars.left, right = bars.right)
            content.updatePadding(top = bars.top)
            insets
        }
        nav = findViewById(R.id.mainNav)
        nav.setOnItemSelectedListener { showTab(it.itemId); true }
        nav.setOnItemReselectedListener { (currentTab() as? Tab)?.scrollToTop() }
        onBackPressedDispatcher.addCallback(this, backToHome)
        bindCartBar()

        catalog.orders.observe(this) { orders ->
            val active = orders.orEmpty().count { it.status.isActive }
            if (active > 0) nav.getOrCreateBadge(R.id.navOrders).apply {
                number = active
                backgroundColor = getColor(R.color.revon_ink)
                badgeTextColor = getColor(R.color.revon_yellow)
            } else nav.removeBadge(R.id.navOrders)
        }

        if (savedInstanceState == null) {
            showTab(R.id.navHome)
            // Required each time Home is freshly opened.
            location.confirmOnStart { confirmed = true; onPlace(it) }
        } else {
            // A rotation is not a fresh start, but an unanswered question is asked again.
            confirmed = savedInstanceState.getBoolean("confirmed")
            val tab = savedInstanceState.getInt("tab", R.id.navHome)
            if (nav.selectedItemId == tab) showTab(tab) else nav.selectedItemId = tab
            if (!confirmed) location.confirmOnStart { confirmed = true; onPlace(it) }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("confirmed", confirmed)
        outState.putInt("tab", nav.selectedItemId)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        if (FirebaseAuth.getInstance().currentUser != null) catalog.startOrders()
        DeliveryLocation.selected(this)?.let { if (confirmed) catalog.start(it.latitude, it.longitude) }
    }

    override fun onPause() {
        resumed = false
        catalog.stop()
        super.onPause()
    }

    override fun onDestroy() {
        location.stopDetection()
        super.onDestroy()
    }

    private fun onPlace(place: DeliveryPlace) {
        if (resumed) catalog.start(place.latitude, place.longitude)
        supportFragmentManager.fragments.filterIsInstance<HomeFragment>().forEach { it.showLocation() }
    }

    /** Implemented by every tab. */
    interface Tab { fun scrollToTop() }

    private fun currentTab(): Fragment? = supportFragmentManager.findFragmentByTag("tab${nav.selectedItemId}")

    private fun showTab(id: Int) {
        val manager = supportFragmentManager
        if (manager.isStateSaved) return
        val tag = "tab$id"
        val transaction = manager.beginTransaction().setReorderingAllowed(true)
            .setCustomAnimations(R.anim.fade_in, R.anim.fade_out)
        manager.fragments.filter { it.tag?.startsWith("tab") == true && it.tag != tag }.forEach { transaction.hide(it) }
        val target = manager.findFragmentByTag(tag)
        if (target == null) {
            transaction.add(R.id.mainContent, when (id) {
                R.id.navExplore -> ExploreFragment()
                R.id.navOrders -> OrdersFragment()
                R.id.navFavourites -> FavouritesFragment()
                R.id.navProfile -> ProfileFragment()
                else -> HomeFragment()
            }, tag)
        } else {
            transaction.show(target)
        }
        transaction.commitNow()
        backToHome.isEnabled = id != R.id.navHome
        if (id == R.id.navExplore) (currentTabById(id) as? ExploreFragment)?.let {
            pendingExplore(it)
            pendingExplore = {}
        }
    }

    private fun currentTabById(id: Int) = supportFragmentManager.findFragmentByTag("tab$id")

    fun openTab(id: Int) { nav.selectedItemId = id }

    fun explore(filters: Filters = Filters(), category: FoodCategory? = null, focusSearch: Boolean = false) {
        pendingExplore = { it.open(filters, category, focusSearch) }
        if (nav.selectedItemId == R.id.navExplore) showTab(R.id.navExplore) else nav.selectedItemId = R.id.navExplore
    }
}
