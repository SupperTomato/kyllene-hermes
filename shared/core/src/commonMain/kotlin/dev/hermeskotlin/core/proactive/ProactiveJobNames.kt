package dev.hermeskotlin.core.proactive

/**
 * The name to show for a cron job: the daily brief's and the check-ins' older names (from before the app was called
 * Luna) as Luna names them today, so old and new jobs read alike in Scheduled and the Inbox. The job keeps its name
 * on the gateway, which is how the app (and an older copy of it on another device) finds it; only what is shown
 * changes. Any other name is returned as it is.
 */
fun proactiveShownJobName(name: String): String = when {
    name == ProactiveBriefJob.LEGACY_NAME -> ProactiveBriefJob.NAME
    name.startsWith(ProactiveCheckIns.LEGACY_NAME_PREFIX) ->
        ProactiveCheckIns.NAME_PREFIX + name.removePrefix(ProactiveCheckIns.LEGACY_NAME_PREFIX)
    else -> name
}
