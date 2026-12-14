package com.echo.loomi

import android.content.Intent
import android.os.Bundle
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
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
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.shadow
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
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

// ---- Added for Glass Folder nav ----
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.roundToInt
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.util.lerp

class MainActivity : ComponentActivity() {

    private lateinit var googleAuthClient: GoogleAuthClient
    private lateinit var sosManager: SOSManager
    private var showSOSOverlay = mutableStateOf(false)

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
                val prefs = remember { getSharedPreferences("echo_prefs", MODE_PRIVATE) }
                LaunchedEffect(Unit) {
                    globalUserBlur.value = prefs.getFloat("user_blur", 20f)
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
                        checkBatteryOptimizations()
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
        val serviceIntent = Intent(this, MessageListenerService::class.java)
        startService(serviceIntent)
        KeepAliveWorker.schedule(this)
        SecurityWorker.schedule(this)
    }

    private fun checkBatteryOptimizations() {
        val packageName = packageName
        val pm = getSystemService(POWER_SERVICE) as android.os.PowerManager
        if (!pm.isIgnoringBatteryOptimizations(packageName)) {
            try {
                val intent = Intent().apply {
                    action = android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS
                    data = android.net.Uri.parse("package:$packageName")
                }
                startActivity(intent)
            } catch (e: Exception) {
                // Fallback to battery settings if direct request fails
                try {
                    val intent = Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                    startActivity(intent)
                } catch (ex: Exception) {}
            }
        }
    }

