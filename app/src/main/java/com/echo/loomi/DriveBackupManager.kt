package com.echo.loomi

import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors

/**
 * Backs chat messages up to the signed-in user's OWN Google Drive, in the
 * hidden "appDataFolder" — a per-app storage area that never shows up in the
 * user's normal Drive UI and that no other app (or person browsing their
 * Drive) can read. One JSON file per chat: "<chatId>.json" holding a JSON
 * array of messages (already end-to-end "encrypted" the same way they're
 * stored locally / in Firebase — this class doesn't change that).
 *
 * This exists so messages survive a reinstall or a new device, not just the
 * 24h-before-Firebase-deletes-them window that MsgLocalStore (SQLite) already
 * covers on a single phone.
 *
 * WHY NOT THE API KEY: the key in Cloud Console only identifies the project;
 * it cannot authorize writing into a specific user's Drive. Reading/writing a
 * user's own Drive files always needs an OAuth *access token* for that user,
 * which is what this class obtains (via the Drive "appdata" scope) and sends
 * as "Authorization: Bearer <token>" on every request below.
 *
 * Construct ONE instance per Activity, early (same place/timing as
 * GoogleAuthClient — e.g. in onCreate or as a top-level `remember` in your
 * root composable) because it registers an ActivityResultLauncher for the
 * one-time Drive consent screen, which must happen before the Activity
 * reaches STARTED.
 *
 * Caveats (left simple on purpose — extend if you need them):
 *  - Image messages ("img:...") are NOT backed up here; they can be large and
 *    would bloat one shared JSON file fast. Back them up as separate Drive
 *    files, same idea as MsgLocalStore's mediaFile(), if/when you need that.
 *  - backupMessage() re-downloads + re-uploads the whole chat file each call.
 *    Fine for personal-scale chat volumes; for very long-running chats,
 *    consider rotating to one file per month instead of one file per chat.
 */
/**
 * [totalBytes] - the account's whole Google storage limit (null-limit accounts default to 15 GB).
 * [usedBytes] - how much of that is used across Drive/Gmail/Photos right now.
 * [appUsedBytes] - how much of [usedBytes] is Loomi's own message-backup files.
 */
data class DriveStorageUsage(val totalBytes: Long, val usedBytes: Long, val appUsedBytes: Long)

class DriveBackupManager(private val activity: ComponentActivity) {

    private val driveScope = Scope("https://www.googleapis.com/auth/drive.appdata")
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile private var cachedToken: String? = null
    @Volatile private var tokenExpiresAtMs: Long = 0L
    private val pendingConsentCallbacks = mutableListOf<(Boolean) -> Unit>()

    companion object {
        /** One queue for all screens, so two writes never overwrite each other. */
        private val io = Executors.newSingleThreadExecutor()

        /** Own queue for the storage bar, so it never waits behind message backups. */
        private val usageIo = Executors.newSingleThreadExecutor()
        private const val TIMEOUT_MS = 15_000

        /** Google's standard free-tier quota, used only if Drive's own "limit" field is ever missing. */
        const val DEFAULT_TOTAL_BYTES = 15L * 1024 * 1024 * 1024
    }

