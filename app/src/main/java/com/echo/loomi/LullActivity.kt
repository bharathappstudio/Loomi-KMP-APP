package com.echo.loomi.lull

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.media.*
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay
import java.time.*
import java.time.format.DateTimeFormatter
import kotlin.math.*
import kotlin.random.Random

val Accent = Color(0xFFFF6A3D)
data class Pal(val bg: Color, val ink: Color, val mut: Color, val dark: Color, val light: Color)
val Light = Pal(Color(0xFFDFE5E0), Color(0xFF1E2722), Color(0xFF6F7B72), Color(0xCC9EACA1), Color(0xF2FFFFFF))
val Dark = Pal(Color(0xFF22252D), Color(0xFFDDE1E8), Color(0xFF8E95A2), Color(0xD907080B), Color(0x14FFFFFF))
val LocalPal = staticCompositionLocalOf { Light }

class LullActivity : ComponentActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        setContent {
            var story by remember { mutableStateOf(true) }
            val dark = remember { getSharedPreferences("lull", MODE_PRIVATE).getBoolean("dark", false) }
            Box {
                LullApp()
                if (story) Story(dark) { story = false }
            }
        }
    }
}

/* Generates rain, brown noise and waves live, so no audio files are needed. */
class Ambience {
    val names = listOf("Rainfall", "Brown noise", "Ocean waves")
    @Volatile var track = 0
    @Volatile var volume = 0.64f
    @Volatile private var run = false
    var playing by mutableStateOf(false)
        private set

    fun toggle() = if (playing) stop() else start()
    fun stop() { run = false; playing = false }
    private fun start() {
        run = true; playing = true
        Thread {
            val rate = 22050
            val out = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(rate)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(8192).build()
            out.play()
            val buf = ShortArray(1024)
            var brown = 0f; var low = 0f; var drop = 0f; var n = 0L
            val me = Thread.currentThread()
            active = me
            while (run && active === me) {
                for (i in buf.indices) {
                    val w = Random.nextFloat() * 2 - 1
                    brown = (brown + 0.02f * w) / 1.02f
                    low += 0.25f * (w - low)
                    if (Random.nextInt(900) == 0) drop = 0.5f
                    drop *= 0.985f
                    val s = when (track) {
                        0 -> low * 0.45f + w * drop * 0.4f
                        1 -> brown * 3.2f
                        else -> brown * 3.5f * (0.55f + 0.45f * sin(n * 2 * PI / (rate * 9)).toFloat())
                    }
                    n++
                    buf[i] = (s.coerceIn(-1f, 1f) * 30000).toInt().toShort()
                }
                out.setVolume(volume)
                out.write(buf, 0, buf.size)
            }
            out.release()
        }.start()
    }
    @Volatile private var active: Thread? = null
}

/* Timer, streak and settings, saved so they survive closing the app. */
class Store(ctx: Context) {
    private val p = ctx.getSharedPreferences("lull", Context.MODE_PRIVATE)
    var end by mutableStateOf(p.getLong("end", 0L))
    var left by mutableStateOf(p.getInt("left", 1500))
    var total by mutableStateOf(p.getInt("total", 1500))
    var dark by mutableStateOf(p.getBoolean("dark", false))
    private var lastDay by mutableStateOf(p.getLong("lastDay", 0L))
    private var streakRaw by mutableStateOf(p.getInt("streak", 0))
    private var countRaw by mutableStateOf(p.getInt("count", 0))
    var volume = p.getFloat("vol", 0.64f)

    val streak get() = if (LocalDate.now().toEpochDay() - lastDay <= 1) streakRaw else 0
    val today get() = if (LocalDate.now().toEpochDay() == lastDay) countRaw else 0
    val running get() = end > 0
    fun remaining(now: Long) = if (running) ((end - now + 999) / 1000).toInt().coerceAtLeast(0) else left

    fun toggle() {
        val now = System.currentTimeMillis()
        if (running) { left = remaining(now); end = 0 } else end = now + left * 1000L
        save()
    }
    fun reset() { end = 0; total = 1500; left = 1500; save() }
    fun addFive() {
        total += 300
        if (running) end += 300_000 else left += 300
        save()
    }
    fun tick(now: Long) {
        if (!running || now < end) return
        val day = Instant.ofEpochMilli(end).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()
        countRaw = if (lastDay == day) countRaw + 1 else 1
        streakRaw = when (lastDay) { day -> streakRaw; day - 1 -> streakRaw + 1; else -> 1 }
        lastDay = day
        reset()
    }
    fun save() = p.edit().putLong("end", end).putInt("left", left).putInt("total", total)
        .putBoolean("dark", dark).putLong("lastDay", lastDay).putInt("streak", streakRaw)
        .putInt("count", countRaw).putFloat("vol", volume).apply()
}

