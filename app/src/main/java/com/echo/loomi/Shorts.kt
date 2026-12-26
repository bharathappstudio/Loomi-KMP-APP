package com.echo.loomi

import androidx.compose.foundation.border
import kotlinx.coroutines.coroutineScope
import androidx.compose.ui.draw.blur
import android.content.Context
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import coil.compose.AsyncImage
import coil.request.ImageRequest
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

// Which autoShape() slot the mini-player's own artwork cycles through -- kept
// different from the slots MainActivity already uses (profile = 5, viewer = 1).
private const val MUSIC_ART_SLOT = 3

data class Track(
    val id: Long,
    val song: String,
    val movie: String,
    val artist: String,
    val image: String,
    val preview: String,
    val released: String
)

/** Plays full Tamil songs from Audius. Music only, no video. */
object MusicPlayer {
    var visible by mutableStateOf(false)
        private set
    var playing by mutableStateOf(false)
        private set
    var message by mutableStateOf("")
        private set
    var current by mutableStateOf<Track?>(null)
        private set

    // Dominant colour sampled from the current song's artwork — drives the
    // mini-player's auto-changing colour theme. Null while it's still loading.
    var dominantColor by mutableStateOf<Color?>(null)
        private set

    var positionMs by mutableIntStateOf(0)
        private set
    var durationMs by mutableIntStateOf(0)
        private set
    private var progressJob: Job? = null

    fun seekTo(ms: Int) {
        if (ready) {
            player?.seekTo(ms)
            positionMs = ms
        }
    }

    private var tracks: List<Track> = emptyList()
    private var index = 0
    private var player: MediaPlayer? = null
    private var ready = false
    private var failures = 0
    private var loading: Job? = null
    private var colorJob: Job? = null
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    /** Nav bar icon: tap to play, tap again to stop. */
    fun toggle() = if (visible) stop() else start()

    fun stop() {
        visible = false
        playing = false
        loading?.cancel()
        colorJob?.cancel()
        release()
    }

    private fun start() {
        visible = true
        playing = true
        failures = 0
        if (tracks.isNotEmpty()) open() else load()
    }

    private fun load() {
        message = "Loading Tamil songs…"
        loading?.cancel()
        loading = scope.launch {
            tracks = emptyList()
            index = 0
            // search everything at once, play as soon as the first result arrives
            coroutineScope {
                listOf("tamil 2026", "tamil new song", "tamil", "tamil love", "kollywood").forEach { term ->
                    launch {
                        val found = withContext(Dispatchers.IO) { fetchTracks(term) }.shuffled()
                        val first = tracks.isEmpty()
                        tracks = (tracks + found).distinctBy { it.id }
                            .distinctBy { it.movie.lowercase() }
                        if (first && tracks.isNotEmpty()) open()
                    }
                }
            }
            if (tracks.isEmpty()) {
                message = "No internet. Tap play to retry"
                playing = false
            }
        }
    }

    fun playPause() {
        if (tracks.isEmpty()) {
            playing = true
            load()
            return
        }
        val p = player
        if (p == null) {
            playing = true
            open()
            return
        }
        playing = !playing
        if (ready) {
            if (playing) p.start() else p.pause()
        }
    }

    fun pause() {
        if (playing) {
            playing = false
            if (ready) player?.pause()
        }
    }

    fun next() = move(1)
    fun previous() = move(-1)

    private fun move(step: Int) {
        if (tracks.isEmpty()) return
        // end of list: shuffle again so the music never stops
        if (step > 0 && index == tracks.lastIndex) tracks = tracks.shuffled()
        index = (index + step + tracks.size) % tracks.size
        playing = true
        open()
    }

    private fun open() {
        val track = tracks.getOrNull(index) ?: return
        release()
        current = track
        message = ""

        // New song -> new artwork key, so the art + its theme colour reset and
        // reload every single time instead of ever reusing a stale image/colour.
        dominantColor = null
        colorJob?.cancel()
        colorJob = scope.launch { dominantColor = fetchDominantColor(track.image) }

        val p = MediaPlayer()
        player = p
        try {
            p.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            p.setDataSource(track.preview)
            p.setOnPreparedListener {
                ready = true
                failures = 0
                durationMs = it.duration.coerceAtLeast(0)
                if (playing) it.start()
                progressJob = scope.launch {
                    while (true) {
                        positionMs = it.currentPosition
                        delay(500)
                    }
                }
            }
            p.setOnCompletionListener { next() }
            p.setOnErrorListener { _, _, _ ->
                skipBroken()
                true
            }
            p.prepareAsync()
        } catch (e: Exception) {
            skipBroken()
        }
    }

    // try the next song, but stop after 3 failures (for example when offline)
    private fun skipBroken() {
        failures++
        if (failures < 3) {
            move(1)
        } else {
            release()
            playing = false
            message = "Cannot play. Check internet"
        }
    }

    private fun release() {
        ready = false
        progressJob?.cancel()
        positionMs = 0
        durationMs = 0
        player?.release()
        player = null
    }

