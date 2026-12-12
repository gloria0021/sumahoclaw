package jp.miyavi.android.sumahoclaw.core.data

import org.junit.Assert.assertEquals
import org.junit.Test

class ModelOrderTest {
    private fun model(reference: String) = ModelChoice(reference, reference, true, emptyList(), null)

    // Gateway の models.list の実際の並び（2026-12-12）を、プロバイダごと・性能の高い順にする（マスター指定 2026-12-12）
    @Test fun groupsByProviderAndSortsByTierThenVersion() {
        val gateway = listOf(
            "openai/gpt-6.2-sol", "anthropic/claude-opus-5-5", "openai/gpt-6.2-astra", "openai/gpt-6-luna",
            "openai/gpt-6.1-sol", "openai/gpt-6.1-terra", "openai/gpt-6.3-astra", "anthropic/claude-fable-1",
        )
        assertEquals(
            listOf(
                "openai/gpt-6.3-astra", "openai/gpt-6.2-astra", "openai/gpt-6.2-sol", "openai/gpt-6.1-sol",
                "openai/gpt-6.1-terra", "openai/gpt-6-luna", "anthropic/claude-fable-1", "anthropic/claude-opus-5-5",
            ),
            sortedModels(gateway.map(::model)).map { it.reference },
        )
    }

    @Test fun unknownSeriesStayAtTheEndOfTheirProviderInGatewayOrder() {
        val gateway = listOf("google/gemini-3-pro", "openai/gpt-x", "google/gemini-3-flash", "openai/gpt-6-luna")
        assertEquals(
            listOf("google/gemini-3-pro", "google/gemini-3-flash", "openai/gpt-6-luna", "openai/gpt-x"),
            sortedModels(gateway.map(::model)).map { it.reference },
        )
    }

    @Test fun readsTierAndVersion() {
        assertEquals(0, modelTier("openai/gpt-6.3-astra"))
        assertEquals(null, modelTier("openai/gpt-astral"))
        assertEquals(listOf(5, 5), modelVersion("anthropic/claude-opus-5-5"))
        assertEquals(listOf(6), modelVersion("openai/gpt-6-luna"))
        assertEquals(listOf(4), modelVersion("anthropic/claude-sonnet-4-20250514"))
    }
}
