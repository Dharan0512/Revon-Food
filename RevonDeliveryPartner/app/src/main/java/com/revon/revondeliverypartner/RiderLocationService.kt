package com.revon.revondeliverypartner

import android.Manifest
import android.app.*
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.*
import android.content.Intent
import android.location.Location
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.location.*
import com.google.firebase.auth.FirebaseAuth

class RiderLocationService : Service() {
    private val client by lazy { LocationServices.getFusedLocationProviderClient(this) }
    private var callback: LocationCallback? = null
    private var uploadInFlight = false
    private var lastUpload = 0L
    override fun onBind(intent: Intent?) = null
    override fun onCreate() {
        super.onCreate()
        val channel = NotificationChannel("revon_tracking", "REVON active delivery tracking", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        val open = PendingIntent.getActivity(this, 0, Intent(this, RiderDashboardActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification = NotificationCompat.Builder(this, "revon_tracking")
            .setSmallIcon(android.R.drawable.ic_menu_mylocation).setContentTitle("REVON rider online")
            .setContentText("Location is shared for delivery dispatch").setOngoing(true).setContentIntent(open).build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(101, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        else startForeground(101, notification)
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) { stopSelf(); return }
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 15000L).setMinUpdateIntervalMillis(10000L).build()
        callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                val location = result.lastLocation ?: return
                if (FirebaseAuth.getInstance().currentUser == null) { stopSelf(); return }
                upload(location)
            }
        }
        try { client.requestLocationUpdates(request, callback!!, Looper.getMainLooper()).addOnFailureListener { stopSelf() } }
        catch (_: SecurityException) { stopSelf() }
    }
    private fun upload(loc: Location) {
        if (uploadInFlight || !loc.hasAccuracy() || loc.accuracy !in 0f..100f) return
        if (SystemClock.elapsedRealtime() - lastUpload < 10000) return
        uploadInFlight = true
        RiderApi.call("updateDeliveryGps", mapOf("latitude" to loc.latitude, "longitude" to loc.longitude, "accuracy" to loc.accuracy.toDouble()))
            .addOnSuccessListener { lastUpload = SystemClock.elapsedRealtime(); uploadInFlight = false }
            .addOnFailureListener { Log.e("REVON_TRACK", "GPS heartbeat failed", it); uploadInFlight = false }
    }
    override fun onDestroy() { callback?.let { client.removeLocationUpdates(it) }; callback = null; super.onDestroy() }
}
