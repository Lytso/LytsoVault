/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 * AndroidKeyStore AES-256-GCM encrypted secret storage (excluded from backup).
 */
package com.lytso.vault.cloudsync;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import com.lytso.vault.crypto.Bytes;

import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

public final class VaultSecretStore {
    public static final String KEY_S3_ACCESS_KEY = "s3_access";
    public static final String KEY_S3_SECRET_KEY = "s3_secret";
    public static final String KEY_WEBDAV_USER = "dav_user";
    public static final String KEY_WEBDAV_PASSWORD = "dav_pass";
    public static final String KEY_DRIVE_ACCESS = "drive_access";
    public static final String KEY_DRIVE_REFRESH = "drive_refresh";
    public static final String KEY_DRIVE_EXPIRY = "drive_expiry";
    public static final String KEY_DRIVE_VERIFIER = "drive_verifier";

    private static final String PREFS_NAME = "lytsovault_secrets";
    private static final String KEY_ALIAS = "lytsovault_cs_master_v2";
    private static final String ANDROID_KS = "AndroidKeyStore";

    private final SharedPreferences prefs;

    public VaultSecretStore(Context context) {
        this.prefs = context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    private SecretKey getOrCreateKey() throws Exception {
        KeyStore ks = KeyStore.getInstance(ANDROID_KS);
        ks.load(null);
        if (ks.containsAlias(KEY_ALIAS)) {
            return (SecretKey) ks.getKey(KEY_ALIAS, null);
        }
        KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KS);
        kg.init(new KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build());
        return kg.generateKey();
    }

    public synchronized void putSecret(String vaultId, String field, String value) {
        String key = vaultId + ":" + field;
        if (value == null || value.isEmpty()) {
            prefs.edit().remove(key).apply();
            return;
        }
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, getOrCreateKey());
            byte[] iv = c.getIV();
            byte[] ct = c.doFinal(Bytes.utf8(value));
            String packed = Bytes.toBase64(iv) + ":" + Bytes.toBase64(ct);
            prefs.edit().putString(key, packed).apply();
        } catch (Exception e) {
            throw new IllegalStateException("Keystore encrypt failed", e);
        }
    }

    public synchronized String getSecret(String vaultId, String field) {
        String packed = prefs.getString(vaultId + ":" + field, null);
        if (packed == null || !packed.contains(":")) return "";
        try {
            int sep = packed.indexOf(':');
            byte[] iv = Bytes.fromBase64(packed.substring(0, sep));
            byte[] ct = Bytes.fromBase64(packed.substring(sep + 1));
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, getOrCreateKey(), new GCMParameterSpec(128, iv));
            return new String(c.doFinal(ct), "UTF-8");
        } catch (Exception e) {
            return "";
        }
    }
}
