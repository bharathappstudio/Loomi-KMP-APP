package com.echo.loomi

import androidx.compose.ui.unit.Dp
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.togetherWith
import androidx.compose.animation.AnimatedContent
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.DeviceFontFamilyName
import android.content.Intent
import android.os.Bundle
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.lifecycleScope
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.pulltorefresh.*
import androidx.compose.runtime.*
import androidx.compose.runtime.rememberCoroutineScope
import androidx.core.content.edit
import android.widget.Toast
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.zIndex
import androidx.core.view.WindowCompat
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.text.format.DateUtils
import android.util.Base64
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.asImageBitmap
import coil.compose.AsyncImage
import androidx.compose.foundation.lazy.itemsIndexed
import coil.request.ImageRequest
import com.echo.loomi.ui.theme.LoomiTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URL
import java.net.HttpURLConnection
import android.util.Log
import android.os.Environment
import java.io.File
import java.util.concurrent.TimeUnit

import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource

class MainActivity : ComponentActivity() {

    private lateinit var googleAuthClient: GoogleAuthClient
    private lateinit var sosManager: SOSManager
    private var showSOSOverlay = mutableStateOf(false)
    private var supabaseProfileReference: DatabaseReference? = null
    private var supabaseProfileListener: ValueEventListener? = null
    private var lastSupabaseProfile: List<String>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        try {
            // Must be set before any other database usage
            FirebaseDatabase.getInstance("https://echo-loomi-app-default-rtdb.firebaseio.com/").setPersistenceEnabled(false)
        } catch (ignored: Exception) {}

        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        sosManager = SOSManager(this) {
            showSOSOverlay.value = true
        }
        sosManager.start()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }

        // --- AUTO-CLEANUP APK CACHE ---
        try {
            val apkFile = File(getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "update.apk")
            if (apkFile.exists()) {
                apkFile.delete()
                Log.d("Loomi_Cleanup", "Leftover update APK deleted from storage")
                Toast.makeText(this, "Old Update Removed", Toast.LENGTH_SHORT).show()
            }
        } catch (e: Exception) {
            Log.e("Loomi_Cleanup", "Failed to clear APK cache", e)
        }

        setContent {
            LoomiTheme {
            MinimalFont {
                val prefs = remember { getSharedPreferences("echo_prefs", MODE_PRIVATE) }
                LaunchedEffect(Unit) {
                    globalUserBlur.value = prefs.getFloat("user_blur", 20f).takeIf { it > 0f } ?: 20f
                }

                val sosActive = showSOSOverlay.value
                val callActive = isCallActiveGlobal.value
                val blurValue by animateDpAsState(
                    targetValue = if (sosActive || callActive) globalUserBlur.value.dp else 0.dp,
                    animationSpec = tween(500),
                    label = "sos_blur"
                )

                Box(modifier = Modifier.fillMaxSize().blur(blurValue)) {
                    LaunchedEffect(Unit) {
                        KeepAliveWorker.schedule(applicationContext)
                    }
                    SnapStyleScreen(
                        onLogout = {
                            val auth = FirebaseAuth.getInstance()
                            val uid = auth.currentUser?.uid

                            // 1. Stop SOS sensor immediately to prevent accidental triggers during logout
                            if (::sosManager.isInitialized) {
                                sosManager.stop()
                            }

                            // 2. Stop the background service immediately
                            val serviceIntent = Intent(this@MainActivity, MessageListenerService::class.java)
                            stopService(serviceIntent)

                            if (uid != null) {
                                val database = FirebaseDatabase.getInstance("https://echo-loomi-app-default-rtdb.firebaseio.com/").reference
                                // Only update status if user already exists to avoid ghost users
                                database.child("users").child(uid).child("name").get().addOnSuccessListener { s ->
                                    if (s.exists()) {
                                        database.child("users").child(uid).child("status").setValue("Offline")
                                        database.child("users").child(uid).child("lastSeen").setValue(ServerValue.TIMESTAMP)
                                    }
                                }
                            }
                            googleAuthClient.signOut()
                            getSharedPreferences("echo_prefs", MODE_PRIVATE).edit {
                                clear()
                                putBoolean("profile_done", false)
                            }

                            val intent = Intent(this@MainActivity, LoginActivity::class.java)
                            intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                            startActivity(intent)
                            finish()
                        },
                        onAddAccount = {
                            if (::sosManager.isInitialized) {
                                sosManager.stop()
                            }
                            googleAuthClient.signIn(forcePicker = true)
                        }
                    )
                }

                if (sosActive) {
                    SOSOverlay(
                        onTimeout = {
                            sosManager.uploadSOSData()
                            showSOSOverlay.value = false
                        }
                    )
                }

                CallOverlay()
                }
            }
        }

        try {
            // Disabled persistence to prevent ghost user loops and stale presence data
            FirebaseDatabase.getInstance("https://echo-loomi-app-default-rtdb.firebaseio.com/").setPersistenceEnabled(false)
        } catch (ignored: Exception) {}

        googleAuthClient = GoogleAuthClient(this) { success ->
            if (success) {
                getSharedPreferences("echo_prefs", MODE_PRIVATE).edit {
                    putBoolean("profile_done", true)
                }
                recreate()
            }
        }

        val auth = FirebaseAuth.getInstance()
        val prefs = getSharedPreferences("echo_prefs", MODE_PRIVATE)

        if (auth.currentUser == null) {
            val intent = Intent(this, LoginActivity::class.java)
            startActivity(intent)
            finish()
            return
        }

        FirebaseMessaging.getInstance().token.addOnCompleteListener { task ->
            if (task.isSuccessful) {
                val token = task.result
                val uid = auth.currentUser?.uid
                if (uid != null) {
                    LoomiAccounts.add(this, uid, auth.currentUser?.email)
                    val dbRef = FirebaseDatabase.getInstance("https://echo-loomi-app-default-rtdb.firebaseio.com/").reference
                    // Only update fcmToken if user exists in DB to avoid creating ghost users
                    dbRef.child("users").child(uid).child("name").get().addOnSuccessListener { s ->
                        if (s.exists()) {
                            dbRef.child("users").child(uid).child("fcmToken").setValue(token)
                        }
                    }
                }
            }
        }

        if (!prefs.getBoolean("profile_done", false)) {
            val db = FirebaseDatabase.getInstance("https://echo-loomi-app-default-rtdb.firebaseio.com/").reference
            db.child("users").child(auth.currentUser!!.uid).get()
                .addOnSuccessListener { snapshot ->
                    if (snapshot.exists() && snapshot.hasChild("name") && snapshot.hasChild("imageName")) {
                        prefs.edit { putBoolean("profile_done", true) }
                        startMainServices()
                    } else {
                        val intent = Intent(this, WelcomeActivity::class.java)
                        startActivity(intent)
                        finish()
                    }
                }
                .addOnFailureListener {
                    val intent = Intent(this, WelcomeActivity::class.java)
                    startActivity(intent)
                    finish()
                }
        } else {
            startMainServices()
        }
    }

    private fun startMainServices() {
        observeSupabaseProfile()
        NotificationHelper.createNotificationChannel(this)
        // Android 13 and newer: the user must allow notifications
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 101)
        }
        val serviceIntent = Intent(this, MessageListenerService::class.java)
        startService(serviceIntent)
        KeepAliveWorker.schedule(this)
        SecurityWorker.schedule(this)
    }

    private fun observeSupabaseProfile() {
        val user = FirebaseAuth.getInstance().currentUser ?: return
        if (BuildConfig.SUPABASE_PUBLISHABLE_KEY.isBlank()) {
            Log.w("SupabaseProfileSync", "Profile sync disabled: configure LOOMI_SUPABASE_PUBLISHABLE_KEY")
            return
        }
        if (supabaseProfileListener != null) return

        val reference = FirebaseDatabase.getInstance("https://echo-loomi-app-default-rtdb.firebaseio.com/")
            .reference.child("users").child(user.uid)
        val listener = object : ValueEventListener {
            override fun onDataChange(profile: DataSnapshot) {
                if (!profile.exists()) return
                val name = profile.child("name").getValue(String::class.java) ?: user.displayName.orEmpty()
                val email = profile.child("email").getValue(String::class.java) ?: user.email.orEmpty()
                val photo = profile.child("imageName").getValue(String::class.java)
                    ?: user.photoUrl?.toString().orEmpty()
                val fcmId = profile.child("fcmToken").getValue(String::class.java).orEmpty()
                val current = listOf(name, email, photo, fcmId)
                if (current == lastSupabaseProfile) return
                lastSupabaseProfile = current
                syncSupabaseProfile(user.uid, name, email, photo, fcmId)
            }

            override fun onCancelled(error: DatabaseError) {
                Log.e("SupabaseProfileSync", "Profile listener failed", error.toException())
            }
        }
        supabaseProfileReference = reference
        supabaseProfileListener = listener
        reference.addValueEventListener(listener)
    }

    private fun syncSupabaseProfile(
        uid: String,
        name: String,
        email: String,
        photo: String,
        fcmId: String
    ) {
        val user = FirebaseAuth.getInstance().currentUser ?: return
        user.getIdToken(false)
            .addOnSuccessListener { tokenResult ->
                val token = tokenResult.token
                if (token.isNullOrBlank()) {
                    Log.e("SupabaseProfileSync", "Firebase did not provide an ID token")
                    return@addOnSuccessListener
                }
                lifecycleScope.launch {
                    try {
                        SupabaseProfileSync.upsert(
                            firebaseUid = uid,
                            name = name,
                            email = email,
                            photoUrl = photo,
                            firebaseIdToken = token,
                            fcmId = fcmId
                        )
                    } catch (e: Exception) {
                        Log.e("SupabaseProfileSync", "Could not sync user profile", e)
                    }
                }
            }
            .addOnFailureListener { error ->
                Log.e("SupabaseProfileSync", "Could not get Firebase ID token", error)
            }
    }

    override fun onDestroy() {
        supabaseProfileListener?.let { listener ->
            supabaseProfileReference?.removeEventListener(listener)
        }
        supabaseProfileListener = null
        supabaseProfileReference = null
        super.onDestroy()
        if (::sosManager.isInitialized) {
            sosManager.stop()
        }
    }
}

