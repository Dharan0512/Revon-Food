package com.revon.revondeliverypartner

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.messaging.FirebaseMessaging

class RiderDashboardActivity : AppCompatActivity() {
    private val auth = FirebaseAuth.getInstance()
    private val db = FirebaseFirestore.getInstance()
    private var listener: ListenerRegistration? = null
    private var online = false
    private var busy = false
    private var ready = false
    private lateinit var toggle: Button
    private lateinit var status: TextView
    private lateinit var availability: TextView
    private lateinit var summary: TextView
    private val permission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        if (grants[Manifest.permission.ACCESS_FINE_LOCATION] != true) toast("Precise location is needed to go online")
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_rider_dashboard)
        toggle = findViewById(R.id.btnGoOnline)
        status = findViewById(R.id.tvOnlineStatus)
        availability = findViewById(R.id.tvAvailability)
        summary = findViewById(R.id.tvOrderSummary)
        toggle.isEnabled = false
        toggle.setOnClickListener { if (!busy && ready) changeStatus(!online) }
        findViewById<Button>(R.id.btnMyDeliveries).setOnClickListener { openOrders(false) }
        findViewById<Button>(R.id.btnHistory).setOnClickListener { openOrders(true) }
        findViewById<Button>(R.id.btnRefresh).setOnClickListener { refreshSummary() }
        findViewById<Button>(R.id.btnLogout).setOnClickListener {
            if (online) { toast("Go offline before signing out"); return@setOnClickListener }
            FirebaseAuth.getInstance().signOut()
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            finish()
        }
        requestPermissionsIfNeeded()
    }
    override fun onStart() {
        super.onStart()
        val uid = auth.currentUser?.uid ?: run { returnToLogin(); return }
        listener = db.collection("deliveryPartners").document(uid).addSnapshotListener { doc, err ->
            if (err != null) { ready = false; toggle.isEnabled = false; status.text = "Rider sync failed: ${err.localizedMessage}"; return@addSnapshotListener }
            if (doc == null || !doc.exists()) { ready = false; toggle.isEnabled = false; status.text = "Rider profile not found. Please contact support."; return@addSnapshotListener }
            val kycStatus = doc.getString("kycStatus")?.lowercase() ?: "unknown"
            val accountStatus = doc.getString("accountStatus")?.lowercase() ?: "active"
            val approved = doc.getBoolean("isApproved") == true && kycStatus == "approved" && accountStatus !in listOf("blocked", "suspended")
            if (!approved) {
                ready = false
                toggle.isEnabled = false
                stopTracking()
                status.text = "Account status: $accountStatus / KYC: $kycStatus. Contact support."
                return@addSnapshotListener
            }
            ready = true
            findViewById<TextView>(R.id.tvRiderName).text = doc.getString("name") ?: auth.currentUser?.displayName ?: "Rider"
            findViewById<TextView>(R.id.tvRiderReference).text = doc.getString("riderReferenceId") ?: "No reference"
            findViewById<TextView>(R.id.tvKycStatus).text = "✓ KYC VERIFIED"
            online = doc.getBoolean("isOnline") == true
            status.text = if (online) "● ONLINE" else "● OFFLINE"
            availability.text = if (doc.getBoolean("isAvailable") == true) "Available for assignments" else "Not available for new assignments"
            toggle.text = if (online) "GO OFFLINE" else "GO ONLINE"
            toggle.isEnabled = !busy
            if (online && hasFineLocation()) startTracking() else stopTracking()
        }
        registerToken()
        refreshSummary()
    }
    private fun hasFineLocation() = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    private fun requestPermissionsIfNeeded() {
        val requested = mutableListOf<String>()
        if (!hasFineLocation()) { requested.add(Manifest.permission.ACCESS_FINE_LOCATION); requested.add(Manifest.permission.ACCESS_COARSE_LOCATION) }
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) requested.add(Manifest.permission.POST_NOTIFICATIONS)
        if (requested.isNotEmpty()) permission.launch(requested.toTypedArray())
    }
    private fun changeStatus(wantOnline: Boolean) {
        if (wantOnline && !hasFineLocation()) { requestPermissionsIfNeeded(); toast("Allow precise location first"); return }
        busy = true; toggle.isEnabled = false
        if (wantOnline) {
            val client = LocationServices.getFusedLocationProviderClient(this)
            try {
                client.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null)
                    .addOnSuccessListener { loc ->
                        if (loc == null || !loc.hasAccuracy() || loc.accuracy > 100f || loc.accuracy < 0f) { finishStatus("Accurate GPS fix required. Try outdoors."); return@addOnSuccessListener }
                        RiderApi.call("updateDeliveryGps", mapOf("latitude" to loc.latitude, "longitude" to loc.longitude, "accuracy" to loc.accuracy.toDouble()))
                            .addOnSuccessListener { setOnline(true) }
                            .addOnFailureListener { finishStatus("GPS update failed: ${it.localizedMessage}") }
                    }.addOnFailureListener { finishStatus("GPS unavailable: ${it.localizedMessage}") }
            } catch (_: SecurityException) { finishStatus("Location permission missing") }
        } else setOnline(false)
    }
    private fun setOnline(value: Boolean) {
        RiderApi.call("setDeliveryPartnerOnlineStatus", mapOf("isOnline" to value))
            .addOnSuccessListener {
                val response = RiderApi.map(it.data)
                online = response["isOnline"] == true
                if (online) startTracking() else stopTracking()
                finishStatus(if (online) "You are ONLINE" else "You are OFFLINE")
            }.addOnFailureListener { finishStatus("Status update failed: ${it.localizedMessage}") }
    }
    private fun finishStatus(message: String) { busy = false; toggle.isEnabled = ready; toggle.text = if (online) "GO OFFLINE" else "GO ONLINE"; toast(message) }
    private fun startTracking() {
        if (!hasFineLocation()) return
        try { ContextCompat.startForegroundService(this, Intent(this, RiderLocationService::class.java)) }
        catch (e: Exception) { toast("Tracking could not start: ${e.localizedMessage}") }
    }
    private fun stopTracking() { stopService(Intent(this, RiderLocationService::class.java)) }
    private fun registerToken() {
        FirebaseMessaging.getInstance().token.addOnSuccessListener { token ->
            RiderApi.call("registerDeliveryFcmToken", mapOf("token" to token))
        }
    }
    private fun refreshSummary() {
        RiderApi.call("getMyDeliveryOrders").addOnSuccessListener { result ->
            val orders = RiderApi.rows(RiderApi.map(result.data)["orders"])
            val active = orders.count { RiderApi.str(it, "deliveryStatus") in listOf("assigned", "picked_up", "out_for_delivery") }
            val delivered = orders.count { RiderApi.str(it, "deliveryStatus") == "delivered" }
            summary.text = "Active deliveries: $active   •   Recent completed: $delivered"
        }.addOnFailureListener { summary.text = "Orders unavailable: ${it.localizedMessage}" }
    }
    private fun openOrders(history: Boolean) { startActivity(Intent(this, RiderOrdersActivity::class.java).putExtra("history", history)) }
    private fun returnToLogin() { startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)); finish() }
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
    override fun onStop() { listener?.remove(); listener = null; super.onStop() }
}
