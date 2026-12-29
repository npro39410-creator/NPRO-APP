package com.npro.youtubedownloader.ui

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable

object Theme {
    var BG: Int = Color.rgb(15, 15, 15)
    var CARD: Int = Color.rgb(24, 24, 24)
    var CARD2: Int = Color.rgb(34, 34, 34)
    var BORDER: Int = Color.rgb(48, 48, 48)
    var TEXT: Int = Color.WHITE
    var MUTED: Int = Color.rgb(170, 170, 170)
    val GREEN: Int = Color.rgb(0, 230, 118)
    val GOLD: Int = Color.rgb(245, 197, 66)

    fun applyMode(mode: String) {
        if (mode == "light") {
            BG = Color.rgb(250, 250, 250)
            CARD = Color.WHITE
            CARD2 = Color.rgb(240, 240, 240)
            BORDER = Color.rgb(220, 220, 220)
            TEXT = Color.rgb(15, 15, 15)
            MUTED = Color.rgb(96, 96, 96)
        } else {
            BG = Color.rgb(15, 15, 15)
            CARD = Color.rgb(24, 24, 24)
            CARD2 = Color.rgb(34, 34, 34)
            BORDER = Color.rgb(48, 48, 48)
            TEXT = Color.WHITE
            MUTED = Color.rgb(170, 170, 170)
        }
    }

    fun accent(theme: String): Int = when (theme) {
        "gold" -> Color.rgb(245, 170, 0)
        "purple" -> Color.rgb(168, 85, 247)
        else -> Color.rgb(255, 0, 51)
    }

    fun accentDark(theme: String): Int = when (theme) {
        "gold" -> Color.rgb(160, 100, 0)
        "purple" -> Color.rgb(109, 40, 217)
        else -> Color.rgb(204, 0, 41)
    }

    fun dp(context: Context, v: Int): Int =
        (v * context.resources.displayMetrics.density).toInt()

    fun rounded(context: Context, fill: Int, radiusDp: Int, strokeColor: Int? = null, strokeDp: Int = 1): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(context, radiusDp).toFloat()
            setColor(fill)
            if (strokeColor != null) setStroke(dp(context, strokeDp), strokeColor)
        }
    }

    fun gradientButton(context: Context, theme: String, radiusDp: Int = 16): GradientDrawable {
        return GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(accent(theme), accentDark(theme))
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(context, radiusDp).toFloat()
            setStroke(dp(context, 1), accent(theme))
        }
    }
}
