package com.unite.sdk.demo

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.widget.TextView
import com.unite.sdk.utils.designPx
import com.unite.sdk.view.GameFlowGridMetrics
import kotlin.math.roundToInt

/** Reserves the same artwork geometry as its SDK component, including width-dependent rows. */
internal class HomeSkeleton(context: Context, private val kind: Kind) : View(context) {
    enum class Kind { NEW, BIG, THREE, FLOW, RANDOM, BANNER, VIDEO, CENTER }

    private var flowMetrics = if (kind == Kind.FLOW) GameFlowGridMetrics(context, titlesEnabled = true) else null
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        if (kind == Kind.FLOW) {
            flowMetrics = GameFlowGridMetrics(context, titlesEnabled = true)
            requestLayout()
        }
    }
    private val path = Path()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val matrix = Matrix()
    private val clip = Rect()
    private var gradient: LinearGradient? = null
    private val captionHeight = TextView(context).apply { textSize = 13f }.paint.fontMetricsInt.let { it.bottom - it.top }
    private fun dp(n: Int) = (n * resources.displayMetrics.density).roundToInt()
    private fun px(n: Int) = resources.designPx(n)
    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
    private val viewportChanged = android.view.ViewTreeObserver.OnScrollChangedListener { invalidate() }
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        viewTreeObserver.addOnScrollChangedListener(viewportChanged)
        invalidate()
    }
    override fun onDetachedFromWindow() {
        if (viewTreeObserver.isAlive) viewTreeObserver.removeOnScrollChangedListener(viewportChanged)
        super.onDetachedFromWindow()
    }
    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (hasWindowFocus) invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = when (kind) {
            Kind.NEW -> (((w - px(8) + 1) / 2) * 112f / 167.5f).roundToInt() + dp(5) + px(7) + captionHeight + px(2)
            Kind.BIG -> ((w - 2 * px(4)) * 219.88 / 327).roundToInt() + 3 * px(4) + px(44)
            Kind.THREE -> ((w - 2 * px(12) - 2 * ((w - 2 * px(12)) / 3)) * 188f / 106f).roundToInt()
            Kind.FLOW -> requireNotNull(flowMetrics).height(w, 9)
            Kind.RANDOM -> 2 * px(64) + px(9) + px(12)
            Kind.BANNER -> (w * 200f / 750).roundToInt()
            Kind.VIDEO -> px(275)
            Kind.CENTER -> dp(48) + 2 * dp(10)
        }
        setMeasuredDimension(w, h.coerceAtLeast(1))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        path.rewind()
        val band = (w * .42f).coerceAtLeast(1f)
        gradient = LinearGradient(0f, 0f, band, 0f, intArrayOf(0xffe1e5e1.toInt(),0xfff4f6f3.toInt(),0xffe1e5e1.toInt()),
            floatArrayOf(0f,.5f,1f), Shader.TileMode.CLAMP)
        fun rect(x: Int, y: Int, width: Int, height: Int, r: Int = 10) {
            val radius = dp(r).toFloat()
            path.addRoundRect(x.toFloat(),y.toFloat(),(x+width).toFloat(),(y+height).toFloat(),radius,radius,Path.Direction.CW)
        }
        when (kind) {
            Kind.NEW -> {
                val side = (w - px(8)) / 2
                val art = (side * 112f / 167.5f).roundToInt()
                repeat(2) { i ->
                    val x = i * (side + px(8))
                    rect(x,dp(5),side,art,8)
                    rect(x,dp(5)+art+px(7),side*2/3,captionHeight*2/3,4)
                }
            }
            Kind.THREE -> {
                val side = (w - 2 * px(12)) / 3
                repeat(3) { i -> rect(i*(side+px(12)),0,side,h,12) }
            }
            Kind.FLOW -> {
                val metrics = requireNotNull(flowMetrics)
                val side = metrics.iconSize(w)
                val barHeight = dp(9)
                val barTop = side + metrics.captionPlaceholderTop(barHeight)
                repeat(9) { index ->
                    val x = (index % 3) * (side + metrics.columnGap)
                    val y = (index / 3) * metrics.rowStride(w)
                    rect(x, y, side, side, 16)
                    rect(x + (side * .17f).roundToInt(), y + barTop, (side * .66f).roundToInt(), barHeight, 4)
                }
            }
            Kind.BIG, Kind.VIDEO -> {
                val pad = px(4)
                val art = if (kind == Kind.BIG) ((w-2*pad)*219.88/327).roundToInt() else px(219)
                rect(pad,pad,w-2*pad,art,12)
                rect(pad,h-px(44),px(40),px(40),8)
                rect(px(52),h-px(36),w/3,px(14),4)
                rect(px(52),h-px(16),w/2,px(8),4)
            }
            Kind.RANDOM -> {
                var x = px(12)
                while (x < w-px(12)) {
                    repeat(2) { i -> rect(x,i*(px(64)+px(9)),minOf(px(64),w-x-px(12)),px(64),12) }
                    x += px(64)+px(9)
                }
            }
            Kind.BANNER -> rect(0,0,w,h,0)
            Kind.CENTER -> rect(0,0,w,h,16)
        }
    }

    override fun onDraw(canvas: Canvas) {
        val moving = isShown && hasWindowFocus() && getLocalVisibleRect(clip) &&
            (Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled())
        val band = width * .42f
        val phase = SystemClock.uptimeMillis() % 1500L / 1500f
        matrix.setTranslate((width + band) * phase - band, 0f)
        gradient?.setLocalMatrix(matrix)
        paint.color = 0xffe1e5e1.toInt()
        paint.shader = if (moving) gradient else null
        canvas.drawPath(path, paint)
        if (moving) postInvalidateOnAnimation()
    }
}
