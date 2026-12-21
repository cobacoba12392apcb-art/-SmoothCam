package com.jeffsukamakan.tweakdeck.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeffsukamakan.tweakdeck.ShizukuExecutor
import com.jeffsukamakan.tweakdeck.aimdrag.AimDragConfig
import com.jeffsukamakan.tweakdeck.aimdrag.AimDragExecutor
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun GameSpaceTab() {
    val scope = rememberCoroutineScope()
    var cpuGhz by remember { mutableStateOf(0f) }
    var ramGb by remember { mutableStateOf(0f) }
    var profile by remember { mutableStateOf("Performance") }
    var pkg by remember { mutableStateOf("com.dts.freefireth") }
    var manualPkg by remember { mutableStateOf("") }
    var allPackages by remember { mutableStateOf(listOf<String>()) }
    var showList by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        // Load semua package pihak ketiga
        val raw = ShizukuExecutor.exec("pm list packages -3")
        allPackages = raw.lines()
            .mapNotNull { it.removePrefix("package:").trim().takeIf { p -> p.isNotEmpty() } }
            .sorted()

        // Loop CPU/RAM realtime
        while (true) {
            try {
                val cpuRaw = ShizukuExecutor.exec("cat /sys/devices/system/cpu/cpu0/cpufreq/scaling_cur_freq").trim()
                cpuGhz = (cpuRaw.toLongOrNull() ?: 0L) / 1000000f

                val memRaw = ShizukuExecutor.exec("cat /proc/meminfo | head -n 3").lines()
                val total = memRaw.firstOrNull { it.startsWith("MemTotal") }?.filter { it.isDigit() }?.toLongOrNull() ?: 1L
                val avail = memRaw.firstOrNull { it.startsWith("MemAvailable") }?.filter { it.isDigit() }?.toLongOrNull() ?: 0L
                ramGb = (total - avail) / 1024f / 1024f
            } catch (_: Exception) {}
            delay(1500)
        }
    }

    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(listOf(Color(0xFF08080C), Color(0xFF1A0B2E), Color(0xFF08080C)))
        )
    ) {
        Column(
            Modifier.fillMaxSize().padding(12.dp).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("TWEAKDECK GAME SPACE", color = Color(0xFFB388FF), fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                DialBox("CPU", String.format("%.2f", cpuGhz) + " GHz", cpuGhz / 3f, Color(0xFFFF1744))
                DialBox("RAM", String.format("%.2f", ramGb) + " GB", ramGb / 8f, Color(0xFF00E5FF))
            }

            Spacer(Modifier.height(12.dp))
            Text("Package Target: $pkg", color = Color(0xFF00E5FF), fontSize = 12.sp)

            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = manualPkg,
                onValueChange = { manualPkg = it },
                label = { Text("Input package manual (mis: com.tencent.ig)") },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(4.dp))
            Button(
                onClick = { if (manualPkg.isNotBlank()) pkg = manualPkg.trim() },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Set Package Manual") }

            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = { showList = !showList },
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (showList) "Sembunyikan Daftar Game" else "Pilih dari Daftar Game (${allPackages.size})") }

            if (showList) {
                allPackages.forEach { p ->
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable { pkg = p; showList = false }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(pkg == p, { pkg = p; showList = false })
                        Text(p, color = Color(0xFFDDDDDD), fontSize = 12.sp)
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            Text("Profile: $profile", color = Color.White)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Normal", "Performance", "Extreme").forEach { p ->
                    FilterChip(profile == p, { profile = p }, label = { Text(p, color = Color.White) })
                }
            }

            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ActionTile("Optimize") {
                    ShizukuExecutor.exec("am kill-all")
                    ShizukuExecutor.exec("pm trim-caches 128M")
                }
                ActionTile("Touch Boost") {
                    AimDragExecutor.apply(AimDragConfig(smoothing = 0.12f, touchSlop = 1, pointerSpeed = 6, flingBoost = 100000))
                }
            }

            Spacer(Modifier.height(16.dp))
            Button(
                onClick = {
                    when (profile) {
                        "Extreme" -> {
                            AimDragExecutor.apply(AimDragConfig(smoothing = 0.10f, touchSlop = 1, pointerSpeed = 7, flingBoost = 120000))
                            ShizukuExecutor.exec("cmd game set --mode performance --fps 120 $pkg")
                        }
                        "Performance" -> {
                            AimDragExecutor.apply(AimDragConfig(smoothing = 0.15f, touchSlop = 2, pointerSpeed = 5, flingBoost = 90000))
                            ShizukuExecutor.exec("cmd game set --mode performance --fps 120 $pkg")
                        }
                        else -> AimDragExecutor.reset()
                    }
                    ShizukuExecutor.exec("monkey -p $pkg -c android.intent.category.LAUNCHER 1")
                },
                modifier = Modifier.fillMaxWidth().height(52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF7C4DFF))
            ) { Text("ENTER GAME SPACE + LAUNCH", color = Color.White, fontWeight = FontWeight.Bold) }

            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = { AimDragExecutor.reset() },
                modifier = Modifier.fillMaxWidth()
            ) { Text("RESET BOOST", color = Color(0xFFFF5252)) }
        }
    }
}

@Composable
fun DialBox(label: String, value: String, progress: Float, color: Color) {
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(130.dp)) {
        Canvas(Modifier.fillMaxSize()) {
            drawArc(
                color = Color(0xFF222233),
                startAngle = 135f, sweepAngle = 270f, useCenter = false,
                style = Stroke(width = 14f, cap = StrokeCap.Round)
            )
            drawArc(
                color = color,
                startAngle = 135f, sweepAngle = 270f * progress.coerceIn(0f, 1f), useCenter = false,
                style = Stroke(width = 14f, cap = StrokeCap.Round)
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Text(label, color = color, fontSize = 12.sp)
        }
    }
}

@Composable
fun ActionTile(title: String, onClick: () -> Unit) {
    Box(
        Modifier.size(90.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF151525))
            .border(1.dp, Color(0xFF3A2A5C), RoundedCornerShape(12.dp))
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(title, color = Color(0xFFD0C0FF), fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}