@Immutable
data class SnapUser(
    val uid: String,
    val name: String,
    val email: String = "",
    val status: String = "Offline",
    val lastSeen: Long = 0,
    val lastMessage: String = "",
    val lastMessageTime: Long = 0,
    val isPinned: Boolean = false,
    val imageName: String
)

// ---- Local cache for the chat list: shows instantly on next launch while Firebase
//      loads fresh data in the background, then silently replaces it when it's ready. ----
private const val USERS_CACHE_KEY = "cached_users_list"

private fun SnapUser.toCacheJson(): JSONObject = JSONObject().apply {
    put("uid", uid)
    put("name", name)
    put("email", email)
    put("status", status)
    put("lastSeen", lastSeen)
    put("lastMessage", lastMessage)
    put("lastMessageTime", lastMessageTime)
    put("isPinned", isPinned)
    put("imageName", imageName)
}

private fun saveCachedUsers(context: android.content.Context, users: List<SnapUser>) {
    try {
        val array = org.json.JSONArray()
        users.forEach { array.put(it.toCacheJson()) }
        context.getSharedPreferences("echo_prefs", android.content.Context.MODE_PRIVATE)
            .edit { putString(USERS_CACHE_KEY, array.toString()) }
    } catch (ignored: Exception) {}
}

private fun loadCachedUsers(context: android.content.Context): List<SnapUser> {
    return try {
        val raw = context.getSharedPreferences("echo_prefs", android.content.Context.MODE_PRIVATE)
            .getString(USERS_CACHE_KEY, null) ?: return emptyList()
        val array = org.json.JSONArray(raw)
        (0 until array.length()).map { i ->
            val o = array.getJSONObject(i)
            SnapUser(
                uid = o.optString("uid"),
                name = o.optString("name"),
                email = o.optString("email"),
                status = o.optString("status", "Offline"),
                lastSeen = o.optLong("lastSeen"),
                lastMessage = o.optString("lastMessage"),
                lastMessageTime = o.optLong("lastMessageTime"),
                isPinned = o.optBoolean("isPinned"),
                imageName = o.optString("imageName")
            )
        }
    } catch (e: Exception) {
        emptyList()
    }
}

data class Story(
    val id: String = "",
    val uid: String = "",
    val image: String = "", // Base64
    val songId: Long = 0,
    val songName: String = "",
    val timestamp: Long = 0,
    var userName: String = "",
    var userProfileImage: String = ""
)

