package com.revon.revoncustomer

import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.ArrayAdapter
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.i18n.phonenumbers.NumberParseException
import com.google.i18n.phonenumbers.PhoneNumberUtil

class MobileNumberActivity : AppCompatActivity() {

    private val phoneUtil = PhoneNumberUtil.getInstance()
    private lateinit var countrySpinner: Spinner
    private lateinit var phoneInput: EditText
    private lateinit var saveButton: Button
    private lateinit var progressBar: ProgressBar
    private lateinit var statusText: TextView

    // First entry is India; the list includes all supported calling-code regions.
    private val regions: List<String> by lazy {
        val countryNames = java.util.Locale.getISOCountries().mapNotNull { code ->
            val dialCode = phoneUtil.getCountryCodeForRegion(code)
            if (dialCode <= 0) null else {
                val name = java.util.Locale("", code).getDisplayCountry(java.util.Locale.ENGLISH)
                Triple(code, name, dialCode)
            }
        }.sortedWith(compareBy<Triple<String, String, Int>> { if (it.first == "IN") 0 else 1 }
            .thenBy { it.second })
        countryNames.map { it.first }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "REVON — Mobile Number"

        val density = resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(30), dp(24), dp(24))
        }
        val scroll = ScrollView(this).apply { addView(root) }
        setContentView(scroll)

        root.addView(TextView(this).apply {
            text = "Add your mobile number"
            textSize = 24f
            setTextColor(android.graphics.Color.BLACK)
        })
        root.addView(TextView(this).apply {
            text = "A contact number is required for food deliveries. No OTP is needed."
            textSize = 14f
            setPadding(0, dp(10), 0, dp(22))
        })
        root.addView(TextView(this).apply {
            text = "Country / calling code"
            textSize = 15f
        })

        countrySpinner = Spinner(this)
        val labels = regions.map { code ->
            val name = java.util.Locale("", code).getDisplayCountry(java.util.Locale.ENGLISH)
            "$name (+${phoneUtil.getCountryCodeForRegion(code)})"
        }
        countrySpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, labels)
        root.addView(countrySpinner)

        root.addView(TextView(this).apply {
            text = "Mobile number (without country code)"
            textSize = 15f
            setPadding(0, dp(20), 0, dp(5))
        })
        phoneInput = EditText(this).apply {
            hint = "Enter your mobile number"
            inputType = InputType.TYPE_CLASS_PHONE
            setSingleLine(true)
        }
        root.addView(phoneInput)

        statusText = TextView(this).apply {
            text = "We check the number format, not ownership."
            textSize = 13f
            setPadding(0, dp(12), 0, dp(18))
        }
        root.addView(statusText)

        progressBar = ProgressBar(this).apply {
            visibility = View.GONE
        }
        root.addView(progressBar, LinearLayout.LayoutParams(dp(48), dp(48)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
        })

        saveButton = Button(this).apply {
            text = "Save & Continue"
            setOnClickListener { savePhoneNumber() }
        }
        root.addView(saveButton)
    }

    private fun savePhoneNumber() {
        val user = FirebaseAuth.getInstance().currentUser
        if (user == null) {
            Toast.makeText(this, "Please sign in again", Toast.LENGTH_LONG).show()
            finish()
            return
        }

        val region = regions[countrySpinner.selectedItemPosition]
        val entered = phoneInput.text.toString().trim()
        if (entered.isBlank()) {
            phoneInput.error = "Enter your mobile number"
            return
        }

        val parsed = try {
            phoneUtil.parse(entered, region)
        } catch (_: NumberParseException) {
            phoneInput.error = "Invalid phone number"
            return
        }

        // Require the selected country and a valid MOBILE or FIXED_LINE_OR_MOBILE number.
        val numberType = phoneUtil.getNumberType(parsed)
        val mobileType = PhoneNumberUtil.PhoneNumberType.MOBILE
        val mixedType = PhoneNumberUtil.PhoneNumberType.FIXED_LINE_OR_MOBILE
        if (!phoneUtil.isValidNumberForRegion(parsed, region) ||
            (numberType != mobileType && numberType != mixedType)
        ) {
            phoneInput.error = "Enter a valid mobile number for the selected country"
            return
        }

        val normalized = phoneUtil.format(parsed, PhoneNumberUtil.PhoneNumberFormat.E164)
        saveButton.isEnabled = false
        progressBar.visibility = View.VISIBLE
        statusText.text = "Saving your number..."

        FirebaseFirestore.getInstance()
            .collection("customers")
            .document(user.uid)
            .update("phone", normalized)
            .addOnSuccessListener {
                if (isFinishing || isDestroyed) return@addOnSuccessListener
                Toast.makeText(this, "Mobile number saved", Toast.LENGTH_SHORT).show()
                startActivity(Intent(this, HomeActivity::class.java))
                finish()
            }
            .addOnFailureListener { error ->
                if (isFinishing || isDestroyed) return@addOnFailureListener
                saveButton.isEnabled = true
                progressBar.visibility = View.GONE
                statusText.text = "Could not save your number. Please try again."
                Toast.makeText(this, error.localizedMessage ?: "Save failed", Toast.LENGTH_LONG).show()
            }
    }
}
