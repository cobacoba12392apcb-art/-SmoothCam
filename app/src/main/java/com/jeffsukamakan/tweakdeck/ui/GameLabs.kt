package com.jeffsukamakan.tweakdeck.ui

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.widget.Toast
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeffsukamakan.tweakdeck.ShizukuExecutor
import com.jeffsukamakan.tweakdeck.aimdrag.AimDragConfig
import com.jeffsukamakan.tweakdeck.aimdrag.AimDragExecutor
import com.jeffsukamakan.tweakdeck.key.KeyManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ---------- 16 efek UI (semua aktif secara default, bisa dimatikan di Setelan) ----------

private const val LIQ = "Liquid Glass"
private const val MY = "Material You"
private const val TERM = "Terminal"
private const val HAND = "Hand-drawn"
private const val Y2K = "Y2K Chrome"
private const val BAU = "Bauhaus"
private const val PIX = "Pixel Art"
private const val AUR = "Aurora Gradient"
private const val VAPOR = "Vaporwave"
private const val MANGA = "Manga"
private const val GLASS_NAV = "Glass Navigation"
private const val BTN = "Button Animation"
private const val HOVER = "Card Hover"
private const val SKEL = "Skeleton Shimmer"
private const val CLAY = "Claymorphism"
private const val DYN = "Dynamic Island"

private val FX_ALL = listOf(
    LIQ, MY, TERM, HAND, Y2K, BAU, PIX, AUR,
    VAPOR, MANGA, GLASS_NAV, BTN, HOVER, SKEL, CLAY, DYN
)

object TweakFx {
    val on = mutableStateMapOf<String, Boolean>().also { m -> FX_ALL.forEach { m[it] = true } }
}

@Composable
private fun fx(name: String): Boolean = TweakFx.on[name] == true

private val BgTop = Color(0xFF0A1330)
private val BgMid = Color(0xFF0C1A4A)
private val BgBot = Color(0xFF070B1C)
private val Danger = Color(0xFFE53935)
private val Muted = Color(0xFF8FA3C8)
private val SilverBrush = Brush.linearGradient(
    listOf(Color(0xFFFFFFFF), Color(0xFF9AA4B8), Color(0xFFFFFFFF), Color(0xFF6E7380))
)

private class Look(
    val accent: Color,
    val neon: Color,
    val radius: Dp,
    val font: FontFamily,
    val fill: Brush,
    val edge: Color,
    val edgeWidth: Dp
)

@Composable
private fun rememberLook(): Look {
    val ctx = LocalContext.current
    val dyn = if (fx(MY) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) dynamicDarkColorScheme(ctx) else null
    val accent = when {
        fx(TERM) -> Color(0xFF39FF14)
        dyn != null -> dyn.primary
        fx(VAPOR) -> Color(0xFFFF71CE)
        else -> Color(0xFF3D8BFF)
    }
    val neon = when {
        fx(TERM) -> Color(0xFF39FF14)
        dyn != null -> dyn.inversePrimary
        fx(VAPOR) -> Color(0xFF01CDFE)
        else -> Color(0xFF5CC8FF)
    }
    val radius = when {
        fx(PIX) || fx(BAU) -> 0.dp
        fx(CLAY) -> 28.dp
        else -> 22.dp
    }
    val font = when {
        fx(TERM) || fx(PIX) -> FontFamily.Monospace
        fx(HAND) -> FontFamily.Cursive
        else -> FontFamily.Default
    }
    val fill = when {
        fx(Y2K) -> Brush.verticalGradient(listOf(Color(0x59FFFFFF), Color(0x14FFFFFF), Color(0x59FFFFFF)))
        fx(CLAY) -> Brush.verticalGradient(listOf(Color(0xCC3A2F6B), Color(0xCC2A2450)))
        fx(LIQ) -> Brush.verticalGradient(listOf(Color(0x3DFFFFFF), Color(0x14FFFFFF)))
        else -> Brush.verticalGradient(listOf(Color(0xB3101C3A), Color(0xB3101C3A)))
    }
    val edge = when {
        fx(MANGA) -> Color.White
        fx(BAU) -> Color(0xFFFFD60A)
        fx(LIQ) -> Color(0x99FFFFFF)
        else -> Color(0x664DA6FF)
    }
    val edgeWidth = if (fx(PIX) || fx(MANGA)) 3.dp else 1.dp
    return Look(accent, neon, radius, font, fill, edge, edgeWidth)
}

