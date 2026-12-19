package com.echo.loomi

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.text.format.DateUtils
import android.util.Base64
import android.util.Log
import android.util.LruCache
import androidx.compose.animation.core.Animatable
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
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.foundation.layout.widthIn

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
import androidx.compose.ui.draw.drawWithContent

import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.lerp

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
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection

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
 *  Liquid glass:      needs LiquidGlass.kt. Pass backdrop = <your LiquidBackdrop> to StoryCrate
 *                     when it is drawn inside the same window (real blur of what is behind).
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
                    artwork = item.optString("artworkUrl100").replace("100x100bb", "300x300bb"),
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
//  UI : Record Crate  (modern + responsive)
//
//  - sizes come from the screen: sleeve, text, thumbnails and controls all scale with it
//  - portrait: crate on top, controls below. Landscape / tablet: crate left, controls right
//  - text alignment is automatic: every text follows the language of its own content
//    (Arabic / Hebrew start on the right, Latin on the left) and the layout follows RTL
//  - the vinyl stays the one memorable thing, the rest is quiet
// =====================================================================================

private val CrateFanRot = floatArrayOf(0f, -7f, 6f, -11f, 9f)
private val CrateFanX = floatArrayOf(0f, -0.07f, 0.08f, -0.12f, 0.13f)
private const val CRATE_MAX_VISIBLE = 4
private const val CRATE_OUT_MS = 260        // time the top sleeve swings out before it changes place
private val CrateLabelColors = listOf(
    Color(0xFFFF5A3C), Color(0xFF2B4DFF), Color(0xFFB7D63C), Color(0xFFFF8A1F)
)

/**
 * Automatic text alignment: "Start" is resolved from the first strong character of the text itself,
 * so a Latin name sits on the left and an Arabic / Hebrew name sits on the right, in the same card.
 */
private val CrateAutoText = TextStyle(
    textAlign = TextAlign.Start,
    textDirection = TextDirection.Content
)

/** Card = square photo area + room for two text lines. The text room grows with the sleeve. */
private fun crateCardHeight(sleeve: Dp): Dp = sleeve + (sleeve.value * 0.27f).coerceIn(50f, 66f).dp

/** Biggest sleeve that fits the window (dp). Phones get ~220-260, tablets are capped at 300. */
private fun crateSleeveFor(widthDp: Int, heightDp: Int, sideControls: Boolean): Dp {
    val byWidth: Float
    val byHeight: Float
    if (sideControls) {
        byWidth = (widthDp - 300) / 1.5f      // stage is 1.5x sleeve, controls need ~240dp
        byHeight = (heightDp - 120) / 1.42f
    } else {
        byWidth = (widthDp - 88).toFloat()
        byHeight = (heightDp - 350) / 1.42f   // stage + pager + thumbnails + sheet chrome
    }
    return minOf(300f, byWidth, byHeight).coerceAtLeast(140f).dp
}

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

