package com.jeffsukamakan.tweakdeck

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.jeffsukamakan.tweakdeck.aimdrag.AimDragConfig
import com.jeffsukamakan.tweakdeck.aimdrag.AimDragExecutor
import com.jeffsukamakan.tweakdeck.key.KeyManager
import com.jeffsukamakan.tweakdeck.ui.GameLabTab
import com.jeffsukamakan.tweakdeck.ui.GameSpaceTab
import com.jeffsukamakan.tweakdeck.ui.SettingsTab

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                var ok by remember { mutableStateOf(KeyManager.isVerified(this)) }
                if (ok) MainScreen() else KeyScreen { ok = true }
            }
        }
    }
}

@Composable
fun KeyScreen(done: () -> Unit) {
    val ctx = LocalContext.current
    var k by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) {
        Text("TWEAKDECK V3", style = MaterialTheme.typography.headlineMedium)
        OutlinedTextField(k, { k = it.uppercase() }, label = { Text("Key") })
        Button({ if (KeyManager.validate(k) == null) { KeyManager.save(ctx, k.uppercase()); done() } }) { Text("Masuk") }
    }
}

@Composable
fun MainScreen() {
    var tab by remember { mutableStateOf(0) }
    Scaffold(bottomBar = {
        ScrollableTabRow(0, edgePadding = 0.dp) {
            listOf("Dash","Aim","Gfx","Space","Lab","Set","Term").forEachIndexed { i, l ->
                Tab(tab == i, { tab = i }, text = { Text(l) })
            }
        }
    }) { p ->
        Box(Modifier.padding(p)) {
            when (tab) {
                0 -> DashTab()
                1 -> AimTab()
                2 -> GfxTab()
                3 -> GameSpaceTab()
                4 -> GameLabTab()
                5 -> SettingsTab()
                6 -> TermTab()
            }
        }
    }
}

@Composable
fun DashTab() {
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Text("TWEAKDECK V3", style = MaterialTheme.typography.headlineMedium)
        Text("@jeffsukamakan")
        Text("Shizuku: " + if (ShizukuExecutor.isReady()) "ACTIVE" else "INACTIVE")
        Spacer(Modifier.height(12.dp))
        Button({ AimDragExecutor.apply(AimDragConfig()) }) { Text("Apply Aim") }
        OutlinedButton({ AimDragExecutor.reset() }) { Text("Reset") }
        OutlinedButton({ ShizukuExecutor.exec("am kill-all"); ShizukuExecutor.exec("pm trim-caches 128M") }) { Text("Clear RAM") }
    }
}

@Composable
fun AimTab() {
    var c by remember { mutableStateOf(AimDragConfig()) }
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Text("Smoothing ${"%.2f".format(c.smoothing)}")
        Slider(c.smoothing, { c = c.copy(smoothing = it) }, valueRange = 0.05f..0.30f)
        Text("Touch Slop ${c.touchSlop}")
        Slider(c.touchSlop.toFloat(), { c = c.copy(touchSlop = it.toInt()) }, valueRange = 1f..8f)
        Text("Pointer ${c.pointerSpeed}")
        Slider(c.pointerSpeed.toFloat(), { c = c.copy(pointerSpeed = it.toInt()) }, valueRange = 0f..7f)
        Button({ AimDragExecutor.apply(c) }) { Text("Apply") }
    }
}

@Composable
fun GfxTab() {
    var o by remember { mutableStateOf(1) }
    var pkg by remember { mutableStateOf("com.dts.freefireth") }
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Text("ANGLE Offset: $o")
        Slider(o.toFloat(), { o = it.toInt() }, valueRange = 1f..4f, steps = 2)
        Button({
            ShizukuExecutor.exec("settings put global angle_gl_driver_selection_pkgs $pkg")
            ShizukuExecutor.exec("settings put global angle_gl_driver_selection_values angle")
            ShizukuExecutor.exec("setprop debug.angle.feature_overrides_enabled forceNearestFiltering:disableAnisotropicFiltering:forceTextureLodOffset$o")
        }) { Text("Apply ANGLE") }
        Button({ ShizukuExecutor.exec("cmd game set --mode performance --fps 120 $pkg") }) { Text("Force 120 FPS") }
    }
}

@Composable
fun TermTab() {
    var cmd by remember { mutableStateOf("") }
    var out by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        OutlinedTextField(cmd, { cmd = it }, label = { Text("Command") })
        Button({ out = ShizukuExecutor.exec(cmd) }) { Text("Run") }
        Text(out, modifier = Modifier.padding(top = 8.dp))
    }
}
