package com.visorapps.ytmusic.service

import com.macedonga.visor.kit.protocol.Link
import com.macedonga.visor.kit.protocol.Scope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

sealed interface VisorConnectionStatus {
    data object Stopped : VisorConnectionStatus
    data object VisorNotInstalled : VisorConnectionStatus
    data object Connecting : VisorConnectionStatus
    data class Connected(val visorVersion: String) : VisorConnectionStatus
    data class Error(val detail: String) : VisorConnectionStatus
}

data class GlassesSummary(
    val displayName: String,
    val link: Link,
    val battery: Int?,
    val charging: Boolean?,
)

data class BridgeSnapshot(
    val serviceRunning: Boolean = false,
    val connection: VisorConnectionStatus = VisorConnectionStatus.Stopped,
    val grantedScopes: Set<Scope> = emptySet(),
    val glasses: GlassesSummary? = null,
    val toolsActive: Boolean = false,
    val voiceActive: Boolean = false,
) {
    val missingScopes: Set<Scope>
        get() = REQUIRED_SCOPES - grantedScopes

    companion object {
        val REQUIRED_SCOPES: Set<Scope> = setOf(
            Scope.ASSISTANT,
            Scope.VOICE,
            Scope.STATE,
        )
    }
}

class BridgeStateRepository {
    private val _snapshot = MutableStateFlow(BridgeSnapshot())
    val snapshot: StateFlow<BridgeSnapshot> = _snapshot.asStateFlow()

    fun update(transform: (BridgeSnapshot) -> BridgeSnapshot) {
        _snapshot.update(transform)
    }

    fun resetStopped(visorInstalled: Boolean) {
        _snapshot.value = BridgeSnapshot(
            serviceRunning = false,
            connection = if (visorInstalled) VisorConnectionStatus.Stopped else VisorConnectionStatus.VisorNotInstalled,
        )
    }
}
