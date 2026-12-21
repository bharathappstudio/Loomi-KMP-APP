package com.echo.loomi

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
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

/*
 * ---------------------------------------------------------------------------------------
 *  SHORTS  (100% native: no WebView, no HTML)
 *
 *  Songs come from Apple's free iTunes Search API (no key needed):
 *    - music-video previews (30 second video clips)   -> played as video
 *    - song previews (30 second audio + cover art)     -> played with the big cover picture
 *  Playback: Media3 ExoPlayer.  Swiping: Compose VerticalPager.
 *
 *  build.gradle (module):   implementation("androidx.media3:media3-exoplayer:1.5.1")
 * ---------------------------------------------------------------------------------------
 */

// Kept so existing callers continue compiling.
data class ShortVideo(
    val id: String,
    val title: String,
    val channelTitle: String,
    val description: String
)

private val InkColor = Color(0xFF0B0B0F)
private val MutedColor = Color(0xFF6E6E7A)
private val ChipColor = Color(0xFFF1F1F4)
private val SkeletonColor = Color(0xFFEDEDF0)

// =====================================================================================
//  SONG
// =====================================================================================
private class Song(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val previewUrl: String,
    val artwork: String,      // Apple picture address, "100x100bb" inside
    val isVideo: Boolean,     // true = 30 second music video, false = 30 second audio
    val date: String          // release date "2025-03-14"
) {
    val year: Int get() = date.take(4).toIntOrNull() ?: 0

    /** Same picture in another size. Apple makes any size on the fly. */
    fun art(size: Int): String = artwork.replace("100x100bb", "${size}x${size}bb")
}

/** "Kaavaalaa (From "Jailer")" -> "Kaavaalaa" */
private fun cleanName(raw: String): String {
    val noBrackets = raw.replace(Regex("\\s*[(\\[][^)\\]]*[)\\]]\\s*$"), "").trim()
    return noBrackets.ifEmpty { raw.trim() }
}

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
    CoroutineScope(Dispatchers.IO).launch {
        runCatching {
            if (ShortsRepo.savedTags(app).isNotEmpty()) {
                if (ShortsRepo.currentSongs(app, 12).size < 12) ShortsRepo.nextBatch(app)
                val songs = ShortsRepo.currentSongs(app, 12)
                prefetchImages(app, songs.map { it.art(400) })
                songs.firstOrNull()?.let { prefetchImages(app, listOf(it.art(300), it.art(1000))) }
            }
        }
    }
}

// =====================================================================================
//  FLOW:   1) PICK  white screen: choose favourites, bottom "Next" button
//          2) LIST  "Made for you": covers + song names, bottom "Play" button
//          3) PLAY  full screen video / cover only, swipe up for the next song
//  First time: PICK -> LIST -> PLAY.  Next times: PLAY right away (fast).
//  Back from the player goes to the playlist, back from the playlist closes Shorts.
// =====================================================================================
private enum class ShortsStage { PICK, LIST, PLAY }

