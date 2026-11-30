package com.revon.revoncustomer

import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.LinearLayout
import android.widget.Space
import android.widget.TextView
import com.google.android.material.textfield.TextInputLayout
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.revon.revoncustomer.ui.RevonActivity
import com.revon.revoncustomer.ui.RevonSheet
import com.revon.revoncustomer.ui.StateView
import com.revon.revoncustomer.ui.applyInsets
import com.revon.revoncustomer.ui.comfortableWidth
import com.revon.revoncustomer.ui.fillSkeleton
import com.revon.revoncustomer.ui.friendly
import com.revon.revoncustomer.ui.heading
import com.revon.revoncustomer.ui.sheetRow
import com.revon.revoncustomer.ui.snack

/** Account details: name and mobile can change, email belongs to Google. */
class ProfileActivity : RevonActivity() {

    private val auth = FirebaseAuth.getInstance()
    private val db = FirebaseFirestore.getInstance()
    private lateinit var content: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_simple)
        findViewById<View>(R.id.simpleContent).comfortableWidth()
        applyInsets(findViewById(R.id.screenHeader), findViewById(R.id.simpleContent))
        findViewById<TextView>(R.id.screenTitle).apply { text = "Account details"; heading(this) }
        findViewById<View>(R.id.screenBack).setOnClickListener { finish() }
        content = findViewById(R.id.simpleContent)
        content.fillSkeleton(3, 64)
    }

    override fun onResume() {
        super.onResume()
        loadProfile()
    }

    private fun loadProfile() {
        val user = auth.currentUser ?: run {
            openLogin()
            return
        }
        db.collection("customers").document(user.uid).get()
            .addOnSuccessListener { doc ->
                if (isFinishing || isDestroyed) return@addOnSuccessListener
                content.removeAllViews()
                if (!doc.exists()) {
                    content.addView(StateView(this).apply {
                        set(R.drawable.art_offline, "Profile not found", "Sign out and sign in again to set it up.")
                    })
                    return@addOnSuccessListener
                }
                val name = doc.getString("name").orEmpty()
                content.addView(sheetRow(this, R.drawable.ic_user, "Name", name.ifBlank { "Not provided" }) { editName(name) })
                content.addView(sheetRow(this, R.drawable.ic_phone, "Mobile number", doc.getString("phone").orEmpty().ifBlank { "Not added" }) {
                    startActivity(Intent(this, MobileNumberActivity::class.java).putExtra("editing", true))
                })
                content.addView(sheetRow(this, R.drawable.ic_google_g, "Google email",
                    doc.getString("email").orEmpty().ifBlank { user.email.orEmpty() } + "\nManaged by your Google account", Space(this)) {}.apply {
                    isClickable = false
                    isFocusable = false
                })
            }
            .addOnFailureListener { error ->
                if (isFinishing || isDestroyed) return@addOnFailureListener
                content.removeAllViews()
                content.addView(StateView(this).apply {
                    set(R.drawable.art_offline, "Profile could not load", error.friendly(), "Try again") { loadProfile() }
                })
            }
    }

    private fun editName(current: String) {
        val user = auth.currentUser ?: return
        val field = layoutInflater.inflate(R.layout.view_field, null) as TextInputLayout
        field.hint = "Name"
        field.editText!!.apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            setText(current)
            selectAll()
        }
        val sheet = RevonSheet(this, "Your name").add(field, 12)
        sheet.button("Save") { button ->
            val name = field.editText!!.text.toString().trim()
            field.error = if (name.length !in 2..80) "Enter 2–80 characters" else null
            if (field.error == null) {
                button.isEnabled = false
                db.collection("customers").document(user.uid).update("name", name)
                    .addOnSuccessListener {
                        sheet.dialog.dismiss()
                        if (!isFinishing && !isDestroyed) {
                            content.snack("Name updated")
                            loadProfile()
                        }
                    }
                    .addOnFailureListener {
                        button.isEnabled = true
                        field.error = it.friendly()
                    }
            }
            false
        }.show()
    }

    private fun openLogin() {
        startActivity(Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        })
        finish()
    }
}
