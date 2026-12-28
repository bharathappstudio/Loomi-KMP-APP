package com.echo.loomi.desktop.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.loadImageBitmap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.key.*
import com.echo.loomi.MonoLoader
import com.echo.loomi.MonoLoaderType
import com.echo.loomi.desktop.network.DesktopAudioService
import com.echo.loomi.desktop.network.FirebaseClient
import com.echo.loomi.desktop.network.LiveKitClient
import com.echo.loomi.desktop.network.DesktopNotifications
import com.echo.loomi.desktop.utils.DesktopEncryptionUtils
import com.echo.loomi.desktop.utils.LocalCacheManager
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URL
import java.util.Base64
import java.util.UUID

// Data models
data class SnapUser(
    val uid: String,
    val name: String,
    val status: String = "Offline",
    val lastSeen: Long = 0,
    val lastMessage: String = "",
    val lastMessageTime: Long = 0,
    val imageName: String = ""
)

data class ChatMessage(
    val id: String = "",
    val senderId: String = "",
    val receiverId: String = "",
    val message: String = "",
    val timestamp: Long = 0,
    val idempotencyKey: String = ""
)

data class CallData(
    val callerId: String = "",
    val receiverId: String = "",
    val callerName: String = "",
    val callerImage: String = "",
    val status: String = "ringing",
    val timestamp: Long = System.currentTimeMillis()
)