/**
 * Story bottom sheet: transparent scrim (no screen dim), the sheet itself is a frosted liquid glass panel.
 * (A bottom sheet lives in its own window, so it cannot look through to the screen behind it.
 *  For real blur use StoryCrate(backdrop = ...) inside your screen, like MainContent does.)
 *
 * Responsive: the sleeve size is computed from the window, landscape / tablets use the side layout,
 * and the content scrolls if the window is very small (split screen, foldables).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StoryBottomSheet(
    stories: List<Story>,
    onDismiss: () -> Unit
) {
    val config = LocalConfiguration.current
    val sideControls = config.screenWidthDp > config.screenHeightDp && config.screenWidthDp >= 560
    val sleeve = crateSleeveFor(config.screenWidthDp, config.screenHeightDp, sideControls)

    val glass = rememberLiquidGlassStyle(isSystemInDarkTheme())
    val sheetShape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)
    val panelGlass = remember(glass) { glass.copy(shadow = 0.dp) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = sheetShape,
        containerColor = Color.Transparent,
        tonalElevation = 0.dp,
        scrimColor = Color.Transparent, // No screen dimming/blur
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlass(sheetShape, panelGlass)
                .clip(sheetShape)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 4.dp)
                    .width(36.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(glass.onGlass.copy(alpha = 0.30f))
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(top = 4.dp, bottom = 20.dp),
                contentAlignment = Alignment.Center
            ) {
                if (stories.isEmpty()) {
                    Column(
                        modifier = Modifier.padding(horizontal = 32.dp, vertical = 36.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "No stories yet",
                            color = glass.onGlass,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = "When someone shares a song, it shows up here.",
                            color = glass.onGlass.copy(alpha = 0.62f),
                            fontSize = 14.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                } else {
                    StoryCrate(
                        stories = stories,
                        sleeveSize = sleeve,
                        sideControls = sideControls
                    )
                }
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
    radius: Dp = 28.dp,
    spin: Float = 3.2f,
    // Color.Unspecified = use the liquid glass colours (pass a colour to override)
    cardColor: Color = Color.Unspecified,
    titleColor: Color = Color.Unspecified,
    metaColor: Color = Color.Unspecified,
    buttonColor: Color = Color.Unspecified,
    backdrop: LiquidBackdrop? = null,
    // true = controls sit next to the crate (landscape / tablets), false = below it (portrait)
    sideControls: Boolean = false
) {
    val n = stories.size
    val density = LocalDensity.current
    val sizePx = with(density) { sleeveSize.toPx() }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current

    // ---- liquid glass ----
    val isDark = isSystemInDarkTheme()
    val glass = rememberLiquidGlassStyle(isDark)
    val titleC = if (titleColor.isSpecified) titleColor else glass.onGlass
    val metaC = if (metaColor.isSpecified) metaColor else glass.onGlass.copy(alpha = 0.62f)
    // sleeves are stacked, so they stay fairly dense: you must not read the card behind
    val sleeveGlass = remember(glass, cardColor, isDark) {
        val base = when {
            cardColor.isSpecified -> cardColor
            isDark -> Color(0xFF1C1C22)
            else -> Color(0xFFFDFDFF)
        }
        glass.copy(
            tint = base.copy(alpha = 0.80f),
            frostTint = base.copy(alpha = 0.86f),
            shadow = 16.dp,
            shadowColor = Color.Black.copy(alpha = 0.20f)
        )
    }
    val buttonGlass = remember(glass, buttonColor) {
        val c = glass.compact()
        if (buttonColor.isSpecified) c.copy(tint = buttonColor.copy(alpha = 0.55f)) else c
    }
    val thumbGlass = remember(glass) {
        glass.compact().copy(tint = Color.Transparent, frostTint = Color.Transparent, shadow = 0.dp, sheen = 0.20f)
    }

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
    LaunchedEffect(topUid, topUrl) {
        if (topUrl != null) engine.play(topUrl) else engine.pause()
    }
    val topPlaying = topUrl != null && engine.playingUrl == topUrl

    // ---- layout (all sizes derive from the sleeve) ---------------------------------------------
    val cardH = crateCardHeight(sleeveSize)
    val stageW = sleeveSize * 1.5f
    val stageH = cardH + sleeveSize * 0.42f      // extra room on top: the vinyl slides out upwards
    val thumbSize = (sleeveSize.value * 0.20f).coerceIn(38f, 48f).dp
    val position = stories.indexOfFirst { it.uid == topUid } + 1

    // very large system font sizes would break the fixed card height, so cap them for the crate
    val cappedDensity = remember(density) {
        Density(density.density, fontScale = density.fontScale.coerceAtMost(1.3f))
    }

    val stage: @Composable () -> Unit = {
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
                        hasAudio = topUrl != null,
                        canShuffle = n >= 2,
                        glass = sleeveGlass,
                        backdrop = backdrop,
                        titleColor = titleC,
                        metaColor = metaC,
                        onSwipe = { side -> goNext(side) },
                        onTap = { topUrl?.let { engine.toggle(it) } }
                    )
                }
            }
        }
    }

    val controls: @Composable (Modifier) -> Unit = { controlsModifier ->
        CrateControls(
            stories = stories,
            topUid = topUid,
            position = position,
            thumbSize = thumbSize,
            color = titleC,
            buttonGlass = buttonGlass,
            thumbGlass = thumbGlass,
            backdrop = backdrop,
            onPrev = { goPrev() },
            onNext = { goNext(-1f) },
            onJump = { uid -> jumpTo(uid) },
            modifier = controlsModifier
        )
    }

    CompositionLocalProvider(LocalDensity provides cappedDensity) {
        if (n >= 2 && sideControls) {
            Row(
                modifier = modifier,
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                stage()
                controls(Modifier.width(240.dp))
            }
        } else {
            Column(
                modifier = modifier,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                stage()
                if (n >= 2) controls(Modifier.padding(top = 14.dp).fillMaxWidth())
            }
        }
    }
}

/** Previous / next, page dots and the thumbnail strip. Same content in portrait and side layout. */
@Composable
private fun CrateControls(
    stories: List<Story>,
    topUid: String?,
    position: Int,
    thumbSize: Dp,
    color: Color,
    buttonGlass: LiquidGlassStyle,
    thumbGlass: LiquidGlassStyle,
    backdrop: LiquidBackdrop?,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onJump: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    val thumbPx = with(LocalDensity.current) { thumbSize.toPx() }

    // many stories: keep the active thumbnail in the middle of the strip
    LaunchedEffect(topUid) {
        val index = stories.indexOfFirst { it.uid == topUid }
        if (index >= 0 && (listState.canScrollForward || listState.canScrollBackward)) {
            val viewport = listState.layoutInfo.viewportSize.width
            listState.animateScrollToItem(index, -((viewport - thumbPx) / 2f).toInt())
        }
    }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            CrateArrow(forward = false, color = color, glass = buttonGlass, backdrop = backdrop, onClick = onPrev)
            CratePager(
                count = stories.size,
                index = (position - 1).coerceAtLeast(0),
                color = color,
                glass = buttonGlass,
                backdrop = backdrop
            )
            CrateArrow(forward = true, color = color, glass = buttonGlass, backdrop = backdrop, onClick = onNext)
        }

        LazyRow(
            modifier = Modifier
                .padding(top = 10.dp)
                .fillMaxWidth(),
            state = listState,
            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)
        ) {
            items(stories, key = { it.uid }) { s ->
                CrateThumb(
                    story = s,
                    size = thumbSize,
                    active = s.uid == topUid,
                    accent = color,
                    glass = thumbGlass,
                    backdrop = backdrop
                ) { onJump(s.uid) }
            }
        }
    }
}

