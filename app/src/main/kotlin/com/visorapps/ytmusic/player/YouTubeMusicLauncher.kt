package com.visorapps.ytmusic.player

import android.Manifest
import android.app.KeyguardManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import com.visorapps.ytmusic.R
import com.visorapps.ytmusic.VisorYtMusicApp
import com.visorapps.ytmusic.domain.ActivityLogStore
import com.visorapps.ytmusic.domain.AppPreferences
import com.visorapps.ytmusic.domain.LogSeverity
import java.util.concurrent.atomic.AtomicInteger

enum class LaunchStatus {
    LAUNCHED,
    NOTIFICATION_FALLBACK,
    FAILED,
}

data class LaunchOutcome(
    val status: LaunchStatus,
    val playerDisplayName: String,
)

/**
 * Launches YouTube Music (or Metrolist) watch/playlist URLs directly, with a high-importance
 * clickable notification fallback whenever the device is locked or Android blocks background
 * activity launches.
 */
class YouTubeMusicLauncher(
    private val appContext: Context,
    private val preferences: AppPreferences,
    private val logStore: ActivityLogStore,
) {
    private val notifIdCounter = AtomicInteger(2000)

    fun isInstalled(player: PreferredPlayer): Boolean = isPackageInstalled(player.packageName)

    fun launch(url: String, label: String, fromBackground: Boolean): LaunchOutcome {
        val preferred = preferences.preferredPlayer.value
        val targetPlayer = resolveAvailablePlayer(preferred)
        val displayName = targetPlayer?.defaultDisplayName ?: preferred.defaultDisplayName

        val playIntent = Intent(Intent.ACTION_VIEW, url.toUri()).apply {
            if (targetPlayer != null) setPackage(targetPlayer.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }

        val powerManager = appContext.getSystemService(PowerManager::class.java)
        val keyguardManager = appContext.getSystemService(KeyguardManager::class.java)
        val screenOffOrLocked = powerManager?.isInteractive == false ||
            keyguardManager?.isKeyguardLocked == true

        // Always try direct launch when unlocked (or if triggered directly from our own UI),
        // and fall back to a high-priority clickable notification when locked or blocked by BAL.
        if (!fromBackground || !screenOffOrLocked) {
            val started = try {
                appContext.startActivity(playIntent)
                true
            } catch (_: Exception) {
                false
            }
            if (started) {
                // On Android 10+, startActivity() from a background ForegroundService may be silently
                // suppressed by Background Activity Launch restrictions; post a helper notification
                // when launched from background so the wearer always has a one-tap fallback.
                if (fromBackground) {
                    postPlaybackNotification(playIntent, displayName, label)
                }
                logStore.record("Player", "Opened in $displayName: $label", LogSeverity.SUCCESS)
                return LaunchOutcome(LaunchStatus.LAUNCHED, displayName)
            }
        }

        val posted = postPlaybackNotification(playIntent, displayName, label)
        return if (posted) {
            logStore.record("Player", "Posted lockscreen/background playback notification for: $label", LogSeverity.INFO)
            LaunchOutcome(LaunchStatus.NOTIFICATION_FALLBACK, displayName)
        } else {
            logStore.record("Player", "Unable to launch $displayName or post notification", LogSeverity.ERROR)
            LaunchOutcome(LaunchStatus.FAILED, displayName)
        }
    }

    private fun resolveAvailablePlayer(preferred: PreferredPlayer): PreferredPlayer? {
        if (isPackageInstalled(preferred.packageName)) return preferred
        val alternate = PreferredPlayer.entries.firstOrNull { it != preferred && isPackageInstalled(it.packageName) }
        return alternate
    }

    private fun isPackageInstalled(packageName: String): Boolean = try {
        val pm = appContext.packageManager
        if (Build.VERSION.SDK_INT >= 33) {
            pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(packageName, 0)
        }
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    private fun postPlaybackNotification(
        playIntent: Intent,
        playerName: String,
        label: String,
    ): Boolean {
        if (Build.VERSION.SDK_INT >= 33) {
            val granted = ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }

        val pendingIntent = PendingIntent.getActivity(
            appContext,
            notifIdCounter.incrementAndGet(),
            playIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(appContext, VisorYtMusicApp.CHANNEL_PLAYBACK)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(appContext.getString(R.string.notif_playback_title, playerName))
            .setContentText(appContext.getString(R.string.notif_playback_text, label))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        val manager = appContext.getSystemService(NotificationManager::class.java) ?: return false
        manager.notify(PLAYBACK_NOTIFICATION_ID, notification)
        return true
    }

    private companion object {
        const val PLAYBACK_NOTIFICATION_ID = 2001
    }
}