fun formatLastSeen(lastSeen: Long): String {
    if (lastSeen <= 0) return "Never"
    val now = System.currentTimeMillis()
    val diff = now - lastSeen
    val minutes = TimeUnit.MILLISECONDS.toMinutes(diff)
    val hours = TimeUnit.MILLISECONDS.toHours(diff)
    val days = TimeUnit.MILLISECONDS.toDays(diff)
    return when {
        minutes < 1 -> "Just now"
        minutes < 60 -> "${minutes}m ago"
        hours < 24 -> "${hours}h ago"
        else -> "${days}d ago"
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SnapStyleScreen(onLogout: () -> Unit, onAddAccount: () -> Unit) {
    val pagerState = rememberPagerState(initialPage = 1) { 2 }
    val scope = rememberCoroutineScope()
    var isShortsVisible by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxSize()) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            userScrollEnabled = false,
            beyondViewportPageCount = 1
        ) { page ->
            when (page) {
                0 -> CameraScreen(
                    isActive = pagerState.currentPage == 0,
                    onBack = {
                        scope.launch {
                            pagerState.animateScrollToPage(1)
                        }
                    }
                )
                1 -> MainContent(
                    onLogout = onLogout,
                    onAddAccount = onAddAccount,
                    onCameraClick = {
                        scope.launch {
                            pagerState.animateScrollToPage(0)
                        }
                    },
                    onShortsClick = { if (!MusicPlayer.visible) MusicPlayer.toggle() }
                )
            }
        }

    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MainContent(
    onLogout: () -> Unit,
    onAddAccount: () -> Unit,
    onCameraClick: () -> Unit,
    onShortsClick: () -> Unit
) {
    RerollAvatarShapeOnOpen()
    val isDark = isSystemInDarkTheme()
    val context = LocalContext.current
    // Seed instantly from the local cache so the chat list isn't blank while Firebase loads.
    val usersList = remember { mutableStateListOf<SnapUser>().apply { addAll(loadCachedUsers(context)) } }
    val storiesList = remember { mutableStateListOf<Story>() }
    var selectedStoryForSheet by remember { mutableStateOf<Story?>(null) }
    var longPressedUser by remember { mutableStateOf<SnapUser?>(null) }
    // true while the pin/block/report menu is open (false = it is playing its exit animation)
    var userMenuOpen by remember { mutableStateOf(false) }
    var viewerUser by remember { mutableStateOf<SnapUser?>(null) }
    var viewerOpen by remember { mutableStateOf(false) }
    val pullRefreshState = rememberPullToRefreshState()
    var isStoryReadyToShow by remember { mutableStateOf(false) }

    LaunchedEffect(selectedStoryForSheet) {
        if (selectedStoryForSheet != null) {
            delay(150)
            isStoryReadyToShow = true
        } else {
            isStoryReadyToShow = false
        }
    }
    val songUrlCache = remember { mutableStateMapOf<Long, String>() }

    var isSearchVisible by remember { mutableStateOf(false) }
    var isStoriesVisible by remember { mutableStateOf(false) }
    var isOffline by remember { mutableStateOf(false) }
    var animatingUserUid by remember { mutableStateOf<String?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    val focusRequester = remember { FocusRequester() }

    val isKeyboardVisible = WindowInsets.isImeVisible
    var wasKeyboardOpened by remember { mutableStateOf(false) }

    val scope = rememberCoroutineScope()
    var isRefreshing by remember { mutableStateOf(false) }

    BackHandler(enabled = selectedStoryForSheet != null || isSearchVisible || isStoriesVisible || longPressedUser != null || viewerUser != null) {
        when {
            selectedStoryForSheet != null -> selectedStoryForSheet = null
            viewerUser != null -> viewerOpen = false
            longPressedUser != null -> userMenuOpen = false
            isSearchVisible -> isSearchVisible = false
            isStoriesVisible -> isStoriesVisible = false
        }
    }

    LaunchedEffect(isKeyboardVisible) {
        if (isKeyboardVisible) {
            wasKeyboardOpened = true
        } else if (wasKeyboardOpened && isSearchVisible) {
            isSearchVisible = false
            wasKeyboardOpened = false
        }
    }

    LaunchedEffect(isSearchVisible) {
        if (!isSearchVisible) {
            wasKeyboardOpened = false
            searchQuery = ""
        }
    }

    val animProgress by animateFloatAsState(
        targetValue = if (isSearchVisible) 1f else 0f,
        animationSpec = tween(200, easing = LinearOutSlowInEasing),
        label = "search_anim"
    )

    val pinnedPrefs = remember { context.getSharedPreferences("pinned_users", android.content.Context.MODE_PRIVATE) }
    var pinnedUids by remember { mutableStateOf(pinnedPrefs.getStringSet("uids", emptySet()) ?: emptySet()) }

    val filteredUsersList = remember {
        derivedStateOf {
            val list = if (searchQuery.isEmpty()) {
                usersList.toList()
            } else {
                usersList.filter { it.name.contains(searchQuery, ignoreCase = true) }
            }
            list.map { it.copy(isPinned = pinnedUids.contains(it.uid)) }
                .sortedWith(
                    compareByDescending<SnapUser> { it.isPinned }
                        .thenByDescending { it.lastMessageTime }
                        .thenByDescending { it.status == "Online" }
                )
        }
    }

    val blurProgress by animateFloatAsState(
        targetValue = if (selectedStoryForSheet != null || userMenuOpen || viewerOpen) 1f else 0f,
        animationSpec = tween(600, easing = FastOutSlowInEasing),
        label = "sheet_blur"
    )

    LaunchedEffect(isOffline) {
        // Offline logic removed
    }

    val currentUser = FirebaseAuth.getInstance().currentUser
    var currentUserImage by remember { mutableStateOf("") }
    var currentUserName by remember { mutableStateOf(currentUser?.displayName ?: "User") }
    var isLoadingProfile by remember { mutableStateOf(true) }

    val googleColors = listOf(
        Color(0xFF8AB4F8), Color(0xFFF28B82), Color(0xFFFDD663),
        Color(0xFF81C995), Color(0xFF669DF6)
    )
    var colorIndex1 by remember { mutableIntStateOf(0) }
    var colorIndex2 by remember { mutableIntStateOf(1) }
    var colorIndex3 by remember { mutableIntStateOf(2) }

    LaunchedEffect(currentUserImage) {
        if (currentUserImage.isNotEmpty()) {
            delay(3000) // Slower loading logic (3 seconds)
            isLoadingProfile = false
        }
    }

    LaunchedEffect(Unit) {
        delay(6000) // Fallback timeout extended
        if (isLoadingProfile) isLoadingProfile = false
    }

    LaunchedEffect(Unit) {
        while (true) {
            delay(1500) // Slower color transition (1.5s)
            colorIndex1 = (colorIndex1 + 1) % googleColors.size
            colorIndex2 = (colorIndex2 + 1) % googleColors.size
            colorIndex3 = (colorIndex3 + 1) % googleColors.size
        }
    }

    val c1 by animateColorAsState(googleColors[colorIndex1], tween(600), label = "c1")
    val c2 by animateColorAsState(googleColors[colorIndex2], tween(600), label = "c2")
    val c3 by animateColorAsState(googleColors[colorIndex3], tween(600), label = "c3")

    // --- Dynamic System Bars Support ---
    val view = androidx.compose.ui.platform.LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (context as androidx.activity.ComponentActivity).window
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = !isDark
            insetsController.isAppearanceLightNavigationBars = !isDark
        }
    }

    LaunchedEffect(Unit) {
        val database = FirebaseDatabase.getInstance("https://echo-loomi-app-default-rtdb.firebaseio.com/").reference
        val uid = currentUser?.uid ?: return@LaunchedEffect

        database.child("users").child(uid).addValueEventListener(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (!snapshot.exists() || !snapshot.hasChild("name")) {
                    // If it's a ghost user (exists but no name), remove it to clean up DB
                    if (snapshot.exists()) {
                        snapshot.ref.removeValue()
                    }
                    onLogout()
                } else {
                    val name = snapshot.child("name").getValue(String::class.java) ?: ""
                    if (name.isNotEmpty()) {
                        currentUserName = name
                    }
                }
            }
            override fun onCancelled(error: DatabaseError) {}
        })

        val connectedRef = database.child(".info/connected")

        connectedRef.addValueEventListener(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val connected = snapshot.getValue(Boolean::class.java) ?: false
                isOffline = !connected

                if (connected) {
                    // Check if user exists in database before setting online status
                    database.child("users").child(uid).child("name").get().addOnSuccessListener { userSnapshot ->
                        if (userSnapshot.exists()) {
                            // Firebase special logic: marks user Offline automatically if they lose connection
                            val statusRef = database.child("users").child(uid).child("status")
                            val lastSeenRef = database.child("users").child(uid).child("lastSeen")

                            statusRef.onDisconnect().setValue("Offline")
                            lastSeenRef.onDisconnect().setValue(ServerValue.TIMESTAMP)

                            // Mark as Online now that we are connected
                            statusRef.setValue("Online")
                        }
                    }
                }
            }
            override fun onCancelled(error: DatabaseError) {}
        })

        database.child("users").child(uid).child("imageName")
            .addValueEventListener(object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    currentUserImage = snapshot.getValue(String::class.java) ?: ""
                }
                override fun onCancelled(error: DatabaseError) {}
            })

        database.child("users").addValueEventListener(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                usersList.clear()
                for (userSnapshot in snapshot.children) {
                    val otherUid = userSnapshot.child("uid").getValue(String::class.java) ?: ""
                    if (otherUid != uid) {
                        val name = userSnapshot.child("name").getValue(String::class.java) ?: "Unknown"
                        val email = userSnapshot.child("email").getValue(String::class.java) ?: ""
                        val imageName = userSnapshot.child("imageName").getValue(String::class.java) ?: ""
                        val status = userSnapshot.child("status").getValue(String::class.java) ?: "Offline"
                        val lastSeen = userSnapshot.child("lastSeen").getValue(Long::class.java) ?: 0L
                        val user = SnapUser(otherUid, name, email, status, lastSeen, imageName = imageName)
                        usersList.add(user)

                        val chatId = if (uid < otherUid) "${uid}_$otherUid" else "${otherUid}_$uid"
                        database.child("chats").child(chatId).limitToLast(1)
                            .addValueEventListener(object : ValueEventListener {
                                override fun onDataChange(chatSnapshot: DataSnapshot) {
                                    if (chatSnapshot.exists()) {
                                        val lastMsgObj = chatSnapshot.children.firstOrNull()
                                        val lastMsgText = lastMsgObj?.child("message")?.getValue(String::class.java) ?: ""
                                        val lastMsgTime = lastMsgObj?.child("timestamp")?.getValue(Long::class.java) ?: 0L
                                        val index = usersList.indexOfFirst { it.uid == otherUid }
                                        if (index != -1) {
                                            usersList[index] = usersList[index].copy(lastMessage = lastMsgText, lastMessageTime = lastMsgTime)
                                            saveCachedUsers(context, usersList)
                                        }
                                    }
                                }
                                override fun onCancelled(error: DatabaseError) {}
                            })
                    }
                }
                usersList.sortWith(compareByDescending<SnapUser> { it.lastMessageTime }.thenByDescending { it.status == "Online" })
                saveCachedUsers(context, usersList)
            }
            override fun onCancelled(error: DatabaseError) {}
        })

        // Fetch Stories for Top Row
        database.child("stories").addValueEventListener(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val currentTime = System.currentTimeMillis()
                val twentyFourHoursAgo = currentTime - TimeUnit.HOURS.toMillis(24)
                val newStoriesList = mutableListOf<Story>()

                for (child in snapshot.children) {
                    val story = child.getValue(Story::class.java)
                    if (story != null) {
                        // Protocol: Only keep stories less than 24 hours old
                        if (story.timestamp > twentyFourHoursAgo || story.timestamp == 0L) {
                            newStoriesList.add(story)
                        } else {
                            // Auto delete expired story from database
                            child.ref.removeValue()
                        }
                    }
                }

                // Get only the most recent story per user
                val uniqueStories = newStoriesList.groupBy { it.uid }
                    .map { it.value.maxBy { s -> s.timestamp } }
                    .sortedByDescending { it.timestamp }

                // Clear and add with user details
                storiesList.clear()
                uniqueStories.forEach { story ->
                    database.child("users").child(story.uid).addListenerForSingleValueEvent(object : ValueEventListener {
                        override fun onDataChange(userSnapshot: DataSnapshot) {
                            val userName = userSnapshot.child("name").getValue(String::class.java) ?: "Unknown"
                            val userProfileImage = userSnapshot.child("imageName").getValue(String::class.java) ?: ""

                            val updatedStory = story.copy(userName = userName, userProfileImage = userProfileImage)
                            val index = storiesList.indexOfFirst { it.uid == story.uid }
                            if (index != -1) {
                                storiesList[index] = updatedStory
                            } else {
                                storiesList.add(updatedStory)
                                storiesList.sortByDescending { it.timestamp }
                            }

                            // Pre-fetch song URL for faster play
                            if (story.songId != 0L && !songUrlCache.containsKey(story.songId)) {
                                scope.launch(Dispatchers.IO) {
                                    try {
                                        val url = URL("https://itunes.apple.com/lookup?id=${story.songId}")
                                        val connection = url.openConnection() as HttpURLConnection
                                        val response = connection.inputStream.bufferedReader().use { it.readText() }
                                        val json = JSONObject(response)
                                        val results = json.getJSONArray("results")
                                        if (results.length() > 0) {
                                            val pUrl = results.getJSONObject(0).optString("previewUrl")
                                            if (pUrl.isNotEmpty()) {
                                                songUrlCache[story.songId] = pUrl
                                            }
                                        }
                                    } catch (e: Exception) {
                                        Log.e("PreFetch", "Failed to pre-fetch song", e)
                                    }
                                }
                            }
                        }
                        override fun onCancelled(error: DatabaseError) {}
                    })
                }
            }
            override fun onCancelled(error: DatabaseError) {}
        })
    }

    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = {
            isRefreshing = true
            scope.launch {
                val database = FirebaseDatabase.getInstance("https://echo-loomi-app-default-rtdb.firebaseio.com/").reference
                val uid = currentUser?.uid ?: return@launch

                // Force reload current user's data
                database.child("users").child(uid).get().addOnSuccessListener { snapshot ->
                    if (snapshot.exists()) {
                        currentUserImage = snapshot.child("imageName").getValue(String::class.java) ?: ""
                    }
                }

                // Wait a bit for visuals
                delay(1500)
                isRefreshing = false
            }
        },
        modifier = Modifier.fillMaxSize(),
        state = pullRefreshState,
        indicator = {
            PullToRefreshDefaults.Indicator(
                state = pullRefreshState,
                isRefreshing = isRefreshing,
                modifier = Modifier.padding(top = 80.dp).align(Alignment.TopCenter)
            )
        }
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .blur(androidx.compose.ui.unit.lerp(0.dp, globalUserBlur.value.dp, blurProgress))
            ) {
                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    containerColor = MaterialTheme.colorScheme.background,
                    topBar = {
                        Column(
                            modifier = Modifier
                                .statusBarsPadding()
                                .fillMaxWidth()
                                .background(Color.Transparent)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(50.dp)
                                        .align(Alignment.CenterStart)
                                        .autoShape(5)
                                        .background(if (isDark) Color.White else MaterialTheme.colorScheme.primaryContainer)
                                        .combinedClickable(
                                            onClick = {
                                                context.startActivity(
                                                    Intent(
                                                        context,
                                                        WelcomeActivity::class.java
                                                    )
                                                )
                                            },
                                            onLongClick = onAddAccount
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    AnimatedContent(
                                        targetState = isLoadingProfile,
                                        transitionSpec = {
                                            (fadeIn(tween(600)) + scaleIn(initialScale = 0.8f))
                                                .togetherWith(fadeOut(tween(600)))
                                        },
                                        label = "profile_transition"
                                    ) { loading ->
                                        if (loading) {
                                            LoadingIndicator(
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                                                    .drawWithContent {
                                                        drawContent()
                                                        drawRect(
                                                            brush = Brush.linearGradient(
                                                                listOf(
                                                                    c1,
                                                                    c2,
                                                                    c3
                                                                )
                                                            ),
                                                            blendMode = BlendMode.SrcAtop
                                                        )
                                                    },
                                                color = Color.White
                                            )
                                        } else {
                                            val profileRequest = remember(currentUserImage) {
                                                val data: Any =
                                                    if (currentUserImage.startsWith("data:image")) {
                                                        try {
                                                            val base64Data =
                                                                currentUserImage.substringAfter("base64,")
                                                            Base64.decode(base64Data, Base64.DEFAULT)
                                                        } catch (e: Exception) {
                                                            currentUserImage
                                                        }
                                                    } else if (currentUserImage.startsWith("http")) {
                                                        currentUserImage
                                                    } else if (currentUserImage.isNotEmpty()) {
                                                        "file:///android_asset/$currentUserImage"
                                                    } else {
                                                        R.drawable.logo // Default placeholder
                                                    }

                                                ImageRequest.Builder(context)
                                                    .data(data)
                                                    .crossfade(true)
                                                    .size(coil.size.Size.ORIGINAL)
                                                    .build()
                                            }
                                            AsyncImage(
                                                model = profileRequest,
                                                contentDescription = "Profile",
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .padding(2.5.dp) // Ring effect
                                                    .autoShape(5),
                                                contentScale = ContentScale.Crop,
                                                error = painterResource(R.drawable.logo)
                                            )
                                        }
                                    }
                                }

                                Box(
                                    modifier = Modifier.align(Alignment.Center)
                                        .clickable {
                                            context.startActivity(
                                                Intent(
                                                    context,
                                                    Setting::class.java
                                                )
                                            )
                                        }
                                ) {
                                    Image(
                                        painter = painterResource(id = R.drawable.logo),
                                        contentDescription = "Logo",
                                        modifier = Modifier.height(30.dp),
                                        contentScale = ContentScale.Fit,
                                        colorFilter = ColorFilter.tint(if (isDark) Color.White else MaterialTheme.colorScheme.onSurface)
                                    )
                                }

                                Row(
                                    modifier = Modifier.align(Alignment.CenterEnd),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    IconButton(
                                        onClick = {
                                            context.startActivity(
                                                Intent(
                                                    context,
                                                    Setting::class.java
                                                )
                                            )
                                        },
                                        modifier = Modifier.size(35.dp).clip(CircleShape).background(
                                            if (isDark) Color.White else Color(0xFFFFECB3).copy(
                                                alpha = 0.5f
                                            ), CircleShape
                                        )
                                    ) {
                                        Icon(
                                            painter = painterResource(id = R.drawable.setting_4),
                                            contentDescription = "Settings",
                                            modifier = Modifier.size(20.dp),
                                            tint = Color.Black
                                        )
                                    }
                                }
                            }

                            AnimatedVisibility(
                                visible = isSearchVisible,
                                enter = fadeIn(animationSpec = tween(100)) + expandVertically(),
                                exit = fadeOut(animationSpec = tween(100)) + shrinkVertically()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 8.dp)
                                        .height(54.dp)
                                        .clip(RoundedCornerShape(60.dp))
                                        .background(
                                            MaterialTheme.colorScheme.surfaceVariant.copy(
                                                alpha = 0.5f
                                            )
                                        )
                                        .border(
                                            1.dp,
                                            MaterialTheme.colorScheme.outlineVariant,
                                            RoundedCornerShape(600.dp)
                                        )
                                        .padding(horizontal = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(30.dp)
                                            .clickable { isSearchVisible = false },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            painter = painterResource(id = R.drawable.search),
                                            contentDescription = null,
                                            modifier = Modifier.size(22.dp),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }

                                    AnimatedVisibility(
                                        visible = animProgress > 0.5f,
                                        enter = fadeIn(animationSpec = tween(400)) + expandHorizontally(),
                                        exit = fadeOut(animationSpec = tween(300)) + shrinkHorizontally(),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        LaunchedEffect(Unit) {
                                            focusRequester.requestFocus()
                                        }
                                        TextField(
                                            value = searchQuery,
                                            onValueChange = { searchQuery = it },
                                            modifier = Modifier.focusRequester(focusRequester),
                                            placeholder = {
                                                Text(
                                                    "Search friends...",
                                                    color = MaterialTheme.colorScheme.onSurface.copy(
                                                        0.4f
                                                    ),
                                                    style = MaterialTheme.typography.bodyLarge
                                                )
                                            },
                                            colors = TextFieldDefaults.colors(
                                                focusedContainerColor = Color.Transparent,
                                                unfocusedContainerColor = Color.Transparent,
                                                disabledContainerColor = Color.Transparent,
                                                focusedIndicatorColor = Color.Transparent,
                                                unfocusedIndicatorColor = Color.Transparent,
                                                cursorColor = MaterialTheme.colorScheme.onSurface
                                            ),
                                            singleLine = true,
                                            textStyle = androidx.compose.ui.text.TextStyle(
                                                fontSize = 16.sp,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    }
                ) { padding ->
                    Box(modifier = Modifier.padding(padding).fillMaxSize()) {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = 100.dp)
                        ) {
                            // Stories Row at the Top
                            item {
                                AnimatedVisibility(
                                    visible = isStoriesVisible,
                                    enter = fadeIn(animationSpec = tween(300)) + expandVertically(),
                                    exit = fadeOut(animationSpec = tween(300)) + shrinkVertically()
                                ) {
                                    Column {
                                        if (storiesList.isNotEmpty()) {
                                            LazyRow(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(vertical = 12.dp),
                                                contentPadding = PaddingValues(horizontal = 16.dp),
                                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                                            ) {
                                                itemsIndexed(storiesList, key = { _, s -> s.id }) { index, story ->
                                                    Column(
                                                        horizontalAlignment = Alignment.CenterHorizontally,
                                                        modifier = Modifier.clickable {
                                                            selectedStoryForSheet = story
                                                        }
                                                    ) {
                                                        Box(
                                                            modifier = Modifier
                                                                .size(68.dp)
                                                                .clip(cloverShape())
                                                                .background(
                                                                    Color.Gray.copy(
                                                                        alpha = 0.1f
                                                                    )
                                                                )
                                                        ) {
                                                            val storyBitmap = remember(story.image) {
                                                                try {
                                                                    val imageBytes = Base64.decode(story.image, Base64.DEFAULT)
                                                                    BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size)
                                                                } catch (e: Throwable) {
                                                                    null
                                                                }
                                                            }
                                                            if (storyBitmap != null) {
                                                                Image(
                                                                    bitmap = storyBitmap.asImageBitmap(),
                                                                    contentDescription = null,
                                                                    modifier = Modifier.fillMaxSize(),
                                                                    contentScale = ContentScale.Crop
                                                                )
                                                            } else if (story.userProfileImage.isNotEmpty()) {
                                                                AsyncImage(
                                                                    model = story.userProfileImage,
                                                                    contentDescription = null,
                                                                    modifier = Modifier.fillMaxSize(),
                                                                    contentScale = ContentScale.Crop
                                                                )
                                                            }
                                                        }
                                                        Spacer(modifier = Modifier.height(4.dp))
                                                        Text(
                                                            text = story.userName.split(" ")
                                                                .firstOrNull() ?: "",
                                                            fontSize = 11.sp,
                                                            fontWeight = FontWeight.Medium,
                                                            color = MaterialTheme.colorScheme.onSurface.copy(
                                                                alpha = 0.7f
                                                            )
                                                        )
                                                    }
                                                }
                                            }
                                            HorizontalDivider(
                                                modifier = Modifier.fillMaxWidth()
                                                    .padding(horizontal = 16.dp),
                                                thickness = 1.dp,
                                                color = if (isDark) Color.White.copy(alpha = 0.15f) else MaterialTheme.colorScheme.onSurface.copy(
                                                    alpha = 0.08f
                                                )
                                            )
                                        }
                                    }
                                }
                            }

                            items(items = filteredUsersList.value, key = { it.uid }) { user ->
                                SnapChatItem(
                                    user = user,
                                    isAnimating = animatingUserUid == user.uid,
                                    onClick = {
                                        val intent =
                                            Intent(context, MessageActivity::class.java).apply {
                                                putExtra("receiverUid", user.uid)
                                                putExtra("receiverName", user.name)
                                                putExtra("receiverImage", user.imageName)
                                            }
                                        context.startActivity(intent)
                                    }, onAvatarClick = {
                                        viewerUser = user
                                        viewerOpen = true
                                    }, onLongClick = {
                                        longPressedUser = user
                                        userMenuOpen = true
                                    })
                            }
                        }
                    }
                }

                // ---------- Smaller Fixed Modern Bottom Nav Bar ----------
                AppBottomNavBar(
                    onCameraClick = onCameraClick,
                    onSearchClick = {
                        isSearchVisible = !isSearchVisible
                        if (isSearchVisible) isStoriesVisible = false
                    },
                    onShortsClick = onShortsClick,
                    onStoryClick = {
                        isStoriesVisible = !isStoriesVisible
                        if (isStoriesVisible) isSearchVisible = false
                    },
                    isSearchActive = isSearchVisible,
                    isStoryActive = isStoriesVisible,
                    modifier = Modifier.align(Alignment.BottomCenter)
                )
                MusicHost()
            }

            if (selectedStoryForSheet != null && isStoryReadyToShow) {
                BackHandler(enabled = true) {
                    selectedStoryForSheet = null
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .zIndex(100f)
                        // phones older than Android 12 cannot blur: dim instead
                        .background(
                            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) Color.Black.copy(alpha = 0.6f)
                            else Color.Transparent
                        )
                        .clickable { selectedStoryForSheet = null }
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.share_musik),
                        contentDescription = "Like",
                        modifier = Modifier
                            .size(320.dp)
                            .padding(top = 70.dp)
                            .align(Alignment.TopCenter),
                        contentScale = ContentScale.Fit
                    )

                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(bottom = 16.dp)
                            .clickable(enabled = false, onClick = {})
                    ) {
                        StoryCrate(
                            stories = storiesList,
                            sleeveSize = 220.dp
                        )
                    }
                }
            }

            if (viewerUser != null) {
                ProfileViewer(
                    user = viewerUser!!,
                    visible = viewerOpen,
                    onDismiss = { viewerOpen = false },
                    onExited = { if (!viewerOpen) viewerUser = null }
                )
            }

            if (longPressedUser != null) {
                UserActionOverlay(
                    user = longPressedUser!!,
                    visible = userMenuOpen,
                    onPinToggle = { user ->
                        val newPinned = if (pinnedUids.contains(user.uid)) {
                            pinnedUids - user.uid
                        } else {
                            pinnedUids + user.uid
                        }
                        pinnedUids = newPinned
                        pinnedPrefs.edit().putStringSet("uids", newPinned).apply()
                    },
                    onBlock = { user ->
                        scope.launch {
                            animatingUserUid = user.uid
                            delay(1000)
                            animatingUserUid = null
                        }
                    },
                    onDismiss = { userMenuOpen = false },
                    onExited = { if (!userMenuOpen) longPressedUser = null }
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SnapChatItem(user: SnapUser, onClick: () -> Unit, onLongClick: () -> Unit, isAnimating: Boolean = false, onAvatarClick: () -> Unit = {}) {
    val isDark = isSystemInDarkTheme()

    val scale = remember { Animatable(1f) }
    val rotation = remember { Animatable(0f) }

    LaunchedEffect(isAnimating) {
        if (isAnimating) {
            launch {
                scale.animateTo(0.85f, spring(dampingRatio = Spring.DampingRatioHighBouncy, stiffness = Spring.StiffnessLow))
                scale.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium))
            }
            launch {
                rotation.animateTo(3f, spring(dampingRatio = Spring.DampingRatioHighBouncy))
                rotation.animateTo(-3f, spring(dampingRatio = Spring.DampingRatioHighBouncy))
                rotation.animateTo(0f, spring(dampingRatio = Spring.DampingRatioMediumBouncy))
            }
        }
    }

    Row(modifier = Modifier
        .fillMaxWidth()
        .graphicsLayer {
            scaleX = scale.value
            scaleY = scale.value
            rotationZ = rotation.value
        }
        .combinedClickable(onClick = onClick, onLongClick = onLongClick)
        .drawBehind {
            val strokeWidth = 1.dp.toPx()
            val y = size.height - strokeWidth / 2
            drawLine(color = if (isDark) Color.White.copy(alpha = 0.15f) else Color.Gray.copy(alpha = 0.1f), start = Offset(0f, y), end = Offset(size.width, y), strokeWidth = strokeWidth)
        }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        val statusColor = if (user.status == "Online") Color(0xFFA5D6A7)
        else if (isDark) Color.White.copy(alpha = 0.2f)
        else Color(0xFFFFD54F).copy(alpha = 0.5f)

        Box(modifier = Modifier.size(50.dp).combinedClickable(onClick = onAvatarClick, onLongClick = onLongClick).border(width = 2.dp, color = statusColor, shape = cloverShape()).background(MaterialTheme.colorScheme.surface, cloverShape()), contentAlignment = Alignment.Center) {
            val context = LocalContext.current
            val imageRequest = remember(user.imageName) {
                val data: Any = if (user.imageName.startsWith("data:image")) {
                    try {
                        val base64Data = user.imageName.substringAfter("base64,")
                        Base64.decode(base64Data, Base64.DEFAULT)
                    } catch (e: Exception) {
                        user.imageName
                    }
                } else if (user.imageName.startsWith("http")) {
                    user.imageName
                } else if (user.imageName.isNotEmpty()) {
                    "file:///android_asset/${user.imageName}"
                } else {
                    R.drawable.logo
                }

                ImageRequest.Builder(context)
                    .data(data)
                    .crossfade(true)
                    .size(coil.size.Size.ORIGINAL)
                    .build()
            }
            AsyncImage(
                model = imageRequest,
                contentDescription = null,
                modifier = Modifier.padding(4.dp).clip(cloverShape()),
                contentScale = ContentScale.Crop,
                error = painterResource(R.drawable.logo)
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = user.name, fontSize = 17.sp, fontWeight = FontWeight.Normal, color = MaterialTheme.colorScheme.onSurface)
            Row(verticalAlignment = Alignment.CenterVertically) {
                val displayMsg = remember(user.lastMessage) {
                    if (user.lastMessage.startsWith("img:")) "Sent an image"
                    else EncryptionUtils.decrypt(user.lastMessage)
                }
                val statusText = when {
                    displayMsg.isNotEmpty() -> displayMsg
                    user.status == "Online" -> "Online"
                    else -> "Last seen ${formatLastSeen(user.lastSeen)}"
                }
                Text(text = "➤", color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f), fontSize = 11.sp, modifier = Modifier.padding(end = 4.dp))
                Text(text = statusText, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f), fontSize = 13.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
        }
        Icon(
            painter = painterResource(id = R.drawable.heart),
            contentDescription = null,
            modifier = Modifier.size(28.dp).padding(end = 4.dp),
            tint = if (user.isPinned) Color.Red else (if (isDark) Color.White.copy(alpha = 0.6f) else Color.Black.copy(alpha = 0.4f))
        )
    }
}

