
package com.revon.revonrestaurantpartner

import android.os.Bundle
import android.util.Log
import android.widget.Button
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.lifecycle.lifecycleScope
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var signInButton: Button

    private val auth = FirebaseAuth.getInstance()
    private val db = FirebaseFirestore.getInstance()

    private var restaurantId = ""
    private var isRestaurantVerified = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge()
        setContentView(R.layout.activity_main)

        val root = findViewById<android.view.View>(
            android.R.id.content
        )

        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val systemBars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars()
            )

            view.setPadding(
                systemBars.left,
                systemBars.top,
                systemBars.right,
                systemBars.bottom
            )

            insets
        }

        signInButton = findViewById(R.id.getStartedButton)


        signInButton.setOnClickListener {

            val user = auth.currentUser

            when {
                user == null -> {
                    isRestaurantVerified = false
                    signInWithGoogle()
                }

                isRestaurantVerified -> {
                    // Verify ownership again before opening.
                    openDashboardAfterVerification()
                }


                else -> {
                    if (signInButton.text.toString() == "Restaurant Not Registered") {
                        val intent = android.content.Intent(
                            this,
                            RestaurantRegistrationActivity::class.java
                        )
                        startActivity(intent)
                    } else {
                        verifyRestaurantOwnership()
                    }
                }

            }
        }


    }

    override fun onResume() {
        super.onResume()

        if (auth.currentUser != null) {
            verifyRestaurantOwnership()
        }
    }

    private fun signInWithGoogle() {

        signInButton.isEnabled = false

        val credentialManager = CredentialManager.create(this)

        val googleOption = GetSignInWithGoogleOption.Builder(
            getString(R.string.default_web_client_id)
        ).build()

        val request = GetCredentialRequest.Builder()
            .addCredentialOption(googleOption)
            .build()

        lifecycleScope.launch {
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

                    firebaseSignIn(googleCredential.idToken)

                } else {
                    showMessage("Unsupported credential type")
                    signInButton.isEnabled = true
                }

            } catch (error: Exception) {
                Log.e(
                    "REVON_PARTNER",
                    "Google Sign-In failed",
                    error
                )

                showMessage(
                    "Google Sign-In failed: ${error.localizedMessage}"
                )

                signInButton.isEnabled = true
            }
        }
    }

    private fun firebaseSignIn(idToken: String) {

        val credential = GoogleAuthProvider.getCredential(
            idToken,
            null
        )

        auth.signInWithCredential(credential)
            .addOnSuccessListener {
                verifyRestaurantOwnership()
            }
            .addOnFailureListener { error ->
                showMessage(
                    "Authentication failed: ${error.localizedMessage}"
                )
                signInButton.isEnabled = true
            }
    }

    private fun verifyRestaurantOwnership() {
        isRestaurantVerified = false

        val user = auth.currentUser

        if (user == null) {
            signInButton.text = "Sign in with Google"
            signInButton.isEnabled = true
            return
        }

        signInButton.isEnabled = false
        signInButton.text = "Verifying Restaurant..."

        db.collection("restaurants")
            .whereEqualTo("ownerUid", user.uid)
            .get(Source.SERVER)
            .addOnSuccessListener { snapshot ->
                if (isFinishing || isDestroyed || auth.currentUser?.uid != user.uid) return@addOnSuccessListener
                val owned = snapshot.documents
                val approved = owned.filter { it.getBoolean("isApproved") == true }
                when {
                    owned.isEmpty() -> {
                        restaurantId = ""
                        signInButton.text = "Restaurant Not Registered"
                        showMessage("No restaurant is linked to this Google account.")
                    }
                    approved.isEmpty() -> {
                        restaurantId = ""
                        signInButton.text = "Awaiting Approval"
                        showMessage("Your restaurant is waiting for approval.")
                    }
                    approved.size > 1 -> {
                        restaurantId = ""
                        signInButton.text = "Multiple Restaurants"
                        showMessage("Multiple approved restaurants belong to this account. Contact admin to select one.")
                    }
                    else -> {
                        restaurantId = approved.single().id
                        isRestaurantVerified = true
                        signInButton.text = "Open Dashboard"
                        showMessage("Verified owner of ${approved.single().getString("name") ?: "Restaurant"}")
                        logRestaurantFcmToken()
                        RevonMessagingService.requestNotificationPermission(this)
                    }
                }
                signInButton.isEnabled = true
            }
            .addOnFailureListener { error ->
                if (isFinishing || isDestroyed) return@addOnFailureListener
                restaurantId = ""
                signInButton.text = "Retry Verification"
                signInButton.isEnabled = true
                Log.e("REVON_PARTNER", "Ownership lookup failed", error)
                showMessage("Verification failed: ${error.localizedMessage}")
            }
    }


    private fun openDashboardAfterVerification() {

        val user = auth.currentUser

        if (user == null) {
            isRestaurantVerified = false
            signInButton.text = "Sign in with Google"
            signInButton.isEnabled = true
            return
        }

        if (restaurantId.isBlank()) {
            verifyRestaurantOwnership()
            return
        }
        signInButton.isEnabled = false
        signInButton.text = "Opening Dashboard..."

        db.collection("restaurants")
            .document(restaurantId)
            .get(Source.SERVER)
            .addOnSuccessListener { document ->

                if (isFinishing || isDestroyed) {
                    return@addOnSuccessListener
                }

                val currentUser = auth.currentUser

                val authorized =
                    document.exists() &&
                            currentUser != null &&
                            currentUser.uid == user.uid &&
                            document.getString("ownerUid") == user.uid &&
                            document.getBoolean("isApproved") == true

                if (authorized) {

                    val intent = android.content.Intent(
                        this,
                        RestaurantDashboardActivity::class.java
                    )

                    intent.putExtra("restaurantId", restaurantId)
                    startActivity(intent)

                    signInButton.text = "Open Dashboard"

                } else {

                    isRestaurantVerified = false
                    signInButton.text = "Access Not Approved"

                    showMessage(
                        "Restaurant ownership could not be verified."
                    )
                }

                signInButton.isEnabled = true
            }
            .addOnFailureListener { error ->

                if (isFinishing || isDestroyed) {
                    return@addOnFailureListener
                }

                isRestaurantVerified = false
                signInButton.text = "Retry Verification"
                signInButton.isEnabled = true

                showMessage(
                    "Unable to verify restaurant: ${error.localizedMessage}"
                )
            }
    }


    private fun logRestaurantFcmToken() {
        val verifiedUid = auth.currentUser?.uid ?: return
        FirebaseMessaging.getInstance().token
            .addOnSuccessListener { token ->
                Log.d("REVON_FCM", "FCM registration token retrieved (${token.length} chars)")

                // Do not register a token if the user changed during retrieval.
                if (!isRestaurantVerified || restaurantId.isBlank() || auth.currentUser?.uid != verifiedUid) {
                    Log.w("REVON_FCM", "Registration skipped: restaurant session changed")
                    return@addOnSuccessListener
                }

                FirebaseFunctions.getInstance("asia-south1")
                    .getHttpsCallable("registerRestaurantFcmToken")
                    .call(mapOf("restaurantId" to restaurantId, "token" to token))
                    .addOnSuccessListener { result ->
                        val response = result.data as? Map<*, *>
                        if (response?.get("success") == true &&
                            response["registered"] == true) {
                            Log.d("REVON_FCM", "Restaurant FCM token registered successfully")
                        } else {
                            Log.w("REVON_FCM", "Token registration returned an unexpected response")
                        }
                    }
                    .addOnFailureListener { error ->
                        Log.e("REVON_FCM", "Restaurant FCM token registration failed", error)
                    }
            }
            .addOnFailureListener { error ->
                Log.e("REVON_FCM", "Unable to retrieve FCM token", error)
            }
    }

    private fun showMessage(message: String) {
        Toast.makeText(
            this,
            message,
            Toast.LENGTH_LONG
        ).show()
    }
}