@Composable
fun ShortsScreen(onBack: () -> Unit) {
    val appContext = LocalContext.current.applicationContext
    val alreadySaved = remember { ShortsRepo.savedTags(appContext).isNotEmpty() }
    var hasSaved by remember { mutableStateOf(alreadySaved) }
    var stage by remember { mutableStateOf(if (alreadySaved) ShortsStage.PLAY else ShortsStage.PICK) }
    var startId by remember { mutableStateOf<Long?>(null) }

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
                text = "Pick your favourite Tamil singers, music directors, song years and moods. We will suggest songs for you.",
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
//  2) PLAYLIST : "Made for you", big covers + song names, "Play" button at the bottom
//  Songs saved on the phone show at once. New ones are added as soon as they arrive.
// =====================================================================================
@Composable
private fun PlaylistScreen(
    onPlay: (Long?) -> Unit,
    onEdit: () -> Unit,
    onBack: () -> Unit
) {
    val appContext = LocalContext.current.applicationContext
    var songs by remember { mutableStateOf<List<Song>?>(null) }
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
                        text = "No songs found",
                        color = InkColor,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Check your internet, or pick other favourites.",
                        color = MutedColor,
                        fontSize = 15.sp
                    )
                    Spacer(Modifier.height(20.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(24.dp))
                                .background(InkColor)
                                .clickable { reload++ }
                                .padding(horizontal = 26.dp, vertical = 13.dp)
                        ) {
                            Text(
                                text = "Try again",
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(24.dp))
                                .background(ChipColor)
                                .clickable { onEdit() }
                                .padding(horizontal = 26.dp, vertical = 13.dp)
                        ) {
                            Text(
                                text = "Edit picks",
                                color = InkColor,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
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

/** Small "VIDEO" label for songs that play as a music video clip. */
@Composable
private fun VideoBadge(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(Color.Black.copy(alpha = 0.55f))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = "VIDEO",
            color = Color.White,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

/** First song: big cover with the name on top of it. */
@Composable
private fun HeroTile(song: Song, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(1.3f)
            .clip(RoundedCornerShape(24.dp))
            .background(SkeletonColor)
            .clickable { onClick() }
    ) {
        ThumbImage(url = song.art(300), modifier = Modifier.fillMaxSize())      // fast one first
        ThumbImage(url = song.art(1000), modifier = Modifier.fillMaxSize())     // sharp one fades in over it
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(130.dp)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f))))
        )
        if (song.isVideo) VideoBadge(Modifier.align(Alignment.TopStart).padding(14.dp))
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 16.dp, end = 68.dp, bottom = 14.dp)
        ) {
            Text(
                text = song.title,
                color = Color.White,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = song.artist,
                color = Color.White.copy(alpha = 0.8f),
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(14.dp)
                .size(44.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.94f)),
            contentAlignment = Alignment.Center
        ) {
            PlayTriangle(color = InkColor, size = 16.dp)
        }
    }
}

