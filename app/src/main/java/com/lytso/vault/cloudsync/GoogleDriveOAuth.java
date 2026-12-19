/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 * Google OAuth2 PKCE S256 over native browser Intent + HttpsURLConnection (zero androidx.browser).
 */
package com.lytso.vault.cloudsync;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import com.lytso.vault.crypto.Bytes;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.security.SecureRandom;
import org.json.JSONObject;

public final class GoogleDriveOAuth {
    private static final String REDIRECT_URI = "com.lytso.vault://oauth2redirect";
    private static final String SCOPE = "https://www.googleapis.com/auth/drive.file";
    private static final String AUTH_URL = "https://accounts.google.com/o/oauth2/v2/auth";
    private static final String TOKEN_URL = "https://oauth2.googleapis.com/token";

    private final VaultSecretStore secretStore;

    public GoogleDriveOAuth(VaultSecretStore secretStore) {
        this.secretStore = secretStore;
    }

    public boolean isConnected(String vaultId) {
        return !secretStore.getSecret(vaultId, VaultSecretStore.KEY_DRIVE_REFRESH).isEmpty();
    }

    public void launchAuthorization(Context context, String vaultId, String clientId) {
        byte[] raw = new byte[32];
        new SecureRandom().nextBytes(raw);
        String verifier = Bytes.toBase64UrlNoPad(raw);
        String challenge = Bytes.toBase64UrlNoPad(Bytes.sha256(Bytes.utf8(verifier)));
        secretStore.putSecret(vaultId, VaultSecretStore.KEY_DRIVE_VERIFIER, verifier);

        Uri uri = Uri.parse(AUTH_URL).buildUpon()
                .appendQueryParameter("client_id", clientId)
                .appendQueryParameter("redirect_uri", REDIRECT_URI)
                .appendQueryParameter("response_type", "code")
                .appendQueryParameter("scope", SCOPE)
                .appendQueryParameter("access_type", "offline")
                .appendQueryParameter("prompt", "consent")
                .appendQueryParameter("code_challenge", challenge)
                .appendQueryParameter("code_challenge_method", "S256")
                .build();
        context.startActivity(new Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    public void handleRedirect(String vaultId, String clientId, Uri data) throws Exception {
        String err = data.getQueryParameter("error");
        if (err != null && !err.isEmpty()) throw new IllegalStateException("OAuth error: " + err);
        String code = data.getQueryParameter("code");
        if (code == null || code.isEmpty()) throw new IllegalStateException("Missing OAuth code");
        String verifier = secretStore.getSecret(vaultId, VaultSecretStore.KEY_DRIVE_VERIFIER);

        String body = "grant_type=authorization_code"
                + "&code=" + enc(code)
                + "&client_id=" + enc(clientId)
                + "&redirect_uri=" + enc(REDIRECT_URI)
                + "&code_verifier=" + enc(verifier);
        JSONObject tok = postForm(TOKEN_URL, body);
        saveTokens(vaultId, tok);
    }

    public String getValidAccessToken(String vaultId, String clientId) throws Exception {
        String access = secretStore.getSecret(vaultId, VaultSecretStore.KEY_DRIVE_ACCESS);
        String expStr = secretStore.getSecret(vaultId, VaultSecretStore.KEY_DRIVE_EXPIRY);
        long exp = 0L;
        try { exp = Long.parseLong(expStr); } catch (Exception ignored) {}
        if (!access.isEmpty() && System.currentTimeMillis() < exp - 60000L) {
            return access;
        }
        String refresh = secretStore.getSecret(vaultId, VaultSecretStore.KEY_DRIVE_REFRESH);
        if (refresh.isEmpty()) throw new IllegalStateException("Google Drive not connected");
        String body = "grant_type=refresh_token"
                + "&refresh_token=" + enc(refresh)
                + "&client_id=" + enc(clientId);
        JSONObject tok = postForm(TOKEN_URL, body);
        saveTokens(vaultId, tok);
        return secretStore.getSecret(vaultId, VaultSecretStore.KEY_DRIVE_ACCESS);
    }

    private void saveTokens(String vaultId, JSONObject tok) {
        String access = tok.optString("access_token", "");
        String refresh = tok.optString("refresh_token", "");
        long expiresIn = tok.optLong("expires_in", 3600L);
        if (!access.isEmpty()) {
            secretStore.putSecret(vaultId, VaultSecretStore.KEY_DRIVE_ACCESS, access);
            secretStore.putSecret(vaultId, VaultSecretStore.KEY_DRIVE_EXPIRY,
                    String.valueOf(System.currentTimeMillis() + expiresIn * 1000L));
        }
        if (!refresh.isEmpty()) {
            secretStore.putSecret(vaultId, VaultSecretStore.KEY_DRIVE_REFRESH, refresh);
        }
    }

    private static JSONObject postForm(String urlStr, String formBody) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setRequestMethod("POST");
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(20000);
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
        try {
            byte[] b = Bytes.utf8(formBody);
            OutputStream os = conn.getOutputStream();
            os.write(b);
            os.flush();
            os.close();
            int code = conn.getResponseCode();
            InputStream in = code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int r;
            while (in != null && (r = in.read(buf)) > 0) out.write(buf, 0, r);
            String txt = out.toString("UTF-8");
            if (code < 200 || code >= 300) throw new IllegalStateException("Token HTTP " + code + ": " + txt);
            return new JSONObject(txt);
        } finally {
            conn.disconnect();
        }
    }

    private static String enc(String s) throws Exception {
        return URLEncoder.encode(s == null ? "" : s, "UTF-8");
    }
}