    override fun onDestroy() {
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

// ---- Single-theme, 3-tone Material-style palette (light, modern messaging app look) ----
val AppPrimary = Color(0xFF3D5AFE)        // tone 1: the one accent colour, used everywhere
val AppPrimaryDark = Color(0xFF8DA2FF)    //         same accent, lightened for dark backgrounds
val AppContainer = Color(0xFFE8ECFF)      // tone 2: soft tint of the accent, for chips/badges/bg
val AppContainerDark = Color(0xFF23264A)  //         same tint, deepened for dark mode
val AppSurface = Color(0xFFFFFFFF)        // tone 3: the neutral surface (light mode)
val AppSurfaceDark = Color(0xFF17171B)    //         the neutral surface (dark mode) — not pure black
val AppInk = Color(0xFF1B1B1F)            // near-black text/icons on the light surface
val AppInkDark = Color(0xFFF2F2F5)        // near-white text/icons on the dark surface
val SnapBlack = AppSurfaceDark
val SnapGreyIcon = Color(0xFFB0B0B0)
val ModernFont = FontFamily.SansSerif

@Composable
private fun appAccent(isDark: Boolean) = if (isDark) AppPrimaryDark else AppPrimary
@Composable
private fun appContainer(isDark: Boolean) = if (isDark) AppContainerDark else AppContainer
@Composable
private fun appInk(isDark: Boolean) = if (isDark) AppInkDark else AppInk
@Composable
private fun appSurface(isDark: Boolean) = if (isDark) AppSurfaceDark else AppSurface

// ---- Liquid-glass helpers: translucent "frosted" surfaces + a soft blurred-blob backdrop ----
@Composable
private fun glassFill(isDark: Boolean) =
    if (isDark) Color(0xFF26262B).copy(alpha = 0.55f) else Color.White.copy(alpha = 0.55f)

@Composable
private fun glassEdge(isDark: Boolean) =
    if (isDark) Color.White.copy(alpha = 0.10f) else Color.White.copy(alpha = 0.65f)

@Composable
private fun LiquidGlassBackdrop(isDark: Boolean) {
    val accent = appAccent(isDark)
    val tint = appContainer(isDark)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(appSurface(isDark))
    ) {
        Box(
            modifier = Modifier
                .size(260.dp)
                .align(Alignment.TopStart)
                .offset(x = (-70).dp, y = (-50).dp)
                .blur(95.dp)
                .background(accent.copy(alpha = 0.30f), CircleShape)
        )
        Box(
            modifier = Modifier
                .size(230.dp)
                .align(Alignment.TopEnd)
                .offset(x = 70.dp, y = 130.dp)
                .blur(95.dp)
                .background(tint.copy(alpha = 0.9f), CircleShape)
        )
        Box(
            modifier = Modifier
                .size(300.dp)
                .align(Alignment.BottomCenter)
                .offset(y = 90.dp)
                .blur(100.dp)
                .background(accent.copy(alpha = 0.18f), CircleShape)
        )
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
                    onShortsClick = {
                        isShortsVisible = true
                    }
                )
            }
        }

        if (isShortsVisible) {
            Box(modifier = Modifier.fillMaxSize().zIndex(100f)) {
                ShortsScreen(onBack = { isShortsVisible = false })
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
    val isDark = isSystemInDarkTheme()
    val usersList = remember { mutableStateListOf<SnapUser>() }
    val storiesList = remember { mutableStateListOf<Story>() }
    var selectedStoryForSheet by remember { mutableStateOf<Story?>(null) }
    var longPressedUser by remember { mutableStateOf<SnapUser?>(null) }
    // true while the pin/block/report menu is open (false = it is playing its exit animation)
    var userMenuOpen by remember { mutableStateOf(false) }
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

    // Glass Folder nav: true while the finger is holding the folder
    var isNavOpen by remember { mutableStateOf(false) }

    val isKeyboardVisible = WindowInsets.isImeVisible
    var wasKeyboardOpened by remember { mutableStateOf(false) }

    val scope = rememberCoroutineScope()
    var isRefreshing by remember { mutableStateOf(false) }

    BackHandler(enabled = selectedStoryForSheet != null || isNavOpen || isSearchVisible || isStoriesVisible || longPressedUser != null) {
        when {
            selectedStoryForSheet != null -> selectedStoryForSheet = null
            longPressedUser != null -> userMenuOpen = false
            isNavOpen -> isNavOpen = false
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

    val context = LocalContext.current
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
        targetValue = if (selectedStoryForSheet != null || userMenuOpen) 1f else 0f,
        animationSpec = tween(420, easing = FastOutSlowInEasing),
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
                                        }
                                    }
                                }
                                override fun onCancelled(error: DatabaseError) {}
                            })
                    }
                }
                usersList.sortWith(compareByDescending<SnapUser> { it.lastMessageTime }.thenByDescending { it.status == "Online" })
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
            LiquidGlassBackdrop(isDark)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .blur(androidx.compose.ui.unit.lerp(0.dp, globalUserBlur.value.dp, blurProgress))
            ) {
                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    containerColor = Color.Transparent,
                    topBar = {
                        val topBarEdgeColor = glassEdge(isDark)
                        Column(
                            modifier = Modifier
                                .statusBarsPadding()
                                .fillMaxWidth()
                                .background(glassFill(isDark))
                                .drawBehind {
                                    val sw = 1.dp.toPx()
                                    drawLine(
                                        color = topBarEdgeColor,
                                        start = Offset(0f, size.height - sw / 2),
                                        end = Offset(size.width, size.height - sw / 2),
                                        strokeWidth = sw
                                    )
                                }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(46.dp)
                                        .clip(CircleShape)
                                        .background(
                                            appContainer(isDark),
                                            CircleShape
                                        )
                                        .border(2.dp, appAccent(isDark), CircleShape)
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
                                                    .size(120, 120)
                                                    .build()
                                            }
                                            AsyncImage(
                                                model = profileRequest,
                                                contentDescription = "Profile",
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .padding(2.5.dp) // Ring effect
                                                    .clip(CircleShape),
                                                contentScale = ContentScale.Crop,
                                                error = painterResource(R.drawable.logo)
                                            )
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.width(14.dp))

                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clickable {
                                            context.startActivity(Intent(context, Setting::class.java))
                                        }
                                ) {
                                    Text(
                                        text = "Loomi",
                                        fontSize = 21.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = ModernFont,
                                        letterSpacing = (-0.3).sp,
                                        color = appInk(isDark)
                                    )
                                    Text(
                                        text = if (isOffline) "Reconnecting…" else "Hey, $currentUserName",
                                        fontSize = 12.5.sp,
                                        fontFamily = ModernFont,
                                        color = appInk(isDark).copy(alpha = 0.5f),
                                        maxLines = 1,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                    )
                                }

                                IconButton(
                                    onClick = {
                                        context.startActivity(
                                            Intent(
                                                context,
                                                Setting::class.java
                                            )
                                        )
                                    },
                                    modifier = Modifier.size(42.dp).clip(RoundedCornerShape(14.dp)).background(
                                        appContainer(isDark), RoundedCornerShape(14.dp)
                                    )
                                ) {
                                    Icon(
                                        painter = painterResource(id = R.drawable.setting_4),
                                        contentDescription = "Settings",
                                        modifier = Modifier.size(20.dp),
                                        tint = appAccent(isDark)
                                    )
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
                                        .background(glassFill(isDark))
                                        .border(
                                            1.dp,
                                            glassEdge(isDark),
                                            RoundedCornerShape(600.dp)
                                        )
                                        .padding(horizontal = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(30.dp)
                                            .clip(CircleShape)
                                            .background(if (isDark) Color.Black else Color.White.copy(0.35f))
                                            .clickable { isSearchVisible = false },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            painter = painterResource(id = R.drawable.search),
                                            contentDescription = null,
                                            modifier = Modifier.size(22.dp),
                                            tint = if (isDark) Color.White else MaterialTheme.colorScheme.onSurface.copy(
                                                alpha = 0.6f
                                            )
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
                            contentPadding = PaddingValues(bottom = 120.dp)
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
                                                item {
                                                    Column(
                                                        horizontalAlignment = Alignment.CenterHorizontally,
                                                        modifier = Modifier.clickable { onCameraClick() }
                                                    ) {
                                                        Box(
                                                            modifier = Modifier.size(68.dp),
                                                            contentAlignment = Alignment.Center
                                                        ) {
                                                            val myImageRequest = remember(currentUserImage) {
                                                                buildProfileImageRequest(context, currentUserImage, 150)
                                                            }
                                                            AsyncImage(
                                                                model = myImageRequest,
                                                                contentDescription = null,
                                                                modifier = Modifier
                                                                    .size(60.dp)
                                                                    .clip(CircleShape)
                                                                    .border(2.dp, appContainer(isDark), CircleShape),
                                                                contentScale = ContentScale.Crop,
                                                                error = painterResource(R.drawable.logo)
                                                            )
                                                            // "Add to my story" badge — drawn on a Canvas so the plus
                                                            // is pixel-centred (Text baseline metrics used to throw it off)
                                                            Box(
                                                                modifier = Modifier
                                                                    .align(Alignment.BottomEnd)
                                                                    .size(22.dp)
                                                                    .clip(CircleShape)
                                                                    .background(appAccent(isDark))
                                                                    .border(2.dp, appSurface(isDark), CircleShape)
                                                            ) {
                                                                Canvas(modifier = Modifier.matchParentSize()) {
                                                                    val armHalf = size.minDimension * 0.26f
                                                                    val cx = size.width / 2f
                                                                    val cy = size.height / 2f
                                                                    val sw = size.minDimension * 0.12f
                                                                    drawLine(
                                                                        color = Color.White,
                                                                        start = Offset(cx - armHalf, cy),
                                                                        end = Offset(cx + armHalf, cy),
                                                                        strokeWidth = sw,
                                                                        cap = StrokeCap.Round
                                                                    )
                                                                    drawLine(
                                                                        color = Color.White,
                                                                        start = Offset(cx, cy - armHalf),
                                                                        end = Offset(cx, cy + armHalf),
                                                                        strokeWidth = sw,
                                                                        cap = StrokeCap.Round
                                                                    )
                                                                }
                                                            }
                                                        }
                                                        Spacer(modifier = Modifier.height(4.dp))
                                                        Text(
                                                            text = "My Story",
                                                            fontSize = 11.sp,
                                                            fontWeight = FontWeight.Medium,
                                                            fontFamily = ModernFont,
                                                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
                                                        )
                                                    }
                                                }
                                                items(storiesList, key = { it.id }) { story ->
                                                    Column(
                                                        horizontalAlignment = Alignment.CenterHorizontally,
                                                        modifier = Modifier.clickable {
                                                            selectedStoryForSheet = story
                                                        }
                                                    ) {
                                                        Box(
                                                            modifier = Modifier
                                                                .size(74.dp)
                                                                .graphicsLayer {
                                                                    shadowElevation = 10.dp.toPx()
                                                                    shape = CircleShape
                                                                    clip = false
                                                                }
                                                                .clip(CircleShape)
                                                                .border(
                                                                    2.5.dp,
                                                                    appAccent(isDark),
                                                                    CircleShape
                                                                )
                                                                .padding(3.dp)
                                                                .clip(CircleShape)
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
                                                            fontFamily = ModernFont,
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
                                    }, onLongClick = {
                                        longPressedUser = user
                                        userMenuOpen = true
                                    })
                            }
                        }
                    }
                }

                // ---------- GLASS FOLDER NAV (hold -> drag -> release to select) ----------
                val navItems = listOf(
                    FolderNavItem(
                        label = "Camera",
                        iconRes = R.drawable.camera,
                        colors = listOf(Color(0xFFFFF3E0).copy(alpha = 0.95f), Color(0xFFFFE0B2).copy(alpha = 0.95f)),
                        onClick = onCameraClick
                    ),
                    FolderNavItem(
                        label = "Search",
                        iconRes = R.drawable.search,
                        colors = listOf(Color(0xFFE1F5FE).copy(alpha = 0.95f), Color(0xFFB3E5FC).copy(alpha = 0.95f)),
                        onClick = {
                            isSearchVisible = !isSearchVisible
                            if (isSearchVisible) isStoriesVisible = false
                        }
                    ),
                    FolderNavItem(
                        label = "Shorts",
                        iconRes = R.drawable.video,
                        colors = listOf(Color(0xFFF3E5F5).copy(alpha = 0.95f), Color(0xFFE1BEE7).copy(alpha = 0.95f)),
                        onClick = onShortsClick
                    ),
                    FolderNavItem(
                        label = "Stories",
                        iconRes = R.drawable.heart,
                        colors = listOf(Color(0xFFFFEBEE).copy(alpha = 0.95f), Color(0xFFFFCDD2).copy(alpha = 0.95f)),
                        onClick = {
                            isStoriesVisible = !isStoriesVisible
                            if (isStoriesVisible) isSearchVisible = false
                        }
                    )
                )

                val context = LocalContext.current

                SnapchatBottomNavBar(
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
                    isDark = isDark,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                )
            }

            if (selectedStoryForSheet != null && isStoryReadyToShow) {
                BackHandler(enabled = true) {
                    selectedStoryForSheet = null
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .zIndex(100f)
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
fun SnapChatItem(user: SnapUser, onClick: () -> Unit, onLongClick: () -> Unit, isAnimating: Boolean = false) {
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
        .padding(horizontal = 12.dp, vertical = 5.dp)
        .shadow(elevation = 6.dp, shape = RoundedCornerShape(22.dp), ambientColor = Color.Black.copy(alpha = 0.08f), spotColor = Color.Black.copy(alpha = 0.10f))
        .clip(RoundedCornerShape(22.dp))
        .background(glassFill(isDark))
        .border(1.dp, glassEdge(isDark), RoundedCornerShape(22.dp))
        .combinedClickable(onClick = onClick, onLongClick = onLongClick)
        .padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        val statusColor = if (user.status == "Online") appAccent(isDark)
        else if (isDark) Color.White.copy(alpha = 0.15f)
        else Color.Black.copy(alpha = 0.1f)

        Box(modifier = Modifier.size(50.dp).border(width = 2.5.dp, color = statusColor, shape = CircleShape).background(MaterialTheme.colorScheme.surface, CircleShape), contentAlignment = Alignment.Center) {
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
                    .size(150, 150)
                    .build()
            }
            AsyncImage(
                model = imageRequest,
                contentDescription = null,
                modifier = Modifier.padding(4.dp).clip(CircleShape),
                contentScale = ContentScale.Crop,
                error = painterResource(R.drawable.logo)
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = user.name,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = ModernFont,
                letterSpacing = 0.1.sp,
                color = appInk(isDark)
            )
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
                // Status dot: filled accent = online/new, faint grey = idle
                val dotColor = if (user.status == "Online") appAccent(isDark) else SnapGreyIcon.copy(alpha = 0.5f)
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(dotColor),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = statusText,
                    color = if (isDark) Color.White.copy(alpha = 0.55f) else Color.Black.copy(alpha = 0.5f),
                    fontSize = 13.sp,
                    fontFamily = ModernFont,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )
            }
        }
        Icon(
            painter = painterResource(id = R.drawable.heart),
            contentDescription = null,
            modifier = Modifier.size(24.dp).padding(end = 4.dp),
            tint = if (user.isPinned) appAccent(isDark) else (if (isDark) Color.White.copy(alpha = 0.3f) else Color.Black.copy(alpha = 0.25f))
        )
    }
}

