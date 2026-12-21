package com.echo.loomi

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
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

data class ShortVideo(
    val id: String,
    val title: String,
    val channelTitle: String,
    val description: String
)

private const val COVERR_API_KEY = "d93d04fa002961d2c972d074be43ed18"
private const val COVERR_VIDEOS_URL = "https://api.coverr.co/videos"
private const val PREVIEW_DURATION_MS = 30_000L
private const val FILTER_VERSION = 1

private val InkColor = Color(0xFF0B0B0F)
private val MutedColor = Color(0xFF6E6E7A)
private val ChipColor = Color(0xFFF1F1F4)
private val SkeletonColor = Color(0xFFEDEDF0)

private fun prefetchImages(context: Context, urls: List<String>) {
    val loader = context.imageLoader
    for (url in urls.filter { it.isNotBlank() }) {
        loader.enqueue(ImageRequest.Builder(context).data(url).build())
    }
}

fun prefetchShorts(context: Context) {
    val app = context.applicationContext
    CoroutineScope(Dispatchers.IO).launch {
        runCatching {
            if (ShortsRepo.savedTags(app).isNotEmpty()) {
                if (ShortsRepo.currentClips(app, 12).size < 12) ShortsRepo.nextBatch(app)
                prefetchImages(app, ShortsRepo.currentClips(app, 12).map { it.posterUrl })
            }
        }
    }
}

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

        ShortsStage.PLAY -> NativeShortsPlayer(
            startId = startId,
            onBack = { stage = ShortsStage.LIST }
        )
    }
}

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
                text = "What clips do you\nwant to watch?",
                color = InkColor,
                fontSize = 32.sp,
                lineHeight = 38.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = "Pick moods and scenes. Every clip plays as a native 30s Apple-style preview.",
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
            Spacer(Modifier.height(110.dp))
        }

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

