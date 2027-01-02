package com.echo.loomi

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.text.format.DateUtils
import android.util.Base64
import android.util.Log
import android.util.LruCache
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.lerp
import androidx.core.graphics.ColorUtils
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.abs

/*
 * ---------------------------------------------------------------------------------------
 *  STORY CRATE  (Compose version of the Framer "Record Crate")
 *
 *  Every user that has a story = ONE record sleeve (2 users = 2 cards, 4 users = 4 cards).
 *    - the sleeve shows the story photo, the user name and how long ago it was posted
 *    - the top sleeve plays the story song, its vinyl slides out and spins
 *    - swipe / flick the top sleeve, tap the arrows or a thumbnail to shuffle, endless loop
 *    - tap the top sleeve to pause / play
 *
 *  Data comes from Firebase (MainContent fills the story list). To make everything fast:
 *    - StoryImageCache : photos are decoded OFF the main thread at full quality, kept in memory
 *    - StorySongCache  : ONE iTunes request for all songs (preview url + artwork + artist)
 *    - StoryAudioEngine: previews of the top 3 cards are prepared in the background,
 *                        so the song starts the moment a card is on top
 *
 *  Put this file in:  app/src/main/java/com/echo/loomi/StoryCrate.kt
 *  Use:               StoryBottomSheet(stories = storiesList, onDismiss = { ... })
 * ---------------------------------------------------------------------------------------
 */

// =====================================================================================
//  SONG INFO (iTunes) : one request for all songs
// =====================================================================================

class SongInfo(
    val preview: String,
    val artwork: String,
    val artist: String,
    val track: String
)

object StorySongCache {
    /** songId -> info. It is a Compose state map: the UI updates by itself when a song arrives. */
    val info = mutableStateMapOf<Long, SongInfo>()
    private val inFlight = HashSet<Long>()

    suspend fun ensure(ids: Collection<Long>) {
        withContext(Dispatchers.IO) {
            val missing = synchronized(inFlight) {
                ids.filter { it != 0L && !info.containsKey(it) && inFlight.add(it) }
            }
            if (missing.isEmpty()) return@withContext
            try {
                val found = HashSet<Long>()

                // ONE request for many songs: lookup?id=1,2,3
                for (chunk in missing.chunked(100)) {
                    try {
                        for ((id, song) in parse(fetch(chunk.joinToString(",")))) {
                            if (id in chunk && song.preview.isNotEmpty()) {
                                info[id] = song
                                found.add(id)
                            }
                        }
                    } catch (e: Exception) {
                        Log.e("StorySongCache", "batch lookup failed", e)
                    }
                }

                // anything that did not come back by track id: ask one by one
                for (id in missing) {
                    if (id in found) continue
                    try {
                        parse(fetch(id.toString())).firstOrNull()?.let { (_, song) ->
                            if (song.preview.isNotEmpty()) info[id] = song
                        }
                    } catch (e: Exception) {
                        Log.e("StorySongCache", "single lookup failed for $id", e)
                    }
                }
            } finally {
                synchronized(inFlight) { inFlight.removeAll(missing.toSet()) }
            }
        }
    }

    private fun fetch(idParam: String): JSONArray {
        val connection = URL("https://itunes.apple.com/lookup?id=$idParam").openConnection() as HttpURLConnection
        connection.connectTimeout = 6000
        connection.readTimeout = 8000
        try {
            val text = connection.inputStream.bufferedReader().use { it.readText() }
            return JSONObject(text).getJSONArray("results")
        } finally {
            connection.disconnect()
        }
    }

    private fun parse(results: JSONArray): List<Pair<Long, SongInfo>> {
        val out = ArrayList<Pair<Long, SongInfo>>()
        for (i in 0 until results.length()) {
            val item = results.optJSONObject(i) ?: continue
            val trackId = item.optLong("trackId", 0L)
            val id = if (trackId != 0L) trackId else item.optLong("collectionId", 0L)
            out.add(
                id to SongInfo(
                    preview = item.optString("previewUrl"),
                    artwork = item.optString("artworkUrl100").replace("100x100bb", "600x600bb"),
                    artist = item.optString("artistName"),
                    track = item.optString("trackName")
                )
            )
        }
        return out
    }
}

