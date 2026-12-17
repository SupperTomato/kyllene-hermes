package dev.hermeskotlin.ui.admin

import dev.hermeskotlin.core.admin.AdminActionStatus
import dev.hermeskotlin.core.network.ApiResult
import kotlinx.coroutines.delay

/**
 * Reads a background action's status every [pollMs] until it stops: each read goes to [onStatus]; reads that can't
 * reach the gateway are retried up to [maxMisses] times in a row (a restart takes it away for a while), then
 * [onLost]; a refusal goes to [onFailure]. Stops as soon as [stillBound] is false.
 */
internal suspend fun followAdminAction(
    read: suspend () -> ApiResult<AdminActionStatus>,
    stillBound: () -> Boolean,
    onStatus: (AdminActionStatus) -> Unit,
    onLost: () -> Unit,
    onFailure: (ApiResult<*>) -> Unit,
    pollMs: Long = 1_500,
    maxMisses: Int = 40,
) {
    var misses = 0
    while (stillBound()) {
        when (val r = read()) {
            is ApiResult.Success -> {
                misses = 0
                if (!stillBound()) return
                onStatus(r.value)
                if (!r.value.running) return
            }
            is ApiResult.Unavailable -> if (++misses > maxMisses) {
                onLost()
                return
            }
            else -> {
                onLost()
                onFailure(r)
                return
            }
        }
        delay(pollMs)
    }
}
