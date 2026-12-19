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

import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

interface CloudStorageProvider {
    suspend fun head(): Result<CloudObjectMeta?>
    suspend fun downloadTo(destFile: File): DownloadResult
    suspend fun uploadAtomic(
        sourceFile: File,
        ifMatchEtag: String?,
        isInitialCreate: Boolean
    ): UploadResult
    suspend fun checkVersioning(): VersioningStatus = VersioningStatus.UNKNOWN
}

object CloudHttpClient {
    val shared: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(45, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(true)
            .build()
    }
}
