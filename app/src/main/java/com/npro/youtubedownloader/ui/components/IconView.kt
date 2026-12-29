package com.npro.youtubedownloader.ui.components

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import com.npro.youtubedownloader.ui.Theme

/** Small canvas-drawn icons (no emoji, no icon font needed). */
class IconView(context: Context, private val type: String, var color: Int = Color.WHITE) :
    View(context) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val u = minOf(w, h) / 24f
        paint.color = color
        paint.strokeWidth = 2.1f * u
        fill.color = color
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
            canvas.drawLine(x1 * u, y1 * u, x2 * u, y2 * u, paint)
        fun circle(cx: Float, cy: Float, r: Float) =
            canvas.drawCircle(cx * u, cy * u, r * u, paint)
        fun path(points: List<Pair<Float, Float>>, close: Boolean = false, filled: Boolean = false) {
            val p = Path()
            points.forEachIndexed { i, (x, y) ->
                if (i == 0) p.moveTo(x * u, y * u) else p.lineTo(x * u, y * u)
            }
            if (close) p.close()
            canvas.drawPath(p, if (filled) fill else paint)
        }
        when (type) {
            "home" -> {
                path(listOf(3f to 11f, 12f to 3f, 21f to 11f))
                path(listOf(5.5f to 9.5f, 5.5f to 20f, 18.5f to 20f, 18.5f to 9.5f))
                path(listOf(9.5f to 20f, 9.5f to 14f, 14.5f to 14f, 14.5f to 20f))
            }
            "download" -> {
                line(12f, 3f, 12f, 15f)
                path(listOf(6f to 10f, 12f to 16f, 18f to 10f))
                line(4f, 20f, 20f, 20f)
            }
            "history" -> {
                circle(12f, 12f, 8.5f)
                line(12f, 7f, 12f, 12f)
                line(12f, 12f, 15.5f, 14f)
            }
            "info" -> {
                circle(12f, 12f, 8.5f)
                line(12f, 11f, 12f, 16.5f)
                canvas.drawCircle(12 * u, 7.8f * u, 1.3f * u, fill)
            }
            "gear" -> {
                circle(12f, 12f, 6.2f)
                canvas.drawCircle(12 * u, 12 * u, 2.4f * u, fill)
                for (a in 0 until 8) {
                    val rad = Math.toRadians(a * 45.0)
                    val x1 = 12 + 6.2 * Math.cos(rad)
                    val y1 = 12 + 6.2 * Math.sin(rad)
                    val x2 = 12 + 8.6 * Math.cos(rad)
                    val y2 = 12 + 8.6 * Math.sin(rad)
                    line(x1.toFloat(), y1.toFloat(), x2.toFloat(), y2.toFloat())
                }
            }
            "menu" -> {
                line(4f, 6f, 20f, 6f); line(4f, 12f, 20f, 12f); line(4f, 18f, 20f, 18f)
            }
            "search" -> {
                circle(10.5f, 10.5f, 6.5f)
                line(15.5f, 15.5f, 21f, 21f)
            }
            "link" -> {
                canvas.drawArc(RectF(3 * u, 8 * u, 13 * u, 18 * u), 90f, 180f, false, paint)
                canvas.drawArc(RectF(11 * u, 6 * u, 21 * u, 16 * u), 270f, 180f, false, paint)
                line(8f, 15f, 16f, 9f)
            }
            "play" -> path(listOf(8f to 5f, 19f to 12f, 8f to 19f), close = true, filled = true)
            "video" -> {
                canvas.drawRoundRect(RectF(3 * u, 6 * u, 16 * u, 18 * u), 2 * u, 2 * u, paint)
                path(listOf(16f to 10.5f, 21f to 7f, 21f to 17f, 16f to 13.5f), close = true)
            }
            "music" -> {
                line(9f, 18f, 9f, 5f)
                line(9f, 5f, 19f, 3f)
                line(19f, 3f, 19f, 16f)
                canvas.drawCircle(6.8f * u, 18f * u, 2.6f * u, fill)
                canvas.drawCircle(16.8f * u, 16f * u, 2.6f * u, fill)
            }
            "folder" -> {
                path(
                    listOf(
                        3f to 19f, 3f to 6f, 9f to 6f, 11.5f to 9f,
                        21f to 9f, 21f to 19f
                    ), close = true
                )
            }
            "trash" -> {
                line(4f, 6f, 20f, 6f)
                path(listOf(6f to 6f, 7f to 20f, 17f to 20f, 18f to 6f))
                line(9f, 6f, 10f, 3.5f); line(15f, 6f, 14f, 3.5f); line(10f, 3.5f, 14f, 3.5f)
                line(10f, 10f, 10f, 16f); line(14f, 10f, 14f, 16f)
            }
            "pause" -> {
                canvas.drawRoundRect(RectF(6 * u, 4 * u, 10 * u, 20 * u), 1 * u, 1 * u, fill)
                canvas.drawRoundRect(RectF(14 * u, 4 * u, 18 * u, 20 * u), 1 * u, 1 * u, fill)
            }
            "stop" -> canvas.drawRoundRect(RectF(6 * u, 6 * u, 18 * u, 18 * u), 2 * u, 2 * u, fill)
            "bolt" -> path(
                listOf(13f to 2f, 5f to 13.5f, 11f to 13.5f, 9.5f to 22f, 19f to 10f, 13f to 10f),
                close = true, filled = true
            )
            "check" -> path(listOf(4f to 12.5f, 9.5f to 18f, 20f to 6f))
            "diamond" -> path(
                listOf(12f to 3f, 20f to 9f, 12f to 21f, 4f to 9f), close = true, filled = true
            )
            "list" -> {
                line(9f, 6f, 20f, 6f); line(9f, 12f, 20f, 12f); line(9f, 18f, 20f, 18f)
                canvas.drawCircle(4.8f * u, 6f * u, 1.4f * u, fill)
                canvas.drawCircle(4.8f * u, 12f * u, 1.4f * u, fill)
                canvas.drawCircle(4.8f * u, 18f * u, 1.4f * u, fill)
            }
            "bell" -> {
                path(listOf(6f to 16f, 6f to 10f, 12f to 4f, 18f to 10f, 18f to 16f))
                line(4f, 16f, 20f, 16f)
                canvas.drawArc(RectF(9.5f * u, 16 * u, 14.5f * u, 21 * u), 0f, 180f, false, paint)
            }
            "compass" -> {
                circle(12f, 12f, 8.5f)
                path(listOf(15.5f to 8.5f, 13.5f to 13.5f, 8.5f to 15.5f, 10.5f to 10.5f), close = true)
            }
            "user" -> {
                circle(12f, 8f, 4f)
                canvas.drawArc(RectF(4 * u, 13 * u, 20 * u, 24 * u), 180f, 180f, false, paint)
            }
            "dots" -> {
                canvas.drawCircle(12 * u, 5 * u, 1.7f * u, fill)
                canvas.drawCircle(12 * u, 12 * u, 1.7f * u, fill)
                canvas.drawCircle(12 * u, 19 * u, 1.7f * u, fill)
            }
            "share" -> {
                circle(6f, 12f, 2.6f); circle(17f, 5.5f, 2.6f); circle(17f, 18.5f, 2.6f)
                line(8.3f, 10.8f, 14.7f, 6.7f); line(8.3f, 13.2f, 14.7f, 17.3f)
            }
            "x" -> {
                line(5f, 5f, 19f, 19f); line(19f, 5f, 5f, 19f)
            }
            "chevron" -> path(listOf(9f to 5f, 16f to 12f, 9f to 19f))
            "back" -> {
                line(20f, 12f, 5f, 12f)
                path(listOf(11f to 5f, 4f to 12f, 11f to 19f))
            }
            "clock" -> {
                circle(12f, 12f, 8.5f)
                line(12f, 7f, 12f, 12f); line(12f, 12f, 15.5f, 14f)
            }
            else -> circle(12f, 12f, 7f)
        }
    }
}

/** Circular download progress ring with % in the middle. */
class RingProgress(context: Context, var accent: Int) : View(context) {
    var percent: Int = 0
        set(v) {
            field = v.coerceIn(0, 100)
            invalidate()
        }

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.rgb(45, 45, 48)
        strokeCap = Paint.Cap.ROUND
    }
    private val fgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        bgPaint.color = Theme.BORDER
        textPaint.color = Theme.TEXT
        val size = minOf(width, height).toFloat()
        val stroke = size * 0.09f
        bgPaint.strokeWidth = stroke
        fgPaint.strokeWidth = stroke
        fgPaint.color = accent
        val rect = RectF(stroke, stroke, size - stroke, size - stroke)
        canvas.drawArc(rect, 0f, 360f, false, bgPaint)
        canvas.drawArc(rect, -90f, percent * 3.6f, false, fgPaint)
        textPaint.textSize = size * 0.26f
        canvas.drawText(
            "$percent%", size / 2,
            size / 2 + textPaint.textSize * 0.36f, textPaint
        )
    }
}
