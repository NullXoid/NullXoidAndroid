package com.nullxoid.android.edge

import com.nullxoid.android.edge.InferenceSession.Phase
import org.junit.Assert.*
import org.junit.Test

class OrbStateTest {
    @Test fun locksOverrideAllFeedback() {
        Phase.values().forEach { assertEquals(OrbState.LOCKED, orbState(false, it, true, true)) }
    }

    @Test fun progressIsBoundToActualWork() {
        val expected = mapOf(Phase.EMPTY to OrbState.EMPTY, Phase.LOADING to OrbState.LOADING,
            Phase.READY to OrbState.READY, Phase.GENERATING to OrbState.WORKING,
            Phase.STOPPING to OrbState.STOPPING, Phase.UNLOADING to OrbState.UNLOADING,
            Phase.STALLED to OrbState.BLOCKED, Phase.FAILED to OrbState.FAILED)
        Phase.values().forEach { assertEquals(expected.getValue(it), orbState(true, it, false, false)) }
        assertEquals(OrbState.STOPPED, orbState(true, Phase.READY, true, false))
        assertEquals(OrbState.WORKING, orbState(true, Phase.READY, false, true))
        assertFalse(orbState(true, Phase.STALLED, true, true).busy)
        assertFalse(orbState(true, Phase.FAILED, true, true).busy)
    }

    @Test fun scrollFeedbackIsOptInAndRespectsUserPreferences() {
        assertFalse(allowScrollFeedback(false, true, "Gentle"))
        assertFalse(allowScrollFeedback(true, true, "Quiet"))
        assertFalse(allowScrollFeedback(true, false, "Celebratory"))
        assertTrue(allowScrollFeedback(true, true, "Gentle"))
    }
}
