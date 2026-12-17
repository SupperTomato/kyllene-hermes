package dev.hermeskotlin.core.settings

import kotlinx.serialization.Serializable

/**
 * Settings for models and usage, kept together in [AppSettings.modelsUsage] so they take one field there: custom model
 * ids, spend budgets, the reply length, quick questions and the model checks' results.
 */
@Serializable
data class ModelsUsageSettings(
    /** Model ids typed into the picker and used, as `provider/id` (`ModelOption.starKey`), newest first. */
    val customModels: List<String> = emptyList(),
    /** A monthly spend budget in US dollars, against Insights' cost for the month; null for none. */
    val monthlyBudgetUsd: Double? = null,
    /** Percent of [monthlyBudgetUsd] at which Insights warns. */
    val budgetAlertPercent: Int = 80,
    /** A daily token budget (input + output), against Insights' tokens for today; null for none. */
    val dailyTokenBudget: Long? = null,
    /** Spend caps per bot (profile name; "" is the launch profile), in US dollars. */
    val botCaps: Map<String, ModelsUsageSpendCaps> = emptyMap(),
    /** How long replies should be, told to every new chat with its starting instruction. */
    val replyLength: ReplyLength = ReplyLength.Default,
    /**
     * With [ReplyLength.Concise], measure each model now and then without the directive, and stop sending it for a
     * model whose replies are short anyway (it costs input tokens every turn).
     */
    val replyLengthAutoOff: Boolean = true,
    /** What the reply-length meter learned per model, and the new chats counted since it last measured. */
    val replyLengthMeter: ReplyLengthMeterState = ReplyLengthMeterState(),
    /** The Magpie model quick questions go to; null picks Hermes's own model in the Magpie list. */
    val quickModel: String? = null,
    /** The last model checks, by `gateway|provider|model`. */
    val modelChecks: Map<String, ModelCheckResult> = emptyMap(),
)

/** One bot's spend caps in US dollars: per day and per calendar month; null for none. */
@Serializable
data class ModelsUsageSpendCaps(val dailyUsd: Double? = null, val monthlyUsd: Double? = null) {
    val any: Boolean get() = dailyUsd != null || monthlyUsd != null
}

/** How long replies should be. [Default] tells the agent nothing. */
@Serializable
enum class ReplyLength { Default, Concise, Balanced, Detailed }

/** The reply-length meter's learning: per model, and the new-chat counter that spaces its probes. */
@Serializable
data class ReplyLengthMeterState(
    val models: Map<String, ReplyLengthModelStat> = emptyMap(),
    /** New chats started since the meter began, to make every Nth one a probe. */
    val newChats: Int = 0,
    /** The model the last measured reply came from: new chats mostly run on it (the profile's default). */
    val lastModel: String? = null,
)

/** Probe replies a model wrote without the directive: how many, their output tokens together, and the verdict. */
@Serializable
data class ReplyLengthModelStat(val probes: Int = 0, val outputTokens: Long = 0, val brief: Boolean? = null)

/** A model check's outcome: [status] Working / Failed / Untested, its latency and a plain reason. */
@Serializable
data class ModelCheckResult(
    val status: ModelCheckStatus,
    val latencyMs: Long? = null,
    val reason: String? = null,
    /** When it ran, epoch ms. */
    val at: Long = 0,
)

@Serializable
enum class ModelCheckStatus { Working, Failed, Untested }

/**
 * Android: the model the digital assistant's chats answer with, and its thinking level; null [model] keeps the
 * chat's own. A quick spoken question comes back faster on a small model with little reasoning.
 */
@Serializable
data class AssistantModelChoice(val model: String? = null, val provider: String? = null, val effort: String? = "low")
