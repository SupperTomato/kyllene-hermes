package dev.hermeskotlin.android.phone

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.provider.MediaStore
import android.view.KeyEvent
import dev.hermeskotlin.core.phone.MusicRequest

/*
 * What the music tool and the instant commands share: media keys for whatever plays now, the media volume, and the
 * intents that ask a music app to play or search.
 */

/** Presses media key [code] for the app playing now, as a headset's button does. */
internal fun pressMediaKey(context: Context, code: Int) {
    val audio = context.getSystemService(AudioManager::class.java) ?: return
    audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
    audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
}

/** The media key for a [MusicRequest.Action] that presses one, or null for play and search. */
internal fun mediaKeyFor(action: MusicRequest.Action): Int? = when (action) {
    MusicRequest.Action.Pause -> KeyEvent.KEYCODE_MEDIA_PAUSE
    MusicRequest.Action.Resume -> KeyEvent.KEYCODE_MEDIA_PLAY
    MusicRequest.Action.Next -> KeyEvent.KEYCODE_MEDIA_NEXT
    MusicRequest.Action.Previous -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
    MusicRequest.Action.Play, MusicRequest.Action.Search -> null
}

/** The media volume now, in percent of its range. */
internal fun mediaVolumePercent(context: Context): Int? {
    val audio = context.getSystemService(AudioManager::class.java) ?: return null
    val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).takeIf { it > 0 } ?: return null
    return audio.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max
}

/** The media volume a step up or down, or to [percent], or muted; shows Android's volume bar as the keys do. */
internal fun changeMediaVolume(context: Context, up: Boolean? = null, percent: Int? = null, mute: Boolean? = null): Boolean {
    val audio = context.getSystemService(AudioManager::class.java) ?: return false
    return runCatching {
        when {
            percent != null -> {
                val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                audio.setStreamVolume(AudioManager.STREAM_MUSIC, (percent.coerceIn(0, 100) * max + 50) / 100, AudioManager.FLAG_SHOW_UI)
            }
            mute != null -> audio.adjustStreamVolume(
                AudioManager.STREAM_MUSIC,
                if (mute) AudioManager.ADJUST_MUTE else AudioManager.ADJUST_UNMUTE,
                AudioManager.FLAG_SHOW_UI,
            )
            up != null -> audio.adjustStreamVolume(
                AudioManager.STREAM_MUSIC,
                if (up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER,
                AudioManager.FLAG_SHOW_UI,
            )
        }
    }.isSuccess
}

internal const val SPOTIFY_PACKAGE = "com.spotify.music"

/** Whether [pkg] is installed with something to open. */
internal fun Context.hasApp(pkg: String): Boolean = packageManager.getLaunchIntentForPackage(pkg) != null

/**
 * "Play this" for a music app: Android's play-from-search, which Spotify, YouTube Music and most players take, with the
 * focus and the fields that say whether it's a song, an artist, an album, a playlist or a genre. [pkg] picks the app.
 */
internal fun playFromSearch(query: String, kind: MusicRequest.Kind?, artist: String?, pkg: String?): Intent =
    Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
        putExtra(SearchManager.QUERY, listOfNotNull(query, artist).joinToString(" "))
        when (kind) {
            MusicRequest.Kind.Song -> {
                putExtra(MediaStore.EXTRA_MEDIA_FOCUS, MediaStore.Audio.Media.ENTRY_CONTENT_TYPE)
                putExtra(MediaStore.EXTRA_MEDIA_TITLE, query)
                artist?.let { putExtra(MediaStore.EXTRA_MEDIA_ARTIST, it) }
            }
            MusicRequest.Kind.Artist -> {
                putExtra(MediaStore.EXTRA_MEDIA_FOCUS, MediaStore.Audio.Artists.ENTRY_CONTENT_TYPE)
                putExtra(MediaStore.EXTRA_MEDIA_ARTIST, artist ?: query)
            }
            MusicRequest.Kind.Album -> {
                putExtra(MediaStore.EXTRA_MEDIA_FOCUS, MediaStore.Audio.Albums.ENTRY_CONTENT_TYPE)
                putExtra(MediaStore.EXTRA_MEDIA_ALBUM, query)
                artist?.let { putExtra(MediaStore.EXTRA_MEDIA_ARTIST, it) }
            }
            MusicRequest.Kind.Playlist -> {
                putExtra(MediaStore.EXTRA_MEDIA_FOCUS, MediaStore.Audio.Playlists.ENTRY_CONTENT_TYPE)
                putExtra(MediaStore.EXTRA_MEDIA_PLAYLIST, query)
            }
            MusicRequest.Kind.Genre -> {
                putExtra(MediaStore.EXTRA_MEDIA_FOCUS, MediaStore.Audio.Genres.ENTRY_CONTENT_TYPE)
                putExtra(MediaStore.EXTRA_MEDIA_GENRE, query)
            }
            null -> {
                putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
                artist?.let { putExtra(MediaStore.EXTRA_MEDIA_ARTIST, it) }
            }
        }
        pkg?.let { setPackage(it) }
    }

/** Spotify's own search page, for "search" or when its play-from-search isn't taken. */
internal fun spotifySearch(query: String): Intent =
    Intent(Intent.ACTION_VIEW, Uri.parse("spotify:search:" + Uri.encode(query))).setPackage(SPOTIFY_PACKAGE)

