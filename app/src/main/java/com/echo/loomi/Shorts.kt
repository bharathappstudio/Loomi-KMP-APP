package com.echo.loomi

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.text.HtmlCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

// Kept so existing callers continue compiling.
data class ShortVideo(
    val id: String,
    val title: String,
    val channelTitle: String,
    val description: String
)

private const val SHORTS_DOMAIN = "https://echo-loomi-app.firebaseapp.com"
private const val API_KEY = "AIzaSyAzthkBb-hKb7EnqxaNe4ZGrCeZchamSoI"

// A normal music video is between these lengths. Shorts and long jukeboxes are dropped.
private const val MIN_SECONDS = 90
private const val MAX_SECONDS = 720

// Videos almost nobody watched are dropped.
private const val MIN_VIEWS = 10_000L

// Raise this number whenever the rules change: the saved list on the phone is then cleared once.
private const val FILTER_VERSION = 7

private val InkColor = Color(0xFF0B0B0F)
private val MutedColor = Color(0xFF6E6E7A)
private val ChipColor = Color(0xFFF1F1F4)
private val SkeletonColor = Color(0xFFEDEDF0)

// ---- picture addresses (all from YouTube, no key needed) ----
// hqdefault = small + fast (about 25 KB). hq720 = sharp, used on top of it for the big picture.
private fun thumbUrl(id: String) = "https://i.ytimg.com/vi/$id/hqdefault.jpg"
private fun sharpUrl(id: String) = "https://i.ytimg.com/vi/$id/hq720.jpg"

/** Starts loading pictures into the phone's image cache, so they show at once later. */
private fun prefetchImages(context: Context, urls: List<String>) {
    val loader = context.imageLoader
    for (url in urls) {
        loader.enqueue(ImageRequest.Builder(context).data(url).build())
    }
}

// Call once in MainActivity.onCreate: prefetchShorts(applicationContext)
fun prefetchShorts(context: Context) {
    val app = context.applicationContext
    Handler(Looper.getMainLooper()).post { runCatching { WebView(app).destroy() } }
    CoroutineScope(Dispatchers.IO).launch {
        runCatching {
            if (ShortsRepo.savedTags(app).isNotEmpty()) {
                if (ShortsRepo.currentSongs(app, 12).size < 12) ShortsRepo.nextBatch(app)
                prefetchImages(app, ShortsRepo.currentSongs(app, 12).map { thumbUrl(it.id) })
            }
        }
    }
}

// =====================================================================================
//  FLOW:   1) PICK  white screen: choose favourites, bottom "Next" button
//          2) LIST  "Made for you": playlist pictures + song names, bottom "Play" button
//          3) PLAY  full screen video only
//  First time: PICK -> LIST -> PLAY.  Next times: PLAY right away (fast).
//  Back from the video goes to the playlist, back from the playlist closes Shorts.
// =====================================================================================
private enum class ShortsStage { PICK, LIST, PLAY }

@Composable
fun ShortsScreen(onBack: () -> Unit) {
    val appContext = LocalContext.current.applicationContext
    val alreadySaved = remember { ShortsRepo.savedTags(appContext).isNotEmpty() }
    var hasSaved by remember { mutableStateOf(alreadySaved) }
    var stage by remember { mutableStateOf(if (alreadySaved) ShortsStage.PLAY else ShortsStage.PICK) }
    var startId by remember { mutableStateOf<String?>(null) }

    when (stage) {
        ShortsStage.PICK -> PreferencePicker(
            initial = ShortsRepo.savedTags(appContext),
            onBack = { if (hasSaved) stage = ShortsStage.LIST else onBack() },
            onDone = { tags ->
                ShortsRepo.saveTags(appContext, tags)
                hasSaved = true
                stage = ShortsStage.LIST
            }
        )

        ShortsStage.LIST -> PlaylistScreen(
            onPlay = { id ->
                startId = id
                stage = ShortsStage.PLAY
            },
            onEdit = { stage = ShortsStage.PICK },
            onBack = onBack
        )

        ShortsStage.PLAY -> ShortsPlayer(
            startId = startId,
            onBack = { stage = ShortsStage.LIST }
        )
    }
}

// =====================================================================================
//  1) PICKER : white screen, chips, "Next" button at the bottom
// =====================================================================================
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PreferencePicker(
    initial: Set<String>,
    onBack: () -> Unit,
    onDone: (Set<String>) -> Unit
) {
    LightSystemBars()
    BackHandler { onBack() }
    var selected by remember { mutableStateOf(initial) }

    Box(modifier = Modifier.fillMaxSize().background(Color.White)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp)
        ) {
            Spacer(Modifier.height(30.dp))
            Text(
                text = "What do you love\nto listen to?",
                color = InkColor,
                fontSize = 32.sp,
                lineHeight = 38.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = "Pick your favourite Tamil actors, music artists, song years and moods. We will suggest songs for you.",
                color = MutedColor,
                fontSize = 15.sp,
                lineHeight = 21.sp
            )
            Spacer(Modifier.height(28.dp))

            TAG_GROUPS.forEach { (title, tags) ->
                Text(
                    text = title,
                    color = InkColor,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(12.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    tags.forEach { tag ->
                        TagChip(
                            label = tag.label,
                            selected = tag.key in selected,
                            onClick = {
                                selected = if (tag.key in selected) selected - tag.key else selected + tag.key
                            }
                        )
                    }
                }
                Spacer(Modifier.height(28.dp))
            }
            Spacer(Modifier.height(110.dp)) // room for the bottom button
        }

        // bottom Next button
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = 0f), Color.White, Color.White)
                    )
                )
                .navigationBarsPadding()
                .padding(start = 22.dp, end = 22.dp, top = 30.dp, bottom = 16.dp)
        ) {
            PrimaryButton(
                text = if (selected.isEmpty()) "Pick at least one" else "Next  ·  ${selected.size} picked",
                enabled = selected.isNotEmpty(),
                onClick = { onDone(selected) }
            )
        }
    }
}

