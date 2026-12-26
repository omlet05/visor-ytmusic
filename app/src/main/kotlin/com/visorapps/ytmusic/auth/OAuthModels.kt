package com.visorapps.ytmusic.auth

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

enum class RedirectMode {
    DESKTOP_LOOPBACK,
    ANDROID_CUSTOM_URI;

    companion object {
        fun fromStored(value: String?): RedirectMode =
            entries.firstOrNull { it.name == value } ?: DESKTOP_LOOPBACK
    }
}

sealed interface OAuthAccountState {
    data object SignedOut : OAuthAccountState
    data object Authorizing : OAuthAccountState
    data class SignedIn(val channelTitle: String? = null) : OAuthAccountState
    data class Error(val message: String) : OAuthAccountState
}

@Serializable
internal data class OAuthTokenResponse(
    @SerialName("access_token") val accessToken: String? = null,
    @SerialName("expires_in") val expiresInSeconds: Long? = null,
    @SerialName("refresh_token") val refreshToken: String? = null,
    @SerialName("scope") val scope: String? = null,
    @SerialName("token_type") val tokenType: String? = null,
    @SerialName("error") val error: String? = null,
    @SerialName("error_description") val errorDescription: String? = null,
)
