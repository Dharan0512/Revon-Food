package com.revon.revoncustomer

import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.MaterialAutoCompleteTextView
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.i18n.phonenumbers.NumberParseException
import com.google.i18n.phonenumbers.PhoneNumberUtil
import com.revon.revoncustomer.ui.RevonActivity
import com.revon.revoncustomer.ui.applyInsets
import com.revon.revoncustomer.ui.comfortableWidth
import com.revon.revoncustomer.ui.friendly
import com.revon.revoncustomer.ui.heading
import com.revon.revoncustomer.ui.snack

class MobileNumberActivity : RevonActivity() {

    private val phoneUtil = PhoneNumberUtil.getInstance()
    private lateinit var country: MaterialAutoCompleteTextView
    private lateinit var countryLayout: TextInputLayout
    private lateinit var phoneInput: TextInputEditText
    private lateinit var phoneLayout: TextInputLayout
    private lateinit var saveButton: MaterialButton

    // First entry is India; the list includes all supported calling-code regions.
    private val regions: List<Pair<String, String>> by lazy {
        java.util.Locale.getISOCountries().mapNotNull { code ->
            val dialCode = phoneUtil.getCountryCodeForRegion(code)
            if (dialCode <= 0) null
            else code to "${java.util.Locale("", code).getDisplayCountry(java.util.Locale.ENGLISH)} (+$dialCode)"
        }.sortedWith(compareBy<Pair<String, String>> { if (it.first == "IN") 0 else 1 }.thenBy { it.second })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_mobile_number)
        findViewById<View>(R.id.mobileRoot).comfortableWidth()
        applyInsets(findViewById(R.id.mobileRoot), findViewById(R.id.mobileBottom))
        heading(findViewById(R.id.mobileTitle))
        country = findViewById(R.id.mobileCountry)
        countryLayout = findViewById(R.id.mobileCountryLayout)
        phoneInput = findViewById(R.id.mobilePhone)
        phoneLayout = findViewById(R.id.mobilePhoneLayout)
        saveButton = findViewById(R.id.mobileSave)
        country.inputType = InputType.TYPE_NULL
        country.setAdapter(ArrayAdapter(this, android.R.layout.simple_list_item_1, regions.map { it.second }))
        if (savedInstanceState == null) country.setText(regions.first().second, false)
        saveButton.setOnClickListener { savePhoneNumber() }
    }

    private fun savePhoneNumber() {
        val user = FirebaseAuth.getInstance().currentUser
        if (user == null) {
            Toast.makeText(this, "Please sign in again", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        val region = regions.firstOrNull { it.second == country.text.toString() }?.first
        countryLayout.error = if (region == null) "Choose a country" else null
        if (region == null) return
        val entered = phoneInput.text.toString().trim()
        phoneLayout.error = null
        if (entered.isBlank()) {
            phoneLayout.error = "Enter your mobile number"
            return
        }
        val parsed = try {
            phoneUtil.parse(entered, region)
        } catch (_: NumberParseException) {
            phoneLayout.error = "This is not a valid phone number"
            return
        }
        // Require the selected country and a valid MOBILE or FIXED_LINE_OR_MOBILE number.
        val numberType = phoneUtil.getNumberType(parsed)
        if (!phoneUtil.isValidNumberForRegion(parsed, region) ||
            (numberType != PhoneNumberUtil.PhoneNumberType.MOBILE &&
                numberType != PhoneNumberUtil.PhoneNumberType.FIXED_LINE_OR_MOBILE)) {
            phoneLayout.error = "Enter a valid mobile number for this country"
            return
        }
        val normalized = phoneUtil.format(parsed, PhoneNumberUtil.PhoneNumberFormat.E164)
        saveButton.isEnabled = false
        saveButton.text = "Saving…"
        FirebaseFirestore.getInstance().collection("customers").document(user.uid)
            .update("phone", normalized)
            .addOnSuccessListener {
                if (isFinishing || isDestroyed) return@addOnSuccessListener
                Toast.makeText(this, "Mobile number saved", Toast.LENGTH_SHORT).show()
                // From account details, go back there; after sign-up, continue to Home.
                if (!intent.getBooleanExtra("editing", false)) startActivity(Intent(this, HomeActivity::class.java))
                finish()
            }
            .addOnFailureListener { error ->
                if (isFinishing || isDestroyed) return@addOnFailureListener
                saveButton.isEnabled = true
                saveButton.text = "Save and continue"
                saveButton.snack(error.friendly())
            }
    }
}