// =====================================================================================
//  OLD NAV BAR (kept only so nothing else breaks if another screen still calls it)
// =====================================================================================
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FloatingBottomNavBar(
    onCameraClick: () -> Unit,
    onSearchClick: () -> Unit,
    onShortsClick: () -> Unit,
    onStoryClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = isSystemInDarkTheme()
    val bgColor = if (isDark) Color(0xFF1A1A1A) else Color(0xFFFFF2D9)
    val iconColor = if (isDark) Color.White else Color.Black

    Box(modifier = modifier.zIndex(1f).padding(horizontal = 40.dp).height(50.dp).clip(RoundedCornerShape(30.dp)).background(bgColor).border(width = 2.dp, color = Color.White.copy(alpha = 0.2f), shape = RoundedCornerShape(30.dp))) {
        Row(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onCameraClick, modifier = Modifier.size(36.dp)) { Icon(painterResource(R.drawable.camera), null, tint = iconColor, modifier = Modifier.size(20.dp)) }
            Spacer(modifier = Modifier.width(16.dp))
            IconButton(onClick = onSearchClick, modifier = Modifier.size(36.dp)) { Icon(painterResource(R.drawable.search), null, tint = iconColor, modifier = Modifier.size(20.dp)) }
            Spacer(modifier = Modifier.width(16.dp))
            IconButton(onClick = onShortsClick, modifier = Modifier.size(36.dp)) { Icon(painterResource(R.drawable.video), null, tint = iconColor, modifier = Modifier.size(20.dp)) }
            Spacer(modifier = Modifier.width(16.dp))
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .clickable { onStoryClick() },
                contentAlignment = Alignment.Center
            ) {
                Icon(painterResource(R.drawable.heart), null, tint = iconColor, modifier = Modifier.size(20.dp))
            }
        }
    }
}

