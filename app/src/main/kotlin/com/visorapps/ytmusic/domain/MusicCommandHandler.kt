package com.visorapps.ytmusic.domain

import android.content.Context
import com.macedonga.visor.kit.protocol.ToolCall
import com.macedonga.visor.kit.protocol.ToolSpec
import com.visorapps.ytmusic.R
import com.visorapps.ytmusic.api.PlaylistInfo
import com.visorapps.ytmusic.api.YouTubeApiException
import com.visorapps.ytmusic.api.YouTubeMusicApi
import com.visorapps.ytmusic.player.LaunchOutcome
import com.visorapps.ytmusic.player.LaunchStatus
import com.visorapps.ytmusic.player.YouTubeMusicLauncher
import java.text.Normalizer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

data class CommandExecutionResult(
    val message: String,
    val isError: Boolean = false,
)

/**
 * Shared domain engine executing YouTube Music commands for Visor Assistant tools,
 * Visor Voice requests, VoiceLaunchActivity, and in-app quick tests.
 */
class MusicCommandHandler(
    private val appContext: Context,
    private val api: YouTubeMusicApi,
    private val launcher: YouTubeMusicLauncher,
    private val logStore: ActivityLogStore,
) {

    suspend fun handleToolCall(call: ToolCall): CommandExecutionResult {
        val args = call.arguments as? JsonObject
        logStore.record("Assistant", "Tool called: ${call.tool}", LogSeverity.INFO)

        return try {
            when (call.tool) {
                TOOL_PLAY_TRACK -> {
                    val query = args?.get("query")?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    if (query.isEmpty()) {
                        CommandExecutionResult("Missing required argument: query.", isError = true)
                    } else {
                        playTrack(query = query, fromBackground = true)
                    }
                }

                TOOL_LIST_PLAYLISTS -> listPersonalPlaylistsSummary()

                TOOL_PLAY_PLAYLIST -> {
                    val name = args?.get("name")?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    if (name.isEmpty()) {
                        CommandExecutionResult("Missing required argument: name.", isError = true)
                    } else {
                        playPlaylistByName(name = name, fromBackground = true)
                    }
                }

                TOOL_PLAY_LIKED -> {
                    val shuffle = args?.get("shuffle")?.jsonPrimitive?.booleanOrNull ?: false
                    playLikedMusic(shuffle = shuffle, fromBackground = true)
                }

                else -> CommandExecutionResult("Unknown tool: ${call.tool}", isError = true)
            }
        } catch (e: YouTubeApiException) {
            logStore.record("API", e.message ?: "YouTube API error", LogSeverity.ERROR)
            CommandExecutionResult(e.message ?: "YouTube API error", isError = true)
        } catch (e: Exception) {
            logStore.record("Assistant", "Tool ${call.tool} failed: ${e.message}", LogSeverity.ERROR)
            CommandExecutionResult(e.message ?: "Unexpected error", isError = true)
        }
    }

    suspend fun handleVoiceText(rawText: String, fromBackground: Boolean): CommandExecutionResult {
        logStore.record("Voice", "Heard: $rawText", LogSeverity.INFO)
        val normalized = normalize(rawText)

        return try {
            when {
                isListPlaylistsIntent(normalized) -> listPersonalPlaylistsSummary()

                isLikedMusicIntent(normalized) -> {
                    val shuffle = SHUFFLE_KEYWORDS.any { normalized.contains(it) }
                    playLikedMusic(shuffle = shuffle, fromBackground = fromBackground)
                }

                extractPlaylistQuery(rawText, normalized) != null -> {
                    val playlistName = extractPlaylistQuery(rawText, normalized)!!
                    playPlaylistByName(name = playlistName, fromBackground = fromBackground)
                }

                else -> {
                    val trackQuery = extractTrackQuery(rawText)
                    if (trackQuery.isBlank()) {
                        CommandExecutionResult(appContext.getString(R.string.msg_voice_help))
                    } else {
                        playTrack(query = trackQuery, fromBackground = fromBackground)
                    }
                }
            }
        } catch (e: YouTubeApiException) {
            logStore.record("Voice", e.message ?: "API error", LogSeverity.ERROR)
            CommandExecutionResult(e.message ?: "YouTube API error", isError = true)
        } catch (e: Exception) {
            logStore.record("Voice", "Voice command error: ${e.message}", LogSeverity.ERROR)
            CommandExecutionResult(e.message ?: "Unexpected error", isError = true)
        }
    }

    suspend fun playTrack(query: String, fromBackground: Boolean): CommandExecutionResult {
        val tracks = api.searchTracks(query = query, maxResults = 5)
        val track = tracks.firstOrNull()
            ?: return CommandExecutionResult(
                appContext.getString(R.string.err_no_tracks_found, query),
                isError = true,
            )

        val artist = track.channelTitle.ifBlank { "YouTube Music" }
        val outcome = launcher.launch(
            url = track.watchUrl,
            label = "${track.title} — $artist",
            fromBackground = fromBackground,
        )
        return formatTrackOutcome(track.title, artist, outcome)
    }

    suspend fun listPersonalPlaylistsSummary(): CommandExecutionResult {
        val playlists = api.getMyPlaylists()
        if (playlists.isEmpty()) {
            return CommandExecutionResult(appContext.getString(R.string.err_no_playlists_in_account))
        }
        val summary = playlists.take(20).joinToString(", ") { playlist ->
            val count = playlist.itemCount
            if (count != null) "${playlist.title} ($count)" else playlist.title
        }
        logStore.record("Library", "Listed ${playlists.size} personal playlists", LogSeverity.SUCCESS)
        return CommandExecutionResult(
            appContext.getString(R.string.msg_playlists_summary, playlists.size, summary),
        )
    }

    suspend fun playPlaylistByName(name: String, fromBackground: Boolean): CommandExecutionResult {
        val playlist = api.findPlaylistByName(name)
            ?: return CommandExecutionResult(
                appContext.getString(R.string.err_no_playlist_found, name),
                isError = true,
            )
        if (playlist.id == YouTubeMusicApi.LIKED_MUSIC_PLAYLIST_ID) {
            return playLikedMusic(shuffle = false, fromBackground = fromBackground)
        }
        return playPlaylist(playlist = playlist, fromBackground = fromBackground)
    }

    suspend fun playPlaylist(playlist: PlaylistInfo, fromBackground: Boolean): CommandExecutionResult {
        val firstTrack = runCatching {
            api.getPlaylistFirstTrack(playlistId = playlist.id, requireOAuth = playlist.isPersonal)
        }.getOrNull()

        val targetUrl = firstTrack?.watchUrl ?: playlist.playlistUrl
        val label = if (firstTrack != null) "${playlist.title} — ${firstTrack.title}" else playlist.title
        val outcome = launcher.launch(url = targetUrl, label = label, fromBackground = fromBackground)

        return when (outcome.status) {
            LaunchStatus.LAUNCHED -> {
                val msg = if (firstTrack != null) {
                    appContext.getString(
                        R.string.msg_playing_playlist_track,
                        playlist.title,
                        firstTrack.title,
                        outcome.playerDisplayName,
                    )
                } else {
                    appContext.getString(R.string.msg_playing_playlist, playlist.title, outcome.playerDisplayName)
                }
                CommandExecutionResult(msg)
            }
            LaunchStatus.NOTIFICATION_FALLBACK -> CommandExecutionResult(
                appContext.getString(R.string.msg_playing_playlist_notif, playlist.title),
            )
            LaunchStatus.FAILED -> CommandExecutionResult(
                appContext.getString(R.string.err_launch_failed),
                isError = true,
            )
        }
    }

    suspend fun playLikedMusic(shuffle: Boolean, fromBackground: Boolean): CommandExecutionResult {
        val likedTracks = runCatching {
            api.getLikedTracks(limit = if (shuffle) 25 else 5)
        }.getOrElse { err ->
            if (err is YouTubeApiException.OAuthRequired) {
                // Still allow direct deep link to Liked Music playlist even without OAuth!
                emptyList()
            } else {
                throw err
            }
        }

        val chosenTrack = when {
            likedTracks.isEmpty() -> null
            shuffle -> likedTracks.random()
            else -> likedTracks.first()
        }

        val targetUrl = when {
            chosenTrack != null -> {
                if (shuffle) "${chosenTrack.watchUrl}&shuffle=1" else chosenTrack.watchUrl
            }
            else -> "https://music.youtube.com/playlist?list=${YouTubeMusicApi.LIKED_MUSIC_PLAYLIST_ID}"
        }

        val label = chosenTrack?.let { "${it.title} — ${it.channelTitle}" }
            ?: appContext.getString(R.string.btn_test_liked)
        val outcome = launcher.launch(url = targetUrl, label = label, fromBackground = fromBackground)

        return when (outcome.status) {
            LaunchStatus.LAUNCHED -> {
                val msg = if (chosenTrack != null) {
                    appContext.getString(
                        R.string.msg_playing_liked_track,
                        chosenTrack.title,
                        outcome.playerDisplayName,
                    )
                } else {
                    appContext.getString(R.string.msg_playing_liked, outcome.playerDisplayName)
                }
                CommandExecutionResult(msg)
            }
            LaunchStatus.NOTIFICATION_FALLBACK -> CommandExecutionResult(
                appContext.getString(R.string.msg_playing_liked_notif),
            )
            LaunchStatus.FAILED -> CommandExecutionResult(
                appContext.getString(R.string.err_launch_failed),
                isError = true,
            )
        }
    }

    private fun formatTrackOutcome(
        title: String,
        artist: String,
        outcome: LaunchOutcome,
    ): CommandExecutionResult = when (outcome.status) {
        LaunchStatus.LAUNCHED -> CommandExecutionResult(
            appContext.getString(R.string.msg_playing_track, title, artist, outcome.playerDisplayName),
        )
        LaunchStatus.NOTIFICATION_FALLBACK -> CommandExecutionResult(
            appContext.getString(R.string.msg_playing_track_notif, title, artist),
        )
        LaunchStatus.FAILED -> CommandExecutionResult(
            appContext.getString(R.string.err_launch_failed),
            isError = true,
        )
    }

    private fun isListPlaylistsIntent(normalized: String): Boolean {
        val mentionsPlaylists = normalized.contains("mes playlists") ||
            normalized.contains("my playlists") ||
            normalized.contains("liste playlists") ||
            normalized.contains("list playlists") ||
            normalized.contains("quelles playlists") ||
            normalized.contains("what playlists")
        val hasPlayVerb = normalized.contains("play playlist") ||
            normalized.contains("joue la playlist") ||
            normalized.contains("lance la playlist") ||
            normalized.contains("mets la playlist")
        return mentionsPlaylists && !hasPlayVerb
    }

    private fun isLikedMusicIntent(normalized: String): Boolean =
        normalized.contains("titres likes") ||
            normalized.contains("liked music") ||
            normalized.contains("liked songs") ||
            normalized.contains("mes likes") ||
            normalized.contains("my likes") ||
            normalized.contains("musiques aimees")

    private fun extractPlaylistQuery(rawText: String, normalized: String): String? {
        if (!normalized.contains("playlist")) return null
        val regex = Regex("(?i).*?\\bplaylist\\b\\s*(?:nomm[ée]e|appel[ée]e|named|called)?\\s*(.+)$")
        val match = regex.find(rawText)?.groupValues?.getOrNull(1) ?: return null
        val cleaned = stripTrailingPlatform(match).trim(' ', '.', '?', '!', '"', '\'', '«', '»')
        return cleaned.takeIf { it.isNotBlank() }
    }

    private fun extractTrackQuery(rawText: String): String {
        var cleaned = rawText.trim()
        cleaned = LEADING_TRIGGERS.replace(cleaned, "")
        cleaned = stripTrailingPlatform(cleaned)
        cleaned = LEADING_PLAY_VERBS.replace(cleaned, "")
        return cleaned.trim(' ', '.', '?', '!', '"', '\'', '«', '»')
    }

    private fun stripTrailingPlatform(text: String): String =
        TRAILING_PLATFORM.replace(text, "").trim()

    private fun normalize(raw: String): String {
        val decomposed = Normalizer.normalize(raw, Normalizer.Form.NFD)
        return COMBINING_MARKS.replace(decomposed, "").lowercase().trim()
    }

    companion object {
        const val TOOL_PLAY_TRACK = "ytm_play_track"
        const val TOOL_LIST_PLAYLISTS = "ytm_list_playlists"
        const val TOOL_PLAY_PLAYLIST = "ytm_play_playlist"
        const val TOOL_PLAY_LIKED = "ytm_play_liked"

        val VOICE_PHRASES: List<String> = listOf(
            "youtube music",
            "yt music",
            "mes playlists",
            "titres likés",
            "liked music",
            "my playlists",
        )

        val TOOL_SPECS: List<ToolSpec> = listOf(
            ToolSpec {
                name = TOOL_PLAY_TRACK
                description = "Searches YouTube Music for a song, artist, or album and starts playing it immediately."
                schema = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {
                        putJsonObject("query") {
                            put("type", "string")
                            put("description", "Song title, artist, album, or search query to play on YouTube Music.")
                        }
                    }
                    put("required", JsonArray(listOf(JsonPrimitive("query"))))
                }
            },
            ToolSpec {
                name = TOOL_LIST_PLAYLISTS
                description = "Lists the wearer's personal YouTube Music playlists with their names and track counts."
            },
            ToolSpec {
                name = TOOL_PLAY_PLAYLIST
                description = "Finds a personal or public YouTube Music playlist by name and starts playing it immediately."
                schema = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {
                        putJsonObject("name") {
                            put("type", "string")
                            put("description", "Name of the playlist to find and play (supports personal playlists and Liked Music).")
                        }
                    }
                    put("required", JsonArray(listOf(JsonPrimitive("name"))))
                }
            },
            ToolSpec {
                name = TOOL_PLAY_LIKED
                description = "Starts playing the wearer's Liked Music (LL) playlist on YouTube Music."
                schema = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {
                        putJsonObject("shuffle") {
                            put("type", "boolean")
                            put("description", "Optional. Set true to start on a random liked track in shuffle mode.")
                        }
                    }
                }
            },
        )

        private val COMBINING_MARKS = Regex("\\p{InCombiningDiacriticalMarks}+")
        private val SHUFFLE_KEYWORDS = listOf("shuffle", "aleatoire", "melange", "random", "au hasard")
        private val LEADING_TRIGGERS = Regex(
            "(?i)^(?:hey\\s+meta[,\\s]*|ok\\s+meta[,\\s]*)?(?:demande\\s+[àa]\\s+|ask\\s+)?(?:youtube\\s+music|yt\\s+music)(?:\\s+de|\\s+to)?\\s*",
        )
        private val TRAILING_PLATFORM = Regex(
            "(?i)\\s*(?:sur|on|dans|in|avec|with)?\\s*(?:youtube\\s+music|yt\\s+music)[.?!\\s]*$",
        )
        private val LEADING_PLAY_VERBS = Regex(
            "(?i)^(?:play|joue|jouer|lance|lancer|mets|mettre|[ée]coute|[ée]couter)\\s+(?:la\\s+chanson\\s+|le\\s+titre\\s+|la\\s+musique\\s+|the\\s+song\\s+)?",
        )
    }
}