    // full songs from the free Audius API (uploads by independent artists)
    private fun fetchTracks(term: String): List<Track> {
        val all = mutableListOf<Track>()
            try {
                val url = URL(
                    "https://api.audius.co/v1/tracks/search?app_name=Loomi&sort_method=popular&query=" +
                        URLEncoder.encode(term, "UTF-8")
                )
                val connection = url.openConnection() as HttpURLConnection
                connection.connectTimeout = 6_000
                connection.readTimeout = 6_000
                val body = connection.inputStream.bufferedReader().use { it.readText() }
                val results = JSONObject(body).getJSONArray("data")
                // trending only: the 15 most played songs of each search
                val popular = (0 until results.length())
                    .map { results.getJSONObject(it) }
                    // songs without an image are not played
                    .filter { !it.optJSONObject("artwork")?.optString("150x150").isNullOrEmpty() }
                    .sortedByDescending { it.optInt("play_count") }
                    .take(15)
                for (item in popular) {
                    val id = item.optString("id")
                    if (id.isEmpty() || !item.optBoolean("is_streamable", true)) continue
                    all += Track(
                        id = id.hashCode().toLong(),
                        song = item.optString("title"),
                        movie = item.optString("genre").ifEmpty { "Audius" },
                        artist = item.optJSONObject("user")?.optString("name").orEmpty(),
                        image = item.optJSONObject("artwork")?.optString("150x150").orEmpty(),
                        preview = "https://api.audius.co/v1/tracks/$id/stream?app_name=Loomi",
                        released = item.optString("release_date")
                    )
                }
            } catch (e: Exception) {
                // this search failed, the others still count
            }
        return all
    }

    // Downloads a small version of the artwork and averages its pixels into one
    // colour, so the mini-player can auto-theme itself per song.
    private suspend fun fetchDominantColor(imageUrl: String): Color? = withContext(Dispatchers.IO) {
        if (imageUrl.isEmpty()) return@withContext null
        try {
            val connection = URL(imageUrl).openConnection() as HttpURLConnection
            connection.connectTimeout = 8_000
            connection.readTimeout = 8_000
            val bytes = connection.inputStream.use { it.readBytes() }

            val options = BitmapFactory.Options().apply { inSampleSize = 8 }
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return@withContext null

            var rSum = 0L
            var gSum = 0L
            var bSum = 0L
            var count = 0L
            val stepX = (bitmap.width / 16).coerceAtLeast(1)
            val stepY = (bitmap.height / 16).coerceAtLeast(1)
            var y = 0
            while (y < bitmap.height) {
                var x = 0
                while (x < bitmap.width) {
                    val pixel = bitmap.getPixel(x, y)
                    rSum += android.graphics.Color.red(pixel)
                    gSum += android.graphics.Color.green(pixel)
                    bSum += android.graphics.Color.blue(pixel)
                    count++
                    x += stepX
                }
                y += stepY
            }
            bitmap.recycle()
            if (count == 0L) return@withContext null

            // Keep the song art's hue, but always land on a light pastel tone --
            // never the dark/muddy colour a plain pixel average can give.
            val hsv = FloatArray(3)
            android.graphics.Color.RGBToHSV((rSum / count).toInt(), (gSum / count).toInt(), (bSum / count).toInt(), hsv)
            hsv[1] = hsv[1].coerceIn(0.18f, 0.40f)
            hsv[2] = 0.96f
            Color(android.graphics.Color.HSVToColor(hsv))
        } catch (e: Exception) {
            null
        }
    }
}

/** Keeps music running: effects + notification. Draws nothing. */
@Composable
fun MusicHost() {
    MusicEffects()
    val context = LocalContext.current
    LaunchedEffect(MusicPlayer.visible) {
        if (MusicPlayer.visible) MusicNotificationService.start(context)
        else MusicNotificationService.stop(context)
    }
}