// =====================================================================================
//  COMPACT MODERN NAV BAR — Smaller 50dp fixed-width pill dock centered at the bottom,
//  with subtle shadow, hairline border, animated active pill, icon scale, and haptics.
// =====================================================================================
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RowScope.ModernNavItem(
    iconRes: Int,
    contentDescription: String,
    selected: Boolean,
    isDark: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
) {
    val haptic = LocalHapticFeedback.current

    val pillColor by animateColorAsState(
        targetValue = when {
            selected && isDark -> Color(0xFFFFFFFF).copy(alpha = 0.14f)
            selected && !isDark -> MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
            else -> Color.Transparent
        },
        animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
        label = "nav_pill_color"
    )

    val iconTint by animateColorAsState(
        targetValue = when {
            selected && isDark -> MaterialTheme.colorScheme.primary
            selected && !isDark -> MaterialTheme.colorScheme.primary
            !selected && isDark -> MaterialTheme.colorScheme.onSurfaceVariant
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = tween(durationMillis = 200),
        label = "nav_icon_tint"
    )

    val iconScale by animateFloatAsState(
        targetValue = if (selected) 1.08f else 1.0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "nav_icon_scale"
    )

    Box(
        modifier = Modifier
            .weight(1f)
            .fillMaxHeight()
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onLongClick = onLongClick,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .height(36.dp)
                .fillMaxWidth(0.84f)
                .clip(RoundedCornerShape(14.dp))
                .background(pillColor),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = contentDescription,
                tint = iconTint,
                modifier = Modifier
                    .size(20.dp)
                    .graphicsLayer {
                        scaleX = iconScale
                        scaleY = iconScale
                    }
            )
        }
    }
}

