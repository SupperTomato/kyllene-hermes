package dev.hermeskotlin.android.phone

import android.content.Context
import android.content.Intent
import dev.hermeskotlin.android.R
import dev.hermeskotlin.core.phone.MusicRequest
import dev.hermeskotlin.core.phone.PhoneTool
import dev.hermeskotlin.core.phone.PhoneToolException
import dev.hermeskotlin.core.phone.parseMusicArgs
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * `phone_music`: asks the music app to play a song, an artist, an album, a playlist or a genre (Android's
 * play-from-search, which Spotify and most players take), opens Spotify's search, or presses pause, play, next or
 * previous for whatever plays now. Starting something is asked first while approval is on; a key press isn't, as the
 * user hears it and can press it back. Android says nothing back, so playback is only ever "requested".
 */
internal class MusicTool(private val context: Context, private val confirmations: PhoneConfirmations) {

    suspend fun run(args: JsonObject): JsonObject {
        val request = parseMusicArgs(args)
        mediaKeyFor(request.action)?.let { key ->
            pressMediaKey(context, key)
            return buildJsonObject {
                put("action", request.action.wire)
                put("note", "The key went to the app playing now, if one is.")
            }
        }
        val query = request.query!!
        val spotify = request.spotify || request.action == MusicRequest.Action.Search && context.hasApp(SPOTIFY_PACKAGE)
        if (request.spotify && !context.hasApp(SPOTIFY_PACKAGE)) throw PhoneToolException("Spotify isn't installed on the phone.")
        val (intent, how) = when {
            request.action == MusicRequest.Action.Search && spotify -> spotifySearch(query) to "spotify_search"
            // Without Spotify, Android's search for music is the play-from-search: the app shows or plays what it finds.
            else -> playFromSearch(query, request.kind, request.artist, if (spotify) SPOTIFY_PACKAGE else null) to "play_from_search"
        }
        if (intent.resolveActivity(context.packageManager) == null) {
            throw PhoneToolException(if (spotify) "Spotify didn't take the request." else "The phone has no music app that plays from a search.")
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val what = listOfNotNull(query, request.artist).joinToString(" · ")
        val question = if (request.action == MusicRequest.Action.Search) {
            confirmations.text(R.string.pt2_music_search_question, what)
        } else {
            confirmations.text(R.string.pt2_music_play_question, what)
        }
        confirmations.confirm(PhoneTool.Music, question, confirmations.text(R.string.pt2_music_title), needsActivity = true) { from ->
            from.startActivity(intent)
        }
        return buildJsonObject {
            put("action", request.action.wire)
            put("query", query)
            request.kind?.let { put("kind", it.wire) }
            request.artist?.let { put("artist", it) }
            put("app", if (spotify) "spotify" else "default")
            put("how", how)
            put("playback", "requested")
            put("note", "Android doesn't say whether it started playing; ask the user if it matters.")
        }
    }
}