// =====================================================================================
//  STORY PHOTOS : decoded off the main thread, real quality, kept in memory
// =====================================================================================

object StoryImageCache {
    private val cache = object : LruCache<String, ImageBitmap>(
        (Runtime.getRuntime().maxMemory() / 6L).toInt().coerceAtLeast(16 * 1024 * 1024)
    ) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = value.width * value.height * 4
    }

    fun keyOf(story: Story): String = "${story.uid}_${story.timestamp}_${story.image.length}"

    fun get(cacheKey: String): ImageBitmap? = cache.get(cacheKey)

    suspend fun load(story: Story, cacheKey: String = keyOf(story), targetPx: Int = 1080): ImageBitmap? {
        cache.get(cacheKey)?.let { return it }
        val bitmap = withContext(Dispatchers.Default) { decode(story.image, targetPx) }
        if (bitmap != null) cache.put(cacheKey, bitmap)
        return bitmap
    }

    /** Decode all photos in parallel, right after Firebase delivered them. */
    suspend fun prefetch(stories: List<Story>) {
        coroutineScope {
            stories.map { s -> async { load(s) } }.awaitAll()
        }
    }

    /**
     * Full quality: the photo is only shrunk (power of two) while it is still at least [targetPx]
     * on its short side, so it stays sharp on every card.
     */
    private fun decode(base64: String, targetPx: Int): ImageBitmap? {
        return try {
            val clean = if (base64.contains("base64,")) base64.substringAfter("base64,") else base64
            val bytes = Base64.decode(clean, Base64.DEFAULT)

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)

            var sample = 1
            val shortSide = minOf(bounds.outWidth, bounds.outHeight)
            while (shortSide / (sample * 2) >= targetPx) sample *= 2

            val options = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()
        } catch (e: Throwable) {
            Log.e("StoryImageCache", "decode failed", e)
            null
        }
    }
}

// =====================================================================================
//  AUDIO : previews are prepared in the background, so play starts instantly
// =====================================================================================

@Stable
class StoryAudioEngine {
    private val players = HashMap<String, MediaPlayer>()
    private val prepared = HashSet<String>()
    private var wanted: String? = null

    /** url that is playing right now (Compose state) */
    var playingUrl by mutableStateOf<String?>(null)
        private set

    /** Start downloading + preparing a preview (does not block, does not play). */
    fun preload(url: String) {
        if (url.isEmpty() || players.containsKey(url)) return
        val mp = MediaPlayer()
        try {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build()
            )
            mp.setDataSource(url)
            mp.isLooping = true
            mp.setOnPreparedListener {
                prepared.add(url)
                if (wanted == url) startNow(url)
            }
            mp.setOnErrorListener { _, _, _ ->
                drop(url)
                true
            }
            players[url] = mp
            mp.prepareAsync()
        } catch (e: Exception) {
            Log.e("StoryAudioEngine", "preload failed", e)
            try {
                mp.release()
            } catch (ignored: Exception) {
            }
            players.remove(url)
        }
    }

    /** Play this preview as soon as it is ready (immediately if it was preloaded). */
    fun play(url: String) {
        if (url.isEmpty()) return
        wanted = url
        pauseOthers(url)
        if (!players.containsKey(url)) preload(url)
        if (prepared.contains(url)) startNow(url)
    }

    fun pause() {
        wanted = null
        pauseOthers(null)
        playingUrl = null
    }

    fun toggle(url: String) {
        if (playingUrl == url) pause() else play(url)
    }

    /** Release every player that is not in [keep]. */
    fun trim(keep: Set<String>) {
        val iterator = players.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (entry.key !in keep) {
                try {
                    entry.value.release()
                } catch (ignored: Exception) {
                }
                prepared.remove(entry.key)
                if (playingUrl == entry.key) playingUrl = null
                if (wanted == entry.key) wanted = null
                iterator.remove()
            }
        }
    }

    fun release() {
        wanted = null
        for (mp in players.values) {
            try {
                mp.release()
            } catch (ignored: Exception) {
            }
        }
        players.clear()
        prepared.clear()
        playingUrl = null
    }

    private fun startNow(url: String) {
        val mp = players[url] ?: return
        try {
            if (!mp.isPlaying) mp.start()
            playingUrl = url
        } catch (e: Exception) {
            Log.e("StoryAudioEngine", "start failed", e)
        }
    }

    private fun pauseOthers(except: String?) {
        for ((url, mp) in players) {
            if (url != except) {
                try {
                    if (mp.isPlaying) mp.pause()
                } catch (ignored: Exception) {
                }
            }
        }
        if (playingUrl != null && playingUrl != except) playingUrl = null
    }

    private fun drop(url: String) {
        try {
            players[url]?.release()
        } catch (ignored: Exception) {
        }
        players.remove(url)
        prepared.remove(url)
        if (playingUrl == url) playingUrl = null
        if (wanted == url) wanted = null
    }
}

