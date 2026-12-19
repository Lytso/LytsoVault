/*
 * Copyright 2026 Lytso.
 *
 * This file is part of LytsoVault.
 *
 * LytsoVault is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package com.lytso.vault.cloudsync

import android.content.Context
import android.net.Uri
import android.util.Base64
import androidx.browser.customtabs.CustomTabsIntent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Handles Google Drive OAuth2 Authorization Code + PKCE (S256) flow using the
 * minimal visible `drive.file` scope. No embedded client secret required.
 */
class GoogleDriveOAuthHelper(
    private val secretStore: VaultSecretStore,
    private val client: OkHttpClient = CloudHttpClient.shared
) {
    private val pkcePrefsKey = "drive_pkce_verifier"
    private val statePrefsKey = "drive_oauth_state"

    fun launchAuthorization(context: Context, vaultId: String, clientId: String) {
        require(clientId.isNotBlank()) { "Google OAuth Client ID is required" }
        val verifierBytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val codeVerifier = Base64.encodeToString(
            verifierBytes,
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        )
        val challengeDigest = MessageDigest.getInstance("SHA-256")
            .digest(codeVerifier.toByteArray(Charsets.US_ASCII))
        val codeChallenge = Base64.encodeToString(
            challengeDigest,
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        )
        val stateBytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val state = Base64.encodeToString(
            stateBytes,
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        )

        secretStore.putSecret(vaultId, pkcePrefsKey, codeVerifier)
        secretStore.putSecret(vaultId, statePrefsKey, state)

        val authUri = Uri.parse(AUTH_ENDPOINT).buildUpon()
            .appendQueryParameter("client_id", clientId.trim())
            .appendQueryParameter("redirect_uri", GoogleDriveProvider.REDIRECT_URI)
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("scope", GoogleDriveProvider.SCOPE_DRIVE_FILE)
            .appendQueryParameter("access_type", "offline")
            .appendQueryParameter("prompt", "consent")
            .appendQueryParameter("code_challenge", codeChallenge)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("state", state)
            .build()

        CustomTabsIntent.Builder().build().launchUrl(context, authUri)
    }

    suspend fun handleRedirect(
        vaultId: String,
        clientId: String,
        redirectUri: Uri
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val error = redirectUri.getQueryParameter("error")
            if (!error.isNullOrBlank()) {
                throw IOException("OAuth canceled or denied: $error")
            }
            val code = redirectUri.getQueryParameter("code")
                ?: throw IOException("Missing OAuth authorization code")
            val returnedState = redirectUri.getQueryParameter("state")
            val expectedState = secretStore.getSecret(vaultId, statePrefsKey)
            if (expectedState.isNotEmpty() && returnedState != expectedState) {
                throw SecurityException("OAuth state mismatch")
            }
            val verifier = secretStore.getSecret(vaultId, pkcePrefsKey)
            if (verifier.isEmpty()) {
                throw IOException("Missing PKCE verifier; restart sign-in")
            }

            val body = FormBody.Builder()
                .add("client_id", clientId.trim())
                .add("code", code)
                .add("code_verifier", verifier)
                .add("grant_type", "authorization_code")
                .add("redirect_uri", GoogleDriveProvider.REDIRECT_URI)
                .build()
            val req = Request.Builder().url(TOKEN_ENDPOINT).post(body).build()
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (resp.code != 200) {
                    throw IOException("OAuth token exchange failed (HTTP ${resp.code})")
                }
                storeTokens(vaultId, JSONObject(raw))
                secretStore.putSecret(vaultId, pkcePrefsKey, "")
                secretStore.putSecret(vaultId, statePrefsKey, "")
            }
        }
    }

    suspend fun getValidAccessToken(vaultId: String, clientId: String): String =
        withContext(Dispatchers.IO) {
            val token = secretStore.getSecret(vaultId, VaultSecretStore.KEY_DRIVE_ACCESS_TOKEN)
            val expiresAt = secretStore.getSecret(vaultId, VaultSecretStore.KEY_DRIVE_TOKEN_EXPIRES_AT)
                .toLongOrNull() ?: 0L
            if (token.isNotEmpty() && System.currentTimeMillis() + 60_000L < expiresAt) {
                return@withContext token
            }

            val refreshToken = secretStore.getSecret(vaultId, VaultSecretStore.KEY_DRIVE_REFRESH_TOKEN)
            if (refreshToken.isEmpty()) {
                throw IOException("Google Drive not connected; sign in first")
            }
            val body = FormBody.Builder()
                .add("client_id", clientId.trim())
                .add("refresh_token", refreshToken)
                .add("grant_type", "refresh_token")
                .build()
            val req = Request.Builder().url(TOKEN_ENDPOINT).post(body).build()
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (resp.code != 200) {
                    throw IOException("Google Drive token refresh failed (HTTP ${resp.code})")
                }
                val json = JSONObject(raw)
                storeTokens(vaultId, json)
                json.getString("access_token")
            }
        }

    fun isConnected(vaultId: String): Boolean {
        return secretStore.getSecret(vaultId, VaultSecretStore.KEY_DRIVE_REFRESH_TOKEN).isNotEmpty() ||
            secretStore.getSecret(vaultId, VaultSecretStore.KEY_DRIVE_ACCESS_TOKEN).isNotEmpty()
    }

    private fun storeTokens(vaultId: String, json: JSONObject) {
        val access = json.getString("access_token")
        val expiresInSec = json.optLong("expires_in", 3600L)
        val expiresAt = System.currentTimeMillis() + expiresInSec * 1000L
        secretStore.putSecret(vaultId, VaultSecretStore.KEY_DRIVE_ACCESS_TOKEN, access)
        secretStore.putSecret(vaultId, VaultSecretStore.KEY_DRIVE_TOKEN_EXPIRES_AT, expiresAt.toString())
        val refresh = json.optString("refresh_token")
        if (refresh.isNotEmpty()) {
            secretStore.putSecret(vaultId, VaultSecretStore.KEY_DRIVE_REFRESH_TOKEN, refresh)
        }
    }

    companion object {
        private const val AUTH_ENDPOINT = "https://accounts.google.com/o/oauth2/v2/auth"
        private const val TOKEN_ENDPOINT = "https://oauth2.googleapis.com/token"
    }
}
