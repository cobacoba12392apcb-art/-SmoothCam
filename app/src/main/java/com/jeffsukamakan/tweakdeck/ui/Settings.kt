package com.jeffsukamakan.tweakdeck.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun SettingsTab() {
    val effects = listOf(
        "Liquid Glass", "Material You", "Terminal", "Hand-drawn",
        "Y2K Chrome", "Bauhaus", "Pixel Art", "Aurora Gradient",
        "Vaporwave", "Manga", "Glass Navigation", "Button Animation",
        "Card Hover", "Skeleton Shimmer", "Claymorphism", "Dynamic Island"
    )
    val state = remember { mutableStateMapOf<String, Boolean>() }
    Column(
        Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState())
    ) {
        Text("UI Effects (16)", style = MaterialTheme.typography.headlineSmall)
        effects.forEach { e ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(state[e] ?: true, { state[e] = it })
                Text(e, modifier = Modifier.padding(start = 8.dp))
            }
        }
    }
}
