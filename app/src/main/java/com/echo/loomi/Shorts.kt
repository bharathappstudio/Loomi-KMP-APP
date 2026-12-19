package com.echo.loomi

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class ShortVideo(
    val id: String,
    val title: String,
    val channelTitle: String,
    val description: String
)

// How many videos ahead/behind are kept loaded (muted + paused) so the next swipe is instant.
// 1 = smooth on most phones. Raise to 2 only on strong devices (each page is a WebView).
private const val PRELOAD_PAGES = 1

// Start loading more videos when the user is this close to the end of the list.
private const val LOAD_MORE_THRESHOLD = 6

// ─────────────────────────────────────────────────────────────────────────────
// Screen: video only. No spinner, no buttons, no text, no system bars.
// ─────────────────────────────────────────────────────────────────────────────
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ShortsScreen(onBack: () -> Unit) {
    val videos = remember { mutableStateListOf<ShortVideo>() }
    val seenIds = remember { HashSet<String>() }
    val feed = remember { ShortsFeed() }
    val scope = rememberCoroutineScope()
    val pagerState = rememberPagerState(pageCount = { videos.size })

    BackHandler { onBack() }
    ImmersiveMode()

    // Adds only videos we haven't seen yet. Returns how many were added.
    fun addNew(batch: List<ShortVideo>): Int {
        var added = 0
        for (v in batch.shuffled()) {
            if (seenIds.add(v.id)) {
                videos.add(v)
                added++
            }
        }
        return added
    }

    LaunchedEffect(Unit) {
        // Fetch real videos right away. If the network is slow (>2.5s), start with the
        // fallback list so the screen is never empty, and add the fetched ones when they arrive.
        val firstJob = async { feed.nextBatch() }
        val first = withTimeoutOrNull(2500) { firstJob.await() }
        if (!first.isNullOrEmpty()) addNew(first) else addNew(fallbackVideos())
        if (first == null) addNew(firstJob.await())

        // Infinite scroll: keep loading new videos before the user reaches the end.
        snapshotFlow { pagerState.currentPage }.collect { page ->
            if (page >= videos.size - LOAD_MORE_THRESHOLD) {
                val added = addNew(feed.nextBatch())
                // Offline / quota used up / nothing new -> replay already-seen videos so it never ends.
                if (added == 0 && videos.isNotEmpty()) {
                    videos.addAll(videos.toList().shuffled())
                }
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        VerticalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            beyondViewportPageCount = PRELOAD_PAGES,
            pageSpacing = 0.dp,
            contentPadding = PaddingValues(0.dp)
        ) { page ->
            ShortVideoPlayer(
                video = videos[page],
                isVisible = pagerState.currentPage == page,
                onVideoEnd = {
                    // Auto-next. Only the video on screen is allowed to move the pager.
                    scope.launch {
                        if (pagerState.currentPage == page && page + 1 < videos.size) {
                            pagerState.animateScrollToPage(
                                page + 1,
                                animationSpec = tween(durationMillis = 250, easing = FastOutSlowInEasing)
                            )
                        }
                    }
                }
            )
        }
    }
}

// Hides the status bar + navigation bar so only the video is on screen.
// (Swipe from the edge shows them briefly. They come back when leaving this screen.)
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

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

// ─────────────────────────────────────────────────────────────────────────────
// One video page. Only a WebView. Nothing drawn on top.
// ─────────────────────────────────────────────────────────────────────────────
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ShortVideoPlayer(video: ShortVideo, isVisible: Boolean, onVideoEnd: () -> Unit) {
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var isPlayerReady by remember { mutableStateOf(false) }
    val currentOnVideoEnd by rememberUpdatedState(onVideoEnd)

    // Tell the page whether it is the one on screen. Off-screen pages stay muted + paused
    // (but already buffered), the on-screen page plays with sound.
    LaunchedEffect(isVisible, isPlayerReady) {
        if (isPlayerReady) {
            webViewRef?.evaluateJavascript("setActive($isVisible);", null)
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { context ->
                WebView(context).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    keepScreenOn = true // standby: screen stays awake while videos auto-play

                    addJavascriptInterface(object {
                        @JavascriptInterface
                        fun onVideoEnd() { currentOnVideoEnd() }

                        @JavascriptInterface
                        fun onReady() { isPlayerReady = true }
                    }, "Android")

                    webViewClient = WebViewClient()
                    webChromeClient = WebChromeClient()
                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        loadWithOverviewMode = true
                        useWideViewPort = true
                        mediaPlaybackRequiresUserGesture = false
                        cacheMode = WebSettings.LOAD_DEFAULT
                        mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                        databaseEnabled = true
                        @Suppress("DEPRECATION")
                        setRenderPriority(WebSettings.RenderPriority.HIGH)
                        setGeolocationEnabled(false)
                        allowFileAccess = false
                        allowContentAccess = false
                        userAgentString = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/121.0.6167.164 Mobile Safari/537.36"
                    }
                    setLayerType(android.view.View.LAYER_TYPE_HARDWARE, null)
                    setBackgroundColor(0)

                    val domain = "https://echo-loomi-app.firebaseapp.com"

                    // Quality is NOT forced: YouTube's own adaptive streaming picks the best
                    // quality for the current network speed and changes it live (no buffering).
                    //
                    // The player is made taller than the screen and shifted up, so YouTube's
                    // own title/channel strip (top) and logo strip (bottom) are pushed off-screen.
                    // The video itself keeps the same size and position.
                    val html = """
                        <!DOCTYPE html>
                        <html>
                        <head>
                            <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">
                            <link rel="preconnect" href="https://www.youtube.com">
                            <link rel="preconnect" href="https://i.ytimg.com">
                            <link rel="dns-prefetch" href="https://www.youtube.com">
                            <style>
                                html, body { margin: 0; padding: 0; background: #000; overflow: hidden; width: 100%; height: 100%; }
                                #player { position: absolute; left: 0; top: -72px; width: 100vw; height: calc(100vh + 144px); border: 0; pointer-events: none; opacity: 0; }
                                .playing #player { opacity: 1; }
                            </style>
                        </head>
                        <body>
                            <div id="player"></div>
                            <script>
                                var tag = document.createElement('script');
                                tag.src = "https://www.youtube.com/iframe_api";
                                document.head.appendChild(tag);

                                var player;
                                var active = ${isVisible};
                                var ready = false, started = false, failed = false, restart = false;

                                // Called from the app when this page becomes / stops being the visible one.
                                function setActive(a) {
                                    active = a;
                                    if (!ready) return;
                                    if (a) {
                                        if (restart) { player.seekTo(0, true); restart = false; }
                                        player.unMute();
                                        player.playVideo();
                                        if (started) document.body.classList.add('playing');
                                        if (failed) Android.onVideoEnd();
                                    } else if (started) {
                                        player.pauseVideo();
                                        player.mute();
                                        restart = true;
                                    }
                                }

                                function onYouTubeIframeAPIReady() {
                                    player = new YT.Player('player', {
                                        height: '100%',
                                        width: '100%',
                                        videoId: '${video.id}',
                                        playerVars: {
                                            'autoplay': 1,
                                            'mute': 1,
                                            'controls': 0,
                                            'modestbranding': 1,
                                            'loop': 0,
                                            'rel': 0,
                                            'showinfo': 0,
                                            'iv_load_policy': 3,
                                            'cc_load_policy': 0,
                                            'playsinline': 1,
                                            'fs': 0,
                                            'disablekb': 1,
                                            'origin': '$domain',
                                            'widget_referrer': '$domain'
                                        },
                                        events: {
                                            'onReady': function(event) {
                                                ready = true;
                                                Android.onReady();
                                                if (active) {
                                                    event.target.unMute();
                                                    event.target.playVideo();
                                                }
                                            },
                                            'onStateChange': function(event) {
                                                if (event.data == YT.PlayerState.PLAYING) {
                                                    started = true;
                                                    if (active) {
                                                        document.body.classList.add('playing');
                                                    } else {
                                                        // Preload done: first frames are buffered, wait paused.
                                                        player.pauseVideo();
                                                        restart = true;
                                                    }
                                                } else if (event.data == YT.PlayerState.BUFFERING) {
                                                    if (active) event.target.playVideo();
                                                } else if (event.data == YT.PlayerState.ENDED) {
                                                    // Hide YouTube's end screen, go to next video.
                                                    document.body.classList.remove('playing');
                                                    if (active) {
                                                        Android.onVideoEnd();
                                                        // If there is no next video yet, replay instead of getting stuck.
                                                        setTimeout(function() {
                                                            if (active) { player.seekTo(0, true); player.playVideo(); }
                                                        }, 1500);
                                                    }
                                                }
                                            },
                                            'onError': function() {
                                                failed = true;
                                                if (active) Android.onVideoEnd();
                                            }
                                        }
                                    });
                                }
                            </script>
                        </body>
                        </html>
                    """.trimIndent()

                    loadDataWithBaseURL(domain, html, "text/html", "utf-8", null)
                    webViewRef = this
                }
            },
            update = { /* No-op, handled by LaunchedEffect */ },
            onRelease = {
                it.stopLoading()
                it.destroy()
            },
            modifier = Modifier.fillMaxSize()
        )
    }
}

