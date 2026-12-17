package dev.hermeskotlin.core.memorybots

import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.errorMessage
import kotlinx.coroutines.CancellationException

/** How one bot took a setting applied to several. */
data class ApplyOutcome(val profile: String, val ok: Boolean, val error: String? = null)

/**
 * Writes one setting to each chosen bot in turn, as hermes-alado's apply-all does: one at a time (the gateway writes
 * each profile's config file), carrying on past a failure, and reporting which took it and which didn't. [onEach]
 * hears each result as it comes.
 */
suspend fun applyToBots(
    profiles: List<String>,
    write: suspend (profile: String) -> ApiResult<*>,
    onEach: (ApplyOutcome) -> Unit = {},
): List<ApplyOutcome> = profiles.distinct().map { profile ->
    val outcome = try {
        when (val result = write(profile)) {
            is ApiResult.Success -> ApplyOutcome(profile, ok = true)
            else -> ApplyOutcome(profile, ok = false, error = result.errorMessage ?: "Failed")
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        ApplyOutcome(profile, ok = false, error = e.message ?: "Failed")
    }
    onEach(outcome)
    outcome
}
