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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

// Kept only so other files that still use it keep compiling.
data class ShortVideo(
    val id: String,
    val title: String,
    val channelTitle: String,
    val description: String
)

private const val SHORTS_DOMAIN = "https://echo-loomi-app.firebaseapp.com"
private const val API_KEY = "AIzaSyAzthkBb-hKb7EnqxaNe4ZGrCeZchamSoI"

// ─────────────────────────────────────────────────────────────────────────────
// CALL THIS ONCE when the app starts (MainActivity.onCreate):
//     prefetchShorts(applicationContext)
// It starts the WebView engine early and saves fresh video IDs on the phone, so when the
// user opens Shorts the first video starts almost instantly.
// ─────────────────────────────────────────────────────────────────────────────
fun prefetchShorts(context: Context) {
    val app = context.applicationContext
    // 1) The first WebView in an app is slow to create. Pay that cost now, not on the Shorts screen.
    Handler(Looper.getMainLooper()).post { runCatching { WebView(app).destroy() } }
    // 2) Fill the on-device queue of unwatched video IDs.
    CoroutineScope(Dispatchers.IO).launch { runCatching { ShortsRepo.nextBatch(app) } }
}

// ─────────────────────────────────────────────────────────────────────────────
// Screen: ONE WebView, nothing else. No spinner, no text, no buttons, no system bars.
// ─────────────────────────────────────────────────────────────────────────────
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ShortsScreen(onBack: () -> Unit) {
    val appContext = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    BackHandler { onBack() }
    ImmersiveMode()

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                WebView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    keepScreenOn = true // standby: screen stays on while videos auto-play
                    isVerticalScrollBarEnabled = false
                    isHorizontalScrollBarEnabled = false
                    overScrollMode = View.OVER_SCROLL_NEVER

                    addJavascriptInterface(
                        ShortsBridge(
                            onNeedMore = {
                                scope.launch {
                                    val ids = ShortsRepo.nextBatch(appContext) ?: emptyList()
                                    webViewRef?.evaluateJavascript("addVideos(${JSONArray(ids)});", null)
                                }
                            },
                            onWatched = { id -> ShortsRepo.markWatched(id) }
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
                        mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                        databaseEnabled = true
                        @Suppress("DEPRECATION")
                        setRenderPriority(WebSettings.RenderPriority.HIGH)
                        setGeolocationEnabled(false)
                        allowFileAccess = false
                        allowContentAccess = false
                        userAgentString = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/121.0.6167.164 Mobile Safari/537.36"
                    }
                    setLayerType(View.LAYER_TYPE_HARDWARE, null)
                    setBackgroundColor(android.graphics.Color.BLACK)

                    // Videos saved on the phone from last time (unwatched only) -> start instantly,
                    // no waiting for the network.
                    val startIds = ShortsRepo.startIds(appContext)
                    loadDataWithBaseURL(SHORTS_DOMAIN, shortsHtml(startIds), "text/html", "utf-8", null)
                    webViewRef = this
                }
            },
            update = { },
            onRelease = {
                it.stopLoading()
                it.destroy()
            }
        )
    }
}

private class ShortsBridge(
    private val onNeedMore: () -> Unit,
    private val onWatched: (String) -> Unit
) {
    @JavascriptInterface
    fun needMore() { onNeedMore() }

    @JavascriptInterface
    fun watched(id: String) { onWatched(id) }
}

