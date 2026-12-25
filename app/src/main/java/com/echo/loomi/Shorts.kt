package com.echo.loomi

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

/** Plays 30 second previews of Tamil songs. Music only, no video. */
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
            val found = withContext(Dispatchers.IO) { fetchTracks() }
            if (found.isEmpty()) {
                message = "No internet. Tap play to retry"
                playing = false
            } else {
                tracks = found
                index = 0
                open()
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
                if (playing) it.start()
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
        player?.release()
        player = null
    }

    // newest Tamil love and hit songs from the Apple iTunes search (free, no key)
    private fun fetchTracks(): List<Track> {
        val terms = listOf("tamil love songs", "latest tamil songs", "tamil trending hits", "anirudh tamil", "sai abhyankkar")
        val all = mutableListOf<Pair<Track, String>>()
        terms.forEach { term ->
            try {
                val url = URL(
                    "https://itunes.apple.com/search?country=IN&media=music&entity=song&limit=100&term=" +
                        URLEncoder.encode(term, "UTF-8")
                )
                val connection = url.openConnection() as HttpURLConnection
                connection.connectTimeout = 10_000
                connection.readTimeout = 10_000
                val body = connection.inputStream.bufferedReader().use { it.readText() }
                val results = JSONObject(body).getJSONArray("results")
                for (i in 0 until results.length()) {
                    val item = results.getJSONObject(i)
                    val preview = item.optString("previewUrl")
                    if (preview.isEmpty()) continue
                    all += Track(
                        id = item.optLong("trackId"),
                        song = item.optString("trackName").substringBefore(" (From"),
                        movie = item.optString("collectionName")
                            .substringBefore(" (Original").substringBefore(" - "),
                        artist = item.optString("artistName"),
                        image = item.optString("artworkUrl100").replace("100x100", "600x600"),
                        preview = preview,
                        released = item.optString("releaseDate")
                    ) to item.optString("primaryGenreName")
                }
            } catch (e: Exception) {
                // try the next search
            }
        }
        val tamil = all.filter { it.second.contains("Tamil", ignoreCase = true) }
        // random pick across the love + trending searches, instead of always the newest first
        return (tamil.ifEmpty { all })
            .map { it.first }
            .distinctBy { it.id }
            .shuffled()
            .take(100)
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

/** The floating player pill. Colours auto-tint from the current song's artwork. */
@Composable
fun MusicMiniPlayer(modifier: Modifier = Modifier) {
    MusicEffects()

    val context = LocalContext.current
    LaunchedEffect(MusicPlayer.visible) {
        if (MusicPlayer.visible) {
            MusicNotificationService.start(context)
        } else {
            MusicNotificationService.stop(context)
        }
    }

    AnimatedVisibility(
        visible = MusicPlayer.visible,
        enter = fadeIn() + slideInVertically { it / 2 },
        exit = fadeOut() + slideOutVertically { it / 2 },
        modifier = modifier
    ) {
        val colors = MaterialTheme.colorScheme
        val track = MusicPlayer.current
        val pill = RoundedCornerShape(50)

        // Song-art colour (already a light pastel tone from fetchDominantColor),
        // animating smoothly whenever the song changes.
        val themeColor by animateColorAsState(
            targetValue = MusicPlayer.dominantColor ?: colors.primaryContainer,
            animationSpec = tween(600),
            label = "music_theme_color"
        )
        val onThemeColor by animateColorAsState(
            targetValue = MusicPlayer.dominantColor?.let { contrastingOn(themeColor) } ?: colors.onPrimaryContainer,
            animationSpec = tween(600),
            label = "music_theme_on_color"
        )

        Row(
            modifier = Modifier
                .padding(horizontal = 16.dp)
                .widthIn(max = 440.dp)
                .fillMaxWidth()
                .height(68.dp)
                .shadow(
                    elevation = 10.dp,
                    shape = pill,
                    ambientColor = themeColor.copy(alpha = 0.55f),
                    spotColor = themeColor.copy(alpha = 0.75f)
                )
                .clip(pill)
                .background(themeColor)
                // taps on the pill must not reach the list behind it
                .clickable(enabled = true, onClick = {})
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AnimatedContent(
                targetState = track?.id,
                transitionSpec = {
                    (fadeIn(tween(260)) + scaleIn(initialScale = 0.55f, animationSpec = spring(dampingRatio = 0.7f, stiffness = 360f)))
                        .togetherWith(fadeOut(tween(150)) + scaleOut(targetScale = 0.55f, animationSpec = tween(150)))
                },
                label = "album_art"
            ) { _ ->
                val request = remember(track?.id, track?.image) {
                    ImageRequest.Builder(context)
                        .data(track?.image)
                        .crossfade(true)
                        // keyed by track id so a new song never shows the old artwork
                        .memoryCacheKey(track?.id?.toString())
                        .build()
                }
                AsyncImage(
                    model = request,
                    contentDescription = track?.movie,
                    contentScale = ContentScale.Crop,
                    // same morphing clover/flower animation as AvatarShapes.kt, with a
                    // ring in the song's own pastel colour instead of a plain shadow
                    modifier = Modifier
                        .size(48.dp)
                        .autoShape(MUSIC_ART_SLOT, ring = themeColor, ringWidth = 2.dp)
                        .background(colors.surface)
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f).fadingEdges()) {
                MovingText(
                    text = track?.song ?: MusicPlayer.message,
                    size = 15,
                    weight = FontWeight.Bold,
                    color = onThemeColor
                )
                if (track != null) {
                    MovingText(
                        text = MusicPlayer.message.ifEmpty { "${track.movie}  •  ${track.artist}" },
                        size = 12,
                        weight = FontWeight.Normal,
                        color = onThemeColor.copy(alpha = 0.7f)
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            RoundButton(
                label = "Previous song",
                background = colors.surface,
                shape = fourLeafCloverShape(),
                width = 40.dp,
                onClick = MusicPlayer::previous
            ) {
                SkipIcon(colors.onSurface, forward = false)
            }
            Spacer(Modifier.width(8.dp))
            RoundButton(
                label = if (MusicPlayer.playing) "Pause" else "Play",
                background = colors.primary,
                shape = pill,
                width = 58.dp,
                height = 44.dp,
                onClick = MusicPlayer::playPause
            ) {
                PlayPauseIcon(colors.onPrimary, MusicPlayer.playing)
            }
            Spacer(Modifier.width(8.dp))
            RoundButton(
                label = "Next song",
                background = colors.surface,
                shape = fourLeafCloverShape(),
                width = 40.dp,
                onClick = MusicPlayer::next
            ) {
                SkipIcon(colors.onSurface, forward = true)
            }
        }
    }
}

/** Pauses for calls, for other apps' audio, and when the whole app goes to the background. */
@Composable
private fun MusicEffects() {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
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

    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                scope.launch {
                    delay(700)   // opening a chat also stops this screen, so wait a moment
                    if (!isAppInForeground) MusicPlayer.pause()
                }
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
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

// Picks readable text/icon colour (near-black or near-white) for whatever
// background colour the theming landed on.
private fun contrastingOn(background: Color): Color {
    val luminance = 0.299f * background.red + 0.587f * background.green + 0.114f * background.blue
    return if (luminance > 0.6f) Color.Black.copy(alpha = 0.87f) else Color.White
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
