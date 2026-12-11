package com.unite.sdk.view

import android.content.Context
import android.graphics.Rect
import android.graphics.Matrix
import android.util.AttributeSet
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import com.unite.sdk.R
import com.unite.sdk.game.GameLauncher
import com.unite.sdk.network.ComponentApi
import com.unite.sdk.network.SlotApi
import com.unite.sdk.slot.LongBannerSize
import com.unite.sdk.slot.SlotListener
import com.unite.sdk.tracking.TrackingReporter
import com.unite.sdk.utils.ClickGuard
import com.unite.sdk.utils.ImageLoader
import com.unite.sdk.utils.ImpressionTracker
import com.unite.sdk.view.components.LongBannerGeometry
import com.unite.sdk.view.components.LongBannerPresentation
import kotlin.math.roundToInt

/** One longBanner placement. Methods, like other SDK views, must be called on the main thread. */
class LongBannerView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null, defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr), HomeContentSource {
    private var contentListener: ((ComponentContentState) -> Unit)? = null

    override fun setContentStateListener(listener: ((ComponentContentState) -> Unit)?) {
        contentListener = listener
    }

    private val model = LongBannerPresentation()
    private val image = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
    private val badge = ImageView(context).apply { scaleType = ImageView.ScaleType.MATRIX }
    private var slot = ""
    private var displayToken = 0L
    private var callbackEpoch = 0L
    private var renderEpoch = 0L
    private var hasData = false
    private var emptyData = false
    private var provisionalData = false
    private var identity: List<String>? = null
    private var listener: SlotListener? = null
    private fun eligible(): Boolean {
        var view: View? = this
        while (view != null) {
            if (view.alpha <= 0f) return false
            view = view.parent as? View
        }
        return identity == ComponentApi.identity()
    }
    private val tracker = ImpressionTracker(this) {
        if (identity == ComponentApi.identity() && isShown && alpha > 0f) {
            model.exposure(com.unite.sdk.tracking.ImpressionPage.of(this))?.let { snapshot ->
                runCatching { TrackingReporter.reportLongBannerImpression(snapshot.game, snapshot.slotId) }
                runCatching { listener?.onSlotShow(snapshot.game, snapshot.slotId) }
            }
        }
    }.apply {
        eligible = this@LongBannerView::eligible
        pollWhilePending = true
    }

    init {
        addView(image)
        addView(badge)
        val values = context.obtainStyledAttributes(attrs, R.styleable.LongBannerView, defStyleAttr, 0)
        slot = values.getString(R.styleable.LongBannerView_slotId).orEmpty().trim()
        model.resize(LongBannerSize.values()[values.getInt(R.styleable.LongBannerView_longBannerSize, 1).coerceIn(0, 2)])
        values.recycle()
        visibility = INVISIBLE
        image.setOnClickListener {
            if (!isAttachedToWindow || !isShown || !eligible()) return@setOnClickListener
            if (!image.getGlobalVisibleRect(Rect())) return@setOnClickListener
            val snapshot = model.click() ?: return@setOnClickListener
            if (!ClickGuard.canClick("longBanner:${snapshot.slotId}:${snapshot.game.id}")) return@setOnClickListener
            runCatching { TrackingReporter.reportLongBannerClick(snapshot.game, snapshot.slotId) }
            runCatching { listener?.onSlotClick(snapshot.game, snapshot.slotId) }
            GameLauncher.openGame(context, snapshot.game, listener)
        }
    }

    fun setSlotListener(value: SlotListener?) { listener = value }

    fun setBannerSize(size: LongBannerSize) {
        if (model.size == size) return
        model.resize(size)
        clearImage()
        requestLayout()
        if (hasData && isAttachedToWindow) renderNext()
    }

    fun loadSlot(slotId: String) {
        slot = slotId.trim()
        displayToken = model.begin(slot)
        callbackEpoch++
        hasData = false
        clearImage()
        if (slot.isEmpty()) { visibility = GONE; return }
        if (isAttachedToWindow) request()
    }

    fun refresh() { loadSlot(slot) }

    private fun request() {
        val epoch = ++callbackEpoch
        val token = displayToken
        val requestedSlot = slot
        val requestedIdentity = ComponentApi.identity()
        identity = requestedIdentity
        SlotApi.loadDisplaySlots(requestedSlot, longBanner = true, finalOnly = contentListener != null) { result ->
            if (epoch != callbackEpoch || !isAttachedToWindow || requestedIdentity != ComponentApi.identity()) return@loadDisplaySlots
            result.onSuccess { games ->
                if (model.accept(token, games)) {
                    hasData = true
                    emptyData = games.isEmpty()
                    provisionalData = games.any { it.provisional }
                    clearImage()
                    renderNext()
                }
            }.onFailure {
                model.suspendImages()
                clearImage()
                visibility = GONE
                contentListener?.invoke(ComponentContentState.FAILED)
                runCatching { listener?.onSlotFailed(it.message ?: "longBanner load failed", requestedSlot) }
            }
        }
    }

