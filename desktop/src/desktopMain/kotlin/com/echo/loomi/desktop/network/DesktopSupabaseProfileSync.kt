package com.echo.loomi.desktop.network

import com.google.gson.JsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

object DesktopSupabaseProfileSync {
    private const val SUPABASE_URL = "https://caxrggxymptrpujvtszr.supabase.co"
    private val client = OkHttpClient()
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    fun upsert(
        firebaseUid: String,
        name: String,
        email: String,
        photoUrl: String,
        firebaseIdToken: String
    ) {
        val publishableKey = System.getenv("LOOMI_SUPABASE_PUBLISHABLE_KEY")
            ?.takeIf { it.isNotBlank() }
            ?: DesktopSupabaseProfileSync::class.java
                .getResourceAsStream("/supabase-publishable-key.txt")
                ?.bufferedReader()
                ?.use { it.readText().trim().takeIf { key -> key.isNotBlank() } }
            ?: throw IllegalStateException("Set LOOMI_SUPABASE_PUBLISHABLE_KEY to enable Supabase profile sync")

        val payload = JsonObject().apply {
            addProperty("firebase_uid", firebaseUid)
            addProperty("name", name)
            addProperty("email", email)
            addProperty("photo", photoUrl)
        }
        val request = Request.Builder()
            .url("$SUPABASE_URL/rest/v1/user_profiles?on_conflict=firebase_uid")
            .header("apikey", publishableKey)
            .header("Authorization", "Bearer $firebaseIdToken")
            .header("Prefer", "resolution=merge-duplicates,return=minimal")
            .post(payload.toString().toRequestBody(jsonMediaType))
            .build()

        client.newCall(request).execute().use { response ->
            check(response.isSuccessful) {
                "Supabase profile sync failed with HTTP ${response.code}"
            }
        }
    }
}
