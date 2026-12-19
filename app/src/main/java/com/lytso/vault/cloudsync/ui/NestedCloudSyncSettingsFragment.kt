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
package com.lytso.vault.cloudsync.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.widget.EditText
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import androidx.preference.EditTextPreference
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.SwitchPreferenceCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.kunzisoft.keepass.R
import com.kunzisoft.keepass.activities.MainCredentialActivity
import com.kunzisoft.keepass.database.ContextualDatabase
import com.kunzisoft.keepass.settings.NestedSettingsFragment
import com.kunzisoft.keepass.settings.SettingsActivity
import com.lytso.vault.cloudsync.CloudSyncManager
import com.lytso.vault.cloudsync.GoogleDriveProvider
import com.lytso.vault.cloudsync.ProviderType
import com.lytso.vault.cloudsync.S3Preset
import com.lytso.vault.cloudsync.SyncOutcome
import com.lytso.vault.cloudsync.SyncState
import com.lytso.vault.cloudsync.VaultSecretStore
import com.lytso.vault.cloudsync.VaultSyncConfig
import com.lytso.vault.cloudsync.VersioningStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/**
 * Native sliding Cloud Sync settings screen embedded directly inside SettingsActivity.
 * Every preference uses persistent="false" so secrets and config never leak into SharedPreferences
 * or Android Auto Backup; all state lives in CloudStorageConfigStore + AndroidKeyStore VaultSecretStore.
 */
class NestedCloudSyncSettingsFragment : NestedSettingsFragment() {

    private lateinit var manager: CloudSyncManager
    private var currentConfig: VaultSyncConfig? = null
    private var isSyncRunning = false
    private var lastVersioningMessage: String? = null

