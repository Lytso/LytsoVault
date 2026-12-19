/*
 * Copyright 2026 Lytso.
 * Copyright 2019 Jeremy Jamet / Kunzisoft (OTP parsing & Steam/HOTP logic reference).
 * GPL-3.0-or-later — Part of LytsoVault.
 * Full OTP engine matching KeePassDX: TOTP (RFC 6238), HOTP (RFC 4226), Steam Guard,
 * URL-decoded otpauth:// URIs, KeePass2 TimeOtp-* / HmacOtp-*, TOTP Seed / Settings.
 */
package com.lytso.vault.crypto;

import com.lytso.vault.kdbx.KdbxDatabase;
import com.lytso.vault.kdbx.XmlNode;

import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;

public final class Totp {
    public enum Type { TOTP, HOTP }
    public enum TokenType { RFC6238, STEAM, RFC4226 }
    public enum HashAlgo {
        SHA1("HmacSHA1", "SHA1", "HMAC-SHA-1"),
        SHA256("HmacSHA256", "SHA256", "HMAC-SHA-256"),
        SHA512("HmacSHA512", "SHA512", "HMAC-SHA-512");

        public final String jcaName;
        public final String uriName;
        public final String keepassName;

        HashAlgo(String jcaName, String uriName, String keepassName) {
            this.jcaName = jcaName;
            this.uriName = uriName;
            this.keepassName = keepassName;
        }

        public static HashAlgo fromString(String s) {
            if (s == null) return SHA1;
            String n = s.replaceAll("[^a-zA-Z0-9]", "").toUpperCase(Locale.US);
            if (n.contains("512")) return SHA512;
            if (n.contains("256")) return SHA256;
            return SHA1;
        }
    }

    public static final int MIN_DIGITS = 4;
    public static final int MAX_DIGITS = 18;
    public static final int MIN_PERIOD = 1;
    public static final int MAX_PERIOD = 900;
    public static final int DEFAULT_DIGITS = 6;
    public static final int STEAM_DIGITS = 5;
    public static final int DEFAULT_PERIOD = 30;
    public static final long DEFAULT_COUNTER = 1L;

    private static final char[] STEAM_CHARS = {
        '2', '3', '4', '5', '6', '7', '8', '9', 'B', 'C',
        'D', 'F', 'G', 'H', 'J', 'K', 'M', 'N', 'P', 'Q',
        'R', 'T', 'V', 'W', 'X', 'Y'
    };

    private static final String BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";

    public final Type type;
    public final TokenType tokenType;
    public final byte[] secret;
    public final HashAlgo hashAlgo;
    public final String algorithm; // JCA name (kept for compatibility with tests)
    public final int digits;
    public final int period;
    public final long counter;
    public final String issuer;
    public final String name;
    public final String secretBase32;

    public Totp(String secretBase32, String algorithm, int digits, int period) {
        this(Type.TOTP, TokenType.RFC6238, safeDecodeBase32(secretBase32),
                HashAlgo.fromString(algorithm), digits, period, DEFAULT_COUNTER, "", "");
    }

    public Totp(Type type, TokenType tokenType, byte[] secret, HashAlgo hashAlgo,
                int digits, int period, long counter, String issuer, String name) {
        this.type = type == null ? Type.TOTP : type;
        if (tokenType == null) {
            this.tokenType = (this.type == Type.HOTP) ? TokenType.RFC4226 : TokenType.RFC6238;
        } else {
            this.tokenType = tokenType;
        }
        this.secret = secret == null ? new byte[0] : Arrays.copyOf(secret, secret.length);
        this.hashAlgo = hashAlgo == null ? HashAlgo.SHA1 : hashAlgo;
        this.algorithm = this.hashAlgo.jcaName;
        int d = digits;
        if (d < MIN_DIGITS || d > MAX_DIGITS) {
            d = (this.tokenType == TokenType.STEAM) ? STEAM_DIGITS : DEFAULT_DIGITS;
        }
        this.digits = d;
        this.period = (period < MIN_PERIOD || period > MAX_PERIOD) ? DEFAULT_PERIOD : period;
        this.counter = counter < 0L ? DEFAULT_COUNTER : counter;
        this.issuer = issuer == null ? "" : issuer;
        this.name = name == null ? "" : name;
        this.secretBase32 = encodeBase32(this.secret);
    }