    private fun clearImage() {
        renderEpoch++
        tracker.reset()
        image.setImageDrawable(null)
        image.isEnabled = false
        badge.setImageDrawable(null)
        badge.visibility = GONE
        visibility = INVISIBLE
    }

    private fun renderNext() {
        val ticket = model.next()
        if (ticket == null) {
            visibility = GONE
            contentListener?.invoke(if (emptyData) ComponentContentState.EMPTY else ComponentContentState.FAILED)
            if (!emptyData) runCatching { listener?.onSlotFailed("No image for selected longBanner size", slot) }
            return
        }
        val epoch = ++renderEpoch
        // Drawable callbacks cannot mutate a View until the generation check succeeds.
        fun current() = epoch == renderEpoch && isAttachedToWindow && identity == ComponentApi.identity()
        ImageLoader.loadOriginal(context, ticket.url, onSuccess = { drawable ->
            if (current() && model.loaded(ticket)) {
                image.setImageDrawable(drawable)
                image.contentDescription = ticket.game.title
                image.isEnabled = true
                visibility = VISIBLE
                if (!ticket.game.mIconHidden && ticket.game.mIconMode == "overlay") {
                    badge.setImageResource(R.drawable.ic_badge_m27)
                    badge.visibility = VISIBLE
                    if (ticket.game.mIcon.isNotBlank()) {
                        ImageLoader.loadOriginal(context, ticket.game.mIcon, onSuccess = { badgeDrawable ->
                            if (current()) { badge.setImageDrawable(badgeDrawable); requestLayout() }
                        }, onError = { /* Keep the built-in compatibility badge. */ })
                    }
                }
                requestLayout()
                if (!ticket.game.provisional) { tracker.track(ticket.game.id, image, slot); tracker.schedule() }
                contentListener?.invoke(ComponentContentState.READY)
                runCatching { listener?.onSlotLoaded(ticket.game, slot) }
            }
        }, onError = {
            if (current() && model.failed(ticket)) { clearImage(); renderNext() }
        })
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        tracker.start()
        if (slot.isEmpty()) return
        if (hasData && identity == ComponentApi.identity()) {
            if (provisionalData) request() else renderNext()
        } else loadSlot(slot)
    }

    override fun onDetachedFromWindow() {
        callbackEpoch++
        model.suspendImages()
        clearImage()
        tracker.stop()
        super.onDetachedFromWindow()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) suggestedMinimumWidth
            else MeasureSpec.getSize(widthMeasureSpec)
        val innerWidth = (width - paddingLeft - paddingRight).coerceAtLeast(0)
        val desiredHeight = (innerWidth.toFloat() * model.size.height / model.size.width).roundToInt() + paddingTop + paddingBottom
        setMeasuredDimension(width, resolveSize(desiredHeight, heightMeasureSpec))
        val contentWidth = innerWidth.toFloat()
        val contentHeight = (measuredHeight - paddingTop - paddingBottom).coerceAtLeast(0).toFloat()
        val drawable = image.drawable
        val box = LongBannerGeometry.fit(contentWidth, contentHeight,
            (drawable?.intrinsicWidth ?: model.size.width).toFloat(),
            (drawable?.intrinsicHeight ?: model.size.height).toFloat())
        image.measure(MeasureSpec.makeMeasureSpec(box.width.roundToInt(), MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(box.height.roundToInt(), MeasureSpec.EXACTLY))
        badge.measure(MeasureSpec.makeMeasureSpec(image.measuredWidth, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(image.measuredHeight, MeasureSpec.EXACTLY))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val left = paddingLeft + (width - paddingLeft - paddingRight - image.measuredWidth) / 2
        val top = paddingTop + (height - paddingTop - paddingBottom - image.measuredHeight) / 2
        image.layout(left, top, left + image.measuredWidth, top + image.measuredHeight)
        badge.layout(image.left, image.top, image.right, image.bottom)
        val source = image.drawable
        val mark = badge.drawable
        if (source != null && mark != null && mark.intrinsicWidth > 0 && mark.intrinsicHeight > 0) {
            // Float coordinates avoid FIT_CENTER's one-pixel badge inset after integer measurement.
            val actual = LongBannerGeometry.fit(image.width.toFloat(), image.height.toFloat(),
                source.intrinsicWidth.toFloat(), source.intrinsicHeight.toFloat())
            val markBox = LongBannerGeometry.badge(actual, mark.intrinsicWidth.toFloat() / mark.intrinsicHeight)
            badge.imageMatrix = Matrix().apply {
                val scale = markBox.width / mark.intrinsicWidth
                setScale(scale, scale)
                postTranslate(markBox.left, markBox.top)
            }
        }
    }

    companion object {
        const val COMPONENT_TYPE = "longBanner"
    }
}
