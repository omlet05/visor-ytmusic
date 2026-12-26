package com.visorapps.ytmusic.auth

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import com.visorapps.ytmusic.VisorYtMusicApp
import com.visorapps.ytmusic.ui.MainActivity

/**
 * Receives `com.visorapps.ytmusic:/oauth2redirect` (Android custom URI OAuth flow)
 * and `com.visorapps.ytmusic:/oauth2done` (clean return from local loopback Custom Tabs flow),
 * then brings [MainActivity] back to the foreground.
 */
class OAuthCallbackActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleIntent(intent)
        finish()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
        finish()
    }

    private fun handleIntent(intent: Intent?) {
        val data = intent?.data
        if (data != null && data.scheme == GoogleOAuthManager.CUSTOM_SCHEME) {
            val path = data.path.orEmpty()
            val host = data.host.orEmpty()
            val isRedirect = path == GoogleOAuthManager.CUSTOM_REDIRECT_PATH ||
                host == "oauth2redirect"
            if (isRedirect) {
                val app = application as? VisorYtMusicApp
                app?.oauthManager?.handleCustomUriCallback(data)
            }
        }

        val mainIntent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        startActivity(mainIntent)
    }
}
