/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 * RFC 6238 TOTP generator supporting Base32 secrets and otpauth:// URIs.
 */
package com.lytso.vault.crypto;

import java.net.URI;
import java.util.Arrays;
import java.util.Locale;

public final class Totp {
    public final String secretBase32;
    public final String algorithm; // HmacSHA1, HmacSHA256, HmacSHA512
    public final int digits;
    public final int period;

    public Totp(String secretBase32, String algorithm, int digits, int period) {
        this.secretBase32 = secretBase32;
        this.algorithm = algorithm;
        this.digits = digits;
        this.period = period <= 0 ? 30 : period;
    }

    public static Totp parse(String input) {
        if (input == null) return null;
        String s = input.trim();
        if (s.isEmpty()) return null;
        if (s.toLowerCase(Locale.US).startsWith("otpauth://")) {
            try {
                URI uri = URI.create(s);
                String q = uri.getRawQuery();
                if (q == null) return null;
                String secret = null, algo = "HmacSHA1";
                int digits = 6, period = 30;
                for (String part : q.split("&")) {
                    int eq = part.indexOf('=');
                    if (eq <= 0) continue;
                    String k = part.substring(0, eq).toLowerCase(Locale.US);
                    String v = part.substring(eq + 1);
                    if ("secret".equals(k)) secret = v;
                    else if ("digits".equals(k)) digits = Integer.parseInt(v);
                    else if ("period".equals(k)) period = Integer.parseInt(v);
                    else if ("algorithm".equals(k)) {
                        String up = v.toUpperCase(Locale.US);
                        if (up.contains("512")) algo = "HmacSHA512";
                        else if (up.contains("256")) algo = "HmacSHA256";
                        else algo = "HmacSHA1";
                    }
                }
                if (secret == null || secret.isEmpty()) return null;
                return new Totp(secret, algo, digits, period);
            } catch (Exception e) {
                return null;
            }
        }
        String cleaned = s.replaceAll("[\\s-]+", "").toUpperCase(Locale.US);
        if (!cleaned.matches("[A-Z2-7]+=*")) return null;
        return new Totp(cleaned, "HmacSHA1", 6, 30);
    }

    public String generate(long epochSeconds) {
        byte[] key = decodeBase32(secretBase32);
        long counter = epochSeconds / period;
        byte[] msg = new byte[8];
        for (int i = 7; i >= 0; i--) {
            msg[i] = (byte) (counter & 0xFF);
            counter >>>= 8;
        }
        byte[] hash = Bytes.hmac(algorithm, key, msg);
        Bytes.wipe(key);
        int offset = hash[hash.length - 1] & 0x0F;
        int binary = ((hash[offset] & 0x7F) << 24)
                | ((hash[offset + 1] & 0xFF) << 16)
                | ((hash[offset + 2] & 0xFF) << 8)
                | (hash[offset + 3] & 0xFF);
        int mod = 1;
        for (int i = 0; i < digits; i++) mod *= 10;
        int otp = binary % mod;
        return String.format(Locale.US, "%0" + digits + "d", otp);
    }

    public int secondsRemaining(long epochSeconds) {
        return period - (int) (epochSeconds % period);
    }

    public static byte[] decodeBase32(String src) {
        String s = src.toUpperCase(Locale.US).replaceAll("[\\s=-]+", "");
        byte[] out = new byte[(s.length() * 5) / 8 + 1];
        int buffer = 0, bitsLeft = 0, count = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            int val;
            if (c >= 'A' && c <= 'Z') val = c - 'A';
            else if (c >= '2' && c <= '7') val = 26 + (c - '2');
            else throw new IllegalArgumentException("Invalid Base32 char: " + c);
            buffer = (buffer << 5) | val;
            bitsLeft += 5;
            if (bitsLeft >= 8) {
                bitsLeft -= 8;
                out[count++] = (byte) ((buffer >>> bitsLeft) & 0xFF);
            }
        }
        return Arrays.copyOf(out, count);
    }
}
