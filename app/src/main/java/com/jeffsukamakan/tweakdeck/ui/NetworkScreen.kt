package com.jeffsukamakan.tweakdeck.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.jeffsukamakan.tweakdeck.ShizukuExecutor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.InetAddress

@Composable
fun NetworkScreen() {
    val scope = rememberCoroutineScope()
    var ping by remember { mutableStateOf<Long?>(null) }
    var loading by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Text("Network Monitor", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = {
                loading = true
                scope.launch {
                    val result = withContext(Dispatchers.IO) {
                        try {
                            val s = System.currentTimeMillis()
                            if (InetAddress.getByName("8.8.8.8").isReachable(1500))
                                System.currentTimeMillis() - s else null
                        } catch (_: Exception) { null }
                    }
                    ping = result
                    loading = false
                }
            },
            enabled = !loading,
            modifier = Modifier.fillMaxWidth()
        ) { Text(if (loading) "Mengukur ping..." else "Tes Ping 8.8.8.8") }
        Spacer(Modifier.height(8.dp))
        Text("Hasil: ${ping?.let { "$it ms" } ?: "-"}")
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { ShizukuExecutor.exec("setprop net.dns1 8.8.8.8") }) { Text("DNS Google") }
            OutlinedButton(onClick = { ShizukuExecutor.exec("setprop net.dns1 1.1.1.1") }) { Text("DNS Cloudflare") }
        }
    }
}
