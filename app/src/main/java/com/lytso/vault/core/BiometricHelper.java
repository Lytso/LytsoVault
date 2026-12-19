/*
 * Copyright 2026 Lytso.
 * Copyright 2018-2026 Jeremy Jamet / Kunzisoft (device unlock & user verification parity).
 * GPL-3.0-or-later — Part of LytsoVault.
 * Native BiometricPrompt (API 28-36) + KeyguardManager fallback (API 23-28) with AndroidKeyStore AES-256-GCM.
 * Hardened against stalling/wedged vendor fingerprint HALs: canAuthenticate() NEVER blocks the UI thread!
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
import android.os.SystemClock;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import com.lytso.vault.R;
import com.lytso.vault.crypto.Bytes;

import org.json.JSONObject;

import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.Enumeration;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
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

    public interface SupportCallback {
        void onResult(boolean supported);
    }

    public static final int REQ_CONFIRM_DEVICE_CRED = 9801;
    private static final String PREFS = "lytsovault_bio";
    private static final String ANDROID_KS = "AndroidKeyStore";
    private static final String ALIAS_PREFIX = "lytsovault_bio_";

    // Dedicated daemon pool so a hung vendor IAuthService Binder call can NEVER ANR the UI thread.
    private static final ExecutorService PROBE_EXEC = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "lv-bio-probe");
        t.setDaemon(true);
        return t;
    });
    private static final long PROBE_CACHE_MS = 30_000L;
    private static final long PROBE_TIMEOUT_MS = 800L;
    private static volatile Boolean cachedBioSupported = null;
    private static volatile long cachedBioAtMs = 0L;
    private static volatile boolean bioServiceHung = false;

    private static final AtomicBoolean promptActive = new AtomicBoolean(false);
    private static CancellationSignal activeSignal;
    private static WeakReference<Activity> activeOwner;
    private static VerifyCallback pendingLegacyVerify;

    private BiometricHelper() {}

    public static void onActivityDestroyed(Activity a) {
        if (a == null) return;
        Activity owner = activeOwner != null ? activeOwner.get() : null;
        if (owner == a) {
            CancellationSignal sig = activeSignal;
            activeSignal = null;
            activeOwner = null;
            pendingLegacyVerify = null;
            promptActive.set(false);
            if (sig != null) {
                try { sig.cancel(); } catch (Throwable ignored) {}
            }
        }
    }

    public static boolean isBioServiceKnownHealthy() {
        return !bioServiceHung;
    }

    /**
     * Non-blocking check returning cached health status (never runs Binder IPC on UI thread).
     */
    public static boolean isSupportedCached() {
        if (Build.VERSION.SDK_INT < 28 || bioServiceHung) return false;
        Boolean c = cachedBioSupported;
        return c != null && c;
    }

    /**
     * Probes BiometricManager off the main thread with a hard 800ms timeout.
     */
    public static void checkSupportedAsync(final Activity activity, final SupportCallback cb) {
        if (Build.VERSION.SDK_INT < 28) {
            cb.onResult(false);
            return;
        }
        if (bioServiceHung) {
            cb.onResult(false);
            return;
        }
        long now = SystemClock.elapsedRealtime();
        Boolean c = cachedBioSupported;
        if (c != null && (now - cachedBioAtMs) < PROBE_CACHE_MS) {
            cb.onResult(c);
            return;
        }
        final Context appCtx = activity.getApplicationContext();
        PROBE_EXEC.execute(new Runnable() {
            @Override public void run() {
                boolean ok = false;
                if (bioServiceHung) {
                    ok = false;
                } else if (Build.VERSION.SDK_INT >= 29) {
                    ExecutorService inner = Executors.newSingleThreadExecutor(r -> {
                        Thread t = new Thread(r, "lv-bio-ipc");
                        t.setDaemon(true);
                        return t;
                    });
                    try {
                        Future<Boolean> fut = inner.submit(new Callable<Boolean>() {
                            @Override public Boolean call() {
                                BiometricManager bm = appCtx.getSystemService(BiometricManager.class);
                                if (bm == null) return false;
                                if (Build.VERSION.SDK_INT >= 30) {
                                    return bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                                            == BiometricManager.BIOMETRIC_SUCCESS;
                                }
                                return bm.canAuthenticate() == BiometricManager.BIOMETRIC_SUCCESS;
                            }
                        });
                        ok = fut.get(PROBE_TIMEOUT_MS, TimeUnit.MILLISECONDS);
                    } catch (Throwable e) {
                        // Vendor IAuthService stalled or failed — disable for process lifetime and fall back to PIN/password.
                        bioServiceHung = true;
                        ok = false;
                    } finally {
                        inner.shutdownNow();
                    }
                } else {
                    ok = true;
                }
                cachedBioSupported = ok;
                cachedBioAtMs = SystemClock.elapsedRealtime();
                final boolean res = ok;
                activity.runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (!activity.isFinishing() && !activity.isDestroyed()) cb.onResult(res);
                    }
                });
            }
        });
    }

    public static boolean isDeviceCredentialSupported(Context ctx) {
        try {
            KeyguardManager km = (KeyguardManager) ctx.getSystemService(Context.KEYGUARD_SERVICE);
            return km != null && km.isDeviceSecure();
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean hasStored(Context ctx, String vaultKey) {
        try {
            return ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .contains(hashKey(vaultKey));
        } catch (Throwable ignored) {
            return false;
        }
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

    /**
     * Never blocks UI thread: checks BiometricManager asynchronously with timeout,
     * uses valid API 30+ authenticators (BIOMETRIC_WEAK | DEVICE_CREDENTIAL — never combining STRONG+WEAK!),
     * and falls back instantly to KeyguardManager PIN/pattern if IAuthService is hung!
     */
    public static void verifyUser(final Activity activity, final String subtitle, final VerifyCallback cb) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        if (!promptActive.compareAndSet(false, true)) return;

        final boolean hasPin = isDeviceCredentialSupported(activity);
        if (bioServiceHung) {
            launchKeyguardOrFallback(activity, subtitle, hasPin, cb);
            return;
        }
        checkSupportedAsync(activity, new SupportCallback() {
            @Override public void onResult(boolean hasBio) {
                if (activity.isFinishing() || activity.isDestroyed()) {
                    promptActive.set(false);
                    return;
                }
                if (!hasBio && !hasPin) {
                    promptActive.set(false);
                    cb.onFallbackPassword();
                    return;
                }
                // If vendor BiometricService hung during probe, use KeyguardManager directly (never touches IAuthService!).
                if (bioServiceHung || !hasBio) {
                    launchKeyguardOrFallback(activity, subtitle, hasPin, cb);
                    return;
                }
                if (Build.VERSION.SDK_INT >= 30) {
                    try {
                        BiometricPrompt.Builder b = new BiometricPrompt.Builder(activity)
                                .setTitle(activity.getString(R.string.label_uv_title))
                                .setSubtitle(subtitle == null || subtitle.isEmpty()
                                        ? activity.getString(R.string.label_uv_subtitle) : subtitle)
                                // Valid AOSP API 30+ pair (NEVER combine BIOMETRIC_STRONG | BIOMETRIC_WEAK!)
                                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK
                                        | BiometricManager.Authenticators.DEVICE_CREDENTIAL);
                        CancellationSignal sig = new CancellationSignal();
                        activeSignal = sig;
                        activeOwner = new WeakReference<Activity>(activity);
                        b.build().authenticate(sig, activity.getMainExecutor(),
                                new BiometricPrompt.AuthenticationCallback() {
                                    @Override public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                                        clearPromptState();
                                        VaultSession.markUserVerified();
                                        cb.onVerified();
                                    }
                                    @Override public void onAuthenticationError(int errCode, CharSequence errString) {
                                        clearPromptState();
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
                        launchKeyguardOrFallback(activity, subtitle, hasPin, cb);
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
                        CancellationSignal sig = new CancellationSignal();
                        activeSignal = sig;
                        activeOwner = new WeakReference<Activity>(activity);
                        prompt.authenticate(sig, activity.getMainExecutor(),
                                new BiometricPrompt.AuthenticationCallback() {
                                    @Override public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                                        clearPromptState();
                                        VaultSession.markUserVerified();
                                        cb.onVerified();
                                    }
                                    @Override public void onAuthenticationError(int errCode, CharSequence errString) {
                                        clearPromptState();
                                        cb.onError(String.valueOf(errString));
                                    }
                                });
                        return;
                    } catch (Throwable e) {
                        launchKeyguardOrFallback(activity, subtitle, hasPin, cb);
                        return;
                    }
                }
                launchKeyguardOrFallback(activity, subtitle, hasPin, cb);
            }
        });
    }

    @SuppressWarnings("deprecation")
    private static void launchKeyguardOrFallback(Activity activity, String subtitle, boolean hasPin, VerifyCallback cb) {
        if (hasPin) {
            try {
                KeyguardManager km = (KeyguardManager) activity.getSystemService(Context.KEYGUARD_SERVICE);
                Intent i = km != null ? km.createConfirmDeviceCredentialIntent(
                        activity.getString(R.string.label_uv_title),
                        subtitle == null ? activity.getString(R.string.label_uv_subtitle) : subtitle) : null;
                if (i != null) {
                    activeOwner = new WeakReference<Activity>(activity);
                    activeSignal = null;
                    pendingLegacyVerify = cb;
                    activity.startActivityForResult(i, REQ_CONFIRM_DEVICE_CRED);
                    return;
                }
            } catch (Throwable ignored) {}
        }
        clearPromptState();
        cb.onFallbackPassword();
    }

    private static void clearPromptState() {
        activeSignal = null;
        activeOwner = null;
        pendingLegacyVerify = null;
        promptActive.set(false);
    }

    public static boolean handleLegacyVerifyResult(int reqCode, int resCode) {
        if (reqCode != REQ_CONFIRM_DEVICE_CRED) return false;
        VerifyCallback cb = pendingLegacyVerify;
        clearPromptState();
        if (cb == null) return true;
        if (resCode == Activity.RESULT_OK) {
            VaultSession.markUserVerified();
            cb.onVerified();
        } else {
            cb.onError("Canceled");
        }
        return true;
    }

    public static void enrollAndSaveBundle(final Activity activity, final String vaultKey,
                                           final byte[] passwordUtf8, final byte[] keyfile32,
                                           final Callback cb) {
        if (Build.VERSION.SDK_INT < 28 || bioServiceHung) {
            cb.onError(activity.getString(R.string.label_bio_unavailable));
            return;
        }
        if (!promptActive.compareAndSet(false, true)) {
            cb.onError("Canceled");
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
                @Override public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                    promptActive.set(false);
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
                @Override public void onAuthenticationError(int errCode, CharSequence errString) {
                    promptActive.set(false);
                    Bytes.wipe(pwCopy);
                    Bytes.wipe(kfCopy);
                    cb.onError(String.valueOf(errString));
                }
            });
        } catch (Exception e) {
            promptActive.set(false);
            cb.onError(e.getMessage());
        }
    }

    public static void unlockBundle(final Activity activity, final String vaultKey, final UnlockBundleCallback cb) {
        if (Build.VERSION.SDK_INT < 28 || bioServiceHung) {
            cb.onError(activity.getString(R.string.label_bio_unavailable));
            return;
        }
        if (!promptActive.compareAndSet(false, true)) return;
        try {
            final String id = hashKey(vaultKey);
            SharedPreferences sp = activity.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            String packed = sp.getString(id, null);
            if (packed == null || !packed.contains(":")) {
                promptActive.set(false);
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
                promptActive.set(false);
                clear(activity, vaultKey);
                cb.onError("Keystore key invalidated");
                return;
            }
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, iv));
            showCryptoPrompt(activity, cipher, new BiometricPrompt.AuthenticationCallback() {
                @Override public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                    promptActive.set(false);
                    try {
                        byte[] plain = result.getCryptoObject().getCipher().doFinal(ct);
                        String text = new String(plain, StandardCharsets.UTF_8);
                        Bytes.wipe(plain);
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
                @Override public void onAuthenticationError(int errCode, CharSequence errString) {
                    promptActive.set(false);
                    cb.onError(String.valueOf(errString));
                }
            });
        } catch (Exception e) {
            promptActive.set(false);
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
                        @Override public void onClick(DialogInterface d, int w) {
                            promptActive.set(false);
                        }
                    });
        }
        CancellationSignal sig = new CancellationSignal();
        activeSignal = sig;
        activeOwner = new WeakReference<Activity>(activity);
        b.build().authenticate(new BiometricPrompt.CryptoObject(cipher), sig,
                activity.getMainExecutor(), callback);
    }

    private static String hashKey(String vaultKey) {
        return Bytes.toHex(Bytes.sha256(Bytes.utf8(vaultKey == null ? "" : vaultKey))).substring(0, 24);
    }
}