// =====================================================================================
//  UI : Record Crate
// =====================================================================================

private val CrateFanRot = floatArrayOf(0f, -7f, 6f, -11f, 9f)
private val CrateFanX = floatArrayOf(0f, -0.07f, 0.08f, -0.12f, 0.13f)
private const val CRATE_MAX_VISIBLE = 4
private const val CRATE_OUT_MS = 260        // time the top sleeve swings out before it changes place
private val CrateLabelColors = listOf(
    Color(0xFFFF5A3C), Color(0xFF2B4DFF), Color(0xFFB7D63C), Color(0xFFFF8A1F)
)

private fun rotateToFront(list: List<String>, target: String): List<String> {
    val i = list.indexOf(target)
    return if (i <= 0) list else list.drop(i) + list.take(i)
}

@Composable
private fun rememberStoryBitmap(story: Story): ImageBitmap? {
    val cacheKey = StoryImageCache.keyOf(story)
    val state = produceState<ImageBitmap?>(initialValue = StoryImageCache.get(cacheKey), cacheKey) {
        if (value == null) value = StoryImageCache.load(story, cacheKey)
    }
    return state.value
}

/** Story bottom sheet: transparent scrim (no screen dim), sitting at the bottom of the screen. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StoryBottomSheet(
    stories: List<Story>,
    onDismiss: () -> Unit
) {
    val config = LocalConfiguration.current
    val byWidth = config.screenWidthDp - 88
    val byHeight = ((config.screenHeightDp - 350) / 1.42f).toInt()
    val sleeve = minOf(220, byWidth, byHeight).coerceAtLeast(160).dp

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(),
        containerColor = Color(0xFFFFF6DE),
        scrimColor = Color.Transparent, // No screen dimming/blur
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 4.dp)
                    .width(36.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(Color.Gray.copy(alpha = 0.4f))
            )
        }
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp, bottom = 28.dp),
            contentAlignment = Alignment.Center
        ) {
            if (stories.isEmpty()) {
                Text(
                    text = "No stories yet",
                    color = Color(0xFF6A6A66),
                    fontSize = 15.sp,
                    modifier = Modifier.padding(vertical = 40.dp)
                )
            } else {
                StoryCrate(stories = stories, sleeveSize = sleeve)
            }
        }
    }
}

@Composable
fun StoryCrate(
    stories: List<Story>,
    sleeveSize: Dp,
    modifier: Modifier = Modifier,
    fan: Float = 1f,
    radius: Dp = 22.dp,
    spin: Float = 3.2f,
    cardColor: Color = Color.White,
    titleColor: Color = Color(0xFF111111),
    metaColor: Color = Color(0xFF6A6A66),
    buttonColor: Color = Color.White
) {
    val n = stories.size
    val density = LocalDensity.current
    val sizePx = with(density) { sleeveSize.toPx() }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current

    // order of the stack, top = first. Works with user ids, so it survives live Firebase updates.
    val uids = stories.map { it.uid }
    var order by remember { mutableStateOf(uids) }
    LaunchedEffect(uids) {
        order = order.filter { it in uids } + uids.filter { it !in order }
    }
    val byUid = stories.associateBy { it.uid }
    var busy by remember { mutableStateOf(false) }

    val drags = remember { HashMap<String, Animatable<Float, AnimationVector1D>>() }
    fun dragOf(uid: String): Animatable<Float, AnimationVector1D> = drags.getOrPut(uid) { Animatable(0f) }

    val outPx = sizePx * 1.35f
    val settle = spring<Float>(dampingRatio = 0.85f, stiffness = 290f)

    // ---- shuffle ---------------------------------------------------------------------------
    // top sleeve swings out, then goes to the back of the stack (endless loop)
    val goNext: (Float) -> Unit = { side ->
        if (!busy && order.size >= 2) {
            busy = true
            scope.launch {
                try {
                    val top = order[0]
                    val a = dragOf(top)
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    launch { a.animateTo(side * outPx, tween(CRATE_OUT_MS, easing = FastOutSlowInEasing)) }
                    delay(CRATE_OUT_MS.toLong())
                    order = order.drop(1) + order.first()
                    busy = false
                    a.animateTo(0f, settle)
                } finally {
                    busy = false
                }
            }
        }
    }

    // the last sleeve flies back on top
    val goPrev: () -> Unit = {
        if (!busy && order.size >= 2) {
            busy = true
            scope.launch {
                try {
                    val incoming = order.last()
                    val a = dragOf(incoming)
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    a.snapTo(-outPx)
                    order = listOf(incoming) + order.dropLast(1)
                    busy = false
                    a.animateTo(0f, settle)
                } finally {
                    busy = false
                }
            }
        }
    }

    // jump to a user (thumbnail tap)
    val jumpTo: (String) -> Unit = { target ->
        if (!busy && order.size >= 2 && order.first() != target) {
            busy = true
            scope.launch {
                try {
                    val top = order[0]
                    val a = dragOf(top)
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    launch { a.animateTo(outPx, tween(CRATE_OUT_MS, easing = FastOutSlowInEasing)) }
                    delay(CRATE_OUT_MS.toLong())
                    order = rotateToFront(order, target)
                    busy = false
                    a.animateTo(0f, settle)
                } finally {
                    busy = false
                }
            }
        }
    }

    // ---- music -----------------------------------------------------------------------------
    val engine = remember { StoryAudioEngine() }
    DisposableEffect(engine) { onDispose { engine.release() } }

    // stop the music when the app goes to the background
    var screenActive by remember { mutableStateOf(true) }
    val activity = androidx.compose.ui.platform.LocalContext.current
    DisposableEffect(activity) {
        val lifecycle = (activity as? androidx.lifecycle.LifecycleOwner)?.lifecycle
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_PAUSE) {
                screenActive = false
                engine.pause()
            }
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) screenActive = true
        }
        lifecycle?.addObserver(observer)
        onDispose { lifecycle?.removeObserver(observer) }
    }

    // make sure every song is known (normally MainContent already did this in the background)
    LaunchedEffect(uids) { StorySongCache.ensure(stories.map { it.songId }) }

    val songs = StorySongCache.info
    val topUid = order.firstOrNull()
    val topStory = topUid?.let { byUid[it] }
    val topUrl = topStory?.let { songs[it.songId]?.preview }?.takeIf { it.isNotEmpty() }
    val keepUrls = order.take(3)
        .mapNotNull { uid -> byUid[uid]?.let { songs[it.songId]?.preview } }
        .filter { it.isNotEmpty() }

    // prepare the top 3 previews in the background, release the rest
    LaunchedEffect(keepUrls) {
        keepUrls.forEach { engine.preload(it) }
        engine.trim(keepUrls.toSet())
    }
    // the top card plays its song automatically
    LaunchedEffect(topUid, topUrl, screenActive) {
        if (topUrl != null && screenActive) engine.play(topUrl) else engine.pause()
    }
    val topPlaying = topUrl != null && engine.playingUrl == topUrl

    // ---- layout ----------------------------------------------------------------------------
    val cardH = sleeveSize + 60.dp
    val stageW = sleeveSize * 1.5f
    val stageH = cardH + sleeveSize * 0.42f      // extra room on top: the vinyl slides out upwards

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .width(stageW)
                .height(stageH),
            contentAlignment = Alignment.BottomCenter
        ) {
            stories.forEachIndexed { index, story ->
                key(story.uid) {
                    CrateSleeve(
                        story = story,
                        colorIndex = index,
                        rank = order.indexOf(story.uid),
                        total = n,
                        sleeveSize = sleeveSize,
                        cardH = cardH,
                        radius = radius,
                        fan = fan,
                        spin = spin,
                        dragX = dragOf(story.uid),
                        playing = topPlaying,
                        canShuffle = n >= 2,
                        cardColor = cardColor,
                        titleColor = titleColor,
                        metaColor = metaColor,
                        onSwipe = { side -> goNext(side) },
                        onTap = { topUrl?.let { engine.toggle(it) } }
                    )
                }
            }
        }

        if (n >= 2) {
            val position = stories.indexOfFirst { it.uid == topUid } + 1
            Row(
                modifier = Modifier.padding(top = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                CrateArrow(forward = false, color = titleColor, background = buttonColor) { goPrev() }
                Text(
                    text = "$position / $n",
                    color = metaColor,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.width(52.dp)
                )
                CrateArrow(forward = true, color = titleColor, background = buttonColor) { goNext(-1f) }
            }

            LazyRow(
                modifier = Modifier
                    .padding(top = 14.dp)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)
            ) {
                items(stories, key = { it.uid }) { s ->
                    CrateThumb(story = s, active = s.uid == topUid, accent = titleColor) { jumpTo(s.uid) }
                }
            }
        }
    }
}

/** One record sleeve. rank 0 = top of the stack. */
@Composable
private fun CrateSleeve(
    story: Story,
    colorIndex: Int,
    rank: Int,
    total: Int,
    sleeveSize: Dp,
    cardH: Dp,
    radius: Dp,
    fan: Float,
    spin: Float,
    dragX: Animatable<Float, AnimationVector1D>,
    playing: Boolean,
    canShuffle: Boolean,
    cardColor: Color,
    titleColor: Color,
    metaColor: Color,
    onSwipe: (Float) -> Unit,
    onTap: () -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val sizePx = with(density) { sleeveSize.toPx() }
    val scope = rememberCoroutineScope()
    val isTop = rank == 0
    val currentOnSwipe by rememberUpdatedState(onSwipe)
    val currentOnTap by rememberUpdatedState(onTap)

    // ---- fan pose (springs) ----
    val rotA = remember { Animatable(0f) }
    val xA = remember { Animatable(0f) }
    val sA = remember { Animatable(1f) }
    val aA = remember { Animatable(0f) }
    LaunchedEffect(rank, fan, sizePx) {
        val visible = rank in 0 until CRATE_MAX_VISIBLE
        val i = rank.coerceIn(0, CrateFanRot.size - 1)
        val spec = spring<Float>(dampingRatio = 0.85f, stiffness = 290f)
        launch { rotA.animateTo(if (visible) CrateFanRot[i] * fan else 0f, spec) }
        launch { xA.animateTo(if (visible) CrateFanX[i] * sizePx * fan else 0f, spec) }
        launch { sA.animateTo(if (visible) 1f - 0.03f * i else 0.9f, spec) }
        launch { aA.animateTo(if (visible) 1f else 0f, tween(220)) }
    }

    // ---- vinyl: slides out and spins while the song plays ----
    val vinylOut = isTop && playing
    val vinylY = remember { Animatable(0f) }
    LaunchedEffect(vinylOut, sizePx) {
        vinylY.animateTo(
            if (vinylOut) -sizePx * 0.40f else 0f,
            spring(dampingRatio = 0.8f, stiffness = 180f)
        )
    }
    val spinDeg = remember { Animatable(0f) }
    LaunchedEffect(vinylOut) {
        if (vinylOut) {
            while (true) {
                spinDeg.snapTo(spinDeg.value % 360f)
                spinDeg.animateTo(spinDeg.value + 360f, tween((spin * 1000f).toInt(), easing = LinearEasing))
            }
        }
    }

    // ---- content ----
    val bitmap = rememberStoryBitmap(story)
    val song = StorySongCache.info[story.songId]
    val timeAgo = remember(story.timestamp) {
        if (story.timestamp == 0L) ""
        else DateUtils.getRelativeTimeSpanString(
            story.timestamp, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS
        ).toString()
    }
    val songTitle = if (story.songName.isNotEmpty()) story.songName else (song?.track ?: "")
    val labelColor = CrateLabelColors[colorIndex % CrateLabelColors.size]
    val cardShape = RoundedCornerShape(radius)
    val sleeveColor = rememberCardColor(bitmap, cardColor)

    Box(
        modifier = modifier
            .zIndex((total - rank).toFloat())
            .width(sleeveSize)
            .height(cardH)
            .graphicsLayer {
                val dx = dragX.value
                translationX = xA.value + dx
                rotationZ = rotA.value + (dx / sizePx) * 14f
                scaleX = sA.value
                scaleY = sA.value
                alpha = aA.value
            }
            .then(
                if (isTop) {
                    // drag / flick = shuffle, tap = play / pause
                    Modifier.pointerInput(sizePx, canShuffle) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val tracker = VelocityTracker()
                            tracker.addPosition(down.uptimeMillis, down.position)
                            var total = 0f
                            var dragging = false
                            val slop = viewConfiguration.touchSlop

                            val completed = drag(down.id) { change ->
                                tracker.addPosition(change.uptimeMillis, change.position)
                                total += change.positionChange().x
                                if (!dragging && abs(total) > slop) dragging = true
                                if (dragging) {
                                    change.consume()
                                    val shown = if (canShuffle) total else total * 0.15f
                                    scope.launch { dragX.snapTo(shown) }
                                }
                            }

                            if (dragging) {
                                val vx = tracker.calculateVelocity().x
                                val flick = abs(vx) > 1200f
                                val commit = canShuffle && (abs(total) > sizePx * 0.28f || flick)
                                if (commit) {
                                    val side = if (flick) (if (vx > 0f) 1f else -1f) else (if (total > 0f) 1f else -1f)
                                    currentOnSwipe(side)
                                } else {
                                    scope.launch {
                                        dragX.animateTo(0f, spring(dampingRatio = 0.7f, stiffness = 300f))
                                    }
                                }
                            } else if (completed) {
                                currentOnTap()
                            }
                        }
                    }
                } else Modifier
            )
    ) {
        // vinyl sits BEHIND the sleeve and slides up out of it
        if (rank in 0..1) {
            CrateVinyl(
                diameter = sleeveSize * 0.92f,
                labelColor = labelColor,
                artworkUrl = song?.artwork?.takeIf { it.isNotEmpty() },
                coverBitmap = bitmap,
                spinDeg = spinDeg,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset(y = sleeveSize * 0.04f)
                    .graphicsLayer { translationY = vinylY.value }
            )
        }

        // the sleeve (Left-aligned as requested)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .shadow(
                    elevation = 16.dp,
                    shape = cardShape,
                    ambientColor = Color.Black.copy(alpha = 0.10f),
                    spotColor = Color.Black.copy(alpha = 0.16f)
                )
                .clip(cardShape)
                .background(sleeveColor)
                .padding(12.dp),
            horizontalAlignment = Alignment.Start
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(maxOf(0f, radius.value - 6f).dp))
                    .background(labelColor.copy(alpha = 0.25f))
            ) {
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap,
                        contentDescription = story.userName,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                        filterQuality = FilterQuality.High
                    )
                }
            }
            // name and details: centred in the space under the photo
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                // line 1: name + upload time
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = story.userName.ifEmpty { "User" },
                        color = titleColor,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false).alignByBaseline()
                    )
                    if (timeAgo.isNotEmpty()) {
                        Text(
                            text = timeAgo,
                            color = metaColor,
                            fontSize = 11.sp,
                            maxLines = 1,
                            modifier = Modifier.alignByBaseline()
                        )
                    }
                }
                // line 2: song name
                if (songTitle.isNotEmpty()) {
                    Text(
                        text = songTitle,
                        color = metaColor,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

private const val CARD_COLOUR = 0.30f // 0f = white, 1f = full image colour

/** Light card colour taken from the story image. Every card gets its own. */
@Composable
private fun rememberCardColor(bitmap: ImageBitmap?, base: Color): Color {
    val photo by produceState<Color?>(initialValue = null, bitmap) {
        if (bitmap != null) value = withContext(Dispatchers.Default) { mainColor(bitmap) }
    }
    val target = photo?.let { lerp(base, it, CARD_COLOUR) } ?: base
    val color by animateColorAsState(target, tween(400), label = "card_color")
    return color
}

/** Main colour of a photo. Colourful pixels count more than grey ones. */
private fun mainColor(image: ImageBitmap): Color {
    val small = Bitmap.createScaledBitmap(image.asAndroidBitmap(), 24, 24, true)
    val hsl = FloatArray(3)
    var red = 0f
    var green = 0f
    var blue = 0f
    var total = 0f
    for (x in 0 until small.width) {
        for (y in 0 until small.height) {
            val pixel = small.getPixel(x, y)
            ColorUtils.colorToHSL(pixel, hsl)
            val weight = 0.05f + hsl[1] * (1f - abs(hsl[2] - 0.5f) * 2f)
            red += android.graphics.Color.red(pixel) * weight
            green += android.graphics.Color.green(pixel) * weight
            blue += android.graphics.Color.blue(pixel) * weight
            total += weight
        }
    }
    ColorUtils.RGBToHSL((red / total).toInt(), (green / total).toInt(), (blue / total).toInt(), hsl)
    // material style: clear colour, medium light; grey photos stay grey
    hsl[1] = (hsl[1] * 1.4f).coerceAtMost(0.85f)
    hsl[2] = 0.58f
    return Color(ColorUtils.HSLToColor(hsl))
}

/** The record: the song image as a full circle that spins. */
@Composable
private fun CrateVinyl(
    diameter: Dp,
    labelColor: Color,
    artworkUrl: String?,
    coverBitmap: ImageBitmap?,
    spinDeg: Animatable<Float, AnimationVector1D>,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(diameter)
            .graphicsLayer { rotationZ = spinDeg.value }
            .clip(CircleShape)
            .background(labelColor)
    ) {
        // story photo first, the song image covers it when loaded
        if (coverBitmap != null) {
            Image(
                bitmap = coverBitmap,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.High
            )
        }
        if (artworkUrl != null) {
            AsyncImage(
                model = artworkUrl,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        }
    }
}

@Composable
private fun CrateArrow(
    forward: Boolean,
    color: Color,
    background: Color,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .shadow(
                elevation = 4.dp,
                shape = CircleShape,
                ambientColor = Color.Black.copy(alpha = 0.10f),
                spotColor = Color.Black.copy(alpha = 0.14f)
            )
            .clip(CircleShape)
            .background(background)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(14.dp)) {
            val w = size.width
            val h = size.height
            val sw = 2.2f.dp.toPx()
            val tipX = if (forward) w * 0.8f else w * 0.2f
            val backX = if (forward) w * 0.2f else w * 0.8f
            drawLine(color, Offset(backX, 0f), Offset(tipX, h / 2f), strokeWidth = sw, cap = StrokeCap.Round)
            drawLine(color, Offset(tipX, h / 2f), Offset(backX, h), strokeWidth = sw, cap = StrokeCap.Round)
        }
    }
}

@Composable
private fun CrateThumb(
    story: Story,
    active: Boolean,
    accent: Color,
    onClick: () -> Unit
) {
    val bitmap = rememberStoryBitmap(story)
    val scale by animateFloatAsState(if (active) 1.12f else 1f, label = "thumb_scale")
    val shape = CircleShape

    Box(
        modifier = Modifier
            .size(42.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = if (active) 1f else 0.7f
            }
            .clip(shape)
            .background(Color(0xFFE9E3D3))
            .then(if (active) Modifier.border(2.dp, accent, shape) else Modifier)
            .clickable(onClick = onClick)
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = story.userName,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.Medium
            )
        }
    }
}
