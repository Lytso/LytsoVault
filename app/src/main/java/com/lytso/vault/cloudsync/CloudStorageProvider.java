/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 */
package com.lytso.vault.cloudsync;

import java.io.File;

public interface CloudStorageProvider {
    SyncModels.CloudObjectMeta head() throws Exception;
    SyncModels.DownloadResult downloadTo(File destination);
    SyncModels.UploadResult uploadAtomic(File sourceFile, String expectedEtag, boolean isInitialCreate);
    SyncModels.VersioningStatus checkVersioning();
}
