package dev.hermeskotlin.ui.sessions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.core.insights.ChatTokenRow
import dev.hermeskotlin.core.insights.InsightsApi
import dev.hermeskotlin.core.insights.UsageExtrasApi
import dev.hermeskotlin.core.insights.UsageReport
import dev.hermeskotlin.core.insights.combineUsageReports
import dev.hermeskotlin.core.insights.costSince
import dev.hermeskotlin.core.insights.isoDateOf
import dev.hermeskotlin.core.insights.tokensOn
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.profiles.Profile
import dev.hermeskotlin.core.profiles.ProfilesApi
import dev.hermeskotlin.core.settings.ModelsUsageSettings
import dev.hermeskotlin.core.settings.ModelsUsageSpendCaps
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.ui.components.localMoment
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import dev.hermeskotlin.core.network.errorMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.time.Clock

/** One bot's spend against its caps: today's and this month's cost so far. */
data class BotSpend(val profile: Profile, val caps: ModelsUsageSpendCaps, val today: Double?, val month: Double?)

data class InsightsExtrasState(
    /** The chats active in the period, with their tokens; null until read. */
    val chats: List<ChatTokenRow>? = null,
    val chatsError: String? = null,
    /** Every profile's usage added up, shown instead of the one profile's while [allProfiles] is on. */
    val allProfiles: Boolean = false,
    val combined: UsageReport? = null,
    val combinedLoading: Boolean = false,
    /** This month's cost and today's tokens, for the budgets; null until read or with no budget set. */
    val monthCost: Double? = null,
    val todayTokens: Long? = null,
    /** The gateway's bots, for their spend caps; empty until read. */
    val profiles: List<Profile> = emptyList(),
    val botSpend: List<BotSpend> = emptyList(),
)

/**
 * What the Insights page adds to the profile's report: chats ranked by tokens and today's by the hour, every
 * profile's usage together, and the budgets set on this device checked against the month and today.
 */
class InsightsExtrasViewModel(
    private val insights: InsightsApi,
    private val extras: UsageExtrasApi,
    private val profilesApi: ProfilesApi,
    private val settings: SettingsStore,
) : ViewModel() {

    private val _state = MutableStateFlow(InsightsExtrasState())
    val state: StateFlow<InsightsExtrasState> = _state.asStateFlow()

    private var gateway: SavedGateway? = null
    private var profile: String? = null
    private var days: Int = 0
    private var jobs = mutableListOf<Job>()

    fun bind(gateway: SavedGateway, profile: String?, days: Int) {
        if (this.gateway == gateway && this.profile == profile && this.days == days) return
        val sameGateway = this.gateway == gateway
        this.gateway = gateway
        this.profile = profile
        this.days = days
        _state.update { InsightsExtrasState(allProfiles = it.allProfiles && sameGateway, profiles = if (sameGateway) it.profiles else emptyList()) }
        refresh()
    }

    fun refresh() {
        val url = gateway?.gatewayUrl ?: return
        jobs.forEach { it.cancel() }
        jobs.clear()
        val now = Clock.System.now().toEpochMilliseconds()
        val since = now / 1000.0 - days * 86_400.0
        jobs += viewModelScope.launch {
            val result = extras.chatsSince(url, profile, since)
            _state.update {
                when (result) {
                    is ApiResult.Success -> it.copy(chats = result.value, chatsError = null)
                    else -> it.copy(chats = it.chats, chatsError = result.errorMessage.orEmpty())
                }
            }
        }
        jobs += viewModelScope.launch { loadBudgets(now) }
        if (_state.value.allProfiles) jobs += viewModelScope.launch { loadCombined() }
    }

    fun setAllProfiles(on: Boolean) {
        if (on == _state.value.allProfiles) return
        _state.update { it.copy(allProfiles = on, combined = if (on) it.combined else null) }
        if (on) jobs += viewModelScope.launch { loadCombined() }
    }

    fun updateSettings(transform: (ModelsUsageSettings) -> ModelsUsageSettings) {
        settings.update { it.copy(modelsUsage = transform(it.modelsUsage)) }
        val now = Clock.System.now().toEpochMilliseconds()
        jobs += viewModelScope.launch { loadBudgets(now) }
    }

    private suspend fun roster(): List<Profile> {
        _state.value.profiles.takeIf { it.isNotEmpty() }?.let { return it }
        val url = gateway?.gatewayUrl ?: return emptyList()
        val profiles = (profilesApi.roster(url) as? ApiResult.Success)?.value?.profiles.orEmpty()
        _state.update { it.copy(profiles = profiles) }
        return profiles
    }

    private suspend fun loadCombined() {
        val url = gateway?.gatewayUrl ?: return
        _state.update { it.copy(combinedLoading = true) }
        val names = roster().map { it.name }
        val reports = extras.usageByProfile(insights, url, days, names)
        _state.update { it.copy(combined = combineUsageReports(reports.values), combinedLoading = false) }
    }

    /** The month so far and today, for the budgets on the profile shown and each bot with caps. */
    private suspend fun loadBudgets(nowMillis: Long) {
        val url = gateway?.gatewayUrl ?: return
        val s = settings.settings.value?.modelsUsage ?: ModelsUsageSettings()
        val moment = localMoment(nowMillis)
        val today = isoDateOf(moment.epochDay)
        val monthStart = isoDateOf(moment.epochDay - (moment.day - 1))
        val window = moment.day.coerceIn(1, 31)
        if (s.monthlyBudgetUsd != null || s.dailyTokenBudget != null) {
            val report = (insights.usage(url, window, profile) as? ApiResult.Success)?.value
            _state.update { it.copy(monthCost = report?.costSince(monthStart), todayTokens = report?.tokensOn(today)) }
        } else {
            _state.update { it.copy(monthCost = null, todayTokens = null) }
        }
        val capped = s.botCaps.filterValues { it.any }
        if (capped.isEmpty()) {
            _state.update { it.copy(botSpend = emptyList()) }
            return
        }
        val bots = roster()
        val spend = coroutineScope {
            bots.filter { capped.containsKey(it.name) }.map { bot ->
                async {
                    val report = (insights.usage(url, window, bot.name) as? ApiResult.Success)?.value
                    BotSpend(bot, capped.getValue(bot.name), report?.costSince(today), report?.costSince(monthStart))
                }
            }.map { it.await() }
        }
        _state.update { it.copy(botSpend = spend) }
    }
}
