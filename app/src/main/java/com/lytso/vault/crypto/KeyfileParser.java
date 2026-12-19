/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 * Parses KeePass keyfiles: XML v1 (Base64), XML v2 (hex + hash), raw 32B, hex 64ch, or SHA-256 fallback.
 */
package com.lytso.vault.crypto;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

public final class KeyfileParser {
    private KeyfileParser() {}

    public static byte[] parse(byte[] raw) {
        if (raw == null || raw.length == 0) return null;
        if (raw.length == 32) return Arrays.copyOf(raw, 32);

        String text = new String(raw, StandardCharsets.UTF_8).trim();
        if (text.length() == 64 && text.matches("[0-9a-fA-F]{64}")) {
            return Bytes.fromHex(text);
        }
        if (text.startsWith("<") && text.contains("<KeyFile")) {
            int dataStart = text.indexOf("<Data");
            if (dataStart >= 0) {
                int tagEnd = text.indexOf('>', dataStart);
                int dataEnd = text.indexOf("</Data>", tagEnd);
                if (tagEnd > 0 && dataEnd > tagEnd) {
                    String openTag = text.substring(dataStart, tagEnd + 1);
                    String body = text.substring(tagEnd + 1, dataEnd).replaceAll("\\s+", "");
                    int hashAttr = openTag.indexOf("Hash=\"");
                    if (hashAttr >= 0 && text.contains("<Version>2.0")) {
                        byte[] key = Bytes.fromHex(body);
                        int hashEnd = openTag.indexOf('"', hashAttr + 6);
                        if (hashEnd > hashAttr + 6) {
                            String expected = openTag.substring(hashAttr + 6, hashEnd).toLowerCase();
                            String actual = Bytes.toHex(Bytes.sha256(key)).substring(0, 8);
                            if (!expected.equals(actual)) {
                                throw new IllegalArgumentException("Keyfile v2 hash mismatch");
                            }
                        }
                        return key;
                    }
                    byte[] decoded = Bytes.fromBase64(body);
                    if (decoded.length == 32) return decoded;
                }
            }
        }
        return Bytes.sha256(raw);
    }
}
