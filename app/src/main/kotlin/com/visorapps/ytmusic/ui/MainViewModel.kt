package com.visorapps.ytmusic.ui

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.macedonga.visor.kit.Visor
import com.macedonga.visor.kit.VisorState
import com.macedonga.visor.kit.protocol.Scope
import com.visorapps.ytmusic.VisorYtMusicApp
import com.visorapps.ytmusic.api.PlaylistInfo
import com.visorapps.ytmusic.api.YouTubeApiException
import com.visorapps.ytmusic.auth.OAuthAccountState
import com.visorapps.ytmusic.auth.RedirectMode
import com.visorapps.ytmusic.domain.ActivityLogEntry
import com.visorapps.ytmusic.domain.LogSeverity
import com.visorapps.ytmusic.player.PreferredPlayer
import com.visorapps.ytmusic.service.BridgeSnapshot
import com.visorapps.ytmusic.service.VisorBridgeService
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LibraryUiState(
    val playlists: List<PlaylistInfo> = emptyList(),
    val isLoadingPlaylists: Boolean = false,
    val isBusyAction: Boolean = false,
    val playlistsError: String? = null,
)

data class EnvironmentUiState(
    val visorInstalled: Boolean = false,
    val youtubeMusicInstalled: Boolean = false,
    val metrolistInstalled: Boolean = false,
    val savedClientId: String = "",
    val hasSavedClientSecret: Boolean = false,
)

