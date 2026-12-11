package com.unite.sdk.utils

import android.content.Context
import com.unite.sdk.GameSlotSdk
import org.json.JSONArray
import org.json.JSONObject

/** Durable outbox. Page visibility owns deduplication; every queued occurrence is independent. */
object ExposureStore {
    private const val PREF_NAME = "unite_sdk_exposure"
    private const val PENDING = "pending_events_v2"
    private const val SENDING = "sending_events_v2"
    private const val DUE = "pending_report_at_ms"

    data class PendingBatch(
        val ids: List<String>,
        val displayDuration: Int,
        val positions: Map<String, Int>,
        val slotIds: Map<String, String>,
        val recovered: Boolean = false
    )

    private data class Event(
        val id: String,
        val slot: String?,
        val position: Int?,
        val duration: Int,
        val recovered: Boolean
    )
    private data class State(
        val pending: MutableList<Event>,
        val sending: MutableList<Event>,
        var due: Long
    )

    private fun prefs() = GameSlotSdk.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    private fun readEvents(json: String): MutableList<Event> {
        val array = JSONArray(json)
        return MutableList(array.length()) { i ->
            val obj = array.getJSONObject(i)
            Event(obj.getString("id"), obj.optString("slot").ifBlank { null },
                obj.optInt("position").takeIf { it > 0 }, obj.getInt("duration"), obj.optBoolean("recovered"))
        }
    }

    // Import each legacy record separately. Missing attribution stays absent.
    private fun legacy(prefix: String): MutableList<Event> {
        val prefs = prefs()
        fun metadata(suffix: String) =
            runCatching { JSONObject(prefs.getString(prefix + suffix, null).orEmpty()) }.getOrNull()
        val slots = metadata("_slot_ids")
        val positions = metadata("_positions")
        val duration = prefs.getInt(prefix + "_display_duration", 1).coerceAtLeast(1)
        return prefs.getStringSet(prefix + "_ids", emptySet()).orEmpty().mapNotNullTo(mutableListOf()) { raw ->
            val id = raw.trim()
            if (id.isEmpty()) null else Event(id, slots?.optString(id)?.ifBlank { null },
                positions?.optInt(id)?.takeIf { it > 0 }, duration, true)
        }
    }

    private fun load(): State {
        val prefs = prefs()
        fun events(key: String, prefix: String) = prefs.getString(key, null)?.let(::readEvents) ?: legacy(prefix)
        return State(events(PENDING, "pending"), events(SENDING, "in_flight"), prefs.getLong(DUE, 0L))
    }

    private fun encode(events: List<Event>): String {
        val arr = JSONArray()
        events.forEach { event ->
            arr.put(JSONObject().put("id", event.id).put("slot", event.slot)
                .put("position", event.position).put("duration", event.duration).put("recovered", event.recovered))
        }
        return arr.toString()
    }

    private fun save(state: State) {
        // One preference transaction also removes all migrated legacy keys.
        prefs().edit().clear().putLong(DUE, state.due)
            .putString(PENDING, encode(state.pending)).putString(SENDING, encode(state.sending)).apply()
    }

    @Synchronized
    fun recoverInFlight(ttlMs: Long) {
        val state = load()
        if (state.pending.isEmpty() && state.sending.isEmpty()) return
        val recovered = (state.sending + state.pending).mapTo(mutableListOf()) { it.copy(recovered = true) }
        save(State(recovered, mutableListOf(), System.currentTimeMillis()))
    }

    @Synchronized
    fun queueExposures(
        ids: Collection<String>,
        displayDuration: Int,
        ttlMs: Long,
        positions: Map<String, Int>? = null,
        slotIds: Map<String, String>? = null
    ): Boolean {
        val events = ids.mapNotNull { raw ->
            val id = raw.trim()
            if (id.isEmpty()) null else Event(id, slotIds?.get(id)?.trim()?.ifBlank { null },
                positions?.get(id)?.takeIf { it > 0 }, displayDuration.coerceAtLeast(1), false)
        }
        if (events.isEmpty()) return false
        val state = load()
        if (state.pending.isEmpty()) state.due = System.currentTimeMillis() + ttlMs.coerceAtLeast(0L)
        state.pending.addAll(events)
        save(state)
        return true
    }

    @Synchronized
    fun nextFlushDelayMs(ttlMs: Long): Long? {
        val state = load()
        return if (state.pending.isEmpty() || state.sending.isNotEmpty()) null
            else (state.due - System.currentTimeMillis()).coerceAtLeast(0L)
    }

    @Synchronized
    fun beginFlush(ttlMs: Long): PendingBatch? {
        val state = load()
        val head = state.pending.firstOrNull() ?: return null
        if (state.sending.isNotEmpty() || state.due > System.currentTimeMillis()) return null
        val ids = LinkedHashSet<String>()
        val it = state.pending.iterator()
        while (it.hasNext()) {
            val e = it.next()
            // slot_id is scalar; CSV positions must align with ids and cannot contain padding zeroes.
            if (e.slot == head.slot && e.duration == head.duration && e.recovered == head.recovered &&
                (e.position == null) == (head.position == null) && ids.add(e.id)) {
                state.sending.add(e)
                it.remove()
            }
        }
        if (state.pending.isEmpty()) state.due = 0
        save(state)
        return PendingBatch(ids.toList(), head.duration,
            state.sending.mapNotNull { e -> e.position?.let { e.id to it } }.toMap(),
            state.sending.mapNotNull { e -> e.slot?.let { e.id to it } }.toMap(), head.recovered)
    }

    @Synchronized
    fun completeFlushSuccess() {
        val state = load()
        state.sending.clear()
        save(state)
    }

    @Synchronized
    fun completeFlushFailure(ttlMs: Long) {
        val state = load()
        if (state.sending.isEmpty()) return
        state.pending.addAll(0, state.sending)
        state.sending.clear()
        state.due = System.currentTimeMillis() + ttlMs.coerceAtLeast(0L)
        save(state)
    }

    @Synchronized
    fun clearAll() = prefs().edit().clear().apply()
}