@Composable
private fun SmallTile(song: Song, onClick: () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().clickable { onClick() }) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(18.dp))
                .background(SkeletonColor)
        ) {
            ThumbImage(url = song.art(400), modifier = Modifier.fillMaxSize())
            if (song.isVideo) VideoBadge(Modifier.align(Alignment.TopStart).padding(8.dp))
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp)
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.92f)),
                contentAlignment = Alignment.Center
            ) {
                PlayTriangle(color = InkColor, size = 12.dp)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = song.title,
            color = InkColor,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = song.artist,
            color = MutedColor,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SkeletonGrid() {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        SkeletonBox(Modifier.fillMaxWidth().aspectRatio(1.3f), 24.dp)
        repeat(2) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                repeat(2) {
                    Column(modifier = Modifier.weight(1f)) {
                        SkeletonBox(Modifier.fillMaxWidth().aspectRatio(1f), 18.dp)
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
//  3) PLAYER : full screen, native.  Swipe up = next song.  Tap = pause / play.
//  Each page has its own ExoPlayer. The next page is prepared while you watch the current one,
//  so the swipe shows a song that is already loaded.
// =====================================================================================
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ShortsPlayer(startId: Long?, onBack: () -> Unit) {
    val appContext = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()

    // Songs for this user. The song picked in the playlist goes first.
    val songs = remember {
        val saved = ShortsRepo.startSongs(appContext)
        val chosen = startId?.let { ShortsRepo.songById(it) }
        val first = if (chosen != null) listOf(chosen) + saved.filter { it.id != chosen.id } else saved
        mutableStateListOf<Song>().apply { addAll(first) }
    }
    var userPaused by remember { mutableStateOf(false) }
    var appPaused by remember { mutableStateOf(false) }
    var restartTick by remember { mutableStateOf(0) }
    val pagerState = rememberPagerState(pageCount = { songs.size })

    BackHandler { onBack() }
    PlayerSystemUi()

    // stop the sound when the app goes to the background
    val owner = LocalContext.current.findActivity() as? LifecycleOwner
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) appPaused = true
            if (event == Lifecycle.Event.ON_RESUME) appPaused = false
        }
        owner?.lifecycle?.addObserver(observer)
        onDispose { owner?.lifecycle?.removeObserver(observer) }
    }

    // endless: load more songs before the end. If nothing new exists, songs come back (replay).
    LaunchedEffect(Unit) {
        snapshotFlow { pagerState.currentPage }.collect { page ->
            userPaused = false
            songs.getOrNull(page)?.let { ShortsRepo.markWatched(it.id) }
            if (page >= songs.size - 4) {
                val more = ShortsRepo.nextBatch(appContext).orEmpty()
                val known = songs.map { it.id }.toHashSet()
                val fresh = more.filter { it.id !in known }
                if (fresh.isNotEmpty()) {
                    songs.addAll(fresh)
                } else if (songs.isNotEmpty()) {
                    songs.addAll(songs.toList().shuffled())
                }
            }
        }
    }

    // nothing loaded yet (for example no internet): keep trying until songs arrive
    LaunchedEffect(Unit) {
        while (songs.isEmpty()) {
            val more = ShortsRepo.nextBatch(appContext).orEmpty()
            if (more.isNotEmpty() && songs.isEmpty()) songs.addAll(more) else delay(3000)
        }
    }

    VerticalPager(
        state = pagerState,
        modifier = Modifier.fillMaxSize().background(Color.Black),
        beyondViewportPageCount = 1
    ) { page ->
        PreviewPage(
            song = songs[page],
            isCurrent = pagerState.currentPage == page,
            paused = userPaused || appPaused,
            restartTick = restartTick,
            onTap = { userPaused = !userPaused },
            onEnded = {
                // auto next. If the next song is not loaded yet, play this one again.
                scope.launch {
                    if (pagerState.currentPage == page) {
                        if (page + 1 < songs.size) pagerState.animateScrollToPage(page + 1) else restartTick++
                    }
                }
            }
        )
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun PreviewPage(
    song: Song,
    isCurrent: Boolean,
    paused: Boolean,
    restartTick: Int,
    onTap: () -> Unit,
    onEnded: () -> Unit
) {
    val context = LocalContext.current
    val currentIsCurrent by rememberUpdatedState(isCurrent)
    val currentOnEnded by rememberUpdatedState(onEnded)
    var aspect by remember { mutableStateOf(16f / 9f) }
    var rendered by remember { mutableStateOf(false) }

    val player = remember {
        ExoPlayer.Builder(context)
            // start playing early: 30 second previews are small
            .setLoadControl(
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(2500, 30000, 500, 1000)
                    .build()
            )
            .build()
            .apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                        .setUsage(C.USAGE_MEDIA)
                        .build(),
                    true
                )
                repeatMode = Player.REPEAT_MODE_OFF
                playWhenReady = false
            }
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    aspect = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
                }
            }

            override fun onRenderedFirstFrame() {
                rendered = true
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED && currentIsCurrent) currentOnEnded()
            }

            override fun onPlayerError(error: PlaybackException) {
                if (currentIsCurrent) currentOnEnded() // broken preview: skip it
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    // load this song (the page next to the visible one does this too, so it is ready in time)
    LaunchedEffect(song.previewUrl) {
        rendered = false
        player.setMediaItem(MediaItem.fromUri(song.previewUrl))
        player.prepare()
    }
    // the page that comes on screen starts from the beginning
    LaunchedEffect(isCurrent) {
        if (isCurrent) player.seekTo(0)
    }
    LaunchedEffect(restartTick) {
        if (restartTick > 0 && isCurrent) {
            player.seekTo(0)
            player.playWhenReady = true
        }
    }
    LaunchedEffect(isCurrent, paused) {
        player.playWhenReady = isCurrent && !paused
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { onTap() },
        contentAlignment = Alignment.Center
    ) {
        if (song.isVideo) {
            val frame = if (aspect >= 1f) {
                Modifier.fillMaxWidth().aspectRatio(aspect)
            } else {
                Modifier.fillMaxHeight().aspectRatio(aspect)
            }
            Box(modifier = frame) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx -> TextureView(ctx) },
                    update = { view -> player.setVideoTextureView(view) },
                    onRelease = { view -> player.clearVideoTextureView(view) }
                )
                // the cover is shown at once and disappears when the first video frame is on screen
                if (!rendered) {
                    ThumbImage(url = song.art(600), fade = false, modifier = Modifier.fillMaxSize())
                }
            }
        } else {
            // audio preview: the big cover picture
            ThumbImage(
                url = song.art(1000),
                modifier = Modifier
                    .fillMaxWidth(0.86f)
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(26.dp))
            )
        }
    }
}

