package com.echo.loomi

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import coil.compose.AsyncImage
import com.echo.loomi.ui.theme.LoomiTheme
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import java.util.Locale

class Setting : ComponentActivity() {

    private lateinit var prefs: SharedPreferences
    // Must be built here (before setContent), not inside a composable: it registers an
    // ActivityResultLauncher, which Android requires to happen before the Activity is STARTED.
    private lateinit var driveBackup: DriveBackupManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        driveBackup = DriveBackupManager(this)
        enableEdgeToEdge()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }

        prefs = getSharedPreferences("echo_prefs", MODE_PRIVATE)

        val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestEmail()
            .build()

        val googleSignInClient = GoogleSignIn.getClient(this, gso)

        setContent {
            LoomiTheme {
                SettingUI(
                    driveBackup = driveBackup,
                    onLogout = {
                        val auth = FirebaseAuth.getInstance()
                        val uid = auth.currentUser?.uid

                        // Stop the background service immediately
                        val serviceIntent = Intent(this@Setting, MessageListenerService::class.java)
                        stopService(serviceIntent)

                        if (uid != null) {
                            val database = com.google.firebase.database.FirebaseDatabase.getInstance("https://echo-loomi-app-default-rtdb.firebaseio.com/").reference
                            database.child("users").child(uid).child("name").get().addOnSuccessListener { s ->
                                if (s.exists()) {
                                    database.child("users").child(uid).child("status").setValue("Offline")
                                    database.child("users").child(uid).child("lastSeen").setValue(com.google.firebase.database.ServerValue.TIMESTAMP)
                                }
                            }
                        }

                        auth.signOut()
                        googleSignInClient.signOut().addOnCompleteListener {
                            prefs.edit().clear().apply()
                            startActivity(
                                Intent(this@Setting, MainActivity::class.java).apply {
                                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                                }
                            )
                            finish()
                        }
                    }
                )
                CallOverlay()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalAnimationApi::class)
@Composable
fun SettingUI(driveBackup: DriveBackupManager, onLogout: () -> Unit) {

    val isDark = isSystemInDarkTheme()
    val context = LocalContext.current
    val scrollState = rememberScrollState()

    val callActive = isCallActiveGlobal.value
    val blurValue by animateDpAsState(
        targetValue = if (callActive) globalUserBlur.value.dp else 0.dp,
        animationSpec = tween(500),
        label = "call_blur"
    )

    val chipInteractionSource = remember { MutableInteractionSource() }
    val isChipPressed by chipInteractionSource.collectIsPressedAsState()

    val sliderInteractionSource = remember { MutableInteractionSource() }
    val isSliderPressed by sliderInteractionSource.collectIsPressedAsState()
    val isSliderDragged by sliderInteractionSource.collectIsDraggedAsState()

    val isPreviewing = isChipPressed || isSliderPressed || isSliderDragged

    val prefs = remember { context.getSharedPreferences("echo_prefs", Context.MODE_PRIVATE) }
    var userBlurValue by remember { mutableFloatStateOf(prefs.getFloat("user_blur", 40f)) }

    val animatedUserBlur by animateFloatAsState(
        targetValue = if (isPreviewing) userBlurValue else 0f,
        animationSpec = if (isPreviewing) snap() else spring(stiffness = Spring.StiffnessLow),
        label = "user_blur"
    )

    LaunchedEffect(userBlurValue) {
        globalUserBlur.value = userBlurValue
        prefs.edit().putFloat("user_blur", userBlurValue).apply()
    }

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

    val user = FirebaseAuth.getInstance().currentUser
    val name = user?.displayName ?: "Unknown User"
    val email = user?.email ?: ""

    val photoUrl = user?.photoUrl
        ?.toString()
        ?.replace("s96-c", "s4096-c")
        ?.replace("s400-c", "s4096-c")

    // --- 3-COLOR GRADIENT LOADING LOGIC ---
    var isProfileLoading by remember { mutableStateOf(true) }

    val googleColors = listOf(
        Color(0xFF8AB4F8), // Medium Blue
        Color(0xFFF28B82), // Medium Red
        Color(0xFFFDD663), // Medium Yellow
        Color(0xFF81C995), // Medium Green
        Color(0xFF669DF6)  // Medium Secondary Blue
    )

    var colorIndex1 by remember { mutableIntStateOf(0) }
    var colorIndex2 by remember { mutableIntStateOf(1) }
    var colorIndex3 by remember { mutableIntStateOf(2) }

    LaunchedEffect(isProfileLoading) {
        if (isProfileLoading) {
            launch {
                while (true) {
                    delay(700)
                    colorIndex1 = (colorIndex1 + 1) % googleColors.size
                    colorIndex2 = (colorIndex2 + 1) % googleColors.size
                    colorIndex3 = (colorIndex3 + 1) % googleColors.size
                }
            }
            delay(500)
            isProfileLoading = false
        }
    }

    // Animated colors assigned to c1, c2, c3
    val c1 by animateColorAsState(googleColors[colorIndex1], animationSpec = tween(600), label = "c1")
    val c2 by animateColorAsState(googleColors[colorIndex2], animationSpec = tween(600), label = "c2")
    val c3 by animateColorAsState(googleColors[colorIndex3], animationSpec = tween(600), label = "c3")

    Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .blur(blurValue + animatedUserBlur.dp)
                .clickable(enabled = userBlurValue > 0f) { userBlurValue = 0f }
                .windowInsetsPadding(WindowInsets.statusBars)
                .verticalScroll(scrollState)
                .navigationBarsPadding()
                .padding(16.dp)
        ) {

        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Default.ArrowBack,
                contentDescription = null,
                modifier = Modifier.clickable { (context as? ComponentActivity)?.finish() },
                tint = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.width(16.dp))
            Text("Settings", fontSize = 20.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
        }

        Spacer(Modifier.height(28.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {

            Box(
                modifier = Modifier.size(55.dp),
                contentAlignment = Alignment.Center
            ) {
                AnimatedContent(
                    targetState = isProfileLoading,
                    transitionSpec = {
                        (fadeIn(tween(600)) + scaleIn(initialScale = 0.8f))
                            .togetherWith(fadeOut(tween(600)))
                    },
                    label = ""
                ) { loading ->
                    if (loading) {
                        // ✅ FIX: Using c1, c2, c3 which match the defined variables above
                        LoadingIndicator(
                            modifier = Modifier
                                .size(56.dp)
                                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                                .drawWithContent {
                                    drawContent()
                                    drawRect(
                                        brush = Brush.linearGradient(
                                            colors = listOf(c1, c2, c3)
                                        ),
                                        blendMode = BlendMode.SrcAtop
                                    )
                                },
                            color = Color.White
                        )
                    } else {
                        if (photoUrl != null) {
                            AsyncImage(
                                model = photoUrl,
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize().clip(CircleShape).border(1.dp, if (isDark) Color.White.copy(0.2f) else Color.Transparent, CircleShape)
                            )
                        } else {
                            Box(
                                modifier = Modifier.fillMaxSize().clip(CircleShape).background(if (isDark) Color.White.copy(0.1f) else Color(0xFFF9FBE7)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(name.firstOrNull()?.toString() ?: "?", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.width(16.dp))

            Column {
                Text(name, fontSize = 18.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
                Text(email, fontSize = 14.sp, color = if (isDark) Color.White.copy(0.6f) else Color(0xFF6B6B6B))
            }
        }

        Spacer(Modifier.height(20.dp))

        // Bubble Animation Logic
        val transition = rememberInfiniteTransition(label = "bubbles")
        val up1 by transition.animateFloat(-120f, 120f, infiniteRepeatable(tween(7000, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "")
        val up2 by transition.animateFloat(120f, -120f, infiniteRepeatable(tween(9000, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "")
        val side1 by transition.animateFloat(-50f, 50f, infiniteRepeatable(tween(8000, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "")
        val side2 by transition.animateFloat(50f, -50f, infiniteRepeatable(tween(10000, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "")

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(110.dp)
                .clip(RoundedCornerShape(20.dp))
                .border(2.dp, if (isDark) Color.White.copy(0.1f) else Color.White, RoundedCornerShape(20.dp))
                .background(if (isDark) Color(0xFF1B1F1C) else Color(0xFFE8F5E9))
                .clickable {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse("https://bharathappstudio.github.io/Amazon-Pay/"))
                    )
                }
        ) {
            val bubbleColor = if (isDark) Color.White.copy(0.05f) else Color(0xFFFFFFFF).copy(alpha = 0.75f)
            Box(Modifier.size(22.dp).offset(30.dp + side1.dp, up1.dp).background(bubbleColor, CircleShape))
            Box(Modifier.size(18.dp).offset(70.dp, up2.dp).background(bubbleColor, CircleShape))
            Box(Modifier.size(14.dp).offset(120.dp + side2.dp, up1.dp + 30.dp).background(bubbleColor, CircleShape))
            Box(Modifier.size(26.dp).offset(160.dp, up2.dp + 50.dp).background(bubbleColor, CircleShape))

            Column(Modifier.fillMaxSize().padding(16.dp)) {
                Text("Get the best of Loomi 🫐", fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.height(4.dp))
                Text("Higher limits, cloud storage, in Realtime Database Loomi built in E2E", fontSize = 13.sp, color = if (isDark) Color.White.copy(0.6f) else Color(0xCC4E4E4E))
            }
        }

        Spacer(Modifier.height(24.dp))

        DriveStorageCard(driveBackup)

        Spacer(Modifier.height(24.dp))

        var modernNavbarEnabled by remember { mutableStateOf(prefs.getBoolean("modern_navbar", true)) }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable {
                    modernNavbarEnabled = !modernNavbarEnabled
                    prefs.edit().putBoolean("modern_navbar", modernNavbarEnabled).apply()
                }
                .padding(horizontal = 12.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Modern Navbar", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.height(2.dp))
                Text(if (modernNavbarEnabled) "Glass Folder Nav Bar (Active)" else "Classic Nav Bar (Active)", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(
                checked = modernNavbarEnabled,
                onCheckedChange = {
                    modernNavbarEnabled = it
                    prefs.edit().putBoolean("modern_navbar", it).apply()
                },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = Color(0xFFC5E1A5),
                    uncheckedThumbColor = Color(0xFFE8F5E9),
                    uncheckedTrackColor = Color.LightGray.copy(alpha = 0.5f)
                )
            )
        }

        Spacer(Modifier.height(8.dp))
        SettingRow("Permissions") { context.startActivity(Intent(context, PermissionsActivity::class.java)) }
        SettingRow("APP-Release") { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://gitlab.com/jarvisvbharath11/Loomi/-/blob/release-apk/app/release/app-release.apk?ref_type=heads"))) }
        SettingRow("Give feedback") { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://cal.com/ui-studio13"))) }
        SettingRow("Call to Developer") { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("tel:+917094589909"))) }
        SettingRow("About") { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/bharathappstudio"))) }
        SettingRow("Updating LOOMI") { context.startActivity(Intent(context, EchoActivity::class.java)) }

        Spacer(Modifier.height(100.dp)) // Space for Logout Button
    }

        Button(
            onClick = onLogout,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 24.dp)
                .height(50.dp)
                .navigationBarsPadding(),
            shape = RoundedCornerShape(25.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Color.Black,
                contentColor = Color.White
            )
        ) {
            Text("Logout", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/**
 * Google-Account-style storage card: total used / total available, with a
 * single segmented progress bar — green for Loomi's own message backup,
 * light orange for everything else in the account's Drive/Gmail/Photos quota.
 */
@Composable
fun DriveStorageCard(driveBackup: DriveBackupManager) {
    val isDark = isSystemInDarkTheme()
    var usage by remember { mutableStateOf<DriveStorageUsage?>(null) }

    LaunchedEffect(Unit) {
        driveBackup.fetchStorageUsage { usage = it }
    }

    val totalBytes = usage?.totalBytes ?: DriveBackupManager.DEFAULT_TOTAL_BYTES
    val usedBytes = usage?.usedBytes ?: 0L
    val messageBytes = (usage?.appUsedBytes ?: 0L).coerceAtMost(usedBytes)
    val otherBytes = (usedBytes - messageBytes).coerceAtLeast(0L)

    val messageFraction = if (totalBytes > 0) (messageBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
    val otherFraction = if (totalBytes > 0) (otherBytes.toFloat() / totalBytes).coerceIn(0f, 1f - messageFraction) else 0f

    val animatedMessageFraction by animateFloatAsState(messageFraction, tween(600), label = "msg_storage_frac")
    val animatedOtherFraction by animateFloatAsState(otherFraction, tween(600), label = "other_storage_frac")

    val messageColor = Color(0xFF81C784)   // light green — Message Data
    val otherColor = Color(0xFFFFCC80)     // light orange — Other Data
    val trackColor = if (isDark) Color.White.copy(alpha = 0.08f) else Color(0xFFE3E8EA)

    fun formatBytes(bytes: Long): String {
        val gb = bytes / (1024.0 * 1024.0 * 1024.0)
        return if (gb >= 0.1) String.format(Locale.US, "%.2f GB", gb)
        else "${(bytes / (1024.0 * 1024.0)).roundToInt()} MB"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(if (isDark) Color(0xFF1C1C1E) else Color(0xFFFBF7FC))
            .padding(18.dp)
    ) {
        Text(
            "Your storage is shared across Google\nDrive, Gmail, and Photos",
            fontSize = 14.sp,
            lineHeight = 19.sp,
            color = if (isDark) Color.White.copy(0.7f) else Color(0xFF5B5B5B)
        )

        Spacer(Modifier.height(18.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom
        ) {
            Text(
                formatBytes(usedBytes),
                fontSize = 26.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                "${formatBytes(totalBytes)} total",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (isDark) Color.White.copy(0.6f) else Color(0xFF6B6B6B)
            )
        }

        Spacer(Modifier.height(10.dp))

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(10.dp)
                .clip(RoundedCornerShape(50))
                .background(trackColor)
        ) {
            val totalWidth = maxWidth
            Row(Modifier.fillMaxHeight()) {
                Box(
                    Modifier
                        .width((totalWidth * animatedMessageFraction).coerceAtLeast(0.dp))
                        .fillMaxHeight()
                        .background(messageColor)
                )
                Box(
                    Modifier
                        .width((totalWidth * animatedOtherFraction).coerceAtLeast(0.dp))
                        .fillMaxHeight()
                        .background(otherColor)
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(messageColor))
            Spacer(Modifier.width(6.dp))
            Text(
                "Message Data  ${(messageFraction * 100).roundToInt()}%",
                fontSize = 12.sp,
                color = if (isDark) Color.White.copy(0.75f) else Color(0xFF5B5B5B)
            )
            Spacer(Modifier.width(18.dp))
            Box(Modifier.size(8.dp).clip(CircleShape).background(otherColor))
            Spacer(Modifier.width(6.dp))
            Text(
                "Other Data  ${(otherFraction * 100).roundToInt()}%",
                fontSize = 12.sp,
                color = if (isDark) Color.White.copy(0.75f) else Color(0xFF5B5B5B)
            )
        }
    }
}

@Composable
fun SettingRow(title: String, isNew: Boolean = false, onClick: () -> Unit) {
    val isDark = isSystemInDarkTheme()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, modifier = Modifier.weight(1f), fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurface)
        if (isNew) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (isDark) Color(0xFF2E7D32).copy(0.4f) else Color(0xCCA5D6A7))
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text("NEW", fontSize = 11.sp, color = if (isDark) Color.White else Color.Black)
            }
            Spacer(Modifier.width(8.dp))
        }
        Icon(Icons.Default.KeyboardArrowRight, contentDescription = null, tint = if (isDark) Color.White.copy(0.4f) else Color(0x80171616))
    }
}
