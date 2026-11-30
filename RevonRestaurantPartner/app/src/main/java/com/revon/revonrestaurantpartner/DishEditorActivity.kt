package com.revon.revonrestaurantpartner

import android.net.Uri
import android.os.Bundle
import android.util.Base64
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.bumptech.glide.Glide
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.MaterialAutoCompleteTextView
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class DishEditorActivity : AppCompatActivity() {

    private lateinit var restaurantId: String
    private var itemId: String? = null
    private var createRequestId = MenuApi.newRequestId()

    private lateinit var save: MaterialButton
    private lateinit var error: TextView
    private lateinit var image: ImageView
    private lateinit var imageStatus: TextView
    private lateinit var variants: LinearLayout
    private lateinit var addOns: LinearLayout

    private var imagePath = ""
    private var imageUrl = ""
    private var pendingImage: ByteArray? = null
    private var preparingImage = false
    private var saving = false
    private var loaded = false
    private var original = ""

    private val picker = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri -> uri?.let(::prepareImage) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        restaurantId = intent.getStringExtra("restaurantId").orEmpty()
        itemId = intent.getStringExtra("itemId")
        if (!MenuApi.validRestaurantId(restaurantId)) {
            Toast.makeText(this, "Restaurant session missing. Please sign in again.", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        // After process death this must be the same ID, or a retry could add the dish twice.
        savedInstanceState?.getString("createRequestId")?.let { createRequestId = it }

        enableDarkEdgeToEdge()
        setContentView(R.layout.activity_dish_editor)
        applySystemBarPadding()

        save = findViewById(R.id.editorSave)
        error = findViewById(R.id.editorError)
        image = findViewById(R.id.editorImage)
        imageStatus = findViewById(R.id.editorImageStatus)
        variants = findViewById(R.id.dishVariants)
        addOns = findViewById(R.id.dishAddOns)
        fillSkeleton(findViewById(R.id.editorLoading), 5, 90)

        findViewById<TextView>(R.id.editorTitle).text =
            if (itemId == null) "Add New Dish" else "Edit Dish"
        findViewById<View>(R.id.editorBack).setOnClickListener {
            onBackPressedDispatcher.onBackPressed()
        }
        findViewById<View>(R.id.editorRetry).setOnClickListener { load() }
        findViewById<View>(R.id.editorPickImage).setOnClickListener {
            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
        findViewById<View>(R.id.editorRemoveImage).setOnClickListener {
            pendingImage = null
            imagePath = ""
            imageUrl = ""
            showImage()
        }
        findViewById<View>(R.id.dishAddVariant).setOnClickListener {
            addOption(variants, null, MAX_VARIANTS, "variants")
        }
        findViewById<View>(R.id.dishAddAddOn).setOnClickListener {
            addOption(addOns, null, MAX_ADD_ONS, "add-ons")
        }
        save.setOnClickListener { submit() }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = leave()
        })
        load()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("createRequestId", createRequestId)
        super.onSaveInstanceState(outState)
    }

    // ------------------------------------------------------------------ loading

    private fun load() {
        showOnly(R.id.editorLoading)
        MenuApi.call("getRestaurantMenu", mapOf("restaurantId" to restaurantId))
            .addOnSuccessListener { response ->
                if (isFinishing || isDestroyed) return@addOnSuccessListener
                val menu = RestaurantMenu.from(response)
                val dish = itemId?.let { id -> menu?.dishes?.firstOrNull { it.itemId == id } }
                when {
                    menu == null -> showLoadError("Unexpected server response. Please try again.")
                    itemId != null && dish == null -> {
                        Toast.makeText(this, "This dish no longer exists.", Toast.LENGTH_LONG).show()
                        finish()
                    }
                    else -> {
                        findViewById<MaterialAutoCompleteTextView>(R.id.dishCategoryInput)
                            .suggest(menu.categories)
                        fill(dish)
                        showOnly(R.id.editorScroll)
                        loaded = true
                        original = snapshot()
                    }
                }
            }
            .addOnFailureListener { failure ->
                if (isFinishing || isDestroyed) return@addOnFailureListener
                if (MenuApi.isAccessError(failure)) {
                    Toast.makeText(this, MenuApi.message(failure), Toast.LENGTH_LONG).show()
                    finish()
                } else {
                    showLoadError(MenuApi.message(failure))
                }
            }
    }

    private fun showLoadError(message: String) {
        findViewById<TextView>(R.id.editorLoadErrorText).text = message
        showOnly(R.id.editorLoadError)
    }

    private fun showOnly(id: Int) {
        for (view in listOf(R.id.editorLoading, R.id.editorLoadError, R.id.editorScroll)) {
            findViewById<View>(view).visibility = if (view == id) View.VISIBLE else View.GONE
        }
    }

    private fun fill(dish: Dish?) {
        val editing = dish != null
        // Stock moves only through recorded adjustments, so it is not editable here.
        findViewById<View>(R.id.dishQuantityInputLayout).visibility =
            if (editing) View.GONE else View.VISIBLE
        findViewById<TextView>(R.id.dishQuantityNote).apply {
            visibility = if (editing) View.VISIBLE else View.GONE
            text = dish?.let { "${it.stockText}\nUse Stock on the menu screen to change the quantity." }
        }
        if (dish == null) {
            set(R.id.dishThresholdInput, "5")
            findViewById<MaterialSwitch>(R.id.dishEnabled).isChecked = true
            showImage()
            return
        }
        set(R.id.dishNameInput, dish.name)
        set(R.id.dishDescriptionInput, dish.description)
        findViewById<MaterialAutoCompleteTextView>(R.id.dishCategoryInput).setText(dish.category, false)
        findViewById<RadioGroup>(R.id.dishFoodType).check(
            when (dish.foodType) {
                FoodType.VEG -> R.id.dishFoodVeg
                FoodType.NON_VEG -> R.id.dishFoodNonVeg
                FoodType.EGG -> R.id.dishFoodEgg
            }
        )
        set(R.id.dishPriceInput, MenuRules.plain(dish.listPrice))
        set(R.id.dishDiscountInput, dish.discountedPrice?.let(MenuRules::plain).orEmpty())
        set(R.id.dishThresholdInput, dish.lowStockThreshold.toString())
        findViewById<MaterialSwitch>(R.id.dishEnabled).isChecked = dish.manuallyEnabled
        mealBoxes().forEach { (meal, box) -> box.isChecked = meal.key in dish.mealWindows }
        dish.variants.forEach { addOption(variants, it, MAX_VARIANTS, "variants") }
        dish.addOns.forEach { addOption(addOns, it, MAX_ADD_ONS, "add-ons") }
        set(R.id.dishSkuInput, dish.sku)
        set(R.id.dishPrepInput, dish.prepMinutes?.toString().orEmpty())
        set(R.id.dishOrderInput, dish.displayOrder.toString())
        imagePath = dish.imagePath
        imageUrl = dish.imageUrl
        showImage()
    }

    private fun mealBoxes(): Map<MealWindow, CheckBox> = mapOf(
        MealWindow.BREAKFAST to findViewById(R.id.dishMealBreakfast),
        MealWindow.LUNCH to findViewById(R.id.dishMealLunch),
        MealWindow.DINNER to findViewById(R.id.dishMealDinner),
        MealWindow.MIDNIGHT to findViewById(R.id.dishMealMidnight)
    )

    private fun set(id: Int, value: String) = findViewById<EditText>(id).setText(value)
    private fun read(id: Int): String = findViewById<EditText>(id).text.toString().trim()

    // -------------------------------------------------------------------- image

    private fun prepareImage(uri: Uri) {
        if (preparingImage || saving) return
        preparingImage = true
        save.isEnabled = false
        imageStatus.text = "Preparing image..."
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    Result.success(ImageCompressor.toJpeg(contentResolver, uri))
                } catch (failure: Exception) {
                    Result.failure(failure)
                } catch (failure: OutOfMemoryError) {
                    Result.failure(ImageCompressor.ImageException("This image is too large."))
                }
            }
            preparingImage = false
            save.isEnabled = true
            result.onSuccess {
                pendingImage = it
                showImage()
            }.onFailure {
                showImage()
                imageStatus.text = (it as? ImageCompressor.ImageException)?.message
                    ?: "This image could not be read. Choose another one."
            }
        }
    }

    private fun showImage() {
        val bytes = pendingImage
        val source: Any? = bytes ?: imageUrl.ifBlank { null }
        if (source == null) {
            Glide.with(this).clear(image)
            image.scaleType = ImageView.ScaleType.CENTER
            image.setImageResource(R.drawable.ic_menu_dish)
        } else {
            image.scaleType = ImageView.ScaleType.CENTER_CROP
            Glide.with(this).load(source).error(R.drawable.menu_dish_placeholder)
                .centerCrop().into(image)
        }
        imageStatus.text = if (bytes != null) {
            "New image ready (${bytes.size / 1000} KB). It is uploaded when you save."
        } else {
            "JPG, PNG or WebP, up to 15 MB. It is resized before upload."
        }
        findViewById<View>(R.id.editorRemoveImage).visibility =
            if (source == null) View.GONE else View.VISIBLE
    }

    // ------------------------------------------------------- variants & add-ons

    private fun addOption(container: LinearLayout, option: DishOption?, max: Int, what: String) {
        if (container.childCount >= max) {
            Toast.makeText(this, "You can add at most $max $what.", Toast.LENGTH_SHORT).show()
            return
        }
        val row = layoutInflater.inflate(R.layout.item_dish_option, container, false)
        // Rows share view IDs; saved state would copy the last row's text into all of them.
        row.findViewById<EditText>(R.id.optionName).apply {
            isSaveEnabled = false
            setText(option?.name.orEmpty())
        }
        row.findViewById<EditText>(R.id.optionPrice).apply {
            isSaveEnabled = false
            setText(option?.price?.let(MenuRules::plain).orEmpty())
        }
        row.findViewById<View>(R.id.optionRemove).apply {
            contentDescription = "Remove from $what"
            setOnClickListener { container.removeView(row) }
        }
        container.addView(row)
        if (option == null) row.findViewById<EditText>(R.id.optionName).requestFocus()
    }

    private fun optionRows(container: LinearLayout): List<View> =
        (0 until container.childCount).map(container::getChildAt)

    private fun readOptions(container: LinearLayout, freeAllowed: Boolean, check: Checker): List<Map<String, Any>> {
        val seen = mutableSetOf<String>()
        return optionRows(container).mapNotNull { row ->
            val name = row.findViewById<EditText>(R.id.optionName).text.toString().trim()
            val price = MenuRules.price(
                row.findViewById<EditText>(R.id.optionPrice).text.toString(), freeAllowed
            )
            check.field(
                row.findViewById(R.id.optionNameLayout),
                if (name.isEmpty()) "Enter a name"
                else if (!seen.add(name.lowercase())) "Already added" else null
            )
            check.field(row.findViewById(R.id.optionPriceLayout), if (price == null) "Invalid" else null)
            if (price == null) null else mapOf("name" to name, "price" to price)
        }
    }

    // ------------------------------------------------------------------- saving

    /** Collects field errors and remembers the first one, to scroll to. */
    private class Checker {
        var first: View? = null
        fun field(layout: TextInputLayout, message: String?) {
            layout.error = message
            if (message != null && first == null) first = layout
        }
    }

    private fun layout(id: Int): TextInputLayout = findViewById(id)

    private fun readForm(): Map<String, Any?>? {
        val check = Checker()
        val name = read(R.id.dishNameInput)
        check.field(layout(R.id.dishNameInputLayout), if (name.length < 2) "Enter at least 2 characters" else null)
        val category = read(R.id.dishCategoryInput)
        check.field(layout(R.id.dishCategoryInputLayout), if (category.length < 2) "Choose or enter a category" else null)
        val foodType = when (findViewById<RadioGroup>(R.id.dishFoodType).checkedRadioButtonId) {
            R.id.dishFoodVeg -> FoodType.VEG
            R.id.dishFoodNonVeg -> FoodType.NON_VEG
            R.id.dishFoodEgg -> FoodType.EGG
            else -> null
        }
        findViewById<TextView>(R.id.dishFoodTypeLabel).apply {
            text = if (foodType == null) "Food type * – choose one" else "Food type *"
            setTextColor(
                ContextCompat.getColor(
                    context, if (foodType == null) R.color.menu_status_out_of_stock else R.color.menu_text
                )
            )
        }
        if (foodType == null && check.first == null) check.first = findViewById(R.id.dishFoodType)
        val price = MenuRules.price(read(R.id.dishPriceInput))
        check.field(layout(R.id.dishPriceInputLayout), if (price == null) "Enter a price up to 100000 with at most 2 decimals" else null)
        val discountText = read(R.id.dishDiscountInput)
        val discount = MenuRules.price(discountText)
        check.field(
            layout(R.id.dishDiscountInputLayout),
            when {
                discountText.isEmpty() -> null
                discount == null -> "Enter a valid price"
                price != null && discount >= price -> "Must be lower than the price"
                else -> null
            }
        )
        fun number(input: Int, box: Int, max: Int): Int? {
            val text = read(input)
            val value = MenuRules.whole(text, max)
            check.field(layout(box), if (text.isNotEmpty() && value == null) "Enter a whole number up to $max" else null)
            return value
        }
        val quantity = if (itemId != null) null else
            number(R.id.dishQuantityInput, R.id.dishQuantityInputLayout, 100_000)
        val threshold = number(R.id.dishThresholdInput, R.id.dishThresholdInputLayout, 100_000)
        val prep = number(R.id.dishPrepInput, R.id.dishPrepInputLayout, 600)
        val order = number(R.id.dishOrderInput, R.id.dishOrderInputLayout, 10_000)
        val variantValues = readOptions(variants, false, check)
        val addOnValues = readOptions(addOns, true, check)

        val problem = check.first
        if (problem != null) {
            showError("Please check the marked fields.")
            findViewById<ScrollView>(R.id.editorScroll).let { scroll ->
                val bounds = android.graphics.Rect()
                problem.getDrawingRect(bounds)
                scroll.offsetDescendantRectToMyCoords(problem, bounds)
                scroll.smoothScrollTo(0, maxOf(0, bounds.top - dp(24)))
            }
            problem.requestFocus()
            return null
        }
        return mapOf(
            "name" to name, "description" to read(R.id.dishDescriptionInput), "category" to category,
            "sku" to read(R.id.dishSkuInput), "foodType" to foodType?.key, "listPrice" to price,
            "discountedPrice" to discount, "prepMinutes" to prep, "availableQuantity" to quantity,
            "lowStockThreshold" to (threshold ?: 0), "displayOrder" to (order ?: 0),
            "manuallyEnabled" to findViewById<MaterialSwitch>(R.id.dishEnabled).isChecked,
            "variants" to variantValues, "addOns" to addOnValues,
            "mealWindows" to mealBoxes().filterValues { it.isChecked }.keys.map { it.key }
        )
    }

    private fun submit() {
        if (saving || preparingImage) return
        error.visibility = View.GONE
        val form = readForm() ?: return
        setSaving(true)
        val bytes = pendingImage
        if (bytes == null) {
            saveDish(form)
            return
        }
        save.text = "Uploading image..."
        MenuApi.call(
            "uploadMenuItemImage",
            mapOf("restaurantId" to restaurantId, "base64" to Base64.encodeToString(bytes, Base64.NO_WRAP))
        ).addOnSuccessListener { response ->
            if (isFinishing || isDestroyed) return@addOnSuccessListener
            // Kept for a retry, so a failed save does not upload the image again.
            imagePath = response.str("imagePath")
            imageUrl = response.str("imageUrl")
            pendingImage = null
            saveDish(form)
        }.addOnFailureListener(::saveFailed)
    }

    private fun saveDish(form: Map<String, Any?>) {
        save.text = "Saving..."
        val creating = itemId == null
        val request = mutableMapOf<String, Any?>(
            "restaurantId" to restaurantId,
            "requestId" to if (creating) createRequestId else MenuApi.newRequestId(),
            "dish" to form + ("imagePath" to imagePath)
        )
        itemId?.let { request["itemId"] = it }
        MenuApi.call("saveMenuItem", request)
            .addOnSuccessListener { response ->
                if (isFinishing || isDestroyed) return@addOnSuccessListener
                if (creating && response["alreadySaved"] == true) {
                    // An earlier attempt did reach the server. The form may have changed
                    // since, so apply it as an edit instead of dropping the changes.
                    itemId = response.str("itemId")
                    saveDish(form - "availableQuantity")
                    return@addOnSuccessListener
                }
                Toast.makeText(
                    this, if (intent.hasExtra("itemId")) "Dish updated." else "Dish added.",
                    Toast.LENGTH_SHORT
                ).show()
                finish()
            }
            .addOnFailureListener(::saveFailed)
    }

    private fun saveFailed(failure: Exception) {
        if (isFinishing || isDestroyed) return
        setSaving(false)
        showImage()
        showError(MenuApi.message(failure))
    }

    private fun setSaving(value: Boolean) {
        saving = value
        save.isEnabled = !value
        save.text = if (value) "Saving..." else "Save Dish"
        findViewById<View>(R.id.editorPickImage).isEnabled = !value
        findViewById<View>(R.id.editorRemoveImage).isEnabled = !value
    }

    private fun showError(message: String) {
        error.text = message
        error.visibility = View.VISIBLE
    }

    // ------------------------------------------------------------------ leaving

    /** Everything the partner can change, as text, to notice unsaved edits. */
    private fun snapshot(): String {
        val inputs = listOf(
            R.id.dishNameInput, R.id.dishDescriptionInput, R.id.dishCategoryInput, R.id.dishPriceInput,
            R.id.dishDiscountInput, R.id.dishQuantityInput, R.id.dishThresholdInput, R.id.dishSkuInput,
            R.id.dishPrepInput, R.id.dishOrderInput
        ).map(::read)
        val options = (optionRows(variants) + listOf(null) + optionRows(addOns)).map { row ->
            row?.let {
                it.findViewById<EditText>(R.id.optionName).text.toString() + "=" +
                    it.findViewById<EditText>(R.id.optionPrice).text.toString()
            }
        }
        return listOf(
            inputs, options, findViewById<RadioGroup>(R.id.dishFoodType).checkedRadioButtonId,
            findViewById<MaterialSwitch>(R.id.dishEnabled).isChecked,
            mealBoxes().map { it.value.isChecked }, imagePath, pendingImage?.contentHashCode()
        ).toString()
    }

    private fun leave() {
        if (saving) return
        if (!loaded || snapshot() == original) {
            finish()
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("Discard changes?")
            .setMessage("Your changes to this dish have not been saved.")
            .setNegativeButton("Keep Editing", null)
            .setPositiveButton("Discard") { _, _ -> finish() }
            .show()
    }

    private companion object {
        const val MAX_VARIANTS = 10
        const val MAX_ADD_ONS = 20
    }
}
