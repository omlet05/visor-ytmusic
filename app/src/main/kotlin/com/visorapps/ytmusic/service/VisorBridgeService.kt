package com.visorapps.ytmusic.service

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.macedonga.visor.kit.KitException
import com.macedonga.visor.kit.Visor
import com.macedonga.visor.kit.VisorState
import com.macedonga.visor.kit.protocol.Scope
import com.visorapps.ytmusic.R
import com.visorapps.ytmusic.VisorYtMusicApp
import com.visorapps.ytmusic.domain.LogSeverity
import com.visorapps.ytmusic.domain.MusicCommandHandler
import com.visorapps.ytmusic.ui.MainActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/**
 * Persistent foreground service (`specialUse`) that connects to Visor via the VDK,
 * registers YouTube Music Assistant tools (`Scope.ASSISTANT`), listens for Visor Voice
 * requests (`Scope.VOICE`), and mirrors glasses status (`Scope.STATE`).
 */
class VisorBridgeService : Service() {

    private val app: VisorYtMusicApp
        get() = application as VisorYtMusicApp

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val scopeRefreshTriggers = MutableSharedFlow<Unit>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    private var connectionLoopJob: Job? = null
    private var activeVisor: Visor? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForegroundInternal(buildNotification(app.bridgeState.snapshot.value))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                app.logStore.record("Bridge", "Stopping Visor bridge service", LogSeverity.INFO)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_REFRESH_SCOPES -> {
                if (connectionLoopJob?.isActive == true) {
                    scopeRefreshTriggers.tryEmit(Unit)
                } else {
                    startConnectionLoopIfNeeded()
                }
            }
            else -> {
                startConnectionLoopIfNeeded()
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        connectionLoopJob?.cancel()
        runCatching { activeVisor?.close() }
        activeVisor = null
        serviceScope.cancel()
        app.bridgeState.resetStopped(Visor.isInstalled(this))
        super.onDestroy()
    }

