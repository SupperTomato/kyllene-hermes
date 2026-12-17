package dev.hermeskotlin.ui.replycards

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import dev.hermeskotlin.core.replycards.EmailDraft

private const val GMAIL = "com.google.android.gm"

/** ACTION_SENDTO with a filled-in `mailto:` plus the usual extras (some apps read only those); Gmail by its package. */
@Composable
internal actual fun rememberEmailHandoff(): EmailHandoff {
    val context = LocalContext.current
    return remember(context) { AndroidEmailHandoff(context) }
}

private class AndroidEmailHandoff(private val context: Context) : EmailHandoff {
    override val hasGmail: Boolean by lazy {
        // The manifest's <queries> lists SENDTO mailto handlers, so they're visible here.
        runCatching {
            context.packageManager.queryIntentActivities(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")), 0)
                .any { it.activityInfo?.packageName == GMAIL }
        }.getOrDefault(false)
    }

    private fun intent(draft: EmailDraft) = Intent(Intent.ACTION_SENDTO, Uri.parse(draft.mailto())).apply {
        putExtra(Intent.EXTRA_EMAIL, draft.to.toTypedArray())
        if (draft.cc.isNotEmpty()) putExtra(Intent.EXTRA_CC, draft.cc.toTypedArray())
        if (draft.bcc.isNotEmpty()) putExtra(Intent.EXTRA_BCC, draft.bcc.toTypedArray())
        putExtra(Intent.EXTRA_SUBJECT, draft.subject)
        putExtra(Intent.EXTRA_TEXT, draft.body)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    override fun openInGmail(draft: EmailDraft) {
        try {
            context.startActivity(intent(draft).setPackage(GMAIL))
        } catch (_: ActivityNotFoundException) {
            openInMailApp(draft)
        }
    }

    override fun openInMailApp(draft: EmailDraft) {
        runCatching { context.startActivity(intent(draft)) }
    }
}
