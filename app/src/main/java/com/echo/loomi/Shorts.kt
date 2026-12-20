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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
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

// Only LATEST songs: anything uploaded more than this many days ago is dropped.
private const val MAX_AGE_DAYS = 90

// Trending = already watched by many people. Videos below this view count are dropped.
private const val MIN_VIEWS = 10_000L

// A normal music video is between these lengths. Shorts and long jukeboxes are dropped.
private const val MIN_SECONDS = 90
private const val MAX_SECONDS = 720

// Raise this number whenever the filter rules change: the saved list on the phone is then cleared once,
// so videos that were saved by an older, weaker filter never play again.
private const val FILTER_VERSION = 4

// Call once in MainActivity.onCreate: prefetchShorts(applicationContext)
fun prefetchShorts(context: Context) {
    val app = context.applicationContext
    Handler(Looper.getMainLooper()).post { runCatching { WebView(app).destroy() } }
    CoroutineScope(Dispatchers.IO).launch { runCatching { ShortsRepo.nextBatch(app) } }
}

@SuppressLint("SetJavaScriptEnabled")
@Suppress("DEPRECATION")
@Composable
fun ShortsScreen(onBack: () -> Unit) {
    val appContext = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    BackHandler { onBack() }
    ImmersiveMode()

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

                    val startIds = ShortsRepo.startIds(appContext)
                    loadDataWithBaseURL(
                        SHORTS_DOMAIN,
                        shortsHtml(startIds),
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
    }
}

private class ShortsBridge(
    private val onNeedMore: () -> Unit,
    private val onWatched: (String) -> Unit
) {
    @JavascriptInterface
    fun needMore() = onNeedMore()

    @JavascriptInterface
    fun watched(id: String) = onWatched(id)
}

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

