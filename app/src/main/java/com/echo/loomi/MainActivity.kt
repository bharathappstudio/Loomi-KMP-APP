package com.echo.loomi

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.core.content.edit
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import coil.compose.AsyncImage
import com.echo.loomi.ui.theme.LoomiTheme
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

private const val DB_URL = "https://echo-loomi-app-default-rtdb.firebaseio.com/"

class MainActivity : ComponentActivity() {

    private lateinit var googleAuthClient: GoogleAuthClient
    private lateinit var sosManager: SOSManager
    private var showSOSOverlay = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        try {
            FirebaseDatabase.getInstance(DB_URL).setPersistenceEnabled(false)
        } catch (_: Exception) {
        }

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

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .blur(blurValue)
                ) {
                    LaunchedEffect(Unit) {
                        KeepAliveWorker.schedule(applicationContext)
                        checkBatteryOptimizations()
                    }
                    SnapStyleScreen(
                        onLogout = {
                            val auth = FirebaseAuth.getInstance()
                            val uid = auth.currentUser?.uid

                            if (::sosManager.isInitialized) {
                                sosManager.stop()
                            }

                            val serviceIntent = Intent(this@MainActivity, MessageListenerService::class.java)
                            stopService(serviceIntent)

                            if (uid != null) {
                                val database = FirebaseDatabase.getInstance(DB_URL).reference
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
            startActivity(Intent(this, LoginActivity::class.java))
            finish()
            return
        }

        FirebaseMessaging.getInstance().token.addOnCompleteListener { task ->
            if (task.isSuccessful) {
                val token = task.result
                val uid = auth.currentUser?.uid
                if (uid != null) {
                    val dbRef = FirebaseDatabase.getInstance(DB_URL).reference
                    dbRef.child("users").child(uid).child("name").get().addOnSuccessListener { s ->
                        if (s.exists()) {
                            dbRef.child("users").child(uid).child("fcmToken").setValue(token)
                        }
                    }
                }
            }
        }

        if (!prefs.getBoolean("profile_done", false)) {
            val db = FirebaseDatabase.getInstance(DB_URL).reference
            db.child("users").child(auth.currentUser!!.uid).get()
                .addOnSuccessListener { snapshot ->
                    if (snapshot.exists() && snapshot.hasChild("name") && snapshot.hasChild("imageName")) {
                        prefs.edit { putBoolean("profile_done", true) }
                        startMainServices()
                    } else {
                        startActivity(Intent(this, WelcomeActivity::class.java))
                        finish()
                    }
                }
                .addOnFailureListener {
                    startActivity(Intent(this, WelcomeActivity::class.java))
                    finish()
                }
        } else {
            startMainServices()
        }
    }

    private fun startMainServices() {
        startService(Intent(this, MessageListenerService::class.java))
        KeepAliveWorker.schedule(this)
        SecurityWorker.schedule(this)
    }

    private fun checkBatteryOptimizations() {
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        if (!pm.isIgnoringBatteryOptimizations(packageName)) {
            try {
                val intent = Intent().apply {
                    action = Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS
                    data = android.net.Uri.parse("package:$packageName")
                }
                startActivity(intent)
            } catch (_: Exception) {
                try {
                    startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                } catch (_: Exception) {
                }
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
    val image: String = "",
    val songId: Long = 0,
    val songName: String = "",
    val timestamp: Long = 0,
    var userName: String = "",
    var userProfileImage: String = ""
)

private data class NavDestination(
    val id: Int,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

fun formatLastSeen(lastSeen: Long): String {
    if (lastSeen <= 0) return "Never"
    val diff = System.currentTimeMillis() - lastSeen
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
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(100f)
            ) {
                ShortsScreen(onBack = { isShortsVisible = false })
            }
        }
    }
}

@Composable
private fun AnimatedGlassNavBar(
    selectedTab: Int,
    onSelectTab: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val destinations = remember {
        listOf(
            NavDestination(
                id = 0,
                label = "Chats",
                selectedIcon = Icons.Filled.ChatBubble,
                unselectedIcon = Icons.Outlined.ChatBubbleOutline
            ),
            NavDestination(
                id = 1,
                label = "Camera",
                selectedIcon = Icons.Filled.PhotoCamera,
                unselectedIcon = Icons.Outlined.PhotoCamera
            ),
            NavDestination(
                id = 2,
                label = "Shorts",
                selectedIcon = Icons.Filled.Explore,
                unselectedIcon = Icons.Outlined.Explore
            )
        )
    }

    val containerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.94f)
    val indicatorColor = MaterialTheme.colorScheme.secondaryContainer
    val activeContentColor = MaterialTheme.colorScheme.onSecondaryContainer
    val inactiveContentColor = MaterialTheme.colorScheme.onSurfaceVariant

    NavigationBar(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding(),
        containerColor = containerColor,
        tonalElevation = 3.dp
    ) {
        destinations.forEach { dest ->
            val isSelected = selectedTab == dest.id

            val iconScale by animateFloatAsState(
                targetValue = if (isSelected) 1.14f else 1.0f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMediumLow
                ),
                label = "nav_icon_scale_${dest.id}"
            )

            val iconOffsetY by animateFloatAsState(
                targetValue = if (isSelected) -2f else 0f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMedium
                ),
                label = "nav_icon_offset_${dest.id}"
            )

            val pillProgress by animateFloatAsState(
                targetValue = if (isSelected) 1f else 0f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow
                ),
                label = "nav_pill_${dest.id}"
            )

            NavigationBarItem(
                selected = isSelected,
                onClick = { onSelectTab(dest.id) },
                icon = {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.graphicsLayer {
                            scaleX = iconScale
                            scaleY = iconScale
                            translationY = iconOffsetY
                        }
                    ) {
                        Box(
                            modifier = Modifier
                                .height(32.dp)
                                .width(lerp(28.dp, 64.dp, pillProgress))
                                .clip(CircleShape)
                                .background(indicatorColor.copy(alpha = pillProgress))
                        )

                        Crossfade(
                            targetState = isSelected,
                            animationSpec = tween(durationMillis = 180),
                            label = "nav_icon_crossfade_${dest.id}"
                        ) { selected ->
                            Icon(
                                imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                contentDescription = dest.label,
                                tint = if (selected) activeContentColor else inactiveContentColor
                            )
                        }
                    }
                },
                label = {
                    Text(
                        text = dest.label,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        modifier = Modifier.graphicsLayer {
                            val s = 0.95f + (0.05f * pillProgress)
                            scaleX = s
                            scaleY = s
                        }
                    )
                },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = activeContentColor,
                    unselectedIconColor = inactiveContentColor,
                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                    unselectedTextColor = inactiveContentColor,
                    indicatorColor = Color.Transparent
                )
            )
        }
    }
}