class MainViewModel(
    private val app: VisorYtMusicApp,
) : ViewModel() {

    val bridgeSnapshot: StateFlow<BridgeSnapshot> = app.bridgeState.snapshot
    val accountState: StateFlow<OAuthAccountState> = app.oauthManager.accountState
    val hasApiKey: StateFlow<Boolean> = app.oauthManager.hasApiKey
    val preferredPlayer: StateFlow<PreferredPlayer> = app.preferences.preferredPlayer
    val redirectMode: StateFlow<RedirectMode> = app.preferences.redirectMode
    val logEntries: StateFlow<List<ActivityLogEntry>> = app.logStore.entries

    private val _libraryState = MutableStateFlow(LibraryUiState())
    val libraryState: StateFlow<LibraryUiState> = _libraryState.asStateFlow()

    private val _envState = MutableStateFlow(readEnvironment())
    val envState: StateFlow<EnvironmentUiState> = _envState.asStateFlow()

    private val _snackbarMessages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val snackbarMessages: SharedFlow<String> = _snackbarMessages.asSharedFlow()

    init {
        viewModelScope.launch {
            accountState.collect { state ->
                _envState.value = readEnvironment()
                if (state is OAuthAccountState.SignedIn) {
                    refreshPlaylistsInternal(silent = true)
                } else if (state is OAuthAccountState.SignedOut) {
                    _libraryState.update { it.copy(playlists = emptyList(), playlistsError = null) }
                }
            }
        }
    }

    fun refreshEnvironment() {
        _envState.value = readEnvironment()
    }

    fun startBridge() {
        VisorBridgeService.start(app)
    }

    fun stopBridge() {
        VisorBridgeService.stop(app)
    }

    fun onScopesResult(granted: Set<Scope>) {
        app.bridgeState.update { it.copy(grantedScopes = granted) }
        app.logStore.record(
            "Visor",
            "Scopes updated: ${granted.joinToString { it.id }.ifEmpty { "none" }}",
            LogSeverity.INFO,
        )
        if (bridgeSnapshot.value.serviceRunning) {
            VisorBridgeService.notifyScopesChanged(app)
        } else if (Visor.isInstalled(app)) {
            VisorBridgeService.start(app)
        }
    }

    fun refreshScopes() {
        if (bridgeSnapshot.value.serviceRunning) {
            VisorBridgeService.notifyScopesChanged(app)
        } else if (Visor.isInstalled(app)) {
            viewModelScope.launch {
                runCatching {
                    Visor.connect(app).use { visor ->
                        val scopes = (visor.state.value as? VisorState.Open)
                            ?.welcome
                            ?.granted
                            ?.toSet()
                            ?: visor.scopes()
                        app.bridgeState.update { it.copy(grantedScopes = scopes) }
                    }
                }
            }
        }
    }

    fun startGoogleSignIn(
        launcherContext: Context,
        clientId: String,
        clientSecretInput: String?,
        mode: RedirectMode,
    ) {
        app.oauthManager.startSignIn(
            launcherContext = launcherContext,
            clientId = clientId,
            clientSecretInput = clientSecretInput,
            mode = mode,
            clearClientSecret = mode == RedirectMode.ANDROID_CUSTOM_URI,
        )
        _envState.value = readEnvironment()
    }

    fun cancelGoogleSignIn() {
        app.oauthManager.cancelPendingSignIn()
    }

    fun signOut() {
        viewModelScope.launch {
            app.oauthManager.signOut()
            _libraryState.value = LibraryUiState()
            _envState.value = readEnvironment()
        }
    }

    fun saveApiKey(rawKey: String) {
        app.oauthManager.saveApiKey(rawKey)
    }

    fun clearApiKey() {
        app.oauthManager.clearApiKey()
    }

    fun setPreferredPlayer(player: PreferredPlayer) {
        app.preferences.setPreferredPlayer(player)
        app.logStore.record("Settings", "Preferred player: ${player.defaultDisplayName}", LogSeverity.INFO)
    }

    fun setRedirectMode(mode: RedirectMode) {
        app.preferences.setRedirectMode(mode)
    }

    fun refreshPlaylists() {
        viewModelScope.launch {
            refreshPlaylistsInternal(silent = false)
        }
    }

    fun playPlaylist(playlist: PlaylistInfo) {
        if (_libraryState.value.isBusyAction) return
        viewModelScope.launch {
            _libraryState.update { it.copy(isBusyAction = true) }
            try {
                val result = app.commandHandler.playPlaylist(playlist, fromBackground = false)
                _snackbarMessages.tryEmit(result.message)
            } finally {
                _libraryState.update { it.copy(isBusyAction = false) }
            }
        }
    }

    fun playLikedMusic(shuffle: Boolean) {
        if (_libraryState.value.isBusyAction) return
        viewModelScope.launch {
            _libraryState.update { it.copy(isBusyAction = true) }
            try {
                val result = app.commandHandler.playLikedMusic(shuffle = shuffle, fromBackground = false)
                _snackbarMessages.tryEmit(result.message)
            } catch (e: YouTubeApiException) {
                val msg = e.message ?: "YouTube API error"
                app.logStore.record("API", msg, LogSeverity.ERROR)
                _snackbarMessages.tryEmit(msg)
            } finally {
                _libraryState.update { it.copy(isBusyAction = false) }
            }
        }
    }

    fun quickSearchAndPlay(query: String) {
        val trimmed = query.trim()
        if (trimmed.isEmpty() || _libraryState.value.isBusyAction) return
        viewModelScope.launch {
            _libraryState.update { it.copy(isBusyAction = true) }
            try {
                val result = app.commandHandler.playTrack(query = trimmed, fromBackground = false)
                _snackbarMessages.tryEmit(result.message)
            } catch (e: YouTubeApiException) {
                val msg = e.message ?: "YouTube API error"
                app.logStore.record("API", msg, LogSeverity.ERROR)
                _snackbarMessages.tryEmit(msg)
            } finally {
                _libraryState.update { it.copy(isBusyAction = false) }
            }
        }
    }

    fun clearLog() {
        app.logStore.clear()
    }

    private suspend fun refreshPlaylistsInternal(silent: Boolean) {
        if (!app.oauthManager.isSignedIn()) return
        _libraryState.update { it.copy(isLoadingPlaylists = true, playlistsError = null) }
        try {
            val playlists = app.youtubeApi.getMyPlaylists()
            _libraryState.update {
                it.copy(
                    playlists = playlists,
                    isLoadingPlaylists = false,
                    playlistsError = null,
                )
            }
            if (!silent) {
                app.logStore.record("Library", "Loaded ${playlists.size} personal playlists", LogSeverity.SUCCESS)
            }
        } catch (e: Exception) {
            val msg = e.message ?: "Could not fetch playlists"
            _libraryState.update { it.copy(isLoadingPlaylists = false, playlistsError = msg) }
            app.logStore.record("Library", msg, LogSeverity.ERROR)
        }
    }

    private fun readEnvironment(): EnvironmentUiState = EnvironmentUiState(
        visorInstalled = Visor.isInstalled(app),
        youtubeMusicInstalled = app.musicLauncher.isInstalled(PreferredPlayer.YOUTUBE_MUSIC),
        metrolistInstalled = app.musicLauncher.isInstalled(PreferredPlayer.METROLIST),
        savedClientId = app.oauthManager.getSavedClientId(),
        hasSavedClientSecret = app.oauthManager.hasSavedClientSecret(),
    )

    class Factory(private val app: VisorYtMusicApp) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(MainViewModel::class.java))
            return MainViewModel(app) as T
        }
    }
}
