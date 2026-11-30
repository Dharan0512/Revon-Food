
package com.revon.revoncustomer

import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.content.Intent
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.i18n.phonenumbers.PhoneNumberUtil

class MainActivity : AppCompatActivity() {

    private lateinit var auth: FirebaseAuth
    private lateinit var credentialManager: CredentialManager
    private lateinit var googleButton: Button
    private lateinit var progressBar: ProgressBar

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_main)

        ViewCompat.setOnApplyWindowInsetsListener(
            findViewById(R.id.main)
        ) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars()
            )
            view.setPadding(
                bars.left, bars.top, bars.right, bars.bottom
            )
            insets
        }

        auth = FirebaseAuth.getInstance()
        credentialManager = CredentialManager.create(this)

        googleButton = findViewById(R.id.googleSignInButton)
        progressBar = findViewById(R.id.loginProgress)

        googleButton.setOnClickListener {
            if (auth.currentUser != null) {
                showSignedInUser()
            } else {
                signInWithGoogle()
            }
        }

        if (auth.currentUser != null) {
            showSignedInUser()
        }
    }

    private fun signInWithGoogle() {
        setLoading(true)

        val googleIdOption = GetSignInWithGoogleOption.Builder(
            getString(R.string.default_web_client_id)
        ).build()

        val request = GetCredentialRequest.Builder()
            .addCredentialOption(googleIdOption)
            .build()

        CoroutineScope(Dispatchers.Main).launch {
            try {
                val result = credentialManager.getCredential(
                    context = this@MainActivity,
                    request = request
                )

                val credential = result.credential

                if (
                    credential is CustomCredential &&
                    credential.type ==
                    GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
                ) {
                    val googleCredential =
                        GoogleIdTokenCredential.createFrom(
                            credential.data
                        )

                    firebaseAuthWithGoogle(
                        googleCredential.idToken
                    )
                } else {
                    setLoading(false)
                    showMessage("Unsupported credential")
                }

            } catch (e: GetCredentialCancellationException) {
                setLoading(false)
            } catch (e: Exception) {
                setLoading(false)
                Log.e("RevonLogin", "Google Sign-In failed", e)
                showMessage(
                    "Google Sign-In failed: ${e.localizedMessage}"
                )
            }
        }
    }

    private fun firebaseAuthWithGoogle(idToken: String) {
        val credential =
            GoogleAuthProvider.getCredential(idToken, null)

        auth.signInWithCredential(credential)
            .addOnCompleteListener(this) { task ->
                setLoading(false)

                if (task.isSuccessful) {
                    showSignedInUser()
                } else {
                    Log.e(
                        "RevonLogin",
                        "Firebase authentication failed",
                        task.exception
                    )
                    showMessage(
                        "Authentication failed: " +
                                (task.exception?.localizedMessage
                                    ?: "Unknown error")
                    )
                }
            }
    }


    private fun showSignedInUser() {
        val user = auth.currentUser ?: return

        setLoading(true)
        googleButton.text = "Setting up your account"

        val db = FirebaseFirestore.getInstance()
        val customerRef = db.collection("customers").document(user.uid)

        customerRef.get()
            .addOnSuccessListener { document ->

                if (document.exists()) {
                    setLoading(false)
                    googleButton.text = "Account ready"
                    googleButton.isEnabled = false

                    showMessage(
                        "Welcome back, ${document.getString("name") ?: "Customer"}!"
                    )

                    RevonMessagingService.registerCurrentToken()
                    RevonMessagingService.requestNotificationPermission(this)
                    openHomeOrMobileNumber(document.getString("phone"))

                } else {
                    val customerData = hashMapOf(
                        "uid" to user.uid,
                        "name" to (user.displayName ?: ""),
                        "email" to (user.email ?: ""),
                        "phone" to "",
                        "phoneVerified" to false,
                        "photoUrl" to (user.photoUrl?.toString() ?: ""),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "status" to "active"
                    )

                    customerRef.set(customerData)
                        .addOnSuccessListener {
                            setLoading(false)
                            googleButton.text = "Account created"
                            googleButton.isEnabled = false

                            showMessage(
                                "Welcome to Revon, ${user.displayName ?: "Customer"}!"
                            )

                            RevonMessagingService.registerCurrentToken()
                            RevonMessagingService.requestNotificationPermission(this)
                            openMobileNumber()
                        }
                        .addOnFailureListener { error ->
                            setLoading(false)
                            googleButton.text = "Retry account setup"
                            googleButton.isEnabled = true

                            Log.e("RevonProfile", "Profile creation failed", error)
                            showMessage("Profile creation failed: ${error.localizedMessage}")
                        }
                }
            }
            .addOnFailureListener { error ->
                setLoading(false)
                googleButton.text = "Retry account setup"
                googleButton.isEnabled = true

                Log.e("RevonProfile", "Profile lookup failed", error)
                showMessage("Profile lookup failed: ${error.localizedMessage}")
            }
    }


    private fun setLoading(loading: Boolean) {
        progressBar.visibility =
            if (loading) View.VISIBLE else View.GONE

        googleButton.isEnabled = !loading
    }

    private fun showMessage(message: String) {
        Toast.makeText(
            this,
            message,
            Toast.LENGTH_LONG
        ).show()
    }

    private fun openHomeOrMobileNumber(savedPhone: String?) {
        val isValidMobile = try {
            if (savedPhone.isNullOrBlank()) {
                false
            } else {
                val phoneUtil = PhoneNumberUtil.getInstance()
                val parsed = phoneUtil.parse(savedPhone, null)
                val type = phoneUtil.getNumberType(parsed)
                phoneUtil.isValidNumber(parsed) &&
                        (type == PhoneNumberUtil.PhoneNumberType.MOBILE ||
                                type == PhoneNumberUtil.PhoneNumberType.FIXED_LINE_OR_MOBILE)
            }
        } catch (error: Exception) {
            false
        }

        if (isValidMobile) openHome() else openMobileNumber()
    }

    private fun openMobileNumber() {
        startActivity(Intent(this, MobileNumberActivity::class.java))
        finish()
    }

    private fun openHome() {
        val intent = Intent(this, HomeActivity::class.java)
        startActivity(intent)
        finish()
    }
}