@Composable
private fun PlaylistScreen(
    onPlay: (String?) -> Unit,
    onEdit: () -> Unit,
    onBack: () -> Unit
) {
    val appContext = LocalContext.current.applicationContext
    var clips by remember { mutableStateOf<List<CoverrClip>?>(null) }
    var reload by remember { mutableStateOf(0) }
    val summary = remember {
        ShortsRepo.savedTags(appContext).mapNotNull { TAGS_BY_KEY[it]?.label }.joinToString("  ·  ")
    }

    LightSystemBars()
    BackHandler { onBack() }
    LaunchedEffect(reload) {
        clips = null
        val saved = ShortsRepo.currentClips(appContext, 30)
        if (saved.isNotEmpty()) clips = saved
        ShortsRepo.fillUp(appContext, minCount = 12) {
            clips = ShortsRepo.currentClips(appContext, 30)
        }
        if (clips == null) clips = emptyList()
    }

    val list = clips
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
                        text = "Could not load clips",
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
                        HeroTile(clip = list.first(), onClick = { onPlay(list.first().id) })
                    }
                    items(list.drop(1), key = { it.id }) { clip ->
                        SmallTile(clip = clip, onClick = { onPlay(clip.id) })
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

@Composable
private fun HeroTile(clip: CoverrClip, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(24.dp))
            .background(SkeletonColor)
            .clickable { onClick() }
    ) {
        ThumbImage(url = clip.posterUrl, modifier = Modifier.fillMaxSize())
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
                text = clip.title,
                color = Color.White,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "30s preview · ${clip.creator.ifEmpty { "Coverr" }}",
                color = Color.White.copy(alpha = 0.78f),
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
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
private fun SmallTile(clip: CoverrClip, onClick: () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().clickable { onClick() }) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(16.dp))
                .background(SkeletonColor)
        ) {
            ThumbImage(url = clip.posterUrl, modifier = Modifier.fillMaxSize())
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
            text = clip.title,
            color = InkColor,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = "30s preview",
            color = MutedColor,
            fontSize = 12.sp,
            maxLines = 1
        )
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
//  NATIVE PLAYER: Media3 ExoPlayer + 30s Apple-style preview loop/advance
// =====================================================================================
@Composable
private fun NativeShortsPlayer(startId: String?, onBack: () -> Unit) {
    val context = LocalContext.current
    val appContext = context.applicationContext

    var clips by remember {
        mutableStateOf(
            ShortsRepo.startClips(appContext).let { saved ->
                if (startId == null) saved
                else saved.find { it.id == startId }?.let { picked ->
                    listOf(picked) + saved.filter { it.id != startId }
                } ?: saved
            }
        )
    }

    BackHandler { onBack() }
    ImmersiveMode()

    LaunchedEffect(clips.size) {
        if (clips.isEmpty()) {
            ShortsRepo.fillUp(appContext, minCount = 8) {
                clips = ShortsRepo.startClips(appContext)
            }
        }
    }

    if (clips.isEmpty()) {
        Box(
            modifier = Modifier.fillMaxSize().background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            Text("Loading Coverr previews…", color = Color.White, fontSize = 15.sp)
        }
        return
    }

    val pagerState = rememberPagerState(pageCount = { clips.size })
    val exoPlayer = remember {
        ExoPlayer.Builder(appContext).build().apply {
            repeatMode = Player.REPEAT_MODE_OFF
            playWhenReady = true
        }
    }

    var previewProgress by remember { mutableStateOf(0f) }
    var isPaused by remember { mutableStateOf(false) }

    DisposableEffect(exoPlayer) {
        onDispose { exoPlayer.release() }
    }

    LaunchedEffect(pagerState.currentPage, clips) {
        val current = clips.getOrNull(pagerState.currentPage) ?: return@LaunchedEffect
        isPaused = false
        previewProgress = 0f
        ShortsRepo.markWatched(current.id)

        exoPlayer.setMediaItem(MediaItem.fromUri(current.videoUrl))
        exoPlayer.prepare()
        exoPlayer.seekTo(0L)
        exoPlayer.playWhenReady = true

        if (pagerState.currentPage >= clips.size - 4) {
            val added = ShortsRepo.nextBatch(appContext)
            if (!added.isNullOrEmpty()) {
                clips = ShortsRepo.currentClips(appContext, 60)
            }
        }
    }

    // Apple 30s preview timer + progress bar
    LaunchedEffect(pagerState.currentPage, isPaused) {
        while (true) {
            if (!isPaused && exoPlayer.isPlaying) {
                val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
                if (pos >= PREVIEW_DURATION_MS) {
                    val nextPage = pagerState.currentPage + 1
                    if (nextPage < clips.size) {
                        pagerState.animateScrollToPage(nextPage)
                    } else {
                        exoPlayer.seekTo(0L)
                        exoPlayer.play()
                    }
                    break
                }
                previewProgress = (pos.toFloat() / PREVIEW_DURATION_MS.toFloat()).coerceIn(0f, 1f)
            }
            delay(100L)
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        VerticalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize()
        ) { page ->
            val clip = clips[page]
            val isActive = page == pagerState.currentPage

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .clickable {
                        if (isActive) {
                            if (exoPlayer.isPlaying) {
                                exoPlayer.pause()
                                isPaused = true
                            } else {
                                exoPlayer.play()
                                isPaused = false
                            }
                        }
                    }
            ) {
                if (isActive) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                useController = false
                                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                                player = exoPlayer
                            }
                        },
                        update = { it.player = exoPlayer }
                    )
                } else {
                    ThumbImage(
                        url = clip.posterUrl,
                        modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).align(Alignment.Center)
                    )
                }

                // Minimal native overlay (top back pill + bottom 30s preview bar)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.55f))
                            .clickable { onBack() }
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Text("List", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.55f))
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                    ) {
                        Text(
                            text = if (isPaused) "Paused · 30s" else "30s Preview",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f))))
                        .padding(horizontal = 18.dp, vertical = 16.dp)
                ) {
                    Text(
                        text = clip.title,
                        color = Color.White,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { if (isActive) previewProgress else 0f },
                        modifier = Modifier.fillMaxWidth().height(3.dp).clip(CircleShape),
                        color = Color.White,
                        trackColor = Color.White.copy(alpha = 0.25f)
                    )
                }
            }
        }
    }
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
//  COVERR REPO + API
// =====================================================================================
private data class CoverrClip(
    val id: String,
    val title: String,
    val creator: String,
    val posterUrl: String,
    val videoUrl: String
)

