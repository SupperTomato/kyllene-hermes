package dev.hermeskotlin.android.entry3

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.View
import android.widget.RemoteViews
import dev.hermeskotlin.android.HeraldActivity
import dev.hermeskotlin.android.R
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.ui.entry3.Entry3WidgetAttach
import org.koin.core.context.GlobalContext

/**
 * The home-screen widget's Camera and Photos (R3-2-7, after clawket's widget actions, AGPL: reimplemented): a new chat,
 * whose camera or photo picker opens once its screen is in front (Entry3WidgetAttach). Shown while Settings › Triggers
 * and shortcuts › Camera and Photos on the widget is on (on by default).
 */
internal object Entry3WidgetButtons {
    private const val EXTRA_ATTACH = "dev.hermeskotlin.entry3.WIDGET_ATTACH"

    fun apply(context: Context, views: RemoteViews, labels: Boolean) {
        val on = GlobalContext.getOrNull()?.getOrNull<SettingsStore>()?.settings?.value?.entryAutomation3?.widgetCameraPhotos ?: true
        val shown = if (on) View.VISIBLE else View.GONE
        views.setViewVisibility(R.id.ea3_widget_camera, shown)
        views.setViewVisibility(R.id.ea3_widget_photos, shown)
        val label = if (labels) View.VISIBLE else View.GONE
        views.setViewVisibility(R.id.ea3_widget_camera_label, label)
        views.setViewVisibility(R.id.ea3_widget_photos_label, label)
        if (!on) return
        views.setOnClickPendingIntent(R.id.ea3_widget_camera, attach(context, Entry3WidgetAttach.Kind.Camera, 7330))
        views.setOnClickPendingIntent(R.id.ea3_widget_photos, attach(context, Entry3WidgetAttach.Kind.Photos, 7331))
    }

    private fun attach(context: Context, kind: Entry3WidgetAttach.Kind, code: Int): PendingIntent = PendingIntent.getActivity(
        context, code,
        Intent(Intent.ACTION_VIEW, Uri.parse("hermes://new-chat"), context, HeraldActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(EXTRA_ATTACH, kind.name),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** HeraldActivity, before it opens what the intent names: the widget's attach request, or the car's voice chat. */
    fun opened(context: Context, intent: Intent) {
        intent.getStringExtra(EXTRA_ATTACH)?.let { raw ->
            intent.removeExtra(EXTRA_ATTACH)
            Entry3WidgetAttach.Kind.entries.firstOrNull { it.name == raw }?.let(Entry3WidgetAttach::ask)
        }
        if (intent.getBooleanExtra(Entry3Triggers.EXTRA_CAR_VOICE, false)) {
            intent.removeExtra(Entry3Triggers.EXTRA_CAR_VOICE)
            Entry3Triggers.carVoiceOpened(context)
        }
    }
}