private fun fallbackVideos(): List<ShortVideo> = listOf(
    ShortVideo("j_S7Yj5QY_o", "Tamil Comedy Short", "TamilFun", "Funny Tamil short"),
    ShortVideo("S-z_pXm6W8s", "Tamil Food Vlog", "VillageCooking", "Traditional Tamil food"),
    ShortVideo("k_PqWp8aM-Y", "Tamil Movie Scene", "TamilCinema", "Popular scene"),
    ShortVideo("m_XyZq9bL1o", "Tamil Nature Vlog", "GreenTamil", "Beautiful Tamil Nadu"),
    ShortVideo("R96_B1-rUic", "Tamil Fun Challenge", "TamilVibe", "Funny game"),
    ShortVideo("w-8yK5rX6oY", "Tamil Street Food", "FoodTamil", "Delicious food"),
    ShortVideo("E7p7O_l4P5w", "Tamil Tech Short", "TechTamil", "Gadget review"),
    ShortVideo("6z6_m_XyZq9", "Tamil Gaming", "TamilGamer", "Pro play"),
    ShortVideo("pXm6W8s_S-z", "Tamil Lifestyle", "VibeTamil", "Daily vlog")
)

// ─────────────────────────────────────────────────────────────────────────────
// Endless feed: walks through search pages (nextPageToken) of love / fun / etc. queries,
// then moves on to the next query. Never repeats the same page.
// ─────────────────────────────────────────────────────────────────────────────
private const val API_KEY = "AIzaSyAzthkBb-hKb7EnqxaNe4ZGrCeZchamSoI"

