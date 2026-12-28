package com.echo.loomi

import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object SupabaseProfileSync {
    private const val TAG = "SupabaseProfileSync"

    // Lives outside any Activity, so closing a screen does not cancel the upload
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Uploads the logged-in user's own row. Safe to call many times. */
    fun syncCurrentUser(storage: DriveStorageUsage? = null) {
        val user = FirebaseAuth.getInstance().currentUser ?: return

        // Read the app profile first, so a custom name or photo is not replaced by the Google one
        FirebaseDatabase.getInstance("https://echo-loomi-app-default-rtdb.firebaseio.com/")
            .reference.child("users").child(user.uid).get()
            .addOnSuccessListener { profile ->
                if (!profile.hasChild("name")) return@addOnSuccessListener
                fun field(key: String) = profile.child(key).getValue(String::class.java)

                user.getIdToken(false)
                    .addOnSuccessListener { result ->
                        val idToken = result.token ?: return@addOnSuccessListener
                        // If FCM fails, the rest of the profile is still uploaded
                        FirebaseMessaging.getInstance().token.addOnCompleteListener { task ->
                            val fcm = if (task.isSuccessful) task.result else field("fcmToken")
                            scope.launch {
                                try {
                                    upsert(
                                        firebaseUid = user.uid,
                                        name = field("name").orEmpty(),
                                        email = field("email") ?: user.email.orEmpty(),
                                        photoUrl = field("imageName") ?: user.photoUrl?.toString().orEmpty(),
                                        firebaseIdToken = idToken,
                                        fcmId = fcm,
                                        storage = storage
                                    )
                                } catch (e: Exception) {
                                    Log.e(TAG, "Profile sync failed", e)
                                }
                            }
                        }
                    }
                    .addOnFailureListener { Log.e(TAG, "Could not get Firebase token", it) }
            }
            .addOnFailureListener { Log.e(TAG, "Could not load profile", it) }
    }

    suspend fun upsert(
        firebaseUid: String,
        name: String,
        email: String,
        photoUrl: String,
        firebaseIdToken: String,
        fcmId: String? = null,
        storage: DriveStorageUsage? = null
    ) = withContext(Dispatchers.IO) {
        val publishableKey = BuildConfig.SUPABASE_PUBLISHABLE_KEY
        require(publishableKey.isNotBlank()) {
            "Set LOOMI_SUPABASE_PUBLISHABLE_KEY when building the Android app"
        }

        val connection = URL("${BuildConfig.SUPABASE_URL}/rest/v1/user_profiles?on_conflict=firebase_uid")
            .openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 15_000
            connection.readTimeout = 15_000
            connection.doOutput = true
            connection.setRequestProperty("apikey", publishableKey)
            connection.setRequestProperty("Authorization", "Bearer $firebaseIdToken")
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("Prefer", "resolution=merge-duplicates,return=minimal")

            val payload = JSONObject()
                .put("firebase_uid", firebaseUid)
                .put("name", name)
                .put("email", email)
                .put("photo", photoUrl)
            fcmId?.takeIf { it.isNotBlank() }?.let { payload.put("fcm_id", it) }
            // Sent only when known, so old values are not overwritten with empty ones
            storage?.let {
                payload.put("storage_used_bytes", it.usedBytes)
                payload.put("storage_total_bytes", it.totalBytes)
                payload.put("app_used_bytes", it.appUsedBytes)
            }
            connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }

            val responseCode = connection.responseCode
            if (responseCode !in 200..299) {
                connection.errorStream?.close()
                error("Supabase profile sync failed with HTTP $responseCode")
            }
            Log.d(TAG, "User profile synced")
        } finally {
            connection.disconnect()
        }
    }
}
