package com.jeffsukamakan.tweakdeck.crosshair

data class CrosshairConfig(
    val enabled: Boolean = false,
    val shape: String = "CROSS",
    val color: Int = 0xFFFF1744.toInt(),
    val size: Int = 24,
    val thickness: Int = 3,
    val gap: Int = 5,
    val showFps: Boolean = true
)