@Composable
private fun TagChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val background by animateColorAsState(
        targetValue = if (selected) InkColor else ChipColor,
        animationSpec = tween(160)
    )
    val textColor by animateColorAsState(
        targetValue = if (selected) Color.White else Color(0xFF1B1B22),
        animationSpec = tween(160)
    )
    Row(
        modifier = Modifier
            .animateContentSize()
            .clip(RoundedCornerShape(22.dp))
            .background(background)
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (selected) {
            CheckIcon(color = Color.White)
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = label,
            color = textColor,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun CheckIcon(color: Color) {
    Canvas(modifier = Modifier.size(14.dp)) {
        val w = this.size.width
        val h = this.size.height
        val path = Path().apply {
            moveTo(w * 0.14f, h * 0.54f)
            lineTo(w * 0.40f, h * 0.78f)
            lineTo(w * 0.86f, h * 0.24f)
        }
        drawPath(
            path = path,
            color = color,
            style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

@Composable
private fun PrimaryButton(
    text: String,
    enabled: Boolean,
    showPlay: Boolean = false,
    onClick: () -> Unit
) {
    val background by animateColorAsState(
        targetValue = if (enabled) InkColor else Color(0xFFD5D5DC),
        animationSpec = tween(200)
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(background)
            .clickable(enabled = enabled) { onClick() },
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (showPlay) {
            PlayTriangle(color = Color.White, size = 16.dp)
            Spacer(Modifier.width(10.dp))
        }
        Text(
            text = text,
            color = Color.White,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun PlayTriangle(color: Color, size: Dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val path = Path().apply {
            moveTo(w * 0.22f, h * 0.1f)
            lineTo(w * 0.9f, h * 0.5f)
            lineTo(w * 0.22f, h * 0.9f)
            close()
        }
        drawPath(path = path, color = color)
    }
}

// =====================================================================================
//  PICTURES : loaded through the phone's image cache, fade in softly
// =====================================================================================
@Composable
private fun ThumbImage(url: String, modifier: Modifier = Modifier, fade: Boolean = true) {
    val context = LocalContext.current
    val request = remember(url, fade) {
        ImageRequest.Builder(context)
            .data(url)
            .crossfade(if (fade) 160 else 0)
            .build()
    }
    AsyncImage(
        model = request,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = modifier
    )
}

// =====================================================================================
//  2) PLAYLIST : "Made for you", big pictures + song names, "Play" button at the bottom
//  Songs saved on the phone show at once. New ones are added as soon as they arrive.
// =====================================================================================
@Composable
private fun PlaylistScreen(
    onPlay: (String?) -> Unit,
    onEdit: () -> Unit,
    onBack: () -> Unit
) {
    val appContext = LocalContext.current.applicationContext
    var songs by remember { mutableStateOf<List<SongMeta>?>(null) }
    var reload by remember { mutableStateOf(0) }
    val summary = remember {
        ShortsRepo.savedTags(appContext).mapNotNull { TAGS_BY_KEY[it]?.label }.joinToString("  ·  ")
    }

    LightSystemBars()
    BackHandler { onBack() }
    LaunchedEffect(reload) {
        songs = null
        val saved = ShortsRepo.currentSongs(appContext, 30)
        if (saved.isNotEmpty()) songs = saved                 // instant: already on the phone
        ShortsRepo.fillUp(appContext, minCount = 12) {        // more songs: shown as soon as they arrive
            songs = ShortsRepo.currentSongs(appContext, 30)
        }
        if (songs == null) songs = emptyList()
    }

    val list = songs
    Box(modifier = Modifier.fillMaxSize().background(Color.White)) {
        Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 22.dp, end = 16.dp, top = 24.dp, bottom = 18.dp),
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Made for you",
                        color = InkColor,
                        fontSize = 32.sp,
                        fontWeight = FontWeight.Bold
                    )
                    if (summary.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = summary,
                            color = MutedColor,
                            fontSize = 14.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(ChipColor)
                        .clickable { onEdit() }
                        .padding(horizontal = 16.dp, vertical = 9.dp)
                ) {
                    Text(
                        text = "Edit",
                        color = InkColor,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            when {
                list == null -> SkeletonGrid()

                list.isEmpty() -> Column(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = "Could not load songs",
                        color = InkColor,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Check your internet and try again.",
                        color = MutedColor,
                        fontSize = 15.sp
                    )
                    Spacer(Modifier.height(20.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(24.dp))
                            .background(InkColor)
                            .clickable { reload++ }
                            .padding(horizontal = 28.dp, vertical = 13.dp)
                    ) {
                        Text(
                            text = "Try again",
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                else -> LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 120.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    item(key = "hero_" + list.first().id, span = { GridItemSpan(maxLineSpan) }) {
                        HeroTile(song = list.first(), onClick = { onPlay(list.first().id) })
                    }
                    items(list.drop(1), key = { it.id }) { song ->
                        SmallTile(song = song, onClick = { onPlay(song.id) })
                    }
                }
            }
        }

        if (!list.isNullOrEmpty()) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.White.copy(alpha = 0f), Color.White, Color.White)
                        )
                    )
                    .navigationBarsPadding()
                    .padding(start = 22.dp, end = 22.dp, top = 30.dp, bottom = 16.dp)
            ) {
                PrimaryButton(
                    text = "Play",
                    enabled = true,
                    showPlay = true,
                    onClick = { onPlay(list.first().id) }
                )
            }
        }
    }
}

/** First song: big picture with the name on top of it. */
@Composable
private fun HeroTile(song: SongMeta, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(24.dp))
            .background(SkeletonColor)
            .clickable { onClick() }
    ) {
        ThumbImage(url = thumbUrl(song.id), modifier = Modifier.fillMaxSize())      // fast one first
        ThumbImage(url = sharpUrl(song.id), modifier = Modifier.fillMaxSize())      // sharp one fades in over it
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(120.dp)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f))))
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 16.dp, end = 64.dp, bottom = 14.dp)
        ) {
            Text(
                text = shortTitle(song.title),
                color = Color.White,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (song.channel.isNotEmpty()) {
                Text(
                    text = song.channel,
                    color = Color.White.copy(alpha = 0.78f),
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(14.dp)
                .size(42.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.94f)),
            contentAlignment = Alignment.Center
        ) {
            PlayTriangle(color = InkColor, size = 16.dp)
        }
    }
}

@Composable
private fun SmallTile(song: SongMeta, onClick: () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().clickable { onClick() }) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(16.dp))
                .background(SkeletonColor)
        ) {
            ThumbImage(url = thumbUrl(song.id), modifier = Modifier.fillMaxSize())
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp)
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.92f)),
                contentAlignment = Alignment.Center
            ) {
                PlayTriangle(color = InkColor, size = 12.dp)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = shortTitle(song.title),
            color = InkColor,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (song.channel.isNotEmpty()) {
            Text(
                text = song.channel,
                color = MutedColor,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SkeletonGrid() {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        SkeletonBox(Modifier.fillMaxWidth().aspectRatio(16f / 9f), 24.dp)
        repeat(2) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                repeat(2) {
                    Column(modifier = Modifier.weight(1f)) {
                        SkeletonBox(Modifier.fillMaxWidth().aspectRatio(16f / 9f), 16.dp)
                        Spacer(Modifier.height(10.dp))
                        SkeletonBox(Modifier.fillMaxWidth(0.8f).height(14.dp), 7.dp)
                    }
                }
            }
        }
    }
}

/** Grey block with a light shine that moves across it. */
@Composable
private fun SkeletonBox(modifier: Modifier, corner: Dp) {
    val transition = rememberInfiniteTransition()
    val shine by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1100, easing = LinearEasing))
    )
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(corner))
            .background(
                Brush.linearGradient(
                    colors = listOf(SkeletonColor, Color(0xFFF8F8FA), SkeletonColor),
                    start = Offset(-500f + 1900f * shine, 0f),
                    end = Offset(1900f * shine, 0f)
                )
            )
    )
}

