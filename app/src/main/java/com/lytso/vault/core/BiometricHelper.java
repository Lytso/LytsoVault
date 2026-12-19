/*
 * Copyright 2026 Lytso.
 * Copyright 2018-2026 Jeremy Jamet / Kunzisoft (device unlock & user verification parity).
 * GPL-3.0-or-later — Part of LytsoVault.
 * Native BiometricPrompt (API 28-36) + KeyguardManager fallback (API 23-28) with AndroidKeyStore AES-256-GCM.
 * Supports both BIOMETRIC_STRONG vault unlock (with optional keyfile) and BIOMETRIC/PIN/Pattern User Verification.
 */
package com.lytso.vault.core;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.os.Build;
import android.os.CancellationSignal;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import com.lytso.vault.R;
import com.lytso.vault.crypto.Bytes;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.Enumeration;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

public final class BiometricHelper {
    public interface Callback {
        void onSuccess(byte[] decryptedPasswordUtf8);
        void onError(String message);
    }

    public interface UnlockBundleCallback {
        void onSuccess(byte[] passwordUtf8, byte[] keyfile32);
        void onError(String message);
    }

    public interface VerifyCallback {
        void onVerified();
        void onFallbackPassword();
        void onError(String message);
    }

    public static final int REQ_CONFIRM_DEVICE_CRED = 9801;
    private static final String PREFS = "lytsovault_bio";
    private static final String ANDROID_KS = "AndroidKeyStore";
    private static final String ALIAS_PREFIX = "lytsovault_bio_";

    private static VerifyCallback pendingLegacyVerify;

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

