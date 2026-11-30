
package com.revon.revondeliverypartner

import android.net.Uri
import android.os.Bundle
import android.util.Patterns
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.functions.FirebaseFunctionsException
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.ImageDecoder
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageMetadata
import java.io.ByteArrayOutputStream

class RiderRegistrationActivity : AppCompatActivity() {

    private lateinit var etFullName: EditText
    private lateinit var etMobileNumber: EditText
    private lateinit var tvEmail: TextView
    private lateinit var btnContinue: Button
    private lateinit var documentsContainer: LinearLayout

    private val documentKinds = listOf(
        "license_front" to "Driving Licence — Front",
        "license_back" to "Driving Licence — Back",
        "aadhaar_front" to "Aadhaar — Front",
        "aadhaar_back" to "Aadhaar — Back",
        "selfie" to "Rider Selfie"
    )

    private val selectedDocuments = mutableMapOf<String, Uri>()
    private var currentDocumentKind = ""

    private val photoPicker = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->

        if (uri != null && currentDocumentKind.isNotEmpty()) {
            selectedDocuments[currentDocumentKind] = uri
            renderDocumentSelectors()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_rider_registration)

        val user = FirebaseAuth.getInstance().currentUser

        if (user == null) {
            Toast.makeText(
                this,
                "Please sign in first",
                Toast.LENGTH_LONG
            ).show()
            finish()
            return
        }

        etFullName = findViewById(R.id.etFullName)
        etMobileNumber = findViewById(R.id.etMobileNumber)
        tvEmail = findViewById(R.id.tvEmail)
        btnContinue = findViewById(R.id.btnContinue)
        documentsContainer = findViewById(R.id.kycDocumentsContainer)

        etFullName.setText(user.displayName ?: "")
        tvEmail.text = user.email ?: "Email unavailable"

        renderDocumentSelectors()

