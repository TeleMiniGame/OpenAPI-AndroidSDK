package com.unite.sdk.demo

import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.LinearLayout
import kotlin.math.hypot

/** Buttons retain their normal click and accessibility behavior. Dragging moves the whole capsule. */
internal class FloatingGameTools(context: Context) : LinearLayout(context) {
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var startX = 0f
    private var startY = 0f

    fun resetAnchor() {
        translationX = 0f
        translationY = 0f
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.rawX
                downY = event.rawY
                startX = x
                startY = y
            }
            MotionEvent.ACTION_MOVE -> if (hypot(event.rawX - downX, event.rawY - downY) > slop) {
                parent.requestDisallowInterceptTouchEvent(true)
                return true
            }
        }
        return super.onInterceptTouchEvent(event)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val page = parent as? View ?: return false
        if (event.actionMasked == MotionEvent.ACTION_MOVE) {
            x = (startX + event.rawX - downX).coerceIn(0f, (page.width - width).coerceAtLeast(0).toFloat())
            y = (startY + event.rawY - downY).coerceIn(0f, (page.height - height).coerceAtLeast(0).toFloat())
        }
        return true
    }
}
