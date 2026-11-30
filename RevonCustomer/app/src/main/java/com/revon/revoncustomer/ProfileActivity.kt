package com.revon.revoncustomer

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore

class ProfileActivity : AppCompatActivity() {

    private val auth = FirebaseAuth.getInstance()
    private val db = FirebaseFirestore.getInstance()
    private lateinit var nameText: TextView
    private lateinit var emailText: TextView
    private lateinit var phoneText: TextView
    private lateinit var progress: ProgressBar

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "REVON — My Profile"

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(22), dp(22), dp(22))
            setBackgroundColor(Color.WHITE)
        }
        val scroll = ScrollView(this).apply { addView(root) }
        setContentView(scroll)

        root.addView(TextView(this).apply {
            text = "My Profile"
            textSize = 26f
            setTextColor(Color.BLACK)
            setPadding(0, 0, 0, dp(20))
        })

        progress = ProgressBar(this).apply { visibility = View.GONE }
        root.addView(progress, LinearLayout.LayoutParams(dp(44), dp(44)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
        })

        root.addView(heading("Name"))
        nameText = valueText()
        root.addView(nameText)
        root.addView(actionButton("Edit Name") { editName() })

        root.addView(heading("Google Email"))
        emailText = valueText()
        root.addView(emailText)
        root.addView(TextView(this).apply {
            text = "Email is managed by your Google account."
            textSize = 12f
            setTextColor(Color.DKGRAY)
        })

        root.addView(heading("Mobile Number"))
        phoneText = valueText()
        root.addView(phoneText)
        root.addView(TextView(this).apply {
            text = "Format validated only — number ownership is not verified."
            textSize = 12f
            setTextColor(Color.DKGRAY)
        })
        root.addView(actionButton("Change Mobile Number") {
            startActivity(Intent(this, MobileNumberActivity::class.java))
        })

        root.addView(actionButton("Back to Home") { finish() })
        root.addView(actionButton("Sign Out") { confirmSignOut() })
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
        progress.visibility = View.VISIBLE
        db.collection("customers").document(user.uid).get()
            .addOnSuccessListener { doc ->
                if (isFinishing || isDestroyed) return@addOnSuccessListener
                progress.visibility = View.GONE
                if (!doc.exists()) {
                    toast("Customer profile not found")
                    return@addOnSuccessListener
                }
                nameText.text = doc.getString("name").orEmpty().ifBlank { "Not provided" }
                emailText.text = doc.getString("email").orEmpty().ifBlank { user.email.orEmpty() }
                phoneText.text = doc.getString("phone").orEmpty().ifBlank { "Not added" }
            }
            .addOnFailureListener { error ->
                if (isFinishing || isDestroyed) return@addOnFailureListener
                progress.visibility = View.GONE
                toast("Unable to load profile: ${error.localizedMessage}")
            }
    }

    private fun editName() {
        val user = auth.currentUser ?: return
        val input = EditText(this).apply {
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            setText(nameText.text.toString().takeUnless { it == "Not provided" }.orEmpty())
            selectAll()
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Edit Name")
            .setView(input)
            .setPositiveButton("Save", null)
            .setNegativeButton("Cancel", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val name = input.text.toString().trim()
                if (name.length !in 2..80) {
                    input.error = "Name must contain 2–80 characters"
                    return@setOnClickListener
                }
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = false
                db.collection("customers").document(user.uid)
                    .update("name", name)
                    .addOnSuccessListener {
                        nameText.text = name
                        toast("Name updated")
                        dialog.dismiss()
                    }
                    .addOnFailureListener { error ->
                        dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = true
                        toast("Could not update name: ${error.localizedMessage}")
                    }
            }
        }
        dialog.show()
    }

    private fun confirmSignOut() {
        AlertDialog.Builder(this)
            .setTitle("Sign out of REVON?")
            .setMessage("Your existing orders will remain saved in your account.")
            .setPositiveButton("Sign Out") { _, _ ->
                auth.signOut()
                openLogin()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun openLogin() {
        startActivity(Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        })
        finish()
    }

    private fun heading(label: String) = TextView(this).apply {
        text = label
        textSize = 14f
        setTextColor(Color.DKGRAY)
        setPadding(0, dp(14), 0, dp(5))
    }

    private fun valueText() = TextView(this).apply {
        text = "Loading..."
        textSize = 18f
        setTextColor(Color.BLACK)
        setPadding(0, 0, 0, dp(5))
    }

    private fun actionButton(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        setOnClickListener { action() }
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
