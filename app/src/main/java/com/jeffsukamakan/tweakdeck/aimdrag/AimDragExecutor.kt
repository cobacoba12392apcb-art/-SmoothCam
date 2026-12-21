package com.jeffsukamakan.tweakdeck.aimdrag

import com.jeffsukamakan.tweakdeck.ShizukuExecutor

object AimDragExecutor {
    private fun r(c: String) { ShizukuExecutor.exec(c) }

    fun apply(c: AimDragConfig) {
        r("setprop debug.input.smoothing ${c.smoothing}")
        r("settings put global touch_slop ${c.touchSlop}")
        r("settings put system pointer_speed ${c.pointerSpeed}")
        r("settings put global view.maximum_fling_velocity ${c.flingBoost}")
        r("settings put global tap_duration_threshold 0")
        r("device_config put input_native_boot velocitytracker_strategy lsq2")
        r("settings put system haptic_feedback_enabled 0")
    }

    fun reset() {
        r("setprop debug.input.smoothing 0")
        r("settings put global touch_slop 8")
        r("settings put system pointer_speed 0")
        r("settings put global view.maximum_fling_velocity 80000")
        r("device_config delete input_native_boot velocitytracker_strategy")
        r("settings put system haptic_feedback_enabled 1")
    }
}