// =====================================================================================
//  SNAPCHAT-STYLE BOTTOM NAV — pure black & white, 4 flat icons in one row
//  (no floating button, no colour accent — Camera is just one of the four)
// =====================================================================================
@Composable
private fun SnapNavIcon(
    iconRes: Int,
    label: String,
    tint: Color,
    size: Dp = 25.dp,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(56.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(size)
        )
    }
}

@Composable
fun SnapchatBottomNavBar(
    onCameraClick: () -> Unit,
    onSearchClick: () -> Unit,
    onShortsClick: () -> Unit,
    onStoryClick: () -> Unit,
    isDark: Boolean,
    modifier: Modifier = Modifier
) {
    val iconColor = appInk(isDark)
    val fill = glassFill(isDark)
    val edge = glassEdge(isDark)

    // Floating liquid-glass pill — not edge-to-edge, sits above the content with its own shadow.
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 28.dp, end = 28.dp, bottom = 14.dp)
            .shadow(elevation = 14.dp, shape = RoundedCornerShape(30.dp), ambientColor = Color.Black.copy(alpha = 0.12f), spotColor = Color.Black.copy(alpha = 0.16f))
            .clip(RoundedCornerShape(30.dp))
            .background(fill)
            .border(1.dp, edge, RoundedCornerShape(30.dp))
            .padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        SnapNavIcon(R.drawable.camera, "Camera", iconColor, size = 27.dp, onClick = onCameraClick)
        SnapNavIcon(R.drawable.search, "Search", iconColor, onClick = onSearchClick)
        SnapNavIcon(R.drawable.heart, "Like", iconColor, onClick = onStoryClick)
        SnapNavIcon(R.drawable.video, "Story", iconColor, onClick = onShortsClick)
    }
}

