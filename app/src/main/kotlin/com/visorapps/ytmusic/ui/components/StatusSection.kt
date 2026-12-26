package com.visorapps.ytmusic.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.macedonga.visor.kit.protocol.Link
import com.macedonga.visor.kit.protocol.Scope
import com.visorapps.ytmusic.R
import com.visorapps.ytmusic.service.BridgeSnapshot
import com.visorapps.ytmusic.service.VisorConnectionStatus
import com.visorapps.ytmusic.ui.theme.MonoFont
import com.visorapps.ytmusic.ui.theme.VisorPalette
import com.visorapps.ytmusic.ui.theme.VisorSectionCard

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StatusSection(
    snapshot: BridgeSnapshot,
    visorInstalled: Boolean,
    notificationsGranted: Boolean,
    onToggleBridge: (Boolean) -> Unit,
    onRequestScopes: () -> Unit,
    onRefreshScopes: () -> Unit,
    onRequestNotifications: () -> Unit,
    modifier: Modifier = Modifier,
) {
    VisorSectionCard(
        title = stringResource(R.string.section_status),
        modifier = modifier,
        trailing = {
            IconButton(
                onClick = onRefreshScopes,
                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = stringResource(R.string.btn_refresh_scopes_cd),
                    tint = VisorPalette.TextSecondary,
                )
            }
        },
    ) {
        // Visor connection header row
        val (dotColor, statusText) = when (val conn = snapshot.connection) {
            is VisorConnectionStatus.Connected ->
                VisorPalette.Success to stringResource(R.string.status_visor_connected, conn.visorVersion)
            VisorConnectionStatus.Connecting ->
                VisorPalette.Warning to stringResource(R.string.status_visor_connecting)
            VisorConnectionStatus.VisorNotInstalled ->
                VisorPalette.Error to stringResource(R.string.status_visor_missing)
            is VisorConnectionStatus.Error ->
                VisorPalette.Error to stringResource(R.string.status_visor_error, conn.detail)
            VisorConnectionStatus.Stopped ->
                VisorPalette.TextMuted to if (visorInstalled) {
                    stringResource(R.string.status_visor_disconnected)
                } else {
                    stringResource(R.string.status_visor_missing)
                }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = statusText,
                    color = VisorPalette.TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                snapshot.glasses?.let { glasses ->
                    val glassesLine = when (glasses.link) {
                        Link.CONNECTED -> stringResource(R.string.status_glasses_connected, glasses.displayName)
                        Link.CONNECTING -> stringResource(R.string.status_glasses_connecting, glasses.displayName)
                        else -> stringResource(R.string.status_glasses_disconnected)
                    }
                    Text(
                        text = glassesLine,
                        color = VisorPalette.TextSecondary,
                        fontSize = 13.sp,
                    )
                }
            }
            snapshot.glasses?.battery?.let { pct ->
                val text = if (snapshot.glasses.charging == true) {
                    stringResource(R.string.status_battery_charging, pct)
                } else {
                    stringResource(R.string.status_battery_format, pct)
                }
                Text(
                    text = text,
                    color = if (snapshot.glasses.charging == true) VisorPalette.Success else VisorPalette.TextPrimary,
                    fontFamily = MonoFont,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }

        if (!notificationsGranted) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = VisorPalette.Warning.copy(alpha = 0.12f),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.NotificationsActive,
                            contentDescription = null,
                            tint = VisorPalette.Warning,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.notif_permission_banner),
                            color = VisorPalette.TextPrimary,
                            fontSize = 13.sp,
                        )
                    }
                    OutlinedButton(
                        onClick = onRequestNotifications,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp),
                    ) {
                        Text(stringResource(R.string.btn_allow_notifications))
                    }
                }
            }
        }

        HorizontalDivider(color = VisorPalette.Border)

        // Persistent Foreground Bridge toggle
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.bridge_toggle_label),
                    color = VisorPalette.TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = stringResource(R.string.bridge_toggle_desc),
                    color = VisorPalette.TextSecondary,
                    fontSize = 12.sp,
                )
            }
            Spacer(Modifier.width(12.dp))
            Switch(
                checked = snapshot.serviceRunning,
                onCheckedChange = onToggleBridge,
                enabled = visorInstalled || snapshot.serviceRunning,
            )
        }

        HorizontalDivider(color = VisorPalette.Border)

        // VDK Scopes pills
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = stringResource(R.string.scopes_label),
                color = VisorPalette.TextSecondary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ScopeBadge(
                    label = stringResource(R.string.scope_assistant),
                    granted = Scope.ASSISTANT in snapshot.grantedScopes,
                )
                ScopeBadge(
                    label = stringResource(R.string.scope_voice),
                    granted = Scope.VOICE in snapshot.grantedScopes,
                )
                ScopeBadge(
                    label = stringResource(R.string.scope_state),
                    granted = Scope.STATE in snapshot.grantedScopes,
                )
            }

            val missingCount = snapshot.missingScopes.size
            if (missingCount > 0) {
                Button(
                    onClick = onRequestScopes,
                    enabled = visorInstalled,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = VisorPalette.AccentVisor,
                        contentColor = VisorPalette.Background,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.VerifiedUser,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.btn_request_scopes, missingCount),
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            } else {
                Text(
                    text = stringResource(R.string.btn_all_scopes_granted),
                    color = VisorPalette.Success,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}

@Composable
private fun ScopeBadge(
    label: String,
    granted: Boolean,
) {
    val description = if (granted) {
        stringResource(R.string.scope_granted_cd, label)
    } else {
        stringResource(R.string.scope_missing_cd, label)
    }
    val tint = if (granted) VisorPalette.Success else VisorPalette.TextMuted
    val bg = if (granted) VisorPalette.Success.copy(alpha = 0.14f) else VisorPalette.Raised

    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(bg)
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .semantics(mergeDescendants = true) { contentDescription = description },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = if (granted) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(15.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            color = if (granted) VisorPalette.TextPrimary else VisorPalette.TextSecondary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}