@Composable
fun AppBottomNavBar(
    onCameraClick: () -> Unit,
    onSearchClick: () -> Unit,
    onShortsClick: () -> Unit,
    onStoryClick: () -> Unit,
    isSearchActive: Boolean,
    isStoryActive: Boolean,
    modifier: Modifier = Modifier
) {
    val isDark = isSystemInDarkTheme()
    val dockShape = RoundedCornerShape(percent = 50)
    val dockBg = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.96f)
    val dockBorder = if (isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.06f)

    // nav bar turns into the player, then turns back after 10s without a touch
    var showPlayer by remember { mutableStateOf(false) }
    var touches by remember { mutableIntStateOf(0) }
    LaunchedEffect(showPlayer, touches) {
        if (showPlayer) {
            delay(10_000)
            showPlayer = false
        }
    }
    // open the music bar by itself when the song changes
    LaunchedEffect(MusicPlayer.current) {
        if (MusicPlayer.visible && MusicPlayer.current != null) {
            showPlayer = true
            touches++
        }
    }
    val expanded = showPlayer && MusicPlayer.visible
    val morph = tween<Dp>(durationMillis = 520, easing = FastOutSlowInEasing)
    val dockWidth by animateDpAsState(if (expanded) 344.dp else 268.dp, morph, label = "dock_w")
    val dockHeight by animateDpAsState(if (expanded) 66.dp else 50.dp, morph, label = "dock_h")
    // music bar gets a white border, nav bar keeps its soft one
    val borderColor by animateColorAsState(if (expanded) Color.White else dockBorder, tween(520), label = "dock_border")

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(bottom = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .width(dockWidth)
                .height(dockHeight)
                .shadow(
                    elevation = if (isDark) 12.dp else 8.dp,
                    shape = dockShape,
                    ambientColor = Color.Black.copy(alpha = if (isDark) 0.45f else 0.10f),
                    spotColor = Color.Black.copy(alpha = if (isDark) 0.45f else 0.12f)
                )
                .clip(dockShape)
                .background(dockBg)
                .border(if (expanded) 2.dp else 1.dp, borderColor, dockShape)
        ) {
            AnimatedContent(
                targetState = expanded,
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
                // open and close: fade + zoom, blur is added below
                transitionSpec = {
                    (fadeIn(tween(380, delayMillis = 100)) +
                        scaleIn(tween(480, delayMillis = 60, easing = FastOutSlowInEasing), initialScale = 0.88f)) togetherWith
                        (fadeOut(tween(220)) + scaleOut(tween(320), targetScale = 0.92f))
                },
                label = "dock_content"
            ) { player ->
            val blurRadius by transition.animateDp(
                transitionSpec = { tween(420) },
                label = "dock_blur"
            ) { if (it == EnterExitState.Visible) 0.dp else 16.dp }
            Box(Modifier.fillMaxSize().blur(blurRadius), contentAlignment = Alignment.Center) {
            if (player) {
                MusicNavPlayer(onInteract = { touches++ })
            } else {
            Row(
                Modifier.fillMaxSize().padding(horizontal = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
            ModernNavItem(
                iconRes = R.drawable.camera,
                contentDescription = "Camera",
                selected = false,
                isDark = isDark,
                onClick = onCameraClick
            )
            ModernNavItem(
                iconRes = R.drawable.search,
                contentDescription = "Search",
                selected = isSearchActive,
                isDark = isDark,
                onClick = onSearchClick
            )
            ModernNavItem(
                iconRes = R.drawable.video,
                contentDescription = "Shorts",
                selected = MusicPlayer.visible,
                isDark = isDark,
                onClick = {
                    onShortsClick()
                    showPlayer = true
                    touches++
                },
                onLongClick = { MusicPlayer.stop() }
            )
            ModernNavItem(
                iconRes = R.drawable.heart,
                contentDescription = "Story",
                selected = isStoryActive,
                isDark = isDark,
                onClick = onStoryClick
            )
            }
            }
            }
            }
        }
    }
}

