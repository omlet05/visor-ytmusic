package com.visorapps.ytmusic.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.visorapps.ytmusic.R
import com.visorapps.ytmusic.domain.ActivityLogEntry
import com.visorapps.ytmusic.domain.LogSeverity
import com.visorapps.ytmusic.ui.theme.MonoFont
import com.visorapps.ytmusic.ui.theme.VisorPalette
import com.visorapps.ytmusic.ui.theme.VisorSectionCard

@Composable
fun ActivityLogSection(
    entries: List<ActivityLogEntry>,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val clearCd = stringResource(R.string.cd_clear_log)
    VisorSectionCard(
        title = stringResource(R.string.section_log),
        modifier = modifier,
        trailing = {
            if (entries.isNotEmpty()) {
                TextButton(
                    onClick = onClear,
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .semantics { contentDescription = clearCd },
                ) {
                    Text(
                        text = stringResource(R.string.btn_clear_log),
                        color = VisorPalette.TextSecondary,
                        fontSize = 13.sp,
                    )
                }
            }
        },
    ) {
        if (entries.isEmpty()) {
            Text(
                text = stringResource(R.string.log_empty),
                color = VisorPalette.TextMuted,
                fontSize = 13.sp,
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                entries.take(30).forEachIndexed { index, entry ->
                    if (index > 0) {
                        HorizontalDivider(color = VisorPalette.Border.copy(alpha = 0.6f))
                    }
                    LogRow(entry)
                }
            }
        }
    }
}

@Composable
private fun LogRow(entry: ActivityLogEntry) {
    val messageColor = when (entry.severity) {
        LogSeverity.SUCCESS -> VisorPalette.Success
        LogSeverity.WARNING -> VisorPalette.Warning
        LogSeverity.ERROR -> VisorPalette.Error
        LogSeverity.INFO -> VisorPalette.TextPrimary
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.source,
                color = VisorPalette.AccentVisor,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = MonoFont,
            )
            Text(
                text = entry.message,
                color = messageColor,
                fontSize = 13.sp,
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = entry.timestamp,
            color = VisorPalette.TextMuted,
            fontSize = 11.sp,
            fontFamily = MonoFont,
        )
    }
}
