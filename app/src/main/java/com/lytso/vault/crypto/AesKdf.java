/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 * Hardware-accelerated AES-KDF using Android's built-in javax.crypto (0 KB extra).
 */
package com.lytso.vault.crypto;

import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;

public final class AesKdf {
    private AesKdf() {}

    public static byte[] transform(byte[] compositeKey32, byte[] seed32, long rounds) {
        try {
            Cipher cipher = Cipher.getInstance("AES/ECB/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(seed32, "AES"));
            byte[] buf = Arrays.copyOf(compositeKey32, 32);
            byte[] out = new byte[32];
            for (long i = 0; i < rounds; i++) {
                cipher.doFinal(buf, 0, 16, out, 0);
                cipher.doFinal(buf, 16, 16, out, 16);
                byte[] tmp = buf;
                buf = out;
                out = tmp;
            }
            byte[] digest = Bytes.sha256(buf);
            Bytes.wipe(buf);
            Bytes.wipe(out);
            return digest;
        } catch (Exception e) {
            throw new IllegalStateException("AES-KDF failed", e);
        }
    }
}
