package com.visorapps.ytmusic.domain

import android.content.Context
import androidx.core.content.edit
import com.visorapps.ytmusic.auth.RedirectMode
import com.visorapps.ytmusic.player.PreferredPlayer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Non-sensitive user preferences persisted in plain SharedPreferences.
 * All tokens, API keys, and OAuth secrets live exclusively in SecretStore.
 */
class AppPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _preferredPlayer = MutableStateFlow(
        PreferredPlayer.fromStored(prefs.getString(KEY_PREFERRED_PLAYER, null)),
    )
    val preferredPlayer: StateFlow<PreferredPlayer> = _preferredPlayer.asStateFlow()

    private val _redirectMode = MutableStateFlow(
        RedirectMode.fromStored(prefs.getString(KEY_REDIRECT_MODE, null)),
    )
    val redirectMode: StateFlow<RedirectMode> = _redirectMode.asStateFlow()

    private val _channelTitle = MutableStateFlow(prefs.getString(KEY_CHANNEL_TITLE, null))
    val channelTitle: StateFlow<String?> = _channelTitle.asStateFlow()

    fun setPreferredPlayer(player: PreferredPlayer) {
        prefs.edit { putString(KEY_PREFERRED_PLAYER, player.name) }
        _preferredPlayer.value = player
    }

    fun setRedirectMode(mode: RedirectMode) {
        prefs.edit { putString(KEY_REDIRECT_MODE, mode.name) }
        _redirectMode.value = mode
    }

    fun setChannelTitle(title: String?) {
        prefs.edit {
            if (title.isNullOrBlank()) remove(KEY_CHANNEL_TITLE) else putString(KEY_CHANNEL_TITLE, title)
        }
        _channelTitle.value = title?.takeIf { it.isNotBlank() }
    }

    private companion object {
        const val PREFS_NAME = "visor_ytmusic_prefs"
        const val KEY_PREFERRED_PLAYER = "preferred_player"
        const val KEY_REDIRECT_MODE = "oauth_redirect_mode"
        const val KEY_CHANNEL_TITLE = "channel_title"
    }
}
