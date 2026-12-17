package dev.hermeskotlin.ui.chat

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Bundle

/**
 * The context an in-chat screen's links open through: a link it opens in a chat that read phone data goes to the
 * phone-data guard's confirm ([PhoneDataLinks]) instead; anything else opens from the app's context, as before.
 */
internal class PhoneDataLinkContext(base: Context) : ContextWrapper(base) {
    // The screen library opens links from the application context: keep it on this one.
    override fun getApplicationContext(): Context = this

    override fun startActivity(intent: Intent) {
        if (!held(intent)) baseContext.applicationContext.startActivity(intent)
    }

    override fun startActivity(intent: Intent, options: Bundle?) {
        if (!held(intent)) baseContext.applicationContext.startActivity(intent, options)
    }

    private fun held(intent: Intent): Boolean {
        val uri = intent.dataString ?: return false
        return intent.action == Intent.ACTION_VIEW && PhoneDataLinks.held(uri)
    }
}