private val LocalLook = staticCompositionLocalOf<Look> { error("TweakRoot belum dipasang") }

// Pembungkus utama: menyediakan gaya, latar, dan efek latar (aurora, vaporwave, manga, bauhaus, terminal).
@Composable
fun TweakRoot(content: @Composable () -> Unit) {
    val look = rememberLook()
    val aurora = fx(AUR)
    val vapor = fx(VAPOR)
    val manga = fx(MANGA)
    val bau = fx(BAU)
    val term = fx(TERM)
    val transition = rememberInfiniteTransition(label = "aurora")
    val shift by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1000f,
        animationSpec = infiniteRepeatable(animation = tween(8000), repeatMode = RepeatMode.Reverse),
        label = "shift"
    )
    val baseColors = if (vapor) listOf(Color(0xFF1B0B2E), Color(0xFF3B0F5C)) else listOf(BgTop, BgMid, BgBot)

    CompositionLocalProvider(LocalLook provides look) {
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(baseColors))) {
            if (aurora) {
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.linearGradient(
                            listOf(Color(0x5538E0C0), Color(0x553D5BFF), Color(0x00000000)),
                            start = Offset(shift - 500f, 0f),
                            end = Offset(shift + 500f, 1400f)
                        )
                    )
                )
            }
            Canvas(Modifier.fillMaxSize()) {
                if (term) {
                    var y = 0f
                    while (y < size.height) {
                        drawLine(Color(0x22000000), Offset(0f, y), Offset(size.width, y), 1f)
                        y += 4f
                    }
                }
                if (vapor) {
                    val top = size.height * 0.6f
                    var x = 0f
                    while (x < size.width) {
                        drawLine(Color(0x33FF71CE), Offset(x, top), Offset(x, size.height), 1f)
                        x += 60f
                    }
                    var gy = top
                    while (gy < size.height) {
                        drawLine(Color(0x33FF71CE), Offset(0f, gy), Offset(size.width, gy), 1f)
                        gy += 30f
                    }
                }
                if (manga) {
                    var py = 0f
                    while (py < size.height) {
                        var px = 0f
                        while (px < size.width) {
                            drawCircle(Color(0x14FFFFFF), 2f, Offset(px, py))
                            px += 14f
                        }
                        py += 14f
                    }
                }
                if (bau) {
                    drawCircle(Color(0xFFE53935), 60f, Offset(size.width * 0.85f, 120f))
                    drawRect(Color(0xFFFFD60A), Offset(size.width * 0.72f, 40f), Size(70f, 70f))
                    drawRect(Color(0xFF1E88E5), Offset(size.width * 0.9f, 200f), Size(40f, 40f))
                }
            }
            content()
        }
    }
}

enum class AppTab(val label: String) { DASH("Game-Labs"), LOBI("Lobi"), TERM("Terminal"), SETUP("Setelan") }

private data class GameItem(val name: String, val pkg: String)

private val defaultGames = listOf(
    GameItem("Free Fire", "com.dts.freefireth"),
    GameItem("Mobile Legends: Bang Bang", "com.mobile.legends"),
    GameItem("PUBG Mobile", "com.tencent.ig")
)

private data class DeviceStats(
    val ram: Int = 0,
    val battery: Int = 0,
    val tempC: Float = 0f,
    val time: String = "",
    val loaded: Boolean = false
)

