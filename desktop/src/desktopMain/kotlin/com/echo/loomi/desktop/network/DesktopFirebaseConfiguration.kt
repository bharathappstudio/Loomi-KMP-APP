package com.echo.loomi.desktop.network

import com.google.gson.JsonObject
import com.google.gson.JsonParser

object DesktopFirebaseConfiguration {
    private val googleServices: JsonObject by lazy {
        val stream = DesktopFirebaseConfiguration::class.java.getResourceAsStream("/google-services.json")
            ?: throw IllegalStateException("Desktop Firebase configuration is missing from this build")
        stream.bufferedReader().use { JsonParser.parseReader(it).asJsonObject }
    }

    val googleClientId: String
        get() = System.getenv("LOOMI_GOOGLE_CLIENT_ID")?.takeIf { it.isNotBlank() }
            ?: findGoogleClientId()
            ?: throw IllegalStateException("Google OAuth client ID is missing from google-services.json")

    val firebaseApiKey: String
        get() = System.getenv("LOOMI_FIREBASE_API_KEY")?.takeIf { it.isNotBlank() }
            ?: findFirebaseApiKey()
            ?: throw IllegalStateException("Firebase API key is missing from google-services.json")

    private fun findGoogleClientId(): String? {
        val clients = googleServices.getAsJsonArray("client") ?: return null
        for (client in clients) {
            val oauthClients = client.asJsonObject.getAsJsonArray("oauth_client") ?: continue
            for (oauthClient in oauthClients) {
                val config = oauthClient.asJsonObject
                if (config.get("client_type")?.asInt == 3) {
                    return config.get("client_id")?.asString
                }
            }
        }
        return null
    }

    private fun findFirebaseApiKey(): String? {
        val clients = googleServices.getAsJsonArray("client") ?: return null
        for (client in clients) {
            val keys = client.asJsonObject.getAsJsonArray("api_key") ?: continue
            for (key in keys) {
                return key.asJsonObject.get("current_key")?.asString
            }
        }
        return null
    }
}
