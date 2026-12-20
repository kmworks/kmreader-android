package com.kmworks.kmreader.core.mangatranslation.model

/**
 * Reasoning/thinking depth for BYOK translation models (ported from jedzqer's ThinkingLength).
 *
 * Reasoning models (Qwen3, DeepSeek-R1, GLM, OpenAI o-series, Gemini thinking) emit a long chain of
 * thought before the answer; for bubble translation we want the answer directly, so the default is to
 * disable thinking. These tiers map a user-facing level to the per-backend token budget when thinking
 * is enabled. Pure and JVM-testable.
 */
enum class ThinkingLength(val prefValue: String) {
    AUTO("auto"),
    MINIMAL("minimal"),
    LOW("low"),
    MEDIUM("medium"),
    HIGH("high"),
    XHIGH("xhigh"),
    /** Kimi K3's maximum reasoning effort (the API calls it "max", not "xhigh"). */
    MAX("max"),
    ;

    /** OpenAI Chat `thinking_budget` for the enabled tiers; null lets the server default decide (AUTO). */
    fun openAiBudgetTokens(): Int? = when (this) {
        AUTO -> null
        MINIMAL -> 512
        LOW -> 1024
        MEDIUM -> 4096
        HIGH -> 8192
        XHIGH -> 16384
        MAX -> 32768
    }

    /** Gemini `thinkingConfig.thinkingBudget`; AUTO = -1 (dynamic), the rest are explicit budgets. */
    fun geminiThinkingBudget(): Int = when (this) {
        AUTO -> -1
        MINIMAL -> 512
        LOW -> 1024
        MEDIUM -> 8192
        HIGH -> 24576
        XHIGH -> 32768
        MAX -> 32768
    }

    /** OpenAI Responses `reasoning.effort` for the enabled tiers; null for AUTO. */
    fun openAiEffort(): String? = when (this) {
        AUTO -> null
        MINIMAL -> "minimal"
        LOW -> "low"
        MEDIUM -> "medium"
        HIGH -> "high"
        XHIGH -> "xhigh"
        MAX -> "max"
    }

    companion object {
        val DEFAULT = AUTO
        fun fromPref(value: String?): ThinkingLength =
            entries.firstOrNull { it.prefValue == value } ?: DEFAULT
    }
}
