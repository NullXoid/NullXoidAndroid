package com.nullxoid.android.edge

import com.nullxoid.android.models.shared.ModelCatalog
import org.junit.Assert.*
import org.junit.Test

class ModelProfileTest {
    @Test fun onlyGemma4IsRecommendedAndPrototypeStillUsesConservativeForIt() {
        val model = ModelStore.CATALOG.single { it.id == ModelCatalog.RECOMMENDED_ID }
        assertEquals(GEMMA_4_E2B, model.id)
        assertEquals(ContextProfile.CONSERVATIVE, model.effectiveProfile(ContextProfile.BASELINE))
    }

    @Test fun checkNewModelTemplatesWithSeparateSystemTurns() {
        val p = PrivatePrompt("instruction", listOf(PrivatePrompt.Pair("cedar", "OK")), "material?", false, true)
        for ((start, end, role) in listOf(Triple("<|turn>", "<turn|>", "model"),
            Triple("<|im_start|>", "<|im_end|>", "assistant"))) {
            val user = start + "user"
            val assistant = start + role
            val rendered = "${start}system\ninstruction$end\n$user\ncedar$end\n" +
                "$assistant\nOK$end\n$user\nmaterial?$end\n$assistant\n"
            assertTrue(TrialChecks.renderedInOrder(rendered, p))
            assertFalse(TrialChecks.renderedInOrder(rendered.replaceFirst(user, assistant), p))
            assertFalse(TrialChecks.renderedInOrder(rendered.replaceFirst(assistant, user), p))
            assertFalse(TrialChecks.renderedInOrder(rendered + p.question, p))
        }
    }

    @Test fun contextFloorIsLocalToTheSelectedArtifact() {
        val catalog = ModelStore.CATALOG.associateBy { it.id }
        assertEquals(setOf("gemma-3-270m-q8", "gemma-3-1b-int4", GEMMA_4_E2B, QWEN_3_INT4), catalog.keys)
        for ((id, model) in catalog) {
            val floor = if (id == GEMMA_4_E2B || id == QWEN_3_INT4) 1024 else 512
            for (requested in ContextProfile.entries) {
                val chosen = model.effectiveProfile(requested)
                assertEquals(maxOf(requested.context, floor), chosen.context)
                assertEquals(chosen.context / 4, chosen.output)
            }
        }
    }
}