    private val consentLauncher: ActivityResultLauncher<IntentSenderRequest> =
        activity.registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
            try {
                val authResult = Identity.getAuthorizationClient(activity)
                    .getAuthorizationResultFromIntent(result.data)
                cachedToken = authResult.accessToken
                tokenExpiresAtMs = System.currentTimeMillis() + 50 * 60 * 1000L
                finishConsent(cachedToken != null)
            } catch (e: Exception) {
                Log.e("DRIVE_BACKUP", "Drive consent failed/cancelled", e)
                finishConsent(false)
            }
        }

    private fun finishConsent(granted: Boolean) {
        val waiting = pendingConsentCallbacks.toList()
        pendingConsentCallbacks.clear()
        waiting.forEach { it(granted) }
    }

    /**
     * Gets (silently refreshing if needed) or asks for Drive access.
     * Silent and instant if the user already granted it in a past session;
     * shows a one-time Google consent screen the first time.
     */
    fun ensureAccess(askConsent: Boolean = true, onResult: (Boolean) -> Unit) {
        if (cachedToken != null && System.currentTimeMillis() < tokenExpiresAtMs) {
            onResult(true)
            return
        }
        val request = AuthorizationRequest.builder().setRequestedScopes(listOf(driveScope)).build()
        Identity.getAuthorizationClient(activity).authorize(request)
            .addOnSuccessListener { authResult ->
                if (authResult.hasResolution()) {
                    // quiet retries must not open the consent screen again
                    if (!askConsent) {
                        onResult(false)
                        return@addOnSuccessListener
                    }
                    pendingConsentCallbacks.add(onResult)
                    // the consent screen is already opening: just wait for it
                    if (pendingConsentCallbacks.size > 1) return@addOnSuccessListener
                    try {
                        val sender = authResult.pendingIntent?.intentSender
                        if (sender == null) {
                            finishConsent(false)
                            return@addOnSuccessListener
                        }
                        consentLauncher.launch(IntentSenderRequest.Builder(sender).build())
                    } catch (e: Exception) {
                        Log.e("DRIVE_BACKUP", "Could not launch Drive consent", e)
                        finishConsent(false)
                    }
                } else {
                    cachedToken = authResult.accessToken
                    tokenExpiresAtMs = System.currentTimeMillis() + 50 * 60 * 1000L
                    onResult(cachedToken != null)
                }
            }
            .addOnFailureListener { e ->
                Log.e("DRIVE_BACKUP", "authorize() failed", e)
                onResult(false)
            }
    }

    /**
     * Saves [msg] into this chat's Drive backup file. Fire-and-forget, safe to
     * call for every sent/received/about-to-expire message; does its network
     * work on a background thread and never touches the UI.
     */
    fun backupMessage(chatId: String, msg: ChatMessage) {
        if (msg.message.startsWith("img:")) return // see class-level caveat
        ensureAccess { granted ->
            if (!granted) return@ensureAccess
            io.execute {
                try {
                    val token = cachedToken ?: return@execute
                    val fileId = findOrCreateFile(token, chatId) ?: return@execute
                    val arr = JSONArray(downloadFile(token, fileId) ?: return@execute)
                    for (i in 0 until arr.length()) {
                        if (arr.getJSONObject(i).optString("id") == msg.id) return@execute // already backed up
                    }
                    arr.put(
                        JSONObject().apply {
                            put("id", msg.id)
                            put("senderId", msg.senderId)
                            put("receiverId", msg.receiverId)
                            put("message", msg.message)
                            put("timestamp", msg.timestamp)
                        }
                    )
                    updateFile(token, fileId, arr.toString())
                } catch (e: Exception) {
                    Log.e("DRIVE_BACKUP", "backupMessage($chatId) failed", e)
                }
            }
        }
    }

    /**
     * Updates one already-backed-up message's text in place (keeps its id,
     * sender, receiver and original timestamp). Call this wherever you edit
     * a message in Firebase, so the Drive copy stays in sync. No-op if the
     * message was never backed up (e.g. it was an image message).
     */
    fun updateMessageText(chatId: String, msgId: String, newEncryptedText: String) {
        ensureAccess { granted ->
            if (!granted) return@ensureAccess
            io.execute {
                try {
                    val token = cachedToken ?: return@execute
                    val fileId = findFile(token, chatId) ?: return@execute
                    val arr = JSONArray(downloadFile(token, fileId) ?: return@execute)
                    var changed = false
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        if (o.optString("id") == msgId) {
                            o.put("message", newEncryptedText)
                            changed = true
                            break
                        }
                    }
                    if (changed) updateFile(token, fileId, arr.toString())
                } catch (e: Exception) {
                    Log.e("DRIVE_BACKUP", "updateMessageText($chatId) failed", e)
                }
            }
        }
    }

    /**
     * Removes one message from the Drive backup — call this alongside
     * "delete for everyone" so a deleted message doesn't come back from
     * Drive on a future restore. No-op if nothing was backed up for this chat.
     */
    fun deleteMessage(chatId: String, msgId: String) {
        ensureAccess { granted ->
            if (!granted) return@ensureAccess
            io.execute {
                try {
                    val token = cachedToken ?: return@execute
                    val fileId = findFile(token, chatId) ?: return@execute
                    val arr = JSONArray(downloadFile(token, fileId) ?: return@execute)
                    val kept = JSONArray()
                    var changed = false
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        if (o.optString("id") == msgId) { changed = true } else { kept.put(o) }
                    }
                    if (changed) updateFile(token, fileId, kept.toString())
                } catch (e: Exception) {
                    Log.e("DRIVE_BACKUP", "deleteMessage($chatId) failed", e)
                }
            }
        }
    }

    /** Removes several messages with one download + one upload. */
    fun deleteMessages(chatId: String, msgIds: Set<String>) {
        if (msgIds.isEmpty()) return
        ensureAccess { granted ->
            if (!granted) return@ensureAccess
            io.execute {
                try {
                    val token = cachedToken ?: return@execute
                    val fileId = findFile(token, chatId) ?: return@execute
                    val arr = JSONArray(downloadFile(token, fileId) ?: return@execute)
                    val kept = JSONArray()
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        if (o.optString("id") !in msgIds) kept.put(o)
                    }
                    if (kept.length() != arr.length()) updateFile(token, fileId, kept.toString())
                } catch (e: Exception) {
                    Log.e("DRIVE_BACKUP", "deleteMessages($chatId) failed", e)
                }
            }
        }
    }

    /**
     * Restores every message previously backed up for [chatId]. [callback] is
     * always delivered on the MAIN thread (so it's safe to touch Compose
     * state / UI directly from it), with an empty list if there's nothing
     * backed up yet or Drive isn't reachable right now.
     */
    fun restoreMessages(chatId: String, callback: (List<ChatMessage>) -> Unit) {
        ensureAccess { granted ->
            if (!granted) {
                mainHandler.post { callback(emptyList()) }
                return@ensureAccess
            }
            io.execute {
                val out = ArrayList<ChatMessage>()
                try {
                    val token = cachedToken
                    val fileId = if (token != null) findFile(token, chatId) else null
                    val content = if (token != null && fileId != null) downloadFile(token, fileId) else null
                    if (content != null) {
                        val arr = JSONArray(content)
                        for (i in 0 until arr.length()) {
                            val o = arr.getJSONObject(i)
                            out.add(
                                ChatMessage(
                                    id = o.optString("id"),
                                    senderId = o.optString("senderId"),
                                    receiverId = o.optString("receiverId"),
                                    message = o.optString("message"),
                                    timestamp = o.optLong("timestamp")
                                )
                            )
                        }
                    }
                } catch (e: Exception) {
                    Log.e("DRIVE_BACKUP", "restoreMessages($chatId) failed", e)
                }
                val sorted = out.sortedBy { it.timestamp }
                mainHandler.post { callback(sorted) }
            }
        }
    }

    /**
     * The account's overall Google storage (shared across Drive/Gmail/Photos —
     * same number the Google Account app shows) plus how much of Loomi's own
     * Drive backup (the appDataFolder files) is part of that usage. Always
     * delivered on the MAIN thread; null if Drive isn't reachable right now.
     */
    fun fetchStorageUsage(askConsent: Boolean = true, callback: (DriveStorageUsage?) -> Unit) {
        ensureAccess(askConsent) { granted ->
            if (!granted) {
                mainHandler.post { callback(null) }
                return@ensureAccess
            }
            usageIo.execute {
                val token = cachedToken
                var result: DriveStorageUsage? = null
                if (token != null) {
                    try {
                        val quota = fetchAboutStorageQuota(token)
                        if (quota != null) {
                            val (limit, usage) = quota
                            result = DriveStorageUsage(
                                totalBytes = limit ?: DEFAULT_TOTAL_BYTES,
                                usedBytes = usage,
                                // -1 = not known this time; the total still shows
                                appUsedBytes = runCatching { fetchAppDataUsageBytes(token) }.getOrDefault(-1L)
                            )
                        }
                    } catch (e: Exception) {
                        Log.e("DRIVE_BACKUP", "fetchStorageUsage failed", e)
                    }
                }
                mainHandler.post { callback(result) }
            }
        }
    }

    /** Returns (limitBytes-or-null-if-unlimited, usedBytes). */
    private fun fetchAboutStorageQuota(token: String): Pair<Long?, Long>? {
        val url = URL("https://www.googleapis.com/drive/v3/about?fields=storageQuota")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            setRequestProperty("Authorization", "Bearer $token")
        }
        return try {
            // old token: forget it, so the next try gets a new one
            if (conn.responseCode == 401) {
                cachedToken = null
                tokenExpiresAtMs = 0L
            }
            if (conn.responseCode != 200) return null
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val quota = JSONObject(body).optJSONObject("storageQuota") ?: return null
            val limit = quota.optString("limit").toLongOrNull()
            val usage = quota.optString("usage").toLongOrNull() ?: 0L
            limit to usage
        } catch (e: Exception) {
            Log.e("DRIVE_BACKUP", "about.get failed", e)
            null
        } finally {
            conn.disconnect()
        }
    }

    /** Sums the byte size of every file Loomi has stored in its own appDataFolder. */
    private fun fetchAppDataUsageBytes(token: String): Long {
        var total = 0L
        var pageToken: String? = null
        do {
            val pageParam = pageToken?.let { "&pageToken=${URLEncoder.encode(it, "UTF-8")}" } ?: ""
            val url = URL(
                "https://www.googleapis.com/drive/v3/files?spaces=appDataFolder" +
                    "&fields=nextPageToken,files(size)&pageSize=1000$pageParam"
            )
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                setRequestProperty("Authorization", "Bearer $token")
            }
            try {
                if (conn.responseCode != 200) throw java.io.IOException("files.list HTTP ${conn.responseCode}")
                val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                json.optJSONArray("files")?.let { files ->
                    for (i in 0 until files.length()) {
                        total += files.getJSONObject(i).optString("size").toLongOrNull() ?: 0L
                    }
                }
                pageToken = json.optString("nextPageToken").ifBlank { null }
            } finally {
                conn.disconnect()
            }
        } while (pageToken != null)
        return total
    }

    // ---- Drive v3 REST helpers (plain HttpURLConnection — no extra Gradle dependency) ----

    private fun findFile(token: String, chatId: String): String? {
        val q = URLEncoder.encode("name='${chatId}.json' and trashed=false", "UTF-8")
        val url = URL("https://www.googleapis.com/drive/v3/files?spaces=appDataFolder&q=$q&fields=files(id)")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            setRequestProperty("Authorization", "Bearer $token")
        }
        return try {
            if (conn.responseCode != 200) throw java.io.IOException("findFile HTTP ${conn.responseCode}")
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val files = JSONObject(body).optJSONArray("files")
            if (files != null && files.length() > 0) files.getJSONObject(0).optString("id") else null
        } finally {
            conn.disconnect()
        }
    }

    private fun findOrCreateFile(token: String, chatId: String): String? {
        findFile(token, chatId)?.let { return it }

        val metadata = JSONObject().apply {
            put("name", "$chatId.json")
            put("parents", JSONArray().put("appDataFolder"))
        }
        val boundary = "loomi_drive_${System.currentTimeMillis()}"
        val body = buildString {
            append("--$boundary\r\n")
            append("Content-Type: application/json; charset=UTF-8\r\n\r\n")
            append(metadata.toString())
            append("\r\n--$boundary\r\n")
            append("Content-Type: application/json\r\n\r\n")
            append("[]")
            append("\r\n--$boundary--")
        }
        val url = URL("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Content-Type", "multipart/related; boundary=$boundary")
        }
        return try {
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode !in 200..299) return null
            val respBody = conn.inputStream.bufferedReader().use { it.readText() }
            JSONObject(respBody).optString("id").ifBlank { null }
        } catch (e: Exception) {
            Log.e("DRIVE_BACKUP", "findOrCreateFile failed", e)
            null
        } finally {
            conn.disconnect()
        }
    }

    private fun downloadFile(token: String, fileId: String): String? {
        val url = URL("https://www.googleapis.com/drive/v3/files/$fileId?alt=media")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            setRequestProperty("Authorization", "Bearer $token")
        }
        return try {
            if (conn.responseCode != 200) return null
            conn.inputStream.bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            Log.e("DRIVE_BACKUP", "downloadFile failed", e)
            null
        } finally {
            conn.disconnect()
        }
    }

    /**
     * Replaces the file's content. Android's HttpURLConnection refuses the
     * literal PATCH method Drive's docs show, so this sends POST with Google's
     * documented method-override header instead — same effect, Drive-accepted.
     */
    private fun updateFile(token: String, fileId: String, content: String): Boolean {
        val url = URL("https://www.googleapis.com/upload/drive/v3/files/$fileId?uploadType=media")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("X-HTTP-Method-Override", "PATCH")
        }
        return try {
            conn.outputStream.use { it.write(content.toByteArray(Charsets.UTF_8)) }
            conn.responseCode in 200..299
        } catch (e: Exception) {
            Log.e("DRIVE_BACKUP", "updateFile failed", e)
            false
        } finally {
            conn.disconnect()
        }
    }
}