// =====================================================================================
//  USER MENU (long press on a chat): Pin / Block / Report
//  Opens with a soft spring (scale + fade + slide), rows appear one after another,
//  the screen behind blurs and dims smoothly. Closes with the same smoothness.
// =====================================================================================

private fun buildProfileImageRequest(
    context: android.content.Context,
    imageName: String,
    sizePx: Int
): ImageRequest {
    val data: Any = if (imageName.startsWith("data:image")) {
        try {
            Base64.decode(imageName.substringAfter("base64,"), Base64.DEFAULT)
        } catch (e: Exception) {
            imageName
        }
    } else if (imageName.startsWith("http")) {
        imageName
    } else if (imageName.isNotEmpty()) {
        "file:///android_asset/$imageName"
    } else {
        R.drawable.logo
    }
    return ImageRequest.Builder(context)
        .data(data)
        .crossfade(true)
        .size(coil.size.Size.ORIGINAL)
        .build()
}

@Composable
private fun UserMenuRow(
    label: String,
    color: Color,
    progress: Animatable<Float, AnimationVector1D>,
    order: Int,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                val start = 0.12f + 0.10f * order
                val r = ((progress.value - start) / (1f - start)).coerceIn(0f, 1f)
                alpha = r
                translationY = (1f - r) * 10.dp.toPx()
            }
            .clickable(onClick = onClick)
            .padding(vertical = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text = label, color = color, fontSize = 16.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun UserActionOverlay(
    user: SnapUser,
    visible: Boolean,
    onPinToggle: (SnapUser) -> Unit,
    onBlock: (SnapUser) -> Unit = {},
    onReport: (SnapUser) -> Unit = {},
    onDismiss: () -> Unit,   // ask to close -> plays the exit animation
    onExited: () -> Unit     // exit animation finished -> remove me
) {
    val isDark = isSystemInDarkTheme()
    val context = LocalContext.current
    val progress = remember { Animatable(0f) }
    val currentOnExited by rememberUpdatedState(onExited)

    LaunchedEffect(visible) {
        if (visible) {
            progress.animateTo(1f, spring(dampingRatio = 0.8f, stiffness = 360f))
        } else {
            progress.animateTo(0f, tween(230, easing = FastOutSlowInEasing))
            currentOnExited()
        }
    }

    val cardColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.95f)
    val textColor = MaterialTheme.colorScheme.onSurface
    val mutedColor = textColor.copy(alpha = 0.55f)
    val dividerColor = if (isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.07f)
    val borderBrush = Brush.verticalGradient(
        listOf(
            Color.White.copy(alpha = if (isDark) 0.28f else 0.90f),
            Color.White.copy(alpha = if (isDark) 0.06f else 0.25f)
        )
    )
    val danger = Color(0xFFE5484D)
    val cardShape = RoundedCornerShape(28.dp)
    val imageRequest = remember(user.imageName) { buildProfileImageRequest(context, user.imageName, 200) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(20f)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { onDismiss() },
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .width(290.dp)
                .graphicsLayer {
                    val p = progress.value
                    val sc = 0.84f + 0.16f * p
                    scaleX = sc
                    scaleY = sc
                    alpha = (p * 1.8f).coerceIn(0f, 1f)
                    translationY = (1f - p) * 16.dp.toPx()
                    shadowElevation = 28.dp.toPx() * p.coerceIn(0f, 1f)
                    shape = cardShape
                    clip = false
                }
                .clip(cardShape)
                .background(cardColor)
                .border(1.dp, borderBrush, cardShape)
                .pointerInput(Unit) { detectTapGestures { } }   // taps on the card must not close it
                .padding(top = 22.dp, bottom = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            AsyncImage(
                model = imageRequest,
                contentDescription = null,
                modifier = Modifier
                    .size(64.dp)
                    .clip(cloverShape())
                    .border(2.dp, Color.White.copy(alpha = if (isDark) 0.25f else 0.90f), cloverShape()),
                contentScale = ContentScale.Crop,
                error = painterResource(R.drawable.logo)
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = user.name,
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp,
                color = textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 20.dp)
            )
            Text(
                text = if (user.status == "Online") "Online" else "Last seen ${formatLastSeen(user.lastSeen)}",
                fontSize = 12.sp,
                color = mutedColor,
                modifier = Modifier.padding(top = 2.dp)
            )
            Spacer(modifier = Modifier.height(16.dp))

            HorizontalDivider(thickness = 1.dp, color = dividerColor)
            UserMenuRow(
                label = if (user.isPinned) "Unpin" else "Pin",
                color = textColor,
                progress = progress,
                order = 0
            ) {
                onPinToggle(user)
                onDismiss()
            }
            HorizontalDivider(thickness = 1.dp, color = dividerColor)
            UserMenuRow(label = "Block", color = danger, progress = progress, order = 1) {
                onBlock(user)
                onDismiss()
            }
            HorizontalDivider(thickness = 1.dp, color = dividerColor)
            UserMenuRow(label = "Report", color = danger, progress = progress, order = 2) {
                onReport(user)
                onDismiss()
            }
        }
    }
}

