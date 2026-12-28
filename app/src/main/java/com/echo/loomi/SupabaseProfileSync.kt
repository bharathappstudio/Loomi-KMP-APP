package com.echo.loomi

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object SupabaseProfileSync {
    private const val TAG = "SupabaseProfileSync"

    suspend fun upsert(
        firebaseUid: String,
        name: String,
        email: String,
        photoUrl: String,
        firebaseIdToken: String,
        fcmId: String? = null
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