// =====================================================================================
//  GLASS FOLDER NAV BAR  (Apple style: hold -> drag -> release)
//  - Closed  : only the frosted glass dock is visible, cards are fully hidden.
//  - Hold    : cards spring out of the dock in a fan. NOTHING is selected yet.
//  - Drag    : slide your finger onto a card -> it turns light green and grows 5%.
//  - Release : on a selected card -> its action runs INSTANTLY (no open animation, so the
//              next screen shows fast). Release anywhere else -> nothing happens, dock closes.
//
//  The dock is ONE glass layer (no extra gradient / sheen / handle / glow layers),
//  the text sits in front of it, and nothing has a shadow.
// =====================================================================================

enum class FolderMode { FAN, POP }

data class FolderNavItem(
    val label: String,
    val iconRes: Int,
    val colors: List<Color>,
    val onClick: () -> Unit
)

private class FolderPalette(
    val glass: Color,           // the ONE dock glass layer
    val glassBorder: Color,     // hairline edge of the dock
    val cardTop: Color,         // card glass, top
    val cardBottom: Color,      // card glass, bottom
    val borderStart: Color,     // card edge, lit side
    val borderEnd: Color,       // card edge, shadow side
    val text: Color,
    val muted: Color,
    val button: Color,
    val icon: Color
)

// Frosted white glass. On a dark screen it is a bright milky glass, on a light screen a soft white glass.
private val DarkFolderPalette = FolderPalette(
    glass = Color.White.copy(alpha = 0.78f),
    glassBorder = Color.White.copy(alpha = 0.55f),
    cardTop = Color.White.copy(alpha = 0.88f),
    cardBottom = Color.White.copy(alpha = 0.66f),
    borderStart = Color.White,
    borderEnd = Color.White.copy(alpha = 0.30f),
    text = Color(0xFF15151A),
    muted = Color(0xFF15151A).copy(alpha = 0.55f),
    button = Color(0xFF15151A),
    icon = Color.White
)

private val LightFolderPalette = FolderPalette(
    glass = Color.White.copy(alpha = 0.78f),
    glassBorder = Color.Black.copy(alpha = 0.08f),
    cardTop = Color.White.copy(alpha = 0.92f),
    cardBottom = Color(0xFFF4F6FB).copy(alpha = 0.70f),
    borderStart = Color.White,
    borderEnd = Color.Black.copy(alpha = 0.10f),
    text = Color(0xFF15151A),
    muted = Color(0xFF15151A).copy(alpha = 0.55f),
    button = Color(0xFF15151A),
    icon = Color.White
)

private val FolderBaseRot = floatArrayOf(-3.5f, 2.5f, -1.2f, 4f, -4.5f, 1.5f, -2f)
private const val RAD_TO_DEG = 57.29578f
private const val DEG_TO_RAD = 0.017453292f
private const val FOLDER_MIN_HOLD_MS = 150L   // quick taps do nothing, you must hold
private const val FOLDER_CARD_TINT_ALPHA = 0.40f   // card colour strength (was 0.30f -> +10%)
private val FolderSelectedGreen = Color(0xFFC8E6C9)

private class CardPose(val x: Float, val y: Float, val rot: Float, val scale: Float)