// ---------- Minimal font for this screen (built into Android, no font file) ----------
private val MinimalFontFamily = FontFamily(
    Font(DeviceFontFamilyName("sans-serif-light"), FontWeight.Normal),
    Font(DeviceFontFamilyName("sans-serif"), FontWeight.Medium),
    Font(DeviceFontFamilyName("sans-serif-medium"), FontWeight.Bold)
)

@Composable
private fun MinimalFont(content: @Composable () -> Unit) {
    val t = MaterialTheme.typography
    fun TextStyle.minimal() = copy(fontFamily = MinimalFontFamily)
    MaterialTheme(
        colorScheme = MaterialTheme.colorScheme,
        shapes = MaterialTheme.shapes,
        typography = Typography(
            displayLarge = t.displayLarge.minimal(), displayMedium = t.displayMedium.minimal(),
            displaySmall = t.displaySmall.minimal(), headlineLarge = t.headlineLarge.minimal(),
            headlineMedium = t.headlineMedium.minimal(), headlineSmall = t.headlineSmall.minimal(),
            titleLarge = t.titleLarge.minimal(), titleMedium = t.titleMedium.minimal(),
            titleSmall = t.titleSmall.minimal(), bodyLarge = t.bodyLarge.minimal(),
            bodyMedium = t.bodyMedium.minimal(), bodySmall = t.bodySmall.minimal(),
            labelLarge = t.labelLarge.minimal(), labelMedium = t.labelMedium.minimal(),
            labelSmall = t.labelSmall.minimal()
        ),
        content = content
    )
}