// Hides the status bar + navigation bar so only the video is on screen.
// (Swipe from the screen edge shows them briefly. They return when leaving this screen.)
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
// The whole player lives in this one web page.
//
// Why it is fast now:
//  1. YouTube's player script is loaded ONCE. Only 3 players exist (previous / current / next).
//     Going to the next video just calls loadVideoById() on a player that is already running,
//     instead of building a new WebView + new player for every video.
//  2. The next video is loaded muted in the background and paused when its first frames are ready,
//     so a swipe shows a video that is already buffered.
//  3. A video thumbnail is shown the moment a slot gets a video, so the screen is never black
//     while the player is starting (same idea as the "lite YouTube embed" facade).
//  4. Swipe / snap animation is done inside the page, no extra native views to create.
// ─────────────────────────────────────────────────────────────────────────────
private fun shortsHtml(initialIds: List<String>): String = """
<!DOCTYPE html>
<html>
<head>
<meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">
<link rel="preconnect" href="https://www.youtube.com">
<link rel="preconnect" href="https://i.ytimg.com">
<link rel="preconnect" href="https://s.ytimg.com">
<link rel="preconnect" href="https://www.google.com">
<style>
html, body { margin: 0; padding: 0; width: 100%; height: 100%; background: #000; overflow: hidden;
  overscroll-behavior: none; touch-action: none; -webkit-tap-highlight-color: transparent; user-select: none; }
.slot { position: absolute; left: 0; top: 0; width: 100%; height: 100%; display: none; background: #000;
  will-change: transform; overflow: hidden; }
/* 16:9 video area in the middle of the screen. Anything outside it is clipped. */
.box { position: absolute; left: 0; width: 100%; top: 50%; height: 56.25vw; transform: translateY(-50%);
  overflow: hidden; background: #000; }
/* Poster picture shown until the real video is playing. */
.thumb { position: absolute; left: 0; top: 0; width: 100%; height: 100%;
  background-position: center; background-repeat: no-repeat; background-size: cover; }
/* Player is 72px taller on top and bottom, then clipped by .box: YouTube's own title / channel / logo
   strips fall outside the clip, only the video itself stays visible. */
.box iframe { position: absolute; left: 0; top: -72px; width: 100%; height: calc(100% + 144px);
  border: 0; pointer-events: none; opacity: 0; }
.slot.show iframe { opacity: 1; }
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
var MIN_SEC = 100, MAX_SEC = 900;   // a normal song is 1:40 - 15:00
var list = ${JSONArray(initialIds)};
var seen = {};
for (var q = 0; q < list.length; q++) seen[list[q]] = 1;
var cur = 0, pos = 0, anim = null, asking = false, lastWatched = '';
var slots = [];
var PV = {
  autoplay: 1, mute: 1, controls: 0, modestbranding: 1, loop: 0, rel: 0, showinfo: 0,
  iv_load_policy: 3, cc_load_policy: 0, playsinline: 1, fs: 0, disablekb: 1,
  origin: '$SHORTS_DOMAIN', widget_referrer: '$SHORTS_DOMAIN'
};

for (var n = 0; n < SLOTS; n++) {
  var el = document.getElementById('s' + n);
  slots.push({ n: n, el: el, thumb: el.querySelector('.thumb'), player: null, ready: false, created: '',
               idx: -1, vid: '', started: false, failed: false, restart: false });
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

// Give video number k to its slot (slot = k mod 3, so previous/current/next never share a slot).
function assign(k) {
  if (k < 0 || k >= list.length) return;
  var s = slots[k % SLOTS];
  if (s.idx === k) return;
  s.idx = k;
  s.vid = list[k];
  s.started = false; s.failed = false; s.restart = false;
  s.el.classList.remove('show');
  s.el.style.display = 'block';
  s.thumb.style.backgroundImage = 'url(https://i.ytimg.com/vi/' + s.vid + '/mqdefault.jpg)';
  if (s.ready) load(s);
}

function load(s) {
  s.created = s.vid;
  try { s.player.mute(); s.player.loadVideoById(s.vid); } catch (e) {}
}

function vidOf(s) {
  try { return s.player.getVideoData().video_id; } catch (e) { return s.vid; }
}

function onState(s, e) {
  if (s.idx < 0 || vidOf(s) !== s.vid) return;   // ignore events from the previous video
  var st = e.data;
  if (st === 1) {                                 // PLAYING
    var dur = 0;
    try { dur = s.player.getDuration(); } catch (x) {}
    if (dur && (dur < MIN_SEC || dur > MAX_SEC)) {   // not a normal song (a short or a jukebox): skip
      try { s.player.pauseVideo(); s.player.mute(); } catch (x) {}
      onErr(s);
      return;
    }
    s.started = true;
    s.el.classList.add('show');
    if (s.idx === cur) { try { s.player.unMute(); } catch (x) {} }
    else { try { s.player.pauseVideo(); } catch (x) {} s.restart = true; }   // preloaded: wait paused
  } else if (st === 3) {                          // BUFFERING
    if (s.idx === cur) { try { s.player.playVideo(); } catch (x) {} }
  } else if (st === 0) {                          // ENDED
    if (s.idx === cur) { s.el.classList.remove('show'); advance(); }   // hides YouTube end screen
  }
}

function onErr(s) {
  s.failed = true;
  if (s.idx === cur) advance();                   // broken video: skip it
}

function advance() {
  if (cur + 1 < list.length) { goTo(cur + 1); return; }
  ask();                                          // end of list: get more, replay meanwhile
  var s = slots[cur % SLOTS];
  if (!s.failed) { try { s.player.seekTo(0, true); s.player.playVideo(); } catch (e) {} }
}

function playActive(s) {
  if (s.failed) { advance(); return; }
  try {
    if (s.restart) { s.player.seekTo(0, true); s.restart = false; }
    s.player.unMute();
    s.player.playVideo();
  } catch (e) {}
  if (s.started) s.el.classList.add('show');
}

function activate() {
  for (var n = 0; n < SLOTS; n++) {
    var s = slots[n];
    if (s.idx < 0 || !s.ready) continue;
    if (s.idx === cur) { playActive(s); }
    else if (s.started) { try { s.player.pauseVideo(); s.player.mute(); } catch (e) {} s.restart = true; }
  }
}

function animateTo(t) {
  if (anim) cancelAnimationFrame(anim);
  var from = pos, start = performance.now(), dur = 250;
  function step(now) {
    var p = Math.min(1, (now - start) / dur);
    var e = 1 - Math.pow(1 - p, 3);
    pos = from + (t - from) * e;
    render();
    if (p < 1) { anim = requestAnimationFrame(step); } else { anim = null; pos = t; render(); }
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

// Infinite scroll: ask the app for more videos before the end is reached.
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
  if (added === 0) {
    if (!list.length) { setTimeout(ask, 3000); return; }                 // nothing yet (offline?): retry soon
    list = list.concat(shuffle(list.slice()));                           // nothing new: replay, never run out
  }
  if (slots[0].idx < 0 && list.length) { goTo(0); return; }                         // very first start
  assign(cur + 1);
  var s = slots[cur % SLOTS];
  if (s.failed && cur + 1 < list.length) goTo(cur + 1);
}

// ── Swipe handling ──
var dragging = false, y0 = 0, pos0 = 0, lastY = 0, lastT = 0, vel = 0;
document.addEventListener('touchstart', function (e) {
  if (anim) { cancelAnimationFrame(anim); anim = null; }
  dragging = true; y0 = lastY = e.touches[0].clientY; lastT = e.timeStamp; pos0 = pos; vel = 0;
}, { passive: false });
document.addEventListener('touchmove', function (e) {
  if (!dragging) return;
  e.preventDefault();
  var y = e.touches[0].clientY, dt = e.timeStamp - lastT;
  if (dt > 0) vel = 0.8 * vel + 0.2 * ((lastY - y) / dt);   // px per ms, positive = finger moving up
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

// ── YouTube players (created once) ──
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

// ── Boot ──
if (list.length) { goTo(0); } else { ask(); }
</script>
</body>
</html>
""".trimIndent()