private data class Tag(val key: String, val label: String, val query: String)

private val TAG_GROUPS: List<Pair<String, List<Tag>>> = listOf(
    "Moods" to listOf(
        Tag("mood:cinematic", "Cinematic", "cinematic"),
        Tag("mood:nature", "Nature", "nature"),
        Tag("mood:city", "City Night", "city night"),
        Tag("mood:ocean", "Ocean", "ocean"),
        Tag("mood:motion", "Motion", "abstract motion"),
        Tag("mood:minimal", "Minimal", "minimal")
    ),
    "Scenes" to listOf(
        Tag("scene:travel", "Travel", "travel"),
        Tag("scene:tech", "Tech", "technology"),
        Tag("scene:food", "Food", "food"),
        Tag("scene:fitness", "Fitness", "workout")
    )
)

private val TAGS_BY_KEY: Map<String, Tag> = TAG_GROUPS.flatMap { it.second }.associateBy { it.key }

private object ShortsRepo {
    private var prefs: SharedPreferences? = null
    private val watched = LinkedHashSet<String>()
    private val queue = LinkedHashSet<String>()
    private val clips = LinkedHashMap<String, CoverrClip>()
    private var tags: Set<String> = emptySet()
    private var queries: List<String> = emptyList()
    private var pageIndex = 1
    private var queryIndex = 0
    private val fetchLock = Mutex()

    @Synchronized
    private fun ensure(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences("coverr_shorts_cache", Context.MODE_PRIVATE)
        prefs = p
        tags = p.getString("tags", "").orEmpty().split(',').filter { it.isNotEmpty() }.toSet()
        watched.addAll(p.getString("watched", "").orEmpty().split(',').filter { it.isNotEmpty() })
        if (p.getInt("filter_version", 0) < FILTER_VERSION) {
            p.edit().remove("queue").remove("clips").putInt("filter_version", FILTER_VERSION).apply()
        } else {
            queue.addAll(p.getString("queue", "").orEmpty().split(',').filter { it.isNotEmpty() })
            loadClips(p.getString("clips", ""))
        }
        rebuildQueries()
    }

    private fun rebuildQueries() {
        val picked = tags.mapNotNull { TAGS_BY_KEY[it]?.query }
        queries = if (picked.isEmpty()) listOf("cinematic", "nature", "city") else picked.shuffled()
        queryIndex = 0
        pageIndex = 1
    }