// ---------- Tap a profile photo: blurred background, big animated photo in the centre ----------
@Composable
private fun ProfileViewer(user: SnapUser, visible: Boolean, onDismiss: () -> Unit, onExited: () -> Unit) {
    val context = LocalContext.current
    val progress = remember { Animatable(0f) }
    val currentOnExited by rememberUpdatedState(onExited)

    LaunchedEffect(visible) {
        if (visible) {
            progress.animateTo(1f, spring(dampingRatio = 0.8f, stiffness = 300f))
        } else {
            progress.animateTo(0f, tween(260, easing = FastOutSlowInEasing))
            currentOnExited()
        }
    }

    val imageRequest = remember(user.imageName) { buildProfileImageRequest(context, user.imageName, 0) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(30f)
            // phones older than Android 12 cannot blur: dim instead
            .background(
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) Color.Black.copy(alpha = 0.6f)
                else Color.Transparent
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { onDismiss() },
        contentAlignment = Alignment.Center
    ) {
        AsyncImage(
            model = imageRequest,
            contentDescription = user.name,
            modifier = Modifier
                .fillMaxWidth(0.5f)
                .aspectRatio(1f)
                .graphicsLayer {
                    val p = progress.value
                    scaleX = 0.4f + 0.6f * p
                    scaleY = 0.4f + 0.6f * p
                    alpha = p.coerceIn(0f, 1f)
                }
                .autoShape(1),
            contentScale = ContentScale.Crop,
            error = painterResource(R.drawable.logo)
        )
    }
}