// ─────────────────────────────────────────────────────────────────────────────
// Video list: saved on the phone (unwatched IDs) + endless fetching of new ones.
// ─────────────────────────────────────────────────────────────────────────────
private object ShortsRepo {
    // Tamil official video songs only. The minus words remove lyric videos, jukeboxes, covers, etc.
    private const val EXCLUDE = "+-lyric+-lyrical+-jukebox+-reaction+-status+-cover+-remix+-karaoke+-dance+-shorts+-reels"
    private val queries = listOf(
        "tamil+official+video+song",
        "tamil+movie+official+video+song",
        "tamil+new+official+video+song",
        "tamil+hit+official+video+song",
        "tamil+melody+official+video+song",
        "tamil+kuthu+official+video+song",
        "tamil+super+hit+video+songs+hd",
        "tamil+official+video+song+2026",
        "tamil+official+video+song+2025",
        "tamil+official+video+song+2024",
        "tamil+official+video+song+2023",
        "tamil+official+video+song+2022"
    )
    private val orders = listOf("relevance", "viewCount", "date")

    private var prefs: SharedPreferences? = null
    private val watched = LinkedHashSet<String>() // IDs already shown to the user
    private val queue = LinkedHashSet<String>()   // IDs saved for the next fast start

    private val fetchLock = Mutex()
    private var queryIndex = queries.indices.random()
    private var order = orders.random()
    private var pageToken = ""

