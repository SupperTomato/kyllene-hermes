package dev.hermeskotlin.android.phonetools4

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import dev.hermeskotlin.android.LunaActivity
import dev.hermeskotlin.android.R
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Where anti-theft keeps its photos and clips: Luna's own files on the phone (`files/phonetools4/theft`), out of the
 * gallery a thief could clear, out of backups (the app allows none), and never sent anywhere unless the user shares
 * one from Settings › Phone › Anti-theft.
 */
object TheftFiles {
    const val DIR = "phonetools4/theft"

    fun dir(context: Context): File = File(context.filesDir, DIR).apply { mkdirs() }

    fun newFile(context: Context, kind: String, ext: String): File {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.ROOT).format(Date())
        return File(dir(context), "$stamp-$kind.$ext")
    }

    fun save(context: Context, kind: String, ext: String, bytes: ByteArray): File =
        newFile(context, kind, ext).apply { writeBytes(bytes) }

    /** The kept files, newest first. */
    fun list(context: Context): List<File> =
        dir(context).listFiles().orEmpty().filter { it.isFile }.sortedByDescending { it.name }

    fun deleteAll(context: Context): Int = list(context).count { it.delete() }
}

/** Anti-theft's notifications: every use shows one, as the item asks, on a channel of its own. */
object TheftNotices {
    const val CHANNEL = "ptl4_theft"

    fun channel(context: Context) {
        context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.ptl4_theft_channel), NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = context.getString(R.string.ptl4_theft_channel_description)
            },
        )
    }

    @android.annotation.SuppressLint("MissingPermission") // Without it Android drops it; the use is in the record anyway.
    fun tell(context: Context, id: String, text: String) {
        channel(context)
        val open = PendingIntent.getActivity(
            context, id.hashCode(),
            Intent(context, LunaActivity::class.java).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notice = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(context, R.color.notification_accent))
            .setContentTitle(context.getString(R.string.ptl4_theft_notice_title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(TAG, id.hashCode(), notice) }
    }

    private const val TAG = "ptl4_theft"
}
