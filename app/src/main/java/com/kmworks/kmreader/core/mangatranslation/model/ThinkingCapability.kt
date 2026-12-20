package com.kmworks.kmreader.core.mangatranslation.model

/**
 * Which thinking tiers a given provider/model actually supports (a simplified port of jedzqer's
 * RequestProtocolCapabilities). The picker must only offer tiers the model understands — offering
 * "xhigh" to a model that only knows low/medium/high would send an effort the server rejects.
 * Pure and JVM-testable.
 */
object ThinkingCapability {

    /**
     * The tiers to offer for [format] + [modelName]. Budget-based backends (Chat, Gemini) accept every
     * tier; OpenAI Responses uses named effort levels whose set depends on the model generation.
     */
    fun supportedLengths(format: ApiFormat, modelName: String): List<ThinkingLength> = when (format) {
        // Budget-based: every tier maps to a token budget.
        ApiFormat.OpenAICompatible, ApiFormat.Gemini -> ThinkingLength.entries.toList()
        // Named efforts: the set depends on the model generation.
        ApiFormat.OpenAIResponses -> responsesLengths(modelName)
    }

    private fun responsesLengths(modelName: String): List<ThinkingLength> {
        val model = modelName.lowercase()
        // Strip a trailing date stamp (-2025-04-14) before matching the generation.
        val base = model.replace(Regex("-20\\d{2}-\\d{2}-\\d{2}$"), "")
        return when {
            // gpt-5.2 adds the xhigh effort.
            base.contains("gpt-5.2") -> ThinkingLength.entries.toList()
            // o-series / gpt-5 support low/medium/high (no xhigh).
            else -> listOf(ThinkingLength.AUTO, ThinkingLength.LOW, ThinkingLength.MEDIUM, ThinkingLength.HIGH)
        }
    }
}
