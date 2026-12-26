package com.visorapps.ytmusic.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object VisorPalette {
    val Background = Color(0xFF000000)
    val Card = Color(0xFF141416)
    val Raised = Color(0xFF1E2025)
    val Border = Color(0xFF2B2E36)
    val TextPrimary = Color(0xFFF5F6F8)
    val TextSecondary = Color(0xFFA0A6B0)
    val TextMuted = Color(0xFF727883)
    val AccentMusic = Color(0xFFFF3B5C)
    val AccentVisor = Color(0xFF5CC8FF)
    val Success = Color(0xFF4ADE80)
    val Warning = Color(0xFFFBBF24)
    val Error = Color(0xFFF87171)
}

val MonoFont: FontFamily = FontFamily.Monospace

private val VisorDarkColorScheme = darkColorScheme(
    primary = VisorPalette.AccentMusic,
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF4D1020),
    onPrimaryContainer = Color(0xFFFFD9DF),
    secondary = VisorPalette.AccentVisor,
    onSecondary = Color(0xFF001A29),
    secondaryContainer = Color(0xFF0E2C3B),
    onSecondaryContainer = Color(0xFFD2F0FF),
    background = VisorPalette.Background,
    onBackground = VisorPalette.TextPrimary,
    surface = VisorPalette.Card,
    onSurface = VisorPalette.TextPrimary,
    surfaceVariant = VisorPalette.Raised,
    onSurfaceVariant = VisorPalette.TextSecondary,
    surfaceContainer = VisorPalette.Card,
    surfaceContainerHigh = VisorPalette.Raised,
    surfaceContainerHighest = VisorPalette.Raised,
    outline = VisorPalette.Border,
    outlineVariant = VisorPalette.Border,
    error = VisorPalette.Error,
    onError = Color(0xFF280608),
)

@Composable
fun VisorYtMusicTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = VisorDarkColorScheme,
        content = content,
    )
}

@Composable
fun VisorSectionCard(
    title: String,
    modifier: Modifier = Modifier,
    trailing: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                color = VisorPalette.TextSecondary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.4.sp,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() },
            )
            trailing()
        }
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            color = VisorPalette.Card,
            border = BorderStroke(1.dp, VisorPalette.Border),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = content,
            )
        }
    }
}
