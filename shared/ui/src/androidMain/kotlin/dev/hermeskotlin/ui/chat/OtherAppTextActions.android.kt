package dev.hermeskotlin.ui.chat

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.text.contextmenu.builder.TextContextMenuBuilderScope
import androidx.compose.foundation.text.contextmenu.builder.item
import androidx.compose.foundation.text.contextmenu.data.ProcessTextKey
import androidx.compose.foundation.text.contextmenu.modifier.filterTextContextMenuComponents
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext

@Composable
internal actual fun rememberOtherAppTextActions(): OtherAppTextActions {
    val context = LocalContext.current
    return remember(context) { AndroidOtherAppTextActions(context) }
}

/** The apps taking Android's PROCESS_TEXT, listed and started as Compose does for its own. */
@OptIn(ExperimentalFoundationApi::class)
private class AndroidOtherAppTextActions(private val context: Context) : OtherAppTextActions {
    override val dropDefaults: Modifier = Modifier.filterTextContextMenuComponents { it.key !is ProcessTextKey }

    override fun TextContextMenuBuilderScope.addAfter(selected: String) {
        if (selected.isEmpty()) return
        val manager = context.packageManager
        val apps = manager.queryIntentActivities(processText(), 0).filter { it.mayStart() }
        if (apps.isEmpty()) return
        separator()
        apps.forEachIndexed { index, app ->
            item(key = OtherAppKey(index), label = app.loadLabel(manager).toString()) {
                context.startActivity(
                    processText()
                        .setClassName(app.activityInfo.packageName, app.activityInfo.name)
                        .putExtra(Intent.EXTRA_PROCESS_TEXT, selected)
                        // A reply can't be edited: nothing comes back to replace the selection.
                        .putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true),
                )
                close()
            }
        }
    }

    private fun processText() = Intent(Intent.ACTION_PROCESS_TEXT).setType("text/plain")

    /** This app's own, or another's that is exported and needs no permission the app lacks. */
    private fun ResolveInfo.mayStart(): Boolean = activityInfo.packageName == context.packageName ||
        (activityInfo.exported && activityInfo.permission.let { it == null || context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED })
}

private data class OtherAppKey(val index: Int)
