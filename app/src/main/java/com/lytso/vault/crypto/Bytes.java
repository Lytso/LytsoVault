/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 */
package com.lytso.vault.crypto;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

public final class Bytes {
    private static final char[] HEX = "0123456789abcdef".toCharArray();
    private static final char[] B64 = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/".toCharArray();
    private static final int[] B64_REV = new int[128];

    static {
        Arrays.fill(B64_REV, -1);
        for (int i = 0; i < B64.length; i++) B64_REV[B64[i]] = i;
    }

    private Bytes() {}

    public static byte[] utf8(String s) {
        return s == null ? new byte[0] : s.getBytes(StandardCharsets.UTF_8);
    }

    public static byte[] concat(byte[]... parts) {
        int total = 0;
        for (byte[] p : parts) if (p != null) total += p.length;
        byte[] out = new byte[total];
        int pos = 0;
        for (byte[] p : parts) {
            if (p != null && p.length > 0) {
                System.arraycopy(p, 0, out, pos, p.length);
                pos += p.length;
            }
        }
        return out;
    }

    public static int readU16LE(byte[] b, int off) {
        return (b[off] & 0xFF) | ((b[off + 1] & 0xFF) << 8);
    }

    public static int readI32LE(byte[] b, int off) {
        return (b[off] & 0xFF)
                | ((b[off + 1] & 0xFF) << 8)
                | ((b[off + 2] & 0xFF) << 16)
                | ((b[off + 3] & 0xFF) << 24);
    }

    public static long readI64LE(byte[] b, int off) {
        return (readI32LE(b, off) & 0xFFFFFFFFL)
                | ((readI32LE(b, off + 4) & 0xFFFFFFFFL) << 32);
    }

    public static void writeU16LE(byte[] b, int off, int v) {
        b[off] = (byte) v;
        b[off + 1] = (byte) (v >>> 8);
    }

    public static void writeI32LE(byte[] b, int off, int v) {
        b[off] = (byte) v;
        b[off + 1] = (byte) (v >>> 8);
        b[off + 2] = (byte) (v >>> 16);
        b[off + 3] = (byte) (v >>> 24);
    }

    public static void writeI64LE(byte[] b, int off, long v) {
        writeI32LE(b, off, (int) v);
        writeI32LE(b, off + 4, (int) (v >>> 32));
    }

    public static byte[] u16LE(int v) {
        byte[] b = new byte[2];
        writeU16LE(b, 0, v);
        return b;
    }

    public static byte[] i32LE(int v) {
        byte[] b = new byte[4];
        writeI32LE(b, 0, v);
        return b;
    }

    public static byte[] i64LE(long v) {
        byte[] b = new byte[8];
        writeI64LE(b, 0, v);
        return b;
    }

    public static String toHex(byte[] data) {
        char[] out = new char[data.length * 2];
        for (int i = 0; i < data.length; i++) {
            int v = data[i] & 0xFF;
            out[i * 2] = HEX[v >>> 4];
            out[i * 2 + 1] = HEX[v & 0x0F];
        }
        return new String(out);
    }

    public static byte[] fromHex(String hex) {
        String clean = hex.replaceAll("\\s+", "");
        if ((clean.length() & 1) != 0) throw new IllegalArgumentException("Odd hex length");
        byte[] out = new byte[clean.length() / 2];
        for (int i = 0; i < out.length; i++) {
            int hi = Character.digit(clean.charAt(i * 2), 16);
            int lo = Character.digit(clean.charAt(i * 2 + 1), 16);
            if (hi < 0 || lo < 0) throw new IllegalArgumentException("Invalid hex char");
            out[i] = (byte) ((hi << 4) | lo);
        }
        return out;
    }

    public static String toBase64(byte[] data) {
        StringBuilder sb = new StringBuilder(((data.length + 2) / 3) * 4);
        int i = 0;
        while (i < data.length) {
            int b0 = data[i++] & 0xFF;
            boolean has1 = i < data.length;
            int b1 = has1 ? (data[i++] & 0xFF) : 0;
            boolean has2 = i < data.length;
            int b2 = has2 ? (data[i++] & 0xFF) : 0;
            sb.append(B64[b0 >>> 2]);
            sb.append(B64[((b0 & 0x03) << 4) | (b1 >>> 4)]);
            sb.append(has1 ? B64[((b1 & 0x0F) << 2) | (b2 >>> 6)] : '=');
            sb.append(has2 ? B64[b2 & 0x3F] : '=');
        }
        return sb.toString();
    }

    public static String toBase64UrlNoPad(byte[] data) {
        return toBase64(data).replace('+', '-').replace('/', '_').replace("=", "");
    }

    public static byte[] fromBase64(String src) {
        if (src == null || src.isEmpty()) return new byte[0];
        int len = src.length();
        byte[] tmp = new byte[(len * 3) / 4 + 3];
        int out = 0;
        int acc = 0, bits = 0;
        for (int i = 0; i < len; i++) {
            char c = src.charAt(i);
            if (c == '=' || c == ' ' || c == '\n' || c == '\r' || c == '\t') continue;
            if (c == '-') c = '+';
            else if (c == '_') c = '/';
            int v = (c < 128) ? B64_REV[c] : -1;
            if (v < 0) continue;
            acc = (acc << 6) | v;
            bits += 6;
            if (bits >= 8) {
                bits -= 8;
                tmp[out++] = (byte) ((acc >>> bits) & 0xFF);
            }
        }
        return Arrays.copyOf(tmp, out);
    }

    public static byte[] sha256(byte[]... parts) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            for (byte[] p : parts) if (p != null && p.length > 0) md.update(p);
            return md.digest();
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    public static byte[] sha512(byte[]... parts) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-512");
            for (byte[] p : parts) if (p != null && p.length > 0) md.update(p);
            return md.digest();
        } catch (Exception e) {
            throw new IllegalStateException("SHA-512 unavailable", e);
        }
    }

    public static byte[] hmac(String alg, byte[] key, byte[]... parts) {
        try {
            Mac mac = Mac.getInstance(alg);
            mac.init(new SecretKeySpec(key, alg));
            for (byte[] p : parts) if (p != null && p.length > 0) mac.update(p);
            return mac.doFinal();
        } catch (Exception e) {
            throw new IllegalStateException(alg + " unavailable", e);
        }
    }

    public static byte[] hmacSha256(byte[] key, byte[]... parts) {
        return hmac("HmacSHA256", key, parts);
    }

    public static boolean constantTimeEquals(byte[] a, byte[] b) {
        if (a == null || b == null) return false;
        return MessageDigest.isEqual(a, b);
    }

    public static void wipe(byte[] b) {
        if (b != null) Arrays.fill(b, (byte) 0);
    }

    public static void wipe(char[] c) {
        if (c != null) Arrays.fill(c, '\0');
    }
}
