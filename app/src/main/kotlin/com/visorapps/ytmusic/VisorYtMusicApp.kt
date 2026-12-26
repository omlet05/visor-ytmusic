package com.visorapps.ytmusic

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import com.macedonga.visor.kit.Visor
import com.visorapps.ytmusic.api.YouTubeMusicApi
import com.visorapps.ytmusic.auth.GoogleOAuthManager
import com.visorapps.ytmusic.auth.SecretStore
import com.visorapps.ytmusic.domain.ActivityLogStore
import com.visorapps.ytmusic.domain.AppPreferences
import com.visorapps.ytmusic.domain.MusicCommandHandler
import com.visorapps.ytmusic.player.YouTubeMusicLauncher
import com.visorapps.ytmusic.service.BridgeStateRepository

/**
 * Clean application-scoped dependency container. Zero god-class logic; owns notification channels
 * and wires together auth, API, launcher, command engine, and bridge state.
 */
class VisorYtMusicApp : Application() {

    lateinit var logStore: ActivityLogStore
        private set
    lateinit var preferences: AppPreferences
        private set
    lateinit var secretStore: SecretStore
        private set
    lateinit var oauthManager: GoogleOAuthManager
        private set
    lateinit var youtubeApi: YouTubeMusicApi
        private set
    lateinit var musicLauncher: YouTubeMusicLauncher
        private set
    lateinit var commandHandler: MusicCommandHandler
        private set
    lateinit var bridgeState: BridgeStateRepository
        private set

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()

        logStore = ActivityLogStore()
        preferences = AppPreferences(this)
        secretStore = SecretStore(this)
        oauthManager = GoogleOAuthManager(
            appContext = this,
            secretStore = secretStore,
            preferences = preferences,
            logStore = logStore,
        )
        youtubeApi = YouTubeMusicApi(
            appContext = this,
            oauthManager = oauthManager,
        )
        musicLauncher = YouTubeMusicLauncher(
            appContext = this,
            preferences = preferences,
            logStore = logStore,
        )
        commandHandler = MusicCommandHandler(
            appContext = this,
            api = youtubeApi,
            launcher = musicLauncher,
            logStore = logStore,
        )
        bridgeState = BridgeStateRepository().apply {
            resetStopped(Visor.isInstalled(this@VisorYtMusicApp))
        }

        // Automatically fetch the YouTube channel display name right after Google OAuth finishes
        oauthManager.onSignedInHook = {
            val title = runCatching { youtubeApi.getMyChannelTitle() }.getOrNull()
            if (!title.isNullOrBlank()) {
                oauthManager.updateChannelTitle(title)
            }
        }
    }

    override fun onTerminate() {
        oauthManager.close()
        super.onTerminate()
    }

    private fun createNotificationChannels() {
        val manager = getSystemService(NotificationManager::class.java) ?: return

        val bridgeChannel = NotificationChannel(
            CHANNEL_BRIDGE,
            getString(R.string.channel_bridge_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.channel_bridge_desc)
            setShowBadge(false)
        }

        val playbackChannel = NotificationChannel(
            CHANNEL_PLAYBACK,
            getString(R.string.channel_playback_name),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = getString(R.string.channel_playback_desc)
        }

        manager.createNotificationChannel(bridgeChannel)
        manager.createNotificationChannel(playbackChannel)
    }

    companion object {
        const val CHANNEL_BRIDGE = "visor_bridge_channel"
        const val CHANNEL_PLAYBACK = "visor_playback_channel"
    }
}