@Composable
fun GameLabsApp() {
    var tab by remember { mutableStateOf(AppTab.DASH) }
    val shizukuOk = remember { ShizukuExecutor.isReady() }
    val look = LocalLook.current
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().padding(bottom = 88.dp)) {
            when (tab) {
                AppTab.DASH -> DashboardScreen()
                AppTab.LOBI -> LobbyScreen()
                AppTab.TERM -> TerminalScreen()
                AppTab.SETUP -> SetupScreen()
            }
        }
        if (fx(DYN)) {
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 10.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black)
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            ) {
                Text(
                    "TweakDeck · " + if (shizukuOk) "Shizuku ON" else "Shizuku OFF",
                    color = Color.White,
                    fontSize = 12.sp,
                    fontFamily = look.font
                )
            }
        }
        BottomNav(tab, { tab = it }, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
fun KeyScreen(done: () -> Unit) {
    val ctx = LocalContext.current
    var k by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        GlassCard(Modifier.padding(24.dp)) {
            Title("TWEAKDECK V3", 22)
            Text("Masukkan key untuk masuk", color = Muted, fontSize = 12.sp)
            OutlinedTextField(
                value = k,
                onValueChange = { k = it.uppercase(); err = null },
                label = { Text("Key") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            err?.let { Text(it, color = Danger, fontSize = 12.sp) }
            NeonButton("Masuk", onClick = {
                val e = KeyManager.validate(k)
                if (e == null) { KeyManager.save(ctx, k.uppercase()); done() } else err = e
            })
        }
    }
}

// ---------- Dashboard (Game-Labs) ----------

@Composable
fun DashboardScreen() {
    val shell = rememberShell()
    val stats = rememberDeviceStats()
    val shizukuOk = remember { ShizukuExecutor.isReady() }
    var filter by remember { mutableStateOf("Semua") }
    var magic by remember { mutableStateOf(true) }
    var hwBoost by remember { mutableStateOf(true) }
    var showTouch by remember { mutableStateOf(false) }
    var showCoord by remember { mutableStateOf(false) }
    var rotationLocked by remember { mutableStateOf(false) }
    var dnd by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(Modifier.fillMaxWidth().staggerIn(0), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Column {
                Title("Game-Labs", 26)
                Text("TweakDeck V3", color = Muted, fontSize = 12.sp)
            }
            StatusPill(if (shizukuOk) "Shizuku ON" else "Shizuku OFF", if (shizukuOk) LocalLook.current.neon else Danger)
        }

        Row(Modifier.staggerIn(1), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Semua", "Visual", "Konfigurasi").forEach { f ->
                Chip(f, filter == f) { filter = f }
            }
        }

        GlassCard(Modifier.staggerIn(2)) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Hentikan Semua Fitur", color = Color.White, fontWeight = FontWeight.Bold)
                    Text("Semua tweak yang aktif akan dimatikan.", color = Muted, fontSize = 12.sp)
                }
                NeonButton("Berhenti", onClick = {
                    AimDragExecutor.reset()
                    shell("settings put system show_touches 0")
                    shell("settings put system pointer_location 0")
                    showTouch = false
                    showCoord = false
                }, color = Danger)
            }
        }

        Row(Modifier.staggerIn(3), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Dial(stats.ram, "RAM", stats.loaded, Modifier.weight(1f))
            Dial(stats.battery, "Baterai", stats.loaded, Modifier.weight(1f))
            StatBox("${stats.tempC.toInt()}°C", "Suhu", stats.loaded, Modifier.weight(1f))
            StatBox(stats.time, "Jam", stats.loaded, Modifier.weight(1f))
        }

        if (filter != "Visual") {
            Column(Modifier.staggerIn(4), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionTitle("Setelan Sentuhan")
                GlassCard {
                    ToggleRow("Magic Mapper Listener", "Memantau sentuhan perangkat", magic) { magic = it }
                    ToggleRow("Peningkatan Sentuhan HW", "Respons sentuhan via Hardware Composer", hwBoost) { hwBoost = it }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    NeonButton("Tampilkan Ketukan", onClick = {
                        shell("settings put system show_touches ${if (showTouch) 0 else 1}")
                        showTouch = !showTouch
                    }, modifier = Modifier.weight(1f))
                    NeonButton("Tampilkan Koordinat", onClick = {
                        shell("settings put system pointer_location ${if (showCoord) 0 else 1}")
                        showCoord = !showCoord
                    }, modifier = Modifier.weight(1f))
                }
            }
        }

        if (filter != "Konfigurasi") {
            Column(Modifier.staggerIn(5), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionTitle("Setelan Tampilan")
                GlassCard {
                    ToggleRow("Kunci Rotasi", "Kunci orientasi layar", rotationLocked) {
                        rotationLocked = it
                        shell("settings put system accelerometer_rotation ${if (it) 0 else 1}")
                    }
                    ToggleRow("Jangan Ganggu", "Matikan notifikasi saat bermain", dnd) {
                        dnd = it
                        shell("settings put global zen_mode ${if (it) 2 else 0}")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        NeonButton("Force 120 FPS", onClick = {
                            shell("cmd game set --mode performance --fps 120 com.dts.freefireth")
                        }, modifier = Modifier.weight(1f))
                        NeonButton("Clear RAM", onClick = {
                            shell("am kill-all")
                            shell("pm trim-caches 128M")
                        }, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

// ---------- Lobi (Game Corner) ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LobbyScreen() {
    val shell = rememberShell()
    val games = remember { mutableStateListOf<GameItem>().apply { addAll(defaultGames) } }
    var selected by remember { mutableStateOf<GameItem?>(null) }
    var showAdd by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) { delay(700); loading = false }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Column {
                Title("Lobi", 26)
                Text("@jeffsukamakan", color = Muted, fontSize = 12.sp)
            }
            StatusPill("Verified", LocalLook.current.neon)
        }

        GlassCard {
            Title("GAME CORNER", 22)
            Text("V3.0 · Energi ∞", color = Muted, fontSize = 12.sp)
            NeonButton("Game Space", onClick = { selected = games.firstOrNull() })
        }

        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            SectionTitle("Perpustakaan Game")
            Chip("+ Tambah Game", false) { showAdd = true }
        }

        if (loading && fx(SKEL)) {
            repeat(3) { ShimmerBlock(Modifier.fillMaxWidth().height(64.dp)) }
        } else {
            games.forEach { g -> GameRow(g) { selected = g } }
        }
    }

    selected?.let { g -> GameSheet(g, shell, onDismiss = { selected = null }) }

    if (showAdd) {
        AddGameDialog(
            onAdd = { pkg ->
                val p = pkg.trim()
                if (p.isNotBlank()) games.add(GameItem(p, p))
                showAdd = false
            },
            onDismiss = { showAdd = false }
        )
    }
}