enum class CallState {
    IDLE, INCOMING, OUTGOING, ONGOING
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MainScreen(
    currentUserName: String,
    currentUserImage: String,
    onLogout: () -> Unit,
    onProfileClick: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val isDark = isSystemInDarkTheme()
    
    // Modern Minimalist Palette
    val surfaceColor = if (isDark) Color(0xFF0F0F0F) else Color(0xFFF8F9FA)
    val sidebarColor = if (isDark) Color(0xFF161618) else Color(0xFFFFFFFF)
    val accentColor = if (isDark) Color(0xFFE0E0E0) else Color(0xFF1A1A1A)
    val primaryColor = Color(0xFF000000) // Modern iOS/Desktop Blue
    val selectedItemColor = if (isDark) Color(0xFF2C2C2E) else Color(0xFFE7FFE8)
    val textColorPrimary = if (isDark) Color.White else Color(0xFF1A1A1A)
    val textColorSecondary = if (isDark) Color(0xFF8E8E93) else Color(0xFF6C757D)

    // Database states
    val usersList = remember { mutableStateListOf<SnapUser>() }
    val messagesList = remember { mutableStateListOf<ChatMessage>() }

    // Selection states
    var selectedUser by remember { mutableStateOf<SnapUser?>(null) }
    var searchQuery by remember { mutableStateOf("") }

    // Calling states
    var callState by remember { mutableStateOf(CallState.IDLE) }
    var activeCallData by remember { mutableStateOf<CallData?>(null) }
    var notifiedIncomingCallId by remember { mutableStateOf<String?>(null) }
    var callTicks by remember { mutableLongStateOf(0L) }
    var showSOSOverlay by remember { mutableStateOf(false) }
    
    // Full Screen Image state
    var selectedFullScreenImage by remember { mutableStateOf<String?>(null) }

    // First Open Notification Permission Prompt
    var showNotificationPermissionDialog by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!DesktopNotifications.hasPermissionDecision()) {
            showNotificationPermissionDialog = true
        }
    }

    if (showNotificationPermissionDialog) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Enable Notifications", fontWeight = FontWeight.Bold) },
            text = { Text("Allow Loomi to send instant desktop notifications for incoming messages and calls.") },
            confirmButton = {
                TextButton(onClick = {
                    DesktopNotifications.setAllowed(true)
                    showNotificationPermissionDialog = false
                }) {
                    Text("Allow", fontWeight = FontWeight.Bold, color = Color.Black)
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    DesktopNotifications.setAllowed(false)
                    showNotificationPermissionDialog = false
                }) {
                    Text("Not Now", color = Color.Gray)
                }
            },
            containerColor = if (isDark) Color(0xFF1E1E1E) else Color.White
        )
    }

    // Initial Load from Cache
    LaunchedEffect(Unit) {
        val cachedUsers = LocalCacheManager.loadUsers()
        if (cachedUsers.isNotEmpty()) {
            usersList.clear()
            usersList.addAll(cachedUsers)
        }
    }

    // Sync Online status & Heartbeat
    LaunchedEffect(Unit) {
        val uid = FirebaseClient.currentUid ?: return@LaunchedEffect
        while (true) {
            // Heartbeat without aggressive logout
            FirebaseClient.write("users/$uid/status", "Online")
            FirebaseClient.write("users/$uid/lastSeen", System.currentTimeMillis())
            delay(20000)
        }
    }

    // Sync Data
    LaunchedEffect(Unit) {
        val uid = FirebaseClient.currentUid ?: return@LaunchedEffect
        val gson = Gson()
        delay(1000) // Increase delay to allow token stability

        FirebaseClient.startListener("users", onAuthError = { 
            println("MainScreen: Critical Auth Failure on 'users'. Logging out.")
            onLogout()
        }) { _, path, json ->
            scope.launch(Dispatchers.Main) {
                try {
                    if ((path == "" || path == "/") && json == "null") {
                        usersList.clear()
                        LocalCacheManager.saveUsers(usersList)
                        return@launch
                    }
                    
                    if (json == "null" && path.isNotEmpty() && path != "/") {
                        val key = path.split("/").firstOrNull { it.isNotEmpty() } ?: return@launch
                        usersList.removeAll { it.uid == key }
                        LocalCacheManager.saveUsers(usersList)
                        return@launch
                    }

                    if (path == "" || path == "/") {
                        val type = object : TypeToken<Map<String, Map<String, Any>>>() {}.type
                        val data: Map<String, Map<String, Any>>? = gson.fromJson(json, type)
                        if (data != null) {
                            usersList.clear()
                            data.forEach { (key, value) -> if (key != uid) usersList.add(parseUserMap(key, value)) }
                            LocalCacheManager.saveUsers(usersList)
                        }
                    } else {
                        val key = path.split("/").firstOrNull { it.isNotEmpty() } ?: return@launch
                        if (key != uid) {
                            if (json == "null") {
                                usersList.removeAll { it.uid == key }
                                LocalCacheManager.saveUsers(usersList)
                            } else {
                                FirebaseClient.read("users/$key") { userJson ->
                                    if (userJson != null) {
                                        scope.launch(Dispatchers.Main) {
                                            try {
                                                val valMap: Map<String, Any>? = gson.fromJson(userJson, object : TypeToken<Map<String, Any>>() {}.type)
                                                if (valMap != null) {
                                                    val index = usersList.indexOfFirst { it.uid == key }
                                                    val updated = parseUserMap(key, valMap)
                                                    if (index != -1) usersList[index] = updated else usersList.add(updated)
                                                    LocalCacheManager.saveUsers(usersList)
                                                }
                                            } catch (e: Exception) {
                                                println("MainScreen: Error parsing individual user update: ${e.message}")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                } catch (e: Exception) {
                    println("MainScreen: JSON structure mismatch on 'users' listener. Path: $path. Error: ${e.message}")
                }
            }
        }
    }

    // Call Timer & System Audio Logic
    LaunchedEffect(callState) {
        if (callState == CallState.ONGOING) {
            callTicks = 0
            DesktopAudioService.startCallAudio()
            while (callState == CallState.ONGOING) {
                delay(1000)
                callTicks++
            }
        } else {
            DesktopAudioService.stopCallAudio()
        }
    }

    // Stable Call Listener (Handles Incoming calls and Cleanup)
    LaunchedEffect(Unit) {
        val uid = FirebaseClient.currentUid ?: return@LaunchedEffect
        val gson = Gson()
        delay(1000) // Longer stagger for calls
        
        FirebaseClient.startListener("calls/$uid", onAuthError = { 
            println("MainScreen: Auth error on 'calls' listener. Ignoring to prevent kick-out.")
        }) { _, _, json ->
            scope.launch(Dispatchers.Main) {
                if (json == "null") {
                    notifiedIncomingCallId = null
                    // Only go IDLE if we were in an INCOMING or ONGOING state where we were the receiver
                    if (callState == CallState.INCOMING || (callState == CallState.ONGOING && activeCallData?.receiverId == uid)) {
                        callState = CallState.IDLE
                        activeCallData = null
                        callTicks = 0
                    }
                } else {
                    try {
                        val data: CallData? = gson.fromJson(json, CallData::class.java)
                        if (data != null && data.callerId.isNotEmpty()) {
                            // Removed strict time-sync check which was blocking calls on different device clocks
                            if (data.status == "ringing") {
                                if (notifiedIncomingCallId != data.callerId) {
                                    notifiedIncomingCallId = data.callerId
                                    DesktopNotifications.showCall(
                                        DesktopEncryptionUtils.decrypt(data.callerName)
                                    )
                                }
                                activeCallData = data
                                callState = CallState.INCOMING
                            } else if (data.status == "accepted") {
                                notifiedIncomingCallId = null
                                activeCallData = data
                                callState = CallState.ONGOING
                            } else {
                                notifiedIncomingCallId = null
                            }
                        }
                    } catch (e: Exception) {
                        // Handle partial updates or string updates by reading full data once
                        FirebaseClient.read("calls/$uid") { fullJson ->
                            if (fullJson != null && fullJson != "null") {
                                scope.launch(Dispatchers.Main) {
                                    try {
                                        val fullData = gson.fromJson(fullJson, CallData::class.java)
                                        if (fullData != null && (System.currentTimeMillis() - fullData.timestamp < 30000 || fullData.status == "accepted")) {
                                            activeCallData = fullData
                                            if (fullData.status == "ringing") callState = CallState.INCOMING
                                            else if (fullData.status == "accepted") callState = CallState.ONGOING
                                        }
                                    } catch (ex: Exception) {}
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Outgoing Call Monitor (Only active during OUTGOING or ONGOING as caller)
    LaunchedEffect(callState) {
        val uid = FirebaseClient.currentUid
        if (callState == CallState.INCOMING) {
            // Auto-cancel incoming call after 90 seconds if not answered
            scope.launch {
                delay(90000)
                if (callState == CallState.INCOMING) {
                    FirebaseClient.delete("calls/$uid")
                    callState = CallState.IDLE
                    activeCallData = null
                }
            }
        }

        if (callState == CallState.OUTGOING) {
            // Auto-cancel call after 90 seconds if not answered
            scope.launch {
                delay(90000)
                if (callState == CallState.OUTGOING) {
                    println("MainScreen: Call timed out after 90s")
                    activeCallData?.let { data ->
                        FirebaseClient.delete("calls/${data.receiverId}")
                    }
                    callState = CallState.IDLE
                    activeCallData = null
                }
            }
        }

        if (callState == CallState.OUTGOING || (callState == CallState.ONGOING && activeCallData?.callerId == uid)) {
            val receiverUid = activeCallData?.receiverId ?: return@LaunchedEffect
            val gson = Gson()
            
            FirebaseClient.startListener("calls/$receiverUid", onAuthError = { 
                println("MainScreen: Auth error on outgoing 'calls' listener. Ignoring.")
            }) { _, _, json ->
                scope.launch(Dispatchers.Main) {
                    if (json == "null") {
                        callState = CallState.IDLE
                        activeCallData = null
                    } else if (json != "null") {
                        try {
                            if (json.contains("\"accepted\"") || json.contains("accepted")) {
                                if (callState == CallState.OUTGOING) callState = CallState.ONGOING
                            } else if (json.contains("\"declined\"") || json.contains("\"ended\"")) {
                                callState = CallState.IDLE
                                activeCallData = null
                            }
                        } catch (e: Exception) {}
                    }
                }
            }
        }
    }

    var activeChatListenerPath by remember { mutableStateOf<String?>(null) }

    fun notifyForIncomingMessage(message: ChatMessage) {
        if (selectedUser?.uid == message.senderId) return
        val senderName = usersList.firstOrNull { it.uid == message.senderId }?.name ?: "New message"
        val text = DesktopEncryptionUtils.decrypt(message.message)
        DesktopNotifications.showMessage(
            senderName,
            if (text.startsWith("img:")) "Sent a photo" else text
        )
    }

    LaunchedEffect(selectedUser) {
        // 1. Immediately clear and stop old listener for instant UI response
        activeChatListenerPath?.let { FirebaseClient.stopListener(it) }
        messagesList.clear()
        
        val uid = FirebaseClient.currentUid ?: return@LaunchedEffect
        val receiver = selectedUser ?: return@LaunchedEffect
        
        val chatId = if (uid < receiver.uid) "${uid}_${receiver.uid}" else "${receiver.uid}_$uid"
        val path = "chats/$chatId"
        activeChatListenerPath = path


        // Load messages from cache first
        val cachedMessages = LocalCacheManager.loadMessages(chatId)
        messagesList.clear()
        messagesList.addAll(cachedMessages)

        // 2. Start listener and use the direct stream data (no extra HTTP GET)
        FirebaseClient.startListener(path, onAuthError = { 
            println("MainScreen: Auth error on 'chats' listener. Ignoring.")
        }) { event, childPath, json ->
            scope.launch(Dispatchers.Default) {
                if (json == "null") {
                    withContext(Dispatchers.Main) {
                        if (childPath == "" || childPath == "/") {
                            messagesList.clear()
                            LocalCacheManager.removeChat(chatId)
                        } else {
                            val msgId = childPath.removePrefix("/")
                            messagesList.removeAll { it.id == msgId }
                            LocalCacheManager.saveMessages(chatId, messagesList)
                        }
                    }
                    return@launch
                }
                try {
                    val gson = Gson()
                    if (childPath == "" || childPath == "/") {
                        // Initial full load
                        val type = object : TypeToken<Map<String, ChatMessage>>() {}.type
                        val data: Map<String, ChatMessage>? = gson.fromJson(json, type)
                        withContext(Dispatchers.Main) {
                            messagesList.clear()
                            if (data != null) {
                                messagesList.addAll(data.values.sortedBy { it.timestamp })
                            }
                            LocalCacheManager.saveMessages(chatId, messagesList)
                        }
                    } else {
                        // Incremental update (new message)
                        val newMsg = gson.fromJson(json, ChatMessage::class.java)
                        withContext(Dispatchers.Main) {
                            if (newMsg != null) {
                                val index = messagesList.indexOfFirst { it.id == newMsg.id || it.timestamp == newMsg.timestamp }
                                if (index != -1) {
                                    messagesList[index] = newMsg
                                } else {
                                    messagesList.add(newMsg)
                                    messagesList.sortBy { it.timestamp }
                                }
                                LocalCacheManager.saveMessages(chatId, messagesList)
                            }
                        }
                    }
                } catch (e: Exception) {
                    // Fallback: if incremental parsing fails, do a quick one-time read
                    FirebaseClient.read(path) { fullJson ->
                        if (fullJson != null && fullJson != "null") {
                            scope.launch(Dispatchers.Main) {
                                val data: Map<String, ChatMessage>? = Gson().fromJson(fullJson, object : TypeToken<Map<String, ChatMessage>>() {}.type)
                                if (data != null) {
                                    messagesList.clear()
                                    messagesList.addAll(data.values.sortedBy { it.timestamp })
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val notificationChatPaths = remember { mutableSetOf<String>() }
    val currentUidForNotifications = FirebaseClient.currentUid
    LaunchedEffect(currentUidForNotifications, usersList.map { it.uid }.sorted(), selectedUser?.uid) {
        val currentUid = currentUidForNotifications ?: return@LaunchedEffect
        val selectedChatId = selectedUser?.uid?.let { selectedUid ->
            if (currentUid < selectedUid) "${currentUid}_${selectedUid}" else "${selectedUid}_$currentUid"
        }
        val selectedChatPath = selectedChatId?.let { "chats/$it" }
        val desiredPaths = usersList.mapNotNull { user ->
            if (user.uid == selectedUser?.uid) return@mapNotNull null
            val chatId = if (currentUid < user.uid) "${currentUid}_${user.uid}" else "${user.uid}_$currentUid"
            "chats/$chatId"
        }.toSet()

        (notificationChatPaths - desiredPaths).forEach { path ->
            if (path != selectedChatPath && path != activeChatListenerPath) {
                FirebaseClient.stopListener(path)
            }
            notificationChatPaths.remove(path)
        }

        (desiredPaths - notificationChatPaths).forEach { path ->
            notificationChatPaths.add(path)
            var initialSnapshot = true
            val seenMessageIds = mutableSetOf<String>()

            FirebaseClient.startListener(
                path,
                query = "orderBy=%22%24key%22&limitToLast=2"
            ) { _, childPath, json ->
                scope.launch(Dispatchers.Main) {
                    try {
                        if (json == "null") {
                            if (childPath.isEmpty() || childPath == "/") {
                                initialSnapshot = false
                                seenMessageIds.clear()
                            }
                            return@launch
                        }

                        val incomingMessages = if (childPath.isEmpty() || childPath == "/") {
                            val messageType = object : TypeToken<Map<String, ChatMessage>>() {}.type
                            val messages: Map<String, ChatMessage>? = Gson().fromJson(json, messageType)
                            messages.orEmpty().filterKeys { it != "messageExtras" }
                                .map { (id, message) -> message.copy(id = message.id.ifEmpty { id }) }
                        } else {
                            if (childPath.startsWith("/messageExtras")) return@launch
                            val id = childPath.removePrefix("/")
                            listOf(Gson().fromJson(json, ChatMessage::class.java).let { message ->
                                message.copy(id = message.id.ifEmpty { id })
                            })
                        }

                        val newMessages = incomingMessages.filter { message ->
                            message.id.isNotEmpty() && seenMessageIds.add(message.id)
                        }
                        if (initialSnapshot) {
                            initialSnapshot = false
                            val recentIncoming = newMessages
                                .filter { it.senderId.isNotEmpty() && it.senderId != currentUid }
                                .maxByOrNull { it.timestamp }
                                ?.takeIf { System.currentTimeMillis() - it.timestamp in 0..30_000 }
                            recentIncoming?.let(::notifyForIncomingMessage)
                        } else {
                            newMessages.filter { it.senderId.isNotEmpty() && it.senderId != currentUid }
                                .forEach(::notifyForIncomingMessage)
                        }
                    } catch (e: Exception) {
                        println("MainScreen: Could not process desktop message notification: ${e.message}")
                    }
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            notificationChatPaths.forEach(FirebaseClient::stopListener)
            notificationChatPaths.clear()
        }
    }

    val filteredUsers = usersList.filter { it.name.contains(searchQuery, ignoreCase = true) }
        .sortedByDescending { it.status.equals("Online", ignoreCase = true) }

    val isCallActive = callState != CallState.IDLE && activeCallData != null
    val screenBlur by animateDpAsState(if (isCallActive || selectedFullScreenImage != null) 60.dp else 0.dp)

    Box(modifier = Modifier.fillMaxSize().background(surfaceColor)) {
        Row(modifier = Modifier.fillMaxSize().blur(screenBlur)) {
            // SIDEBAR (25% width)
            Surface(
                modifier = Modifier.weight(0.25f).fillMaxHeight(),
                color = sidebarColor,
                tonalElevation = 0.dp
            ) {
                Column {
                    // Header
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 24.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Loomi",
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            color = textColorPrimary
                        )
                        Spacer(modifier = Modifier.weight(1f))
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .combinedClickable(
                                    onClick = { onProfileClick() },
                                    onLongClick = { onLogout() }
                                )
                        ) {
                            ProfileImage(currentUserImage, 36.dp)
                        }
                    }

                    // Search Bar (Modern Pill style)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .height(40.dp)
                            .background(if (isDark) Color(0xFF2C2C2E) else Color(0xFFF1F3F4), RoundedCornerShape(20.dp)),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 12.dp)
                        ) {
                            Icon(
                                painter = painterResource("drawable/search.xml"),
                                contentDescription = "Search",
                                modifier = Modifier.size(18.dp),
                                tint = textColorSecondary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                modifier = Modifier.weight(1f),
                                textStyle = TextStyle(fontSize = 14.sp, color = textColorPrimary),
                                cursorBrush = SolidColor(primaryColor),
                                singleLine = true,
                                decorationBox = { innerTextField ->
                                    Box {
                                        if (searchQuery.isEmpty()) {
                                            Text(
                                                "Search",
                                                color = textColorSecondary.copy(0.7f),
                                                fontSize = 14.sp
                                            )
                                        }
                                        innerTextField()
                                    }
                                }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // Users List
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        items(filteredUsers) { user ->
                            val isOnline = user.status.equals("Online", ignoreCase = true) && 
                                          (System.currentTimeMillis() - user.lastSeen < 60000)
                            val isSelected = selectedUser?.uid == user.uid

                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { selectedUser = user },
                                color = if (isSelected) selectedItemColor else Color.Transparent,
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box {
                                        ProfileImage(user.imageName, 48.dp)
                                        if (isOnline) {
                                            Box(
                                                modifier = Modifier
                                                    .size(12.dp)
                                                    .align(Alignment.BottomEnd)
                                                    .background(Color(0xFF34C759), CircleShape)
                                                    .border(2.dp, sidebarColor, CircleShape)
                                            )
                                        }
                                    }

                                    Spacer(modifier = Modifier.width(12.dp))

                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            user.name,
                                            fontSize = 15.sp,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                            color = if (isSelected && !isDark) primaryColor else textColorPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )

                                        val msg = DesktopEncryptionUtils.decrypt(user.lastMessage)
                                        Text(
                                            text = if (msg.isEmpty()) (if (isOnline) "Online" else "Offline") else (if (msg.startsWith("img:")) "Sent an image" else msg),
                                            fontSize = 13.sp,
                                            color = if (isSelected && !isDark) primaryColor.copy(0.7f) else textColorSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    
                                    if (user.lastSeen > 0 && !isOnline) {
                                        Text(
                                            text = formatLastSeenShort(user.lastSeen),
                                            fontSize = 11.sp,
                                            color = textColorSecondary.copy(0.6f),
                                            modifier = Modifier.padding(start = 4.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }


            // CHAT PANE (75% width)
            Box(modifier = Modifier.weight(0.75f).fillMaxHeight()) {
                if (selectedUser == null) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Image(
                                painter = painterResource("drawable/grop_chart.xml"),
                                contentDescription = "Select a conversation",
                                modifier = Modifier.size(440.dp)
                            )
                        }
                    }
                } else {
                    ChatPane(
                        receiver = selectedUser!!,
                        messages = messagesList,
                        textColor = textColorPrimary,
                        surface = surfaceColor,
                        isDark = isDark,
                        primaryColor = primaryColor,
                        secondaryColor = textColorSecondary,
                        onCall = {
                            val uid = FirebaseClient.currentUid ?: return@ChatPane
                            // Generate LiveKit room name for this call pair
                            val roomName = LiveKitClient.generateRoomName(uid, selectedUser!!.uid)
                            val callData = CallData(uid, selectedUser!!.uid, DesktopEncryptionUtils.encrypt(currentUserName), DesktopEncryptionUtils.encrypt(currentUserImage), "ringing")
                            FirebaseClient.write("calls/${selectedUser!!.uid}", callData)
                            activeCallData = callData
                            callState = CallState.OUTGOING
                        },
                        onImageClick = { base64 -> selectedFullScreenImage = base64 }
                    )
                }
            }
        }

        // Full Screen Image Viewer (Clean Dim Overlay)
        AnimatedVisibility(
            visible = selectedFullScreenImage != null,
            enter = fadeIn(tween(300)),
            exit = fadeOut(tween(300))
        ) {
            selectedFullScreenImage?.let { base64 ->
                var bitmap by remember(base64) { mutableStateOf<ImageBitmap?>(null) }
                
                LaunchedEffect(base64) {
                    withContext(Dispatchers.IO) {
                        try {
                            val bytes = Base64.getDecoder().decode(base64.replace("\\s".toRegex(), ""))
                            bitmap = loadImageBitmap(bytes.inputStream())
                        } catch (e: Exception) {}
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { selectedFullScreenImage = null },
                    contentAlignment = Alignment.Center
                ) {
                    if (bitmap != null) {
                        Image(
                            bitmap = bitmap!!,
                            contentDescription = "Full Screen Image",
                            modifier = Modifier
                                .fillMaxSize(0.85f)
                                .clip(RoundedCornerShape(20.dp)) // 20dp corners
                                .border(1.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(20.dp))
                                .graphicsLayer {
                                    shadowElevation = 20f
                                    shape = RoundedCornerShape(20.dp)
                                    clip = true
                                },
                            contentScale = ContentScale.Fit
                        )
                    }
                }
            }
        }

        // Call Overlay (FaceTime style - Unified Style)
        AnimatedVisibility(
            visible = isCallActive,
            enter = fadeIn(tween(400)),
            exit = fadeOut(tween(400))
        ) {
            val uid = FirebaseClient.currentUid
            val isIStartedIt = activeCallData?.callerId == uid
            val isIncoming = callState == CallState.INCOMING
            
            // The person on the other end of the line (always show the peer)
            val peerImage = if (isIStartedIt) {
                selectedUser?.imageName ?: ""
            } else {
                DesktopEncryptionUtils.decrypt(activeCallData?.callerImage ?: "")
            }
            
            val peerName = if (isIStartedIt) {
                selectedUser?.name ?: "Contact"
            } else {
                DesktopEncryptionUtils.decrypt(activeCallData?.callerName ?: "")
            }
            
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.05f)) // Very subtle tint to match image viewer feel
            ) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(vertical = 80.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    // Peer Name & Status
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = peerName,
                            fontSize = 32.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isDark) Color.White else Color.Black
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = when (callState) {
                                CallState.INCOMING -> "Incoming call..."
                                CallState.OUTGOING -> "Calling..."
                                CallState.ONGOING -> {
                                    val mins = callTicks / 60
                                    val secs = callTicks % 60
                                    "${mins.toString().padStart(2, '0')}:${secs.toString().padStart(2, '0')}"
                                }
                                else -> ""
                            },
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium,
                            color = textColorSecondary
                        )
                    }

                    // Large Profile Image
                    Box(
                        modifier = Modifier
                            .size(240.dp)
                            .shadow(40.dp, CircleShape)
                            .border(4.dp, primaryColor.copy(alpha = 0.2f), CircleShape)
                    ) {
                        ProfileImage(peerImage, 240.dp)
                    }

                    // Controls
                    Row(
                        modifier = Modifier.padding(bottom = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(40.dp)
                    ) {
                        if (isIncoming) {
                            // Accept
                            FloatingActionButton(
                                onClick = { FirebaseClient.write("calls/${FirebaseClient.currentUid}/status", "accepted") },
                                containerColor = Color(0xFF34C759),
                                contentColor = Color.White,
                                shape = CircleShape,
                                modifier = Modifier.size(72.dp)
                            ) {
                                Icon(
                                    painter = painterResource("drawable/call.xml"),
                                    contentDescription = "Accept",
                                    modifier = Modifier.size(32.dp)
                                )
                            }
                            // Decline
                            FloatingActionButton(
                                onClick = { 
                                    FirebaseClient.delete("calls/${FirebaseClient.currentUid}")
                                    activeCallData?.let { data ->
                                        FirebaseClient.delete("calls/${data.callerId}")
                                    }
                                    callState = CallState.IDLE
                                    activeCallData = null
                                },
                                containerColor = Color(0xFFFF3B30),
                                contentColor = Color.White,
                                shape = CircleShape,
                                modifier = Modifier.size(72.dp)
                            ) {
                                Icon(
                                    painter = painterResource("drawable/call.xml"),
                                    contentDescription = "Decline",
                                    modifier = Modifier.size(32.dp).graphicsLayer(rotationZ = 135f)
                                )
                            }
                        } else {
                            // End Call
                            FloatingActionButton(
                                onClick = { 
                                    activeCallData?.let { data ->
                                        FirebaseClient.delete("calls/${data.receiverId}")
                                        FirebaseClient.delete("calls/${data.callerId}")
                                    }
                                    FirebaseClient.delete("calls/${FirebaseClient.currentUid}")
                                    callState = CallState.IDLE 
                                    activeCallData = null
                                },
                                containerColor = Color(0xFFFF3B30),
                                contentColor = Color.White,
                                shape = CircleShape,
                                modifier = Modifier.size(72.dp)
                            ) {
                                Icon(
                                    painter = painterResource("drawable/call.xml"),
                                    contentDescription = "End Call",
                                    modifier = Modifier.size(32.dp).graphicsLayer(rotationZ = 135f)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ChatPane(
    receiver: SnapUser, 
    messages: List<ChatMessage>, 
    textColor: Color, 
    surface: Color, 
    isDark: Boolean, 
    primaryColor: Color,
    secondaryColor: Color,
    onCall: () -> Unit,
    onImageClick: (String) -> Unit
) {
    var input by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val sentIdempotencyKeys = remember { mutableSetOf<String>() }
    
    val sendMessage = {
        if (input.isNotBlank() && input.trim().length <= 10_000) {
            val uid = FirebaseClient.currentUid
            if (uid != null) {
                val cid = if (uid < receiver.uid) "${uid}_${receiver.uid}" else "${receiver.uid}_$uid"
                val idempotencyKey = UUID.randomUUID().toString()
                sentIdempotencyKeys.add(idempotencyKey)
                val msg = ChatMessage(
                    UUID.randomUUID().toString(),
                    uid,
                    receiver.uid,
                    DesktopEncryptionUtils.encrypt(input.trim()),
                    System.currentTimeMillis(),
                    idempotencyKey
                )
                FirebaseClient.push("chats/$cid", msg) {}
                input = ""
            }
        }
    }

    LaunchedEffect(messages.size) { if (messages.isNotEmpty()) listState.animateScrollToItem(messages.size - 1) }

    Column(modifier = Modifier.fillMaxSize()) {
        // Modern Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp)
                .background(surface.copy(alpha = 0.8f))
                .drawBehind {
                    drawLine(textColor.copy(0.05f), Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
                },
            verticalAlignment = Alignment.CenterVertically
        ) {
            ProfileImage(receiver.imageName, 44.dp)
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        receiver.name,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = textColor
                    )
                    MonoLoader(
                        animation = MonoLoaderType.Shift,
                        color = textColor.copy(0.6f),
                        size = 16.dp,
                        speed = 1f
                    )
                }
                val isOnline = receiver.status.equals("Online", ignoreCase = true) && 
                              (System.currentTimeMillis() - receiver.lastSeen < 60000)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = if (isOnline) "Online" else "Offline",
                        fontSize = 12.sp,
                        color = if (isOnline) Color(0xFF34C759) else secondaryColor,
                        fontWeight = FontWeight.Medium
                    )
                    if (isOnline) {
                        MonoLoader(
                            animation = MonoLoaderType.Pulse,
                            color = Color(0xFF34C759),
                            size = 12.dp,
                            speed = 0.8f
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.weight(1f))
            IconButton(onClick = onCall) {
                Icon(
                    painter = painterResource("drawable/call.xml"),
                    contentDescription = "Call",
                    tint = primaryColor,
                    modifier = Modifier.size(24.dp)
                )
            }
        }

        // Messages Area
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(messages) { msg ->
                    val isMe = msg.senderId == FirebaseClient.currentUid
                    val decrypted = DesktopEncryptionUtils.decrypt(msg.message)
                    val isImage = decrypted.startsWith("img:")
                    
                    val bubbleShape = RoundedCornerShape(
                        topStart = 16.dp,
                        topEnd = 16.dp,
                        bottomStart = if (isMe) 16.dp else 4.dp,
                        bottomEnd = if (isMe) 4.dp else 16.dp
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = if (isMe) Arrangement.End else Arrangement.Start
                    ) {
                        Column(
                            modifier = Modifier
                                .widthIn(max = if (isImage) 300.dp else 520.dp)
                                .shadow(if (isMe) 2.dp else 0.dp, bubbleShape)
                                .clip(bubbleShape)
                                .background(
                                    if (isMe) primaryColor else (if (isDark) Color(0xFF2C2C2E) else Color(0xFFE9E9EB))
                                )
                                .then(if (!isImage) Modifier.padding(horizontal = 14.dp, vertical = 10.dp) else Modifier)
                        ) {
                            if (isImage) {
                                val base64Data = decrypted.substring(4)
                                var imageBitmap by remember(base64Data) { mutableStateOf<ImageBitmap?>(null) }
                                
                                LaunchedEffect(base64Data) {
                                    withContext(Dispatchers.IO) {
                                        try {
                                            val bytes = Base64.getDecoder().decode(base64Data.replace("\\s".toRegex(), ""))
                                            imageBitmap = loadImageBitmap(bytes.inputStream())
                                        } catch (e: Exception) {}
                                    }
                                }

                                if (imageBitmap != null) {
                                    Box(
                                        modifier = Modifier.clickable { onImageClick(base64Data) }
                                    ) {
                                        Image(
                                            bitmap = imageBitmap!!,
                                            contentDescription = "Image message",
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(max = 240.dp),
                                            contentScale = ContentScale.FillWidth
                                        )
                                        
                                        Row(
                                            modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Text(
                                                text = formatMessageTime(msg.timestamp),
                                                fontSize = 10.sp,
                                                color = Color.White.copy(alpha = 0.8f)
                                            )
                                            Icon(
                                                painter = painterResource("drawable/hd.xml"),
                                                contentDescription = "HD",
                                                tint = Color.White,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                } else {
                                    Box(
                                        modifier = Modifier.fillMaxWidth().height(150.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text("Loading image...", fontSize = 12.sp, color = if (isMe) Color.White.copy(0.7f) else secondaryColor)
                                    }
                                }
                            } else {
                                // Unified one-line style using AnnotatedString to prevent full-width bug
                                val timeColor = (if (isMe) Color.White else textColor).copy(alpha = 0.6f)
                                val annotatedMessage = buildAnnotatedString {
                                    append(decrypted)
                                    append("  ") // Space between text and time
                                    withStyle(SpanStyle(fontSize = 11.sp, color = timeColor)) {
                                        append(formatMessageTime(msg.timestamp))
                                    }
                                }
                                
                                Text(
                                    text = annotatedMessage,
                                    fontSize = 15.sp,
                                    lineHeight = 20.sp,
                                    color = if (isMe) Color.White else textColor
                                )
                            }
                        }
                    }
                }
            }
        }

        // Modern Input Bar
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = surface,
            tonalElevation = 8.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .background(if (isDark) Color(0xFF1C1C1E) else Color(0xFFF1F3F4), RoundedCornerShape(24.dp))
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    BasicTextField(
                        value = input,
                        onValueChange = { input = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .onPreviewKeyEvent {
                                if (it.key == Key.Enter && it.type == KeyEventType.KeyDown) {
                                    sendMessage()
                                    true
                                } else false
                            },
                        textStyle = TextStyle(fontSize = 15.sp, color = textColor),
                        cursorBrush = SolidColor(primaryColor),
                        decorationBox = { innerTextField ->
                            Box {
                                if (input.isEmpty()) {
                                    Text(
                                        "Write a message...", 
                                        color = secondaryColor.copy(0.6f), 
                                        fontSize = 15.sp
                                    )
                                }
                                innerTextField()
                            }
                        }
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                IconButton(
                    onClick = { sendMessage() },
                    modifier = Modifier
                        .size(44.dp)
                        .background(if (input.isNotBlank()) primaryColor else Color.Transparent, CircleShape)
                ) {
                    Icon(
                        painter = painterResource("drawable/send.xml"),
                        contentDescription = "Send",
                        modifier = Modifier.size(22.dp),
                        tint = if (input.isNotBlank()) Color.White else secondaryColor
                    )
                }
            }
        }
    }
}

fun formatMessageTime(timestamp: Long): String {
    val date = java.util.Date(timestamp)
    val sdf = java.text.SimpleDateFormat("HH:mm")
    return sdf.format(date)
}

@Composable
fun ProfileImage(path: String, size: androidx.compose.ui.unit.Dp) {
    var bitmap by remember(path) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(path) {
        if (path.isEmpty()) return@LaunchedEffect
        
        withContext(Dispatchers.IO) {
            try {
                // 1. Try Loading from Local Cache
                val cachedFile = LocalCacheManager.getCachedImage(path)
                if (cachedFile != null) {
                    try {
                        bitmap = loadImageBitmap(cachedFile.inputStream())
                        return@withContext
                    } catch (e: Exception) {
                        cachedFile.delete() // Corrupt cache
                    }
                }

                // 2. Load from Data URI or Network
                if (path.startsWith("data:image")) {
                    val bytes = Base64.getDecoder().decode(path.substringAfter("base64,").replace("\\s".toRegex(), ""))
                    LocalCacheManager.saveImageBytes(path, bytes)
                    bitmap = loadImageBitmap(bytes.inputStream())
                } else if (path.startsWith("http")) {
                    val highResUrl = if (path.contains("googleusercontent.com")) {
                        if (path.contains("=")) {
                            path.substringBeforeLast("=") + "=s512-c"
                        } else if (path.contains("/s96-c/")) {
                            path.replace("/s96-c/", "/s512-c/")
                        } else {
                            "$path=s512-c"
                        }
                    } else path
                    
                    val connection = URL(highResUrl).openConnection()
                    connection.connectTimeout = 5000
                    connection.readTimeout = 5000
                    val bytes = connection.getInputStream().readBytes()
                    LocalCacheManager.saveImageBytes(path, bytes)
                    bitmap = loadImageBitmap(bytes.inputStream())
                }
            } catch (e: Exception) {
                println("ProfileImage: Error loading/caching image: ${e.message}")
            }
        }
    }
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(if (isSystemInDarkTheme()) Color(0xFF3A3A3C) else Color(0xFFE5E5EA)),
        contentAlignment = Alignment.Center
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap!!,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.High
            )
        } else if (path.isNotEmpty() && !path.contains(":")) {
            Image(
                painter = painterResource(path),
                contentDescription = null,
                modifier = Modifier.fillMaxSize().padding(2.dp).clip(CircleShape),
                contentScale = ContentScale.Crop
            )
        } else {
            Text("👤", fontSize = (size.value * 0.4).sp, color = if (isSystemInDarkTheme()) Color.White else Color.Black)
        }
    }
}

fun parseUserMap(uid: String, map: Map<String, Any>): SnapUser = SnapUser(uid, map["name"] as? String ?: "Contact", map["status"] as? String ?: "Offline", (map["lastSeen"] as? Number)?.toLong() ?: 0L, map["lastMessage"] as? String ?: "", (map["lastMessageTime"] as? Number)?.toLong() ?: 0L, map["imageName"] as? String ?: "")

fun formatLastSeenShort(time: Long): String {
    val diff = System.currentTimeMillis() - time
    val min = diff / 60000
    val hr = min / 60
    return when {
        min < 1 -> "now"
        min < 60 -> "${min}m"
        hr < 24 -> "${hr}h"
        else -> "${hr / 24}d"
    }
}
