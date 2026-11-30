package com.revon.revondeliverypartner

import android.app.*
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

class RevonRiderMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        super.onNewToken(token)
        if (com.google.firebase.auth.FirebaseAuth.getInstance().currentUser != null)
            RiderApi.call("registerDeliveryFcmToken", mapOf("token" to token))
    }
    override fun onMessageReceived(message: RemoteMessage) {
        val data = message.data
        if (data["screen"] != "rider_delivery_assigned" && data["screen"] != "rider_delivery") return
        val id = data["orderId"].orEmpty()
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("revon_orders", "REVON delivery assignments", NotificationManager.IMPORTANCE_HIGH))
        val intent = Intent(this, RiderOrderDetailActivity::class.java).putExtra("orderId", id)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pending = PendingIntent.getActivity(this, id.hashCode(), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification = NotificationCompat.Builder(this, "revon_orders")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(data["title"] ?: "New REVON delivery")
            .setContentText(data["body"] ?: "Open to view your delivery")
            .setPriority(NotificationCompat.PRIORITY_HIGH).setAutoCancel(true).setContentIntent(pending).build()
        manager.notify(id.hashCode(), notification)
    }
}
