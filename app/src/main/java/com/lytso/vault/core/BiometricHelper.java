/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 * Native BiometricPrompt (API 28+) backed by AndroidKeyStore AES-256-GCM. Zero androidx.biometric!
 */
package com.lytso.vault.core;

import android.app.Activity;
import android.content.Context;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.os.Build;
import android.os.CancellationSignal;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import com.lytso.vault.R;
import com.lytso.vault.crypto.Bytes;

import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

public final class BiometricHelper {
    public interface Callback {
        void onSuccess(byte[] decryptedPasswordUtf8);
        void onError(String message);
    }

    private static final String PREFS = "lytsovault_bio";
    private static final String ANDROID_KS = "AndroidKeyStore";
    private static final String ALIAS_PREFIX = "lytsovault_bio_";

    private BiometricHelper() {}

    public static boolean isSupported(Context ctx) {
        if (Build.VERSION.SDK_INT < 28) return false;
        if (Build.VERSION.SDK_INT >= 29) {
            BiometricManager bm = ctx.getSystemService(BiometricManager.class);
            if (bm == null) return false;
            return bm.canAuthenticate() == BiometricManager.BIOMETRIC_SUCCESS;
        }
        return true;
    }

    public static boolean hasStored(Context ctx, String vaultKey) {
        return ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .contains(hashKey(vaultKey));
    }

    public static void clear(Context ctx, String vaultKey) {
        String id = hashKey(vaultKey);
        ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(id).apply();
        try {
            KeyStore ks = KeyStore.getInstance(ANDROID_KS);
            ks.load(null);
            if (ks.containsAlias(ALIAS_PREFIX + id)) ks.deleteEntry(ALIAS_PREFIX + id);
        } catch (Exception ignored) {}
    }

    public static void enrollAndSave(Activity activity, final String vaultKey, final byte[] passwordUtf8, final Callback cb) {
        if (Build.VERSION.SDK_INT < 28) {
            cb.onError(activity.getString(R.string.label_bio_unavailable));
            return;
        }
        try {
            final String id = hashKey(vaultKey);
            KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KS);
            kg.init(new KeyGenParameterSpec.Builder(
                    ALIAS_PREFIX + id,
                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setUserAuthenticationRequired(true)
                    .setKeySize(256)
                    .build());
            SecretKey key = kg.generateKey();
            final Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key);

            showPrompt(activity, cipher, new BiometricPrompt.AuthenticationCallback() {
                @Override
                public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                    try {
                        Cipher c = result.getCryptoObject().getCipher();
                        byte[] ct = c.doFinal(passwordUtf8);
                        String packed = Bytes.toBase64(c.getIV()) + ":" + Bytes.toBase64(ct);
                        SharedPreferences sp = activity.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
                        sp.edit().putString(id, packed).apply();
                        cb.onSuccess(passwordUtf8);
                    } catch (Exception e) {
                        cb.onError(e.getMessage());
                    }
                }
                @Override
                public void onAuthenticationError(int errCode, CharSequence errString) {
                    cb.onError(String.valueOf(errString));
                }
            });
        } catch (Exception e) {
            cb.onError(e.getMessage());
        }
    }

    public static void unlock(Activity activity, final String vaultKey, final Callback cb) {
        if (Build.VERSION.SDK_INT < 28) {
            cb.onError(activity.getString(R.string.label_bio_unavailable));
            return;
        }
        try {
            final String id = hashKey(vaultKey);
            SharedPreferences sp = activity.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            String packed = sp.getString(id, null);
            if (packed == null || !packed.contains(":")) {
                cb.onError("No biometric key stored");
                return;
            }
            int sep = packed.indexOf(':');
            byte[] iv = Bytes.fromBase64(packed.substring(0, sep));
            final byte[] ct = Bytes.fromBase64(packed.substring(sep + 1));

            KeyStore ks = KeyStore.getInstance(ANDROID_KS);
            ks.load(null);
            SecretKey key = (SecretKey) ks.getKey(ALIAS_PREFIX + id, null);
            if (key == null) {
                clear(activity, vaultKey);
                cb.onError("Keystore key invalidated");
                return;
            }
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, iv));
            showPrompt(activity, cipher, new BiometricPrompt.AuthenticationCallback() {
                @Override
                public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                    try {
                        byte[] plain = result.getCryptoObject().getCipher().doFinal(ct);
                        cb.onSuccess(plain);
                    } catch (Exception e) {
                        cb.onError(e.getMessage());
                    }
                }
                @Override
                public void onAuthenticationError(int errCode, CharSequence errString) {
                    cb.onError(String.valueOf(errString));
                }
            });
        } catch (Exception e) {
            cb.onError(e.getMessage());
        }
    }

    @android.annotation.TargetApi(28)
    private static void showPrompt(Activity activity, Cipher cipher, BiometricPrompt.AuthenticationCallback callback) {
        BiometricPrompt prompt = new BiometricPrompt.Builder(activity)
                .setTitle(activity.getString(R.string.label_bio_prompt_title))
                .setSubtitle(activity.getString(R.string.label_bio_prompt_sub))
                .setNegativeButton(activity.getString(R.string.btn_cancel), activity.getMainExecutor(),
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface d, int w) {}
                        })
                .build();
        prompt.authenticate(new BiometricPrompt.CryptoObject(cipher), new CancellationSignal(),
                activity.getMainExecutor(), callback);
    }

    private static String hashKey(String vaultKey) {
        return Bytes.toHex(Bytes.sha256(Bytes.utf8(vaultKey == null ? "" : vaultKey))).substring(0, 24);
    }
}