private fun shortsHtml(initialIds: List<String>): String = """
<!DOCTYPE html>
<html>
<head>
<meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">
<link rel="preconnect" href="https://www.youtube.com">
<link rel="preconnect" href="https://i.ytimg.com">
<link rel="preconnect" href="https://s.ytimg.com">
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
  s.thumb.style.backgroundImage = 'none';
  setThumb(s, s.vid);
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

// The minus words remove most unwanted results during the search itself.
private const val EXCLUDE =
    " -lyric -lyrical -jukebox -reaction -status -cover -remix -karaoke -shorts -reels -hindi -telugu -malayalam -kannada"

private class Source(
    val query: String = "",
    val order: String = "relevance",
    val recentDays: Int = 0,      // > 0: only videos uploaded in the last N days (trending / new)
    val chart: Boolean = false    // true: YouTube's own "trending music" chart instead of a search
)

private class ApiPage(val ids: List<String>, val nextToken: String, val details: JSONArray? = null)

private object ShortsRepo {
    // Latest + trending Tamil songs only. Every search is limited to recent uploads and sorted by views.
    // First = YouTube's own trending music chart (costs 1 quota unit, changes daily).
    private val sources = listOf(
        Source(chart = true),
        Source("tamil trending songs video", order = "viewCount", recentDays = 30),
        Source("tamil new movie video songs", order = "viewCount", recentDays = 60),
        Source("tamil latest video songs", order = "date", recentDays = 14),
        Source("kollywood trending video song", order = "viewCount", recentDays = 90),
        Source("tamil new album song music video", order = "viewCount", recentDays = 60),
        Source("tamil new official video song", order = "viewCount", recentDays = 45)
    )

    private var prefs: SharedPreferences? = null
    private val watched = LinkedHashSet<String>()
    private val queue = LinkedHashSet<String>()

    private val fetchLock = Mutex()
    private var sourceIndex = 0
    private var pageToken = ""

    @Synchronized
    private fun ensure(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences("tamil_songs_cache", Context.MODE_PRIVATE)
        prefs = p
        watched.addAll(split(p.getString("watched", "")))
        if (p.getInt("filter_version", 0) < FILTER_VERSION) {
            // Old saved list came from an older, weaker filter: throw it away once.
            p.edit().remove("queue").putInt("filter_version", FILTER_VERSION).apply()
        } else {
            queue.addAll(split(p.getString("queue", "")))
        }
    }

    private fun split(s: String?): List<String> = s.orEmpty().split(',').filter { it.isNotEmpty() }

    private fun save() {
        prefs?.edit()
            ?.putString("queue", queue.joinToString(","))
            ?.putString("watched", watched.joinToString(","))
            ?.apply()
    }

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

    private fun nextSource() {
        sourceIndex++
        pageToken = ""
    }

    /** New videos not seen before. null = network/API error. Empty = nothing suitable found right now. */
    suspend fun nextBatch(context: Context): List<String>? = fetchLock.withLock {
        withContext(Dispatchers.IO) { fetchNext(context) }
    }

    private fun fetchNext(context: Context): List<String>? {
        ensure(context)
        for (attempt in 0 until 3) {
            val source = sources[sourceIndex % sources.size]
            val page = if (source.chart) fetchChart(pageToken) else fetchSearch(source, pageToken)
            if (page == null) {
                nextSource()
                if (source.chart) continue   // chart not available: just use the next source
                return null
            }
            pageToken = page.nextToken
            if (pageToken.isEmpty()) nextSource()

            val good: List<String> = if (page.details != null) {
                // Trending chart is for all of India: keep ONLY clearly Tamil videos.
                filterItems(page.details, strictTamil = true)
            } else {
                // Search was already Tamil + Music + embeddable. Check again; if the check cannot run,
                // still play the search result so videos never stop.
                filterMusicVideos(page.ids) ?: page.ids
            }
            val fresh = addToQueue(good)
            if (fresh.isNotEmpty()) return fresh
        }
        return emptyList()
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Network
// ─────────────────────────────────────────────────────────────────────────────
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

private fun daysAgoIso(days: Int): String {
    val format = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
    format.timeZone = TimeZone.getTimeZone("UTC")
    return format.format(Date(System.currentTimeMillis() - days * 86_400_000L))
}

private fun fetchSearch(source: Source, pageToken: String): ApiPage? {
    val q = URLEncoder.encode(source.query + EXCLUDE, "UTF-8")
    val token = if (pageToken.isNotEmpty()) "&pageToken=" + URLEncoder.encode(pageToken, "UTF-8") else ""
    val recent = if (source.recentDays > 0) {
        "&publishedAfter=" + URLEncoder.encode(daysAgoIso(source.recentDays), "UTF-8")
    } else ""
    val body = httpGet(
        "https://www.googleapis.com/youtube/v3/search" +
            "?part=snippet&q=$q&type=video&videoCategoryId=10" +      // category 10 = Music
            "&videoEmbeddable=true&videoSyndicated=true&order=${source.order}" +
            "&maxResults=50&relevanceLanguage=ta$recent$token&key=$API_KEY"
    ) ?: return null
    val json = runCatching { JSONObject(body) }.getOrNull() ?: return null
    val items = json.optJSONArray("items") ?: return null
    val ids = ArrayList<String>()
    for (i in 0 until items.length()) {
        val id = items.optJSONObject(i)?.optJSONObject("id")?.optString("videoId").orEmpty()
        if (id.isNotEmpty()) ids.add(id)
    }
    return ApiPage(ids, json.optString("nextPageToken", ""))
}

/** YouTube's trending music chart for India. Returns full video details, so no second request is needed. */
private fun fetchChart(pageToken: String): ApiPage? {
    val token = if (pageToken.isNotEmpty()) "&pageToken=" + URLEncoder.encode(pageToken, "UTF-8") else ""
    val body = getVideos("&chart=mostPopular&videoCategoryId=10&regionCode=IN&maxResults=50$token", true)
        ?: return null
    val json = runCatching { JSONObject(body) }.getOrNull() ?: return null
    val items = json.optJSONArray("items") ?: return null
    val ids = ArrayList<String>()
    for (i in 0 until items.length()) {
        val id = items.optJSONObject(i)?.optString("id").orEmpty()
        if (id.isNotEmpty()) ids.add(id)
    }
    return ApiPage(ids, json.optString("nextPageToken", ""), items)
}

private const val VIDEO_FIELDS =
    "items(id,snippet(title,channelTitle,categoryId,publishedAt,defaultLanguage,defaultAudioLanguage,liveBroadcastContent,tags)," +
        "contentDetails(duration),status(embeddable,privacyStatus),statistics(viewCount))"

/** videos.list with a small response. If YouTube rejects the "fields" part, it asks again without it. */
private fun getVideos(params: String, withNext: Boolean): String? {
    val base = "https://www.googleapis.com/youtube/v3/videos?part=snippet,contentDetails,status,statistics$params&key=$API_KEY"
    val fields = if (withNext) "nextPageToken,$VIDEO_FIELDS" else VIDEO_FIELDS
    return httpGet(base + "&fields=" + URLEncoder.encode(fields, "UTF-8")) ?: httpGet(base)
}

// ─────────────────────────────────────────────────────────────────────────────
// Music-video check (every video is looked up again before it can play):
//   - YouTube category is Music, public, embeddable, not a live stream
//   - uploaded in the last MAX_AGE_DAYS days, and at least MIN_VIEWS views
//   - normal song length (MIN_SECONDS..MAX_SECONDS)
//   - title is not lyric / audio / jukebox / teaser / trailer / reaction / cover / remix / live etc.
//   - Tamil: from a Tamil search, kept unless it is clearly another language.
//           from the India-wide trending chart, kept only with a clear Tamil sign
//           (Tamil audio language, Tamil letters, or "tamil"/"kollywood" in title, tags or channel).
// ─────────────────────────────────────────────────────────────────────────────
private val BLOCKED_TITLE = Regex(
    "\\b(lyric|lyrics|lyrical|jukebox|reaction|cover|remix|mashup|karaoke|instrumental|status|shorts|reels|" +
        "teaser|trailer|promo|glimpse|making|behind the scenes|bts|audio|live|concert|unplugged|interview|" +
        "scene|scenes|comedy|full movie|review|bgm|ringtone|whatsapp|tutorial|dj)\\b"
)
private val OTHER_LANGUAGE = Regex("\\b(telugu|hindi|malayalam|kannada|bengali|punjabi|marathi|bhojpuri|korean|spanish)\\b")

private fun filterMusicVideos(ids: List<String>): List<String>? {
    if (ids.isEmpty()) return emptyList()
    val body = getVideos("&id=" + ids.take(50).joinToString(","), false) ?: return null
    val items = runCatching { JSONObject(body).optJSONArray("items") }.getOrNull() ?: return null
    return filterItems(items, strictTamil = false)
}

private fun filterItems(items: JSONArray, strictTamil: Boolean): List<String> {
    val out = ArrayList<String>()
    for (i in 0 until items.length()) {
        val item = items.optJSONObject(i) ?: continue
        if (isTamilMusicVideo(item, strictTamil)) out.add(item.optString("id"))
    }
    return out
}

private fun isTamilMusicVideo(item: JSONObject, strictTamil: Boolean): Boolean {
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

    // Latest only: reject old songs, even if they are trending again today.
    val age = ageInDays(snippet.optString("publishedAt"))
    if (age != null && age > MAX_AGE_DAYS) return false

    // Trending only: reject videos almost nobody has watched. (Hidden view counts are allowed.)
    val views = item.optJSONObject("statistics")?.optString("viewCount")?.toLongOrNull()
    if (views != null && views < MIN_VIEWS) return false

    val title = snippet.optString("title").lowercase()
    if (BLOCKED_TITLE.containsMatchIn(title)) return false

    val channel = snippet.optString("channelTitle").lowercase()
    val audioLang = snippet.optString("defaultAudioLanguage").lowercase()
    val textLang = snippet.optString("defaultLanguage").lowercase()
    val tagText = snippet.optJSONArray("tags")?.toString().orEmpty().lowercase()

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

    if (strictTamil && !tamilCue) return false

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