private class ShortsFeed {
    private val queries = listOf(
        "tamil+love+shorts",
        "tamil+love+status+shorts",
        "tamil+love+song+shorts",
        "tamil+fun+shorts",
        "tamil+comedy+shorts",
        "tamil+funny+shorts",
        "tamil+shorts",
        "tamil+vlog+shorts",
        "tamil+food+shorts",
        "tamil+gaming+shorts",
        "tamil+tech+shorts",
        "tamil+status+shorts"
    ).shuffled()

    private var queryIndex = 0
    private var pageToken = ""

    suspend fun nextBatch(): List<ShortVideo> = withContext(Dispatchers.IO) {
        val query = queries[queryIndex % queries.size]
        val page = fetchPage(query, pageToken)
        if (page == null) {
            // Error (offline / quota): try a different query next time.
            queryIndex++
            pageToken = ""
            emptyList<ShortVideo>()
        } else {
            pageToken = page.nextToken
            if (pageToken.isEmpty()) queryIndex++ // this query is finished, go to the next one
            page.videos
        }
    }
}

private class ApiPage(val videos: List<ShortVideo>, val nextToken: String)

private fun fetchPage(query: String, pageToken: String): ApiPage? {
    var connection: HttpURLConnection? = null
    return try {
        val tokenParam = if (pageToken.isNotEmpty()) "&pageToken=$pageToken" else ""
        val urlString = "https://www.googleapis.com/youtube/v3/search" +
            "?part=snippet&q=$query&type=video&videoDuration=short" +
            "&videoEmbeddable=true&videoSyndicated=true" + // only videos that can actually play in our player
            "&maxResults=50&relevanceLanguage=ta$tokenParam&key=$API_KEY"

        val conn = URL(urlString).openConnection() as HttpURLConnection
        connection = conn
        conn.requestMethod = "GET"
        conn.connectTimeout = 5000
        conn.readTimeout = 5000

        if (conn.responseCode != 200) {
            val error = conn.errorStream?.bufferedReader()?.use { it.readText() }
            android.util.Log.e("ShortsAPI", "Error ${conn.responseCode}: $error")
            return null
        }

        val response = conn.inputStream.bufferedReader().use { it.readText() }
        val json = JSONObject(response)
        val items = json.optJSONArray("items") ?: return null

        val videoList = mutableListOf<ShortVideo>()
        for (i in 0 until items.length()) {
            val item = items.getJSONObject(i)
            val videoId = item.optJSONObject("id")?.optString("videoId").orEmpty()
            if (videoId.isEmpty()) continue
            val snippet = item.optJSONObject("snippet") ?: continue
            videoList.add(
                ShortVideo(
                    videoId,
                    snippet.optString("title"),
                    snippet.optString("channelTitle"),
                    snippet.optString("description")
                )
            )
        }
        ApiPage(videoList, json.optString("nextPageToken", ""))
    } catch (e: Exception) {
        android.util.Log.e("ShortsAPI", "Failed to fetch shorts", e)
        null
    } finally {
        connection?.disconnect()
    }
}
