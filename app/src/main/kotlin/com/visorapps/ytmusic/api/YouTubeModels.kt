package com.visorapps.ytmusic.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

data class TrackResult(
    val videoId: String,
    val title: String,
    val channelTitle: String,
    val watchUrl: String,
    val playlistId: String? = null,
)

data class PlaylistInfo(
    val id: String,
    val title: String,
    val itemCount: Int?,
    val isPersonal: Boolean,
    val channelTitle: String = "",
) {
    val playlistUrl: String
        get() = "https://music.youtube.com/playlist?list=$id"
}

sealed class YouTubeApiException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class NotConfigured(message: String) : YouTubeApiException(message)
    class OAuthRequired(message: String) : YouTubeApiException(message)
    class HttpFailure(val statusCode: Int, message: String) : YouTubeApiException(message)
    class NetworkFailure(message: String, cause: Throwable? = null) : YouTubeApiException(message, cause)
}

@Serializable
internal data class YtSearchResponse(
    val items: List<YtSearchItem> = emptyList(),
)

@Serializable
internal data class YtSearchItem(
    val id: YtSearchId = YtSearchId(),
    val snippet: YtSnippet = YtSnippet(),
)

@Serializable
internal data class YtSearchId(
    val videoId: String? = null,
    val playlistId: String? = null,
)

@Serializable
internal data class YtPlaylistsResponse(
    val items: List<YtPlaylistItem> = emptyList(),
    val nextPageToken: String? = null,
)

@Serializable
internal data class YtPlaylistItem(
    val id: String = "",
    val snippet: YtSnippet = YtSnippet(),
    val contentDetails: YtContentDetails? = null,
)

@Serializable
internal data class YtContentDetails(
    val itemCount: Int? = null,
)

@Serializable
internal data class YtPlaylistItemsResponse(
    val items: List<YtPlaylistEntry> = emptyList(),
)

@Serializable
internal data class YtPlaylistEntry(
    val snippet: YtPlaylistEntrySnippet = YtPlaylistEntrySnippet(),
)

@Serializable
internal data class YtPlaylistEntrySnippet(
    val title: String = "",
    val videoOwnerChannelTitle: String? = null,
    val channelTitle: String? = null,
    val resourceId: YtResourceId? = null,
)

@Serializable
internal data class YtResourceId(
    val videoId: String? = null,
)

@Serializable
internal data class YtChannelsResponse(
    val items: List<YtChannelItem> = emptyList(),
)

@Serializable
internal data class YtChannelItem(
    val snippet: YtSnippet = YtSnippet(),
)

@Serializable
internal data class YtSnippet(
    val title: String = "",
    val channelTitle: String = "",
)

@Serializable
internal data class YtErrorEnvelope(
    val error: YtErrorBody? = null,
)

@Serializable
internal data class YtErrorBody(
    val code: Int? = null,
    val message: String? = null,
    @SerialName("status") val status: String? = null,
)