    @Synchronized
    private fun ensure(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences("tamil_songs_cache", Context.MODE_PRIVATE)
        prefs = p
        watched.addAll(split(p.getString("watched", "")))
        queue.addAll(split(p.getString("queue", "")))
    }

    private fun split(s: String?): List<String> = s.orEmpty().split(',').filter { it.isNotEmpty() }

    private fun save() {
        prefs?.edit()
            ?.putString("queue", queue.joinToString(","))
            ?.putString("watched", watched.joinToString(","))
            ?.apply()
    }

    /** Saved, not-yet-watched videos. Empty only on the very first launch. */
    @Synchronized
    fun startIds(context: Context): List<String> {
        ensure(context)
        return queue.filter { it !in watched }.shuffled()
    }

    @Synchronized
    fun markWatched(id: String) {
        queue.remove(id)
        watched.remove(id)
        watched.add(id)
        while (watched.size > 600) watched.remove(watched.first())
        save()
    }

    @Synchronized
    private fun addToQueue(ids: List<String>): List<String> {
        val fresh = ids.distinct().filter { it !in watched && it !in queue }
        queue.addAll(fresh)
        while (queue.size > 300) queue.remove(queue.first())
        save()
        return fresh
    }

    private fun nextQuery() {
        queryIndex++
        pageToken = ""
        order = orders.random()
    }

    /** New videos not seen before. null = network/API error, empty = nothing new found. */
    suspend fun nextBatch(context: Context): List<String>? = fetchLock.withLock {
        withContext(Dispatchers.IO) { fetchNext(context) }
    }

    private fun fetchNext(context: Context): List<String>? {
        ensure(context)
        for (attempt in 0 until 3) { // skip pages that only contain already-watched videos
            val page = fetchPage(queries[queryIndex % queries.size] + EXCLUDE, order, pageToken)
            if (page == null) {
                nextQuery()
                return null
            }
            pageToken = page.nextToken
            if (pageToken.isEmpty()) nextQuery()
            val fresh = addToQueue(page.ids)
            if (fresh.isNotEmpty()) return fresh
        }
        return emptyList()
    }
}

private class ApiPage(val ids: List<String>, val nextToken: String)

private fun fetchPage(query: String, order: String, pageToken: String): ApiPage? {
    var connection: HttpURLConnection? = null
    return try {
        val tokenParam = if (pageToken.isNotEmpty()) "&pageToken=$pageToken" else ""
        val urlString = "https://www.googleapis.com/youtube/v3/search" +
            "?part=snippet&q=$query&type=video&videoCategoryId=10" + // category 10 = Music
            "&videoEmbeddable=true&videoSyndicated=true&order=$order" + // only videos that can play in our player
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

        val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        val items = json.optJSONArray("items") ?: return null
        val ids = ArrayList<String>()
        for (i in 0 until items.length()) {
            val id = items.getJSONObject(i).optJSONObject("id")?.optString("videoId").orEmpty()
            if (id.isNotEmpty()) ids.add(id)
        }
        ApiPage(ids, json.optString("nextPageToken", ""))
    } catch (e: Exception) {
        android.util.Log.e("ShortsAPI", "Failed to fetch shorts", e)
        null
    } finally {
        connection?.disconnect()
    }
}
