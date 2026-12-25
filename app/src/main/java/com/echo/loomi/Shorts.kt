package com.echo.loomi

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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

    private var tracks: List<Track> = emptyList()
    private var index = 0
    private var player: MediaPlayer? = null
    private var ready = false
    private var failures = 0
    private var loading: Job? = null
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    /** Nav bar icon: tap to play, tap again to stop. */
    fun toggle() = if (visible) stop() else start()

    fun stop() {
        visible = false
        playing = false
        loading?.cancel()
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
        return (tamil.ifEmpty { all })
            .map { it.first }
            .distinctBy { it.id }
            .sortedByDescending { it.released }
            .take(100)
    }
}

/** The floating player pill. Colors follow the app theme. */
@Composable
fun MusicMiniPlayer(modifier: Modifier = Modifier) {
    MusicEffects()

    AnimatedVisibility(
        visible = MusicPlayer.visible,
        enter = fadeIn() + slideInVertically { it / 2 },
        exit = fadeOut() + slideOutVertically { it / 2 },
        modifier = modifier
    ) {
        val colors = MaterialTheme.colorScheme
        val track = MusicPlayer.current
        val pill = RoundedCornerShape(50)

        Row(
            modifier = Modifier
                .padding(horizontal = 16.dp)
                .widthIn(max = 440.dp)
                .fillMaxWidth()
                .height(68.dp)
                .shadow(8.dp, pill)
                .clip(pill)
                .background(colors.primaryContainer)
                // taps on the pill must not reach the list behind it
                .clickable(enabled = true, onClick = {})
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AsyncImage(
                model = track?.image,
                contentDescription = track?.movie,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(48.dp).clip(CircleShape).background(colors.surface)
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f).fadingEdges()) {
                MovingText(
                    text = track?.song ?: MusicPlayer.message,
                    size = 15,
                    weight = FontWeight.Bold,
                    color = colors.onPrimaryContainer
                )
                if (track != null) {
                    MovingText(
                        text = MusicPlayer.message.ifEmpty { "${track.movie}  •  ${track.artist}" },
                        size = 12,
                        weight = FontWeight.Normal,
                        color = colors.onPrimaryContainer.copy(alpha = 0.7f)
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            RoundButton("Previous song", colors.surface, CircleShape, 40.dp, MusicPlayer::previous) {
                SkipIcon(colors.onSurface, forward = false)
            }
            Spacer(Modifier.width(8.dp))
            RoundButton(
                if (MusicPlayer.playing) "Pause" else "Play",
                colors.primary, RoundedCornerShape(16.dp), 46.dp, MusicPlayer::playPause
            ) {
                PlayPauseIcon(colors.onPrimary, MusicPlayer.playing)
            }
            Spacer(Modifier.width(8.dp))
            RoundButton("Next song", colors.surface, CircleShape, 40.dp, MusicPlayer::next) {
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

@Composable
private fun RoundButton(
    label: String,
    background: Color,
    shape: Shape,
    size: Dp,
    onClick: () -> Unit,
    icon: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(shape)
            .background(background)
            .clickable(role = Role.Button, onClick = onClick)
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