    private val importVaultLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            importVaultUri(uri)
        }
    }

    override fun onCreateScreenPreference(
        screen: Screen,
        savedInstanceState: Bundle?,
        rootKey: String?
    ) {
        setPreferencesFromResource(R.xml.preferences_cloud_sync, rootKey)
        manager = CloudSyncManager.getInstance(requireContext())
        ensureConfig()
        setupPreferences()
        refreshUi()
    }

    override fun onResume() {
        super.onResume()
        (activity as? SettingsActivity)?.consumePendingOAuthRedirect()?.let { uri ->
            handleOAuthRedirect(uri)
        }
        currentConfig = currentConfig?.let { manager.configStore.getById(it.vaultId) } ?: ensureConfig()
        refreshUi()
    }

    private fun ensureConfig(): VaultSyncConfig {
        val existing = manager.configStore.loadAll().firstOrNull()
        val cfg = existing ?: manager.createOrUpdateVaultConfig(
            displayName = getString(R.string.cloud_sync_default_vault_label),
            localFileName = "vault.kdbx"
        ) { it }
        currentConfig = cfg
        return cfg
    }

    private fun updateConfig(mutate: (VaultSyncConfig) -> VaultSyncConfig): VaultSyncConfig {
        val base = ensureConfig()
        val updated = manager.createOrUpdateVaultConfig(
            existingId = base.vaultId,
            displayName = base.displayName,
            localFileName = base.localFileName,
            mutate = mutate
        )
        currentConfig = updated
        return updated
    }

    private fun setupPreferences() {
        pref<Preference>(KEY_VAULT_INFO)?.setOnPreferenceClickListener {
            openManagedVault()
            true
        }

        pref<Preference>(KEY_SYNC_NOW)?.setOnPreferenceClickListener {
            runSyncNow()
            true
        }

        pref<Preference>(KEY_IMPORT)?.setOnPreferenceClickListener {
            importVaultLauncher.launch(arrayOf("*/*"))
            true
        }

        pref<Preference>(KEY_SNAPSHOTS)?.setOnPreferenceClickListener {
            showSnapshotsDialog()
            true
        }

        pref<Preference>(KEY_CONFLICTS)?.setOnPreferenceClickListener {
            showConflictsDialog()
            true
        }

        pref<Preference>(KEY_REUPLOAD)?.setOnPreferenceClickListener {
            confirmReuploadMissing()
            true
        }

        pref<ListPreference>(KEY_PROVIDER)?.setOnPreferenceChangeListener { _, newValue ->
            val provider = runCatching { ProviderType.valueOf(newValue as String) }
                .getOrDefault(ProviderType.S3_COMPATIBLE)
            updateConfig { it.copy(provider = provider) }
            refreshUi()
            true
        }

        bindTextPref(KEY_DISPLAY_NAME) { cfg, value ->
            cfg.copy(displayName = value.trim().ifEmpty { getString(R.string.cloud_sync_default_vault_label) })
        }
        bindTextPref(KEY_REMOTE_PATH) { cfg, value ->
            cfg.copy(remotePath = value.trim().ifEmpty { "vault.kdbx" })
        }

        // S3 / R2 / MinIO
        pref<ListPreference>(KEY_S3_PRESET)?.setOnPreferenceChangeListener { _, newValue ->
            val preset = runCatching { S3Preset.valueOf(newValue as String) }
                .getOrDefault(S3Preset.CLOUDFLARE_R2)
            updateConfig {
                it.copy(
                    s3Preset = preset,
                    s3Region = if (it.s3Region.isBlank() || preset == S3Preset.CLOUDFLARE_R2) {
                        preset.defaultRegion
                    } else {
                        it.s3Region
                    },
                    s3ForcePathStyle = preset.defaultForcePathStyle
                )
            }
            refreshUi()
            true
        }
        bindTextPref(KEY_S3_ENDPOINT) { cfg, value -> cfg.copy(s3Endpoint = value.trim()) }
        bindTextPref(KEY_S3_REGION) { cfg, value ->
            cfg.copy(s3Region = value.trim().ifEmpty { cfg.s3Preset.defaultRegion })
        }
        bindTextPref(KEY_S3_BUCKET) { cfg, value -> cfg.copy(s3Bucket = value.trim()) }
        bindSecretPref(KEY_S3_ACCESS_KEY, VaultSecretStore.KEY_S3_ACCESS_KEY, trim = true, masked = false)
        bindSecretPref(KEY_S3_SECRET_KEY, VaultSecretStore.KEY_S3_SECRET_KEY, trim = true, masked = true)
        pref<SwitchPreferenceCompat>(KEY_S3_PATH_STYLE)?.setOnPreferenceChangeListener { _, newValue ->
            updateConfig { it.copy(s3ForcePathStyle = newValue as Boolean) }
            true
        }
        pref<Preference>(KEY_CHECK_VERSIONING)?.setOnPreferenceClickListener {
            runCheckVersioning()
            true
        }

        // WebDAV
        bindTextPref(KEY_WEBDAV_URL) { cfg, value -> cfg.copy(webdavBaseUrl = value.trim()) }
        bindSecretPref(KEY_WEBDAV_USER, VaultSecretStore.KEY_WEBDAV_USER, trim = true, masked = false)
        bindSecretPref(KEY_WEBDAV_PASSWORD, VaultSecretStore.KEY_WEBDAV_PASSWORD, trim = false, masked = true)

        // Google Drive
        bindTextPref(KEY_DRIVE_CLIENT_ID) { cfg, value -> cfg.copy(driveClientId = value.trim()) }
        pref<Preference>(KEY_DRIVE_CONNECT)?.setOnPreferenceClickListener {
            launchDriveOAuth()
            true
        }
        pref<Preference>(KEY_DRIVE_FOLDER)?.setOnPreferenceClickListener {
            showDriveFolderPicker()
            true
        }
        bindTextPref(KEY_DRIVE_FILE_ID) { cfg, value -> cfg.copy(driveFileId = value.trim()) }

        // Safety & Automation
        pref<SwitchPreferenceCompat>(KEY_AUTO_SYNC)?.setOnPreferenceChangeListener { _, newValue ->
            updateConfig { it.copy(autoSyncEnabled = newValue as Boolean) }
            true
        }
        pref<SwitchPreferenceCompat>(KEY_AUTO_PULL)?.setOnPreferenceChangeListener { _, newValue ->
            updateConfig { it.copy(autoPullOnOpen = newValue as Boolean) }
            true
        }
        pref<SwitchPreferenceCompat>(KEY_ALLOW_HTTP)?.setOnPreferenceChangeListener { _, newValue ->
            updateConfig { it.copy(allowInsecureHttp = newValue as Boolean) }
            true
        }
    }

    private fun bindTextPref(key: String, mutate: (VaultSyncConfig, String) -> VaultSyncConfig) {
        pref<EditTextPreference>(key)?.apply {
            setOnBindEditTextListener { editText ->
                editText.setSingleLine(true)
            }
            setOnPreferenceChangeListener { _, newValue ->
                val raw = (newValue as? String).orEmpty()
                updateConfig { mutate(it, raw) }
                Toast.makeText(requireContext(), R.string.cloud_sync_saved, Toast.LENGTH_SHORT).show()
                refreshUi()
                true
            }
        }
    }

    private fun bindSecretPref(key: String, secretKey: String, trim: Boolean, masked: Boolean) {
        pref<EditTextPreference>(key)?.apply {
            setOnBindEditTextListener { editText ->
                editText.setSingleLine(true)
                if (masked) {
                    editText.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                }
            }
            setOnPreferenceChangeListener { _, newValue ->
                val cfg = ensureConfig()
                val raw = (newValue as? String).orEmpty()
                val cleaned = if (trim) raw.trim() else raw
                manager.secretStore.putSecret(cfg.vaultId, secretKey, cleaned)
                Toast.makeText(requireContext(), R.string.cloud_sync_saved, Toast.LENGTH_SHORT).show()
                refreshUi()
                true
            }
        }
    }

    private fun refreshUi() {
        if (!isAdded) return
        val cfg = ensureConfig()
        val localFile = manager.managedVaultFile(cfg.vaultId, cfg.localFileName)
        val snapCount = manager.snapshotsFor(cfg.vaultId).listSnapshots().size
        val conflictCount = manager.listConflictFiles().size

        // Status & details
        pref<Preference>(KEY_STATUS)?.apply {
            title = if (isSyncRunning) {
                getString(R.string.cloud_sync_state_syncing)
            } else {
                stateLabel(cfg.syncState)
            }
            val lastSyncText = if (cfg.lastSyncedAt > 0L) {
                DateFormat.getDateTimeInstance(
                    DateFormat.SHORT,
                    DateFormat.MEDIUM,
                    Locale.getDefault()
                ).format(Date(cfg.lastSyncedAt))
            } else {
                getString(R.string.cloud_sync_never)
            }
            val noneLabel = getString(R.string.cloud_sync_none)
            val etagShort = cfg.lastEtag?.take(12) ?: noneLabel
            val shaShort = cfg.lastSha256?.take(12) ?: noneLabel
            summary = buildString {
                append(getString(R.string.cloud_sync_last_sync_line, lastSyncText))
                append('\n')
                append(getString(R.string.cloud_sync_integrity_line, etagShort, shaShort))
                if (!cfg.lastError.isNullOrBlank()) {
                    append('\n')
                    append(getString(R.string.cloud_sync_note_line, cfg.lastError))
                }
            }
        }

        pref<Preference>(KEY_VAULT_INFO)?.apply {
            if (localFile.exists()) {
                title = getString(R.string.cloud_sync_open_vault)
                summary = getString(
                    R.string.cloud_sync_local_vault_info,
                    localFile.name,
                    localFile.length()
                )
                isEnabled = true
            } else {
                title = getString(R.string.cloud_sync_open_vault)
                summary = getString(R.string.cloud_sync_no_local_vault)
                isEnabled = false
            }
        }

        pref<Preference>(KEY_SYNC_NOW)?.isEnabled = !isSyncRunning
        pref<Preference>(KEY_SNAPSHOTS)?.apply {
            title = getString(R.string.cloud_sync_snapshots_btn, snapCount)
            summary = getString(R.string.cloud_sync_snapshots_summary)
        }
        pref<Preference>(KEY_CONFLICTS)?.apply {
            isVisible = conflictCount > 0
            title = getString(R.string.cloud_sync_conflicts_btn, conflictCount)
            summary = getString(R.string.cloud_sync_conflicts_summary)
        }
        pref<Preference>(KEY_REUPLOAD)?.isVisible = cfg.syncState == SyncState.REMOTE_MISSING

        // Provider values + visibility
        val provider = cfg.provider
        pref<ListPreference>(KEY_PROVIDER)?.apply {
            value = provider.name
            summary = entry
        }
        pref<EditTextPreference>(KEY_DISPLAY_NAME)?.apply {
            text = cfg.displayName
            summary = cfg.displayName
        }
        pref<EditTextPreference>(KEY_REMOTE_PATH)?.apply {
            text = cfg.remotePath
            summary = cfg.remotePath
        }

        val isS3 = provider == ProviderType.S3_COMPATIBLE
        val isWebDav = provider == ProviderType.WEBDAV
        val isDrive = provider == ProviderType.GOOGLE_DRIVE

        pref<ListPreference>(KEY_S3_PRESET)?.apply {
            isVisible = isS3
            value = cfg.s3Preset.name
            summary = entry
        }
        val notSet = getString(R.string.cloud_sync_not_set)
        val configuredMasked = getString(R.string.cloud_sync_secret_configured)

        pref<EditTextPreference>(KEY_S3_ENDPOINT)?.apply {
            isVisible = isS3
            text = cfg.s3Endpoint
            summary = cfg.s3Endpoint.ifBlank { notSet }
        }
        pref<EditTextPreference>(KEY_S3_REGION)?.apply {
            isVisible = isS3
            text = cfg.s3Region
            summary = cfg.s3Region.ifBlank { cfg.s3Preset.defaultRegion }
        }
        pref<EditTextPreference>(KEY_S3_BUCKET)?.apply {
            isVisible = isS3
            text = cfg.s3Bucket
            summary = cfg.s3Bucket.ifBlank { notSet }
        }
        val s3Access = manager.secretStore.getSecret(cfg.vaultId, VaultSecretStore.KEY_S3_ACCESS_KEY)
        val s3Secret = manager.secretStore.getSecret(cfg.vaultId, VaultSecretStore.KEY_S3_SECRET_KEY)
        pref<EditTextPreference>(KEY_S3_ACCESS_KEY)?.apply {
            isVisible = isS3
            text = s3Access
            summary = s3Access.ifBlank { notSet }
        }
        pref<EditTextPreference>(KEY_S3_SECRET_KEY)?.apply {
            isVisible = isS3
            text = s3Secret
            summary = if (s3Secret.isNotBlank()) configuredMasked else notSet
        }
        pref<SwitchPreferenceCompat>(KEY_S3_PATH_STYLE)?.apply {
            isVisible = isS3
            isChecked = cfg.s3ForcePathStyle
        }
        pref<Preference>(KEY_CHECK_VERSIONING)?.apply {
            isVisible = isS3
            summary = lastVersioningMessage ?: getString(R.string.cloud_sync_versioning_hint)
        }

        // WebDAV
        pref<EditTextPreference>(KEY_WEBDAV_URL)?.apply {
            isVisible = isWebDav
            text = cfg.webdavBaseUrl
            summary = cfg.webdavBaseUrl.ifBlank { notSet }
        }
        val davUser = manager.secretStore.getSecret(cfg.vaultId, VaultSecretStore.KEY_WEBDAV_USER)
        val davPass = manager.secretStore.getSecret(cfg.vaultId, VaultSecretStore.KEY_WEBDAV_PASSWORD)
        pref<EditTextPreference>(KEY_WEBDAV_USER)?.apply {
            isVisible = isWebDav
            text = davUser
            summary = davUser.ifBlank { notSet }
        }
        pref<EditTextPreference>(KEY_WEBDAV_PASSWORD)?.apply {
            isVisible = isWebDav
            text = davPass
            summary = if (davPass.isNotBlank()) configuredMasked else notSet
        }

        // Google Drive
        pref<EditTextPreference>(KEY_DRIVE_CLIENT_ID)?.apply {
            isVisible = isDrive
            text = cfg.driveClientId
            summary = cfg.driveClientId.ifBlank { notSet }
        }
        pref<Preference>(KEY_DRIVE_CONNECT)?.apply {
            isVisible = isDrive
            summary = if (manager.driveOAuthHelper.isConnected(cfg.vaultId)) {
                getString(R.string.cloud_sync_drive_connected)
            } else {
                getString(R.string.cloud_sync_drive_disconnected)
            }
        }
        pref<Preference>(KEY_DRIVE_FOLDER)?.apply {
            isVisible = isDrive
            summary = cfg.driveFolderId.ifBlank { "root" }
        }
        pref<EditTextPreference>(KEY_DRIVE_FILE_ID)?.apply {
            isVisible = isDrive
            text = cfg.driveFileId
            summary = cfg.driveFileId.ifBlank { getString(R.string.cloud_sync_auto_filled) }
        }

        // Safety & Automation
        pref<SwitchPreferenceCompat>(KEY_AUTO_SYNC)?.isChecked = cfg.autoSyncEnabled
        pref<SwitchPreferenceCompat>(KEY_AUTO_PULL)?.isChecked = cfg.autoPullOnOpen
        pref<SwitchPreferenceCompat>(KEY_ALLOW_HTTP)?.apply {
            isVisible = !isDrive
            isChecked = cfg.allowInsecureHttp
        }
    }

    private fun openManagedVault() {
        val cfg = ensureConfig()
        val file = manager.managedVaultFile(cfg.vaultId, cfg.localFileName)
        if (!file.exists()) {
            Toast.makeText(requireContext(), R.string.cloud_sync_no_local_vault, Toast.LENGTH_LONG).show()
            return
        }
        val intent = Intent(Intent.ACTION_VIEW, manager.managedVaultUri(cfg))
            .setClass(requireContext(), MainCredentialActivity::class.java)
        startActivity(intent)
    }

    private fun runSyncNow() {
        val cfg = ensureConfig()
        isSyncRunning = true
        refreshUi()
        viewLifecycleOwner.lifecycleScope.launch {
            val activeDb = runCatching { ContextualDatabase.getInstance() }.getOrNull()
            val outcome = manager.syncVault(cfg.vaultId, activeDb)
            isSyncRunning = false
            currentConfig = manager.configStore.getById(cfg.vaultId)
            refreshUi()
            if (isAdded) {
                Toast.makeText(requireContext(), formatOutcomeMessage(outcome), Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun runCheckVersioning() {
        val cfg = ensureConfig()
        lastVersioningMessage = getString(R.string.cloud_sync_checking_versioning)
        refreshUi()
        viewLifecycleOwner.lifecycleScope.launch {
            val status = runCatching {
                manager.buildProvider(cfg).checkVersioning()
            }.getOrDefault(VersioningStatus.UNKNOWN)
            lastVersioningMessage = when (status) {
                VersioningStatus.ENABLED -> getString(R.string.cloud_sync_versioning_enabled)
                VersioningStatus.DISABLED_OR_SUSPENDED -> getString(R.string.cloud_sync_versioning_disabled)
                VersioningStatus.UNKNOWN -> getString(R.string.cloud_sync_versioning_unknown)
            }
            refreshUi()
        }
    }

    private fun confirmReuploadMissing() {
        val cfg = ensureConfig()
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.cloud_sync_reupload_title)
            .setMessage(R.string.cloud_sync_reupload_confirm)
            .setPositiveButton(R.string.cloud_sync_reupload_action) { _, _ ->
                isSyncRunning = true
                refreshUi()
                viewLifecycleOwner.lifecycleScope.launch {
                    val outcome = manager.reuploadAfterRemoteMissing(cfg.vaultId)
                    isSyncRunning = false
                    currentConfig = manager.configStore.getById(cfg.vaultId)
                    refreshUi()
                    if (isAdded) {
                        Toast.makeText(requireContext(), formatOutcomeMessage(outcome), Toast.LENGTH_LONG).show()
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun launchDriveOAuth() {
        val cfg = ensureConfig()
        if (cfg.driveClientId.isBlank()) {
            Toast.makeText(requireContext(), R.string.cloud_sync_drive_client_id_missing, Toast.LENGTH_LONG).show()
            return
        }
        runCatching {
            manager.driveOAuthHelper.launchAuthorization(requireContext(), cfg.vaultId, cfg.driveClientId)
        }.onFailure { err ->
            val msg = err.message ?: getString(R.string.cloud_sync_error_oauth)
            Toast.makeText(requireContext(), msg, Toast.LENGTH_LONG).show()
        }
    }

    fun handleOAuthRedirect(data: Uri) {
        val cfg = ensureConfig()
        if (cfg.driveClientId.isBlank()) return
        viewLifecycleOwner.lifecycleScope.launch {
            manager.driveOAuthHelper.handleRedirect(cfg.vaultId, cfg.driveClientId, data)
                .onSuccess {
                    if (isAdded) {
                        Toast.makeText(requireContext(), R.string.cloud_sync_drive_connected, Toast.LENGTH_SHORT).show()
                    }
                    refreshUi()
                }
                .onFailure { err ->
                    if (isAdded) {
                        val msg = err.message ?: getString(R.string.cloud_sync_error_oauth)
                        Toast.makeText(requireContext(), msg, Toast.LENGTH_LONG).show()
                    }
                }
        }
    }

    private fun showDriveFolderPicker() {
        val cfg = ensureConfig()
        val provider = runCatching { manager.buildProvider(cfg) }.getOrNull() as? GoogleDriveProvider
        if (provider == null || !manager.driveOAuthHelper.isConnected(cfg.vaultId)) {
            showManualDriveFolderDialog()
            return
        }
        viewLifecycleOwner.lifecycleScope.launch {
            provider.listVisibleFolders()
                .onSuccess { folders ->
                    if (!isAdded) return@onSuccess
                    if (folders.isEmpty()) {
                        showManualDriveFolderDialog()
                        return@onSuccess
                    }
                    val names = folders.map { it.second }.toTypedArray()
                    MaterialAlertDialogBuilder(requireContext())
                        .setTitle(R.string.cloud_sync_drive_pick_folder)
                        .setItems(names) { _, which ->
                            updateConfig { it.copy(driveFolderId = folders[which].first) }
                            refreshUi()
                        }
                        .setNeutralButton(R.string.cloud_sync_manual_entry) { _, _ ->
                            showManualDriveFolderDialog()
                        }
                        .setNegativeButton(android.R.string.cancel, null)
                        .show()
                }
                .onFailure { err ->
                    if (isAdded) {
                        val msg = err.message ?: getString(R.string.cloud_sync_error_folders)
                        Toast.makeText(requireContext(), msg, Toast.LENGTH_LONG).show()
                    }
                }
        }
    }

    private fun showManualDriveFolderDialog() {
        val cfg = ensureConfig()
        val input = EditText(requireContext()).apply {
            setSingleLine(true)
            setText(cfg.driveFolderId.ifBlank { "root" })
        }
        val pad = (20 * resources.displayMetrics.density).toInt()
        input.setPadding(pad, pad / 2, pad, pad / 2)
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.cloud_sync_hint_drive_folder)
            .setView(input)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                updateConfig { it.copy(driveFolderId = input.text.toString().trim().ifEmpty { "root" }) }
                refreshUi()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun importVaultUri(uri: Uri) {
        val cfg = ensureConfig()
        viewLifecycleOwner.lifecycleScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching { manager.importVaultIntoManagedStorage(uri, cfg) }
            }
            res.onSuccess { file ->
                currentConfig = manager.configStore.getById(cfg.vaultId)
                refreshUi()
                if (isAdded) {
                    Toast.makeText(
                        requireContext(),
                        getString(R.string.cloud_sync_imported_ok, file.name),
                        Toast.LENGTH_LONG
                    ).show()
                }
            }.onFailure { err ->
                if (isAdded) {
                    val msg = err.message ?: getString(R.string.cloud_sync_error_import)
                    Toast.makeText(requireContext(), msg, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun showSnapshotsDialog() {
        val cfg = ensureConfig()
        val snaps = manager.snapshotsFor(cfg.vaultId).listSnapshots()
        if (snaps.isEmpty()) {
            Toast.makeText(requireContext(), R.string.cloud_sync_no_snapshots, Toast.LENGTH_SHORT).show()
            return
        }
        val fmt = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM, Locale.getDefault())
        val labels = snaps.map {
            "#${it.index} • ${fmt.format(Date(it.timestampMs))} • ${it.sizeBytes} B (${it.reason})"
        }.toTypedArray()

        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.cloud_sync_snapshots_title)
            .setItems(labels) { _, which ->
                val selected = snaps[which]
                MaterialAlertDialogBuilder(requireContext())
                    .setTitle(R.string.cloud_sync_restore_title)
                    .setMessage(getString(R.string.cloud_sync_restore_confirm, selected.index))
                    .setPositiveButton(R.string.cloud_sync_restore_action) { _, _ ->
                        runCatching {
                            val active = manager.managedVaultFile(cfg.vaultId, cfg.localFileName)
                            manager.snapshotsFor(cfg.vaultId).restoreSnapshot(selected.index, active)
                        }.onSuccess {
                            refreshUi()
                            Toast.makeText(requireContext(), R.string.cloud_sync_restored_ok, Toast.LENGTH_SHORT).show()
                        }.onFailure { err ->
                            val msg = err.message ?: getString(R.string.cloud_sync_error_restore)
                            Toast.makeText(requireContext(), msg, Toast.LENGTH_LONG).show()
                        }
                    }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showConflictsDialog() {
        val files = manager.listConflictFiles()
        if (files.isEmpty()) {
            Toast.makeText(requireContext(), R.string.cloud_sync_no_conflicts, Toast.LENGTH_SHORT).show()
            return
        }
        val labels = files.map { "${it.name} (${it.length()} B)" }.toTypedArray()
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.cloud_sync_conflicts_title)
            .setItems(labels) { _, which ->
                val file = files[which]
                val intent = Intent(Intent.ACTION_VIEW, Uri.fromFile(file))
                    .setClass(requireContext(), MainCredentialActivity::class.java)
                startActivity(intent)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun stateLabel(state: SyncState): String = when (state) {
        SyncState.IDLE -> getString(R.string.cloud_sync_state_idle)
        SyncState.SYNCING -> getString(R.string.cloud_sync_state_syncing)
        SyncState.SYNCED -> getString(R.string.cloud_sync_state_synced)
        SyncState.MERGED -> getString(R.string.cloud_sync_state_merged)
        SyncState.CONFLICT_SAVED -> getString(R.string.cloud_sync_state_conflict)
        SyncState.REMOTE_MISSING -> getString(R.string.cloud_sync_state_missing)
        SyncState.ERROR -> getString(R.string.cloud_sync_state_error)
    }

    private fun formatOutcomeMessage(outcome: SyncOutcome): String = when (outcome) {
        SyncOutcome.UpToDate -> getString(R.string.cloud_sync_msg_uptodate)
        is SyncOutcome.Uploaded -> getString(R.string.cloud_sync_msg_uploaded)
        is SyncOutcome.Downloaded -> getString(R.string.cloud_sync_msg_downloaded)
        is SyncOutcome.MergedAndUploaded -> getString(R.string.cloud_sync_msg_merged, outcome.attempts)
        is SyncOutcome.ConflictSaved -> getString(R.string.cloud_sync_msg_conflict, outcome.conflictFile.name)
        is SyncOutcome.RemoteMissing -> getString(R.string.cloud_sync_msg_missing)
        is SyncOutcome.Error -> getString(R.string.cloud_sync_msg_error, outcome.message)
    }

    private fun <T : Preference> pref(key: String): T? = findPreference(key)

    companion object {
        private const val KEY_STATUS = "cloud_sync_status"
        private const val KEY_VAULT_INFO = "cloud_sync_vault_info"
        private const val KEY_SYNC_NOW = "cloud_sync_now"
        private const val KEY_IMPORT = "cloud_sync_import"
        private const val KEY_SNAPSHOTS = "cloud_sync_snapshots"
        private const val KEY_CONFLICTS = "cloud_sync_conflicts"
        private const val KEY_REUPLOAD = "cloud_sync_reupload"
        private const val KEY_PROVIDER = "cloud_sync_provider"
        private const val KEY_DISPLAY_NAME = "cloud_sync_display_name"
        private const val KEY_REMOTE_PATH = "cloud_sync_remote_path"
        private const val KEY_S3_PRESET = "cloud_sync_s3_preset"
        private const val KEY_S3_ENDPOINT = "cloud_sync_s3_endpoint"
        private const val KEY_S3_REGION = "cloud_sync_s3_region"
        private const val KEY_S3_BUCKET = "cloud_sync_s3_bucket"
        private const val KEY_S3_ACCESS_KEY = "cloud_sync_s3_access_key"
        private const val KEY_S3_SECRET_KEY = "cloud_sync_s3_secret_key"
        private const val KEY_S3_PATH_STYLE = "cloud_sync_s3_path_style"
        private const val KEY_CHECK_VERSIONING = "cloud_sync_check_versioning"
        private const val KEY_WEBDAV_URL = "cloud_sync_webdav_url"
        private const val KEY_WEBDAV_USER = "cloud_sync_webdav_user"
        private const val KEY_WEBDAV_PASSWORD = "cloud_sync_webdav_password"
        private const val KEY_DRIVE_CLIENT_ID = "cloud_sync_drive_client_id"
        private const val KEY_DRIVE_CONNECT = "cloud_sync_drive_connect"
        private const val KEY_DRIVE_FOLDER = "cloud_sync_drive_folder"
        private const val KEY_DRIVE_FILE_ID = "cloud_sync_drive_file_id"
        private const val KEY_AUTO_SYNC = "cloud_sync_auto_sync"
        private const val KEY_AUTO_PULL = "cloud_sync_auto_pull"
        private const val KEY_ALLOW_HTTP = "cloud_sync_allow_http"
    }
}