    public static boolean isDeviceCredentialSupported(Context ctx) {
        KeyguardManager km = (KeyguardManager) ctx.getSystemService(Context.KEYGUARD_SERVICE);
        if (km == null) return false;
        return km.isDeviceSecure();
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

    public static void clearAll(Context ctx) {
        ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply();
        try {
            KeyStore ks = KeyStore.getInstance(ANDROID_KS);
            ks.load(null);
            Enumeration<String> aliases = ks.aliases();
            while (aliases.hasMoreElements()) {
                String a = aliases.nextElement();
                if (a.startsWith(ALIAS_PREFIX)) ks.deleteEntry(a);
            }
        } catch (Exception ignored) {}
    }

    public static void verifyUser(final Activity activity, String subtitle, final VerifyCallback cb) {
        boolean hasBio = isSupported(activity);
        boolean hasPin = isDeviceCredentialSupported(activity);
        if (!hasBio && !hasPin) {
            cb.onFallbackPassword();
            return;
        }
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                BiometricPrompt.Builder b = new BiometricPrompt.Builder(activity)
                        .setTitle(activity.getString(R.string.label_uv_title))
                        .setSubtitle(subtitle == null || subtitle.isEmpty()
                                ? activity.getString(R.string.label_uv_subtitle) : subtitle)
                        .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG
                                | BiometricManager.Authenticators.BIOMETRIC_WEAK
                                | BiometricManager.Authenticators.DEVICE_CREDENTIAL);
                b.build().authenticate(new CancellationSignal(), activity.getMainExecutor(),
                        new BiometricPrompt.AuthenticationCallback() {
                            @Override
                            public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                                VaultSession.markUserVerified();
                                cb.onVerified();
                            }
                            @Override
                            public void onAuthenticationError(int errCode, CharSequence errString) {
                                if (errCode == BiometricPrompt.BIOMETRIC_ERROR_NO_DEVICE_CREDENTIAL
                                        || errCode == BiometricPrompt.BIOMETRIC_ERROR_HW_UNAVAILABLE
                                        || errCode == BiometricPrompt.BIOMETRIC_ERROR_NO_BIOMETRICS) {
                                    cb.onFallbackPassword();
                                } else {
                                    cb.onError(String.valueOf(errString));
                                }
                            }
                        });
                return;
            } catch (Throwable e) {
                cb.onFallbackPassword();
                return;
            }
        }
        if (Build.VERSION.SDK_INT == 29) {
            try {
                BiometricPrompt prompt = new BiometricPrompt.Builder(activity)
                        .setTitle(activity.getString(R.string.label_uv_title))
                        .setSubtitle(subtitle == null || subtitle.isEmpty()
                                ? activity.getString(R.string.label_uv_subtitle) : subtitle)
                        .setDeviceCredentialAllowed(true)
                        .build();
                prompt.authenticate(new CancellationSignal(), activity.getMainExecutor(),
                        new BiometricPrompt.AuthenticationCallback() {
                            @Override
                            public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                                VaultSession.markUserVerified();
                                cb.onVerified();
                            }
                            @Override
                            public void onAuthenticationError(int errCode, CharSequence errString) {
                                cb.onError(String.valueOf(errString));
                            }
                        });
                return;
            } catch (Throwable e) {
                cb.onFallbackPassword();
                return;
            }
        }
        // API 23-28 Keyguard fallback
        try {
            KeyguardManager km = (KeyguardManager) activity.getSystemService(Context.KEYGUARD_SERVICE);
            Intent i = km != null ? km.createConfirmDeviceCredentialIntent(
                    activity.getString(R.string.label_uv_title),
                    subtitle == null ? activity.getString(R.string.label_uv_subtitle) : subtitle) : null;
            if (i != null) {
                pendingLegacyVerify = cb;
                activity.startActivityForResult(i, REQ_CONFIRM_DEVICE_CRED);
                return;
            }
        } catch (Throwable ignored) {}
        cb.onFallbackPassword();
    }

    public static boolean handleLegacyVerifyResult(int reqCode, int resCode) {
        if (reqCode != REQ_CONFIRM_DEVICE_CRED) return false;
        VerifyCallback cb = pendingLegacyVerify;
        pendingLegacyVerify = null;
        if (cb == null) return true;
        if (resCode == Activity.RESULT_OK) {
            VaultSession.markUserVerified();
            cb.onVerified();
        } else {
            cb.onError("Canceled");
        }
        return true;
    }

    public static void enrollAndSave(Activity activity, String vaultKey, byte[] passwordUtf8, Callback cb) {
        enrollAndSaveBundle(activity, vaultKey, passwordUtf8, null, cb);
    }

    public static void enrollAndSaveBundle(final Activity activity, final String vaultKey,
                                           final byte[] passwordUtf8, final byte[] keyfile32,
                                           final Callback cb) {
        if (Build.VERSION.SDK_INT < 28) {
            cb.onError(activity.getString(R.string.label_bio_unavailable));
            return;
        }
        try {
            final String id = hashKey(vaultKey);
            KeyGenParameterSpec.Builder spec = new KeyGenParameterSpec.Builder(
                    ALIAS_PREFIX + id,
                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setUserAuthenticationRequired(true)
                    .setKeySize(256);
            if (Build.VERSION.SDK_INT >= 30) {
                int authType = KeyProperties.AUTH_BIOMETRIC_STRONG;
                if (AppPrefs.isDeviceCredUnlockEnabled(activity)) {
                    authType |= KeyProperties.AUTH_DEVICE_CREDENTIAL;
                }
                int timeout = AppPrefs.isTempDeviceUnlock(activity)
                        ? Math.max(1, AppPrefs.getTempDeviceUnlockTimeoutSec(activity)) : 0;
                spec.setUserAuthenticationParameters(timeout, authType);
            } else {
                spec.setUserAuthenticationValidityDurationSeconds(
                        AppPrefs.isTempDeviceUnlock(activity)
                                ? Math.max(1, AppPrefs.getTempDeviceUnlockTimeoutSec(activity)) : -1);
            }
            KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KS);
            kg.init(spec.build());
            SecretKey key = kg.generateKey();
            final Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key);

            final byte[] pwCopy = passwordUtf8 != null ? java.util.Arrays.copyOf(passwordUtf8, passwordUtf8.length) : new byte[0];
            final byte[] kfCopy = keyfile32 != null ? java.util.Arrays.copyOf(keyfile32, keyfile32.length) : null;

            showCryptoPrompt(activity, cipher, new BiometricPrompt.AuthenticationCallback() {
                @Override
                public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                    try {
                        JSONObject payload = new JSONObject();
                        payload.put("pw", Bytes.toBase64(pwCopy));
                        if (kfCopy != null && kfCopy.length > 0) payload.put("kf", Bytes.toBase64(kfCopy));
                        byte[] plain = payload.toString().getBytes(StandardCharsets.UTF_8);
                        Cipher c = result.getCryptoObject().getCipher();
                        byte[] ct = c.doFinal(plain);
                        Bytes.wipe(plain);
                        Bytes.wipe(pwCopy);
                        Bytes.wipe(kfCopy);
                        String packed = Bytes.toBase64(c.getIV()) + ":" + Bytes.toBase64(ct);
                        SharedPreferences sp = activity.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
                        sp.edit().putString(id, packed).apply();
                        cb.onSuccess(new byte[0]);
                    } catch (Exception e) {
                        Bytes.wipe(pwCopy);
                        Bytes.wipe(kfCopy);
                        cb.onError(e.getMessage());
                    }
                }
                @Override
                public void onAuthenticationError(int errCode, CharSequence errString) {
                    Bytes.wipe(pwCopy);
                    Bytes.wipe(kfCopy);
                    cb.onError(String.valueOf(errString));
                }
            });
        } catch (Exception e) {
            cb.onError(e.getMessage());
        }
    }

    public static void unlockBundle(final Activity activity, final String vaultKey, final UnlockBundleCallback cb) {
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
            showCryptoPrompt(activity, cipher, new BiometricPrompt.AuthenticationCallback() {
                @Override
                public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                    try {
                        byte[] plain = result.getCryptoObject().getCipher().doFinal(ct);
                        String text = new String(plain, StandardCharsets.UTF_8);
                        Bytes.wipe(plain);
                        // Backward compatible with v2.0.0 raw password bytes
                        if (text.startsWith("{") && text.contains("\"pw\"")) {
                            JSONObject obj = new JSONObject(text);
                            byte[] pw = Bytes.fromBase64(obj.optString("pw", ""));
                            String kfB64 = obj.optString("kf", "");
                            byte[] kf = kfB64.isEmpty() ? null : Bytes.fromBase64(kfB64);
                            cb.onSuccess(pw, kf);
                        } else {
                            cb.onSuccess(text.getBytes(StandardCharsets.UTF_8), null);
                        }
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
    private static void showCryptoPrompt(Activity activity, Cipher cipher, BiometricPrompt.AuthenticationCallback callback) {
        BiometricPrompt.Builder b = new BiometricPrompt.Builder(activity)
                .setTitle(activity.getString(R.string.label_bio_prompt_title))
                .setSubtitle(activity.getString(R.string.label_bio_prompt_sub));
        if (Build.VERSION.SDK_INT >= 30 && AppPrefs.isDeviceCredUnlockEnabled(activity)) {
            b.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG
                    | BiometricManager.Authenticators.DEVICE_CREDENTIAL);
        } else {
            b.setNegativeButton(activity.getString(R.string.btn_cancel), activity.getMainExecutor(),
                    new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface d, int w) {}
                    });
        }
        b.build().authenticate(new BiometricPrompt.CryptoObject(cipher), new CancellationSignal(),
                activity.getMainExecutor(), callback);
    }

    private static String hashKey(String vaultKey) {
        return Bytes.toHex(Bytes.sha256(Bytes.utf8(vaultKey == null ? "" : vaultKey))).substring(0, 24);
    }
}