// =====================================================================================
//  3) PLAYER : full screen video only.
//  While the video page starts up, the picture of the first song is shown at once (no black screen).
// =====================================================================================
@SuppressLint("SetJavaScriptEnabled")
@Suppress("DEPRECATION")
@Composable
private fun ShortsPlayer(startId: String?, onBack: () -> Unit) {
    val appContext = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    // Songs for this user. The song picked in the playlist goes first.
    val initialIds = remember {
        val saved = ShortsRepo.startIds(appContext)
        if (startId == null) saved else listOf(startId) + saved.filter { it != startId }
    }
    var posterVisible by remember { mutableStateOf(initialIds.isNotEmpty()) }
    val posterAlpha by animateFloatAsState(
        targetValue = if (posterVisible) 1f else 0f,
        animationSpec = tween(240)
    )

    BackHandler { onBack() }
    ImmersiveMode()

    // safety: the picture never stays longer than 7 seconds
    LaunchedEffect(Unit) {
        delay(7000)
        posterVisible = false
    }

    DisposableEffect(webViewRef) {
        onDispose {
            webViewRef?.evaluateJavascript("pauseAll();", null)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                WebView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    keepScreenOn = true
                    isVerticalScrollBarEnabled = false
                    isHorizontalScrollBarEnabled = false
                    overScrollMode = View.OVER_SCROLL_NEVER

                    addJavascriptInterface(
                        ShortsBridge(
                            onNeedMore = {
                                scope.launch {
                                    val ids = ShortsRepo.nextBatch(appContext).orEmpty()
                                    val payload = JSONArray(ids).toString()
                                    withContext(Dispatchers.Main) {
                                        webViewRef?.evaluateJavascript("addVideos($payload);", null)
                                    }
                                }
                            },
                            onWatched = { id -> ShortsRepo.markWatched(id) },
                            onFirstFrame = { scope.launch { posterVisible = false } }
                        ),
                        "Android"
                    )

                    webViewClient = WebViewClient()
                    webChromeClient = WebChromeClient()
                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        loadWithOverviewMode = true
                        useWideViewPort = true
                        mediaPlaybackRequiresUserGesture = false
                        cacheMode = WebSettings.LOAD_DEFAULT
                        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        databaseEnabled = true
                        setRenderPriority(WebSettings.RenderPriority.HIGH)
                        setGeolocationEnabled(false)
                        allowFileAccess = false
                        allowContentAccess = false
                        userAgentString =
                            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
                    }
                    setLayerType(View.LAYER_TYPE_HARDWARE, null)
                    setBackgroundColor(android.graphics.Color.BLACK)

                    loadDataWithBaseURL(
                        SHORTS_DOMAIN,
                        shortsHtml(initialIds),
                        "text/html",
                        "utf-8",
                        null
                    )
                    webViewRef = this
                }
            },
            update = { webViewRef = it },
            onRelease = {
                it.stopLoading()
                it.destroy()
            }
        )

        // picture of the first song, same size and place as the video: shown at once, fades away
        // when the first video frame is playing
        if (posterAlpha > 0.01f && initialIds.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = posterAlpha }
                    .background(Color.Black)
            ) {
                ThumbImage(
                    url = thumbUrl(initialIds.first()),
                    fade = false,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .align(Alignment.Center)
                )
            }
        }
    }
}

private class ShortsBridge(
    private val onNeedMore: () -> Unit,
    private val onWatched: (String) -> Unit,
    private val onFirstFrame: () -> Unit
) {
    @JavascriptInterface
    fun needMore() = onNeedMore()

    @JavascriptInterface
    fun watched(id: String) = onWatched(id)

    @JavascriptInterface
    fun firstFrame() = onFirstFrame()
}

/** Hides the status bar + navigation bar while the video plays. */
@Composable
private fun ImmersiveMode() {
    val view = LocalView.current
    DisposableEffect(view) {
        val window = view.context.findActivity()?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { controller?.show(WindowInsetsCompat.Type.systemBars()) }
    }
}

