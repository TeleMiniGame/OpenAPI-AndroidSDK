package com.unite.sdk.view.components

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.view.View
import android.text.TextPaint
import android.text.TextUtils
import kotlin.math.ceil
import kotlin.math.max

/** Native counterpart of minigame.com's age badge. Extra bounds contain the CSS drop shadow. */
internal class PublicationAgeBadge(context: Context, private val label: String) : View(context) {
    private val density = resources.displayMetrics.density
    private fun dp(value: Float) = value * density
    private val ink = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 12f * resources.displayMetrics.scaledDensity
        typeface = if (Build.VERSION.SDK_INT >= 28) Typeface.create(Typeface.SANS_SERIF, 600, false)
            else Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val glyph = Rect().also { ink.getTextBounds(label, 0, label.length, it) }
    private val bodyHeight = max(dp(16f), glyph.height() + dp(4f))
    private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shape = Path()

    init {
        contentDescription = label
        // Software shadow also works before API 28. Its full blur is inside our measured bounds.
        setLayerType(LAYER_TYPE_SOFTWARE, null)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desiredWidth = ceil(max(dp(62f), ink.measureText(label) + dp(8f)) + dp(8f)).toInt()
        setMeasuredDimension(resolveSize(desiredWidth, widthMeasureSpec),
            resolveSize(ceil(bodyHeight + dp(8f)).toInt(), heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val left = dp(4f)
        val right = width - dp(4f)
        val radius = dp(8f)
        shape.reset()
        shape.addRoundRect(RectF(left, 0f, right, bodyHeight),
            floatArrayOf(0f, 0f, radius, radius, 0f, 0f, radius, radius), Path.Direction.CW)
        backgroundPaint.shader = LinearGradient(left, 0f, right, 0f,
            Color.rgb(255, 181, 54), Color.rgb(255, 137, 53), Shader.TileMode.CLAMP)
        backgroundPaint.setShadowLayer(dp(2f), 0f, dp(4f), 0x40000000)
        canvas.drawPath(shape, backgroundPaint)
        // CSS trims cap/alphabetic leading; center actual glyph bounds, not Android font padding.
        val baseline = (bodyHeight - glyph.height()) / 2f - glyph.top
        val shown = TextUtils.ellipsize(label, ink, max(0f, width - dp(16f)), TextUtils.TruncateAt.END).toString()
        canvas.drawText(shown, (width - ink.measureText(shown)) / 2f, baseline, ink)
    }
}