    private fun loadClips(raw: String?) {
        if (raw.isNullOrEmpty()) return
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val clip = CoverrClip(
                    id = o.optString("id"),
                    title = o.optString("title"),
                    creator = o.optString("creator"),
                    posterUrl = o.optString("poster"),
                    videoUrl = o.optString("video")
                )
                if (clip.id.isNotEmpty() && clip.videoUrl.isNotEmpty()) clips[clip.id] = clip
            }
        }
    }

    private fun save(withClips: Boolean = true) {
        val editor = prefs?.edit() ?: return
        editor.putString("tags", tags.joinToString(","))
        editor.putString("queue", queue.joinToString(","))
        editor.putString("watched", watched.joinToString(","))
        if (withClips) {
            val arr = JSONArray()
            for (c in clips.values) {
                arr.put(
                    JSONObject()
                        .put("id", c.id)
                        .put("title", c.title)
                        .put("creator", c.creator)
                        .put("poster", c.posterUrl)
                        .put("video", c.videoUrl)
                )
            }
            editor.putString("clips", arr.toString())
        }
        editor.apply()
    }

    @Synchronized
    fun savedTags(context: Context): Set<String> {
        ensure(context)
        return tags
    }

    @Synchronized
    fun saveTags(context: Context, newTags: Set<String>) {
        ensure(context)
        if (newTags == tags) return
        tags = newTags
        queue.clear()
        clips.clear()
        watched.clear()
        rebuildQueries()
        save()
    }

    @Synchronized
    fun startClips(context: Context): List<CoverrClip> {
        ensure(context)
        val fresh = queue.mapNotNull { clips[it] }
        return if (fresh.isNotEmpty()) fresh else clips.values.toList().shuffled()
    }

    @Synchronized
    fun currentClips(context: Context, maxCount: Int): List<CoverrClip> {
        ensure(context)
        val fresh = queue.mapNotNull { clips[it] }
        val used = fresh.map { it.id }.toSet()
        return (fresh + clips.values.filter { it.id !in used }).take(maxCount)
    }

    @Synchronized
    fun markWatched(id: String) {
        queue.remove(id)
        watched.remove(id)
        watched.add(id)
        while (watched.size > 400) watched.remove(watched.first())
        save(withClips = false)
    }

    @Synchronized
    private fun freshCount(context: Context): Int {
        ensure(context)
        return queue.count { clips.containsKey(it) }
    }

    suspend fun fillUp(context: Context, minCount: Int, onBatch: () -> Unit) {
        var tries = 0
        while (tries < 3 && freshCount(context) < minCount) {
            val added = nextBatch(context) ?: break
            tries++
            if (added.isNotEmpty()) onBatch()
        }
    }

    suspend fun nextBatch(context: Context): List<String>? = fetchLock.withLock {
        withContext(Dispatchers.IO) {
            ensure(context)
            val q = queries[queryIndex % queries.size]
            queryIndex++
            val page = pageIndex++
            val fetched = fetchCoverrVideos(query = q, page = page) ?: return@withContext null
            val added = ArrayList<String>()
            synchronized(this@ShortsRepo) {
                for (item in fetched) {
                    clips[item.id] = item
                    if (item.id !in watched && queue.add(item.id)) {
                        added.add(item.id)
                    }
                }
                while (queue.size > 200) queue.remove(queue.first())
                while (clips.size > 400) clips.remove(clips.keys.first())
                save()
            }
            added
        }
    }
}

private fun fetchCoverrVideos(query: String, page: Int): List<CoverrClip>? {
    var conn: HttpURLConnection? = null
    return try {
        val encodedQ = URLEncoder.encode(query, "UTF-8")
        val url = URL("$COVERR_VIDEOS_URL?query=$encodedQ&urls=true&page=$page&page_size=20")
        conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 6000
            readTimeout = 6000
            setRequestProperty("x-api-key", COVERR_API_KEY)
        }
        if (conn.responseCode != 200) return null
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        val root = JSONObject(body)
        val hits = root.optJSONArray("hits") ?: return emptyList()

        val result = ArrayList<CoverrClip>()
        for (i in 0 until hits.length()) {
            val hit = hits.optJSONObject(i) ?: continue
            val id = hit.optString("id").ifEmpty { "coverr_$i" }
            val title = hit.optString("title").ifEmpty { "Coverr Clip" }
            val creator = hit.optString("author").ifEmpty { "Coverr" }
            val poster = hit.optString("poster")
            val urlsObj = hit.optJSONObject("urls")
            val mp4 = urlsObj?.optString("mp4_preview")
                ?.takeIf { it.isNotBlank() }
                ?: urlsObj?.optString("mp4").orEmpty()
            if (mp4.isNotBlank()) {
                result.add(CoverrClip(id = id, title = title, creator = creator, posterUrl = poster, videoUrl = mp4))
            }
        }
        result
    } catch (_: Exception) {
        null
    } finally {
        conn?.disconnect()
    }
}