    public static Totp parse(String input) {
        if (input == null) return null;
        String s = input.trim();
        if (s.isEmpty()) return null;
        String low = s.toLowerCase(Locale.US);
        if (low.startsWith("otpauth://")) {
            return parseOtpAuthUri(s);
        }
        if (low.startsWith("steam://")) {
            String rest = s.substring("steam://".length());
            byte[] key = safeDecodeBase32(urlDecode(rest));
            if (key.length == 0) return null;
            return new Totp(Type.TOTP, TokenType.STEAM, key, HashAlgo.SHA1, STEAM_DIGITS, DEFAULT_PERIOD, DEFAULT_COUNTER, "Steam", "");
        }
        // Legacy key=value plugin syntax: key=BASE32&size=6&step=30
        if (s.contains("=") && (low.contains("key=") || low.contains("secret="))) {
            return parseKeyValue(s);
        }
        // Plain Base32 secret (strictly Base32 chars after optional spaces/dashes/padding)
        String dec = urlDecode(s).replaceAll("[\\s-]+", "").toUpperCase(Locale.US);
        if (!dec.matches("[A-Z2-7]+=*")) return null;
        byte[] key = safeDecodeBase32(dec);
        if (key.length == 0) return null;
        return new Totp(Type.TOTP, TokenType.RFC6238, key, HashAlgo.SHA1, DEFAULT_DIGITS, DEFAULT_PERIOD, DEFAULT_COUNTER, "", "");
    }

