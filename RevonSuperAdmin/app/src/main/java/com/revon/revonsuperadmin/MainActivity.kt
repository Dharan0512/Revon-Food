package com.revon.revonsuperadmin

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.activity.OnBackPressedCallback
import android.widget.ImageView
import android.text.Editable
import android.text.TextWatcher
import android.widget.EditText
import android.text.InputType
import android.content.Intent
import android.net.Uri
import android.content.ActivityNotFoundException
import android.os.Bundle
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInAccount
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.functions.FirebaseFunctions

class MainActivity : AppCompatActivity() {
    private val localTest = BuildConfig.DEBUG && BuildConfig.LOCAL_TEST
    private lateinit var auth: FirebaseAuth
    private lateinit var functions: FirebaseFunctions

    private fun configureFirebase() {
        if (localTest) {
            val app = com.google.firebase.FirebaseApp.getApps(this)
                .firstOrNull { it.name == "REVON_LOCAL" }
                ?: com.google.firebase.FirebaseApp.initializeApp(this,
                    com.google.firebase.FirebaseOptions.Builder()
                        .setProjectId("demo-revon").setApplicationId("1:1234567890:android:1234567890abcdef")
                        .setApiKey("AIzaSy" + "A".repeat(33)).build(), "REVON_LOCAL")
            auth = FirebaseAuth.getInstance(app)
            auth.useEmulator("127.0.0.1", 9099)
            functions = FirebaseFunctions.getInstance(app, "asia-south1")
            functions.useEmulator("127.0.0.1", 5001)
        } else {
            auth = FirebaseAuth.getInstance()
            functions = FirebaseFunctions.getInstance("asia-south1")
        }
    }
    private var verificationSequence = 0
    private var adminVerified = false
    private var restaurantRequestSequence = 0
    private var restaurantActionBusy = false
    private var partnerRequestSequence = 0
    private var orderRequestSequence = 0
    private var customerRequestSequence = 0
    private var partnerActionBusy = false
    private var currentScreen = "login"
    private var riderCategory = ""
    private var riderPendingCount = 0
    private var riderDashboardCountText: TextView? = null
    private var riderNextCursor: String? = null
    private var riderLoaded = 0
    private val monthRiderPages = mutableMapOf<String, MutableList<Map<*, *>>>()
    private val monthRiderCursors = mutableMapOf<String, String?>()
    private val monthRiderExpanded = mutableSetOf<String>()
    private lateinit var statusText: TextView
    private lateinit var signInButton: Button
    private lateinit var signOutButton: Button