@Composable
private fun GameRow(g: GameItem, onClick: () -> Unit) {
    val look = LocalLook.current
    val shape = RoundedCornerShape(look.radius)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(look.fill)
            .border(look.edgeWidth, look.edge, shape)
            .clickable(onClick = onClick)
            .padding(14.dp)
            .then(if (fx(HOVER)) Modifier.pressScale(1.02f) else Modifier),
        Arrangement.SpaceBetween,
        Alignment.CenterVertically
    ) {
        Column {
            Text(g.name, color = Color.White, fontWeight = FontWeight.Bold, fontFamily = look.font)
            Text(g.pkg, color = Muted, fontSize = 12.sp)
        }
        Text(">", color = look.neon, fontWeight = FontWeight.Bold)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GameSheet(g: GameItem, shell: (String) -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var mode by remember { mutableStateOf(0) }
    var slide by remember { mutableStateOf(0f) }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Color(0xFF0C1A4A)) {
        Column(
            Modifier.fillMaxWidth().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(g.name, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text("Pilih Mode Peluncuran", color = Muted, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ModeCard("Game Space", mode == 0, Modifier.weight(1f)) { mode = 0 }
                ModeCard("Buka Langsung", mode == 1, Modifier.weight(1f)) { mode = 1 }
            }
            Text("Geser untuk Membuka", color = Muted, fontSize = 12.sp)
            Slider(
                value = slide,
                onValueChange = { slide = it },
                valueRange = 0f..1f,
                onValueChangeFinished = {
                    if (slide > 0.9f) {
                        launchGame(ctx, shell, g, mode == 0)
                        onDismiss()
                    } else {
                        slide = 0f
                    }
                }
            )
        }
    }
}

@Composable
private fun ModeCard(title: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val look = LocalLook.current
    val shape = RoundedCornerShape(look.radius)
    Column(
        modifier
            .clip(shape)
            .background(if (selected) look.accent.copy(alpha = 0.25f) else Color(0x33101C3A))
            .border(look.edgeWidth, if (selected) look.neon else look.edge, shape)
            .clickable(onClick = onClick)
            .padding(16.dp)
            .then(if (fx(BTN)) Modifier.pressScale(0.95f) else Modifier),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontFamily = look.font)
    }
}

private fun launchGame(ctx: Context, shell: (String) -> Unit, g: GameItem, gameSpace: Boolean) {
    if (gameSpace) {
        shell("settings put global angle_gl_driver_selection_pkgs ${g.pkg}")
        shell("settings put global angle_gl_driver_selection_values angle")
        shell("cmd game set --mode performance --fps 120 ${g.pkg}")
    }
    val intent = ctx.packageManager.getLaunchIntentForPackage(g.pkg)
    if (intent == null) {
        Toast.makeText(ctx, "${g.name} tidak bisa dibuka", Toast.LENGTH_SHORT).show()
    } else {
        ctx.startActivity(intent)
    }
}

@Composable
private fun AddGameDialog(onAdd: (String) -> Unit, onDismiss: () -> Unit) {
    var pkg by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Tambah Game") },
        text = {
            OutlinedTextField(
                value = pkg,
                onValueChange = { pkg = it },
                label = { Text("Package (mis: com.tencent.ig)") },
                singleLine = true
            )
        },
        confirmButton = { TextButton(onClick = { onAdd(pkg) }) { Text("Tambah") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } }
    )
}

