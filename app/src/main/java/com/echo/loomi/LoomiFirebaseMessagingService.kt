package com.echo.loomi

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.FirebaseDatabase

class LoomiFirebaseMessagingService : FirebaseMessagingService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        val user = FirebaseAuth.getInstance().currentUser ?: return
        val uid = user.uid
        val dbRef = FirebaseDatabase.getInstance("https://echo-loomi-app-default-rtdb.firebaseio.com/")
            .reference.child("users").child(uid)
        dbRef.get().addOnSuccessListener { profile ->
            if (!profile.hasChild("name")) return@addOnSuccessListener
            dbRef.child("fcmToken").setValue(token)
            user.getIdToken(false).addOnSuccessListener { idTokenResult ->
                val idToken = idTokenResult.token
                if (!idToken.isNullOrBlank()) {
                    serviceScope.launch {
                        try {
                            SupabaseProfileSync.upsert(
                                firebaseUid = uid,
                                name = profile.child("name").getValue(String::class.java).orEmpty(),
                                email = profile.child("email").getValue(String::class.java).orEmpty(),
                                photoUrl = profile.child("imageName").getValue(String::class.java).orEmpty(),
                                firebaseIdToken = idToken,
                                fcmId = token
                            )
                        } catch (e: Exception) {
                            Log.e("SupabaseProfileSync", "Could not sync refreshed FCM ID", e)
                        }
                    }
                }
            }.addOnFailureListener { error ->
                Log.e("SupabaseProfileSync", "Could not get Firebase ID token for FCM sync", error)
            }
        }.addOnFailureListener { error ->
            Log.e("SupabaseProfileSync", "Could not load profile for FCM sync", error)
        }
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun receiverOf(data: Map<String, String>) =
        LoomiAccounts.receiverOf(data["chatId"].orEmpty(), data["senderId"].orEmpty())

    private fun isForCurrent(data: Map<String, String>): Boolean {
        val receiver = receiverOf(data) ?: return true
        return receiver == FirebaseAuth.getInstance().currentUser?.uid
    }

    private fun isForMe(data: Map<String, String>): Boolean {
        val receiver = receiverOf(data) ?: return true
        return isForCurrent(data) || LoomiAccounts.isMine(applicationContext, receiver)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)

        val powerManager = getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
        val wakeLock = powerManager.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "Loomi:FCMWakeLock")
        wakeLock.acquire(10000)

        try {
            val data = message.data
            if (data.isNotEmpty()) {
                val type = data["type"] ?: "message"
                
                if (type == "call") {
                    if (!isAppInForeground) {
                        val callerId = data["callerId"] ?: ""
                        NotificationHelper.showCallNotification(applicationContext, callerId, "Incoming call", "")
                    }
                } else if (type == "screenshot" && isForMe(data)) {
                    if (!isAppInForeground || !isForCurrent(data)) {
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
                } else if (isForMe(data)) {
                    // show it while the app is open too, if it is for your other account
                    if (!isAppInForeground || !isForCurrent(data)) {
                        val senderId = data["senderId"] ?: ""
                        val chatId = data["chatId"] ?: ""
                        val text = data["text"].takeUnless { it.isNullOrEmpty() } ?: "You have a new message"
                        if (senderId.isNotEmpty()) {
                            // name and photo are too big for a push, so read them here
                            val user = try {
                                com.google.android.gms.tasks.Tasks.await(
                                    FirebaseDatabase.getInstance("https://echo-loomi-app-default-rtdb.firebaseio.com/")
                                        .reference.child("users").child(senderId).get(),
                                    8, java.util.concurrent.TimeUnit.SECONDS
                                )
                            } catch (e: Exception) {
                                Log.e("FCM", "Could not load sender: ${e.message}")
                                null
                            }
                            val senderName = user?.child("name")?.getValue(String::class.java) ?: "New Message"
                            val senderImage = user?.child("imageName")?.getValue(String::class.java) ?: ""
                            NotificationHelper.showMessageNotification(applicationContext, senderId, senderName, senderImage, text, chatId)
                        }
                    }
                }
            } else {
                message.notification?.let { notification ->
                    NotificationHelper.showMessageNotification(
                        applicationContext,
                        "system",
                        notification.title ?: "Loomi",
                        "",
                        notification.body ?: "New notification",
                        "system_chat"
                    )
                }
            }
        } catch (e: Exception) {
            Log.e("FCM", "Error processing FCM message: ${e.message}")
        } finally {
            if (wakeLock.isHeld) wakeLock.release()
        }
    }
}