/** Dark status bar / navigation bar icons, so they can be seen on the white screens. */
@Composable
private fun LightSystemBars() {
    val view = LocalView.current
    DisposableEffect(view) {
        val window = view.context.findActivity()?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        val oldStatus = controller?.isAppearanceLightStatusBars ?: false
        val oldNav = controller?.isAppearanceLightNavigationBars ?: false
        controller?.isAppearanceLightStatusBars = true
        controller?.isAppearanceLightNavigationBars = true
        onDispose {
            controller?.isAppearanceLightStatusBars = oldStatus
            controller?.isAppearanceLightNavigationBars = oldNav
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** <link rel="preload"> for the first pictures: the video page starts fetching them before its script runs. */
private fun preloadLinks(ids: List<String>): String =
    ids.take(3).joinToString("\n") { id ->
        "<link rel=\"preload\" as=\"image\" href=\"https://i.ytimg.com/vi/$id/mqdefault.jpg\">"
    }

// =====================================================================================
//  THE VIDEO PAGE (one WebView, 3 reused YouTube players, swipe handled in the page)
// =====================================================================================
private fun shortsHtml(initialIds: List<String>): String = """
<!DOCTYPE html>
<html>
<head>
<meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">
<link rel="preconnect" href="https://www.youtube.com">
<link rel="preconnect" href="https://i.ytimg.com">
<link rel="preconnect" href="https://s.ytimg.com">
${preloadLinks(initialIds)}
<style>
html, body {
  margin: 0; padding: 0; width: 100%; height: 100%; background: #000; overflow: hidden;
  overscroll-behavior: none; touch-action: none; -webkit-tap-highlight-color: transparent; user-select: none;
}
.slot {
  position: absolute; left: 0; top: 0; width: 100%; height: 100%; display: none; background: #000;
  will-change: transform; overflow: hidden;
}
.box {
  position: absolute; left: 0; width: 100%; top: 50%; height: 56.25vw; transform: translateY(-50%);
  overflow: hidden; background: #000;
}
.thumb {
  position: absolute; left: 0; top: 0; width: 100%; height: 100%;
  background-position: center; background-repeat: no-repeat; background-size: cover;
  transition: opacity 140ms ease-out;
}
.box iframe {
  position: absolute; left: -2%; top: -84px; width: 104%; height: calc(100% + 168px);
  border: 0; pointer-events: none; opacity: 0; transition: opacity 140ms ease-out;
}
.slot.show iframe { opacity: 1; }
.slot.show .thumb { opacity: 0; }
</style>
</head>
<body>
<div class="slot" id="s0"><div class="box"><div class="thumb"></div><div id="p0"></div></div></div>
<div class="slot" id="s1"><div class="box"><div class="thumb"></div><div id="p1"></div></div></div>
<div class="slot" id="s2"><div class="box"><div class="thumb"></div><div id="p2"></div></div></div>
<script>
var tag = document.createElement('script');
tag.src = 'https://www.youtube.com/iframe_api';
document.head.appendChild(tag);

var SLOTS = 3;
var MIN_SEC = $MIN_SECONDS, MAX_SEC = $MAX_SECONDS;
var list = ${JSONArray(initialIds)};
var seen = {};
for (var q = 0; q < list.length; q++) seen[list[q]] = 1;
var firstSent = false;
var cur = 0, pos = 0, anim = null, asking = false, lastWatched = '', watchdog = null, stuck = null, retryMs = 3000;
var slots = [];
var PV = {
  autoplay: 1, mute: 1, controls: 0, loop: 0, rel: 0, enablejsapi: 1,
  iv_load_policy: 3, cc_load_policy: 0, playsinline: 1, fs: 0, disablekb: 1,
  origin: '$SHORTS_DOMAIN', widget_referrer: '$SHORTS_DOMAIN'
};

for (var n = 0; n < SLOTS; n++) {
  var el = document.getElementById('s' + n);
  slots.push({
    n: n, el: el, thumb: el.querySelector('.thumb'), player: null, ready: false,
    created: '', idx: -1, vid: '', started: false, failed: false, preloaded: false
  });
}

function H() { return window.innerHeight || document.documentElement.clientHeight || 1; }

function render() {
  var h = H();
  for (var n = 0; n < SLOTS; n++) {
    var s = slots[n];
    if (s.idx < 0) continue;
    s.el.style.transform = 'translate3d(0,' + ((s.idx - pos) * h) + 'px,0)';
  }
}

function setThumb(s, vid) {
  var img = new Image();
  img.onload = function() {
    if (s.vid === vid) s.thumb.style.backgroundImage = 'url(' + img.src + ')';
  };
  img.onerror = function() {
    if (s.vid === vid) s.thumb.style.backgroundImage = 'url(https://i.ytimg.com/vi/' + vid + '/mqdefault.jpg)';
  };
  img.src = 'https://i.ytimg.com/vi/' + vid + '/hqdefault.jpg';
}

function assign(k) {
  if (k < 0 || k >= list.length) return;
  var s = slots[k % SLOTS];
  if (s.idx === k && s.vid === list[k]) return;
  s.idx = k;
  s.vid = list[k];
  s.started = false;
  s.failed = false;
  s.preloaded = false;
  s.el.classList.remove('show');      // never show the previous video's last frame
  s.el.style.display = 'block';
  s.thumb.style.backgroundImage = 'url(https://i.ytimg.com/vi/' + s.vid + '/mqdefault.jpg)';   // small + fast first
  setThumb(s, s.vid);                                                                           // sharper one replaces it
  if (s.ready) load(s);
}

function load(s) {
  s.created = s.vid;
  try {
    s.player.mute();
    s.player.loadVideoById({ videoId: s.vid, startSeconds: 0 });
  } catch (e) {}
}

function onState(s, e) {
  if (s.idx < 0 || s.created !== s.vid) return;
  var st = e.data;
  if (st === 1) { // PLAYING
    var dur = 0;
    try { dur = s.player.getDuration(); } catch (x) {}
    if (dur && (dur < MIN_SEC || dur > MAX_SEC)) {   // not a normal song: skip
      try { s.player.pauseVideo(); s.player.mute(); } catch (x) {}
      onErr(s);
      return;
    }
    s.started = true;
    if (s.idx === cur) {
      s.el.classList.add('show');
      try { s.player.unMute(); s.player.setVolume(100); } catch (x) {}
      if (!firstSent) { firstSent = true; try { Android.firstFrame(); } catch (x) {} }
    } else {
      // Preloaded (next/previous): wait paused on the first frames. Restarts from 0 when it becomes current.
      try { s.player.mute(); s.player.pauseVideo(); } catch (x) {}
      s.preloaded = true;
    }
  } else if (st === 5 || st === 3) { // CUED / BUFFERING
    if (s.idx === cur) {
      try { s.player.playVideo(); } catch (x) {}
    }
  } else if (st === 0) { // ENDED
    if (s.idx === cur) {
      s.el.classList.remove('show');   // hides YouTube's end screen with suggested videos
      advance();
    }
  }
}

function onErr(s) {
  s.failed = true;
  if (s.idx === cur) advance();
}

function advance() {
  if (cur + 1 < list.length) { goTo(cur + 1); return; }
  ask();
  var s = slots[cur % SLOTS];
  if (!s.failed) {
    try { s.player.seekTo(0, true); s.player.playVideo(); } catch (e) {}
  }
}

function kickWatchdog() {
  if (watchdog) clearTimeout(watchdog);
  watchdog = setTimeout(function() {
    var s = slots[cur % SLOTS];
    if (!s || s.idx !== cur || !s.ready || s.failed) return;
    try {
      if (s.player.getPlayerState() !== 1) {
        s.player.mute();
        s.player.playVideo();
        setTimeout(function() {
          if (s.idx === cur && s.player.getPlayerState() === 1) {
            s.player.unMute();
            s.player.setVolume(100);
          }
        }, 250);
      }
    } catch (e) {}
  }, 600);
}

// Safety net: if the current video has not started after 10 seconds, skip to the next one.
function kickStuck() {
  if (stuck) clearTimeout(stuck);
  var t = cur, id = list[cur];
  stuck = setTimeout(function () {
    var s = slots[cur % SLOTS];
    if (s && s.idx === t && s.vid === id && !s.started && !s.failed) { s.failed = true; advance(); }
  }, 10000);
}

function activate() {
  for (var n = 0; n < SLOTS; n++) {
    var s = slots[n];
    if (s.idx < 0 || !s.ready) continue;
    if (s.idx === cur) {
      if (s.failed) { advance(); return; }
      try {
        if (s.preloaded) { s.player.seekTo(0, true); s.preloaded = false; }
        s.player.playVideo();
        if (s.started) {
          s.el.classList.add('show');
          s.player.unMute();
          s.player.setVolume(100);
        }
      } catch (e) {}
    } else if (s.started) {
      // Left behind: stop it, so only ONE video plays and uses data.
      try { s.player.mute(); s.player.pauseVideo(); } catch (e) {}
      s.preloaded = true;
    } else {
      try { s.player.mute(); } catch (e) {}
    }
  }
  kickWatchdog();
  kickStuck();
}

function pauseAll() {
  if (watchdog) { clearTimeout(watchdog); watchdog = null; }
  if (stuck) { clearTimeout(stuck); stuck = null; }
  for (var n = 0; n < SLOTS; n++) {
    var s = slots[n];
    if (!s.ready) continue;
    try { s.player.mute(); s.player.pauseVideo(); } catch (e) {}
  }
}

function animateTo(t) {
  if (anim) cancelAnimationFrame(anim);
  var from = pos, start = performance.now(), dur = 220;
  function step(now) {
    var p = Math.min(1, (now - start) / dur);
    var e = 1 - Math.pow(1 - p, 3);
    pos = from + (t - from) * e;
    render();
    if (p < 1) anim = requestAnimationFrame(step);
    else { anim = null; pos = t; render(); }
  }
  anim = requestAnimationFrame(step);
}

function goTo(t) {
  if (!list.length) return;
  t = Math.max(0, Math.min(list.length - 1, t));
  cur = t;
  assign(t); assign(t + 1); assign(t - 1);
  render();
  activate();
  animateTo(t);
  if (list[t] !== lastWatched) { lastWatched = list[t]; Android.watched(list[t]); }
  checkMore();
}

function ask() { if (asking) return; asking = true; Android.needMore(); }
function checkMore() { if (cur >= list.length - 6) ask(); }

function shuffle(a) {
  for (var i = a.length - 1; i > 0; i--) {
    var j = Math.floor(Math.random() * (i + 1)); var t = a[i]; a[i] = a[j]; a[j] = t;
  }
  return a;
}

function addVideos(arr) {
  asking = false;
  var added = 0;
  for (var i = 0; i < arr.length; i++) {
    if (!seen[arr[i]]) { seen[arr[i]] = 1; list.push(arr[i]); added++; }
  }
  if (added > 0) retryMs = 3000;
  if (added === 0) {
    if (!list.length) {                       // nothing yet: retry, waiting a bit longer each time
      setTimeout(ask, retryMs);
      retryMs = Math.min(retryMs * 2, 30000);
      return;
    }
    list = list.concat(shuffle(list.slice()));
  }
  if (slots[0].idx < 0 && list.length) { goTo(0); return; }
  assign(cur + 1);
  var s = slots[cur % SLOTS];
  if (s.failed && cur + 1 < list.length) goTo(cur + 1);
}

var dragging = false, y0 = 0, pos0 = 0, lastY = 0, lastT = 0, vel = 0;
document.addEventListener('touchstart', function (e) {
  if (anim) { cancelAnimationFrame(anim); anim = null; }
  dragging = true; y0 = lastY = e.touches[0].clientY; lastT = e.timeStamp; pos0 = pos; vel = 0;
}, { passive: false });
document.addEventListener('touchmove', function (e) {
  if (!dragging) return;
  e.preventDefault();
  var y = e.touches[0].clientY, dt = e.timeStamp - lastT;
  if (dt > 0) vel = 0.8 * vel + 0.2 * ((lastY - y) / dt);
  lastY = y; lastT = e.timeStamp;
  pos = Math.max(-0.15, Math.min(list.length - 1 + 0.15, pos0 + (y0 - y) / H()));
  render();
}, { passive: false });
function endDrag() {
  if (!dragging) return;
  dragging = false;
  var d = pos - cur, t = cur;
  if (d > 0.2 || vel > 0.35) t = cur + 1;
  else if (d < -0.2 || vel < -0.35) t = cur - 1;
  goTo(t);
}
document.addEventListener('touchend', endDrag);
document.addEventListener('touchcancel', endDrag);
window.addEventListener('resize', render);

function makePlayer(s) {
  var cfg = {
    height: '100%', width: '100%', playerVars: PV,
    events: {
      onReady: function () {
        s.ready = true;
        if (s.idx >= 0 && s.created !== s.vid) load(s);
        activate();
      },
      onStateChange: function (e) { onState(s, e); },
      onError: function () { onErr(s); }
    }
  };
  if (s.idx >= 0) { cfg.videoId = s.vid; s.created = s.vid; }
  s.player = new YT.Player('p' + s.n, cfg);
}
function onYouTubeIframeAPIReady() { for (var n = 0; n < SLOTS; n++) makePlayer(slots[n]); }

if (list.length) { goTo(0); } else { ask(); }
</script>
</body>
</html>
""".trimIndent()


// =====================================================================================
//  WHAT THE USER CAN PICK  (add more names here any time)
// =====================================================================================
private class SongMeta(val id: String, val title: String, val channel: String)

/**
 * kind: "mood" | "actor" | "artist" | "year" (upload year) | "era" (decade, used as search words)
 * words: other spellings / nicknames that count as this pick.
 * not:   text that must NOT count (example: "vijay antony" is not the actor Vijay).
 */
private class Tag(
    val key: String,
    val label: String,
    val kind: String,
    val year: Int = 0,
    val words: List<String> = emptyList(),
    val not: String = ""
) {
    private val matcher: Regex? by lazy {
        if (kind == "year" || kind == "era") {
            null
        } else {
            val list = (if (words.isEmpty()) listOf(label.lowercase()) else words).filter { it.isNotEmpty() }
            Regex("(?<![a-z0-9])(" + list.joinToString("|") { Regex.escape(it) } + ")(?![a-z0-9])")
        }
    }
    private val notRegex: Regex? by lazy { if (not.isEmpty()) null else Regex(not) }

    /** True only if the text (title, channel, tags, description) really talks about this pick. */
    fun matches(text: String): Boolean {
        val m = matcher ?: return true
        val cleaned = notRegex?.replace(text, " ") ?: text
        return m.containsMatchIn(cleaned)
    }
}

private val TAG_GROUPS: List<Pair<String, List<Tag>>> = listOf(
    "Moods & types" to listOf(
        Tag("mood:romantic", "Romantic", "mood", words = listOf("romantic", "romance", "love", "kadhal", "kaadhal", "kaathal", "kadhali")),
        Tag("mood:love", "Love", "mood", words = listOf("love", "lover", "romantic", "kadhal", "kaadhal", "kaathal", "kadhali")),
        Tag("mood:hiphop", "Hip Hop", "mood", words = listOf("hip hop", "hiphop", "hip-hop", "rap", "rapper")),
        Tag("mood:melody", "Melody", "mood", words = listOf("melody", "melodious", "melodic", "melodies")),
        Tag("mood:kuthu", "Kuthu", "mood", words = listOf("kuthu", "koothu", "gaana")),
        Tag("mood:gaana", "Gaana", "mood", words = listOf("gaana", "gana", "kuthu")),
        Tag("mood:sad", "Sad", "mood", words = listOf("sad", "soga", "sogam", "breakup", "heartbreak", "pain", "sorrow", "emotional")),
        Tag("mood:mass", "Mass", "mood", words = listOf("mass", "massive", "swag")),
        Tag("mood:folk", "Folk", "mood", words = listOf("folk", "naattupura", "nattupura", "gramiya", "village")),
        Tag("mood:party", "Party", "mood", words = listOf("party", "club", "dance", "celebration", "kondattam")),
        Tag("mood:motivation", "Motivation", "mood", words = listOf("motivation", "motivational", "inspirational", "inspiring", "success", "dream"))
    ),
    "Tamil actors" to listOf(
        Tag("actor:vijay", "Vijay", "actor", words = listOf("vijay", "thalapathy"),
            not = "vijay (sethupathi|antony|yesudas|prakash|tv|deverakonda|devarakonda|varma|kumar)"),
        Tag("actor:ajith", "Ajith Kumar", "actor", words = listOf("ajith", "ajith kumar")),
        Tag("actor:rajini", "Rajinikanth", "actor", words = listOf("rajinikanth", "rajini", "superstar rajini")),
        Tag("actor:kamal", "Kamal Haasan", "actor", words = listOf("kamal haasan", "kamal hassan", "kamal")),
        Tag("actor:suriya", "Suriya", "actor", words = listOf("suriya", "surya")),
        Tag("actor:dhanush", "Dhanush", "actor", words = listOf("dhanush")),
        Tag("actor:vikram", "Vikram", "actor", words = listOf("vikram", "chiyaan"), not = "vikram (vedha|batra|sarabhai)"),
        Tag("actor:simbu", "Simbu", "actor", words = listOf("simbu", "silambarasan")),
        Tag("actor:sk", "Sivakarthikeyan", "actor", words = listOf("sivakarthikeyan")),
        Tag("actor:karthi", "Karthi", "actor", words = listOf("karthi")),
        Tag("actor:vs", "Vijay Sethupathi", "actor", words = listOf("vijay sethupathi")),
        Tag("actor:ravi", "Jayam Ravi", "actor", words = listOf("jayam ravi", "ravi mohan")),
        Tag("actor:nayanthara", "Nayanthara", "actor", words = listOf("nayanthara")),
        Tag("actor:trisha", "Trisha", "actor", words = listOf("trisha"))
    ),
    "Music artists" to listOf(
        Tag("artist:anirudh", "Anirudh", "artist", words = listOf("anirudh")),
        Tag("artist:arr", "A. R. Rahman", "artist", words = listOf("a. r. rahman", "a.r. rahman", "a r rahman", "ar rahman", "rahman")),
        Tag("artist:yuvan", "Yuvan Shankar Raja", "artist", words = listOf("yuvan shankar raja", "yuvan")),
        Tag("artist:ilaiyaraaja", "Ilaiyaraaja", "artist", words = listOf("ilaiyaraaja", "ilayaraja", "ilaiyaraja", "ilayaraaja", "isaignani")),
        Tag("artist:harris", "Harris Jayaraj", "artist", words = listOf("harris jayaraj", "harris")),
        Tag("artist:gvp", "G. V. Prakash", "artist", words = listOf("g. v. prakash", "g.v. prakash", "gv prakash", "g v prakash")),
        Tag("artist:imman", "D. Imman", "artist", words = listOf("d. imman", "d imman", "imman")),
        Tag("artist:sid", "Sid Sriram", "artist", words = listOf("sid sriram")),
        Tag("artist:santhosh", "Santhosh Narayanan", "artist", words = listOf("santhosh narayanan")),
        Tag("artist:hiphop", "Hiphop Tamizha", "artist", words = listOf("hiphop tamizha", "hip hop tamizha", "hiphop tamizhan")),
        Tag("artist:sai", "Sai Abhyankkar", "artist", words = listOf("sai abhyankkar", "sai abhyankar")),
        Tag("artist:antony", "Vijay Antony", "artist", words = listOf("vijay antony")),
        Tag("artist:shreya", "Shreya Ghoshal", "artist", words = listOf("shreya ghoshal")),
        Tag("artist:chinmayi", "Chinmayi", "artist", words = listOf("chinmayi"))
    ),
    "Years" to listOf(
        Tag("year:2026", "2026", "year", 2026),
        Tag("year:2025", "2025", "year", 2025),
        Tag("year:2024", "2024", "year", 2024),
        Tag("year:2023", "2023", "year", 2023),
        Tag("year:2022", "2022", "year", 2022),
        Tag("era:2010s", "2010s", "era"),
        Tag("era:2000s", "2000s", "era"),
        Tag("era:90s", "90s", "era")
    )
)

private val TAGS_BY_KEY: Map<String, Tag> = TAG_GROUPS.flatMap { it.second }.associateBy { it.key }

// =====================================================================================
//  RECOMMENDATION ENGINE
//  Picks -> YouTube searches -> every video is checked again (really matches the pick,
//  Music, Tamil, song length, views ...) -> shuffled -> saved on the phone.
//  It never runs dry: when nothing new is found, songs are replayed.
// =====================================================================================
private const val EXCLUDE =
    " -lyric -lyrical -jukebox -reaction -status -cover -remix -karaoke -shorts -reels -hindi -telugu -malayalam -kannada"

private val ORDERS = listOf("relevance", "viewCount", "date")

/**
 * One search.
 * after/before = upload date range, maxAgeDays > 0 = drop older videos,
 * tag = the video must really talk about this pick, fromYear..toYear = upload year must be inside.
 */
private class Source(
    val query: String,
    val after: String? = null,
    val before: String? = null,
    val maxAgeDays: Int = 0,
    val tag: Tag? = null,
    val fromYear: Int = 0,
    val toYear: Int = 0
)

private class ApiPage(val items: List<SongMeta>, val nextToken: String)

/** Where a search stopped (next page) and how it is sorted. One per pick. */
private class Cursor(var token: String = "", val order: String = ORDERS.random())

private fun buildSources(selected: List<Tag>): List<Source> {
    val base = selected.filter { it.kind == "mood" || it.kind == "actor" || it.kind == "artist" }
    val years = selected.filter { it.kind == "year" }.map { it.year }.sorted()
    val eras = selected.filter { it.kind == "era" }

    fun words(tag: Tag): String =
        if (tag.kind == "mood") "tamil ${tag.label} video songs" else "${tag.label} tamil video songs"

    val out = ArrayList<Source>()

    // chosen years: only videos uploaded in exactly that year
    for (y in years) {
        if (base.isEmpty()) {
            out.add(Source("tamil video songs $y", yearStartIso(y), yearStartIso(y + 1), fromYear = y, toYear = y))
        } else {
            for (b in base) {
                out.add(Source(words(b), yearStartIso(y), yearStartIso(y + 1), tag = b, fromYear = y, toYear = y))
            }
        }
    }
    // old decades: the decade is part of the search words (upload date does not tell the song year)
    if (eras.isNotEmpty()) {
        if (base.isEmpty()) {
            eras.forEach { out.add(Source("tamil ${it.label} hits video songs")) }
        } else {
            for (b in base) for (e in eras) out.add(Source(words(b) + " " + e.label, tag = b))
        }
    }
    // no year chosen: latest songs of the last 2 years
    if (years.isEmpty() && eras.isEmpty()) {
        val after = daysAgoIso(730)
        base.forEach { out.add(Source(words(it), after = after, maxAgeDays = 730, tag = it)) }
    }
    if (out.isEmpty()) {
        val after = daysAgoIso(90)
        out.add(Source("Tamil Songs 2027", after = after, maxAgeDays = 90))
        out.add(Source("Latest Tamil Hits 2027", after = after, maxAgeDays = 90))
    }
    return out
}

private object ShortsRepo {
    private var prefs: SharedPreferences? = null
    private val watched = LinkedHashSet<String>()                 // already shown
    private val queue = LinkedHashSet<String>()                   // saved, not shown yet
    private val metas = LinkedHashMap<String, SongMeta>()         // names of all known songs (for replay + playlist screen)
    private var tags: Set<String> = emptySet()
    private var sources: List<Source> = emptyList()
    private var generation = 0

    private val fetchLock = Mutex()
    private var sourceIndex = 0
    private val cursors = HashMap<Int, Cursor>()

    @Synchronized
    private fun ensure(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences("tamil_songs_cache", Context.MODE_PRIVATE)
        prefs = p
        tags = split(p.getString("tags", "")).toSet()
        watched.addAll(split(p.getString("watched", "")))
        if (p.getInt("filter_version", 0) < FILTER_VERSION) {
            // Saved list came from older rules: throw it away once.
            p.edit().remove("queue").remove("meta").putInt("filter_version", FILTER_VERSION).apply()
        } else {
            queue.addAll(split(p.getString("queue", "")))
            loadMetas(p.getString("meta", ""))
        }
        rebuildSources()
    }

    private fun split(s: String?): List<String> = s.orEmpty().split(',').filter { it.isNotEmpty() }

    private fun rebuildSources() {
        sources = buildSources(tags.mapNotNull { TAGS_BY_KEY[it] }).shuffled()
        sourceIndex = 0
        cursors.clear()
    }

    private fun loadMetas(text: String?) {
        if (text.isNullOrEmpty()) return
        try {
            val arr = JSONArray(text)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id")
                if (id.isNotEmpty()) metas[id] = SongMeta(id, o.optString("t"), o.optString("c"))
            }
        } catch (e: Exception) {
            android.util.Log.e("ShortsRepo", "meta load failed", e)
        }
    }

    private fun save(withMeta: Boolean = true) {
        val edit = prefs?.edit() ?: return
        edit.putString("tags", tags.joinToString(","))
        edit.putString("queue", queue.joinToString(","))
        edit.putString("watched", watched.joinToString(","))
        if (withMeta) {
            val arr = JSONArray()
            for (m in metas.values) {
                arr.put(JSONObject().put("id", m.id).put("t", m.title).put("c", m.channel))
            }
            edit.putString("meta", arr.toString())
        }
        edit.apply()
    }

    @Synchronized
    fun savedTags(context: Context): Set<String> {
        ensure(context)
        return tags
    }

    /** Saves what the user picked. New picks = a fresh start, so the old saved songs are cleared. */
    @Synchronized
    fun saveTags(context: Context, newTags: Set<String>) {
        ensure(context)
        if (newTags == tags) return
        tags = newTags
        queue.clear()
        metas.clear()
        watched.clear()
        generation++
        rebuildSources()
        save()
    }

    /** Songs for the video screen: saved songs not shown yet, in random order. If all were shown: replay. */
    @Synchronized
    fun startIds(context: Context): List<String> {
        ensure(context)
        val fresh = queue.filter { it !in watched }
        return if (fresh.isNotEmpty()) fresh.shuffled() else metas.keys.toList().shuffled()
    }

    @Synchronized
    fun markWatched(id: String) {
        queue.remove(id)
        watched.remove(id)
        watched.add(id)
        while (watched.size > 600) watched.remove(watched.first())
        save(withMeta = false)
    }

    /** Songs for the playlist screen. Fresh songs first, padded with known songs, so it is never empty. */
    @Synchronized
    fun currentSongs(context: Context, maxCount: Int): List<SongMeta> {
        ensure(context)
        val fresh = queue.filter { it !in watched }.mapNotNull { metas[it] }
        if (fresh.size >= maxCount) return fresh.take(maxCount)
        val used = fresh.map { it.id }.toSet()
        return (fresh + metas.values.filter { it.id !in used }).take(maxCount)
    }

    @Synchronized
    private fun freshCount(context: Context): Int {
        ensure(context)
        return queue.count { it !in watched && metas.containsKey(it) }
    }

    @Synchronized
    private fun addToQueue(items: List<SongMeta>): List<SongMeta> {
        val fresh = items.distinctBy { it.id }.filter { it.id !in watched && it.id !in queue }
        for (m in fresh) {
            queue.add(m.id)
            metas[m.id] = m
        }
        while (queue.size > 300) queue.remove(queue.first())
        while (metas.size > 500) metas.remove(metas.keys.first())
        save()
        return fresh
    }

    @Synchronized
    private fun replayIds(): List<String> = metas.keys.toList().shuffled().take(40)

    /** Loads more songs until there are at least [minCount] fresh ones. [onBatch] runs after each batch. */
    suspend fun fillUp(context: Context, minCount: Int, onBatch: () -> Unit) {
        var tries = 0
        while (tries < 3 && freshCount(context) < minCount) {
            val got = nextBatch(context) ?: break      // null = network problem
            tries++
            if (got.isNotEmpty()) onBatch()
        }
    }

    /** New song ids not seen before. Never "dry": if nothing new is found, known songs come back for replay.
     *  null = network/API error. */
    suspend fun nextBatch(context: Context): List<String>? = fetchLock.withLock {
        withContext(Dispatchers.IO) { fetchNext(context) }
    }

    private fun fetchNext(context: Context): List<String>? {
        ensure(context)
        val gen = synchronized(this) { generation }
        val list = synchronized(this) { sources }
        if (list.isEmpty()) return emptyList()

        for (attempt in 0 until 3) {
            // every page comes from the next pick, so the songs are mixed
            val index = sourceIndex % list.size
            sourceIndex++
            val source = list[index]
            val cursor = cursors.getOrPut(index) { Cursor() }

            val page = fetchSearch(source, cursor.order, cursor.token)
            if (page == null) {
                cursors.remove(index)
                return null
            }
            if (page.nextToken.isEmpty()) cursors.remove(index) else cursor.token = page.nextToken

            // Every video is checked again. If the check cannot run, nothing unchecked is let through.
            val good = filterMusicVideos(page.items, source) ?: return null
            if (gen != synchronized(this) { generation }) return emptyList()   // picks changed meanwhile
            val fresh = addToQueue(good.shuffled())                            // random order
            if (fresh.isNotEmpty()) return fresh.map { it.id }
        }
        return replayIds()
    }
}

// =====================================================================================
//  NETWORK
// =====================================================================================
private fun httpGet(urlString: String): String? {
    var connection: HttpURLConnection? = null
    return try {
        val conn = URL(urlString).openConnection() as HttpURLConnection
        connection = conn
        conn.requestMethod = "GET"
        conn.connectTimeout = 5000
        conn.readTimeout = 5000
        if (conn.responseCode != 200) {
            val error = conn.errorStream?.bufferedReader()?.use { it.readText() }
            android.util.Log.e("ShortsAPI", "HTTP ${conn.responseCode}: $error")
            null
        } else {
            conn.inputStream.bufferedReader().use { it.readText() }
        }
    } catch (e: Exception) {
        android.util.Log.e("ShortsAPI", "Request failed", e)
        null
    } finally {
        connection?.disconnect()
    }
}

private fun isoFormat(): SimpleDateFormat {
    val format = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
    format.timeZone = TimeZone.getTimeZone("UTC")
    return format
}

private fun daysAgoIso(days: Int): String =
    isoFormat().format(Date(System.currentTimeMillis() - days * 86_400_000L))

private fun yearStartIso(year: Int): String = "$year-01-01T00:00:00Z"

private fun cleanTitle(raw: String): String =
    HtmlCompat.fromHtml(raw, HtmlCompat.FROM_HTML_MODE_LEGACY).toString().trim()

/** "Kaavaalaa - Video Song | Jailer | Anirudh" -> "Kaavaalaa" (short name for the playlist screen). */
private fun shortTitle(raw: String): String {
    val first = raw.substringBefore("|").trim()
    val noSuffix = first.replace(
        Regex("(?i)\\s*[-–:(\\[]*\\s*(official\\s+)?(full\\s+)?(music\\s+)?video(\\s+song)?[)\\]]*\\s*$"),
        ""
    ).trim()
    return noSuffix.ifEmpty { first.ifEmpty { raw } }
}

private fun fetchSearch(source: Source, order: String, pageToken: String): ApiPage? {
    val q = URLEncoder.encode(source.query + EXCLUDE, "UTF-8")
    val token = if (pageToken.isNotEmpty()) "&pageToken=" + URLEncoder.encode(pageToken, "UTF-8") else ""
    val after = if (source.after != null) "&publishedAfter=" + URLEncoder.encode(source.after, "UTF-8") else ""
    val before = if (source.before != null) "&publishedBefore=" + URLEncoder.encode(source.before, "UTF-8") else ""
    val body = httpGet(
        "https://www.googleapis.com/youtube/v3/search" +
            "?part=snippet&q=$q&type=video&videoCategoryId=10" +      // category 10 = Music
            "&videoEmbeddable=true&videoSyndicated=true&order=$order" +
            "&maxResults=50&relevanceLanguage=ta$after$before$token&key=$API_KEY"
    ) ?: return null
    val json = runCatching { JSONObject(body) }.getOrNull() ?: return null
    val arr = json.optJSONArray("items") ?: return null
    val items = ArrayList<SongMeta>()
    for (i in 0 until arr.length()) {
        val item = arr.optJSONObject(i) ?: continue
        val id = item.optJSONObject("id")?.optString("videoId").orEmpty()
        if (id.isEmpty()) continue
        val snippet = item.optJSONObject("snippet")
        items.add(
            SongMeta(
                id = id,
                title = cleanTitle(snippet?.optString("title").orEmpty()),
                channel = snippet?.optString("channelTitle").orEmpty()
            )
        )
    }
    return ApiPage(items, json.optString("nextPageToken", ""))
}

private const val VIDEO_FIELDS =
    "items(id,snippet(title,channelTitle,categoryId,publishedAt,defaultLanguage,defaultAudioLanguage," +
        "liveBroadcastContent,tags,description)," +
        "contentDetails(duration),status(embeddable,privacyStatus),statistics(viewCount))"

/** videos.list with a small response. If YouTube rejects the "fields" part, it asks again without it. */
private fun getVideos(params: String): String? {
    val base = "https://www.googleapis.com/youtube/v3/videos?part=snippet,contentDetails,status,statistics$params&key=$API_KEY"
    return httpGet(base + "&fields=" + URLEncoder.encode(VIDEO_FIELDS, "UTF-8")) ?: httpGet(base)
}

// =====================================================================================
//  VIDEO CHECK (every video is looked up again before it can play):
//   - YouTube category is Music, public, embeddable, not a live stream
//   - really about the pick (name / mood word found in title, channel, tags or description)
//   - uploaded in the chosen year / not older than the search allows, and at least MIN_VIEWS views
//   - normal song length (MIN_SECONDS..MAX_SECONDS)
//   - title is not lyric / audio / jukebox / teaser / trailer / reaction / cover / remix / live etc.
//   - Tamil: kept unless it is clearly another language
// =====================================================================================
private val BLOCKED_TITLE = Regex(
    "\\b(lyric|lyrics|lyrical|jukebox|reaction|cover|remix|mashup|karaoke|instrumental|status|shorts|reels|" +
        "teaser|trailer|promo|glimpse|making|behind the scenes|bts|audio|live|concert|unplugged|interview|" +
        "scene|scenes|comedy|full movie|review|bgm|ringtone|whatsapp|tutorial|dj)\\b"
)
private val OTHER_LANGUAGE = Regex("\\b(telugu|hindi|malayalam|kannada|bengali|punjabi|marathi|bhojpuri|korean|spanish)\\b")

private fun filterMusicVideos(items: List<SongMeta>, source: Source): List<SongMeta>? {
    if (items.isEmpty()) return emptyList()
    val body = getVideos("&id=" + items.take(50).joinToString(",") { it.id }) ?: return null
    val arr = runCatching { JSONObject(body).optJSONArray("items") }.getOrNull() ?: return null
    val out = ArrayList<SongMeta>()
    for (i in 0 until arr.length()) {
        val item = arr.optJSONObject(i) ?: continue
        if (isGoodVideo(item, source)) {
            val snippet = item.optJSONObject("snippet")
            out.add(
                SongMeta(
                    id = item.optString("id"),
                    title = cleanTitle(snippet?.optString("title").orEmpty()),
                    channel = snippet?.optString("channelTitle").orEmpty()
                )
            )
        }
    }
    return out
}

private fun isGoodVideo(item: JSONObject, source: Source): Boolean {
    val status = item.optJSONObject("status")
    if (status != null) {
        if (!status.optBoolean("embeddable", true)) return false
        val privacy = status.optString("privacyStatus", "public")
        if (privacy.isNotEmpty() && privacy != "public") return false
    }

    val snippet = item.optJSONObject("snippet") ?: return false
    if (snippet.optString("categoryId") != "10") return false              // 10 = Music
    if (snippet.optString("liveBroadcastContent", "none") != "none") return false

    val duration = item.optJSONObject("contentDetails")?.optString("duration").orEmpty()
    val seconds = parseIsoDuration(duration)
    if (seconds < MIN_SECONDS || seconds > MAX_SECONDS) return false

    val publishedAt = snippet.optString("publishedAt")
    if (source.maxAgeDays > 0) {
        val age = ageInDays(publishedAt)
        if (age != null && age > source.maxAgeDays) return false
    }
    if (source.fromYear > 0) {
        val year = publishedAt.take(4).toIntOrNull()
        if (year != null && (year < source.fromYear || year > source.toYear)) return false
    }

    // Hidden view counts are allowed.
    val views = item.optJSONObject("statistics")?.optString("viewCount")?.toLongOrNull()
    if (views != null && views < MIN_VIEWS) return false

    val title = snippet.optString("title").lowercase()
    if (BLOCKED_TITLE.containsMatchIn(title)) return false

    val channel = snippet.optString("channelTitle").lowercase()
    val audioLang = snippet.optString("defaultAudioLanguage").lowercase()
    val textLang = snippet.optString("defaultLanguage").lowercase()
    val tagText = snippet.optJSONArray("tags")?.toString().orEmpty().lowercase()

    // The pick must be REALLY in the video (not only "close" in YouTube's search).
    val tag = source.tag
    if (tag != null) {
        val text = title + " " + channel + " " + tagText + " " + snippet.optString("description").take(2500).lowercase()
        if (!tag.matches(text)) return false
    }

    // Marked as another language -> reject. (English / unknown labels are often wrong, so they are allowed.)
    val neutral = audioLang.isEmpty() || audioLang.startsWith("en") ||
        audioLang == "und" || audioLang == "zxx" || audioLang == "mul"
    if (!audioLang.startsWith("ta") && !neutral) return false

    val tamilCue = audioLang.startsWith("ta") ||
        textLang.startsWith("ta") ||
        title.any { it in '\u0B80'..'\u0BFF' } ||     // Tamil letters
        "tamil" in title || "kollywood" in title ||
        "tamil" in channel ||
        "tamil" in tagText || "kollywood" in tagText

    if (!tamilCue) {
        // Tamil search result without a clear Tamil sign: drop it only if it clearly names another language.
        if (OTHER_LANGUAGE.containsMatchIn(title) || OTHER_LANGUAGE.containsMatchIn(tagText)) return false
    } else if (OTHER_LANGUAGE.containsMatchIn(title) && "tamil" !in title && !audioLang.startsWith("ta")) {
        return false
    }
    return true
}

/** Days since upload, or null if the date cannot be read. */
private fun ageInDays(publishedAt: String): Long? {
    if (publishedAt.length < 19) return null
    return try {
        val format = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US)
        format.timeZone = TimeZone.getTimeZone("UTC")
        val time = format.parse(publishedAt.substring(0, 19))?.time ?: return null
        (System.currentTimeMillis() - time) / 86_400_000L
    } catch (e: Exception) {
        null
    }
}

/** "PT4M32S" -> 272. Returns 0 if it cannot be read. */
private fun parseIsoDuration(value: String): Int {
    val m = Regex("^PT(?:(\\d+)H)?(?:(\\d+)M)?(?:(\\d+)S)?$").find(value) ?: return 0
    val hours = m.groupValues[1].toIntOrNull() ?: 0
    val minutes = m.groupValues[2].toIntOrNull() ?: 0
    val secs = m.groupValues[3].toIntOrNull() ?: 0
    return hours * 3600 + minutes * 60 + secs
}