// ---------- Terminal ----------

@Composable
fun TerminalScreen() {
    val scope = rememberCoroutineScope()
    val look = LocalLook.current
    var cmd by remember { mutableStateOf("") }
    var out by remember { mutableStateOf("") }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        SectionTitle("Terminal")
        GlassCard {
            OutlinedTextField(
                value = cmd,
                onValueChange = { cmd = it },
                label = { Text("Command") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            NeonButton("Jalankan", onClick = {
                scope.launch { out = withContext(Dispatchers.IO) { ShizukuExecutor.exec(cmd) } }
            })
        }
        GlassCard {
            Text(
                out.ifBlank { "Output muncul di sini" },
                color = look.neon,
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp
            )
        }
    }
}

// ---------- Setelan ----------

@Composable
fun SetupScreen() {
    var c by remember { mutableStateOf(AimDragConfig()) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        SectionTitle("Konfigurasi Sentuhan")
        GlassCard {
            Text("Smoothing ${"%.2f".format(c.smoothing)}", color = Color.White)
            Slider(c.smoothing, { c = c.copy(smoothing = it) }, valueRange = 0.05f..0.30f)
            Text("Touch Slop ${c.touchSlop}", color = Color.White)
            Slider(c.touchSlop.toFloat(), { c = c.copy(touchSlop = it.toInt()) }, valueRange = 1f..8f)
            Text("Pointer ${c.pointerSpeed}", color = Color.White)
            Slider(c.pointerSpeed.toFloat(), { c = c.copy(pointerSpeed = it.toInt()) }, valueRange = 0f..7f)
            NeonButton("Terapkan", onClick = { AimDragExecutor.apply(c) })
        }
        SectionTitle("Efek UI (16)")
        GlassCard {
            FX_ALL.forEach { e ->
                ToggleRow(e, "", TweakFx.on[e] == true) { TweakFx.on[e] = it }
            }
        }
    }
}

// ---------- Komponen bersama ----------

@Composable
private fun Title(text: String, size: Int) {
    val look = LocalLook.current
    Text(
        text,
        style = TextStyle(
            brush = if (fx(Y2K)) SilverBrush else null,
            color = Color.White,
            fontSize = size.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = look.font
        )
    )
}

@Composable
private fun BottomNav(selected: AppTab, onSelect: (AppTab) -> Unit, modifier: Modifier = Modifier) {
    val look = LocalLook.current
    val shape = RoundedCornerShape(look.radius)
    Row(
        modifier
            .fillMaxWidth()
            .padding(16.dp)
            .clip(shape)
            .background(if (fx(GLASS_NAV)) Color(0x660E1838) else Color(0xFF0E1838))
            .border(look.edgeWidth, look.edge, shape)
            .padding(8.dp),
        horizontalArrangement = Arrangement.SpaceAround
    ) {
        AppTab.values().forEach { t ->
            val sel = t == selected
            Box(
                Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (sel) look.accent.copy(alpha = 0.25f) else Color.Transparent)
                    .clickable { onSelect(t) }
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .then(if (fx(BTN)) Modifier.pressScale(0.92f) else Modifier)
            ) {
                Text(
                    t.label,
                    color = if (sel) look.neon else Muted,
                    fontSize = 13.sp,
                    fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                    fontFamily = look.font
                )
            }
        }
    }
}

@Composable
private fun GlassCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val look = LocalLook.current
    val shape = RoundedCornerShape(look.radius)
    Column(
        modifier
            .fillMaxWidth()
            .then(if (fx(CLAY)) Modifier.shadow(14.dp, shape) else Modifier)
            .then(if (fx(HAND)) Modifier.graphicsLayer { rotationZ = -0.6f } else Modifier)
            .clip(shape)
            .background(look.fill)
            .border(look.edgeWidth, look.edge, shape)
            .padding(14.dp)
            .then(if (fx(HOVER)) Modifier.pressScale(1.02f) else Modifier),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content
    )
}