/**
 * Position of one card (all values in dp / degrees, relative to the card's resting layout spot).
 * k = how much the card "peeks" while the folder is closed, p = open progress (0..1, can overshoot = spring).
 * At rest (p = 0) the card is pushed down inside the folder, behind the front glass.
 */
private fun cardPose(
    i: Int,
    n: Int,
    p: Float,
    k: Float,
    fw: Float,
    fh: Float,
    iw: Float,
    ih: Float,
    cw: Float,
    spread: Float,
    mode: FolderMode
): CardPose {
    val mid = (n - 1) / 2f
    val d = i - mid
    val base = FolderBaseRot[i % FolderBaseRot.size]

    // rest (hidden inside the folder)
    var x = d * fw * 0.03f
    var y = fh * 0.28f
    var rot = base
    var s = 0.94f

    // peek (not used when k = 0)
    val xk = d * fw * 0.11f * spread
    val yk = -fh * (0.24f + 0.035f * ((i + 1) % 2))
    val rk = base * 1.6f + d * 5f * spread
    x += (xk - x) * k
    y += (yk - y) * k
    rot += (rk - rot) * k
    s += (0.97f - s) * k

    // open
    val xo: Float
    val yo: Float
    val ro: Float
    val so: Float
    if (mode == FolderMode.FAN) {
        val py = fh * 0.5f
        val radius = fh * 0.62f + ih * 0.72f
        var deg = minOf(16f, 64f / maxOf(1f, (n - 1).toFloat())) * spread
        val room = (cw / 2f - iw * 0.56f) / radius
        if (n > 1 && room > 0f) {
            deg = minOf(deg, asin(minOf(1f, room)) * RAD_TO_DEG / mid)
        }
        val a = d * deg * DEG_TO_RAD
        xo = radius * sin(a)
        yo = py - radius * cos(a)
        ro = a * RAD_TO_DEG
        so = 1.02f
    } else {
        val step = if (n > 1) {
            maxOf(iw * 0.12f, minOf(iw * 0.56f * spread, (cw * 0.98f - iw * 1.12f) / (n - 1)))
        } else 0f
        xo = d * step
        yo = -(fh * 0.3f + ih * 0.6f) + d * d * ih * 0.07f
        ro = d * 6.5f * spread + base * 0.4f
        so = 1.06f
    }
    x += (xo - x) * p
    y += (yo - y) * p
    rot += (ro - rot) * p
    s += (so - s) * p

    return CardPose(x, y, rot, s)
}

/** Distance from the finger to a card centre, measured in "card radii" (1.0 = edge of the card zone). */
private fun folderDist(fx: Float, fy: Float, cx: FloatArray, cy: FloatArray, rx: Float, ry: Float, i: Int): Float {
    val dx = (fx - cx[i]) / rx
    val dy = (fy - cy[i]) / ry
    return sqrt(dx * dx + dy * dy)
}

/**
 * Card under the finger, or -1 if the finger is not on any card.
 * Positions are in container dp. The current card gets a little extra room so it doesn't flicker.
 */
private fun pickFolderCard(
    fx: Float,
    fy: Float,
    cx: FloatArray,
    cy: FloatArray,
    rx: Float,
    ry: Float,
    current: Int
): Int {
    var best = -1
    var bestD = Float.MAX_VALUE
    for (i in cx.indices) {
        val d = folderDist(fx, fy, cx, cy, rx, ry, i)
        if (d < bestD) {
            bestD = d
            best = i
        }
    }
    if (current in cx.indices) {
        val curD = folderDist(fx, fy, cx, cy, rx, ry, current)
        if (curD <= 1.2f && (bestD > 1f || curD - bestD < 0.15f)) return current
    }
    return if (bestD <= 1f) best else -1
}