/* Soft neumorphic surface: a dark and a light shadow. */
@Composable
fun Modifier.neu(r: Dp, depth: Dp = 7.dp, fill: Color = LocalPal.current.bg): Modifier {
    val pal = LocalPal.current
    return drawBehind {
        val d = depth.toPx()
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        paint.color = fill.toArgb()
        drawIntoCanvas {
            for ((off, c) in listOf(d to pal.dark, -d to pal.light)) {
                paint.setShadowLayer(d * 2, off, off, c.toArgb())
                it.nativeCanvas.drawRoundRect(0f, 0f, size.width, size.height, r.toPx(), r.toPx(), paint)
            }
        }
    }
}

@Composable
fun T(s: String, size: Int = 14, color: Color = LocalPal.current.ink, bold: Boolean = false) =
    Text(s, fontSize = size.sp, color = color, fontWeight = if (bold) FontWeight.Medium else FontWeight.Normal)

@Composable
fun Btn(label: String, size: Dp = 56.dp, color: Color = LocalPal.current.ink, onClick: () -> Unit) =
    Box(Modifier.size(size).neu(size / 2, 5.dp).clip(RoundedCornerShape(50)).clickable(onClick = onClick),
        Alignment.Center) { T(label, 20, color) }

@Composable
fun LullApp() {
    val ctx = LocalContext.current
    val store = remember { Store(ctx) }
    val audio = remember { Ambience().apply { volume = store.volume } }
    DisposableEffect(Unit) { onDispose { audio.stop() } }
    val nm = remember { ctx.getSystemService(NotificationManager::class.java) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    var dnd by remember { mutableStateOf(false) }
    var song by remember { mutableStateOf(0) }
    var vol by remember { mutableStateOf(store.volume) }
    var breathStart by remember { mutableStateOf(0L) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            store.tick(now)
            dnd = nm.currentInterruptionFilter > NotificationManager.INTERRUPTION_FILTER_ALL
            delay(100)
        }
    }
    fun toggleDnd() {
        if (!nm.isNotificationPolicyAccessGranted)
            ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
        else nm.setInterruptionFilter(
            if (dnd) NotificationManager.INTERRUPTION_FILTER_ALL
            else NotificationManager.INTERRUPTION_FILTER_PRIORITY)
    }
    fun skip(by: Int) { song = (song + by + 3) % 3; audio.track = song }
    val pal = if (store.dark) Dark else Light
    val time = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault())
    val left = store.remaining(now)

    CompositionLocalProvider(LocalPal provides pal) {
        Column(
            Modifier.fillMaxSize().background(pal.bg).verticalScroll(rememberScrollState())
                .systemBarsPadding().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(Modifier.fillMaxWidth().neu(36.dp).padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    T(time.format(DateTimeFormatter.ofPattern("dd/MM")), 34, bold = true)
                    T(time.format(DateTimeFormatter.ofPattern("h:mm a")), 30)
                    T("Current block: S.%02d".format(store.today + 1), color = pal.mut)
                }
                Btn("↺") { store.reset() }
                Spacer(Modifier.width(14.dp))
                Btn(if (store.dark) "☀" else "☾") { store.dark = !store.dark; store.save() }
            }

            Box(Modifier.size(240.dp).neu(120.dp).clickable { store.toggle() }, Alignment.Center) {
                Canvas(Modifier.fillMaxSize().padding(24.dp)) {
                    val sweep = 360f * (1 - left.toFloat() / store.total)
                    drawCircle(pal.mut.copy(alpha = 0.2f), style = Stroke(5.dp.toPx()))
                    drawArc(Accent, -90f, sweep, false, style = Stroke(5.dp.toPx(), cap = StrokeCap.Round))
                    val a = Math.toRadians(sweep - 90.0)
                    val r = size.width / 2
                    drawCircle(Accent, 6.dp.toPx(),
                        center + Offset(cos(a).toFloat() * r, sin(a).toFloat() * r))
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    T("%02d:%02d".format(left / 60, left % 60), 40, bold = true)
                    T("of ${store.total / 60} min", color = pal.mut)
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                Canvas(Modifier.size(96.dp).clip(RoundedCornerShape(24.dp)).background(Color(0xFF24322B))) {
                    val ph = if (audio.playing) now / 1500f else 0f
                    for (i in 0..4) drawCircle(Accent.copy(alpha = 0.7f), size.width * (0.12f + i * 0.02f),
                        center + Offset(cos(ph + i * 1.7f), sin(ph * 0.8f + i * 2.1f)) * (size.width * 0.28f))
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    T(audio.names[song], bold = true)
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Btn("⏮", 48.dp) { skip(-1) }
                        Btn(if (audio.playing) "⏸" else "▶", 60.dp) { audio.toggle() }
                        Btn("⏭", 48.dp) { skip(1) }
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                Box(
                    Modifier.weight(1f).height(64.dp).neu(32.dp, fill = if (store.running) Accent else pal.bg)
                        .clip(RoundedCornerShape(32.dp)).clickable { store.toggle() },
                    Alignment.Center
                ) {
                    T(if (store.running) "Pause focus" else "Start focus", 20,
                        if (store.running) Color.White else pal.ink, true)
                }
                Btn("+", 64.dp) { store.addFive() }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Column(Modifier.neu(48.dp).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    T("${(vol * 100).roundToInt()}%", 22, bold = true)
                    T("Ambience", 12, pal.mut)
                    Spacer(Modifier.height(12.dp))
                    fun set(y: Float, h: Int) {
                        vol = (1 - y / h).coerceIn(0f, 1f)
                        audio.volume = vol; store.volume = vol; store.save()
                    }
                    Canvas(Modifier.size(64.dp, 220.dp).clip(RoundedCornerShape(32.dp))
                        .background(pal.mut.copy(alpha = 0.2f))
                        .pointerInput(Unit) { detectTapGestures { set(it.y, size.height) } }
                        .pointerInput(Unit) { detectDragGestures { c, _ -> set(c.position.y, size.height) } }) {
                        drawRect(Accent, Offset(0f, size.height * (1 - vol)), Size(size.width, size.height * vol))
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Column(Modifier.width(150.dp).neu(36.dp, fill = if (dnd) Accent else pal.bg)
                        .clip(RoundedCornerShape(36.dp)).clickable { toggleDnd() }.padding(20.dp)) {
                        T("Do not disturb", bold = true, color = if (dnd) Color.White else pal.ink)
                        T(if (dnd) "On" else "Off", 12, if (dnd) Color.White else pal.mut)
                    }
                    Column(Modifier.width(150.dp).neu(36.dp).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(100.dp), Alignment.Center) {
                            Canvas(Modifier.fillMaxSize().padding(6.dp)) {
                                drawArc(Accent, -90f, 360f * (store.streak / 14f).coerceAtMost(1f), false,
                                    style = Stroke(8.dp.toPx(), cap = StrokeCap.Round))
                            }
                            T("${store.streak}", 28, bold = true)
                        }
                        T("Day streak", 13, pal.mut)
                    }
                }
            }

            // 4-7-8 breathing: 19 s per cycle, 6 cycles
            val t = if (breathStart > 0) (now - breathStart) / 1000f else 0f
            if (t >= 114) breathStart = 0
            val c = t % 19
            val (word, target) = when {
                breathStart == 0L -> "Tap to start" to 0.6f
                c < 4 -> "Inhale" to 0.6f + 0.1f * c
                c < 11 -> "Hold" to 1f
                else -> "Exhale" to 1f - 0.05f * (c - 11)
            }
            Column(Modifier.fillMaxWidth().neu(48.dp)
                .clickable { breathStart = if (breathStart == 0L) now else 0L }.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                T("Breathe 4 · 7 · 8", bold = true)
                Box(Modifier.size(150.dp), Alignment.Center) {
                    Box(Modifier.size(120.dp).scale(target).background(
                        Brush.radialGradient(listOf(Accent, Color.Transparent)), RoundedCornerShape(50)))
                }
                T(word, 20, bold = true)
                if (breathStart > 0) T("Cycle ${(t / 19).toInt() + 1} of 6", 12, pal.mut)
            }
        }
    }
}

