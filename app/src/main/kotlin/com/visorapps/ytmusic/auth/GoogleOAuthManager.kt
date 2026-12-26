package com.visorapps.ytmusic.auth

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.net.toUri
import com.visorapps.ytmusic.R
import com.visorapps.ytmusic.domain.ActivityLogStore
import com.visorapps.ytmusic.domain.AppPreferences
import com.visorapps.ytmusic.domain.LogSeverity
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/**
 * Pure-Kotlin Google OAuth 2.0 Authorization Code + PKCE (S256) manager requiring no backend server.
 * Supports both local loopback redirects (for Google Cloud Desktop OAuth clients — zero SHA-1 setup)
 * and Android custom URI redirects (`com.visorapps.ytmusic:/oauth2redirect`).
 *
 * Security: Tokens, client secrets, auth codes, and API keys are stored encrypted via [SecretStore]
 * and are NEVER written to logs or UI history.
 */
class GoogleOAuthManager(
    private val appContext: Context,
    private val secretStore: SecretStore,
    private val preferences: AppPreferences,
    private val logStore: ActivityLogStore,
) : AutoCloseable {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val tokenMutex = Mutex()
    private val secureRandom = SecureRandom()
    private val json = Json { ignoreUnknownKeys = true }

    private val _accountState = MutableStateFlow<OAuthAccountState>(loadInitialState())
    val accountState: StateFlow<OAuthAccountState> = _accountState.asStateFlow()

    private val _hasApiKey = MutableStateFlow(!secretStore.getString(KEY_API_KEY).isNullOrBlank())
    val hasApiKey: StateFlow<Boolean> = _hasApiKey.asStateFlow()

    @Volatile
    private var activeLoopbackJob: Job? = null

    @Volatile
    private var activeServerSocket: ServerSocket? = null

    @Volatile
    private var pendingCustomUriSession: PendingAuthSession? = null

    /** Optional hook invoked right after interactive OAuth completes (e.g. to load channel title & playlists). */
    @Volatile
    var onSignedInHook: (suspend () -> Unit)? = null

    private fun loadInitialState(): OAuthAccountState {
        val hasRefresh = !secretStore.getString(KEY_REFRESH_TOKEN).isNullOrBlank()
        val hasAccess = !secretStore.getString(KEY_ACCESS_TOKEN).isNullOrBlank()
        return if (hasRefresh || hasAccess) {
            OAuthAccountState.SignedIn(preferences.channelTitle.value)
        } else {
            OAuthAccountState.SignedOut
        }
    }

    fun isSignedIn(): Boolean = _accountState.value is OAuthAccountState.SignedIn

    fun getSavedClientId(): String = secretStore.getString(KEY_CLIENT_ID).orEmpty()

    fun hasSavedClientSecret(): Boolean = !secretStore.getString(KEY_CLIENT_SECRET).isNullOrBlank()

    fun getSavedApiKey(): String? = secretStore.getString(KEY_API_KEY)?.takeIf { it.isNotBlank() }

    fun saveApiKey(rawKey: String) {
        val trimmed = rawKey.trim()
        if (trimmed.isEmpty()) {
            clearApiKey()
            return
        }
        secretStore.putString(KEY_API_KEY, trimmed)
        _hasApiKey.value = true
        logStore.record("Auth", "Saved encrypted YouTube Data API key", LogSeverity.SUCCESS)
    }

    fun clearApiKey() {
        secretStore.remove(KEY_API_KEY)
        _hasApiKey.value = false
        logStore.record("Auth", "Cleared YouTube Data API key", LogSeverity.INFO)
    }

    fun updateChannelTitle(title: String?) {
        preferences.setChannelTitle(title)
        if (_accountState.value is OAuthAccountState.SignedIn) {
            _accountState.value = OAuthAccountState.SignedIn(title?.takeIf { it.isNotBlank() })
        }
    }

    /**
     * Starts an interactive PKCE OAuth 2.0 flow in Chrome Custom Tabs (with browser fallback).
     * Pass [clientSecret] as null/blank to preserve any previously stored secret when editing only other fields,
     * or pass [clearClientSecret] = true when switching to an Android OAuth client that uses no secret.
     */
    fun startSignIn(
        launcherContext: Context,
        clientId: String,
        clientSecretInput: String?,
        mode: RedirectMode,
        clearClientSecret: Boolean = false,
    ) {
        val cleanClientId = clientId.trim()
        if (cleanClientId.isEmpty()) {
            val msg = appContext.getString(R.string.err_missing_client_id)
            _accountState.value = OAuthAccountState.Error(msg)
            logStore.record("OAuth", msg, LogSeverity.WARNING)
            return
        }

        cancelPendingSignIn(silent = true)

        secretStore.putString(KEY_CLIENT_ID, cleanClientId)
        val effectiveClientSecret: String? = when {
            clearClientSecret || mode == RedirectMode.ANDROID_CUSTOM_URI -> {
                secretStore.remove(KEY_CLIENT_SECRET)
                null
            }
            !clientSecretInput.isNullOrBlank() -> {
                val trimmed = clientSecretInput.trim()
                secretStore.putString(KEY_CLIENT_SECRET, trimmed)
                trimmed
            }
            else -> secretStore.getString(KEY_CLIENT_SECRET)?.takeIf { it.isNotBlank() }
        }
        preferences.setRedirectMode(mode)

        val codeVerifier = randomUrlSafeString(64)
        val codeChallenge = sha256Base64Url(codeVerifier)
        val state = randomUrlSafeString(32)

        _accountState.value = OAuthAccountState.Authorizing

        when (mode) {
            RedirectMode.DESKTOP_LOOPBACK -> startLoopbackSignIn(
                launcherContext = launcherContext,
                clientId = cleanClientId,
                clientSecret = effectiveClientSecret,
                codeVerifier = codeVerifier,
                codeChallenge = codeChallenge,
                state = state,
            )
            RedirectMode.ANDROID_CUSTOM_URI -> startCustomUriSignIn(
                launcherContext = launcherContext,
                clientId = cleanClientId,
                codeVerifier = codeVerifier,
                codeChallenge = codeChallenge,
                state = state,
            )
        }
    }

    private fun startLoopbackSignIn(
        launcherContext: Context,
        clientId: String,
        clientSecret: String?,
        codeVerifier: String,
        codeChallenge: String,
        state: String,
    ) {
        activeLoopbackJob = scope.launch {
            val serverSocket = try {
                ServerSocket(0, 4, InetAddress.getByName("127.0.0.1")).apply {
                    soTimeout = LOOPBACK_TIMEOUT_MS
                }
            } catch (e: IOException) {
                failAuth(appContext.getString(R.string.err_oauth_failed, e.message ?: "loopback socket error"))
                return@launch
            }
            activeServerSocket = serverSocket

            val port = serverSocket.localPort
            val redirectUri = "http://127.0.0.1:$port/callback"
            val authUri = buildAuthorizationUri(
                clientId = clientId,
                redirectUri = redirectUri,
                codeChallenge = codeChallenge,
                state = state,
            )

            logStore.record("OAuth", "Started Google PKCE flow (loopback mode)", LogSeverity.INFO)

            val launched = withContext(Dispatchers.Main) {
                launchBrowser(launcherContext, authUri)
            }
            if (!launched) {
                closeSocketQuietly(serverSocket)
                failAuth(appContext.getString(R.string.err_oauth_failed, "No browser available"))
                return@launch
            }

            try {
                val callbackUri = acceptLoopbackCallback(serverSocket)
                handleAuthorizationCallback(
                    callbackUri = callbackUri,
                    expectedState = state,
                    codeVerifier = codeVerifier,
                    redirectUri = redirectUri,
                    clientId = clientId,
                    clientSecret = clientSecret,
                )
            } catch (_: SocketTimeoutException) {
                failAuth(appContext.getString(R.string.err_oauth_timeout))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (_accountState.value is OAuthAccountState.Authorizing) {
                    failAuth(appContext.getString(R.string.err_oauth_failed, e.message ?: "callback failed"))
                }
            } finally {
                closeSocketQuietly(serverSocket)
                if (activeServerSocket === serverSocket) {
                    activeServerSocket = null
                }
            }
        }
    }

    private fun startCustomUriSignIn(
        launcherContext: Context,
        clientId: String,
        codeVerifier: String,
        codeChallenge: String,
        state: String,
    ) {
        val redirectUri = CUSTOM_REDIRECT_URI
        pendingCustomUriSession = PendingAuthSession(
            state = state,
            codeVerifier = codeVerifier,
            redirectUri = redirectUri,
            clientId = clientId,
            clientSecret = null,
        )
        val authUri = buildAuthorizationUri(
            clientId = clientId,
            redirectUri = redirectUri,
            codeChallenge = codeChallenge,
            state = state,
        )
        logStore.record("OAuth", "Started Google PKCE flow (custom URI mode)", LogSeverity.INFO)
        if (!launchBrowser(launcherContext, authUri)) {
            pendingCustomUriSession = null
            failAuth(appContext.getString(R.string.err_oauth_failed, "No browser available"))
        }
    }

    /** Called by [OAuthCallbackActivity] when `com.visorapps.ytmusic:/oauth2redirect` returns from Google. */
    fun handleCustomUriCallback(uri: Uri) {
        val session = pendingCustomUriSession
        pendingCustomUriSession = null
        if (session == null) {
            logStore.record("OAuth", "Ignored unexpected OAuth redirect", LogSeverity.WARNING)
            return
        }
        scope.launch {
            handleAuthorizationCallback(
                callbackUri = uri,
                expectedState = session.state,
                codeVerifier = session.codeVerifier,
                redirectUri = session.redirectUri,
                clientId = session.clientId,
                clientSecret = session.clientSecret,
            )
        }
    }

    fun cancelPendingSignIn(silent: Boolean = false) {
        pendingCustomUriSession = null
        activeLoopbackJob?.cancel()
        activeLoopbackJob = null
        activeServerSocket?.let { closeSocketQuietly(it) }
        activeServerSocket = null
        if (_accountState.value is OAuthAccountState.Authorizing) {
            _accountState.value = loadInitialState()
            if (!silent) {
                logStore.record("OAuth", appContext.getString(R.string.err_oauth_cancelled), LogSeverity.INFO)
            }
        }
    }

    /**
     * Returns a fresh, valid OAuth Bearer access token, automatically refreshing via `refresh_token`
     * before expiry. Returns `null` when signed out or when refresh fails with `invalid_grant`.
     * Throws [IOException] on transient network errors without deleting stored credentials.
     */
    suspend fun getValidAccessToken(): String? = tokenMutex.withLock {
        val currentToken = secretStore.getString(KEY_ACCESS_TOKEN)
        val expiresAt = secretStore.getLong(KEY_EXPIRES_AT_MS, 0L)
        if (!currentToken.isNullOrBlank() && System.currentTimeMillis() + REFRESH_SKEW_MS < expiresAt) {
            return@withLock currentToken
        }

        val refreshToken = secretStore.getString(KEY_REFRESH_TOKEN) ?: return@withLock null
        val clientId = secretStore.getString(KEY_CLIENT_ID) ?: return@withLock null
        val clientSecret = secretStore.getString(KEY_CLIENT_SECRET)?.takeIf { it.isNotBlank() }

        refreshAccessTokenLocked(
            refreshToken = refreshToken,
            clientId = clientId,
            clientSecret = clientSecret,
        )
    }

    suspend fun signOut() {
        cancelPendingSignIn(silent = true)
        val tokenToRevoke = tokenMutex.withLock {
            val token = secretStore.getString(KEY_REFRESH_TOKEN)
                ?: secretStore.getString(KEY_ACCESS_TOKEN)
            clearTokensOnly()
            token
        }
        preferences.setChannelTitle(null)
        _accountState.value = OAuthAccountState.SignedOut

        if (!tokenToRevoke.isNullOrBlank()) {
            withContext(Dispatchers.IO) {
                runCatching { revokeTokenOnGoogle(tokenToRevoke) }
            }
        }
        logStore.record("OAuth", "Signed out and cleared encrypted OAuth tokens", LogSeverity.INFO)
    }

    override fun close() {
        cancelPendingSignIn(silent = true)
        scope.cancel()
    }

    private suspend fun handleAuthorizationCallback(
        callbackUri: Uri?,
        expectedState: String,
        codeVerifier: String,
        redirectUri: String,
        clientId: String,
        clientSecret: String?,
    ) {
        if (callbackUri == null) {
            failAuth(appContext.getString(R.string.err_oauth_cancelled))
            return
        }
        val returnedError = callbackUri.getQueryParameter("error")
        if (!returnedError.isNullOrBlank()) {
            if (returnedError == "access_denied") {
                _accountState.value = loadInitialState()
                logStore.record("OAuth", appContext.getString(R.string.err_oauth_cancelled), LogSeverity.WARNING)
            } else {
                failAuth(appContext.getString(R.string.err_oauth_failed, returnedError))
            }
            return
        }

        val returnedState = callbackUri.getQueryParameter("state")
        if (returnedState != expectedState) {
            failAuth(appContext.getString(R.string.err_oauth_state_mismatch))
            return
        }

        val authCode = callbackUri.getQueryParameter("code")
        if (authCode.isNullOrBlank()) {
            failAuth(appContext.getString(R.string.err_oauth_failed, "missing authorization code"))
            return
        }

        exchangeAuthorizationCode(
            authCode = authCode,
            codeVerifier = codeVerifier,
            redirectUri = redirectUri,
            clientId = clientId,
            clientSecret = clientSecret,
        )
    }

    private suspend fun exchangeAuthorizationCode(
        authCode: String,
        codeVerifier: String,
        redirectUri: String,
        clientId: String,
        clientSecret: String?,
    ) {
        val params = buildMap {
            put("code", authCode)
            put("client_id", clientId)
            if (!clientSecret.isNullOrBlank()) put("client_secret", clientSecret)
            put("redirect_uri", redirectUri)
            put("grant_type", "authorization_code")
            put("code_verifier", codeVerifier)
        }

        val (httpCode, response) = try {
            postForm(TOKEN_ENDPOINT, params)
        } catch (e: IOException) {
            failAuth(appContext.getString(R.string.err_oauth_failed, e.message ?: "network error"))
            return
        }

        val accessToken = response.accessToken
        if (httpCode !in 200..299 || accessToken.isNullOrBlank()) {
            val detail = response.errorDescription ?: response.error ?: "HTTP $httpCode"
            failAuth(appContext.getString(R.string.err_oauth_failed, detail))
            return
        }

        tokenMutex.withLock {
            persistTokensLocked(
                accessToken = accessToken,
                refreshToken = response.refreshToken,
                expiresInSeconds = response.expiresInSeconds ?: 3600L,
            )
        }
        _accountState.value = OAuthAccountState.SignedIn(preferences.channelTitle.value)
        logStore.record("OAuth", "Google sign-in succeeded (youtube.readonly)", LogSeverity.SUCCESS)

        runCatching { onSignedInHook?.invoke() }
    }

    private suspend fun refreshAccessTokenLocked(
        refreshToken: String,
        clientId: String,
        clientSecret: String?,
    ): String? {
        val params = buildMap {
            put("client_id", clientId)
            if (!clientSecret.isNullOrBlank()) put("client_secret", clientSecret)
            put("refresh_token", refreshToken)
            put("grant_type", "refresh_token")
        }

        val (httpCode, response) = withContext(Dispatchers.IO) {
            postForm(TOKEN_ENDPOINT, params)
        }

        val newAccessToken = response.accessToken
        if (httpCode in 200..299 && !newAccessToken.isNullOrBlank()) {
            persistTokensLocked(
                accessToken = newAccessToken,
                refreshToken = response.refreshToken,
                expiresInSeconds = response.expiresInSeconds ?: 3600L,
            )
            logStore.record("OAuth", "Refreshed Google OAuth access token", LogSeverity.INFO)
            return newAccessToken
        }

        if (httpCode == 400 && response.error == "invalid_grant") {
            clearTokensOnly()
            preferences.setChannelTitle(null)
            _accountState.value = OAuthAccountState.SignedOut
            logStore.record("OAuth", "Google OAuth session expired; please sign in again", LogSeverity.WARNING)
            return null
        }

        throw IOException("OAuth token refresh failed (HTTP $httpCode: ${response.error ?: "unknown"})")
    }

    private fun persistTokensLocked(
        accessToken: String,
        refreshToken: String?,
        expiresInSeconds: Long,
    ) {
        val expiresAtMs = System.currentTimeMillis() + (expiresInSeconds.coerceAtLeast(60L) * 1000L)
        secretStore.putString(KEY_ACCESS_TOKEN, accessToken)
        secretStore.putLong(KEY_EXPIRES_AT_MS, expiresAtMs)
        if (!refreshToken.isNullOrBlank()) {
            secretStore.putString(KEY_REFRESH_TOKEN, refreshToken)
        }
    }

    private fun clearTokensOnly() {
        secretStore.remove(KEY_ACCESS_TOKEN, KEY_REFRESH_TOKEN, KEY_EXPIRES_AT_MS)
    }

    private fun acceptLoopbackCallback(serverSocket: ServerSocket): Uri? {
        while (!serverSocket.isClosed) {
            val socket = serverSocket.accept()
            socket.soTimeout = 10_000
            socket.use { client ->
                val reader = BufferedReader(InputStreamReader(client.getInputStream(), Charsets.UTF_8))
                val requestLine = reader.readLine() ?: return@use
                // Drain remaining request headers safely
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) break
                }

                val parts = requestLine.split(' ')
                if (parts.size < 2) return@use
                val target = parts[1]

                if (!target.startsWith("/callback")) {
                    writeHttpResponse(client.getOutputStream(), 404, "text/plain; charset=utf-8", "Not Found")
                    return@use
                }

                val parsedUri = "http://127.0.0.1$target".toUri()
                val hasError = !parsedUri.getQueryParameter("error").isNullOrBlank()
                val html = buildLoopbackHtmlPage(success = !hasError)
                writeHttpResponse(client.getOutputStream(), 200, "text/html; charset=utf-8", html)
                return parsedUri
            }
        }
        return null
    }

    private fun buildLoopbackHtmlPage(success: Boolean): String {
        val title = appContext.getString(R.string.oauth_html_title)
        val body = appContext.getString(
            if (success) R.string.oauth_html_success else R.string.oauth_html_error,
        )
        val buttonLabel = appContext.getString(R.string.oauth_html_return_btn)
        return """
            <!doctype html>
            <html>
            <head>
              <meta charset="utf-8">
              <meta name="viewport" content="width=device-width,initial-scale=1">
              <title>$title</title>
              <style>
                body{margin:0;min-height:100vh;display:flex;align-items:center;justify-content:center;
                     background:#000;color:#f5f6f8;font-family:system-ui,-apple-system,sans-serif;padding:24px;}
                .card{max-width:360px;background:#141416;border:1px solid #2a2c32;border-radius:20px;
                      padding:24px;text-align:center;}
                h1{font-size:18px;margin:0 0 12px;}
                p{font-size:14px;color:#a0a6b0;line-height:1.5;margin:0 0 20px;}
                a{display:inline-block;background:#ff3b5c;color:#fff;text-decoration:none;
                  font-weight:600;padding:12px 20px;border-radius:12px;}
              </style>
            </head>
            <body>
              <div class="card">
                <h1>$title</h1>
                <p>$body</p>
                <a href="$LOOPBACK_DONE_URI">$buttonLabel</a>
              </div>
              <script>window.location.replace("$LOOPBACK_DONE_URI");</script>
            </body>
            </html>
        """.trimIndent()
    }

    private fun writeHttpResponse(
        output: java.io.OutputStream,
        statusCode: Int,
        contentType: String,
        body: String,
    ) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val statusText = if (statusCode == 200) "OK" else "Not Found"
        val headers = buildString {
            append("HTTP/1.1 $statusCode $statusText\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(headers.toByteArray(Charsets.US_ASCII))
        output.write(bytes)
        output.flush()
    }

    private fun buildAuthorizationUri(
        clientId: String,
        redirectUri: String,
        codeChallenge: String,
        state: String,
    ): Uri = AUTH_ENDPOINT.toUri().buildUpon()
        .appendQueryParameter("client_id", clientId)
        .appendQueryParameter("redirect_uri", redirectUri)
        .appendQueryParameter("response_type", "code")
        .appendQueryParameter("scope", YOUTUBE_READONLY_SCOPE)
        .appendQueryParameter("code_challenge", codeChallenge)
        .appendQueryParameter("code_challenge_method", "S256")
        .appendQueryParameter("state", state)
        .appendQueryParameter("access_type", "offline")
        .appendQueryParameter("prompt", "consent")
        .build()

    private fun launchBrowser(context: Context, uri: Uri): Boolean {
        try {
            val customTabs = CustomTabsIntent.Builder()
                .setShowTitle(true)
                .build()
            if (context !is Activity) {
                customTabs.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            customTabs.launchUrl(context, uri)
            return true
        } catch (_: ActivityNotFoundException) {
            // Fall through to generic browser intent
        } catch (_: Exception) {
            // Fall through to generic browser intent
        }

        return try {
            val fallback = Intent(Intent.ACTION_VIEW, uri).apply {
                if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(fallback)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun postForm(endpoint: String, params: Map<String, String>): Pair<Int, OAuthTokenResponse> {
        val body = params.entries.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }.toByteArray(Charsets.UTF_8)

        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = HTTP_TIMEOUT_MS
            readTimeout = HTTP_TIMEOUT_MS
            doOutput = true
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            setRequestProperty("Accept", "application/json")
        }

        return try {
            connection.outputStream.use { it.write(body) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val raw = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            val parsed = runCatching { json.decodeFromString(OAuthTokenResponse.serializer(), raw) }
                .getOrElse { OAuthTokenResponse(error = "parse_error", errorDescription = "HTTP $code") }
            code to parsed
        } finally {
            connection.disconnect()
        }
    }

    private fun revokeTokenOnGoogle(token: String) {
        val body = "token=${URLEncoder.encode(token, "UTF-8")}".toByteArray(Charsets.UTF_8)
        val connection = (URL(REVOKE_ENDPOINT).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = HTTP_TIMEOUT_MS
            readTimeout = HTTP_TIMEOUT_MS
            doOutput = true
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        }
        try {
            connection.outputStream.use { it.write(body) }
            connection.responseCode
        } finally {
            connection.disconnect()
        }
    }

    private fun failAuth(message: String) {
        _accountState.value = OAuthAccountState.Error(message)
        logStore.record("OAuth", message, LogSeverity.ERROR)
    }

    private fun randomUrlSafeString(byteCount: Int): String {
        val bytes = ByteArray(byteCount)
        secureRandom.nextBytes(bytes)
        return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    private fun sha256Base64Url(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.US_ASCII))
        return Base64.encodeToString(digest, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    private fun closeSocketQuietly(socket: ServerSocket) {
        runCatching { socket.close() }
    }

    private data class PendingAuthSession(
        val state: String,
        val codeVerifier: String,
        val redirectUri: String,
        val clientId: String,
        val clientSecret: String?,
    )

    companion object {
        const val CUSTOM_SCHEME = "com.visorapps.ytmusic"
        const val CUSTOM_REDIRECT_PATH = "/oauth2redirect"
        const val LOOPBACK_DONE_PATH = "/oauth2done"
        const val CUSTOM_REDIRECT_URI = "$CUSTOM_SCHEME:$CUSTOM_REDIRECT_PATH"
        const val LOOPBACK_DONE_URI = "$CUSTOM_SCHEME:$LOOPBACK_DONE_PATH"

        private const val AUTH_ENDPOINT = "https://accounts.google.com/o/oauth2/v2/auth"
        private const val TOKEN_ENDPOINT = "https://oauth2.googleapis.com/token"
        private const val REVOKE_ENDPOINT = "https://oauth2.googleapis.com/revoke"
        private const val YOUTUBE_READONLY_SCOPE = "https://www.googleapis.com/auth/youtube.readonly"

        private const val LOOPBACK_TIMEOUT_MS = 180_000
        private const val HTTP_TIMEOUT_MS = 15_000
        private const val REFRESH_SKEW_MS = 60_000L

        private const val KEY_CLIENT_ID = "oauth_client_id"
        private const val KEY_CLIENT_SECRET = "oauth_client_secret"
        private const val KEY_ACCESS_TOKEN = "oauth_access_token"
        private const val KEY_REFRESH_TOKEN = "oauth_refresh_token"
        private const val KEY_EXPIRES_AT_MS = "oauth_expires_at_ms"
        private const val KEY_API_KEY = "youtube_api_key"
    }
}
