package com.jeffsukamakan.tweakdeck

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import com.jeffsukamakan.tweakdeck.key.KeyManager
import com.jeffsukamakan.tweakdeck.ui.GameLabsApp
import com.jeffsukamakan.tweakdeck.ui.IntroSplash
import com.jeffsukamakan.tweakdeck.ui.KeyScreen
import com.jeffsukamakan.tweakdeck.ui.TweakRoot

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFF3D8BFF),
                    secondary = Color(0xFF5CC8FF),
                    background = Color(0xFF070B1C),
                    surface = Color(0xFF0C1A4A)
                )
            ) {
                TweakRoot {
                    var intro by remember { mutableStateOf(true) }
                    var ok by remember { mutableStateOf(KeyManager.isVerified(this)) }
                    if (intro) {
                        IntroSplash { intro = false }
                    } else if (ok) {
                        GameLabsApp()
                    } else {
                        KeyScreen { ok = true }
                    }
                }
            }
        }
    }
}
