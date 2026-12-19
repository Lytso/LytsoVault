/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 * Pure-Java AWS Signature V4 signer (S3 / Cloudflare R2 / MinIO).
 */
package com.lytso.vault.cloudsync;

import com.lytso.vault.crypto.Bytes;

import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.TreeMap;

public final class AwsSigV4 {
    private AwsSigV4() {}

    public static String amzDate(long epochMs) {
        SimpleDateFormat f = new SimpleDateFormat("yyyyMMdd'T'HHmmss'Z'", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f.format(new Date(epochMs));
    }

    public static String dateStamp(long epochMs) {
        SimpleDateFormat f = new SimpleDateFormat("yyyyMMdd", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f.format(new Date(epochMs));
    }

    public static String authorizationHeader(
            String method,
            String canonicalUri,
            String canonicalQuery,
            Map<String, String> headersToSign,
            String payloadSha256Hex,
            String accessKeyId,
            String secretAccessKey,
            String region,
            String service,
            String amzDate,
            String dateStamp
    ) {
        TreeMap<String, String> sorted = new TreeMap<String, String>();
        for (Map.Entry<String, String> e : headersToSign.entrySet()) {
            sorted.put(e.getKey().toLowerCase(Locale.US).trim(), e.getValue().trim().replaceAll("\\s+", " "));
        }
        StringBuilder canonHeaders = new StringBuilder();
        StringBuilder signedHeaders = new StringBuilder();
        for (Map.Entry<String, String> e : sorted.entrySet()) {
            canonHeaders.append(e.getKey()).append(':').append(e.getValue()).append('\n');
            if (signedHeaders.length() > 0) signedHeaders.append(';');
            signedHeaders.append(e.getKey());
        }
        String canonicalRequest = method.toUpperCase(Locale.US) + "\n"
                + canonicalUri + "\n"
                + (canonicalQuery == null ? "" : canonicalQuery) + "\n"
                + canonHeaders + "\n"
                + signedHeaders + "\n"
                + payloadSha256Hex;

        String scope = dateStamp + "/" + region + "/" + service + "/aws4_request";
        String stringToSign = "AWS4-HMAC-SHA256\n"
                + amzDate + "\n"
                + scope + "\n"
                + Bytes.toHex(Bytes.sha256(Bytes.utf8(canonicalRequest)));

        byte[] kDate = Bytes.hmacSha256(Bytes.utf8("AWS4" + secretAccessKey), Bytes.utf8(dateStamp));
        byte[] kRegion = Bytes.hmacSha256(kDate, Bytes.utf8(region));
        byte[] kService = Bytes.hmacSha256(kRegion, Bytes.utf8(service));
        byte[] kSigning = Bytes.hmacSha256(kService, Bytes.utf8("aws4_request"));
        String signature = Bytes.toHex(Bytes.hmacSha256(kSigning, Bytes.utf8(stringToSign)));
        Bytes.wipe(kDate); Bytes.wipe(kRegion); Bytes.wipe(kService); Bytes.wipe(kSigning);

        return "AWS4-HMAC-SHA256 Credential=" + accessKeyId + "/" + scope
                + ", SignedHeaders=" + signedHeaders
                + ", Signature=" + signature;
    }

    public static String encodePath(String path) {
        if (path == null || path.isEmpty()) return "/";
        String[] parts = path.split("/");
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (p.isEmpty()) continue;
            sb.append('/').append(rfc3986Encode(p));
        }
        return sb.length() == 0 ? "/" : sb.toString();
    }

    public static String rfc3986Encode(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8")
                    .replace("+", "%20")
                    .replace("*", "%2A")
                    .replace("%7E", "~");
        } catch (Exception e) {
            return s;
        }
    }
}