/** Hides the status bar + navigation bar and keeps the screen on while songs play. */
@Composable
private fun PlayerSystemUi() {
    val view = LocalView.current
    DisposableEffect(view) {
        val window = view.context.findActivity()?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        view.keepScreenOn = true
        onDispose {
            view.keepScreenOn = false
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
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

// =====================================================================================
//  WHAT THE USER CAN PICK  (add more names here any time)
//  Apple's song data has: singer / artist, song name, album (movie) name, genre, release date.
//  It has NO actor names, so there is no "actors" group.
// =====================================================================================

/**
 * kind: "mood" | "singer" | "artist" | "year" (release year) | "era" (decade)
 * terms:  what is searched at Apple.
 * words:  spellings that count as this singer / artist (checked inside the real song data).
 * verify: true = the song data must really contain the words (singers, artists).
 *         Moods are search hints only: Apple does not label songs by mood.
 */
private class Tag(
    val key: String,
    val label: String,
    val kind: String,
    val year: Int = 0,
    val terms: List<String> = emptyList(),
    val words: List<String> = emptyList(),
    val not: String = ""
) {
    val verify: Boolean get() = kind == "singer" || kind == "artist"

    private val matcher: Regex? by lazy {
        if (!verify) {
            null
        } else {
            val list = (if (words.isEmpty()) listOf(label.lowercase()) else words).filter { it.isNotEmpty() }
            Regex("(?<![a-z0-9])(" + list.joinToString("|") { Regex.escape(it) } + ")(?![a-z0-9])")
        }
    }
    private val notRegex: Regex? by lazy { if (not.isEmpty()) null else Regex(not) }

    /** True only if the song data (artist, album artist, song name, album) really names this pick. */
    fun matches(text: String): Boolean {
        val m = matcher ?: return true
        val cleaned = notRegex?.replace(text, " ") ?: text
        return m.containsMatchIn(cleaned)
    }

    fun searchTerms(): List<String> = when {
        terms.isNotEmpty() -> terms
        verify -> listOf(label, "$label tamil")
        else -> emptyList()
    }
}

private val TAG_GROUPS: List<Pair<String, List<Tag>>> = listOf(
    "Moods & types" to listOf(
        Tag("mood:romantic", "Romantic", "mood", terms = listOf("tamil romantic songs", "tamil love songs", "kadhal tamil songs")),
        Tag("mood:love", "Love", "mood", terms = listOf("tamil love songs", "tamil love hits", "kadhal songs")),
        Tag("mood:hiphop", "Hip Hop", "mood", terms = listOf("tamil hip hop", "tamil rap songs", "hiphop tamizha")),
        Tag("mood:melody", "Melody", "mood", terms = listOf("tamil melody songs", "tamil melodies", "tamil melody hits")),
        Tag("mood:kuthu", "Kuthu", "mood", terms = listOf("tamil kuthu songs", "kuthu tamil dance", "tamil gaana")),
        Tag("mood:gaana", "Gaana", "mood", terms = listOf("tamil gaana songs", "chennai gaana", "gaana")),
        Tag("mood:sad", "Sad", "mood", terms = listOf("tamil sad songs", "tamil heartbreak songs", "soga paadal")),
        Tag("mood:mass", "Mass", "mood", terms = listOf("tamil mass songs", "tamil mass hits", "tamil hero intro songs")),
        Tag("mood:folk", "Folk", "mood", terms = listOf("tamil folk songs", "naattupura paadal", "tamil village songs")),
        Tag("mood:party", "Party", "mood", terms = listOf("tamil party songs", "tamil dance songs", "tamil club hits")),
        Tag("mood:motivation", "Motivation", "mood", terms = listOf("tamil motivational songs", "tamil inspirational songs"))
    ),
    "Singers" to listOf(
        Tag("singer:sid", "Sid Sriram", "singer", words = listOf("sid sriram")),
        Tag("singer:shreya", "Shreya Ghoshal", "singer", words = listOf("shreya ghoshal")),
        Tag("singer:chinmayi", "Chinmayi", "singer", words = listOf("chinmayi")),
        Tag("singer:haricharan", "Haricharan", "singer", words = listOf("haricharan")),
        Tag("singer:karthik", "Karthik", "singer", words = listOf("karthik"), not = "karthik (raja|subbaraj|naren|narayan|sivakumar)"),
        Tag("singer:vijayprakash", "Vijay Prakash", "singer", words = listOf("vijay prakash")),
        Tag("singer:dhee", "Dhee", "singer", words = listOf("dhee")),
        Tag("singer:pradeep", "Pradeep Kumar", "singer", words = listOf("pradeep kumar")),
        Tag("singer:anthony", "Anthony Daasan", "singer", words = listOf("anthony daasan", "anthony dasan")),
        Tag("singer:jonita", "Jonita Gandhi", "singer", words = listOf("jonita gandhi"))
    ),
    "Music directors & artists" to listOf(
        Tag("artist:anirudh", "Anirudh Ravichander", "artist", words = listOf("anirudh")),
        Tag("artist:arr", "A. R. Rahman", "artist", words = listOf("a. r. rahman", "a.r. rahman", "a r rahman", "ar rahman", "rahman")),
        Tag("artist:yuvan", "Yuvan Shankar Raja", "artist", words = listOf("yuvan shankar raja", "yuvan")),
        Tag("artist:ilaiyaraaja", "Ilaiyaraaja", "artist", words = listOf("ilaiyaraaja", "ilayaraja", "ilaiyaraja", "ilayaraaja")),
        Tag("artist:harris", "Harris Jayaraj", "artist", words = listOf("harris jayaraj")),
        Tag("artist:gvp", "G. V. Prakash Kumar", "artist", words = listOf("g. v. prakash", "g.v. prakash", "gv prakash", "g v prakash")),
        Tag("artist:imman", "D. Imman", "artist", words = listOf("d. imman", "d imman", "imman")),
        Tag("artist:santhosh", "Santhosh Narayanan", "artist", words = listOf("santhosh narayanan")),
        Tag("artist:hiphop", "Hiphop Tamizha", "artist", words = listOf("hiphop tamizha", "hip hop tamizha")),
        Tag("artist:sai", "Sai Abhyankkar", "artist", words = listOf("sai abhyankkar", "sai abhyankar")),
        Tag("artist:antony", "Vijay Antony", "artist", words = listOf("vijay antony")),
        Tag("artist:sean", "Sean Roldan", "artist", words = listOf("sean roldan")),
        Tag("artist:justin", "Justin Prabhakaran", "artist", words = listOf("justin prabhakaran")),
        Tag("artist:ghibran", "Ghibran", "artist", words = listOf("ghibran", "jibran")),
        Tag("artist:leon", "Leon James", "artist", words = listOf("leon james"))
    ),
    "Years" to listOf(
        Tag("year:2026", "2026", "year", 2026),
        Tag("year:2025", "2025", "year", 2025),
        Tag("year:2024", "2024", "year", 2024),
        Tag("year:2023", "2023", "year", 2023),
        Tag("year:2022", "2022", "year", 2022),
        Tag("era:2010s", "2010s", "era", 2010),
        Tag("era:2000s", "2000s", "era", 2000),
        Tag("era:90s", "90s", "era", 1990)
    )
)

private val TAGS_BY_KEY: Map<String, Tag> = TAG_GROUPS.flatMap { it.second }.associateBy { it.key }

// =====================================================================================
//  RECOMMENDATION ENGINE
//  Picks -> Apple searches -> every song is checked (Tamil genre, has a preview, real artist match,
//  real release year) -> saved on the phone. It never runs dry: when nothing new is found,
//  songs are replayed.
// =====================================================================================

/** One Apple search. years = allowed release years (empty = any). */
private class Plan(
    val term: String,
    val entity: String,              // "musicVideo" or "song"
    val tag: Tag?,
    val years: List<IntRange>,
    val newestFirst: Boolean
)

private fun buildPlans(selected: List<Tag>): List<Plan> {
    val base = selected.filter { it.kind == "mood" || it.kind == "singer" || it.kind == "artist" }
    val years = selected.filter { it.kind == "year" }
    val eras = selected.filter { it.kind == "era" }
    val ranges = ArrayList<IntRange>()
    years.forEach { ranges.add(it.year..it.year) }
    eras.forEach { ranges.add(it.year..(it.year + 9)) }
    val entities = listOf("musicVideo", "song")

    val out = ArrayList<Plan>()
    // picked moods / singers / artists (limited to the chosen years, if any)
    for (tag in base) {
        for (term in tag.searchTerms()) {
            for (entity in entities) out.add(Plan(term, entity, tag, ranges, ranges.isEmpty()))
        }
    }
    // picked years and decades: songs released in them
    for (y in years) {
        val terms = listOf("tamil songs ${y.year}", "tamil hits ${y.year}", "latest tamil songs ${y.year}", "tamil movie songs ${y.year}")
        for (term in terms) for (entity in entities) out.add(Plan(term, entity, null, ranges, false))
    }
    for (e in eras) {
        val terms = listOf("tamil ${e.label} hits", "${e.label} tamil songs", "tamil evergreen ${e.label}", "tamil old songs ${e.label}")
        for (term in terms) for (entity in entities) out.add(Plan(term, entity, null, ranges, false))
    }
    if (out.isEmpty()) {
        for (term in listOf("tamil songs 2026", "latest tamil hits", "tamil new songs")) {
            for (entity in entities) out.add(Plan(term, entity, null, emptyList(), true))
        }
    }
    return out
}

private val BLOCKED = Regex(
    "(?<![a-z0-9])(karaoke|instrumental|ringtone|originally performed|tribute|remix|mashup|lofi|lo-fi|slowed|reverb|sped up)(?![a-z0-9])"
)

private object ShortsRepo {
    private var prefs: SharedPreferences? = null
    private val watched = LinkedHashSet<Long>()                 // already shown
    private val queue = LinkedHashSet<Long>()                   // saved, not shown yet
    private val songs = LinkedHashMap<Long, Song>()             // every known song (for replay + playlist screen)
    private var tags: Set<String> = emptySet()
    private var plans: List<Plan> = emptyList()
    private var planIndex = 0
    private var generation = 0
    private val fetchLock = Mutex()

    @Synchronized
    private fun ensure(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences("tamil_apple_cache", Context.MODE_PRIVATE)
        prefs = p
        tags = split(p.getString("tags", "")).toSet()
        watched.addAll(splitLongs(p.getString("watched", "")))
        queue.addAll(splitLongs(p.getString("queue", "")))
        loadSongs(p.getString("songs", ""))
        rebuildPlans()
    }

    private fun split(s: String?): List<String> = s.orEmpty().split(',').filter { it.isNotEmpty() }
    private fun splitLongs(s: String?): List<Long> = split(s).mapNotNull { it.toLongOrNull() }

    private fun rebuildPlans() {
        plans = buildPlans(tags.mapNotNull { TAGS_BY_KEY[it] }).shuffled()
        planIndex = 0
    }

    private fun loadSongs(text: String?) {
        if (text.isNullOrEmpty()) return
        try {
            val arr = JSONArray(text)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optLong("id", 0L)
                if (id == 0L) continue
                songs[id] = Song(
                    id = id,
                    title = o.optString("t"),
                    artist = o.optString("a"),
                    album = o.optString("c"),
                    previewUrl = o.optString("p"),
                    artwork = o.optString("i"),
                    isVideo = o.optBoolean("v"),
                    date = o.optString("d")
                )
            }
        } catch (e: Exception) {
            android.util.Log.e("ShortsRepo", "song load failed", e)
        }
    }

    private fun save(withSongs: Boolean = true) {
        val edit = prefs?.edit() ?: return
        edit.putString("tags", tags.joinToString(","))
        edit.putString("queue", queue.joinToString(","))
        edit.putString("watched", watched.joinToString(","))
        if (withSongs) {
            val arr = JSONArray()
            for (s in songs.values) {
                arr.put(
                    JSONObject()
                        .put("id", s.id).put("t", s.title).put("a", s.artist).put("c", s.album)
                        .put("p", s.previewUrl).put("i", s.artwork).put("v", s.isVideo).put("d", s.date)
                )
            }
            edit.putString("songs", arr.toString())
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
        songs.clear()
        watched.clear()
        generation++
        rebuildPlans()
        save()
    }

    @Synchronized
    fun songById(id: Long): Song? = songs[id]

    /** Songs for the player: saved songs not shown yet, in random order. If all were shown: replay. */
    @Synchronized
    fun startSongs(context: Context): List<Song> {
        ensure(context)
        val fresh = queue.filter { it !in watched }.mapNotNull { songs[it] }
        return if (fresh.isNotEmpty()) fresh.shuffled() else songs.values.toList().shuffled()
    }

    @Synchronized
    fun markWatched(id: Long) {
        queue.remove(id)
        watched.remove(id)
        watched.add(id)
        while (watched.size > 800) watched.remove(watched.first())
        save(withSongs = false)
    }

    /** Songs for the playlist screen. Fresh songs first, padded with known songs, so it is never empty. */
    @Synchronized
    fun currentSongs(context: Context, maxCount: Int): List<Song> {
        ensure(context)
        val fresh = queue.filter { it !in watched }.mapNotNull { songs[it] }
        if (fresh.size >= maxCount) return fresh.take(maxCount)
        val used = fresh.map { it.id }.toSet()
        return (fresh + songs.values.filter { it.id !in used }).take(maxCount)
    }

    @Synchronized
    private fun freshCount(context: Context): Int {
        ensure(context)
        return queue.count { it !in watched && songs.containsKey(it) }
    }

    @Synchronized
    private fun addToQueue(items: List<Song>): List<Song> {
        val fresh = items.distinctBy { it.id }.filter { it.id !in watched && it.id !in queue }
        for (s in fresh) {
            queue.add(s.id)
            songs[s.id] = s
        }
        while (queue.size > 400) queue.remove(queue.first())
        while (songs.size > 700) songs.remove(songs.keys.first())
        save()
        return fresh
    }

    @Synchronized
    private fun replaySongs(): List<Song> = songs.values.toList().shuffled().take(40)

    /** Loads more songs until there are at least [minCount] fresh ones. [onBatch] runs after each batch. */
    suspend fun fillUp(context: Context, minCount: Int, onBatch: () -> Unit) {
        var tries = 0
        while (tries < 3 && freshCount(context) < minCount) {
            val got = nextBatch(context) ?: break      // null = network problem
            tries++
            if (got.isNotEmpty()) onBatch()
        }
    }

    /** New songs not seen before. Never "dry": if nothing new is found, known songs come back for replay.
     *  null = network error. */
    suspend fun nextBatch(context: Context): List<Song>? = fetchLock.withLock {
        withContext(Dispatchers.IO) { fetchNext(context) }
    }

    private fun fetchNext(context: Context): List<Song>? {
        ensure(context)
        val gen = synchronized(this) { generation }
        val list = synchronized(this) { plans }
        if (list.isEmpty()) return emptyList()

        for (attempt in 0 until 3) {
            val plan = list[planIndex % list.size]
            planIndex++
            val found = searchApple(plan) ?: return null
            if (gen != synchronized(this) { generation }) return emptyList()   // picks changed meanwhile
            val fresh = addToQueue(found)
            if (fresh.isNotEmpty()) return fresh
        }
        return replaySongs()
    }
}

// =====================================================================================
//  APPLE iTUNES SEARCH  (free, no key)
// =====================================================================================
private fun httpGet(urlString: String): String? {
    var connection: HttpURLConnection? = null
    return try {
        val conn = URL(urlString).openConnection() as HttpURLConnection
        connection = conn
        conn.requestMethod = "GET"
        conn.connectTimeout = 6000
        conn.readTimeout = 8000
        if (conn.responseCode != 200) {
            android.util.Log.e("ShortsApple", "HTTP ${conn.responseCode}")
            null
        } else {
            conn.inputStream.bufferedReader().use { it.readText() }
        }
    } catch (e: Exception) {
        android.util.Log.e("ShortsApple", "Request failed", e)
        null
    } finally {
        connection?.disconnect()
    }
}

/**
 * Runs one search and keeps only real matches:
 *  - has a preview, Tamil genre
 *  - released in a chosen year (if years were chosen)
 *  - singer / artist name really in the song data (if a singer / artist was chosen)
 *  - not karaoke / instrumental / remix / ...
 * null = network error.
 */
private fun searchApple(plan: Plan): List<Song>? {
    val media = if (plan.entity == "musicVideo") "musicVideo" else "music"
    val url = "https://itunes.apple.com/search?term=" + URLEncoder.encode(plan.term, "UTF-8") +
        "&country=IN&media=$media&entity=${plan.entity}&limit=200"
    val body = httpGet(url) ?: return null
    val arr = runCatching { JSONObject(body).optJSONArray("results") }.getOrNull() ?: return null

    val out = ArrayList<Song>()
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        val kind = o.optString("kind")
        if (kind != "song" && kind != "music-video") continue
        val preview = o.optString("previewUrl")
        val id = o.optLong("trackId", 0L)
        if (preview.isEmpty() || id == 0L) continue
        if (!o.optString("primaryGenreName").contains("tamil", ignoreCase = true)) continue

        val date = o.optString("releaseDate").take(10)
        val year = date.take(4).toIntOrNull() ?: 0
        if (plan.years.isNotEmpty() && plan.years.none { year in it }) continue

        val title = o.optString("trackName")
        val artist = o.optString("artistName")
        val album = o.optString("collectionName")
        val albumArtist = o.optString("collectionArtistName")
        val text = (artist + " " + albumArtist + " " + title + " " + album).lowercase()
        if (BLOCKED.containsMatchIn(text)) continue
        val tag = plan.tag
        if (tag != null && tag.verify && !tag.matches(text)) continue

        out.add(
            Song(
                id = id,
                title = cleanName(title),
                artist = artist,
                album = album,
                previewUrl = preview,
                artwork = o.optString("artworkUrl100"),
                isVideo = kind == "music-video",
                date = date
            )
        )
    }

    val unique = out.distinctBy { it.id }
    // latest first (in small shuffled groups, so it is not always the same order), or fully random
    return if (plan.newestFirst) {
        unique.sortedByDescending { it.date }.chunked(15).flatMap { it.shuffled() }
    } else {
        unique.shuffled()
    }
}
