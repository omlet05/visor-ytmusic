package com.visorapps.ytmusic.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.macedonga.visor.kit.RequestScopes
import com.macedonga.visor.kit.Visor
import com.visorapps.ytmusic.R
import com.visorapps.ytmusic.VisorYtMusicApp
import com.visorapps.ytmusic.auth.OAuthAccountState
import com.visorapps.ytmusic.service.BridgeSnapshot
import com.visorapps.ytmusic.ui.components.AccountSection
import com.visorapps.ytmusic.ui.components.ActivityLogSection
import com.visorapps.ytmusic.ui.components.LibrarySection
import com.visorapps.ytmusic.ui.components.StatusSection
import com.visorapps.ytmusic.ui.theme.VisorPalette
import com.visorapps.ytmusic.ui.theme.VisorYtMusicTheme

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels {
        MainViewModel.Factory(application as VisorYtMusicApp)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)

        setContent {
            VisorYtMusicTheme {
                MainScreen(viewModel = viewModel)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshEnvironment()
    }
}

@Composable
private fun MainScreen(viewModel: MainViewModel) {
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    val bridgeSnapshot by viewModel.bridgeSnapshot.collectAsStateWithLifecycle()
    val accountState by viewModel.accountState.collectAsStateWithLifecycle()
    val hasApiKey by viewModel.hasApiKey.collectAsStateWithLifecycle()
    val preferredPlayer by viewModel.preferredPlayer.collectAsStateWithLifecycle()
    val redirectMode by viewModel.redirectMode.collectAsStateWithLifecycle()
    val libraryState by viewModel.libraryState.collectAsStateWithLifecycle()
    val envState by viewModel.envState.collectAsStateWithLifecycle()
    val logEntries by viewModel.logEntries.collectAsStateWithLifecycle()

    var notificationsGranted by remember {
        mutableStateOf(hasNotificationPermission(context))
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        notificationsGranted = granted || hasNotificationPermission(context)
    }

    val scopeLauncher = rememberLauncherForActivityResult(
        contract = RequestScopes(),
    ) { granted ->
        viewModel.onScopesResult(granted)
    }

    LaunchedEffect(Unit) {
        viewModel.snackbarMessages.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    Scaffold(
        containerColor = VisorPalette.Background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            item(key = "header") {
                AppHeader()
            }

            item(key = "status") {
                StatusSection(
                    snapshot = bridgeSnapshot,
                    visorInstalled = envState.visorInstalled,
                    notificationsGranted = notificationsGranted,
                    onToggleBridge = { enabled ->
                        if (enabled) {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !notificationsGranted) {
                                notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                            viewModel.startBridge()
                        } else {
                            viewModel.stopBridge()
                        }
                    },
                    onRequestScopes = {
                        if (Visor.isInstalled(context)) {
                            try {
                                scopeLauncher.launch(BridgeSnapshot.REQUIRED_SCOPES)
                            } catch (_: ActivityNotFoundException) {
                                viewModel.refreshEnvironment()
                            }
                        }
                    },
                    onRefreshScopes = { viewModel.refreshScopes() },
                    onRequestNotifications = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    },
                )
            }

            item(key = "account") {
                AccountSection(
                    accountState = accountState,
                    hasApiKey = hasApiKey,
                    preferredPlayer = preferredPlayer,
                    redirectMode = redirectMode,
                    env = envState,
                    onSelectRedirectMode = viewModel::setRedirectMode,
                    onStartSignIn = { clientId, secret, mode ->
                        viewModel.startGoogleSignIn(
                            launcherContext = context,
                            clientId = clientId,
                            clientSecretInput = secret,
                            mode = mode,
                        )
                    },
                    onCancelSignIn = viewModel::cancelGoogleSignIn,
                    onSignOut = viewModel::signOut,
                    onSaveApiKey = viewModel::saveApiKey,
                    onClearApiKey = viewModel::clearApiKey,
                    onSelectPlayer = viewModel::setPreferredPlayer,
                )
            }

            item(key = "library") {
                LibrarySection(
                    isSignedIn = accountState is OAuthAccountState.SignedIn,
                    hasApiKey = hasApiKey,
                    libraryState = libraryState,
                    onRefreshPlaylists = viewModel::refreshPlaylists,
                    onPlayPlaylist = viewModel::playPlaylist,
                    onPlayLiked = viewModel::playLikedMusic,
                    onQuickSearchPlay = viewModel::quickSearchAndPlay,
                )
            }

            item(key = "log") {
                ActivityLogSection(
                    entries = logEntries,
                    onClear = viewModel::clearLog,
                )
            }
        }
    }
}

@Composable
private fun AppHeader() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.MusicNote,
            contentDescription = null,
            tint = VisorPalette.AccentMusic,
            modifier = Modifier.size(30.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column {
            Text(
                text = stringResource(R.string.app_name),
                color = VisorPalette.TextPrimary,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                text = stringResource(R.string.app_subtitle),
                color = VisorPalette.TextSecondary,
                fontSize = 13.sp,
            )
        }
    }
}

private fun hasNotificationPermission(context: android.content.Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
    return ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.POST_NOTIFICATIONS,
    ) == PackageManager.PERMISSION_GRANTED
}
