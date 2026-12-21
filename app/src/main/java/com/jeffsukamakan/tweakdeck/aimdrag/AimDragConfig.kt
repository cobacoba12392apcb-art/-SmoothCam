package com.jeffsukamakan.tweakdeck.aimdrag

data class AimDragConfig(
    val smoothing: Float = 0.15f,
    val touchSlop: Int = 2,
    val pointerSpeed: Int = 5,
    val flingBoost: Int = 80000
)
