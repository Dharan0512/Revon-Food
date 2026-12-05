package com.revon.revonrestaurantpartner

import android.content.Context
import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.functions.FirebaseFunctions

/**
 * The restaurant the signed-in owner was last verified for, kept on this device so a
 * refreshed notification token can be registered without opening the app. The server
 * still checks ownership on every registration.
 */
object PartnerSession {
    private const val PREFS = "revon_partner_session"
    private const val TAG = "REVON_FCM"

    fun save(context: Context, uid: String, restaurantId: String) {
        prefs(context).edit().putString("uid", uid).putString("restaurantId", restaurantId).apply()
    }

    fun clear(context: Context) = prefs(context).edit().clear().apply()

    /** Only for the same signed-in user; another account on this phone gets nothing. */
    fun restaurantFor(context: Context, currentUid: String?): String? {
        val p = prefs(context)
        return match(p.getString("uid", null), p.getString("restaurantId", null), currentUid)
    }

    internal fun match(savedUid: String?, savedRestaurant: String?, currentUid: String?): String? =
        savedRestaurant?.takeIf {
            !currentUid.isNullOrBlank() && savedUid == currentUid && Regex("^[A-Za-z0-9_-]{1,100}$").matches(it)
        }

    /** Called by RevonMessagingService when Firebase issues a new token. */
    fun onTokenRefreshed(context: Context, token: String) {
        val restaurantId = restaurantFor(context, FirebaseAuth.getInstance().currentUser?.uid)
        if (restaurantId == null) {
            Log.w(TAG, "New token not registered yet: it will be at the next sign-in check")
            return
        }
        registerToken(restaurantId, token)
    }

    fun registerToken(restaurantId: String, token: String, onDone: (Boolean) -> Unit = {}) {
        FirebaseFunctions.getInstance("asia-south1")
            .getHttpsCallable("registerRestaurantFcmToken")
            .call(mapOf("restaurantId" to restaurantId, "token" to token))
            .addOnSuccessListener { result ->
                val response = result.data as? Map<*, *>
                val ok = response?.get("success") == true && response["registered"] == true
                if (ok) Log.d(TAG, "Restaurant FCM token registered") else Log.w(TAG, "Unexpected registration response")
                onDone(ok)
            }
            .addOnFailureListener { error ->
                Log.e(TAG, "Restaurant FCM token registration failed", error)
                onDone(false)
            }
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
