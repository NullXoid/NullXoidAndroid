package com.nullxoid.android.edge

import com.nullxoid.android.edge.InferenceSession.Phase

/** The navigation layer never receives a transcript, journal entry or model filename. */
internal enum class OrbState(val label: String, val busy: Boolean = false) {
    LOCKED("Vault locked"), EMPTY("No model loaded"), READY("Model ready"),
    LOADING("Loading model", true), WORKING("Working locally", true),
    STOPPING("Stopping", true), STOPPED("Stopped"), UNLOADING("Unloading model", true),
    BLOCKED("Model blocked"), FAILED("Model failed")
}

internal fun orbState(unlocked: Boolean, phase: Phase, stopped: Boolean, processing: Boolean): OrbState {
    if (!unlocked) return OrbState.LOCKED
    return when (phase) {
        Phase.EMPTY -> OrbState.EMPTY
        Phase.LOADING -> OrbState.LOADING
        Phase.UNLOADING -> OrbState.UNLOADING
        Phase.FAILED -> OrbState.FAILED
        Phase.STALLED -> OrbState.BLOCKED
        Phase.STOPPING -> OrbState.STOPPING
        Phase.GENERATING -> OrbState.WORKING
        Phase.READY -> when {
            processing -> OrbState.WORKING
            stopped -> OrbState.STOPPED
            else -> OrbState.READY
        }
    }
}

internal fun allowScrollFeedback(enabled: Boolean, motion: Boolean, celebration: String) =
    enabled && motion && celebration != "Quiet"