@OptIn(
    ExperimentalFoundationApi::class,
    ExperimentalMaterial3Api::class,
    ExperimentalLayoutApi::class
)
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
    var searchQuery by remember { mutableStateOf("") }
    var selectedNavTab by remember { mutableIntStateOf(0) }
    val focusRequester = remember { FocusRequester() }

    val isKeyboardVisible = WindowInsets.isImeVisible
    var wasKeyboardOpened by remember { mutableStateOf(false) }

    val scope = rememberCoroutineScope()
    var isRefreshing by remember { mutableStateOf(false) }

    BackHandler(enabled = isSearchVisible || isStoriesVisible || selectedStoryForSheet != null || longPressedUser != null) {
        when {
            longPressedUser != null -> longPressedUser = null
            selectedStoryForSheet != null -> selectedStoryForSheet = null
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
        } else {
            focusRequester.requestFocus()
        }
    }

    val animProgress by animateFloatAsState(
        targetValue = if (isSearchVisible) 1f else 0f,
        animationSpec = tween(200, easing = LinearOutSlowInEasing),
        label = "search_anim"
    )

    val context = LocalContext.current
    val pinnedPrefs = remember { context.getSharedPreferences("pinned_users", Context.MODE_PRIVATE) }
    var pinnedUids by remember { mutableStateOf(pinnedPrefs.getStringSet("uids", emptySet()) ?: emptySet()) }

    val filteredUsersList by remember {
        derivedStateOf {
            val base = if (searchQuery.isEmpty()) {
                usersList.toList()
            } else {
                usersList.filter { it.name.contains(searchQuery, ignoreCase = true) }
            }
            base.map { it.copy(isPinned = pinnedUids.contains(it.uid)) }
                .sortedWith(
                    compareByDescending<SnapUser> { it.isPinned }
                        .thenByDescending { it.lastMessageTime }
                        .thenByDescending { it.status == "Online" }
                )
        }
    }

    val blurProgress by animateFloatAsState(
        targetValue = if (selectedStoryForSheet != null || longPressedUser != null) 1f else 0f,
        animationSpec = tween(200),
        label = "sheet_blur"
    )

    val currentUser = FirebaseAuth.getInstance().currentUser
    var currentUserImage by remember { mutableStateOf("") }
    var currentUserName by remember { mutableStateOf("Loomi") }
    var isLoadingProfile by remember { mutableStateOf(true) }

    val googleColors = remember {
        listOf(
            Color(0xFF8AB4F8), Color(0xFFF28B82), Color(0xFFFDD663),
            Color(0xFF81C995), Color(0xFF669DF6)
        )
    }
    var colorIndex1 by remember { mutableIntStateOf(0) }
    var colorIndex2 by remember { mutableIntStateOf(1) }
    var colorIndex3 by remember { mutableIntStateOf(2) }

    LaunchedEffect(currentUserImage) {
        if (currentUserImage.isNotEmpty()) {
            delay(3000)
            isLoadingProfile = false
        }
    }

    LaunchedEffect(Unit) {
        delay(6000)
        if (isLoadingProfile) isLoadingProfile = false
    }

    LaunchedEffect(Unit) {
        while (true) {
            delay(1500)
            colorIndex1 = (colorIndex1 + 1) % googleColors.size
            colorIndex2 = (colorIndex2 + 1) % googleColors.size
            colorIndex3 = (colorIndex3 + 1) % googleColors.size
        }
    }

    val c1 by animateColorAsState(googleColors[colorIndex1], tween(600), label = "c1")
    val c2 by animateColorAsState(googleColors[colorIndex2], tween(600), label = "c2")
    val c3 by animateColorAsState(googleColors[colorIndex3], tween(600), label = "c3")

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (context as ComponentActivity).window
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = !isDark
            insetsController.isAppearanceLightNavigationBars = !isDark
        }
    }

    LaunchedEffect(Unit) {
        val database = FirebaseDatabase.getInstance(DB_URL).reference
        val uid = currentUser?.uid ?: return@LaunchedEffect

        database.child("users").child(uid).addValueEventListener(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (!snapshot.exists() || !snapshot.hasChild("name")) {
                    if (snapshot.exists()) {
                        snapshot.ref.removeValue()
                    }
                    onLogout()
                } else {
                    currentUserName = snapshot.child("name").getValue(String::class.java) ?: "Loomi"
                }
            }

            override fun onCancelled(error: DatabaseError) {}
        })

        database.child(".info/connected").addValueEventListener(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val connected = snapshot.getValue(Boolean::class.java) ?: false
                isOffline = !connected

                if (connected) {
                    database.child("users").child(uid).child("name").get().addOnSuccessListener { userSnapshot ->
                        if (userSnapshot.exists()) {
                            val statusRef = database.child("users").child(uid).child("status")
                            val lastSeenRef = database.child("users").child(uid).child("lastSeen")

                            statusRef.onDisconnect().setValue("Offline")
                            lastSeenRef.onDisconnect().setValue(ServerValue.TIMESTAMP)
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
                                            usersList[index] = usersList[index].copy(
                                                lastMessage = lastMsgText,
                                                lastMessageTime = lastMsgTime
                                            )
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

        database.child("stories").addValueEventListener(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val currentTime = System.currentTimeMillis()
                val twentyFourHoursAgo = currentTime - TimeUnit.HOURS.toMillis(24)
                val newStoriesList = mutableListOf<Story>()

                for (child in snapshot.children) {
                    val story = child.getValue(Story::class.java)
                    if (story != null) {
                        if (story.timestamp > twentyFourHoursAgo || story.timestamp == 0L) {
                            newStoriesList.add(story)
                        } else {
                            child.ref.removeValue()
                        }
                    }
                }

                val uniqueStories = newStoriesList.groupBy { it.uid }
                    .map { it.value.maxBy { s -> s.timestamp } }
                    .sortedByDescending { it.timestamp }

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
                val database = FirebaseDatabase.getInstance(DB_URL).reference
                val uid = currentUser?.uid ?: return@launch
                database.child("users").child(uid).get().addOnSuccessListener { snapshot ->
                    if (snapshot.exists()) {
                        currentUserImage = snapshot.child("imageName").getValue(String::class.java) ?: ""
                    }
                }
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
                modifier = Modifier
                    .padding(top = 80.dp)
                    .align(Alignment.TopCenter)
            )
        }
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .blur(lerp(0.dp, globalUserBlur.value.dp, blurProgress))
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
                                    .padding(horizontal = 16.dp, vertical = 10.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .graphicsLayer { alpha = 1f - animProgress },
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(
                                            modifier = Modifier
                                                .size(42.dp)
                                                .clip(CircleShape)
                                                .border(
                                                    width = 2.dp,
                                                    brush = Brush.linearGradient(listOf(c1, c2, c3)),
                                                    shape = CircleShape
                                                )
                                                .clickable {
                                                    startActivity(Intent(context, ProfileActivity::class.java))
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            AsyncImage(
                                                model = ImageRequest.Builder(context)
                                                    .data(currentUserImage.ifEmpty { null })
                                                    .crossfade(true)
                                                    .build(),
                                                contentDescription = "Profile",
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .clip(CircleShape)
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Column {
                                            Text(
                                                text = currentUserName,
                                                fontSize = 18.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onBackground,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (isOffline) {
                                                Text(
                                                    text = "Connecting...",
                                                    fontSize = 12.sp,
                                                    color = MaterialTheme.colorScheme.error
                                                )
                                            }
                                        }
                                    }

                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Surface(
                                            shape = CircleShape,
                                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                            modifier = Modifier
                                                .size(40.dp)
                                                .clickable { isSearchVisible = true }
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Text("🔍", fontSize = 16.sp)
                                            }
                                        }
                                        Surface(
                                            shape = CircleShape,
                                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                            modifier = Modifier
                                                .size(40.dp)
                                                .clickable { onAddAccount() }
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Text("+", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                    }
                                }

                                if (isSearchVisible) {
                                    OutlinedTextField(
                                        value = searchQuery,
                                        onValueChange = { searchQuery = it },
                                        placeholder = { Text("Search chats...") },
                                        singleLine = true,
                                        shape = CircleShape,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .focusRequester(focusRequester)
                                    )
                                }
                            }
                        }
                    },
                    bottomBar = {
                        AnimatedGlassNavBar(
                            selectedTab = selectedNavTab,
                            onSelectTab = { index ->
                                selectedNavTab = index
                                when (index) {
                                    0 -> { /* Stay on Chats */ }
                                    1 -> onCameraClick()
                                    2 -> onShortsClick()
                                }
                            }
                        )
                    }
                ) { innerPadding ->
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding),
                        contentPadding = PaddingValues(bottom = 16.dp)
                    ) {
                        if (storiesList.isNotEmpty()) {
                            item(key = "stories_row") {
                                LazyRow(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 8.dp),
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    items(storiesList, key = { it.uid }) { story ->
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            modifier = Modifier
                                                .width(68.dp)
                                                .clickable { selectedStoryForSheet = story }
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(58.dp)
                                                    .clip(CircleShape)
                                                    .border(
                                                        2.dp,
                                                        Brush.linearGradient(listOf(c1, c2, c3)),
                                                        CircleShape
                                                    )
                                                    .padding(3.dp)
                                            ) {
                                                AsyncImage(
                                                    model = story.userProfileImage.ifEmpty { null },
                                                    contentDescription = story.userName,
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier
                                                        .fillMaxSize()
                                                        .clip(CircleShape)
                                                )
                                            }
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Text(
                                                text = story.userName,
                                                fontSize = 11.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                color = MaterialTheme.colorScheme.onBackground
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        items(filteredUsersList, key = { it.uid }) { user ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .combinedClickable(
                                        onClick = {
                                            val intent = Intent(context, ChatActivity::class.java).apply {
                                                putExtra("uid", user.uid)
                                                putExtra("name", user.name)
                                                putExtra("imageName", user.imageName)
                                            }
                                            context.startActivity(intent)
                                        },
                                        onLongClick = { longPressedUser = user }
                                    )
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(modifier = Modifier.size(50.dp)) {
                                    AsyncImage(
                                        model = user.imageName.ifEmpty { null },
                                        contentDescription = user.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .clip(CircleShape)
                                    )
                                    if (user.status == "Online") {
                                        Box(
                                            modifier = Modifier
                                                .size(12.dp)
                                                .align(Alignment.BottomEnd)
                                                .clip(CircleShape)
                                                .background(Color(0xFF34C759))
                                                .border(2.dp, MaterialTheme.colorScheme.background, CircleShape)
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.width(12.dp))

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (user.isPinned) "📌 ${user.name}" else user.name,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 16.sp,
                                        color = MaterialTheme.colorScheme.onBackground,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = user.lastMessage.ifEmpty {
                                            if (user.status == "Online") "Online" else "Last seen ${formatLastSeen(user.lastSeen)}"
                                        },
                                        fontSize = 13.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (longPressedUser != null) {
                val targetUser = longPressedUser!!
                val isPinned = pinnedUids.contains(targetUser.uid)
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    tonalElevation = 8.dp,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = targetUser.name,
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp
                        )
                        Text(
                            text = if (isPinned) "Unpin Chat" else "Pin Chat",
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val updated = pinnedUids.toMutableSet()
                                    if (isPinned) updated.remove(targetUser.uid) else updated.add(targetUser.uid)
                                    pinnedPrefs.edit { putStringSet("uids", updated) }
                                    pinnedUids = updated
                                    longPressedUser = null
                                }
                                .padding(vertical = 8.dp)
                        )
                        Text(
                            text = "Cancel",
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { longPressedUser = null }
                                .padding(vertical = 4.dp)
                        )
                    }
                }
            }
        }
    }
}
