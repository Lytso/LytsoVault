/*
 * Copyright 2026 Lytso.
 *
 * This file is part of LytsoVault.
 *
 * LytsoVault is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package com.lytso.vault.cloudsync

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.SortedMap
import java.util.TimeZone
import java.util.TreeMap

/**
 * Pure-Kotlin AWS Signature Version 4 signer compatible with AWS S3, Cloudflare R2, and MinIO.
 */
object AwsSigV4 {

    const val EMPTY_SHA256 = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"

    data class SignedHeaders(
        val amzDate: String,
        val contentSha256: String,
        val authorization: String
    )

    fun formatAmzDate(timestampMs: Long): String {
        val fmt = SimpleDateFormat("yyyyMMdd'T'HHmmss'Z'", Locale.US)
        fmt.timeZone = TimeZone.getTimeZone("UTC")
        return fmt.format(Date(timestampMs))
    }

    fun sign(
        method: String,
        canonicalUri: String,
        queryParams: Map<String, String> = emptyMap(),
        headers: Map<String, String>,
        payloadSha256: String,
        accessKeyId: String,
        secretAccessKey: String,
        region: String,
        service: String = "s3",
        amzDate: String
    ): SignedHeaders {
        val dateStamp = amzDate.substring(0, 8)

        val canonicalHeadersMap: SortedMap<String, String> = TreeMap()
        headers.forEach { (k, v) ->
            canonicalHeadersMap[k.trim().lowercase(Locale.US)] =
                v.trim().replace(Regex("\\s+"), " ")
        }
        canonicalHeadersMap["x-amz-content-sha256"] = payloadSha256
        canonicalHeadersMap["x-amz-date"] = amzDate

        val canonicalHeaders = buildString {
            canonicalHeadersMap.forEach { (k, v) ->
                append(k).append(':').append(v).append('\n')
            }
        }
        val signedHeadersList = canonicalHeadersMap.keys.joinToString(";")

        val encodedQuery = queryParams.entries
            .map { uriEncode(it.key, true) to uriEncode(it.value, true) }
            .sortedWith(compareBy({ it.first }, { it.second }))
            .joinToString("&") { "${it.first}=${it.second}" }

        val normalizedUri = if (canonicalUri.isEmpty()) "/" else canonicalUri
        val canonicalRequest = listOf(
            method.uppercase(Locale.US),
            normalizedUri,
            encodedQuery,
            canonicalHeaders,
            signedHeadersList,
            payloadSha256
        ).joinToString("\n")

        val credentialScope = "$dateStamp/$region/$service/aws4_request"
        val stringToSign = listOf(
            "AWS4-HMAC-SHA256",
            amzDate,
            credentialScope,
            SyncHashing.sha256Hex(canonicalRequest.toByteArray(Charsets.UTF_8))
        ).joinToString("\n")

        val kDate = SyncHashing.hmacSha256("AWS4$secretAccessKey".toByteArray(Charsets.UTF_8), dateStamp.toByteArray(Charsets.UTF_8))
        val kRegion = SyncHashing.hmacSha256(kDate, region.toByteArray(Charsets.UTF_8))
        val kService = SyncHashing.hmacSha256(kRegion, service.toByteArray(Charsets.UTF_8))
        val kSigning = SyncHashing.hmacSha256(kService, "aws4_request".toByteArray(Charsets.UTF_8))
        val signature = with(SyncHashing) {
            hmacSha256(kSigning, stringToSign.toByteArray(Charsets.UTF_8)).toHex()
        }

        val authorization = "AWS4-HMAC-SHA256 Credential=$accessKeyId/$credentialScope, " +
            "SignedHeaders=$signedHeadersList, Signature=$signature"

        return SignedHeaders(
            amzDate = amzDate,
            contentSha256 = payloadSha256,
            authorization = authorization
        )
    }

    fun uriEncode(value: String, encodeSlash: Boolean): String {
        val bytes = value.toByteArray(Charsets.UTF_8)
        val out = StringBuilder(bytes.size)
        for (raw in bytes) {
            val ch = raw.toInt() and 0xFF
            val unreserved = (ch in 'A'.code..'Z'.code) ||
                (ch in 'a'.code..'z'.code) ||
                (ch in '0'.code..'9'.code) ||
                ch == '-'.code || ch == '_'.code || ch == '.'.code || ch == '~'.code
            if (unreserved || (ch == '/'.code && !encodeSlash)) {
                out.append(ch.toChar())
            } else {
                out.append('%')
                out.append(String.format(Locale.US, "%02X", ch))
            }
        }
        return out.toString()
    }
}
