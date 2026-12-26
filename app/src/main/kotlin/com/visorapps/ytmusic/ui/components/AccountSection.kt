package com.visorapps.ytmusic.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.visorapps.ytmusic.R
import com.visorapps.ytmusic.auth.OAuthAccountState
import com.visorapps.ytmusic.auth.RedirectMode
import com.visorapps.ytmusic.player.PreferredPlayer
import com.visorapps.ytmusic.ui.EnvironmentUiState
import com.visorapps.ytmusic.ui.theme.VisorPalette
import com.visorapps.ytmusic.ui.theme.VisorSectionCard

@Composable
fun AccountSection(
    accountState: OAuthAccountState,
    hasApiKey: Boolean,
    preferredPlayer: PreferredPlayer,
    redirectMode: RedirectMode,
    env: EnvironmentUiState,
    onSelectRedirectMode: (RedirectMode) -> Unit,
    onStartSignIn: (clientId: String, clientSecret: String?, mode: RedirectMode) -> Unit,
    onCancelSignIn: () -> Unit,
    onSignOut: () -> Unit,
    onSaveApiKey: (String) -> Unit,
    onClearApiKey: () -> Unit,
    onSelectPlayer: (PreferredPlayer) -> Unit,
    modifier: Modifier = Modifier,
) {
    var clientIdInput by rememberSaveable { mutableStateOf(env.savedClientId) }
    var clientSecretInput by rememberSaveable { mutableStateOf("") }
    var showClientSecret by rememberSaveable { mutableStateOf(false) }
    var apiKeyInput by rememberSaveable { mutableStateOf("") }
    var showApiKey by rememberSaveable { mutableStateOf(false) }
    var guideExpanded by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(env.savedClientId) {
        if (clientIdInput.isBlank() && env.savedClientId.isNotBlank()) {
            clientIdInput = env.savedClientId
        }
    }

    VisorSectionCard(
        title = stringResource(R.string.section_account),
        modifier = modifier,
    ) {
        // Account auth status summary
        val (statusColor, statusLabel) = when (accountState) {
            is OAuthAccountState.SignedIn -> {
                val label = accountState.channelTitle?.let {
                    stringResource(R.string.auth_status_signed_in_as, it)
                } ?: stringResource(R.string.auth_status_signed_in)
                VisorPalette.Success to label
            }
            OAuthAccountState.Authorizing ->
                VisorPalette.Warning to stringResource(R.string.auth_status_in_progress)
            is OAuthAccountState.Error ->
                VisorPalette.Error to accountState.message
            OAuthAccountState.SignedOut ->
                if (hasApiKey) {
                    VisorPalette.AccentVisor to stringResource(R.string.auth_status_api_key_only)
                } else {
                    VisorPalette.TextSecondary to stringResource(R.string.auth_status_not_configured)
                }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.AccountCircle,
                contentDescription = null,
                tint = statusColor,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = statusLabel,
                color = statusColor,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            if (accountState is OAuthAccountState.Authorizing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = VisorPalette.Warning,
                )
            }
        }

        // Redirect Mode selector
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = stringResource(R.string.oauth_mode_label),
                color = VisorPalette.TextSecondary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = redirectMode == RedirectMode.DESKTOP_LOOPBACK,
                    onClick = { onSelectRedirectMode(RedirectMode.DESKTOP_LOOPBACK) },
                    label = { Text(stringResource(R.string.oauth_mode_loopback), fontSize = 12.sp) },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                )
                FilterChip(
                    selected = redirectMode == RedirectMode.ANDROID_CUSTOM_URI,
                    onClick = { onSelectRedirectMode(RedirectMode.ANDROID_CUSTOM_URI) },
                    label = { Text(stringResource(R.string.oauth_mode_custom_uri), fontSize = 12.sp) },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                )
            }
        }

        // OAuth Client ID
        OutlinedTextField(
            value = clientIdInput,
            onValueChange = { clientIdInput = it },
            label = { Text(stringResource(R.string.oauth_client_id_label)) },
            placeholder = { Text(stringResource(R.string.oauth_client_id_placeholder)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        // OAuth Client Secret (Desktop OAuth clients only)
        if (redirectMode == RedirectMode.DESKTOP_LOOPBACK) {
            OutlinedTextField(
                value = clientSecretInput,
                onValueChange = { clientSecretInput = it },
                label = { Text(stringResource(R.string.oauth_client_secret_label)) },
                supportingText = {
                    Text(
                        text = if (env.hasSavedClientSecret && clientSecretInput.isBlank()) {
                            "${stringResource(R.string.api_key_saved_badge)} · ${stringResource(R.string.oauth_client_secret_hint)}"
                        } else {
                            stringResource(R.string.oauth_client_secret_hint)
                        },
                    )
                },
                singleLine = true,
                visualTransformation = if (showClientSecret) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(
                        onClick = { showClientSecret = !showClientSecret },
                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                    ) {
                        Icon(
                            imageVector = if (showClientSecret) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            contentDescription = stringResource(R.string.cd_toggle_secret_visibility),
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        // Sign in / Cancel / Sign out action buttons
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            when (accountState) {
                OAuthAccountState.Authorizing -> {
                    OutlinedButton(
                        onClick = onCancelSignIn,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp),
                    ) {
                        Text(stringResource(R.string.btn_cancel_sign_in))
                    }
                }
                is OAuthAccountState.SignedIn -> {
                    OutlinedButton(
                        onClick = onSignOut,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Logout,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.btn_sign_out))
                    }
                }
                else -> {
                    Button(
                        onClick = {
                            onStartSignIn(
                                clientIdInput,
                                clientSecretInput.takeIf { it.isNotBlank() },
                                redirectMode,
                            )
                            clientSecretInput = ""
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Login,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.btn_sign_in_google),
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }

        // Expandable Setup Guide
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = VisorPalette.Raised,
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .clickable(role = Role.Button) { guideExpanded = !guideExpanded }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.oauth_guide_toggle),
                        color = VisorPalette.AccentVisor,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        imageVector = if (guideExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = VisorPalette.AccentVisor,
                    )
                }
                AnimatedVisibility(visible = guideExpanded) {
                    Text(
                        text = stringResource(R.string.oauth_guide_body),
                        color = VisorPalette.TextSecondary,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                    )
                }
            }
        }

        HorizontalDivider(color = VisorPalette.Border)

        // Optional fallback YouTube Data API v3 Key
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Key,
                    contentDescription = null,
                    tint = VisorPalette.TextSecondary,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.api_key_label),
                    color = VisorPalette.TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f),
                )
                if (hasApiKey) {
                    Text(
                        text = stringResource(R.string.api_key_saved_badge),
                        color = VisorPalette.Success,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }

            OutlinedTextField(
                value = apiKeyInput,
                onValueChange = { apiKeyInput = it },
                supportingText = { Text(stringResource(R.string.api_key_hint)) },
                singleLine = true,
                visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(
                        onClick = { showApiKey = !showApiKey },
                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                    ) {
                        Icon(
                            imageVector = if (showApiKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            contentDescription = stringResource(R.string.cd_toggle_secret_visibility),
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        onSaveApiKey(apiKeyInput)
                        apiKeyInput = ""
                    },
                    enabled = apiKeyInput.isNotBlank(),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp),
                ) {
                    Text(stringResource(R.string.btn_save_api_key))
                }
                if (hasApiKey) {
                    OutlinedButton(
                        onClick = onClearApiKey,
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp),
                    ) {
                        Text(stringResource(R.string.btn_clear_api_key))
                    }
                }
            }
        }

        HorizontalDivider(color = VisorPalette.Border)

        // Preferred Music Player toggle
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = stringResource(R.string.player_label),
                color = VisorPalette.TextSecondary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val ytmStatus = stringResource(
                    if (env.youtubeMusicInstalled) R.string.player_installed_suffix else R.string.player_missing_suffix,
                )
                val metrolistStatus = stringResource(
                    if (env.metrolistInstalled) R.string.player_installed_suffix else R.string.player_missing_suffix,
                )
                FilterChip(
                    selected = preferredPlayer == PreferredPlayer.YOUTUBE_MUSIC,
                    onClick = { onSelectPlayer(PreferredPlayer.YOUTUBE_MUSIC) },
                    label = {
                        Text(
                            text = "${stringResource(R.string.player_youtube_music)} ($ytmStatus)",
                            fontSize = 12.sp,
                        )
                    },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                )
                FilterChip(
                    selected = preferredPlayer == PreferredPlayer.METROLIST,
                    onClick = { onSelectPlayer(PreferredPlayer.METROLIST) },
                    label = {
                        Text(
                            text = "${stringResource(R.string.player_metrolist)} ($metrolistStatus)",
                            fontSize = 12.sp,
                        )
                    },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                )
            }
        }
    }
}