        btnContinue.setOnClickListener {
            validateRegistration()
        }
    }

    private fun renderDocumentSelectors() {

        documentsContainer.removeAllViews()

        val heading = TextView(this).apply {
            text = "KYC DOCUMENTS"
            textSize = 19f
            setTextColor(android.graphics.Color.BLACK)
            setTypeface(null, android.graphics.Typeface.BOLD)
            setPadding(0, 8, 0, 18)
        }

        documentsContainer.addView(heading)

        documentKinds.forEach { (kind, title) ->

            val label = TextView(this).apply {
                text = title
                textSize = 15f
                setTextColor(android.graphics.Color.DKGRAY)
                setPadding(0, 20, 0, 8)
            }

            documentsContainer.addView(label)

            val button = Button(this).apply {
                text = if (selectedDocuments.containsKey(kind)) {
                    "Change Photo"
                } else {
                    "Select Photo"
                }
                isAllCaps = false
                setOnClickListener {
                    currentDocumentKind = kind
                    photoPicker.launch("image/*")
                }
            }

            documentsContainer.addView(button)

            selectedDocuments[kind]?.let { uri ->

                val preview = ImageView(this).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        dp(180)
                    )
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    setImageURI(uri)
                    contentDescription = "$title preview"
                }

                documentsContainer.addView(preview)
            }
        }
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }

    private fun validateRegistration() {

        val fullName = etFullName.text.toString().trim()
        val mobile = etMobileNumber.text.toString().trim()

        val email = FirebaseAuth.getInstance()
            .currentUser?.email.orEmpty()

        when {
            fullName.length < 3 -> {
                etFullName.error = "Enter your full name"
                etFullName.requestFocus()
            }

            !mobile.matches(Regex("^[6-9][0-9]{9}$")) -> {
                etMobileNumber.error = "Enter a valid mobile number"
                etMobileNumber.requestFocus()
            }

            !Patterns.EMAIL_ADDRESS.matcher(email).matches() -> {
                showMessage("Valid Google email required")
            }

            selectedDocuments.size != documentKinds.size -> {
                showMessage("Please select all five KYC documents")
            }

            else -> {
                registerRider(fullName, mobile)
            }
        }
    }

    private fun showMessage(message: String) {
        Toast.makeText(
            this,
            message,
            Toast.LENGTH_LONG
        ).show()
    }


    private fun registerRider(name: String, phone: String) {

        btnContinue.isEnabled = false
        btnContinue.text = "Registering..."

        val functions = FirebaseFunctions.getInstance("asia-south1")

        val data = hashMapOf(
            "name" to name,
            "phone" to phone
        )

        functions
            .getHttpsCallable("registerDeliveryPartnerKyc")
            .call(data)
            .addOnSuccessListener { result ->

                btnContinue.isEnabled = true
                btnContinue.text = "Continue"

                val response = result.data as? Map<*, *>

                val success = response?.get("success") as? Boolean ?: false
                val status = response?.get("status") as? String ?: ""
                val referenceId =
                    response?.get("riderReferenceId") as? String ?: ""

                if (!success) {
                    showMessage("Registration was not completed")
                    return@addOnSuccessListener
                }

                when (status) {
                    "uploading" -> {
                        showMessage("Registration successful. Uploading KYC...")
                        uploadKycDocuments()
                    }

                    "pending" -> {
                        showMessage("Your KYC is already pending approval.")
                    }

                    "approved" -> {
                        showMessage("Your rider account is already approved.")
                    }

                    else -> {
                        showMessage("Registration status: $status")
                    }
                }
            }
            .addOnFailureListener { exception ->

                btnContinue.isEnabled = true
                btnContinue.text = "Continue"

                val message = if (
                    exception is FirebaseFunctionsException
                ) {
                    "${exception.code}: ${exception.message}"
                } else {
                    exception.message ?: "Unknown error"
                }

                showMessage("Registration failed: $message")
            }
    }


    private val kycKinds = listOf(
        "license_front",
        "license_back",
        "aadhaar_front",
        "aadhaar_back",
        "selfie"
    )

    private fun uploadKycDocuments() {

        val user = FirebaseAuth.getInstance().currentUser

        if (user == null) {
            showMessage("Please sign in again")
            return
        }

        btnContinue.isEnabled = false
        btnContinue.text = "Preparing documents..."

        val firestore = com.google.firebase.firestore.FirebaseFirestore
            .getInstance()

        firestore.collection("deliveryPartners")
            .document(user.uid)
            .get()
            .addOnSuccessListener { document ->

                if (!document.exists() ||
                    document.getString("kycStatus") != "uploading"
                ) {
                    uploadFailed(
                        "Registration is not ready for document upload"
                    )
                    return@addOnSuccessListener
                }

                val revision = document.getLong("kycRevision") ?: 1L

                if (revision < 1) {
                    uploadFailed("Invalid KYC revision")
                    return@addOnSuccessListener
                }

                val basePath = if (revision == 1L) {
                    "deliveryPartnerKyc/${user.uid}"
                } else {
                    "deliveryPartnerKyc/${user.uid}/revision_$revision"
                }

                uploadNextDocument(basePath, 0)
            }
            .addOnFailureListener {
                uploadFailed("Unable to check registration: ${it.message}")
            }
    }

    private fun uploadNextDocument(
        basePath: String,
        index: Int
    ) {
        if (index >= kycKinds.size) {
            submitKyc()
            return
        }

        val kind = kycKinds[index]
        val uri = selectedDocuments[kind]

        if (uri == null) {
            uploadFailed("Missing $kind")
            return
        }

        btnContinue.text = "Uploading ${index + 1} of 5..."

        val bytes = try {
            compressImage(uri)
        } catch (e: Exception) {
            uploadFailed("Cannot process $kind: ${e.message}")
            return
        }

        val metadata = StorageMetadata.Builder()
            .setContentType("image/jpeg")
            .build()

        val storageRef = FirebaseStorage.getInstance()
            .reference
            .child("$basePath/$kind.jpg")

        storageRef.putBytes(bytes, metadata)
            .addOnSuccessListener {
                uploadNextDocument(basePath, index + 1)
            }
            .addOnFailureListener {
                uploadFailed("Upload failed for $kind: ${it.message}")
            }
    }

    private fun compressImage(uri: Uri): ByteArray {

        val bitmap = if (Build.VERSION.SDK_INT >= 28) {
            val source = ImageDecoder.createSource(contentResolver, uri)
            ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.setTargetSampleSize(2)
            }
        } else {
            contentResolver.openInputStream(uri).use { stream ->
                BitmapFactory.decodeStream(stream)
            } ?: throw Exception("Cannot decode image")
        }

        val orientation = contentResolver.openInputStream(uri).use { stream ->
            if (stream == null) ExifInterface.ORIENTATION_NORMAL
            else ExifInterface(stream).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        }

        val matrix = Matrix()

        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL ->
                matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL ->
                matrix.postScale(1f, -1f)
        }

        val rotated = Bitmap.createBitmap(
            bitmap, 0, 0, bitmap.width, bitmap.height,
            matrix, true
        )

        var workingBitmap = rotated

        while (true) {

            for (quality in listOf(85, 75, 65, 55, 45, 35, 25)) {

                val output = ByteArrayOutputStream()

                workingBitmap.compress(
                    Bitmap.CompressFormat.JPEG,
                    quality,
                    output
                )

                val bytes = output.toByteArray()

                if (bytes.size in 2000..400000) {
                    return bytes
                }
            }

            val nextWidth = (workingBitmap.width * 0.8).toInt()
            val nextHeight = (workingBitmap.height * 0.8).toInt()

            if (nextWidth < 300 || nextHeight < 300) {
                throw Exception(
                    "Image cannot be compressed within required limits"
                )
            }

            workingBitmap = Bitmap.createScaledBitmap(
                workingBitmap,
                nextWidth,
                nextHeight,
                true
            )
        }
    }

    private fun submitKyc() {

        btnContinue.text = "Submitting KYC..."

        FirebaseFunctions.getInstance("asia-south1")
            .getHttpsCallable("submitDeliveryPartnerKyc")
            .call()
            .addOnSuccessListener { result ->

                val response = result.data as? Map<*, *>
                val success = response?.get("success") == true
                val status = response?.get("status") as? String

                if (success && status == "pending") {
                    btnContinue.text = "KYC Submitted"
                    showMessage(
                        "KYC submitted successfully! Pending Super Admin approval."
                    )
                    finish()
                } else {
                    uploadFailed("Unexpected KYC submission response")
                }
            }
            .addOnFailureListener {
                uploadFailed("KYC submission failed: ${it.message}")
            }
    }

    private fun uploadFailed(message: String) {
        btnContinue.isEnabled = true
        btnContinue.text = "Retry KYC Upload"
        showMessage(message)
    }


}
