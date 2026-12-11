package com.unite.sdk.view.components

import com.unite.sdk.slot.*

internal class LongBannerPresentation {
    data class Ticket(val serial: Long, val game: GameSlot, val url: String)
    data class Snapshot(val slotId: String, val game: GameSlot)

    var size = LongBannerSize.BANNER_746_90
        private set
    private var request = 0L
    private var serial = 0L
    private var slot = ""
    private var games = emptyList<GameSlot>()
    private var index = 0
    private var active: Ticket? = null
    private var ready = false
    private var exposurePage: com.unite.sdk.tracking.ImpressionPage? = null
    private val shown = mutableSetOf<String>()

    fun begin(slot: String): Long {
        this.slot = slot
        request++
        games = emptyList()
        index = 0
        shown.clear()
        suspendImages()
        return request
    }

    fun accept(token: Long, games: List<GameSlot>): Boolean {
        if (token != request) return false
        this.games = games
        index = 0
        suspendImages()
        return true
    }

    fun next(): Ticket? {
        suspendImages()
        while (index < games.size) {
            val game = games[index]
            val url = LongBannerContract.urlFor(game, size)
            if (url != null) return Ticket(++serial, game, url).also { active = it }
            index++
        }
        return null
    }

    fun loaded(ticket: Ticket): Boolean {
        if (active != ticket) return false
        ready = true
        return true
    }

    fun failed(ticket: Ticket): Boolean {
        if (active != ticket) return false
        index++
        suspendImages()
        return true
    }

    fun resize(value: LongBannerSize) {
        size = value
        index = 0
        suspendImages()
    }

    fun suspendImages() {
        serial++
        active = null
        ready = false
    }

    fun click(): Snapshot? = active?.takeIf { ready }?.let { Snapshot(slot, it.game) }

    fun exposure(page: com.unite.sdk.tracking.ImpressionPage? = null): Snapshot? {
        if (exposurePage !== page) {
            shown.clear()
            exposurePage = page
        }
        return click()?.takeIf { !it.game.provisional && shown.add(it.game.id) }
    }
}

internal object LongBannerGeometry {
    data class Box(val left: Float, val top: Float, val width: Float, val height: Float)

    fun fit(w: Float, h: Float, iw: Float, ih: Float): Box {
        if (w <= 0 || h <= 0 || iw <= 0 || ih <= 0) return Box(0f, 0f, 0f, 0f)
        val scale = minOf(w / iw, h / ih)
        return Box((w - iw * scale) / 2, (h - ih * scale) / 2, iw * scale, ih * scale)
    }

    fun badge(image: Box, aspect: Float): Box {
        val w = image.width * .0403f
        val h = w / aspect.coerceAtLeast(.001f)
        return Box(image.left + image.width - w, image.top + image.height - h, w, h)
    }
}
