package com.revon.revonrestaurantpartner

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

class RevonMessagingService : FirebaseMessagingService() {
    companion object {
        private const val TAG = "REVON_NOTIFY"
        private const val CHANNEL = "revon_orders"
        fun requestNotificationPermission(activity: android.app.Activity) {
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(activity, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED) {
                activity.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 610)
            }
        }
        fun registerCurrentToken() {
            if (FirebaseAuth.getInstance().currentUser == null) return
            FirebaseMessaging.getInstance().token.addOnSuccessListener { token ->
                registerToken(token)
            }.addOnFailureListener { Log.e(TAG, "Token retrieval failed", it) }
        }
        private fun registerToken(token: String) {
            if (FirebaseAuth.getInstance().currentUser == null) return
            FirebaseFunctions.getInstance("asia-south1")
                .getHttpsCallable("registerRestaurantFcmToken")
                .call(mapOf("restaurantId" to "restaurant_001", "token" to token))
                .addOnSuccessListener { Log.d(TAG, "Device registered for notifications") }
                .addOnFailureListener { Log.e(TAG, "Registration failed", it) }
        }
    }

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        registerToken(token)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val title = message.notification?.title ?: "REVON update"
        val body = message.notification?.body ?: "Open the app for details"
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel(
                CHANNEL, "REVON order notifications", NotificationManager.IMPORTANCE_HIGH))
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED) return
        // Launch the app's authenticated entry point. It verifies access before navigation.
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("notificationOrderId", message.data["orderId"])
            putExtra("notificationScreen", message.data["screen"])
        }
        val pending = PendingIntent.getActivity(this, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        manager.notify((System.currentTimeMillis() % Int.MAX_VALUE).toInt(), notification)
    }
}