    private val googleSignInLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode != Activity.RESULT_OK) {
            setBusy(false)
            statusText.text = "Google sign-in cancelled."
            return@registerForActivityResult
        }
        try {
            val account = GoogleSignIn.getSignedInAccountFromIntent(result.data)
                .getResult(ApiException::class.java)
            signInWithFirebase(account)
        } catch (e: ApiException) {
            setBusy(false)
            statusText.text = "Google sign-in failed (${e.statusCode}). Check SHA-1 and Firebase setup."
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        configureFirebase()
        configureBackNavigation()
        showLoginLayout()
        updateUi()
    }

    private fun configureBackNavigation() {

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {

                override fun handleOnBackPressed() {

                    when (currentScreen) {

                        "restaurant_list" -> {

                            restaurantRequestSequence++

                            showRestaurants()
                        }

                        "rider_list" -> {

                            partnerRequestSequence++

                            showRiderCategories()
                        }

                        "order_list" -> {

                            orderRequestSequence++

                            showOrders()
                        }

                        "rider_categories",
                        "restaurants",
                        "orders",
                        "customers" -> {

                            restaurantRequestSequence++
                            partnerRequestSequence++
                            orderRequestSequence++
                            customerRequestSequence++

                            showDashboard(
                                auth.currentUser?.email
                            )
                        }

                        else -> {

                            AlertDialog.Builder(
                                this@MainActivity
                            )
                                .setTitle("Exit REVON Super Admin?")
                                .setMessage(
                                    "Are you sure you want to exit the application?"
                                )
                                .setNegativeButton(
                                    "Stay",
                                    null
                                )
                                .setPositiveButton(
                                    "Exit"
                                ) { _, _ ->

                                    finish()
                                }
                                .show()
                        }
                    }
                }
            }
        )
    }

    private fun showLoginLayout() {
        currentScreen = "login"
        setContentView(R.layout.activity_main)
        statusText = findViewById(R.id.adminStatusText)
        signInButton = findViewById(R.id.adminSignInButton)
        signOutButton = findViewById(R.id.adminSignOutButton)
        signInButton.setOnClickListener {
            if (localTest) {
                setBusy(true)
                auth.signInWithEmailAndPassword("superadmin@revon.test", "RevonTest2026")
                    .addOnCompleteListener(this) { task ->
                        setBusy(false)
                        if (task.isSuccessful) updateUi()
                        else statusText.text = "Local login failed: ${task.exception?.localizedMessage}"
                    }
                return@setOnClickListener
            }
            val options = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                .requestIdToken(getString(R.string.default_web_client_id))
                .requestEmail()
                .build()
            setBusy(true)
            googleSignInLauncher.launch(GoogleSignIn.getClient(this, options).signInIntent)
        }
        if (localTest) signInButton.text = "Sign in to LOCAL TEST"
        signOutButton.setOnClickListener { signOut() }
    }

    private fun signInWithFirebase(account: GoogleSignInAccount) {
        val token = account.idToken
        if (token.isNullOrBlank()) {
            setBusy(false)
            statusText.text = "Google did not provide an ID token."
            return
        }
        auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null))
            .addOnCompleteListener(this) { task ->
                setBusy(false)
                if (task.isSuccessful) {
                    updateUi()
                } else {
                    statusText.text = "Firebase authentication failed: ${task.exception?.localizedMessage}"
                    Toast.makeText(this, "Sign-in failed", Toast.LENGTH_LONG).show()
                }
            }
    }

    private fun setBusy(busy: Boolean) {
        signInButton.isEnabled = !busy
        signInButton.text = if (busy) "Please wait..." else if (localTest) "Sign in to LOCAL TEST" else "Sign in with Google"
    }

    private fun updateUi() {
        adminVerified = false
        val user = auth.currentUser
        signInButton.visibility = if (user == null) View.VISIBLE else View.GONE
        signOutButton.visibility = if (user == null) View.GONE else View.VISIBLE
        statusText.text = if (user == null) {
            "Not signed in. Only approved Super Admin accounts will receive admin access."
        } else {
            "Firebase sign-in successful!\n\nEmail: ${user.email ?: "Unknown"}\nUID: ${user.uid}\n\nAdmin access: VERIFYING..."
        }
        if (user != null) verifyAdmin(user.uid, user.email)
    }

    private fun verifyAdmin(uid: String, email: String?) {
        val sequence = ++verificationSequence
        functions.getHttpsCallable("verifySuperAdmin").call()
            .addOnSuccessListener { result ->
                if (isFinishing || isDestroyed || sequence != verificationSequence ||
                    auth.currentUser?.uid != uid) return@addOnSuccessListener
                val response = result.data as? Map<*, *>
                adminVerified = response?.get("success") == true &&
                        response["authorized"] == true && response["role"] == "super_admin"
                if (adminVerified) {
                    showDashboard(email)
                } else {
                    statusText.text = "Admin access: DENIED.\nUnexpected verification response.\nNo management actions are enabled."
                }
            }
            .addOnFailureListener { error ->
                if (isFinishing || isDestroyed || sequence != verificationSequence ||
                    auth.currentUser?.uid != uid) return@addOnFailureListener
                adminVerified = false
                statusText.text = "Admin access: NOT VERIFIED.\n${error.localizedMessage ?: "Verification failed"}\nNo management actions are enabled."
            }
    }

    private fun showDashboard(email: String?) {
        currentScreen = "dashboard"
        if (!adminVerified || auth.currentUser == null) return
        val bg = Color.parseColor("#101010")
        val yellow = Color.parseColor("#FDD103")
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            setPadding(20.dp(), 24.dp(), 20.dp(), 20.dp())
        }
        val header = TextView(this).apply {
            text = "REVON  |  SUPER ADMIN"
            textSize = 24f
            setTextColor(yellow)
            setTypeface(null, android.graphics.Typeface.BOLD)
            setPadding(0, 0, 0, 14.dp())
        }
        root.addView(header)
        root.addView(TextView(this).apply {
            text = "Admin access: VERIFIED\n${email ?: "Authorized account"}"
            textSize = 14f
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, 24.dp())
        })
        if (localTest) {
            root.addView(riderLabel("LOCAL TEST • demo-revon • Orders only", 15f, "#FDD103", true))
            addDashboardSection(root, "Orders", "Monitor dummy orders", "Step 59")
        } else {
        addDashboardSection(root, "Restaurants", "View restaurants and manage approvals", "Step 57")
        addDashboardSection(root, "Delivery Partners", "Review rider accounts and approvals" +
                (if (riderPendingCount > 0) "  •  $riderPendingCount waiting" else ""), "Step 58")
        refreshRiderPendingCount()
        addDashboardSection(root, "Orders", "Monitor platform orders", "Step 59")
        addDashboardSection(root, "Customers", "View registered customer accounts", "Step 60")
        }
        val signOut = Button(this).apply {
            text = "Sign Out"
            isAllCaps = false
            setOnClickListener { signOut() }
        }
        root.addView(signOut)
        val scroll = ScrollView(this).apply {
            setBackgroundColor(bg)
            isFillViewport = true
            addView(root)
        }
        setContentView(scroll)
    }

    private fun addDashboardSection(parent: LinearLayout, title: String, description: String, stage: String) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18.dp(), 16.dp(), 18.dp(), 16.dp())
            setBackgroundColor(Color.parseColor("#202020"))
        }
        card.addView(TextView(this).apply {
            text = title
            textSize = 19f
            setTextColor(Color.parseColor("#FDD103"))
            setTypeface(null, android.graphics.Typeface.BOLD)
        })
        val descriptionView = TextView(this).apply {
            text = description
            textSize = 14f
            setTextColor(Color.WHITE)
            setPadding(0, 8.dp(), 0, 8.dp())
        }
        card.addView(descriptionView)
        if (title == "Delivery Partners") riderDashboardCountText = descriptionView
        card.addView(TextView(this).apply {
            text = "Setup: $stage"
            textSize = 12f
            setTextColor(Color.LTGRAY)
        })
        card.setOnClickListener {
            if (adminVerified && auth.currentUser != null && title == "Restaurants") {
                showRestaurants()
            } else if (adminVerified && auth.currentUser != null && title == "Delivery Partners") {
                showRiderCategories()
            } else if (adminVerified && auth.currentUser != null && title == "Orders") {
                showOrders()
            } else if (adminVerified && auth.currentUser != null && title == "Customers") {
                showCustomers()
            } else if (adminVerified && auth.currentUser != null) {
                AlertDialog.Builder(this)
                    .setTitle(title)
                    .setMessage("This management module will be connected in $stage. No administrative changes are enabled yet.")
                    .setPositiveButton("OK", null)
                    .show()
            }
        }
        parent.addView(card, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = 14.dp() })
    }

    // Step 57B: All restaurant reads and approval changes go through
    // server-side Cloud Functions. No direct Firestore admin writes.
    private fun showRestaurants() {

        if (!adminVerified || auth.currentUser == null) return

        currentScreen = "restaurants"

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20.dp(), 22.dp(), 20.dp(), 30.dp())
            setBackgroundColor(Color.parseColor("#0B0B0D"))
        }

        root.addView(
            riderLabel("‹   DASHBOARD", 13f, "#C4C4C7").apply {

                setPadding(0, 8.dp(), 0, 20.dp())

                setOnClickListener {
                    restaurantRequestSequence++
                    showDashboard(auth.currentUser?.email)
                }
            }
        )

        root.addView(
            riderLabel(
                "RESTAURANT MANAGEMENT",
                11f,
                "#FDD103",
                true
            ).apply {
                letterSpacing = 0.15f
            }
        )

        root.addView(
            riderLabel(
                "Restaurants",
                30f,
                "#FFFFFF",
                true
            ).apply {
                setPadding(0, 5.dp(), 0, 5.dp())
            }
        )

        root.addView(
            riderLabel(
                "Manage registrations, approvals and operations",
                13f,
                "#99999F"
            )
        )

        val overview = LinearLayout(this).apply {

            orientation = LinearLayout.VERTICAL

            setPadding(
                20.dp(),
                18.dp(),
                20.dp(),
                18.dp()
            )

            background = riderShape(
                "#1C1C1F",
                20,
                "#333337"
            )
        }

        root.addView(
            overview,
            LinearLayout.LayoutParams(-1, -2).apply {
                topMargin = 23.dp()
                bottomMargin = 22.dp()
            }
        )

        overview.addView(
            riderLabel(
                "TOTAL REGISTERED RESTAURANTS",
                11f,
                "#AAAAB0",
                true
            )
        )

        val totalNumber = riderLabel(
            "—",
            37f,
            "#FFFFFF",
            true
        )

        overview.addView(totalNumber)

        val overviewSubtitle = riderLabel(
            "Loading restaurant statistics...",
            12f,
            "#B8B8BC"
        )

        overview.addView(overviewSubtitle)

        val toolbar = LinearLayout(this).apply {

            orientation = LinearLayout.HORIZONTAL

            gravity = Gravity.CENTER_VERTICAL
        }

        toolbar.addView(
            riderLabel(
                "RESTAURANT CATEGORIES",
                12f,
                "#E5E5E8",
                true
            ),
            LinearLayout.LayoutParams(0, -2, 1f)
        )

        val refresh = Button(this).apply {

            text = "↻ Refresh"

            isAllCaps = false

            textSize = 12f

            setTextColor(Color.parseColor("#101010"))

            background = riderShape("#FDD103", 12)
        }

        toolbar.addView(
            refresh,
            LinearLayout.LayoutParams(
                106.dp(),
                42.dp()
            )
        )

        root.addView(toolbar)

        val message = riderLabel(
            "Loading restaurants...",
            13f,
            "#99999F"
        ).apply {
            setPadding(0, 12.dp(), 0, 12.dp())
        }

        root.addView(message)

        val sections = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        root.addView(sections)

        setContentView(
            ScrollView(this).apply {

                isFillViewport = true

                setBackgroundColor(
                    Color.parseColor("#0B0B0D")
                )

                addView(root)
            }
        )

        fun refreshData() {

            totalNumber.text = "—"

            overviewSubtitle.text =
                "Loading restaurant statistics..."

            loadRestaurants(
                sections,
                message,
                refresh
            ) { restaurants ->

                totalNumber.text =
                    restaurants.size.toString()

                val pending = restaurants.filter {
                    it["isApproved"] != true
                }

                val approved = restaurants.filter {
                    it["isApproved"] == true
                }

                val open = restaurants.filter {
                    it["isApproved"] == true &&
                            it["isOpen"] == true
                }

                val closed = restaurants.filter {
                    it["isApproved"] != true ||
                            it["isOpen"] != true
                }

                overviewSubtitle.text =
                    if (pending.isNotEmpty()) {
                        "${pending.size} restaurant(s) awaiting approval"
                    } else {
                        "All applications reviewed"
                    }

                addRestaurantCategoryCard(
                    sections,
                    "Waiting for Approval",
                    "Applications requiring review",
                    "◷",
                    "#FDD103",
                    pending
                )

                addRestaurantCategoryCard(
                    sections,
                    "Approved Restaurants",
                    "Verified restaurant partners",
                    "✓",
                    "#54D69A",
                    approved
                )

                addRestaurantCategoryCard(
                    sections,
                    "Currently Open",
                    "Available to accept orders",
                    "●",
                    "#54D69A",
                    open
                )

                addRestaurantCategoryCard(
                    sections,
                    "Currently Closed",
                    "Not accepting orders",
                    "●",
                    "#FF747D",
                    closed
                )

                addRestaurantCategoryCard(
                    sections,
                    "All Restaurants",
                    "Complete restaurant directory",
                    "☰",
                    "#FDD103",
                    restaurants
                )
            }
        }

        refresh.setOnClickListener {
            refreshData()
        }

        refreshData()
    }
    private fun loadRestaurants(
        container: LinearLayout,
        message: TextView,
        refresh: Button,
        onLoaded: (List<Map<*, *>>) -> Unit
    ) {
        if (!adminVerified || auth.currentUser == null) return

        val sequence = ++restaurantRequestSequence
        val user = auth.currentUser ?: return
        val uid = user.uid

        val allRestaurants = mutableListOf<Map<*, *>>()
        val seenRestaurantIds = mutableSetOf<String>()
        val seenCursors = mutableSetOf<String>()

        refresh.isEnabled = false
        container.removeAllViews()

        message.text = "Refreshing Firebase sign-in..."

        fun requestIsActive(): Boolean {
            return !isFinishing &&
                    !isDestroyed &&
                    adminVerified &&
                    auth.currentUser?.uid == uid &&
                    sequence == restaurantRequestSequence &&
                    currentScreen == "restaurants"
        }

        fun showFailure(errorMessage: String) {
            if (!requestIsActive()) return

            refresh.isEnabled = true
            container.removeAllViews()
            message.text = errorMessage
        }

        fun loadPage(cursor: String?) {

            if (!requestIsActive()) return

            val requestData = mutableMapOf<String, Any>(
                "pageSize" to 100
            )

            if (cursor != null) {
                requestData["cursor"] = cursor
            }

            message.text =
                "Loading restaurants... ${allRestaurants.size} retrieved"

            functions
                .getHttpsCallable("adminListRestaurants")
                .call(requestData)
                .addOnSuccessListener { result ->

                    if (!requestIsActive()) {
                        return@addOnSuccessListener
                    }

                    val response = result.data as? Map<*, *>

                    val restaurants =
                        response?.get("restaurants") as? List<*>

                    val hasMore =
                        response?.get("hasMore") as? Boolean

                    if (
                        response?.get("success") != true ||
                        restaurants == null ||
                        hasMore == null
                    ) {
                        showFailure(
                            "Unexpected restaurant list response."
                        )
                        return@addOnSuccessListener
                    }

                    for (entry in restaurants) {

                        val restaurant = entry as? Map<*, *>

                        val restaurantId =
                            restaurant?.get("restaurantId") as? String

                        if (
                            restaurant == null ||
                            restaurantId.isNullOrBlank()
                        ) {
                            showFailure(
                                "Invalid restaurant record received."
                            )
                            return@addOnSuccessListener
                        }

                        if (!seenRestaurantIds.add(restaurantId)) {
                            showFailure(
                                "Duplicate restaurant record received. Please refresh."
                            )
                            return@addOnSuccessListener
                        }

                        allRestaurants.add(restaurant)
                    }

                    if (hasMore) {

                        val nextCursor =
                            response["nextCursor"] as? String

                        if (
                            nextCursor.isNullOrBlank() ||
                            restaurants.isEmpty() ||
                            !seenCursors.add(nextCursor)
                        ) {
                            showFailure(
                                "Invalid pagination response. Please refresh."
                            )
                            return@addOnSuccessListener
                        }

                        loadPage(nextCursor)

                    } else {

                        refresh.isEnabled = true

                        container.removeAllViews()

                        message.text =
                            "${allRestaurants.size} restaurant(s) found"

                        onLoaded(allRestaurants.toList())

                        if (allRestaurants.isEmpty()) {
                            message.text = "No restaurants found."
                        }
                    }
                }
                .addOnFailureListener { error ->

                    if (!requestIsActive()) {
                        return@addOnFailureListener
                    }

                    val code =
                        (error as?
                                com.google.firebase.functions.FirebaseFunctionsException)
                            ?.code?.name ?: "UNKNOWN"

                    showFailure(
                        "Unable to load restaurants.\n" +
                                "Error code: $code\n" +
                                (error.localizedMessage
                                    ?: "No error details")
                    )
                }
        }

        user.getIdToken(true)
            .addOnSuccessListener { tokenResult ->

                if (!requestIsActive()) {
                    return@addOnSuccessListener
                }

                if (tokenResult.token.isNullOrBlank()) {

                    showFailure(
                        "Firebase sign-in token is missing. " +
                                "Please sign out and sign in again."
                    )

                    return@addOnSuccessListener
                }

                loadPage(null)
            }
            .addOnFailureListener { error ->

                if (!requestIsActive()) {
                    return@addOnFailureListener
                }

                showFailure(
                    "Firebase token refresh failed: " +
                            (error.localizedMessage ?: "Unknown error") +
                            "\nPlease sign out and sign in again."
                )
            }
    }

    private fun addRestaurantCategoryCard(
        container: LinearLayout,
        title: String,
        description: String,
        symbol: String,
        accent: String,
        restaurants: List<Map<*, *>>
    ) {

        val card = LinearLayout(this).apply {

            orientation = LinearLayout.HORIZONTAL

            gravity = Gravity.CENTER_VERTICAL

            setPadding(
                15.dp(),
                15.dp(),
                13.dp(),
                15.dp()
            )

            background = riderShape(
                "#19191C",
                17,
                "#303034"
            )

            isClickable = true

            isFocusable = true

            setOnClickListener {
                showRestaurantCategoryList(
                    title,
                    restaurants
                )
            }
        }

        val icon = riderLabel(
            symbol,
            24f,
            accent,
            true
        ).apply {

            gravity = Gravity.CENTER

            background = riderShape("#29292D", 13)
        }

        card.addView(
            icon,
            LinearLayout.LayoutParams(
                46.dp(),
                46.dp()
            )
        )

        val middle = LinearLayout(this).apply {

            orientation = LinearLayout.VERTICAL

            setPadding(13.dp(), 0, 6.dp(), 0)
        }

        middle.addView(
            riderLabel(title, 15f, "#FFFFFF", true)
        )

        middle.addView(
            riderLabel(
                description,
                11f,
                "#99999F"
            ).apply {
                setPadding(0, 4.dp(), 0, 0)
            }
        )

        card.addView(
            middle,
            LinearLayout.LayoutParams(0, -2, 1f)
        )

        val count = riderLabel(
            restaurants.size.toString(),
            15f,
            accent,
            true
        ).apply {

            gravity = Gravity.CENTER

            setPadding(
                10.dp(),
                5.dp(),
                10.dp(),
                5.dp()
            )

            background = riderShape("#2C2C30", 11)
        }

        card.addView(count)

        card.addView(
            riderLabel("  ›", 23f, "#77777D")
        )

        container.addView(
            card,
            LinearLayout.LayoutParams(-1, -2).apply {
                topMargin = 11.dp()
            }
        )
    }

    private fun showRestaurantCategoryList(
        title: String,
        restaurants: List<Map<*, *>>
    ) {

        if (!adminVerified || auth.currentUser == null) return

        currentScreen = "restaurant_list"

        restaurantRequestSequence++

        val root = LinearLayout(this).apply {

            orientation = LinearLayout.VERTICAL

            setPadding(
                20.dp(),
                22.dp(),
                20.dp(),
                30.dp()
            )

            setBackgroundColor(
                Color.parseColor("#0B0B0D")
            )

            isFocusableInTouchMode = true
        }

        root.addView(
            riderLabel(
                "‹   RESTAURANTS",
                13f,
                "#C4C4C7"
            ).apply {

                setPadding(0, 8.dp(), 0, 20.dp())

                setOnClickListener {
                    showRestaurants()
                }
            }
        )

        root.addView(
            riderLabel(
                "RESTAURANT MANAGEMENT",
                11f,
                "#FDD103",
                true
            )
        )

        root.addView(
            riderLabel(
                title,
                28f,
                "#FFFFFF",
                true
            ).apply {
                setPadding(0, 5.dp(), 0, 18.dp())
            }
        )

        val searchInput = EditText(this).apply {

            hint = "Search name, owner or mobile..."

            textSize = 14f

            setSingleLine(true)

            inputType = InputType.TYPE_CLASS_TEXT

            setTextColor(Color.WHITE)

            setHintTextColor(
                Color.parseColor("#99999F")
            )

            setPadding(
                15.dp(),
                12.dp(),
                15.dp(),
                12.dp()
            )

            background = riderShape(
                "#202024",
                13,
                "#35353A"
            )
        }

        root.addView(
            searchInput,
            LinearLayout.LayoutParams(-1, 52.dp())
        )

        val resultCount = riderLabel(
            "${restaurants.size} restaurant(s) found",
            13f,
            "#99999F"
        ).apply {
            setPadding(0, 14.dp(), 0, 16.dp())
        }

        root.addView(resultCount)

        val list = LinearLayout(this).apply {

            orientation = LinearLayout.VERTICAL
        }

        root.addView(list)

        fun renderRestaurants(query: String) {

            val keyword = query.trim()

            val filtered = if (keyword.isEmpty()) {

                restaurants

            } else {

                restaurants.filter { restaurant ->

                    val searchableFields = listOf(
                        restaurant["name"],
                        restaurant["ownerName"],
                        restaurant["phone"],
                        restaurant["ownerEmail"],
                        restaurant["restaurantId"]
                    )

                    searchableFields.any { value ->

                        value?.toString()?.contains(
                            keyword,
                            ignoreCase = true
                        ) == true
                    }
                }
            }

            resultCount.text =
                "${filtered.size} of ${restaurants.size} restaurant(s) found"

            list.removeAllViews()

            if (filtered.isEmpty()) {

                val emptyState = LinearLayout(this).apply {

                    orientation = LinearLayout.VERTICAL

                    gravity = Gravity.CENTER

                    setPadding(
                        15.dp(),
                        35.dp(),
                        15.dp(),
                        35.dp()
                    )

                    background = riderShape(
                        "#19191C",
                        16,
                        "#303034"
                    )
                }

                emptyState.addView(
                    riderLabel(
                        "⌕",
                        36f,
                        "#FDD103",
                        true
                    )
                )

                emptyState.addView(
                    riderLabel(
                        if (keyword.isEmpty()) {
                            "No restaurants in this category"
                        } else {
                            "No matching restaurants"
                        },
                        16f,
                        "#FFFFFF",
                        true
                    ).apply {
                        gravity = Gravity.CENTER
                    }
                )

                emptyState.addView(
                    riderLabel(
                        if (keyword.isEmpty()) {
                            "Restaurants will appear here when available."
                        } else {
                            "Try a different name or mobile number."
                        },
                        12f,
                        "#99999F"
                    ).apply {

                        gravity = Gravity.CENTER

                        setPadding(0, 8.dp(), 0, 0)
                    }
                )

                list.addView(
                    emptyState,
                    LinearLayout.LayoutParams(-1, -2)
                )

            } else {

                for (restaurant in filtered) {

                    addRestaurantCard(
                        list,
                        restaurant
                    )
                }
            }
        }

        searchInput.addTextChangedListener(
            object : TextWatcher {

                override fun beforeTextChanged(
                    s: CharSequence?,
                    start: Int,
                    count: Int,
                    after: Int
                ) {
                    // No action required
                }

                override fun onTextChanged(
                    s: CharSequence?,
                    start: Int,
                    before: Int,
                    count: Int
                ) {

                    renderRestaurants(
                        s?.toString().orEmpty()
                    )
                }

                override fun afterTextChanged(
                    s: Editable?
                ) {
                    // No action required
                }
            }
        )

        setContentView(
            ScrollView(this).apply {

                isFillViewport = true

                setBackgroundColor(
                    Color.parseColor("#0B0B0D")
                )

                addView(root)
            }
        )

        root.requestFocus()

        renderRestaurants("")
    }

    private fun addRestaurantCard(
        container: LinearLayout,
        restaurant: Map<*, *>
    ) {

        val restaurantId =
            restaurant["restaurantId"] as? String ?: return

        fun field(key: String): String {
            return (restaurant[key] as? String)
                .orEmpty()
                .trim()
                .ifBlank { "Not provided" }
        }

        fun formattedDate(key: String): String {

            val date = riderDate(restaurant[key])
                ?: return "Not available"

            return DateTimeFormatter
                .ofPattern(
                    "dd MMM yyyy, hh:mm a",
                    Locale.ENGLISH
                )
                .withZone(ZoneId.of("Asia/Kolkata"))
                .format(date)
        }

        val name = (restaurant["name"] as? String)
            .orEmpty()
            .ifBlank { "Restaurant" }

        val ownerUid =
            (restaurant["ownerUid"] as? String).orEmpty()

        val approved =
            restaurant["isApproved"] == true

        val open =
            approved && restaurant["isOpen"] == true

        val latitude =
            (restaurant["latitude"] as? Number)?.toDouble()

        val longitude =
            (restaurant["longitude"] as? Number)?.toDouble()

        val validLocation =
            restaurant["hasValidLocation"] == true &&
                    latitude != null &&
                    longitude != null &&
                    latitude in -90.0..90.0 &&
                    longitude in -180.0..180.0

        val yellow = "#FDD103"
        val green = "#54D69A"
        val red = "#FF747D"

        val card = LinearLayout(this).apply {

            orientation = LinearLayout.VERTICAL

            setPadding(
                15.dp(),
                16.dp(),
                15.dp(),
                16.dp()
            )

            background = riderShape(
                "#19191C",
                18,
                "#35353A"
            )
        }

        // RESTAURANT HEADER

        val header = LinearLayout(this).apply {

            orientation = LinearLayout.HORIZONTAL

            gravity = Gravity.CENTER_VERTICAL
        }

        val avatar = riderLabel(
            name.take(1).uppercase(),
            23f,
            yellow,
            true
        ).apply {

            gravity = Gravity.CENTER

            background = riderShape(
                "#303034",
                14
            )
        }

        header.addView(
            avatar,
            LinearLayout.LayoutParams(
                50.dp(),
                50.dp()
            )
        )

        val identity = LinearLayout(this).apply {

            orientation = LinearLayout.VERTICAL

            setPadding(
                13.dp(),
                0,
                8.dp(),
                0
            )
        }

        identity.addView(
            riderLabel(
                name,
                18f,
                "#FFFFFF",
                true
            )
        )

        identity.addView(
            riderLabel(
                if (approved) {
                    "✓ APPROVED"
                } else {
                    "◷ AWAITING APPROVAL"
                },
                11f,
                if (approved) green else yellow,
                true
            ).apply {
                setPadding(0, 5.dp(), 0, 0)
            }
        )

        header.addView(
            identity,
            LinearLayout.LayoutParams(
                0,
                -2,
                1f
            )
        )

        val operatingStatus = riderLabel(
            if (open) "● OPEN" else "● CLOSED",
            11f,
            if (open) green else red,
            true
        ).apply {

            gravity = Gravity.CENTER

            setPadding(
                9.dp(),
                7.dp(),
                9.dp(),
                7.dp()
            )

            background = riderShape(
                if (open) "#19382B" else "#39262B",
                9
            )
        }

        header.addView(operatingStatus)

        card.addView(header)

        // COLLAPSIBLE CONTENT

        val details = LinearLayout(this).apply {

            orientation = LinearLayout.VERTICAL

            visibility = View.GONE
        }

        val information = LinearLayout(this).apply {

            orientation = LinearLayout.VERTICAL

            setPadding(
                14.dp(),
                15.dp(),
                14.dp(),
                15.dp()
            )

            background = riderShape(
                "#242428",
                13
            )
        }

        details.addView(
            information,
            LinearLayout.LayoutParams(-1, -2).apply {
                topMargin = 17.dp()
            }
        )

        fun section(title: String) {

            information.addView(
                riderLabel(
                    title,
                    11f,
                    yellow,
                    true
                ).apply {

                    letterSpacing = 0.08f

                    setPadding(
                        0,
                        5.dp(),
                        0,
                        12.dp()
                    )
                }
            )
        }

        fun detail(label: String, value: String) {

            information.addView(
                riderLabel(
                    label,
                    11f,
                    "#99999F"
                )
            )

            information.addView(
                riderLabel(
                    value,
                    14f,
                    "#EEEEEE"
                ).apply {

                    setTextIsSelectable(true)

                    setPadding(
                        0,
                        3.dp(),
                        0,
                        12.dp()
                    )
                }
            )
        }

        fun separator() {

            information.addView(
                View(this).apply {

                    setBackgroundColor(
                        Color.parseColor("#404045")
                    )
                },
                LinearLayout.LayoutParams(
                    -1,
                    1.dp()
                ).apply {

                    topMargin = 4.dp()

                    bottomMargin = 15.dp()
                }
            )
        }

        // OWNER INFORMATION

        section("OWNER INFORMATION")

        detail(
            "Owner name",
            field("ownerName")
        )

        detail(
            "Mobile number",
            field("phone")
        )

        detail(
            "Email address",
            field("ownerEmail")
        )

        detail(
            "Owner UID",
            field("ownerUid")
        )

        separator()

        // RESTAURANT INFORMATION

        section("RESTAURANT INFORMATION")

        detail(
            "Restaurant name",
            name
        )

        detail(
            "Cuisine",
            field("cuisine")
        )

        detail(
            "Full restaurant address",
            field("address")
        )

        detail(
            "Restaurant ID",
            restaurantId
        )

        separator()

        // REGISTRATION AND APPROVAL

        section("REGISTRATION & APPROVAL")

        detail(
            "Registration status",
            if (approved) {
                "APPROVED"
            } else {
                "PENDING"
            }
        )

        detail(
            "Registered on (IST)",
            formattedDate("createdAt")
        )

        detail(
            "Last updated (IST)",
            formattedDate("updatedAt")
        )

        detail(
            "Approval last updated (IST)",
            formattedDate("approvalUpdatedAt")
        )

        detail(
            "Approval last updated by",
            field("approvalUpdatedBy")
        )

        detail(
            "Operating status",
            if (open) "OPEN" else "CLOSED"
        )

        separator()

        // RESTAURANT LOCATION

        section("RESTAURANT LOCATION")

        detail(
            "GPS location",
            if (validLocation) {
                "Available"
            } else {
                "Not available"
            }
        )

        if (validLocation) {

            detail(
                "Latitude",
                latitude.toString()
            )

            detail(
                "Longitude",
                longitude.toString()
            )
        }

        // GOOGLE MAPS LOCATION ACTION

        val mapButton = Button(this).apply {

            text = if (validLocation) {
                "View on Google Maps"
            } else {
                "Restaurant Location Unavailable"
            }

            isAllCaps = false

            textSize = 14f

            setTypeface(null, Typeface.BOLD)

            setTextColor(
                Color.parseColor(
                    if (validLocation) "#101010"
                    else "#99999F"
                )
            )

            background = riderShape(
                if (validLocation) "#FDD103"
                else "#303034",
                12
            )

            isEnabled = validLocation

            setOnClickListener {

                if (latitude != null && longitude != null) {

                    openRestaurantLocation(
                        name,
                        latitude,
                        longitude
                    )
                }
            }
        }

        details.addView(
            mapButton,
            LinearLayout.LayoutParams(
                -1,
                49.dp()
            ).apply {
                topMargin = 15.dp()
            }
        )

        // APPROVAL ACTION

        val action = Button(this).apply {

            text = if (approved) {
                "Revoke Approval"
            } else {
                "Approve Restaurant"
            }

            isAllCaps = false

            textSize = 14f

            setTypeface(null, Typeface.BOLD)

            setTextColor(
                Color.parseColor(
                    if (approved) red else "#101010"
                )
            )

            background = riderShape(
                if (approved) "#49272C" else yellow,
                12
            )

            isEnabled = ownerUid.isNotBlank()

            setOnClickListener {

                confirmRestaurantApproval(
                    restaurantId,
                    name,
                    !approved
                )
            }
        }

        details.addView(
            action,
            LinearLayout.LayoutParams(
                -1,
                49.dp()
            ).apply {
                topMargin = 15.dp()
            }
        )

        if (ownerUid.isBlank()) {

            details.addView(
                riderLabel(
                    "Approval unavailable: restaurant owner is missing.",
                    12f,
                    red
                ).apply {
                    setPadding(0, 8.dp(), 0, 0)
                }
            )
        }

        card.addView(details)

        // EXPAND AND COLLAPSE BUTTON

        val toggle = riderLabel(
            "View full details & actions  ⌄",
            13f,
            yellow,
            true
        ).apply {

            gravity = Gravity.CENTER

            setPadding(
                0,
                17.dp(),
                0,
                5.dp()
            )

            isClickable = true

            isFocusable = true
        }

        fun toggleDetails() {

            val expanding =
                details.visibility != View.VISIBLE

            details.visibility =
                if (expanding) {
                    View.VISIBLE
                } else {
                    View.GONE
                }

            toggle.text =
                if (expanding) {
                    "Hide details  ⌃"
                } else {
                    "View full details & actions  ⌄"
                }
        }

        toggle.setOnClickListener {
            toggleDetails()
        }

        header.setOnClickListener {
            toggleDetails()
        }

        card.addView(toggle)

        container.addView(
            card,
            LinearLayout.LayoutParams(
                -1,
                -2
            ).apply {
                bottomMargin = 14.dp()
            }
        )
    }

    private fun openRestaurantLocation(
        restaurantName: String,
        latitude: Double,
        longitude: Double
    ) {

        if (
            !latitude.isFinite() ||
            !longitude.isFinite() ||
            latitude !in -90.0..90.0 ||
            longitude !in -180.0..180.0
        ) {

            Toast.makeText(
                this,
                "Invalid restaurant location.",
                Toast.LENGTH_SHORT
            ).show()

            return
        }

        val coordinates = "$latitude,$longitude"

        val query = Uri.encode(
            "$coordinates($restaurantName)"
        )

        val mapsUri = Uri.parse(
            "geo:$coordinates?q=$query"
        )

        val mapsIntent = Intent(
            Intent.ACTION_VIEW,
            mapsUri
        ).apply {

            setPackage(
                "com.google.android.apps.maps"
            )
        }

        try {

            startActivity(mapsIntent)

        } catch (e: ActivityNotFoundException) {

            val browserUri = Uri.parse(
                "https://www.google.com/maps/search/" +
                        "?api=1&query=" +
                        Uri.encode(coordinates)
            )

            val browserIntent = Intent(
                Intent.ACTION_VIEW,
                browserUri
            )

            try {

                startActivity(browserIntent)

            } catch (e: ActivityNotFoundException) {

                Toast.makeText(
                    this,
                    "No maps or browser application available.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun confirmRestaurantApproval(id: String, name: String, approve: Boolean) {
        if (!adminVerified || auth.currentUser == null || restaurantActionBusy) return
        val actionLabel = if (approve) "Approve" else "Revoke Approval"
        AlertDialog.Builder(this)
            .setTitle("$actionLabel Restaurant")
            .setMessage(if (approve) {
                "Approve $name ($id) to accept orders?"
            } else {
                "Revoke approval for $name ($id)? The restaurant will be closed. " +
                        "This will be blocked if unfinished orders exist."
            })
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Confirm") { _, _ ->
                if (!adminVerified || auth.currentUser == null || restaurantActionBusy) {
                    return@setPositiveButton
                }
                restaurantActionBusy = true
                val uid = auth.currentUser!!.uid
                val requestData = mapOf("restaurantId" to id, "isApproved" to approve)
                functions.getHttpsCallable("adminSetRestaurantApproval")
                    .call(requestData)
                    .addOnSuccessListener { result ->
                        restaurantActionBusy = false
                        if (isFinishing || isDestroyed || !adminVerified ||
                            auth.currentUser?.uid != uid) return@addOnSuccessListener
                        val response = result.data as? Map<*, *>
                        if (response?.get("success") == true &&
                            response["restaurantId"] == id &&
                            response["isApproved"] == approve) {
                            Toast.makeText(this, "Restaurant approval updated", Toast.LENGTH_LONG).show()
                            showRestaurants()
                        } else {
                            Toast.makeText(this, "Unexpected server response", Toast.LENGTH_LONG).show()
                        }
                    }
                    .addOnFailureListener { error ->
                        restaurantActionBusy = false
                        if (isFinishing || isDestroyed || !adminVerified ||
                            auth.currentUser?.uid != uid) return@addOnFailureListener
                        AlertDialog.Builder(this)
                            .setTitle("Approval not changed")
                            .setMessage(error.localizedMessage ?: "Server rejected this action.")
                            .setPositiveButton("OK", null)
                            .show()
                    }
            }
            .show()
    }


    private fun riderBucket(partner: Map<*, *>): String {
        val account = (partner["accountStatus"] as? String).orEmpty().lowercase()
        val kyc = (partner["kycStatus"] as? String).orEmpty().lowercase()
        return when {
            account == "blocked" -> "blocked"
            account == "suspended" -> "suspended"
            kyc == "denied" -> "denied"
            kyc == "pending" -> "pending"
            partner["isApproved"] == true && account != "blocked" && account != "suspended" -> "approved"
            else -> "incomplete"
        }
    }

    private fun refreshRiderPendingCount() {
        val uid = auth.currentUser?.uid ?: return
        functions.getHttpsCallable("adminGetDeliveryPartnerCounts").call()
            .addOnSuccessListener { result ->
                if (!adminVerified || auth.currentUser?.uid != uid || isFinishing || isDestroyed) return@addOnSuccessListener
                val data = result.data as? Map<*, *> ?: return@addOnSuccessListener
                val counts = data["counts"] as? Map<*, *> ?: return@addOnSuccessListener
                riderPendingCount = (counts["pending"] as? Number)?.toInt() ?: 0
                riderDashboardCountText?.text = "Review rider accounts and approvals • $riderPendingCount waiting"
            }
    }

    private fun riderShape(fill: String, radius: Int = 18, stroke: String? = null): GradientDrawable =
        GradientDrawable().apply {
            setColor(Color.parseColor(fill))
            cornerRadius = radius.dp().toFloat()
            if (stroke != null) setStroke(1.dp(), Color.parseColor(stroke))
        }

    private fun riderLabel(value: String, size: Float, color: String, bold: Boolean = false) =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(Color.parseColor(color))
            if (bold) setTypeface(null, Typeface.BOLD)
            includeFontPadding = true
        }

    private fun showRiderCategories() {
        currentScreen = "rider_categories"
        if (!adminVerified || auth.currentUser == null) return
        partnerRequestSequence++
        val yellow = "#FDD103"
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20.dp(), 22.dp(), 20.dp(), 30.dp())
            setBackgroundColor(Color.parseColor("#0B0B0D"))
        }
        val back = TextView(this).apply {
            text = "‹   DASHBOARD"
            textSize = 13f
            letterSpacing = 0.12f
            setTextColor(Color.parseColor("#C4C4C7"))
            setPadding(2.dp(), 8.dp(), 0, 20.dp())
            setOnClickListener { partnerRequestSequence++; showDashboard(auth.currentUser?.email) }
        }
        root.addView(back)
        root.addView(riderLabel("FLEET MANAGEMENT", 11f, yellow, true).apply { letterSpacing = 0.18f })
        root.addView(riderLabel("Delivery Riders", 30f, "#FFFFFF", true).apply {
            setPadding(0, 4.dp(), 0, 5.dp())
        })
        root.addView(riderLabel("Review applications and manage rider access", 13f, "#99999F"))

        val overview = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20.dp(), 18.dp(), 20.dp(), 18.dp())
            background = riderShape("#1C1C1F", 20, "#333337")
        }
        val overviewParams = LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = 23.dp(); bottomMargin = 22.dp()
        }
        root.addView(overview, overviewParams)
        overview.addView(riderLabel("TOTAL REGISTERED RIDERS", 11f, "#AAAAB0", true).apply {
            letterSpacing = 0.10f
        })
        val totalNumber = riderLabel("—", 37f, "#FFFFFF", true)
        overview.addView(totalNumber)
        val overviewSubtitle = riderLabel("Loading rider statistics…", 12f, "#B8B8BC")
        overview.addView(overviewSubtitle)

        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        header.addView(riderLabel("RIDER CATEGORIES", 12f, "#E5E5E8", true).apply { letterSpacing = 0.11f },
            LinearLayout.LayoutParams(0, -2, 1f))
        val refresh = TextView(this).apply {
            text = "↻  Refresh"
            textSize = 13f
            setTextColor(Color.parseColor(yellow))
            setPadding(8.dp(), 5.dp(), 0, 5.dp())
            setOnClickListener { showRiderCategories() }
        }
        header.addView(refresh)
        root.addView(header)
        val status = riderLabel("Fetching categories…", 13f, "#99999F").apply {
            setPadding(0, 12.dp(), 0, 0)
        }
        root.addView(status)
        val sections = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(sections)
        setContentView(ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(Color.parseColor("#0B0B0D"))
            addView(root)
        })
        val sequence = ++partnerRequestSequence
        val uid = auth.currentUser!!.uid
        functions.getHttpsCallable("adminGetDeliveryPartnerCounts").call()
            .addOnSuccessListener { result ->
                if (isFinishing || isDestroyed || !adminVerified ||
                    auth.currentUser?.uid != uid || sequence != partnerRequestSequence) return@addOnSuccessListener
                val data = result.data as? Map<*, *>
                val counts = data?.get("counts") as? Map<*, *>
                if (data?.get("success") != true || counts == null) {
                    status.text = "Unable to read rider categories. Tap Refresh to retry."
                    return@addOnSuccessListener
                }
                val total = (data["total"] as? Number)?.toInt() ?: 0
                riderPendingCount = (counts["pending"] as? Number)?.toInt() ?: 0
                totalNumber.text = total.toString()
                overviewSubtitle.text = if (riderPendingCount > 0)
                    "$riderPendingCount rider application(s) need your review" else "All applications reviewed • Up to date"
                status.visibility = View.GONE
                sections.removeAllViews()
                // Color and icons distinguish workflow states; data comes from the secure callable.
                val groups = listOf(
                    listOf("pending", "Waiting for Approval", "New registrations to review", "◷", "#FDD103"),
                    listOf("approved", "Approved Riders", "Verified and eligible to deliver", "✓", "#54D69A"),
                    listOf("denied", "Denied Riders", "Applications not approved", "×", "#FF9D6B"),
                    listOf("suspended", "Suspended Riders", "Temporarily restricted accounts", "Ⅱ", "#A7A8FF"),
                    listOf("blocked", "Blocked Riders", "Accounts with access revoked", "⊘", "#FF747D"),
                    listOf("incomplete", "Incomplete Registrations", "KYC documents not yet submitted", "…", "#B5B5BC")
                )
                for (group in groups) {
                    val (key, label, description, symbol, accent) = group
                    val count = (counts[key] as? Number)?.toInt() ?: 0
                    val card = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(15.dp(), 15.dp(), 13.dp(), 15.dp())
                        background = riderShape("#19191C", 17, "#303034")
                        isClickable = true
                        isFocusable = true
                        setOnClickListener { riderCategory = key; showDeliveryPartners() }
                    }
                    sections.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 11.dp() })
                    val icon = riderLabel(symbol, 24f, accent, true).apply {
                        gravity = Gravity.CENTER
                        background = riderShape("#29292D", 13)
                    }
                    card.addView(icon, LinearLayout.LayoutParams(46.dp(), 46.dp()))
                    val middle = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(13.dp(), 0, 6.dp(), 0)
                    }
                    middle.addView(riderLabel(label, 15f, "#FFFFFF", true))
                    middle.addView(riderLabel(description, 11f, "#99999F").apply {
                        setPadding(0, 4.dp(), 0, 0)
                    })
                    card.addView(middle, LinearLayout.LayoutParams(0, -2, 1f))
                    val number = riderLabel(count.toString(), 15f, if (key == "pending" && count > 0) "#111111" else accent, true).apply {
                        gravity = Gravity.CENTER
                        setPadding(10.dp(), 5.dp(), 10.dp(), 5.dp())
                        background = riderShape(if (key == "pending" && count > 0) yellow else "#2C2C30", 11)
                    }
                    card.addView(number)
                    card.addView(riderLabel("  ›", 23f, "#77777D"))
                }
                root.addView(riderLabel("Counts are fetched securely from REVON Firebase.", 11f, "#77777D").apply {
                    setPadding(0, 22.dp(), 0, 0)
                })
            }
            .addOnFailureListener { error ->
                if (sequence == partnerRequestSequence) status.text =
                    "Could not load rider categories: ${error.localizedMessage}\nTap Refresh to retry."
            }
    }

    // Step 58C: Delivery Partner Management. All reads and approval changes
    // use Cloud Functions with server-side Super Admin authorization.
    private fun showDeliveryPartners() {
        if (!adminVerified || auth.currentUser == null) return
        currentScreen = "rider_list"
        val title = when (riderCategory) {
            "pending" -> "Waiting for Approval"
            "approved" -> "Approved Riders"
            "denied" -> "Denied Riders"
            "suspended" -> "Suspended Riders"
            "blocked" -> "Blocked Riders"
            else -> "Incomplete Registrations"
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20.dp(), 22.dp(), 20.dp(), 30.dp())
            setBackgroundColor(Color.parseColor("#0B0B0D"))
        }
        root.addView(riderLabel("‹   DELIVERY RIDERS", 13f, "#C4C4C7").apply {
            setPadding(0, 8.dp(), 0, 20.dp())
            setOnClickListener { partnerRequestSequence++; showRiderCategories() }
        })
        root.addView(riderLabel("FLEET MANAGEMENT", 11f, "#FDD103", true))
        root.addView(riderLabel(title, 28f, "#FFFFFF", true).apply {
            setPadding(0, 5.dp(), 0, 5.dp())
        })
        root.addView(riderLabel("Select a month to see its riders", 12f, "#99999F"))
        val toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 24.dp(), 0, 12.dp())
        }
        val message = riderLabel("Loading months…", 13f, "#BDBDC2")
        toolbar.addView(message, LinearLayout.LayoutParams(0, -2, 1f))
        val refresh = Button(this).apply {
            text = "↻ Refresh"
            isAllCaps = false
            textSize = 12f
            setTextColor(Color.parseColor("#0B0B0D"))
            background = riderShape("#FDD103", 12)
        }
        toolbar.addView(refresh, LinearLayout.LayoutParams(106.dp(), 42.dp()))
        root.addView(toolbar)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(list)
        setContentView(ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(Color.parseColor("#0B0B0D"))
            addView(root)
        })
        refresh.setOnClickListener { loadRiderMonths(list, message, refresh) }
        loadRiderMonths(list, message, refresh)
    }

    private fun loadRiderMonths(list: LinearLayout, message: TextView, refresh: Button) {
        if (!adminVerified) return
        val user = auth.currentUser ?: return
        val sequence = ++partnerRequestSequence
        val uid = user.uid
        val category = riderCategory
        refresh.isEnabled = false
        message.text = "Refreshing Firebase session…"
        monthRiderPages.clear()
        monthRiderCursors.clear()
        monthRiderExpanded.clear()
        list.removeAllViews()

        // Match the existing restaurant flow: obtain a fresh Firebase ID token
        // before invoking the new Super Admin Cloud Function.
        user.getIdToken(true)
            .addOnSuccessListener { tokenResult ->
                if (isFinishing || isDestroyed || !adminVerified ||
                    auth.currentUser?.uid != uid || sequence != partnerRequestSequence) {
                    return@addOnSuccessListener
                }
                if (tokenResult.token.isNullOrBlank()) {
                    refresh.isEnabled = true
                    message.text = "Firebase session token missing. Please sign out and sign in again."
                    return@addOnSuccessListener
                }
                message.text = "Loading monthly counts…"
                functions.getHttpsCallable("adminGetDeliveryPartnerMonths")
                    .call(mapOf("category" to category))
                    .addOnSuccessListener { result ->
                        if (isFinishing || isDestroyed || !adminVerified ||
                            auth.currentUser?.uid != uid || sequence != partnerRequestSequence) {
                            return@addOnSuccessListener
                        }
                        refresh.isEnabled = true
                        val response = result.data as? Map<*, *>
                        val months = response?.get("months") as? List<*>
                        if (response?.get("success") != true || months == null) {
                            message.text = "Unable to read monthly counts"
                            return@addOnSuccessListener
                        }
                        val total = (response["total"] as? Number)?.toInt() ?: 0
                        message.text = "$total rider(s) • ${months.size} month(s)"
                        if (months.isEmpty()) {
                            list.addView(riderLabel("No riders in this category yet.", 14f, "#BDBDC2"))
                        }
                        for (raw in months) {
                            val entry = raw as? Map<*, *> ?: continue
                            val month = entry["month"] as? String ?: continue
                            val count = (entry["count"] as? Number)?.toInt() ?: 0
                            addRiderMonthGroup(list, month, count, category, uid, sequence)
                        }
                    }
                    .addOnFailureListener { error ->
                        if (sequence != partnerRequestSequence) return@addOnFailureListener
                        refresh.isEnabled = true
                        val code = (error as? com.google.firebase.functions.FirebaseFunctionsException)
                            ?.code?.name ?: "UNKNOWN"
                        android.util.Log.e("REVON_MONTHS", "Month function failed: $code", error)
                        message.text = "Could not load months: $code\n" +
                                (error.localizedMessage ?: "No error details")
                    }
            }
            .addOnFailureListener { error ->
                if (sequence != partnerRequestSequence || auth.currentUser?.uid != uid) {
                    return@addOnFailureListener
                }
                refresh.isEnabled = true
                android.util.Log.e("REVON_MONTHS", "Firebase token refresh failed", error)
                message.text = "Firebase session refresh failed: " +
                        (error.localizedMessage ?: "Unknown error") +
                        "\nPlease sign out and sign in again."
            }
    }

    private fun addRiderMonthGroup(list: LinearLayout, month: String, count: Int,
                                   category: String, uid: String, sequence: Int) {
        val monthTitle = if (month == "undated") "Registration date unavailable" else try {
            java.time.YearMonth.parse(month).format(
                DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH))
        } catch (_: Exception) { month }
        val group = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(13.dp(), 12.dp(), 13.dp(), 12.dp())
            background = riderShape("#19191C", 15, "#35353A")
        }
        val header = riderLabel("$monthTitle   •   $count riders     ⌄", 15f, "#FDD103", true).apply {
            setPadding(4.dp(), 7.dp(), 4.dp(), 7.dp())
        }
        group.addView(header)
        val contents = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        val status = riderLabel("", 12f, "#AAAAAF")
        contents.addView(status)
        val cards = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        contents.addView(cards)
        val more = Button(this).apply {
            text = "Load More Riders"
            isAllCaps = false
            textSize = 13f
            setTextColor(Color.parseColor("#101010"))
            background = riderShape("#FDD103", 11)
            visibility = View.GONE
        }
        contents.addView(more, LinearLayout.LayoutParams(-1, 45.dp()).apply { topMargin = 10.dp() })
        group.addView(contents)
        list.addView(group, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = 12.dp() })
        fun loadPage() {
            if (sequence != partnerRequestSequence || auth.currentUser?.uid != uid) return
            more.isEnabled = false
            status.text = "Loading riders…"
            val payload = mutableMapOf<String, Any>("category" to category, "month" to month)
            monthRiderCursors[month]?.let { payload["cursor"] = it }
            functions.getHttpsCallable("adminListDeliveryPartners").call(payload)
                .addOnSuccessListener { result ->
                    if (isFinishing || isDestroyed || sequence != partnerRequestSequence ||
                        auth.currentUser?.uid != uid) return@addOnSuccessListener
                    val response = result.data as? Map<*, *>
                    val page = (response?.get("partners") as? List<*>)
                        ?.mapNotNull { it as? Map<*, *> } ?: emptyList()
                    val loaded = monthRiderPages.getOrPut(month) { mutableListOf() }
                    loaded.addAll(page)
                    cards.removeAllViews()
                    for (rider in loaded) {
                        val date = riderDate(rider["createdAt"])?.let {
                            DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH)
                                .withZone(ZoneId.of("Asia/Kolkata")).format(it)
                        }
                        addDeliveryPartnerCard(cards, rider, date)
                    }
                    monthRiderCursors[month] = response?.get("nextCursor") as? String
                    more.visibility = if (monthRiderCursors[month] != null) View.VISIBLE else View.GONE
                    more.isEnabled = true
                    status.text = "${loaded.size} of $count rider(s) loaded"
                }
                .addOnFailureListener { error ->
                    if (sequence != partnerRequestSequence) return@addOnFailureListener
                    more.isEnabled = true
                    status.text = "Could not load riders: ${error.message}"
                }
        }
        header.setOnClickListener {
            val expanding = contents.visibility != View.VISIBLE
            contents.visibility = if (expanding) View.VISIBLE else View.GONE
            header.text = "$monthTitle   •   $count riders     ${if (expanding) "⌃" else "⌄"}"
            if (expanding && !monthRiderExpanded.contains(month)) {
                monthRiderExpanded.add(month)
                loadPage()
            }
        }
        more.setOnClickListener { loadPage() }
    }

    private fun riderDate(value: Any?): Instant? = try {
        (value as? String)?.takeIf { it.isNotBlank() }?.let { Instant.parse(it) }
    } catch (_: Exception) { null }

    private fun addDeliveryPartnerCard(container: LinearLayout, partner: Map<*, *>, registeredDate: String?) {
        val id = partner["partnerId"] as? String ?: return
        val name = (partner["name"] as? String).orEmpty().ifBlank { "Delivery Partner" }
        val reference = (partner["riderReferenceId"] as? String).orEmpty()
        val kyc = (partner["kycStatus"] as? String).orEmpty()
        val status = (partner["accountStatus"] as? String).orEmpty().lowercase()
        val approved = partner["isApproved"] == true
        val online = partner["isOnline"] == true
        val valid = partner["identityValid"] == true
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(15.dp(), 14.dp(), 15.dp(), 14.dp())
            background = riderShape("#19191C", 16, "#35353A")
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(riderLabel(name.trim().take(1).uppercase(), 18f, "#FDD103", true).apply {
            gravity = Gravity.CENTER
            background = riderShape("#303034", 12)
        }, LinearLayout.LayoutParams(44.dp(), 44.dp()))
        val names = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(11.dp(), 0, 0, 0)
        }
        names.addView(riderLabel(name, 16f, "#FFFFFF", true))
        names.addView(riderLabel(reference, 10f, "#A5A5AD"))
        header.addView(names, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(riderLabel(if (online) "● ONLINE" else "● OFFLINE", 10f,
            if (online) "#54D69A" else "#AAAAAF", true))
        card.addView(header)
        val meta = buildString {
            append(if (status.isBlank()) "UNKNOWN" else status.uppercase(Locale.ENGLISH))
            append("  •  KYC: ")
            append(kyc.ifBlank { "INCOMPLETE" }.uppercase(Locale.ENGLISH))
            if (registeredDate != null) append("  •  $registeredDate")
        }
        card.addView(riderLabel(meta, 11f, "#BDBDC4").apply {
            setPadding(0, 12.dp(), 0, 11.dp())
        })
        val expanded = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        val info = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(12.dp(), 10.dp(), 12.dp(), 10.dp())
            background = riderShape("#242428", 12)
        }
        fun field(label: String, value: String) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, 4.dp(), 0, 4.dp())
            }
            row.addView(riderLabel(label, 11f, "#99999F"), LinearLayout.LayoutParams(88.dp(), -2))
            row.addView(riderLabel(value.ifBlank { "Not provided" }, 12f, "#FFFFFF"),
                LinearLayout.LayoutParams(0, -2, 1f))
            info.addView(row)
        }
        field("Phone", (partner["phone"] as? String).orEmpty())
        field("Email", (partner["email"] as? String).orEmpty())
        field("Reference", reference)
        field("Registered", registeredDate ?: "Date unavailable")
        field("Approval", if (approved) "APPROVED" else "NOT APPROVED")
        field("KYC", kyc.uppercase(Locale.ENGLISH))
        field("Account", status.uppercase(Locale.ENGLISH))
        field("Online", if (online) "YES" else "NO")
        field("Available", if (partner["isAvailable"] == true) "YES" else "NO")
        field("UID", id)
        val denial = (partner["denialReason"] as? String).orEmpty()
        if (denial.isNotBlank()) field("Denial reason", denial)
        val until = (partner["suspendedUntil"] as? String).orEmpty()
        if (until.isNotBlank()) field("Suspended until", until)
        if (!valid) field("Warning", "Identity mismatch — actions disabled")
        expanded.addView(info)
        fun action(label: String, yellow: Boolean = false, click: () -> Unit) {
            expanded.addView(Button(this).apply {
                text = label
                isAllCaps = false
                textSize = 13f
                minHeight = 44.dp()
                setTextColor(Color.parseColor(if (yellow) "#101010" else "#FFFFFF"))
                background = riderShape(if (yellow) "#FDD103" else "#303035", 11)
                setOnClickListener { click() }
            }, LinearLayout.LayoutParams(-1, 44.dp()).apply { topMargin = 8.dp() })
        }
        if (valid && kyc in listOf("pending", "approved", "denied")) {
            action("View KYC Documents  ›", true) {
                showRiderKycReview(id, name, reference, kyc)
            }
        }
        if (valid && kyc.isBlank()) {
            action(if (approved) "Revoke Rider Approval" else "Approve Legacy Rider") {
                confirmDeliveryPartnerApproval(id, name, !approved)
            }
        }
        if (valid && kyc.isNotBlank()) {
            val actions = when (status) {
                "blocked" -> listOf("Unblock / Reinstate Rider" to "reinstate")
                "suspended" -> listOf("Reinstate Now" to "reinstate", "Block Rider" to "block")
                "active" -> when (kyc) {
                    "denied" -> listOf("Allow Resubmission" to "allow_resubmission",
                        "Approve Again" to "approve", "Block Rider" to "block")
                    "approved" -> listOf("Suspend Rider" to "suspend", "Block Rider" to "block")
                    else -> listOf("Block Rider" to "block", "Suspend Rider" to "suspend")
                }
                else -> emptyList()
            }
            for ((label, actionCode) in actions) action(label) {
                if (actionCode == "suspend") chooseSuspensionDuration(id)
                else manageRiderAccess(id, actionCode)
            }
        }
        card.addView(expanded)
        val toggle = riderLabel("View full details & actions   ⌄", 12f, "#FDD103", true).apply {
            gravity = Gravity.CENTER
            setPadding(0, 14.dp(), 0, 2.dp())
            setOnClickListener {
                val open = expanded.visibility != View.VISIBLE
                expanded.visibility = if (open) View.VISIBLE else View.GONE
                text = if (open) "Hide details   ⌃" else "View full details & actions   ⌄"
            }
        }
        card.addView(toggle)
        container.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = 9.dp() })
    }

    private val kycDocuments = listOf(
        "license_front" to "Driving License — Front",
        "license_back" to "Driving License — Back",
        "aadhaar_front" to "Aadhaar — Front",
        "aadhaar_back" to "Aadhaar — Back",
        "selfie" to "Selfie"
    )

    private fun showRiderKycReview(id: String, name: String, reference: String, status: String) {
        if (!adminVerified || auth.currentUser == null) return
        val signedInUid = auth.currentUser!!.uid
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18.dp(), 18.dp(), 18.dp(), 18.dp())
            setBackgroundColor(Color.parseColor("#151518"))
        }
        content.addView(riderLabel("IDENTITY VERIFICATION", 11f, "#FDD103", true))
        content.addView(riderLabel(name, 22f, "#FFFFFF", true).apply {
            setPadding(0, 8.dp(), 0, 4.dp())
        })
        content.addView(riderLabel(reference, 12f, "#B8B8BE"))
        content.addView(riderLabel("KYC STATUS  •  ${status.uppercase(Locale.ENGLISH)}",
            12f, if (status == "approved") "#54D69A" else "#FDD103", true).apply {
            setPadding(0, 12.dp(), 0, 15.dp())
        })
        content.addView(riderLabel("DOCUMENTS  (5)", 12f, "#FFFFFF", true).apply {
            setPadding(0, 0, 0, 8.dp())
        })
        for ((index, entry) in kycDocuments.withIndex()) {
            val (kind, label) = entry
            val line = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(12.dp(), 8.dp(), 12.dp(), 8.dp())
                background = riderShape("#26262A", 11)
                setOnClickListener { fetchRiderKycImage(id, kind, label, signedInUid) }
            }
            line.addView(riderLabel("${index + 1}.  $label", 12f, "#FFFFFF"),
                LinearLayout.LayoutParams(0, -2, 1f))
            line.addView(riderLabel("VIEW  ›", 11f, "#FDD103", true))
            content.addView(line, LinearLayout.LayoutParams(-1, 49.dp()).apply {
                bottomMargin = 7.dp()
            })
        }
        val dialog = AlertDialog.Builder(this)
            .setView(ScrollView(this).apply { addView(content) })
            .setNegativeButton("Close", null)
            .create()
        if (status == "pending") {
            content.addView(riderLabel("DECISION", 12f, "#FFFFFF", true).apply {
                setPadding(0, 10.dp(), 0, 0)
            })
            fun decision(label: String, color: String, click: () -> Unit) {
                content.addView(Button(this).apply {
                    text = label
                    isAllCaps = false
                    textSize = 13f
                    setTextColor(Color.parseColor(if (color == "#FDD103") "#101010" else "#FFFFFF"))
                    background = riderShape(color, 11)
                    setOnClickListener { click() }
                }, LinearLayout.LayoutParams(-1, 46.dp()).apply { topMargin = 9.dp() })
            }
            decision("Approve Rider", "#FDD103") {
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("Approve KYC")
                    .setMessage("Confirm you have checked all five documents for $name ($reference).")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Approve") { _, _ ->
                        dialog.dismiss()
                        reviewRiderKyc(id, "approved", "")
                    }.show()
            }
            decision("Deny Rider", "#703039") {
                val reason = EditText(this@MainActivity).apply {
                    hint = "Reason (minimum 5 characters)"
                    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    minLines = 2
                    setPadding(20.dp(), 12.dp(), 20.dp(), 12.dp())
                }
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("Deny KYC")
                    .setMessage("This will prevent the rider's email from registering again.")
                    .setView(reason)
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Deny") { _, _ ->
                        val text = reason.text.toString().trim()
                        if (text.length !in 5..500) {
                            Toast.makeText(this@MainActivity,
                                "Enter a reason between 5 and 500 characters", Toast.LENGTH_LONG).show()
                        } else {
                            dialog.dismiss()
                            reviewRiderKyc(id, "denied", text)
                        }
                    }.show()
            }
        }
        dialog.show()
    }

    private fun chooseSuspensionDuration(id: String) {
        val labels = arrayOf("1 hour", "6 hours", "12 hours", "24 hours",
            "3 days", "7 days", "Custom (hours)")
        val values = intArrayOf(1, 6, 12, 24, 72, 168)
        AlertDialog.Builder(this)
            .setTitle("Suspend Rider — Duration")
            .setItems(labels) { _, which ->
                if (which < values.size) {
                    manageRiderAccess(id, "suspend", values[which])
                } else {
                    val input = EditText(this).apply {
                        hint = "Hours (1 to 720)"
                        inputType = android.text.InputType.TYPE_CLASS_NUMBER
                    }
                    val dialog = AlertDialog.Builder(this)
                        .setTitle("Custom suspension duration")
                        .setView(input)
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Continue", null)
                        .create()
                    dialog.setOnShowListener {
                        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                            val hours = input.text.toString().toIntOrNull()
                            if (hours == null || hours !in 1..720) {
                                input.error = "Choose 1–720 hours"
                            } else {
                                dialog.dismiss()
                                manageRiderAccess(id, "suspend", hours)
                            }
                        }
                    }
                    dialog.show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun manageRiderAccess(id: String, action: String, durationHours: Int? = null) {
        if (!adminVerified || auth.currentUser == null || partnerActionBusy) return
        val reasonInput = EditText(this).apply {
            hint = "Reason (at least 5 characters)"
            setPadding(18.dp(), 18.dp(), 18.dp(), 18.dp())
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(action.replace("_", " ").uppercase())
            .setMessage("This action is recorded in the audit history. Approved documents remain locked.")
            .setView(reasonInput)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Confirm", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val reason = reasonInput.text.toString().trim()
                if (reason.length !in 5..500) {
                    reasonInput.error = "Enter a reason of 5 to 500 characters"
                    return@setOnClickListener
                }
                val adminUid = auth.currentUser?.uid ?: return@setOnClickListener
                partnerActionBusy = true
                dialog.dismiss()
                functions.getHttpsCallable("adminManageRiderAccess")
                    .call(mutableMapOf<String, Any>().apply {
                        put("partnerId", id)
                        put("action", action)
                        put("reason", reason)
                        if (action == "suspend" && durationHours != null) {
                            put("durationHours", durationHours)
                        }
                    })
                    .addOnSuccessListener {
                        partnerActionBusy = false
                        if (!isFinishing && !isDestroyed && auth.currentUser?.uid == adminUid) {
                            Toast.makeText(this, "Action completed", Toast.LENGTH_LONG).show()
                            showRiderCategories()
                        }
                    }
                    .addOnFailureListener { error ->
                        partnerActionBusy = false
                        if (!isFinishing && !isDestroyed) {
                            AlertDialog.Builder(this)
                                .setTitle("Action failed")
                                .setMessage(error.localizedMessage ?: "Unknown error")
                                .setPositiveButton("OK", null).show()
                        }
                    }
            }
        }
        dialog.show()
    }

    private fun fetchRiderKycImage(id: String, kind: String, label: String, adminUid: String) {
        if (!adminVerified || auth.currentUser?.uid != adminUid) return
        Toast.makeText(this, "Loading $label...", Toast.LENGTH_SHORT).show()
        functions.getHttpsCallable("adminGetRiderKycImage")
            .call(mapOf("partnerId" to id, "kind" to kind))
            .addOnSuccessListener { result ->
                if (isFinishing || isDestroyed || !adminVerified ||
                    auth.currentUser?.uid != adminUid) return@addOnSuccessListener
                val response = result.data as? Map<*, *>
                val encoded = response?.get("base64") as? String
                if (response?.get("success") != true || encoded.isNullOrBlank()) {
                    Toast.makeText(this, "Invalid image response", Toast.LENGTH_LONG).show()
                    return@addOnSuccessListener
                }
                try {
                    val bytes = Base64.decode(encoded, Base64.DEFAULT)
                    if (bytes.size > 400000) throw IllegalArgumentException("Image too large")
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                    if (bounds.outWidth <= 0 || bounds.outHeight <= 0 ||
                        bounds.outWidth > 10000 || bounds.outHeight > 10000) {
                        throw IllegalArgumentException("Invalid image dimensions")
                    }
                    val sample = maxOf(1, maxOf(bounds.outWidth, bounds.outHeight) / 1600)
                    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size,
                        BitmapFactory.Options().apply { inSampleSize = sample })
                        ?: throw IllegalArgumentException("Cannot decode image")
                    val image = ImageView(this).apply {
                        setImageBitmap(bitmap)
                        adjustViewBounds = true
                        scaleType = ImageView.ScaleType.FIT_CENTER
                    }
                    AlertDialog.Builder(this).setTitle(label)
                        .setView(ScrollView(this).apply {
                            setPadding(12.dp(), 12.dp(), 12.dp(), 12.dp())
                            addView(image)
                        }).setPositiveButton("Close", null).show()
                } catch (error: Exception) {
                    Toast.makeText(this, "Cannot display document: ${error.localizedMessage}",
                        Toast.LENGTH_LONG).show()
                }
            }
            .addOnFailureListener { error ->
                if (!isFinishing && !isDestroyed && auth.currentUser?.uid == adminUid) {
                    AlertDialog.Builder(this).setTitle("Document unavailable")
                        .setMessage(error.localizedMessage ?: "Could not load document")
                        .setPositiveButton("OK", null).show()
                }
            }
    }

    private fun reviewRiderKyc(id: String, decision: String, reason: String) {
        if (!adminVerified || auth.currentUser == null || partnerActionBusy) return
        val adminUid = auth.currentUser!!.uid
        partnerActionBusy = true
        functions.getHttpsCallable("adminReviewDeliveryPartnerKyc")
            .call(mapOf("partnerId" to id, "decision" to decision, "reason" to reason))
            .addOnSuccessListener { result ->
                partnerActionBusy = false
                if (isFinishing || isDestroyed || !adminVerified ||
                    auth.currentUser?.uid != adminUid) return@addOnSuccessListener
                val response = result.data as? Map<*, *>
                if (response?.get("success") == true && response["partnerId"] == id &&
                    response["status"] == decision) {
                    Toast.makeText(this, "Rider KYC $decision", Toast.LENGTH_LONG).show()
                    showRiderCategories()
                } else {
                    Toast.makeText(this, "Unexpected KYC review response", Toast.LENGTH_LONG).show()
                }
            }
            .addOnFailureListener { error ->
                partnerActionBusy = false
                if (!isFinishing && !isDestroyed && auth.currentUser?.uid == adminUid) {
                    AlertDialog.Builder(this).setTitle("KYC review failed")
                        .setMessage(error.localizedMessage ?: "Server rejected review")
                        .setPositiveButton("OK", null).show()
                }
            }
    }

    private fun confirmDeliveryPartnerApproval(id: String, name: String, approve: Boolean) {
        if (!adminVerified || auth.currentUser == null || partnerActionBusy) return
        val label = if (approve) "Approve Rider" else "Revoke Rider Approval"
        AlertDialog.Builder(this)
            .setTitle(label)
            .setMessage(if (approve) {
                "Approve $name ($id) to accept delivery orders?"
            } else {
                "Revoke approval for $name ($id)? The rider will be set offline. " +
                        "This is blocked while an active delivery exists."
            })
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Confirm") { _, _ ->
                if (!adminVerified || auth.currentUser == null || partnerActionBusy) {
                    return@setPositiveButton
                }
                partnerActionBusy = true
                val uid = auth.currentUser!!.uid
                functions.getHttpsCallable("adminSetDeliveryPartnerApproval")
                    .call(mapOf("partnerId" to id, "isApproved" to approve))
                    .addOnSuccessListener { result ->
                        partnerActionBusy = false
                        if (isFinishing || isDestroyed || !adminVerified ||
                            auth.currentUser?.uid != uid) return@addOnSuccessListener
                        val response = result.data as? Map<*, *>
                        if (response?.get("success") == true &&
                            response["partnerId"] == id && response["isApproved"] == approve) {
                            Toast.makeText(this, "Rider approval updated", Toast.LENGTH_LONG).show()
                            showRiderCategories()
                        } else {
                            Toast.makeText(this, "Unexpected server response", Toast.LENGTH_LONG).show()
                        }
                    }
                    .addOnFailureListener { error ->
                        partnerActionBusy = false
                        if (isFinishing || isDestroyed || !adminVerified ||
                            auth.currentUser?.uid != uid) return@addOnFailureListener
                        AlertDialog.Builder(this)
                            .setTitle("Rider approval not changed")
                            .setMessage(error.localizedMessage ?: "Server rejected this action.")
                            .setPositiveButton("OK", null)
                            .show()
                    }
            }
            .show()
    }


    // Step 59C: Read-only Orders Management. All reads are authorized by
    // authorized callable functions on the server; the app never reads admin orders directly.
    private val orderGroups = listOf(
        "placed" to "Newly Placed", "accepted" to "Accepted", "preparing" to "Preparing",
        "ready_for_pickup" to "Ready for Pickup", "picked_up" to "Picked Up",
        "out_for_delivery" to "Out for Delivery", "delivered" to "Completed",
        "cancelled" to "Cancelled", "rejected" to "Rejected", "all" to "All Orders & History")

    private fun orderRoot(title: String, back: () -> Unit): LinearLayout {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20.dp(), 32.dp(), 20.dp(), 28.dp())
            setBackgroundColor(Color.parseColor("#0B0B0D"))
        }
        root.addView(riderLabel("‹   BACK", 14f, "#FDD103", true).apply {
            setPadding(0, 12.dp(), 0, 22.dp()); setOnClickListener { back() }
        })
        if (localTest) root.addView(riderLabel("LOCAL TEST • demo-revon", 12f, "#FDD103", true))
        root.addView(riderLabel("ORDER MANAGEMENT", 11f, "#FDD103", true))
        root.addView(riderLabel(title, 28f, "#FFFFFF", true))
        setContentView(ScrollView(this).apply { isFillViewport = true; addView(root) })
        return root
    }

    private fun orderButton(label: String, action: () -> Unit): Button = Button(this).apply {
        text = label; isAllCaps = false; setTextColor(Color.BLACK)
        background = riderShape("#FDD103", 12); setOnClickListener { action() }
        layoutParams = LinearLayout.LayoutParams(-1, 48.dp()).apply { topMargin = 10.dp(); bottomMargin = 10.dp() }
    }

    private fun orderCall(name: String, args: Map<String, Any>, seq: Int, fail: (String) -> Unit, done: (Map<*, *>) -> Unit) {
        val user = auth.currentUser ?: return
        fun valid() = adminVerified && !isFinishing && !isDestroyed && auth.currentUser?.uid == user.uid && orderRequestSequence == seq
        user.getIdToken(true).addOnSuccessListener {
            if (!valid()) return@addOnSuccessListener
            functions.getHttpsCallable(name).call(args).addOnSuccessListener { result ->
                if (valid()) {
                    val data = result.data as? Map<*, *>
                    if (data?.get("success") == true) done(data) else fail("Unexpected response")
                }
            }.addOnFailureListener { if (valid()) fail(it.localizedMessage ?: "Request failed") }
        }.addOnFailureListener { if (valid()) fail(it.localizedMessage ?: "Sign-in failed") }
    }

    private fun orderAccent(status: String): String = when (status) {
        "placed" -> "#FDD103"
        "accepted", "out_for_delivery" -> "#60A5FA"
        "preparing" -> "#FB923C"
        "ready_for_pickup" -> "#C084FC"
        "picked_up" -> "#22D3EE"
        "delivered" -> "#54D69A"
        "cancelled", "rejected" -> "#FF747D"
        else -> "#FDD103"
    }

    private fun showOrders() {
        if (!adminVerified || auth.currentUser == null) return
        currentScreen = "orders"
        val seq = ++orderRequestSequence
        val root = orderRoot("Platform Orders") { orderRequestSequence++; showDashboard(auth.currentUser?.email) }
        val overview = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = riderShape("#19191C", 18, "#303034")
            setPadding(18.dp(),18.dp(),18.dp(),18.dp())
        }
        root.addView(overview, LinearLayout.LayoutParams(-1,-2).apply { topMargin = 18.dp() })
        overview.addView(riderLabel("TOTAL PLATFORM ORDERS", 12f, "#AAAAAA", true))
        val total = riderLabel("—", 38f, "#FDD103", true)
        val today = riderLabel("Loading counts…", 14f, "#FFFFFF")
        overview.addView(total); overview.addView(today)
        root.addView(orderButton("Refresh dashboard") { showOrders() })
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(list)
        orderCall("adminOrderDashboard", emptyMap(), seq, { today.text = "Unable to load: $it" }) { data ->
            total.text = data["total"].toString()
            today.text = "Today's orders: ${data["today"]}"
            val counts = data["counts"] as? Map<*, *>
            for ((key, label) in orderGroups) {
                val count = if (key == "all") data["total"] else counts?.get(key)
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    background = riderShape("#19191C", 15, "#303034")
                    setPadding(14.dp(),15.dp(),14.dp(),15.dp())
                    setOnClickListener { showOrderList(key, label) }
                }
                row.addView(riderLabel("●", 18f, orderAccent(key), true))
                row.addView(riderLabel("  $label", 15f, "#FFFFFF", true), LinearLayout.LayoutParams(0,-2,1f))
                row.addView(riderLabel("${count ?: "—"}  ›", 19f, orderAccent(key), true))
                list.addView(row, LinearLayout.LayoutParams(-1,-2).apply { bottomMargin = 9.dp() })
            }
        }
        root.addView(orderButton("Search / Browse All Orders") { showOrderList("all", "All Orders & History") })
    }

    private fun showOrderList(status: String, label: String) {
        if (!adminVerified || auth.currentUser == null) return
        currentScreen = "order_list"
        val root = orderRoot(label) { showOrders() }
        val search = EditText(this).apply {
            hint = "Exact order ID"; setTextColor(Color.WHITE); setHintTextColor(Color.LTGRAY); isSingleLine = true
        }
        root.addView(search)
        var selectedMonth = ""
        lateinit var monthButton: Button
        val message = riderLabel("", 13f, "#AAAAAA")
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun load() {
            val seq = ++orderRequestSequence
            list.removeAllViews()
            message.text = "Loading…"
            val query = search.text.toString().trim()
            if (query.isNotEmpty()) {
                orderCall("adminOrderPage", mapOf("status" to status, "search" to query), seq,
                    { message.text = "Unable to search: $it" }) { data ->
                    val orders = (data["orders"] as? List<*>).orEmpty().mapNotNull { it as? Map<*, *> }
                    message.text = if (orders.isEmpty()) "No matching order." else "${orders.size} matching order(s)"
                    orders.forEach { addOrderCard(list, it) }
                }
                return
            }
            if (selectedMonth.isNotEmpty()) {
                message.text = "Selected month"
                addOrderMonth(list, status, selectedMonth, null, seq)
                return
            }
            var before: String? = null
            var groups = 0
            var busy = false
            lateinit var older: Button
            fun loadMonths() {
                if (busy) return
                busy = true; older.isEnabled = false
                val args = mutableMapOf<String, Any>("status" to status)
                before?.let { args["before"] = it }
                orderCall("adminOrderMonths", args, seq, {
                    busy = false; older.isEnabled = true; older.visibility = View.VISIBLE
                    message.text = "Unable to load months: $it"
                }) { data ->
                    busy = false
                    list.removeView(older)
                    for (entry in (data["months"] as? List<*>).orEmpty()) {
                        val m = entry as? Map<*, *> ?: continue
                        val month = m["month"] as? String ?: continue
                        addOrderMonth(list, status, month, (m["count"] as? Number)?.toInt(), seq)
                        groups++
                    }
                    before = data["nextBefore"] as? String
                    message.text = if (groups == 0) "No orders in this category." else "$groups month(s) • Tap to expand"
                    older.isEnabled = true
                    older.visibility = if (before == null) View.GONE else View.VISIBLE
                    list.addView(older)
                }
            }
            older = orderButton("Load older months") { loadMonths() }
            older.visibility = View.GONE
            list.addView(older)
            loadMonths()
        }
        monthButton = orderButton("Month: All months") {
            val now = java.time.YearMonth.now(ZoneId.of("Asia/Kolkata"))
            android.app.DatePickerDialog(this, { _, y, m, _ ->
                selectedMonth = String.format(Locale.US, "%04d-%02d", y, m + 1)
                monthButton.text = "Month: $selectedMonth"
                search.setText("")
                load()
            }, now.year, now.monthValue - 1, 1).show()
        }
        root.addView(monthButton)
        root.addView(orderButton("Clear filters") { selectedMonth = ""; monthButton.text = "Month: All months"; search.setText(""); load() })
        root.addView(orderButton("Search / Refresh") { load() })
        root.addView(message); root.addView(list)
        load()
    }

    private fun addOrderMonth(list: LinearLayout, status: String, month: String, count: Int?, seq: Int) {
        val title = try { java.time.YearMonth.parse(month).format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)) } catch (_: Exception) { month }
        val group = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = riderShape("#19191C",15,"#35353A")
            setPadding(12.dp(),12.dp(),12.dp(),12.dp())
        }
        val heading = "$title" + (count?.let { "  •  $it orders" } ?: "")
        val header = riderLabel("$heading  ⌄", 16f, "#FDD103", true).apply { setPadding(0,8.dp(),0,8.dp()) }
        group.addView(header)
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        group.addView(body)
        val msg = riderLabel("", 12f, "#AAAAAA")
        val cards = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(msg); body.addView(cards)
        var cursor: String? = null
        var busy = false
        var started = false
        val seen = mutableSetOf<String>()
        lateinit var more: Button
        fun loadPage() {
            if (busy || seq != orderRequestSequence) return
            busy = true; more.isEnabled = false; msg.text = "Loading orders…"
            val args = mutableMapOf<String, Any>("status" to status, "month" to month)
            cursor?.let { args["cursor"] = it }
            orderCall("adminOrderPage", args, seq, {
                busy = false; more.isEnabled = true; more.visibility = View.VISIBLE
                more.text = "Retry"; msg.text = "Unable to load: $it"
            }) { data ->
                busy = false; started = true
                for (entry in (data["orders"] as? List<*>).orEmpty()) {
                    val order = entry as? Map<*, *> ?: continue
                    val id = order["orderId"] as? String ?: continue
                    if (seen.add(id)) addOrderCard(cards, order)
                }
                cursor = data["nextCursor"] as? String
                msg.text = if (seen.isEmpty()) "No orders this month." else "${seen.size}" + (count?.let { " of $it" } ?: "") + " orders loaded"
                more.text = "Load More Orders"; more.isEnabled = true
                more.visibility = if (cursor == null) View.GONE else View.VISIBLE
            }
        }
        more = orderButton("Load More Orders") { loadPage() }
        more.visibility = View.GONE; body.addView(more)
        header.setOnClickListener {
            val open = body.visibility != View.VISIBLE
            body.visibility = if (open) View.VISIBLE else View.GONE
            header.text = "$heading  " + if (open) "⌃" else "⌄"
            if (open && !started) loadPage()
        }
        list.addView(group, LinearLayout.LayoutParams(-1,-2).apply { bottomMargin = 10.dp() })
        if (count == null) header.performClick()
    }

    private fun addOrderCard(container: LinearLayout, order: Map<*, *>) {
        fun value(key: String) = order[key]?.toString()?.takeIf { it.isNotBlank() } ?: "—"
        fun money(key: String) = (order[key] as? Number)?.let { String.format(Locale.US, "₹%.2f", it.toDouble()) } ?: "—"
        fun date(key: String): String = try { DateTimeFormatter.ofPattern("dd MMM yyyy, hh:mm a", Locale.ENGLISH).withZone(ZoneId.of("Asia/Kolkata")).format(Instant.parse(value(key))) } catch (_: Exception) { value(key) }
        val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = riderShape("#19191C", 16, "#303034"); setPadding(14.dp(),14.dp(),14.dp(),14.dp()) }
        card.addView(riderLabel(value("restaurantName"), 18f, "#FDD103", true))
        card.addView(riderLabel("${value("orderStatus").replace('_',' ').uppercase()}  •  ${money("total")}", 15f, "#FFFFFF", true))
        card.addView(riderLabel(date("createdAt"), 12f, "#AAAAAA"))
        val details = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        for ((key, label) in listOf("orderId" to "Order ID", "restaurantId" to "Restaurant ID", "customerId" to "Customer UID", "deliveryPartnerId" to "Rider UID", "deliveryStatus" to "Delivery", "paymentMethod" to "Payment method", "paymentStatus" to "Payment status", "rejectionReason" to "Rejection reason")) {
            details.addView(riderLabel("$label: ${value(key)}", 13f, "#DDDDDD"))
        }
        for (key in listOf("subtotal", "deliveryFee", "platformFee", "total")) details.addView(riderLabel("$key: ${money(key)}", 13f, "#DDDDDD"))
        for (item in (order["items"] as? List<*>).orEmpty()) {
            val m = item as? Map<*, *> ?: continue
            details.addView(riderLabel("${m["quantity"]} × ${m["name"]}  •  ₹${m["lineTotal"]}", 13f, "#DDDDDD"))
        }
        for (key in listOf("createdAt", "readyForPickupAt", "deliveryAssignedAt", "deliveryPickedUpAt", "deliveryStartedAt", "deliveredAt", "cancelledAt", "rejectedAt", "updatedAt")) {
            if (order[key] != null) details.addView(riderLabel("$key: ${date(key)}", 12f, "#AAAAAA"))
        }
        card.addView(details)
        card.addView(riderLabel("View order details  ⌄", 14f, "#FDD103", true).apply {
            setPadding(0,15.dp(),0,6.dp()); setOnClickListener {
                val open = details.visibility != View.VISIBLE
                details.visibility = if (open) View.VISIBLE else View.GONE
                text = if (open) "Hide details  ⌃" else "View order details  ⌄"
            }
        })
        container.addView(card, LinearLayout.LayoutParams(-1,-2).apply { topMargin = 10.dp() })
    }

    // Step 60C: Customer profiles are fetched through a Super Admin-only
    // callable function. This screen does not modify customer accounts.
    private fun showCustomers() {
        currentScreen = "customers"
        if (!adminVerified || auth.currentUser == null) return
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18.dp(), 20.dp(), 18.dp(), 24.dp())
            setBackgroundColor(Color.parseColor("#101010"))
        }
        root.addView(Button(this).apply {
            text = "← Back to Dashboard"
            isAllCaps = false
            setOnClickListener {
                customerRequestSequence++
                showDashboard(auth.currentUser?.email)
            }
        })
        root.addView(TextView(this).apply {
            text = "CUSTOMERS"
            textSize = 25f
            setTextColor(Color.parseColor("#FDD103"))
            setTypeface(null, android.graphics.Typeface.BOLD)
            setPadding(0, 16.dp(), 0, 12.dp())
        })
        val refresh = Button(this).apply {
            text = "Refresh Customers"
            isAllCaps = false
        }
        root.addView(refresh)
        val message = TextView(this).apply {
            text = "Loading customers..."
            textSize = 14f
            setTextColor(Color.WHITE)
            setPadding(0, 12.dp(), 0, 14.dp())
        }
        root.addView(message)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(list)
        setContentView(ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(Color.parseColor("#101010"))
            addView(root)
        })
        refresh.setOnClickListener { loadCustomers(list, message, refresh) }
        loadCustomers(list, message, refresh)
    }

    private fun loadCustomers(container: LinearLayout, message: TextView, refresh: Button) {
        if (!adminVerified) return
        val user = auth.currentUser ?: return
        val uid = user.uid
        val sequence = ++customerRequestSequence
        refresh.isEnabled = false
        message.text = "Refreshing Firebase sign-in..."
        user.getIdToken(true)
            .addOnSuccessListener { tokenResult ->
                if (isFinishing || isDestroyed || !adminVerified ||
                    auth.currentUser?.uid != uid || sequence != customerRequestSequence) {
                    return@addOnSuccessListener
                }
                if (tokenResult.token.isNullOrBlank()) {
                    refresh.isEnabled = true
                    message.text = "Firebase sign-in token is missing. Sign out and sign in again."
                    return@addOnSuccessListener
                }
                message.text = "Loading customers..."
                functions.getHttpsCallable("adminListCustomers").call()
                    .addOnSuccessListener { result ->
                        if (isFinishing || isDestroyed || !adminVerified ||
                            auth.currentUser?.uid != uid || sequence != customerRequestSequence) {
                            return@addOnSuccessListener
                        }
                        refresh.isEnabled = true
                        val response = result.data as? Map<*, *>
                        val customers = response?.get("customers") as? List<*>
                        if (response?.get("success") != true || customers == null) {
                            message.text = "Unexpected customers response."
                            return@addOnSuccessListener
                        }
                        container.removeAllViews()
                        message.text = if (customers.isEmpty()) {
                            "No customer profiles found in the users collection."
                        } else {
                            "${customers.size} customer(s) shown (first 100 maximum)"
                        }
                        for (entry in customers) {
                            val customer = entry as? Map<*, *> ?: continue
                            addCustomerCard(container, customer)
                        }
                    }
                    .addOnFailureListener { error ->
                        if (isFinishing || isDestroyed || !adminVerified ||
                            auth.currentUser?.uid != uid || sequence != customerRequestSequence) {
                            return@addOnFailureListener
                        }
                        refresh.isEnabled = true
                        val code = (error as? com.google.firebase.functions.FirebaseFunctionsException)
                            ?.code?.name ?: "UNKNOWN"
                        message.text = "Unable to load customers.\nError code: $code\n" +
                                (error.localizedMessage ?: "No error details")
                    }
            }
            .addOnFailureListener { error ->
                if (isFinishing || isDestroyed || !adminVerified ||
                    auth.currentUser?.uid != uid || sequence != customerRequestSequence) {
                    return@addOnFailureListener
                }
                refresh.isEnabled = true
                message.text = "Firebase token refresh failed: " +
                        (error.localizedMessage ?: "Unknown error")
            }
    }

    private fun addCustomerCard(container: LinearLayout, customer: Map<*, *>) {
        fun value(key: String): String = (customer[key] as? String).orEmpty()
        fun shown(key: String): String = value(key).ifBlank { "—" }
        val id = value("customerId")
        if (id.isBlank()) return
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16.dp(), 16.dp(), 16.dp(), 16.dp())
            setBackgroundColor(Color.parseColor("#202020"))
        }
        card.addView(TextView(this).apply {
            text = value("name").ifBlank { "Customer" }
            textSize = 19f
            setTextColor(Color.parseColor("#FDD103"))
            setTypeface(null, android.graphics.Typeface.BOLD)
        })
        card.addView(TextView(this).apply {
            text = "Customer UID: $id\n" +
                    "Email: ${shown("email")}\n" +
                    "Phone: ${shown("phone")}\n" +
                    "Registered: ${shown("createdAt")}"
            textSize = 14f
            setTextColor(Color.WHITE)
            setPadding(0, 10.dp(), 0, 0)
        })
        container.addView(card, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = 14.dp() })
    }

    private fun signOut() {
        verificationSequence++
        restaurantRequestSequence++
        partnerRequestSequence++
        orderRequestSequence++
        customerRequestSequence++
        restaurantActionBusy = false
        partnerActionBusy = false
        adminVerified = false
        auth.signOut()
        if (localTest) { showLoginLayout(); updateUi(); return }
        GoogleSignIn.getClient(this, GoogleSignInOptions.DEFAULT_SIGN_IN)
            .signOut().addOnCompleteListener {
                if (!isFinishing && !isDestroyed) {
                    showLoginLayout()
                    updateUi()
                }
            }
    }

    private fun Int.dp(): Int = (this * resources.displayMetrics.density).toInt()
}