/* Opening story: cards melt into drops, stretch back, then a demo cursor taps. Tap to skip. */
@Composable
fun Story(dark: Boolean, onDone: () -> Unit) {
    val pal = if (dark) Dark else Light
    var t by remember { mutableStateOf(0f) }
    val clock = remember { LocalTime.now().format(DateTimeFormatter.ofPattern("h:mm a")) }
    LaunchedEffect(Unit) {
        if (android.animation.ValueAnimator.areAnimatorsEnabled()) {
            val start = withFrameMillis { it }
            while (t < 9.2f) t = withFrameMillis { (it - start) / 1000f }
        }
        onDone()
    }
    Canvas(Modifier.fillMaxSize().background(pal.bg).pointerInput(Unit) { detectTapGestures { onDone() } }) {
        fun p(a: Float, b: Float) = ((t - a) / (b - a)).coerceIn(0f, 1f)
        fun mix(a: Float, b: Float, k: Float) = a + (b - a) * k
        val k = min(size.width / 400f, size.height / 800f)
        val back = p(2.1f, 3.3f)
        val melt = if (t < 2.1f) p(0.5f, 1.5f).let { it * it * (3 - 2 * it) }
            else exp(-6 * back) * cos(9 * back)
        val words = if (t < 2f) 1 - p(0.3f, 0.6f) else p(3.3f, 4.3f)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        paint.textAlign = android.graphics.Paint.Align.CENTER

        withTransform({
            translate((size.width - 400 * k) / 2, (size.height - 800 * k) / 2)
            scale(k, k, Offset.Zero)
        }) {
            // center x, center y, width, height, corner, drop x, drop y
            fun card(c: FloatArray, fill: Color) = drawIntoCanvas {
                val w = mix(c[2], 76f, melt)
                val h = mix(c[3], 76f, melt)
                val x = mix(c[0], c[5], melt) - w / 2
                val y = mix(c[1], c[6], melt) - h / 2
                val r = mix(c[4], 38f, melt).coerceAtLeast(0f)
                paint.color = fill.toArgb()
                for ((o, shade) in listOf(7f to pal.dark, -7f to pal.light)) {
                    paint.setShadowLayer(14f, o, o, shade.toArgb())
                    it.nativeCanvas.drawRoundRect(x, y, x + w, y + h, r, r, paint)
                }
                paint.clearShadowLayer()
            }
            fun write(s: String, x: Float, y: Float, sz: Float, c: Color = pal.ink) = drawIntoCanvas {
                paint.color = c.copy(alpha = words).toArgb()
                paint.textSize = sz
                it.nativeCanvas.drawText(s, x, y, paint)
            }
            val dnd = t > 6f
            val fill = p(7.1f, 8.1f)
            card(floatArrayOf(200f, 130f, 352f, 140f, 40f, 170f, 370f), pal.bg)
            card(floatArrayOf(200f, 340f, 220f, 220f, 110f, 200f, 400f), pal.bg)
            card(floatArrayOf(200f, 525f, 352f, 90f, 36f, 235f, 430f), pal.bg)
            card(floatArrayOf(200f, 630f, 352f, 60f, 30f, 160f, 440f), if (dnd) Accent else pal.bg)
            card(floatArrayOf(200f, 725f, 352f, 70f, 35f, 240f, 370f), pal.bg)
            if (fill > 0) clipRect(right = 24 + 352 * fill) {
                drawRoundRect(Accent, Offset(24f, 690f), Size(352f, 70f), CornerRadius(35f))
            }
            val used = (p(8.1f, 9.2f) * 432).toInt()
            drawArc(Accent.copy(alpha = words), -90f, 360f * used / 1500, false,
                Offset(108f, 248f), Size(184f, 184f), style = Stroke(6f, cap = StrokeCap.Round))

            write(clock, 200f, 140f, 36f)
            write("%02d:%02d".format((1500 - used) / 60, (1500 - used) % 60), 200f, 355f, 44f)
            write(if (t > 5f) "⏸" else "▶", 200f, 537f, 34f)
            write(if (dnd) "Do not disturb: on" else "Do not disturb: off", 200f, 636f, 18f,
                if (dnd) Color.White else pal.ink)
            write(if (fill > 0.5f) "Focusing" else "Start focus", 200f, 732f, 20f,
                if (fill > 0.5f) Color.White else pal.ink)

            if (t in 4.3f..8.4f) {
                // time, x, y
                val path = listOf(
                    Triple(4.3f, 340f, 780f), Triple(5f, 205f, 530f), Triple(5.4f, 205f, 530f),
                    Triple(6f, 300f, 630f), Triple(6.4f, 300f, 630f), Triple(7f, 220f, 725f),
                    Triple(7.4f, 220f, 725f), Triple(8.4f, 370f, 790f))
                val i = path.indexOfLast { it.first <= t }.coerceIn(0, path.size - 2)
                val a = path[i]
                val b = path[i + 1]
                val m = p(a.first, b.first)
                val x = mix(a.second, b.second, m)
                val y = mix(a.third, b.third, m)
                val press = listOf(5f, 6f, 7f).any { t in it..(it + 0.2f) }
                val z = if (press) 0.8f else 1f
                val arrow = Path().apply {
                    moveTo(x, y); lineTo(x, y + 30 * z); lineTo(x + 8 * z, y + 22 * z)
                    lineTo(x + 21 * z, y + 21 * z); close()
                }
                drawPath(arrow, pal.ink)
                drawPath(arrow, pal.bg, style = Stroke(2f))
            }
        }
    }
}
