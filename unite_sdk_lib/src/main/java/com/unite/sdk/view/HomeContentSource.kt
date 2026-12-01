package com.unite.sdk.view

/** Visual readiness of a component after a load. An empty response is distinct from a failure. */
enum class ComponentContentState { READY, EMPTY, FAILED }

interface HomeContentSource {
    fun setContentStateListener(listener: ((ComponentContentState) -> Unit)?)
}