/** Player shown inside the nav bar, on a blurred album-art background. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MusicNavPlayer(onInteract: () -> Unit) {
    val track = MusicPlayer.current
    val ring = MusicPlayer.dominantColor ?: MaterialTheme.colorScheme.primary
    // light background taken from the song image colour
    val light by androidx.compose.animation.animateColorAsState(
        androidx.compose.ui.graphics.lerp(ring, Color.White, 0.80f),   // container
        label = "music_bar_colour"
    )
    val dark = androidx.compose.ui.graphics.lerp(ring, Color.Black, 0.70f)      // text
    val main = androidx.compose.ui.graphics.lerp(ring, Color.Black, 0.35f)      // play button
    val glass = androidx.compose.ui.graphics.lerp(ring, Color.White, 0.60f)     // skip buttons

    Box(Modifier.fillMaxSize().background(light)) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            androidx.compose.animation.Crossfade(track?.image, label = "song_art") { image ->
                AsyncImage(
                    model = image,
                    contentDescription = track?.movie,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(46.dp).autoShape(MUSIC_ART_SLOT, ring = ring, ringWidth = 2.dp)
                )
            }
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Box(Modifier.fillMaxWidth().fadingEdges()) {
                    MovingText(
                        MusicPlayer.message.ifEmpty { track?.song.orEmpty() },
                        14, FontWeight.Bold, dark
                    )
                }
                val duration = MusicPlayer.durationMs
                val position = MusicPlayer.positionMs
                val done = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
                Spacer(Modifier.height(6.dp))
                // Material 3 wavy bar, same style as the update screen
                androidx.compose.material3.LinearWavyProgressIndicator(
                    progress = { done },
                    modifier = Modifier.fillMaxWidth().height(10.dp),
                    color = dark,
                    trackColor = dark.copy(alpha = 0.15f)
                )
            }
            Spacer(Modifier.width(6.dp))
            RoundButton("Previous song", glass, fourLeafCloverShape(), 34.dp,
                onClick = { onInteract(); MusicPlayer.previous() }) {
                SkipIcon(dark, forward = false)
            }
            Spacer(Modifier.width(6.dp))
            RoundButton(if (MusicPlayer.playing) "Pause" else "Play", main, RoundedCornerShape(50), 52.dp, 36.dp,
                onClick = { onInteract(); MusicPlayer.playPause() }) {
                PlayPauseIcon(Color.White, MusicPlayer.playing)
            }
            Spacer(Modifier.width(6.dp))
            RoundButton("Next song", glass, fourLeafCloverShape(), 34.dp,
                onClick = { onInteract(); MusicPlayer.next() }) {
                SkipIcon(dark, forward = true)
            }
        }
    }
}

/** Pauses for calls and other apps' audio. Keeps playing in the background. */
@Composable
private fun MusicEffects() {
    val context = LocalContext.current
    val callActive = isCallActiveGlobal.value
    val playing = MusicPlayer.playing

    LaunchedEffect(callActive) { if (callActive) MusicPlayer.pause() }

    DisposableEffect(playing) {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val focus = AudioManager.OnAudioFocusChangeListener { if (it < 0) MusicPlayer.pause() }
        @Suppress("DEPRECATION")
        if (playing) audio.requestAudioFocus(focus, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
        onDispose {
            @Suppress("DEPRECATION")
            audio.abandonAudioFocus(focus)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MovingText(text: String, size: Int, weight: FontWeight, color: Color) {
    Text(
        text = text,
        fontSize = size.sp,
        fontWeight = weight,
        color = color,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE)
    )
}

private fun Modifier.fadingEdges(): Modifier = this
    .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
    .drawWithContent {
        drawContent()
        drawRect(
            brush = Brush.horizontalGradient(
                0f to Color.Black, 0.82f to Color.Black, 1f to Color.Transparent
            ),
            blendMode = BlendMode.DstIn
        )
    }

// The mini-player's skip buttons use the smaller 4-leaf clover from the same
// Material expressive shape set that cloverShape() (8-leaf) already uses.
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun fourLeafCloverShape(): Shape = MaterialShapes.Clover4Leaf.toShape()

@Composable
private fun RoundButton(
    label: String,
    background: Color,
    shape: Shape,
    width: Dp,
    height: Dp = width,
    outline: Color = MusicPlayer.dominantColor ?: MaterialTheme.colorScheme.outline,
    onClick: () -> Unit,
    icon: @Composable () -> Unit
) {
    // Small press-down bounce on tap, for next / previous / play-pause alike.
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.86f else 1f,
        animationSpec = spring(dampingRatio = 0.45f, stiffness = 700f),
        label = "button_press_scale"
    )

    Box(
        modifier = Modifier
            .width(width)
            .height(height)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(background)
            .border(1.dp, outline, shape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick
            )
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center
    ) { icon() }
}

@Composable
private fun PlayPauseIcon(color: Color, playing: Boolean) {
    Canvas(Modifier.size(18.dp)) {
        val w = size.width
        val h = size.height
        if (playing) {
            val bar = Size(w * 0.24f, h * 0.84f)
            val round = CornerRadius(bar.width / 2)
            drawRoundRect(color, Offset(w * 0.18f, h * 0.08f), bar, round)
            drawRoundRect(color, Offset(w * 0.58f, h * 0.08f), bar, round)
        } else {
            val path = Path().apply {
                moveTo(w * 0.22f, h * 0.08f)
                lineTo(w * 0.90f, h * 0.50f)
                lineTo(w * 0.22f, h * 0.92f)
                close()
            }
            drawPath(path, color)
        }
    }
}

@Composable
private fun SkipIcon(color: Color, forward: Boolean) {
    Canvas(Modifier.size(16.dp)) {
        val w = size.width
        val h = size.height
        fun x(value: Float) = if (forward) w * value else w * (1f - value)
        val path = Path().apply {
            moveTo(x(0.10f), h * 0.12f)
            lineTo(x(0.68f), h * 0.50f)
            lineTo(x(0.10f), h * 0.88f)
            close()
        }
        drawPath(path, color)
        drawLine(color, Offset(x(0.82f), h * 0.12f), Offset(x(0.82f), h * 0.88f), w * 0.14f, StrokeCap.Round)
    }
}
