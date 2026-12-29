package com.movtery.zalithlauncher.feature.accounts.elyby

import android.content.Context
import com.google.gson.JsonParser
import com.movtery.zalithlauncher.R
import com.movtery.zalithlauncher.feature.accounts.AccountType
import com.movtery.zalithlauncher.feature.accounts.AccountUtils
import com.movtery.zalithlauncher.feature.log.Logging
import com.movtery.zalithlauncher.task.Task
import com.movtery.zalithlauncher.task.TaskExecutors
import com.movtery.zalithlauncher.utils.security.SecureTokenStore
import net.kdt.pojavlaunch.authenticator.listener.DoneListener
import net.kdt.pojavlaunch.authenticator.listener.ErrorListener
import net.kdt.pojavlaunch.value.MinecraftAccount
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * Ely.by OAuth2 account support.
 *
 * Flow (adapted from MojoLauncher's Ely.by implementation, GPL-3.0):
 *  1. The user authorizes in a WebView ([AUTHORIZE_URL]); the redirect to
 *     [REDIRECT_URI] is intercepted to obtain an authorization code.
 *  2. The code is exchanged at [TOKEN_URL] for access/refresh tokens.
 *  3. [INFO_URL] yields the Ely profile (uuid + username).
 *  4. Launching goes through the existing authlib-injector path with the
 *     Ely.by server ([SERVER_URL]) as otherBaseUrl, exactly like other
 *     external Yggdrasil accounts.
 *
 * The refresh token is stored only in [SecureTokenStore] (AndroidKeyStore
 * encrypted); the short-lived access token lives in the transient
 * [MinecraftAccount.elyAccessToken] field and is refreshed before launch.
 */
object ElyByAuth {
    // OAuth client registered for launcher use; published in MojoLauncher's
    // open-source client (see README credits). The app has no backend of its
    // own, so the same public client is used with in-WebView redirect capture.
    private const val CLIENT_ID = "mojolauncher2"
    private const val CLIENT_SECRET = "o14Zb2Zzj0_k6o4kN0t1mIEhoQxeayn8hYi5VSX2q3NXrdQm5T2Q6wqsCfpv1vhu"

    const val REDIRECT_URI = "internalredirect://complete"
    const val AUTHORIZE_URL = "https://account.ely.by/oauth2/v1" +
        "?client_id=$CLIENT_ID" +
        "&redirect_uri=internalredirect%3A%2F%2Fcomplete" +
        "&response_type=code" +
        "&scope=account_info%20offline_access%20minecraft_server_session"
    const val SERVER_URL = "https://ely.by"

    private const val TOKEN_URL = "https://account.ely.by/api/oauth2/v1/token"
    private const val INFO_URL = "https://account.ely.by/api/account/v1/info"

    fun createAccount(context: Context, code: String?, doneListener: DoneListener, errorListener: ErrorListener) {
        if (code.isNullOrBlank()) {
            errorListener.onLoginError(IllegalStateException("Missing Ely.by authorization code"))
            return
        }
        Task.runTask {
            val tokens = exchangeTokens(isRefresh = false, codeOrRefreshToken = code)
            val info = fetchAccountInfo(tokens.accessToken)
            val account = MinecraftAccount()
            fillAccount(context, account, tokens, info)
            SecureTokenStore.saveRefreshToken(context, account.uniqueUUID, tokens.refreshToken)
            account.save()
            account.updateOtherSkin()
            account
        }.ended(TaskExecutors.getAndroidUI()) { account ->
            account?.let { doneListener.onLoginDone(it) }
        }.onThrowable { throwable ->
            Logging.e("ElyByAuth", "Login failed", throwable)
            errorListener.onLoginError(throwable)
        }.execute()
    }

    fun refreshAccount(context: Context, account: MinecraftAccount, doneListener: DoneListener, errorListener: ErrorListener) {
        Task.runTask {
            val storedRefreshToken = SecureTokenStore.getRefreshToken(context, account.uniqueUUID)
                ?: throw IllegalStateException(context.getString(R.string.elyby_session_expired))
            val tokens = exchangeTokens(isRefresh = true, codeOrRefreshToken = storedRefreshToken)
            val info = runCatching { fetchAccountInfo(tokens.accessToken) }.getOrNull()
            fillAccount(context, account, tokens, info)
            if (tokens.refreshToken.isNotBlank()) {
                SecureTokenStore.saveRefreshToken(context, account.uniqueUUID, tokens.refreshToken)
            }
            account.save()
            account
        }.ended(TaskExecutors.getAndroidUI()) { refreshed ->
            refreshed?.let { doneListener.onLoginDone(it) }
        }.onThrowable { throwable ->
            errorListener.onLoginError(throwable)
        }.execute()
    }

    private fun fillAccount(
        context: Context,
        account: MinecraftAccount,
        tokens: TokenData,
        info: AccountInfo?
    ) {
        account.accountType = AccountType.ELY_BY.type
        account.otherBaseUrl = AccountUtils.tryGetFullServerUrl(SERVER_URL)
        if (info != null) {
            account.username = info.username
            if (info.uuid.isNotBlank()) {
                account.profileId = normalizeUuid(info.uuid)
            }
        }
        account.otherAccount = account.username
        account.otherPassword = ""
        account.clientToken = "0"
        // Never persist the access token in the account JSON: keep it only in
        // the transient field (and the refresh token encrypted in the store).
        account.accessToken = "0"
        account.elyAccessToken = tokens.accessToken
        account.elyTokenExpiresAt =
            System.currentTimeMillis() + tokens.expiresInSec.coerceAtLeast(0) * 1000L
        account.xuid = null
    }

    fun isTokenExpired(account: MinecraftAccount): Boolean {
        return account.elyTokenExpiresAt <= System.currentTimeMillis()
    }

    fun normalizeUuid(uuid: String): String {
        val trimmed = uuid.trim()
        return if (trimmed.length == 32 && !trimmed.contains("-")) {
            "${trimmed.substring(0, 8)}-${trimmed.substring(8, 12)}-" +
                "${trimmed.substring(12, 16)}-${trimmed.substring(16, 20)}-" +
                trimmed.substring(20, 32)
        } else {
            trimmed
        }
    }

    private data class TokenData(
        val accessToken: String,
        val refreshToken: String,
        val expiresInSec: Long
    )

    private data class AccountInfo(
        val uuid: String,
        val username: String
    )

    private fun exchangeTokens(isRefresh: Boolean, codeOrRefreshToken: String): TokenData {
        val formData = convertToFormData(
            "client_id", CLIENT_ID,
            "client_secret", CLIENT_SECRET,
            "redirect_uri", REDIRECT_URI,
            if (isRefresh) "refresh_token" else "code", codeOrRefreshToken,
            "grant_type", if (isRefresh) "refresh_token" else "authorization_code"
        )
        val connection = (URL(TOKEN_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            setRequestProperty("charset", "utf-8")
            setRequestProperty("Content-Length", formData.toByteArray(StandardCharsets.UTF_8).size.toString())
            useCaches = false
            doInput = true
            doOutput = true
        }
        connection.outputStream.use { it.write(formData.toByteArray(StandardCharsets.UTF_8)) }
        val body = try {
            val stream = if (connection.responseCode in 200..299) {
                connection.inputStream
            } else {
                connection.errorStream
            }
            stream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() } ?: ""
        } finally {
            connection.disconnect()
        }
        if (connection.responseCode !in 200..299) {
            throw IOException("Ely.by token request failed (HTTP ${connection.responseCode}): $body")
        }
        val json = JsonParser.parseString(body).asJsonObject
        val accessToken = json.get("access_token")?.asString
            ?: throw IOException("Ely.by token response missing access_token")
        return TokenData(
            accessToken = accessToken,
            refreshToken = json.get("refresh_token")?.asString ?: "",
            expiresInSec = runCatching { json.get("expires_in")?.asLong ?: 0L }.getOrDefault(0L)
        )
    }

    private fun fetchAccountInfo(accessToken: String): AccountInfo {
        val connection = (URL(INFO_URL).openConnection() as HttpURLConnection).apply {
            setRequestProperty("Authorization", "Bearer $accessToken")
            useCaches = false
        }
        val body = try {
            val stream = if (connection.responseCode in 200..299) {
                connection.inputStream
            } else {
                connection.errorStream
            }
            stream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() } ?: ""
        } finally {
            connection.disconnect()
        }
        if (connection.responseCode !in 200..299) {
            throw IOException("Ely.by account info failed (HTTP ${connection.responseCode}): $body")
        }
        val json = JsonParser.parseString(body).asJsonObject
        return AccountInfo(
            uuid = json.get("uuid")?.asString ?: "",
            username = json.get("username")?.asString ?: ""
        )
    }

    private fun convertToFormData(vararg data: String): String {
        val builder = StringBuilder()
        var i = 0
        while (i < data.size) {
            if (builder.isNotEmpty()) builder.append("&")
            builder.append(URLEncoder.encode(data[i], StandardCharsets.UTF_8.name()))
            builder.append("=")
            builder.append(URLEncoder.encode(data[i + 1], StandardCharsets.UTF_8.name()))
            i += 2
        }
        return builder.toString()
    }
}
