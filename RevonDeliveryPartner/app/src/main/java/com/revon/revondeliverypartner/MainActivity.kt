
package com.revon.revondeliverypartner

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source

class MainActivity : AppCompatActivity() {

    private lateinit var auth: FirebaseAuth
    private lateinit var firestore: FirebaseFirestore

    private lateinit var btnGoogleSignIn: Button
    private lateinit var tvStatus: TextView

    private var checkingAccount = false

    private val googleSignInLauncher =
        registerForActivityResult(
            ActivityResultContracts.StartActivityForResult()
        ) { result ->

            val task = GoogleSignIn.getSignedInAccountFromIntent(
                result.data
            )

            try {
                val account = task.getResult(
                    com.google.android.gms.common.api.ApiException::class.java
                )

                val idToken = account.idToken

                if (idToken.isNullOrEmpty()) {
                    showError("Google ID token not received")
                    return@registerForActivityResult
                }

                authenticateWithFirebase(idToken)

            } catch (e: Exception) {
                showError("Google Sign-In failed: ${e.message}")
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContentView(R.layout.activity_main)

        auth = FirebaseAuth.getInstance()
        firestore = FirebaseFirestore.getInstance()

        btnGoogleSignIn = findViewById(R.id.btnGoogleSignIn)
        tvStatus = findViewById(R.id.tvStatus)

        btnGoogleSignIn.setOnClickListener {
            startGoogleSignIn()
        }

        // Automatically check an existing Firebase session.
        auth.currentUser?.let { user ->
            checkRiderAccount(user.uid)
        }
    }

    private fun startGoogleSignIn() {

        val webClientId = getString(
            R.string.default_web_client_id
        )

        val options = GoogleSignInOptions.Builder(
            GoogleSignInOptions.DEFAULT_SIGN_IN
        )
            .requestIdToken(webClientId)
            .requestEmail()
            .build()

        val client = GoogleSignIn.getClient(this, options)

        tvStatus.text = "Opening Google Sign-In..."

        googleSignInLauncher.launch(client.signInIntent)
    }

    private fun authenticateWithFirebase(idToken: String) {

        tvStatus.text = "Authenticating with Firebase..."

        val credential = GoogleAuthProvider.getCredential(
            idToken,
            null
        )

        auth.signInWithCredential(credential)
            .addOnSuccessListener {

                val user = auth.currentUser

                if (user == null) {
                    showError("Firebase user not found")
                    return@addOnSuccessListener
                }

                checkRiderAccount(user.uid)
            }
            .addOnFailureListener { exception ->
                showError(
                    "Firebase authentication failed: ${exception.message}"
                )
            }
    }

    private fun checkRiderAccount(uid: String) {

        if (checkingAccount) return

        checkingAccount = true
        btnGoogleSignIn.isEnabled = false
        tvStatus.text = "Checking rider account..."

        firestore.collection("deliveryPartners")
            .document(uid)
            .get(Source.SERVER)
            .addOnSuccessListener { document ->

                checkingAccount = false
                btnGoogleSignIn.isEnabled = true

                // Ignore results if the signed-in user has changed.
                if (auth.currentUser?.uid != uid) {
                    return@addOnSuccessListener
                }

                if (!document.exists()) {
                    openRegistration()
                    return@addOnSuccessListener
                }

                val kycStatus = document
                    .getString("kycStatus")
                    ?.lowercase()
                    ?: "unknown"

                val accountStatus = document
                    .getString("accountStatus")
                    ?.lowercase()
                    ?: "active"

                val isApproved = document
                    .getBoolean("isApproved")
                    ?: false

                when {

                    accountStatus == "blocked" -> {
                        showStatus(
                            "Your rider account is blocked. Contact support."
                        )
                    }

                    accountStatus == "suspended" -> {
                        showStatus(
                            "Your rider account is suspended. Contact support."
                        )
                    }

                    kycStatus == "uploading" -> {
                        openRegistration()
                    }

                    kycStatus == "pending" -> {
                        showStatus(
                            "KYC submitted successfully. Waiting for Super Admin approval."
                        )
                    }

                    kycStatus == "denied" -> {
                        showStatus(
                            "Your KYC was denied. Contact support for resubmission."
                        )
                    }

                    kycStatus == "approved" && isApproved -> {
                        startActivity(
                            Intent(this, RiderDashboardActivity::class.java)
                        )
                        finish()
                    }

                    else -> {
                        showStatus(
                            "Rider account status: $kycStatus. Approval: $isApproved"
                        )
                    }
                }
            }
            .addOnFailureListener { exception ->

                checkingAccount = false
                btnGoogleSignIn.isEnabled = true

                showError(
                    "Unable to check rider account: ${exception.message}"
                )
            }
    }

    private fun openRegistration() {

        tvStatus.text = "Opening rider registration..."

        startActivity(
            Intent(
                this,
                RiderRegistrationActivity::class.java
            )
        )
        finish()
    }

    private fun showStatus(message: String) {

        tvStatus.text = message

        Toast.makeText(
            this,
            message,
            Toast.LENGTH_LONG
        ).show()
    }

    private fun showError(message: String) {
        showStatus(message)
    }
}
