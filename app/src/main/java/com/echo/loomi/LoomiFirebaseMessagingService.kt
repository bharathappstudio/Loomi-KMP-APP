package com.echo.loomi

import android.content.Context
import android.util.Log
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.FirebaseDatabase

class LoomiFirebaseMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        val uid = FirebaseAuth.getInstance().currentUser?.uid
        if (uid != null) {
            val dbRef = FirebaseDatabase.getInstance("https://echo-loomi-app-default-rtdb.firebaseio.com/").reference
            dbRef.child("users").child(uid).child("name").get().addOnSuccessListener { snapshot ->
                if (snapshot.exists()) {
                    dbRef.child("users").child(uid).child("fcmToken").setValue(token)
                }
            }
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)

        val powerManager = getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
        val wakeLock = powerManager.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "Loomi:FCMWakeLock")
        wakeLock.acquire(5000)

        try {
            val data = message.data
            if (data.isNotEmpty()) {
                val type = data["type"] ?: "message"
                
                if (type == "call") {
                    if (!isAppInForeground) {
                        val callerId = data["callerId"] ?: ""
                        NotificationHelper.showCallNotification(applicationContext, callerId, "Incoming call", "")
                    }
                } else if (type == "screenshot") {
                    if (!isAppInForeground) {
                        val senderName = data["senderName"] ?: "Someone"
                        NotificationHelper.showMessageNotification(applicationContext, data["senderId"] ?: "system", senderName, "", "📷 $senderName took a screenshot!", data["chatId"] ?: "")
                    }
                } else if (type == "sos") {
                    val senderName = data["senderName"] ?: "Someone"
                    val email = data["email"] ?: "No Email"
                    val battery = data["battery"] ?: "N/A"
                    val deviceModel = data["deviceModel"] ?: "Unknown"
                    val lat = data["latitude"]?.toDoubleOrNull() ?: 0.0
                    val lon = data["longitude"]?.toDoubleOrNull() ?: 0.0
                    val timestamp = data["timestamp"]?.toLongOrNull() ?: System.currentTimeMillis()
                    NotificationHelper.showSOSNotification(applicationContext, senderName, email, battery, deviceModel, lat, lon, timestamp)
                } else {
                    if (!isAppInForeground) {
                        val senderName = "New Message"
                        val senderId = data["senderId"] ?: ""
                        val senderImage = data["senderImage"] ?: ""
                        val chatId = data["chatId"] ?: ""
                        if (senderId.isNotEmpty()) {
                            NotificationHelper.showMessageNotification(applicationContext, senderId, senderName, senderImage, "You have a new message", chatId)
                        }
                    }
                }
            } else {
                if (!isAppInForeground) {
                    message.notification?.let { notification ->
                        NotificationHelper.showMessageNotification(applicationContext, "system", "Loomi", "", "New notification", "system_chat")
                    }
                }
            }
        } catch (e: Exception) {
            Log.e("FCM", "Error processing FCM message: ${e.message}")
        } finally {
            if (wakeLock.isHeld) wakeLock.acquire(1) // dummy to avoid double release if needed
            if (wakeLock.isHeld) wakeLock.release()
        }
    }
}
