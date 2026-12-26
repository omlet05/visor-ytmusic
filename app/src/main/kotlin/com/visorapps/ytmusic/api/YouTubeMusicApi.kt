package com.visorapps.ytmusic.api

import android.content.Context
import android.text.Html
import com.visorapps.ytmusic.R
import com.visorapps.ytmusic.auth.GoogleOAuthManager
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.Normalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json

/**
 * YouTube Data API v3 client tailored for YouTube Music playback and personal library access.
 * Automatically prefers Google OAuth (`Authorization: Bearer`) and falls back to `X-Goog-Api-Key`
 * for public endpoints when signed out.
 */
class YouTubeMusicApi(
    private val appContext: Context,
    private val oauthManager: GoogleOAuthManager,
) {
    private val json = Json { ignoreUnknownKeys = true }

    private sealed interface AuthHeader {
        data class Bearer(val token: String) : AuthHeader
        data class ApiKey(val key: String) : AuthHeader
    }

    /** Returns the signed-in user's YouTube channel title (requires OAuth). */
    suspend fun getMyChannelTitle(): String? {
        val response = getJson(
            path = "/channels",
            query = mapOf("part" to "snippet", "mine" to "true"),
            serializer = YtChannelsResponse.serializer(),
            requireOAuth = true,
        )
        return response.items.firstOrNull()?.snippet?.title?.let(::unescapeHtml)?.takeIf { it.isNotBlank() }
    }

    /**
     * Searches YouTube for music tracks matching [query].
     * Prefers `videoCategoryId=10` (Music) and falls back to an unfiltered video search when empty.
     */
    suspend fun searchTracks(query: String, maxResults: Int = 5): List<TrackResult> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        val limit = maxResults.coerceIn(1, 25).toString()

        val musicItems = runSearchVideos(trimmed, limit, musicCategoryOnly = true)
        val effectiveItems = musicItems.ifEmpty {
            runSearchVideos(trimmed, limit, musicCategoryOnly = false)
        }

        return effectiveItems.mapNotNull { item ->
            val videoId = item.id.videoId?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val title = unescapeHtml(item.snippet.title)
            val channel = unescapeHtml(item.snippet.channelTitle)
            TrackResult(
                videoId = videoId,
                title = title,
                channelTitle = channel,
                watchUrl = "https://music.youtube.com/watch?v=$videoId",
            )
        }
    }

    /** Returns the signed-in user's personal YouTube / YouTube Music playlists (up to 100). */
    suspend fun getMyPlaylists(): List<PlaylistInfo> {
        val results = mutableListOf<PlaylistInfo>()
        var pageToken: String? = null
        var pagesFetched = 0

        while (pagesFetched < MAX_PLAYLIST_PAGES) {
            val currentPageToken = pageToken
            val params = buildMap {
                put("part", "snippet,contentDetails")
                put("mine", "true")
                put("maxResults", "50")
                if (!currentPageToken.isNullOrBlank()) put("pageToken", currentPageToken)
            }
            val response = getJson(
                path = "/playlists",
                query = params,
                serializer = YtPlaylistsResponse.serializer(),
                requireOAuth = true,
            )
            response.items.forEach { item ->
                if (item.id.isNotBlank()) {
                    results += PlaylistInfo(
                        id = item.id,
                        title = unescapeHtml(item.snippet.title),
                        itemCount = item.contentDetails?.itemCount,
                        isPersonal = true,
                        channelTitle = unescapeHtml(item.snippet.channelTitle),
                    )
                }
            }
            pageToken = response.nextPageToken
            pagesFetched++
            if (pageToken.isNullOrBlank()) break
        }
        return results
    }

    /**
     * Resolves a playlist by name:
     * 1. Recognizes built-in Liked Music aliases (English & French) -> playlist ID `LL`.
     * 2. Performs fuzzy, accent-insensitive matching against the wearer's personal playlists (when signed in).
     * 3. Falls back to public YouTube playlist search (`type=playlist`).
     */
    suspend fun findPlaylistByName(name: String): PlaylistInfo? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null
        val normalizedQuery = normalizeText(trimmed)

        if (isLikedMusicAlias(normalizedQuery)) {
            return PlaylistInfo(
                id = LIKED_MUSIC_PLAYLIST_ID,
                title = appContext.getString(R.string.btn_test_liked).removePrefix("Play ").removePrefix("Lire "),
                itemCount = null,
                isPersonal = true,
            )
        }

        if (oauthManager.isSignedIn()) {
            val personal = runCatching { getMyPlaylists() }.getOrDefault(emptyList())
            val bestPersonal = findBestFuzzyPlaylist(normalizedQuery, personal)
            if (bestPersonal != null) return bestPersonal
        }

        val publicResponse = getJson(
            path = "/search",
            query = mapOf(
                "part" to "snippet",
                "type" to "playlist",
                "maxResults" to "5",
                "q" to trimmed,
            ),
            serializer = YtSearchResponse.serializer(),
            requireOAuth = false,
        )
        val firstPublic = publicResponse.items.firstOrNull { !it.id.playlistId.isNullOrBlank() }
            ?: return null
        val playlistId = firstPublic.id.playlistId ?: return null
        return PlaylistInfo(
            id = playlistId,
            title = unescapeHtml(firstPublic.snippet.title),
            itemCount = null,
            isPersonal = false,
            channelTitle = unescapeHtml(firstPublic.snippet.channelTitle),
        )
    }

    /** Fetches tracks from the wearer's Liked Music (`LL`) playlist (requires OAuth). */
    suspend fun getLikedTracks(limit: Int = 20): List<TrackResult> =
        getPlaylistTracks(
            playlistId = LIKED_MUSIC_PLAYLIST_ID,
            limit = limit,
            requireOAuth = true,
        )

    /** Fetches the first playable track in [playlistId] so playback starts immediately with `&list=`. */
    suspend fun getPlaylistFirstTrack(playlistId: String, requireOAuth: Boolean = false): TrackResult? =
        getPlaylistTracks(
            playlistId = playlistId,
            limit = 5,
            requireOAuth = requireOAuth,
        ).firstOrNull()

    suspend fun getPlaylistTracks(
        playlistId: String,
        limit: Int = 20,
        requireOAuth: Boolean = false,
    ): List<TrackResult> {
        val response = getJson(
            path = "/playlistItems",
            query = mapOf(
                "part" to "snippet",
                "playlistId" to playlistId,
                "maxResults" to limit.coerceIn(1, 50).toString(),
            ),
            serializer = YtPlaylistItemsResponse.serializer(),
            requireOAuth = requireOAuth,
        )
        return response.items.mapNotNull { entry ->
            val videoId = entry.snippet.resourceId?.videoId?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val title = unescapeHtml(entry.snippet.title)
            if (title.equals("Deleted video", ignoreCase = true) ||
                title.equals("Private video", ignoreCase = true)
            ) {
                return@mapNotNull null
            }
            val channel = unescapeHtml(
                entry.snippet.videoOwnerChannelTitle ?: entry.snippet.channelTitle.orEmpty(),
            )
            TrackResult(
                videoId = videoId,
                title = title,
                channelTitle = channel,
                watchUrl = "https://music.youtube.com/watch?v=$videoId&list=$playlistId",
                playlistId = playlistId,
            )
        }
    }

    private suspend fun runSearchVideos(
        query: String,
        maxResults: String,
        musicCategoryOnly: Boolean,
    ): List<YtSearchItem> {
        val params = buildMap {
            put("part", "snippet")
            put("type", "video")
            put("maxResults", maxResults)
            put("q", query)
            if (musicCategoryOnly) put("videoCategoryId", MUSIC_CATEGORY_ID)
        }
        return getJson(
            path = "/search",
            query = params,
            serializer = YtSearchResponse.serializer(),
            requireOAuth = false,
        ).items
    }

    private suspend fun resolveAuth(requireOAuth: Boolean): AuthHeader {
        val accessToken = try {
            oauthManager.getValidAccessToken()
        } catch (e: IOException) {
            throw YouTubeApiException.NetworkFailure(e.message ?: "OAuth refresh failed", e)
        }

        if (!accessToken.isNullOrBlank()) {
            return AuthHeader.Bearer(accessToken)
        }
        if (requireOAuth) {
            throw YouTubeApiException.OAuthRequired(appContext.getString(R.string.err_oauth_required))
        }
        val apiKey = oauthManager.getSavedApiKey()
        if (!apiKey.isNullOrBlank()) {
            return AuthHeader.ApiKey(apiKey)
        }
        throw YouTubeApiException.NotConfigured(appContext.getString(R.string.err_not_configured))
    }

    private suspend fun <T> getJson(
        path: String,
        query: Map<String, String>,
        serializer: KSerializer<T>,
        requireOAuth: Boolean,
    ): T {
        val auth = resolveAuth(requireOAuth)
        return withContext(Dispatchers.IO) {
            val encodedQuery = query.entries.joinToString("&") { (k, v) ->
                "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
            }
            val url = URL("$BASE_URL$path?$encodedQuery")
            val connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Accept", "application/json")
                when (auth) {
                    is AuthHeader.Bearer -> setRequestProperty("Authorization", "Bearer ${auth.token}")
                    is AuthHeader.ApiKey -> setRequestProperty("X-Goog-Api-Key", auth.key)
                }
            }

            try {
                val status = connection.responseCode
                val stream = if (status in 200..299) connection.inputStream else connection.errorStream
                val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                if (status !in 200..299) {
                    val apiMessage = runCatching {
                        json.decodeFromString(YtErrorEnvelope.serializer(), body).error?.message
                    }.getOrNull()
                    throw YouTubeApiException.HttpFailure(
                        statusCode = status,
                        message = apiMessage?.let(::unescapeHtml) ?: "YouTube API HTTP $status",
                    )
                }
                json.decodeFromString(serializer, body)
            } catch (e: YouTubeApiException) {
                throw e
            } catch (e: IOException) {
                throw YouTubeApiException.NetworkFailure(e.message ?: "Network error", e)
            } finally {
                connection.disconnect()
            }
        }
    }

    private fun findBestFuzzyPlaylist(
        normalizedQuery: String,
        playlists: List<PlaylistInfo>,
    ): PlaylistInfo? {
        if (playlists.isEmpty()) return null
        val queryTokens = normalizedQuery.split(' ').filter { it.isNotBlank() }.toSet()

        var bestPlaylist: PlaylistInfo? = null
        var bestScore = 0.0

        for (playlist in playlists) {
            val candidate = normalizeText(playlist.title)
            if (candidate.isEmpty()) continue

            val score = when {
                candidate == normalizedQuery -> 1.0
                candidate.startsWith(normalizedQuery) -> 0.90
                candidate.contains(normalizedQuery) -> 0.82
                normalizedQuery.contains(candidate) && candidate.length >= 3 -> 0.76
                else -> {
                    val candidateTokens = candidate.split(' ').filter { it.isNotBlank() }.toSet()
                    val overlap = if (queryTokens.isNotEmpty() && candidateTokens.isNotEmpty()) {
                        val common = queryTokens.intersect(candidateTokens).size.toDouble()
                        common / maxOf(queryTokens.size, candidateTokens.size).toDouble()
                    } else {
                        0.0
                    }
                    val editSimilarity = levenshteinSimilarity(normalizedQuery, candidate)
                    maxOf(overlap, editSimilarity)
                }
            }

            if (score > bestScore) {
                bestScore = score
                bestPlaylist = playlist
            }
        }

        return if (bestScore >= FUZZY_THRESHOLD) bestPlaylist else null
    }

    private fun isLikedMusicAlias(normalized: String): Boolean =
        normalized in LIKED_ALIASES

    private fun normalizeText(raw: String): String {
        val decomposed = Normalizer.normalize(raw, Normalizer.Form.NFD)
        val withoutDiacritics = COMBINING_MARKS.replace(decomposed, "")
        return NON_ALNUM_REGEX.replace(withoutDiacritics.lowercase(), " ")
            .trim()
            .replace(MULTI_SPACE_REGEX, " ")
    }

    private fun levenshteinSimilarity(a: String, b: String): Double {
        if (a == b) return 1.0
        val maxLen = maxOf(a.length, b.length)
        if (maxLen == 0) return 1.0
        val prev = IntArray(b.length + 1) { it }
        val curr = IntArray(b.length + 1)
        for (i in 1..a.length) {
            curr[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = minOf(
                    curr[j - 1] + 1,
                    prev[j] + 1,
                    prev[j - 1] + cost,
                )
            }
            System.arraycopy(curr, 0, prev, 0, curr.size)
        }
        return 1.0 - (prev[b.length].toDouble() / maxLen.toDouble())
    }

    private fun unescapeHtml(raw: String): String {
        if (raw.isEmpty()) return ""
        return Html.fromHtml(raw, Html.FROM_HTML_MODE_LEGACY).toString().trim()
    }

    companion object {
        const val LIKED_MUSIC_PLAYLIST_ID = "LL"
        private const val BASE_URL = "https://www.googleapis.com/youtube/v3"
        private const val MUSIC_CATEGORY_ID = "10"
        private const val MAX_PLAYLIST_PAGES = 2
        private const val CONNECT_TIMEOUT_MS = 10_000
        private const val READ_TIMEOUT_MS = 15_000
        private const val FUZZY_THRESHOLD = 0.55

        private val COMBINING_MARKS = Regex("\\p{InCombiningDiacriticalMarks}+")
        private val NON_ALNUM_REGEX = Regex("[^a-z0-9\\s]+")
        private val MULTI_SPACE_REGEX = Regex("\\s+")

        private val LIKED_ALIASES = setOf(
            "liked music",
            "liked songs",
            "liked",
            "my likes",
            "likes",
            "favorites",
            "favourites",
            "titres likes",
            "mes titres likes",
            "musiques aimees",
            "mes musiques aimees",
            "j aime",
            "jaime",
            "mes j aime",
            "mes likes",
            "favoris",
            "mes favoris",
        )
    }
}