    private fun startConnectionLoopIfNeeded() {
        if (connectionLoopJob?.isActive == true) {
            scopeRefreshTriggers.tryEmit(Unit)
            return
        }

        app.bridgeState.update {
            it.copy(serviceRunning = true, connection = VisorConnectionStatus.Connecting)
        }
        updateNotification()

        connectionLoopJob = serviceScope.launch {
            var backoffMs = INITIAL_BACKOFF_MS
            while (true) {
                if (!Visor.isInstalled(this@VisorBridgeService)) {
                    app.bridgeState.update {
                        it.copy(
                            serviceRunning = true,
                            connection = VisorConnectionStatus.VisorNotInstalled,
                            grantedScopes = emptySet(),
                            glasses = null,
                            toolsActive = false,
                            voiceActive = false,
                        )
                    }
                    updateNotification()
                    app.logStore.record("Bridge", "Visor app not installed; retrying in 15s", LogSeverity.WARNING)
                    delay(MAX_BACKOFF_MS)
                    continue
                }

                try {
                    app.bridgeState.update { it.copy(connection = VisorConnectionStatus.Connecting) }
                    updateNotification()
                    app.logStore.record("Bridge", "Connecting to Visor…", LogSeverity.INFO)

                    val visor = Visor.connect(this@VisorBridgeService)
                    activeVisor = visor
                    backoffMs = INITIAL_BACKOFF_MS
                    try {
                        runSession(visor)
                    } finally {
                        activeVisor = null
                        runCatching { visor.close() }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: KitException) {
                    app.bridgeState.update {
                        it.copy(
                            connection = VisorConnectionStatus.Error("${e.code}"),
                            toolsActive = false,
                            voiceActive = false,
                        )
                    }
                    updateNotification()
                    app.logStore.record("Bridge", "Visor error (${e.code}): ${e.message}", LogSeverity.ERROR)
                } catch (e: Exception) {
                    app.bridgeState.update {
                        it.copy(
                            connection = VisorConnectionStatus.Error(e.message ?: "error"),
                            toolsActive = false,
                            voiceActive = false,
                        )
                    }
                    updateNotification()
                    app.logStore.record("Bridge", "Unexpected bridge error: ${e.message}", LogSeverity.ERROR)
                }

                delay(backoffMs)
                backoffMs = (backoffMs * 2).coerceAtMost(MAX_BACKOFF_MS)
            }
        }
    }

    private suspend fun runSession(visor: Visor) {
        var streamScopeJob: Job? = null
        var lastOpenVersion: String? = null
        var lastOpenScopes: Set<Scope>? = null

        val refreshWatcherJob = serviceScope.launch {
            scopeRefreshTriggers.collect {
                // Trigger a single fresh HELLO after explicit RequestScopes() or manual refresh.
                // KitClient.hello() updates visor.state with the new Welcome, which the collector
                // below applies cleanly (and deduplicates if scopes have not changed).
                runCatching { visor.scopes() }
                    .onFailure { err ->
                        if (err is CancellationException) throw err
                        app.logStore.record(
                            "Bridge",
                            "Failed refreshing scopes: ${err.message}",
                            LogSeverity.WARNING,
                        )
                    }
            }
        }

        try {
            visor.state.collect { state ->
                when (state) {
                    is VisorState.Connecting -> {
                        streamScopeJob?.cancel()
                        streamScopeJob = null
                        lastOpenVersion = null
                        lastOpenScopes = null

                        if (app.bridgeState.snapshot.value.connection != VisorConnectionStatus.Connecting) {
                            app.bridgeState.update {
                                it.copy(
                                    connection = VisorConnectionStatus.Connecting,
                                    toolsActive = false,
                                    voiceActive = false,
                                )
                            }
                            updateNotification()
                        }
                    }

                    is VisorState.Open -> {
                        val version = state.welcome.visor
                        val granted = state.welcome.granted.toSet()
                        val needsStreams = Scope.STATE in granted ||
                            Scope.ASSISTANT in granted ||
                            Scope.VOICE in granted

                        val versionChanged = lastOpenVersion != version
                        val scopesChanged = lastOpenScopes != granted
                        val streamsMissing = needsStreams && streamScopeJob?.isActive != true

                        if (!versionChanged && !scopesChanged && !streamsMissing) {
                            return@collect
                        }

                        lastOpenVersion = version
                        lastOpenScopes = granted

                        if (versionChanged) {
                            app.logStore.record("Bridge", "Connected to Visor $version", LogSeverity.SUCCESS)
                        }

                        app.bridgeState.update {
                            it.copy(
                                connection = VisorConnectionStatus.Connected(version),
                                grantedScopes = granted,
                                toolsActive = Scope.ASSISTANT in granted,
                                voiceActive = Scope.VOICE in granted,
                                glasses = if (Scope.STATE in granted) it.glasses else null,
                            )
                        }
                        updateNotification()

                        if (scopesChanged || streamsMissing) {
                            streamScopeJob?.cancel()
                            streamScopeJob = if (needsStreams) launchScopeStreams(visor, granted) else null
                        }
                    }

                    is VisorState.Closed -> {
                        streamScopeJob?.cancel()
                        streamScopeJob = null
                        lastOpenVersion = null
                        lastOpenScopes = null

                        val errorCode = state.error?.code?.id
                        app.bridgeState.update {
                            it.copy(
                                connection = if (errorCode != null) {
                                    VisorConnectionStatus.Error(errorCode)
                                } else {
                                    VisorConnectionStatus.Connecting
                                },
                                glasses = null,
                                toolsActive = false,
                                voiceActive = false,
                            )
                        }
                        updateNotification()
                        app.logStore.record(
                            "Bridge",
                            "Visor session closed${errorCode?.let { " ($it)" }.orEmpty()}; reconnecting…",
                            LogSeverity.WARNING,
                        )
                        throw CancellationException("Visor session closed")
                    }
                }
            }
        } catch (e: CancellationException) {
            if (visor.state.value is VisorState.Closed) {
                // Trigger outer reconnection loop cleanly
                return
            }
            throw e
        } finally {
            refreshWatcherJob.cancel()
            streamScopeJob?.cancel()
        }
    }

    private fun launchScopeStreams(visor: Visor, granted: Set<Scope>): Job = serviceScope.launch {
        if (Scope.STATE in granted) {
            launch {
                visor.glasses.status
                    .catch { err ->
                        app.logStore.record("State", "glasses.status stopped: ${err.message}", LogSeverity.WARNING)
                    }
                    .collect { status ->
                        val label = status.name?.takeIf { it.isNotBlank() }
                            ?: status.model?.takeIf { it.isNotBlank() }
                            ?: "Meta Glasses"
                        app.bridgeState.update {
                            it.copy(
                                glasses = GlassesSummary(
                                    displayName = label,
                                    link = status.link,
                                    battery = status.battery,
                                    charging = status.charging,
                                ),
                            )
                        }
                    }
            }
        } else {
            app.bridgeState.update { it.copy(glasses = null) }
        }

        if (Scope.ASSISTANT in granted) {
            launch {
                app.logStore.record(
                    "Assistant",
                    "Offered ${MusicCommandHandler.TOOL_SPECS.size} YouTube Music tools",
                    LogSeverity.SUCCESS,
                )
                visor.assistant.tools(MusicCommandHandler.TOOL_SPECS)
                    .catch { err ->
                        app.bridgeState.update { it.copy(toolsActive = false) }
                        app.logStore.record("Assistant", "assistant.tools stopped: ${err.message}", LogSeverity.WARNING)
                    }
                    .collect { call ->
                        launch {
                            val result = try {
                                withTimeout(TOOL_TIMEOUT_MS) {
                                    app.commandHandler.handleToolCall(call)
                                }
                            } catch (e: Exception) {
                                com.visorapps.ytmusic.domain.CommandExecutionResult(
                                    message = e.message ?: "Timed out executing ${call.tool}",
                                    isError = true,
                                )
                            }
                            runCatching {
                                if (result.isError) {
                                    visor.assistant.fail(call, result.message)
                                } else {
                                    visor.assistant.answer(call, result.message)
                                }
                            }.onFailure { err ->
                                app.logStore.record(
                                    "Assistant",
                                    "Failed replying to ${call.tool}: ${err.message}",
                                    LogSeverity.ERROR,
                                )
                            }
                        }
                    }
            }
        }

        if (Scope.VOICE in granted) {
            launch {
                app.logStore.record("Voice", "Listening for Visor voice phrases", LogSeverity.SUCCESS)
                visor.voice.requests(MusicCommandHandler.VOICE_PHRASES)
                    .catch { err ->
                        app.bridgeState.update { it.copy(voiceActive = false) }
                        app.logStore.record("Voice", "voice.requests stopped: ${err.message}", LogSeverity.WARNING)
                    }
                    .collect { request ->
                        launch {
                            val result = try {
                                withTimeout(VOICE_TIMEOUT_MS) {
                                    app.commandHandler.handleVoiceText(request.text, fromBackground = true)
                                }
                            } catch (e: Exception) {
                                com.visorapps.ytmusic.domain.CommandExecutionResult(
                                    message = e.message ?: "Request timed out",
                                    isError = true,
                                )
                            }
                            runCatching {
                                visor.voice.reply(request, result.message)
                            }.onFailure { err ->
                                app.logStore.record("Voice", "Failed voice reply: ${err.message}", LogSeverity.ERROR)
                            }
                        }
                    }
            }
        }
    }

    private fun startForegroundInternal(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        manager.notify(NOTIFICATION_ID, buildNotification(app.bridgeState.snapshot.value))
    }

    private fun buildNotification(snapshot: BridgeSnapshot): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            100,
            Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val stopIntent = PendingIntent.getService(
            this,
            101,
            Intent(this, VisorBridgeService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val contentText = when (snapshot.connection) {
            is VisorConnectionStatus.Connected -> {
                val activeCount = BridgeSnapshot.REQUIRED_SCOPES.count { it in snapshot.grantedScopes }
                getString(R.string.notif_bridge_connected, activeCount, BridgeSnapshot.REQUIRED_SCOPES.size)
            }
            VisorConnectionStatus.Connecting -> getString(R.string.notif_bridge_connecting)
            VisorConnectionStatus.VisorNotInstalled -> getString(R.string.notif_bridge_missing)
            else -> getString(R.string.notif_bridge_waiting)
        }

        return NotificationCompat.Builder(this, VisorYtMusicApp.CHANNEL_BRIDGE)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.notif_bridge_title))
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(openAppIntent)
            .addAction(0, getString(R.string.notif_action_stop), stopIntent)
            .build()
    }

    companion object {
        const val ACTION_START = "com.visorapps.ytmusic.action.BRIDGE_START"
        const val ACTION_STOP = "com.visorapps.ytmusic.action.BRIDGE_STOP"
        const val ACTION_REFRESH_SCOPES = "com.visorapps.ytmusic.action.BRIDGE_REFRESH_SCOPES"

        private const val NOTIFICATION_ID = 1001
        private const val INITIAL_BACKOFF_MS = 2_000L
        private const val MAX_BACKOFF_MS = 15_000L
        private const val TOOL_TIMEOUT_MS = 13_500L
        private const val VOICE_TIMEOUT_MS = 18_000L

        fun start(context: Context) {
            val intent = Intent(context, VisorBridgeService::class.java).setAction(ACTION_START)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, VisorBridgeService::class.java))
        }

        fun notifyScopesChanged(context: Context) {
            val intent = Intent(context, VisorBridgeService::class.java).setAction(ACTION_REFRESH_SCOPES)
            runCatching { context.startService(intent) }
        }
    }
}