/** Page dots (the active one stretches into a pill). With more than 7 stories: "3 / 12". */
@Composable
private fun CratePager(
    count: Int,
    index: Int,
    color: Color,
    glass: LiquidGlassStyle,
    backdrop: LiquidBackdrop?
) {
    Row(
        modifier = Modifier
            .height(46.dp)
            .liquidGlass(CircleShape, glass, backdrop)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (count <= 7) {
            repeat(count) { i ->
                val active = i == index
                val dotWidth by animateDpAsState(
                    targetValue = if (active) 18.dp else 6.dp,
                    animationSpec = spring<Dp>(dampingRatio = 0.8f, stiffness = 380f),
                    label = "pager_dot"
                )
                Box(
                    modifier = Modifier
                        .size(width = dotWidth, height = 6.dp)
                        .clip(CircleShape)
                        .background(color.copy(alpha = if (active) 0.95f else 0.30f))
                )
            }
        } else {
            Text(
                text = "${index + 1} / $count",
                color = color,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center
            )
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
    hasAudio: Boolean,
    canShuffle: Boolean,
    glass: LiquidGlassStyle,
    backdrop: LiquidBackdrop?,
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
    // every sleeve gets a tiny hint of its own label colour
    val sleeveStyle = remember(glass, labelColor) {
        glass.copy(
            tint = lerp(glass.tint, labelColor.copy(alpha = glass.tint.alpha), 0.10f),
            frostTint = lerp(glass.frostTint, labelColor.copy(alpha = glass.frostTint.alpha), 0.10f)
        )
    }

    // ---- responsive sizes: everything is a fraction of the sleeve ----
    val pad = (sleeveSize.value * 0.055f).coerceIn(10f, 14f).dp
    val gap = (sleeveSize.value * 0.045f).coerceIn(8f, 12f).dp
    val titleSp = (sleeveSize.value * 0.078f).coerceIn(14f, 20f)
    val metaSp = (sleeveSize.value * 0.060f).coerceIn(11f, 14f)
    val chipSp = (metaSp - 1f).coerceAtLeast(10f)
    val playSize = (sleeveSize.value * 0.26f).coerceIn(44f, 64f).dp
    val innerRadius = (radius.value - pad.value).coerceAtLeast(8f).dp

    // play hint: only the top sleeve, only when paused and a preview exists
    val playHint by animateFloatAsState(
        targetValue = if (isTop && hasAudio && !playing) 1f else 0f,
        animationSpec = tween(180),
        label = "play_hint"
    )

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
                    .drawWithContent {
                        // the sleeve is glass now (not solid), so the record may only show
                        // ABOVE the sleeve's top edge - it tucks 3dp under it
                        val bottom = 3.dp.toPx() - (sleeveSize * 0.04f).toPx() - vinylY.value
                        clipRect(bottom = bottom) { this@drawWithContent.drawContent() }
                    }
            )
        }

        // the sleeve: photo with two small overlays, then name + song. Text aligns itself.
        Column(
            modifier = Modifier
                .fillMaxSize()
                .liquidGlass(cardShape, sleeveStyle, backdrop)
                .clip(cardShape)
                .padding(pad),
            horizontalAlignment = Alignment.Start
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(innerRadius))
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

                // when it was posted: small chip, top corner (flips to the other side in RTL)
                if (timeAgo.isNotEmpty()) {
                    Text(
                        text = timeAgo,
                        style = CrateAutoText,
                        color = Color.White,
                        fontSize = chipSp.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(8.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.38f))
                            .padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                }

                // paused: a play hint in the middle of the photo
                if (playHint > 0.01f) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(playSize)
                            .graphicsLayer {
                                alpha = playHint
                                scaleX = 0.8f + 0.2f * playHint
                                scaleY = 0.8f + 0.2f * playHint
                            }
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.38f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Canvas(modifier = Modifier.size(playSize * 0.36f)) {
                            val triangle = Path().apply {
                                moveTo(size.width * 0.2f, 0f)
                                lineTo(size.width, size.height / 2f)
                                lineTo(size.width * 0.2f, size.height)
                                close()
                            }
                            drawPath(triangle, Color.White)
                        }
                    }
                }

                // playing: a small live equalizer, bottom corner
                if (isTop && playing) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(8.dp)
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.38f)),
                        contentAlignment = Alignment.Center
                    ) {
                        CrateEqualizer(color = Color.White)
                    }
                }
            }

            Spacer(modifier = Modifier.height(gap))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                Text(
                    text = story.userName.ifEmpty { "User" },
                    style = CrateAutoText,
                    color = titleColor,
                    fontSize = titleSp.sp,
                    lineHeight = (titleSp * 1.25f).sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = (-0.2f).sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth()
                )
                if (songTitle.isNotEmpty()) {
                    Text(
                        text = songTitle,
                        style = CrateAutoText,
                        color = metaColor,
                        fontSize = metaSp.sp,
                        lineHeight = (metaSp * 1.3f).sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

/** Three bars that move while the song plays. */
@Composable
private fun CrateEqualizer(color: Color, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "crate_eq")
    val a = transition.animateFloat(
        initialValue = 0.30f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(520, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "eq_a"
    )
    val b = transition.animateFloat(
        initialValue = 0.45f,
        targetValue = 0.30f,
        animationSpec = infiniteRepeatable(tween(680, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "eq_b"
    )
    val c = transition.animateFloat(
        initialValue = 0.30f,
        targetValue = 0.90f,
        animationSpec = infiniteRepeatable(tween(440, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "eq_c"
    )
    Row(
        modifier = modifier.size(width = 13.dp, height = 12.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        listOf(a, b, c).forEach { level ->
            Box(
                modifier = Modifier
                    .size(width = 3.dp, height = 12.dp)
                    .graphicsLayer {
                        scaleY = level.value
                        transformOrigin = TransformOrigin(0.5f, 1f)
                    }
                    .clip(RoundedCornerShape(2.dp))
                    .background(color)
            )
        }
    }
}

/** The record: black grooves, a label with the song artwork, a light sheen that stays still while it turns. */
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
        modifier = modifier.size(diameter),
        contentAlignment = Alignment.Center
    ) {
        // turning part
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { rotationZ = spinDeg.value }
                .clip(CircleShape)
                .background(Color(0xFF121212))
                .border(2.dp, Color(0xFF0A0A0A), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            // grooves
            Canvas(modifier = Modifier.fillMaxSize()) {
                val step = 3.dp.toPx()
                val maxRadius = size.minDimension / 2f
                var r = 2.dp.toPx()
                while (r < maxRadius) {
                    drawCircle(
                        color = Color(0xFF1E1E1E),
                        radius = r,
                        style = Stroke(width = 1.4f.dp.toPx())
                    )
                    r += step
                }
            }

            // label
            Box(
                modifier = Modifier
                    .fillMaxSize(0.36f)
                    .clip(CircleShape)
                    .background(labelColor)
                    .border(2.dp, Color.Black.copy(alpha = 0.35f), CircleShape)
            ) {
                if (artworkUrl != null) {
                    AsyncImage(
                        model = artworkUrl,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                } else if (coverBitmap != null) {
                    Image(
                        bitmap = coverBitmap,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                        filterQuality = FilterQuality.Medium
                    )
                } else {
                    // a mark on the label so the spin reads
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 6.dp)
                            .size(width = 4.dp, height = 12.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(Color.White.copy(alpha = 0.55f))
                    )
                }
            }

            // spindle
            Box(
                modifier = Modifier
                    .size(diameter * 0.03f)
                    .clip(CircleShape)
                    .background(Color(0xFFE8E4DA))
            )
        }

        // sheen (does not turn: the light stays put while the grooves move)
        Canvas(modifier = Modifier.fillMaxSize()) {
            val radiusOuter = size.minDimension / 2f
            rotate(-70f) {
                drawCircle(
                    brush = Brush.sweepGradient(
                        0.00f to Color.White.copy(alpha = 0f),
                        0.08f to Color.White.copy(alpha = 0f),
                        0.12f to Color.White.copy(alpha = 0.16f),
                        0.18f to Color.White.copy(alpha = 0f),
                        0.50f to Color.White.copy(alpha = 0f),
                        0.58f to Color.White.copy(alpha = 0.10f),
                        0.64f to Color.White.copy(alpha = 0f),
                        1.00f to Color.White.copy(alpha = 0f)
                    ),
                    radius = radiusOuter * 0.66f,
                    style = Stroke(width = radiusOuter * 0.68f)
                )
            }
        }
    }
}

/** Chevron button. The arrow mirrors itself in right-to-left layouts, where the row is mirrored too. */
@Composable
private fun CrateArrow(
    forward: Boolean,
    color: Color,
    glass: LiquidGlassStyle,
    backdrop: LiquidBackdrop?,
    onClick: () -> Unit
) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val pointsRight = forward != rtl

    LiquidGlassButton(
        onClick = onClick,
        modifier = Modifier.size(46.dp),
        style = glass,
        backdrop = backdrop,
        haptic = false // the shuffle already gives its own haptic
    ) {
        Canvas(modifier = Modifier.size(14.dp)) {
            val w = size.width
            val h = size.height
            val sw = 2.2f.dp.toPx()
            val tipX = if (pointsRight) w * 0.8f else w * 0.2f
            val backX = if (pointsRight) w * 0.2f else w * 0.8f
            drawLine(color, Offset(backX, 0f), Offset(tipX, h / 2f), strokeWidth = sw, cap = StrokeCap.Round)
            drawLine(color, Offset(tipX, h / 2f), Offset(backX, h), strokeWidth = sw, cap = StrokeCap.Round)
        }
    }
}

@Composable
private fun CrateThumb(
    story: Story,
    size: Dp,
    active: Boolean,
    accent: Color,
    glass: LiquidGlassStyle,
    backdrop: LiquidBackdrop?,
    onClick: () -> Unit
) {
    val bitmap = rememberStoryBitmap(story)
    val scale by animateFloatAsState(if (active) 1.12f else 1f, label = "thumb_scale")
    val shape = RoundedCornerShape(size * 0.26f)

    Box(
        modifier = Modifier
            .size(size)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = if (active) 1f else 0.7f
            }
            .liquidGlass(shape, glass, backdrop)
            .clip(shape)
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
