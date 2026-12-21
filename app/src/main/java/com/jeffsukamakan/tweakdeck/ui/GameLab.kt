package com.jeffsukamakan.tweakdeck.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp

@Composable
fun GameLabTab() {
    var touches by remember { mutableStateOf(0) }
    var total by remember { mutableStateOf(0f) }
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Text("Game Lab — Touch Test", style = MaterialTheme.typography.headlineSmall)
        Text("Sentuhan: $touches")
        Text("Total drag: ${"%.0f".format(total)} px")
        Box(
            Modifier.fillMaxWidth().height(280.dp)
                .background(Color(0xFF111122))
                .pointerInput(Unit) {
                    detectDragGestures { _, d ->
                        touches++
                        total += d.x + d.y
                    }
                },
            contentAlignment = Alignment.Center
        ) { Text("Geser jari di sini", color = Color(0xFFB388FF)) }
    }
}
