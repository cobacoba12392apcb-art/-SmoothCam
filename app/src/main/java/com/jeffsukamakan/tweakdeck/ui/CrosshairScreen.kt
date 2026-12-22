package com.jeffsukamakan.tweakdeck.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.jeffsukamakan.tweakdeck.crosshair.CrosshairOverlayService

@Composable
fun CrosshairScreen() {
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Text("Crosshair Overlay", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = {
                if (!Settings.canDrawOverlays(ctx)) {
                    ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}")))
                } else {
                    ctx.startService(Intent(ctx, CrosshairOverlayService::class.java))
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text("Nyalakan Crosshair Overlay") }
    }
}
