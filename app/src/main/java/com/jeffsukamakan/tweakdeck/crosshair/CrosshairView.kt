package com.jeffsukamakan.tweakdeck.crosshair

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import android.view.View

class CrosshairView(ctx: Context) : View(ctx) {
    private var cfg = CrosshairConfig()
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(0, 255, 170)
        textSize = 34f
        typeface = android.graphics.Typeface.MONOSPACE
    }
    private var frames = 0
    private var last = SystemClock.uptimeMillis()
    private var fps = 0

    fun update(c: CrosshairConfig) { cfg = c; invalidate() }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!cfg.enabled) return
        frames++
        val now = SystemClock.uptimeMillis()
        if (now - last >= 500) { fps = (frames * 1000 / (now - last)).toInt(); frames = 0; last = now }
        val cx = width / 2f; val cy = height / 2f
        val half = cfg.size / 2f; val gap = cfg.gap.toFloat()
        p.color = cfg.color; p.strokeWidth = cfg.thickness.toFloat()
        when (cfg.shape) {
            "DOT" -> { p.style = Paint.Style.FILL; canvas.drawCircle(cx, cy, cfg.size / 3f, p); p.style = Paint.Style.STROKE }
            "CIRCLE" -> canvas.drawCircle(cx, cy, half, p)
            "T_SHAPE" -> {
                canvas.drawLine(cx - half, cy, cx - gap, cy, p)
                canvas.drawLine(cx + gap, cy, cx + half, cy, p)
                canvas.drawLine(cx, cy + gap, cx, cy + half, p)
            }
            "X_SHAPE" -> {
                canvas.drawLine(cx - half, cy - half, cx - gap, cy - gap, p)
                canvas.drawLine(cx + gap, cy + gap, cx + half, cy + half, p)
                canvas.drawLine(cx - half, cy + half, cx - gap, cy + gap, p)
                canvas.drawLine(cx + gap, cy - gap, cx + half, cy - half, p)
            }
            else -> {
                canvas.drawLine(cx - half, cy, cx - gap, cy, p)
                canvas.drawLine(cx + gap, cy, cx + half, cy, p)
                canvas.drawLine(cx, cy - half, cx, cy - gap, p)
                canvas.drawLine(cx, cy + gap, cx, cy + half, p)
            }
        }
        if (cfg.showFps) canvas.drawText("FPS: $fps", 24f, 48f, text)
        invalidate()
    }
}