    public static Totp parseFromEntry(XmlNode entry) {
        if (entry == null) return null;
        try {
            // 1. KeePassXC / KeePassDX "otp" field
            String otp = KdbxDatabase.getEntryString(entry, "otp");
            if (!otp.isEmpty()) {
                Totp t = parse(otp);
                if (t != null) return t;
            }
            // 2. Official KeePass2 TimeOtp-* fields
            Totp timeOtp = parseTimeOtp(entry);
            if (timeOtp != null) return timeOtp;
            // 3. Official KeePass2 HmacOtp-* fields
            Totp hmacOtp = parseHmacOtp(entry);
            if (hmacOtp != null) return hmacOtp;
            // 4. TrayTOTP / KeePassXC legacy "TOTP Seed" + "TOTP Settings"
            String seed = KdbxDatabase.getEntryString(entry, "TOTP Seed");
            if (!seed.isEmpty()) {
                String settings = KdbxDatabase.getEntryString(entry, "TOTP Settings");
                int period = DEFAULT_PERIOD;
                int digits = DEFAULT_DIGITS;
                TokenType tt = TokenType.RFC6238;
                if (!settings.isEmpty()) {
                    String[] parts = settings.split(";");
                    if (parts.length >= 1) {
                        int p = parseIntSafe(parts[0].trim(), DEFAULT_PERIOD);
                        if (p >= MIN_PERIOD && p <= MAX_PERIOD) period = p;
                    }
                    if (parts.length >= 2) {
                        String dStr = parts[1].trim().toUpperCase(Locale.US);
                        if ("S".equals(dStr)) {
                            tt = TokenType.STEAM;
                            digits = STEAM_DIGITS;
                        } else {
                            digits = parseIntSafe(dStr, DEFAULT_DIGITS);
                        }
                    }
                }
                byte[] key = safeDecodeBase32(urlDecode(seed));
                if (key.length > 0) {
                    return new Totp(Type.TOTP, tt, key, HashAlgo.SHA1, digits, period, DEFAULT_COUNTER, "", "");
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static Totp parseTimeOtp(XmlNode entry) {
        byte[] key = readOfficialSecret(entry, "TimeOtp-Secret", "TimeOtp-Secret-Hex",
                "TimeOtp-Secret-Base32", "TimeOtp-Secret-Base64");
        if (key == null || key.length == 0) return null;
        int digits = parseIntSafe(KdbxDatabase.getEntryString(entry, "TimeOtp-Length"), DEFAULT_DIGITS);
        int period = parseIntSafe(KdbxDatabase.getEntryString(entry, "TimeOtp-Period"), DEFAULT_PERIOD);
        HashAlgo algo = HashAlgo.fromString(KdbxDatabase.getEntryString(entry, "TimeOtp-Algorithm"));
        return new Totp(Type.TOTP, TokenType.RFC6238, key, algo, digits, period, DEFAULT_COUNTER, "", "");
    }

    private static Totp parseHmacOtp(XmlNode entry) {
        byte[] key = readOfficialSecret(entry, "HmacOtp-Secret", "HmacOtp-Secret-Hex",
                "HmacOtp-Secret-Base32", "HmacOtp-Secret-Base64");
        if (key == null || key.length == 0) return null;
        long counter = parseLongSafe(KdbxDatabase.getEntryString(entry, "HmacOtp-Counter"), DEFAULT_COUNTER);
        return new Totp(Type.HOTP, TokenType.RFC4226, key, HashAlgo.SHA1, DEFAULT_DIGITS, DEFAULT_PERIOD, counter, "", "");
    }

    private static byte[] readOfficialSecret(XmlNode entry, String utf8Key, String hexKey,
                                             String b32Key, String b64Key) {
        String b32 = KdbxDatabase.getEntryString(entry, b32Key);
        if (!b32.isEmpty()) {
            byte[] k = safeDecodeBase32(b32);
            if (k.length > 0) return k;
        }
        String hex = KdbxDatabase.getEntryString(entry, hexKey);
        if (!hex.isEmpty()) {
            byte[] k = safeDecodeHex(hex);
            if (k.length > 0) return k;
        }
        String b64 = KdbxDatabase.getEntryString(entry, b64Key);
        if (!b64.isEmpty()) {
            try {
                byte[] k = Bytes.fromBase64(b64.trim());
                if (k.length > 0) return k;
            } catch (Throwable ignored) {}
        }
        String utf8 = KdbxDatabase.getEntryString(entry, utf8Key);
        if (!utf8.isEmpty()) return utf8.getBytes(StandardCharsets.UTF_8);
        return null;
    }

    private static Totp parseOtpAuthUri(String rawUri) {
        try {
            // Manual URI parsing avoids java.net.URI failing on spaces/unencoded chars in labels
            String afterScheme = rawUri.substring("otpauth://".length());
            int qIdx = afterScheme.indexOf('?');
            if (qIdx < 0) return null;
            String authAndPath = afterScheme.substring(0, qIdx);
            String query = afterScheme.substring(qIdx + 1);
            int hashIdx = query.indexOf('#');
            if (hashIdx >= 0) query = query.substring(0, hashIdx);

            int slashIdx = authAndPath.indexOf('/');
            String authority = (slashIdx >= 0 ? authAndPath.substring(0, slashIdx) : authAndPath)
                    .toLowerCase(Locale.US);
            String label = slashIdx >= 0 ? urlDecode(authAndPath.substring(slashIdx + 1)) : "";

            Type type = "hotp".equals(authority) ? Type.HOTP : Type.TOTP;
            TokenType tokenType = "steam".equals(authority) ? TokenType.STEAM
                    : (type == Type.HOTP ? TokenType.RFC4226 : TokenType.RFC6238);

            String issuer = "";
            String name = label;
            int colon = label.indexOf(':');
            if (colon >= 0) {
                issuer = label.substring(0, colon).trim();
                name = label.substring(colon + 1).trim();
            }

            String secretRaw = null;
            int digits = (tokenType == TokenType.STEAM) ? STEAM_DIGITS : DEFAULT_DIGITS;
            int period = DEFAULT_PERIOD;
            long counter = DEFAULT_COUNTER;
            HashAlgo algo = HashAlgo.SHA1;

            for (String part : query.split("&")) {
                int eq = part.indexOf('=');
                if (eq <= 0) continue;
                String k = urlDecode(part.substring(0, eq)).toLowerCase(Locale.US);
                String v = urlDecode(part.substring(eq + 1));
                if ("secret".equals(k)) secretRaw = v;
                else if ("digits".equals(k)) digits = parseIntSafe(v, digits);
                else if ("period".equals(k)) period = parseIntSafe(v, period);
                else if ("counter".equals(k)) counter = parseLongSafe(v, counter);
                else if ("algorithm".equals(k)) algo = HashAlgo.fromString(v);
                else if ("issuer".equals(k) && !v.isEmpty()) issuer = v;
                else if ("encoder".equals(k)) {
                    if (v.equalsIgnoreCase("steam")) {
                        tokenType = TokenType.STEAM;
                        type = Type.TOTP;
                        if (digits == DEFAULT_DIGITS) digits = STEAM_DIGITS;
                    }
                }
            }
            if (secretRaw == null || secretRaw.trim().isEmpty()) return null;
            // Handle double URL-encoding if present (e.g. %253D)
            if (secretRaw.contains("%")) secretRaw = urlDecode(secretRaw);
            byte[] key = safeDecodeBase32(secretRaw);
            if (key.length == 0) return null;
            if (tokenType == TokenType.STEAM && (digits < 5 || digits > 10)) digits = STEAM_DIGITS;
            return new Totp(type, tokenType, key, algo, digits, period, counter, issuer, name);
        } catch (Throwable e) {
            return null;
        }
    }

    private static Totp parseKeyValue(String s) {
        String secret = null;
        int digits = DEFAULT_DIGITS;
        int period = DEFAULT_PERIOD;
        TokenType tt = TokenType.RFC6238;
        for (String part : s.split("&")) {
            int eq = part.indexOf('=');
            if (eq <= 0) continue;
            String k = part.substring(0, eq).trim().toLowerCase(Locale.US);
            String v = urlDecode(part.substring(eq + 1).trim());
            if ("key".equals(k) || "secret".equals(k)) secret = v;
            else if ("size".equals(k) || "digits".equals(k)) digits = parseIntSafe(v, digits);
            else if ("step".equals(k) || "period".equals(k)) period = parseIntSafe(v, period);
            else if ("encoder".equals(k) && "steam".equalsIgnoreCase(v)) {
                tt = TokenType.STEAM;
                digits = STEAM_DIGITS;
            }
        }
        if (secret == null || secret.isEmpty()) return null;
        byte[] key = safeDecodeBase32(secret);
        if (key.length == 0) return null;
        return new Totp(Type.TOTP, tt, key, HashAlgo.SHA1, digits, period, DEFAULT_COUNTER, "", "");
    }

    public String generate(long epochSeconds) {
        if (secret.length == 0) return "";
        long ctr = (type == Type.HOTP) ? counter : (epochSeconds / period);
        return computeCode(ctr);
    }

    public String safeGenerate(long epochSeconds) {
        try {
            return generate(epochSeconds);
        } catch (Throwable e) {
            return "";
        }
    }

    private String computeCode(long ctr) {
        byte[] msg = new byte[8];
        long c = ctr;
        for (int i = 7; i >= 0; i--) {
            msg[i] = (byte) (c & 0xFF);
            c >>>= 8;
        }
        byte[] hash = Bytes.hmac(hashAlgo.jcaName, secret, msg);
        int offset = hash[hash.length - 1] & 0x0F;
        int binary = ((hash[offset] & 0x7F) << 24)
                | ((hash[offset + 1] & 0xFF) << 16)
                | ((hash[offset + 2] & 0xFF) << 8)
                | (hash[offset + 3] & 0xFF);
        if (tokenType == TokenType.STEAM) {
            char[] out = new char[digits];
            int val = binary;
            for (int i = 0; i < digits; i++) {
                out[i] = STEAM_CHARS[val % STEAM_CHARS.length];
                val /= STEAM_CHARS.length;
            }
            return new String(out);
        }
        long mod = 1L;
        for (int i = 0; i < digits; i++) mod *= 10L;
        long otp = (binary & 0x7FFFFFFFL) % mod;
        return String.format(Locale.US, "%0" + digits + "d", otp);
    }

    public String formatCode(String code) {
        if (code == null || code.isEmpty()) return "";
        if (tokenType == TokenType.STEAM) return code;
        StringBuilder sb = new StringBuilder(code.length() + 4);
        for (int i = 0; i < code.length(); i++) {
            if (i > 0 && (code.length() - i) % 3 == 0) sb.append(' ');
            sb.append(code.charAt(i));
        }
        return sb.toString();
    }

    public int secondsRemaining(long epochSeconds) {
        if (type == Type.HOTP) return period;
        return period - (int) (epochSeconds % period);
    }

    public String buildOtpUri(String fallbackTitle, String fallbackUsername) {
        String auth = (type == Type.HOTP) ? "hotp" : "totp";
        String iss = (issuer != null && !issuer.isEmpty()) ? issuer : (fallbackTitle == null ? "" : fallbackTitle);
        String acc = (name != null && !name.isEmpty()) ? name : (fallbackUsername == null ? "" : fallbackUsername);
        StringBuilder sb = new StringBuilder();
        sb.append("otpauth://").append(auth).append('/');
        if (!iss.isEmpty()) sb.append(urlEncode(iss)).append("%3A");
        sb.append(urlEncode(acc));
        sb.append("?secret=").append(urlEncode(encodeBase32(secret)));
        if (type == Type.HOTP) {
            sb.append("&counter=").append(counter);
        } else {
            sb.append("&period=").append(period);
        }
        sb.append("&digits=").append(digits);
        if (!iss.isEmpty()) sb.append("&issuer=").append(urlEncode(iss));
        if (tokenType == TokenType.STEAM) {
            sb.append("&encoder=steam");
        } else {
            sb.append("&algorithm=").append(hashAlgo.uriName);
        }
        return sb.toString();
    }

    public void applyToEntry(XmlNode entry, String fallbackTitle, String fallbackUser, boolean useOfficialFields) {
        clearOtpFields(entry);
        if (useOfficialFields) {
            String b32 = encodeBase32(secret);
            if (type == Type.HOTP) {
                KdbxDatabase.setEntryString(entry, "HmacOtp-Secret-Base32", b32, true);
                KdbxDatabase.setEntryString(entry, "HmacOtp-Counter", String.valueOf(counter), false);
            } else {
                KdbxDatabase.setEntryString(entry, "TimeOtp-Secret-Base32", b32, true);
                KdbxDatabase.setEntryString(entry, "TimeOtp-Length", String.valueOf(digits), false);
                KdbxDatabase.setEntryString(entry, "TimeOtp-Period", String.valueOf(period), false);
                KdbxDatabase.setEntryString(entry, "TimeOtp-Algorithm", hashAlgo.keepassName, false);
            }
        } else {
            KdbxDatabase.setEntryString(entry, "otp", buildOtpUri(fallbackTitle, fallbackUser), true);
        }
    }

    public static void clearOtpFields(XmlNode entry) {
        String[] keys = {
            "otp", "TOTP Seed", "TOTP Settings",
            "TimeOtp-Secret", "TimeOtp-Secret-Hex", "TimeOtp-Secret-Base32", "TimeOtp-Secret-Base64",
            "TimeOtp-Length", "TimeOtp-Period", "TimeOtp-Algorithm",
            "HmacOtp-Secret", "HmacOtp-Secret-Hex", "HmacOtp-Secret-Base32", "HmacOtp-Secret-Base64",
            "HmacOtp-Counter"
        };
        for (String k : keys) KdbxDatabase.removeEntryString(entry, k);
    }

    public static boolean isOtpFieldKey(String k) {
        if (k == null) return false;
        return "otp".equals(k)
                || "TOTP Seed".equals(k) || "TOTP Settings".equals(k)
                || k.startsWith("TimeOtp-") || k.startsWith("HmacOtp-");
    }

    public static Totp incrementHotpCounter(XmlNode entry) {
        Totp cur = parseFromEntry(entry);
        if (cur == null || cur.type != Type.HOTP) return cur;
        long next = cur.counter + 1L;
        Totp updated = new Totp(cur.type, cur.tokenType, cur.secret, cur.hashAlgo,
                cur.digits, cur.period, next, cur.issuer, cur.name);
        boolean official = !KdbxDatabase.getEntryString(entry, "HmacOtp-Secret-Base32").isEmpty()
                || !KdbxDatabase.getEntryString(entry, "HmacOtp-Secret").isEmpty()
                || !KdbxDatabase.getEntryString(entry, "HmacOtp-Secret-Hex").isEmpty()
                || !KdbxDatabase.getEntryString(entry, "HmacOtp-Secret-Base64").isEmpty();
        if (official) {
            KdbxDatabase.setEntryString(entry, "HmacOtp-Counter", String.valueOf(next), false);
        } else {
            KdbxDatabase.setEntryString(entry, "otp",
                    updated.buildOtpUri(KdbxDatabase.getEntryString(entry, "Title"),
                            KdbxDatabase.getEntryString(entry, "UserName")), true);
        }
        return updated;
    }

    public void wipe() {
        Bytes.wipe(secret);
    }

    public static byte[] decodeBase32(String src) {
        if (src == null) throw new IllegalArgumentException("Empty Base32");
        String s = src.toUpperCase(Locale.US).replaceAll("[\\s=-]+", "");
        if (s.isEmpty()) return new byte[0];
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
                out[count++] = (byte) ((buffer >>> (bitsLeft - 8)) & 0xFF);
                bitsLeft -= 8;
            }
        }
        return Arrays.copyOf(out, count);
    }

    public static byte[] safeDecodeBase32(String src) {
        if (src == null) return new byte[0];
        String s = src.toUpperCase(Locale.US).replaceAll("[\\s=-]+", "");
        if (s.isEmpty()) return new byte[0];
        // Filter out accidental stray non-Base32 characters cleanly if needed
        StringBuilder clean = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c >= 'A' && c <= 'Z') || (c >= '2' && c <= '7')) clean.append(c);
        }
        if (clean.length() < 2) return new byte[0];
        try {
            return decodeBase32(clean.toString());
        } catch (Throwable e) {
            return new byte[0];
        }
    }

    public static String encodeBase32(byte[] data) {
        if (data == null || data.length == 0) return "";
        StringBuilder sb = new StringBuilder((data.length * 8 + 4) / 5);
        int buffer = data[0] & 0xFF;
        int next = 1;
        int bitsLeft = 8;
        while (bitsLeft > 0 || next < data.length) {
            if (bitsLeft < 5) {
                if (next < data.length) {
                    buffer = (buffer << 8) | (data[next++] & 0xFF);
                    bitsLeft += 8;
                } else {
                    int pad = 5 - bitsLeft;
                    buffer <<= pad;
                    bitsLeft += pad;
                }
            }
            int idx = 0x1F & (buffer >>> (bitsLeft - 5));
            bitsLeft -= 5;
            sb.append(BASE32_ALPHABET.charAt(idx));
        }
        return sb.toString();
    }

    public static byte[] safeDecodeHex(String hex) {
        if (hex == null) return new byte[0];
        String s = hex.replaceAll("[\\s:-]+", "");
        if (s.length() < 2 || (s.length() & 1) != 0) return new byte[0];
        byte[] out = new byte[s.length() / 2];
        for (int i = 0; i < out.length; i++) {
            int hi = Character.digit(s.charAt(i * 2), 16);
            int lo = Character.digit(s.charAt(i * 2 + 1), 16);
            if (hi < 0 || lo < 0) return new byte[0];
            out[i] = (byte) ((hi << 4) | lo);
        }
        return out;
    }

    private static String urlDecode(String s) {
        if (s == null) return "";
        try {
            // Preserve literal '+' as '+' rather than turning into space in Base32/secret contexts
            return URLDecoder.decode(s.replace("+", "%2B"), "UTF-8");
        } catch (Throwable e) {
            return s;
        }
    }

    private static String urlEncode(String s) {
        if (s == null) return "";
        try {
            return URLEncoder.encode(s, "UTF-8").replace("+", "%20");
        } catch (Throwable e) {
            return s;
        }
    }

    private static int parseIntSafe(String s, int def) {
        if (s == null || s.trim().isEmpty()) return def;
        try { return Integer.parseInt(s.trim()); } catch (Throwable e) { return def; }
    }

    private static long parseLongSafe(String s, long def) {
        if (s == null || s.trim().isEmpty()) return def;
        try { return Long.parseLong(s.trim()); } catch (Throwable e) { return def; }
    }
}