@Composable
fun GlassFolderNavBar(
    items: List<FolderNavItem>,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    title: String = "Menu",
    userName: String = "",
    mode: FolderMode = FolderMode.FAN,
    folderWidth: Dp = 200.dp,
    spread: Float = 1.1f
) {
    val n = items.size
    if (n == 0) return

    val isDark = isSystemInDarkTheme()
    val pal = if (isDark) DarkFolderPalette else LightFolderPalette
    val dens = LocalDensity.current.density
    val haptic = LocalHapticFeedback.current

    // always use the newest lambdas / items inside the long-running gesture coroutine
    val currentItems by rememberUpdatedState(items)
    val currentOnExpandedChange by rememberUpdatedState(onExpandedChange)

    // card under the finger (-1 = none). Holding alone selects NOTHING.
    var selectedIndex by remember { mutableIntStateOf(-1) }

    // ---- geometry (all in dp as Float) ----
    val fw = folderWidth.value
    val fh = fw * 0.65f
    val tabH = fh * 0.075f
    val flapTop = fh * 0.32f
    val frontH = fh - flapTop
    val iw = fw * 0.34f
    val ih = iw * 1.05f
    val cw = fw * 1.55f                // container width
    val ch = fh + ih * 1.05f           // container height (room for cards above the folder)
    val radius = minOf(fw * 0.2f, frontH / 2f)   // soft capsule corners
    val cardLeft = (cw - iw) / 2f
    val cardTop = ch - fh + tabH + fh * 0.07f
    val flapTopY = ch - frontH         // y of the glass dock inside the container
    val restPeek = 0.0f                // 0 = cards fully hidden when not holding

    val cardShape = RoundedCornerShape((fw * 0.08f).dp)
    val flapShape = RoundedCornerShape(radius.dp)

    // final (fully open) pose + centre of every card, used to find the card under the finger
    val openPoses = remember(n, fw, fh, iw, ih, cw, spread, mode) {
        Array(n) { i -> cardPose(i, n, 1f, 0f, fw, fh, iw, ih, cw, spread, mode) }
    }
    val openCx = remember(openPoses, cardLeft, iw) {
        FloatArray(n) { i -> cardLeft + iw / 2f + openPoses[i].x }
    }
    val openCy = remember(openPoses, cardTop, ih) {
        FloatArray(n) { i -> cardTop + ih / 2f + openPoses[i].y }
    }

    // ---- springs ----
    val progress = remember(n) { List(n) { Animatable(0f) } }
    val selAnim = remember(n) { List(n) { Animatable(0f) } }
    val flap = remember { Animatable(0f) }
    val plusRot = remember { Animatable(0f) }

    LaunchedEffect(expanded) {
        if (expanded) {
            val openSpec = spring<Float>(dampingRatio = 0.72f, stiffness = 700f)
            launch { flap.animateTo(1f, openSpec) }
            launch { plusRot.animateTo(1f, openSpec) }
            progress.forEachIndexed { i, anim ->
                launch {
                    delay((n - 1 - i) * 16L)
                    anim.animateTo(1f, openSpec)
                }
            }
        } else {
            val closeSpec = spring<Float>(dampingRatio = 0.9f, stiffness = 900f)
            launch { flap.animateTo(0f, closeSpec) }
            launch { plusRot.animateTo(0f, closeSpec) }
            progress.forEach { anim -> launch { anim.animateTo(0f, closeSpec) } }
        }
    }

    LaunchedEffect(selectedIndex) {
        val selSpec = spring<Float>(dampingRatio = 0.7f, stiffness = 1200f)
        selAnim.forEachIndexed { i, anim ->
            launch { anim.animateTo(if (i == selectedIndex) 1f else 0f, selSpec) }
        }
    }

    // outer cards first, selected card LAST so it is drawn in front
    val drawOrder = remember(n, selectedIndex) {
        val ordered = (0 until n)
            .filter { it != selectedIndex }
            .sortedByDescending { abs(it - (n - 1) / 2f) }
        if (selectedIndex in 0 until n) ordered + selectedIndex else ordered
    }

    // The container itself has NO touch handling, so the empty space above the dock never blocks your list.
    Box(
        modifier = modifier
            .width(cw.dp)
            .height(ch.dp)
    ) {

        // ---------- cards (menu items) : icon only, no shadow ----------
        // Cards fade softly while they slide down behind the front glass.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                .drawWithContent {
                    drawContent()
                    val total = size.height
                    val flapTopPx = flapTopY.dp.toPx()
                    val fadeStart = (flapTopPx + 8.dp.toPx()) / total
                    val fadeEnd = (flapTopPx + 22.dp.toPx()) / total
                    drawRect(
                        brush = Brush.verticalGradient(
                            0f to Color.Black,
                            fadeStart to Color.Black,
                            fadeEnd to Color.Transparent,
                            1f to Color.Transparent,
                            startY = 0f,
                            endY = total
                        ),
                        blendMode = BlendMode.DstIn
                    )
                }
        ) {
            drawOrder.forEach { index ->
                key(index) {
                    val item = items[index]
                    val prog = progress[index]
                    val sel = selAnim[index]

                    Box(
                        modifier = Modifier
                            .offset(x = cardLeft.dp, y = cardTop.dp)
                            .size(width = iw.dp, height = ih.dp)
                            .graphicsLayer {
                                val p = prog.value
                                val s = sel.value.coerceIn(0f, 1f)
                                val pose = cardPose(
                                    i = index,
                                    n = n,
                                    p = p,
                                    k = restPeek,
                                    fw = fw,
                                    fh = fh,
                                    iw = iw,
                                    ih = ih,
                                    cw = cw,
                                    spread = spread,
                                    mode = mode
                                )
                                transformOrigin = TransformOrigin(0.5f, 0.6f)
                                translationX = pose.x.dp.toPx()
                                translationY = pose.y.dp.toPx()
                                rotationZ = pose.rot * (1f - s)
                                val sc = pose.scale * 0.88f * (1f + 0.05f * s)   // selected card grows only 5%
                                scaleX = sc
                                scaleY = sc
                                alpha = (p * 3.5f).coerceIn(0f, 1f)
                            }
                            .clip(cardShape)
                            .background(Brush.verticalGradient(listOf(pal.cardTop, pal.cardBottom)))
                            .background(
                                Brush.linearGradient(
                                    item.colors.map { it.copy(alpha = FOLDER_CARD_TINT_ALPHA) }
                                )
                            )
                            .drawBehind {
                                // light green selection fade-in
                                drawRect(
                                    color = FolderSelectedGreen,
                                    alpha = sel.value.coerceIn(0f, 1f)
                                )
                            }
                            .border(
                                1.dp,
                                Brush.linearGradient(listOf(pal.borderStart, pal.borderEnd)),
                                cardShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            painter = painterResource(id = item.iconRes),
                            contentDescription = item.label,
                            tint = Color(0xFF222228),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }

        // ---------- front glass dock (the ONLY touch area) ----------
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .size(width = fw.dp, height = frontH.dp)
                .pointerInput(openCx, openCy) {
                    val flapLeftDp = (cw - fw) / 2f
                    val rx = iw * 0.55f
                    val ry = ih * 0.55f
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        try {
                            selectedIndex = -1                       // hold = only SHOW the cards
                            currentOnExpandedChange(true)
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)

                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break

                                if (!change.pressed) {
                                    // finger released on a selected card -> run it right away
                                    val heldMs = change.uptimeMillis - down.uptimeMillis
                                    val chosen = selectedIndex
                                    if (heldMs >= FOLDER_MIN_HOLD_MS && chosen in currentItems.indices) {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        currentItems[chosen].onClick()
                                    }
                                    break
                                }

                                change.consume()
                                // dragging onto a card selects it
                                val idx = pickFolderCard(
                                    flapLeftDp + change.position.x / dens,
                                    flapTopY + change.position.y / dens,
                                    openCx,
                                    openCy,
                                    rx,
                                    ry,
                                    selectedIndex
                                )
                                if (idx != selectedIndex) {
                                    selectedIndex = idx
                                    if (idx != -1) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                }
                            }
                        } finally {
                            // always reset, even if the gesture is cancelled
                            selectedIndex = -1
                            currentOnExpandedChange(false)
                        }
                    }
                }
        ) {
            // ONE glass layer + hairline edge. Text and button are drawn in front of it.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val f = flap.value
                        transformOrigin = TransformOrigin(0.5f, 1f)
                        translationY = (f * fh * 0.035f).dp.toPx()
                        scaleY = 1f - 0.075f * f
                        scaleX = 1f - 0.03f * f.coerceIn(0f, 1f)   // dock "presses in" while held
                    }
                    .clip(flapShape)
                    .background(pal.glass)
                    .border(0.5.dp, pal.glassBorder, flapShape)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = (fw * 0.08f).dp, vertical = (fh * 0.08f).dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    val hasSelection = selectedIndex in items.indices
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (userName.isNotEmpty()) userName else title,
                            color = pal.text,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = when {
                                hasSelection -> items[selectedIndex].label
                                expanded -> "Drag to a card"
                                else -> "Hold"
                            },
                            color = if (hasSelection) pal.text else pal.muted,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(pal.button),
                        contentAlignment = Alignment.Center
                    ) {
                        val iconColor = pal.icon
                        Canvas(
                            modifier = Modifier
                                .size(11.dp)
                                .graphicsLayer { rotationZ = plusRot.value * 135f }
                        ) {
                            val sw = 1.6f.dp.toPx()
                            drawLine(
                                color = iconColor,
                                start = Offset(size.width / 2f, 0f),
                                end = Offset(size.width / 2f, size.height),
                                strokeWidth = sw,
                                cap = StrokeCap.Round
                            )
                            drawLine(
                                color = iconColor,
                                start = Offset(0f, size.height / 2f),
                                end = Offset(size.width, size.height / 2f),
                                strokeWidth = sw,
                                cap = StrokeCap.Round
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
        .size(sizePx, sizePx)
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

    val cardColor = if (isDark) Color(0xFF1D1D22).copy(alpha = 0.92f) else Color(0xFFFFFBF2).copy(alpha = 0.95f)
    val textColor = if (isDark) Color.White else Color(0xFF121215)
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
            .drawBehind {
                drawRect(Color.Black.copy(alpha = 0.30f * progress.value.coerceIn(0f, 1f)))
            }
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
                    .clip(CircleShape)
                    .border(2.dp, Color.White.copy(alpha = if (isDark) 0.25f else 0.90f), CircleShape),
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
