package com.visorapps.ytmusic.ui

import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import com.macedonga.visor.kit.KitException
import com.macedonga.visor.kit.Visor
import com.macedonga.visor.kit.VoiceLaunch
import com.visorapps.ytmusic.R
import com.visorapps.ytmusic.VisorYtMusicApp
import com.visorapps.ytmusic.domain.LogSeverity
import com.visorapps.ytmusic.ui.theme.VisorPalette
import com.visorapps.ytmusic.ui.theme.VisorSectionCard
import com.visorapps.ytmusic.ui.theme.VisorYtMusicTheme
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/**
 * Cold-start voice entry point launched directly by Visor when the wearer speaks one of
 * `@array/voice_phrases` while [com.visorapps.ytmusic.service.VisorBridgeService] is not active.
 */
class VoiceLaunchActivity : ComponentActivity() {

    private var spokenQuestion by mutableStateOf("")
    private var replyText by mutableStateOf("")
    private var isProcessing by mutableStateOf(false)
    private var isError by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)

        setContent {
            VisorYtMusicTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = VisorPalette.Background,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .safeDrawingPadding()
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.voice_launch_title),
                            color = VisorPalette.TextPrimary,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.semantics { heading() },
                        )

                        VisorSectionCard(title = stringResource(R.string.app_name)) {
                            Text(
                                text = spokenQuestion.ifBlank { stringResource(R.string.voice_launch_waiting) },
                                color = VisorPalette.TextPrimary,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Medium,
                            )
                            if (isProcessing) {
                                LinearProgressIndicator(
                                    modifier = Modifier.fillMaxWidth(),
                                    color = VisorPalette.AccentVisor,
                                )
                                Text(
                                    text = stringResource(R.string.voice_launch_processing),
                                    color = VisorPalette.TextSecondary,
                                    fontSize = 13.sp,
                                )
                            } else if (replyText.isNotBlank()) {
                                Text(
                                    text = replyText,
                                    color = if (isError) VisorPalette.Error else VisorPalette.Success,
                                    fontSize = 14.sp,
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Button(
                                onClick = {
                                    startActivity(
                                        Intent(this@VoiceLaunchActivity, MainActivity::class.java).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                                        },
                                    )
                                    finish()
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp),
                            ) {
                                Text(stringResource(R.string.btn_open_companion))
                            }
                            OutlinedButton(
                                onClick = { finish() },
                                modifier = Modifier.defaultMinSize(minWidth = 88.dp, minHeight = 48.dp),
                            ) {
                                Text(stringResource(R.string.btn_close))
                            }
                        }
                    }
                }
            }
        }

        handleVoiceIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleVoiceIntent(intent)
    }

    private fun handleVoiceIntent(intent: Intent?) {
        val request = VoiceLaunch.request(intent) ?: return
        val app = application as VisorYtMusicApp
        spokenQuestion = request.text
        isProcessing = true
        isError = false
        replyText = ""

        lifecycleScope.launch {
            val outcome = try {
                withTimeout(17_000L) {
                    app.commandHandler.handleVoiceText(request.text, fromBackground = false)
                }
            } catch (e: Exception) {
                com.visorapps.ytmusic.domain.CommandExecutionResult(
                    message = e.message ?: "Request failed",
                    isError = true,
                )
            }

            replyText = outcome.message
            isError = outcome.isError
            isProcessing = false

            try {
                Visor.connect(this@VoiceLaunchActivity).use { visor ->
                    visor.voice.reply(request, outcome.message)
                }
            } catch (e: KitException) {
                app.logStore.record("VoiceLaunch", "Visor reply failed (${e.code}): ${e.message}", LogSeverity.ERROR)
            }
        }
    }
}