@Composable
private fun NeonButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color? = null) {
    val look = LocalLook.current
    val shape = RoundedCornerShape(look.radius)
    Box(
        modifier
            .clip(shape)
            .background(color ?: look.accent)
            .border(look.edgeWidth, look.edge, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .then(if (fx(BTN)) Modifier.pressScale(0.95f) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = Color.White, fontWeight = FontWeight.SemiBold, fontFamily = look.font)
    }
}

@Composable
private fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    val look = LocalLook.current
    val shape = RoundedCornerShape(look.radius)
    Box(
        Modifier
            .clip(shape)
            .background(if (selected) look.accent else Color(0x33101C3A))
            .border(look.edgeWidth, look.edge, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .then(if (fx(BTN)) Modifier.pressScale(0.95f) else Modifier)
    ) { Text(text, color = Color.White, fontSize = 13.sp, fontFamily = look.font) }
}

@Composable
private fun StatusPill(text: String, color: Color) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .border(1.dp, color, RoundedCornerShape(50))
            .padding(horizontal = 12.dp, vertical = 4.dp)
    ) { Text(text, color = color, fontSize = 12.sp) }
}

@Composable
private fun SectionTitle(text: String) {
    Title(text, 15)
}

@Composable
private fun ToggleRow(title: String, desc: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontWeight = FontWeight.Bold)
            if (desc.isNotEmpty()) Text(desc, color = Muted, fontSize = 12.sp)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun StatBox(value: String, label: String, loaded: Boolean, modifier: Modifier = Modifier) {
    val look = LocalLook.current
    val shape = RoundedCornerShape(look.radius)
    if (!loaded && fx(SKEL)) {
        ShimmerBlock(modifier.height(64.dp))
    } else {
        Column(
            modifier
                .clip(shape)
                .background(look.fill)
                .border(look.edgeWidth, look.edge, shape)
                .padding(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(value, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, fontFamily = look.font)
            Text(label, color = Muted, fontSize = 11.sp)
        }
    }
}

@Composable
private fun Dial(percent: Int, label: String, loaded: Boolean, modifier: Modifier = Modifier) {
    val look = LocalLook.current
    if (!loaded && fx(SKEL)) {
        ShimmerBlock(modifier.size(72.dp))
        return
    }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(72.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val w = 8.dp.toPx()
                drawArc(Color(0x334DA6FF), -90f, 360f, false, style = Stroke(width = w))
                drawArc(look.neon, -90f, 360f * percent / 100f, false, style = Stroke(width = w, cap = StrokeCap.Round))
            }
            Text("$percent%", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
        Text(label, color = Muted, fontSize = 11.sp)
    }
}

@Composable
private fun ShimmerBlock(modifier: Modifier) {
    val t = rememberInfiniteTransition(label = "shimmer")
    val x by t.animateFloat(
        initialValue = -400f,
        targetValue = 800f,
        animationSpec = infiniteRepeatable(animation = tween(1100), repeatMode = RepeatMode.Restart),
        label = "shimmerX"
    )
    Box(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(
                Brush.linearGradient(
                    listOf(Color(0x14FFFFFF), Color(0x448FA3C8), Color(0x14FFFFFF)),
                    start = Offset(x, 0f),
                    end = Offset(x + 300f, 300f)
                )
            )
    )
}

// Animasi tekan: mengecil saat disentuh, kembali saat dilepas.
private fun Modifier.pressScale(pressedScale: Float): Modifier = composed {
    val scale = remember { androidx.compose.animation.core.Animatable(1f) }
    val scope = rememberCoroutineScope()
    this
        .graphicsLayer {
            scaleX = scale.value
            scaleY = scale.value
        }
        .pointerInput(Unit) {
            detectTapGestures(
                onPress = {
                    scope.launch { scale.animateTo(pressedScale) }
                    tryAwaitRelease()
                    scope.launch { scale.animateTo(1f) }
                }
            )
        }
}

// Kalau dihitung: 1 bagian dari "Kunci/Terapkan" dll. selalu aktif, dan efek di atas hanya mengubah tampilan.
@Composable
private fun rememberShell(): (String) -> Unit {
    val scope = rememberCoroutineScope()
    return { cmd -> scope.launch { withContext(Dispatchers.IO) { ShizukuExecutor.exec(cmd) } } }
}

@Composable
private fun rememberDeviceStats(): DeviceStats {
    val ctx = LocalContext.current
    var s by remember { mutableStateOf(DeviceStats()) }
    LaunchedEffect(Unit) {
        while (true) {
            val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val mi = ActivityManager.MemoryInfo()
            am.getMemoryInfo(mi)
            val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            val bat = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val temp = (bat?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10f
            s = DeviceStats(
                ram = ((mi.totalMem - mi.availMem) * 100 / mi.totalMem).toInt(),
                battery = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY),
                tempC = temp,
                time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date()),
                loaded = true
            )
            delay(1000)
        }
    }
    return s
}
