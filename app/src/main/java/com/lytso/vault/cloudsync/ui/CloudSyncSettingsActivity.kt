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

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.lifecycle.lifecycleScope
import com.kunzisoft.keepass.R
import com.kunzisoft.keepass.activities.MainCredentialActivity
import com.kunzisoft.keepass.database.ContextualDatabase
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class CloudSyncSettingsActivity : AppCompatActivity() {

    private lateinit var manager: CloudSyncManager
    private var currentConfig: VaultSyncConfig? = null

    private lateinit var tvStatusBadge: TextView
    private lateinit var tvStatusDetail: TextView
    private lateinit var tvVaultPath: TextView
    private lateinit var btnSyncNow: Button
    private lateinit var btnOpenVault: Button
    private lateinit var btnImportVault: Button
    private lateinit var btnSnapshots: Button
    private lateinit var btnConflicts: Button
    private lateinit var btnReuploadMissing: Button
    private lateinit var btnSaveConfig: Button

    private lateinit var etDisplayName: EditText
    private lateinit var etRemotePath: EditText
    private lateinit var spinnerProvider: Spinner
    private lateinit var cbAutoSync: CheckBox
    private lateinit var cbAutoPull: CheckBox
    private lateinit var cbAllowHttp: CheckBox

    // S3 / R2 / MinIO section
    private lateinit var layoutS3: LinearLayout
    private lateinit var spinnerS3Preset: Spinner
    private lateinit var etS3Endpoint: EditText
    private lateinit var etS3Region: EditText
    private lateinit var etS3Bucket: EditText
    private lateinit var etS3AccessKey: EditText
    private lateinit var etS3SecretKey: EditText
    private lateinit var cbS3PathStyle: CheckBox
    private lateinit var btnCheckVersioning: Button
    private lateinit var tvVersioningResult: TextView

    // WebDAV section
    private lateinit var layoutWebDav: LinearLayout
    private lateinit var etWebDavUrl: EditText
    private lateinit var etWebDavUser: EditText
    private lateinit var etWebDavPassword: EditText

    // Google Drive section
    private lateinit var layoutDrive: LinearLayout
    private lateinit var etDriveClientId: EditText
    private lateinit var etDriveFolderId: EditText
    private lateinit var etDriveFileId: EditText
    private lateinit var btnDriveConnect: Button
    private lateinit var btnDrivePickFolder: Button
    private lateinit var tvDriveStatus: TextView

    private val importVaultLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            importVaultUri(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_cloud_sync)
        manager = CloudSyncManager.getInstance(this)

        val toolbar = findViewById<Toolbar>(R.id.cloud_sync_toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        toolbar.setNavigationOnClickListener { finish() }

        bindViews()
        setupSpinners()
        loadOrCreateActiveConfig()
        setupListeners()
        handleOAuthRedirectIfPresent(intent)
        refreshUi()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleOAuthRedirectIfPresent(intent)
    }

    private fun bindViews() {
        tvStatusBadge = findViewById(R.id.tv_sync_status_badge)
        tvStatusDetail = findViewById(R.id.tv_sync_status_detail)
        tvVaultPath = findViewById(R.id.tv_vault_managed_path)
        btnSyncNow = findViewById(R.id.btn_sync_now)
        btnOpenVault = findViewById(R.id.btn_open_managed_vault)
        btnImportVault = findViewById(R.id.btn_import_vault)
        btnSnapshots = findViewById(R.id.btn_snapshots)
        btnConflicts = findViewById(R.id.btn_conflicts)
        btnReuploadMissing = findViewById(R.id.btn_reupload_missing)
        btnSaveConfig = findViewById(R.id.btn_save_sync_config)

        etDisplayName = findViewById(R.id.et_vault_display_name)
        etRemotePath = findViewById(R.id.et_remote_path)
        spinnerProvider = findViewById(R.id.spinner_provider)
        cbAutoSync = findViewById(R.id.cb_auto_sync)
        cbAutoPull = findViewById(R.id.cb_auto_pull)
        cbAllowHttp = findViewById(R.id.cb_allow_insecure_http)

        layoutS3 = findViewById(R.id.layout_provider_s3)
        spinnerS3Preset = findViewById(R.id.spinner_s3_preset)
        etS3Endpoint = findViewById(R.id.et_s3_endpoint)
        etS3Region = findViewById(R.id.et_s3_region)
        etS3Bucket = findViewById(R.id.et_s3_bucket)
        etS3AccessKey = findViewById(R.id.et_s3_access_key)
        etS3SecretKey = findViewById(R.id.et_s3_secret_key)
        cbS3PathStyle = findViewById(R.id.cb_s3_path_style)
        btnCheckVersioning = findViewById(R.id.btn_check_versioning)
        tvVersioningResult = findViewById(R.id.tv_versioning_result)

        layoutWebDav = findViewById(R.id.layout_provider_webdav)
        etWebDavUrl = findViewById(R.id.et_webdav_url)
        etWebDavUser = findViewById(R.id.et_webdav_user)
        etWebDavPassword = findViewById(R.id.et_webdav_password)

        layoutDrive = findViewById(R.id.layout_provider_drive)
        etDriveClientId = findViewById(R.id.et_drive_client_id)
        etDriveFolderId = findViewById(R.id.et_drive_folder_id)
        etDriveFileId = findViewById(R.id.et_drive_file_id)
        btnDriveConnect = findViewById(R.id.btn_drive_connect)
        btnDrivePickFolder = findViewById(R.id.btn_drive_pick_folder)
        tvDriveStatus = findViewById(R.id.tv_drive_status)
    }

    private fun setupSpinners() {
        val providerLabels = listOf(
            "S3 / Cloudflare R2 / MinIO",
            "WebDAV (Nextcloud / NAS)",
            "Google Drive (drive.file)"
        )
        spinnerProvider.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            providerLabels
        )
        spinnerProvider.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                updateProviderSectionVisibility(position)
            }
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }

        val presetLabels = S3Preset.entries.map { it.displayName }
        spinnerS3Preset.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            presetLabels
        )
        spinnerS3Preset.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val preset = S3Preset.entries[position]
                if (etS3Region.text.isNullOrBlank() || preset == S3Preset.CLOUDFLARE_R2) {
                    etS3Region.setText(preset.defaultRegion)
                }
                cbS3PathStyle.isChecked = preset.defaultForcePathStyle
                etS3Endpoint.hint = when (preset) {
                    S3Preset.CLOUDFLARE_R2 -> "https://<account_id>.r2.cloudflarestorage.com"
                    S3Preset.AWS_S3 -> "https://s3.us-east-1.amazonaws.com"
                    S3Preset.MINIO -> "https://minio.yourdomain.com"
                    S3Preset.CUSTOM -> "https://s3.example.com"
                }
            }
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
    }

    private fun updateProviderSectionVisibility(position: Int) {
        layoutS3.visibility = if (position == 0) View.VISIBLE else View.GONE
        layoutWebDav.visibility = if (position == 1) View.VISIBLE else View.GONE
        layoutDrive.visibility = if (position == 2) View.VISIBLE else View.GONE
        cbAllowHttp.visibility = if (position == 2) View.GONE else View.VISIBLE
    }

    private fun loadOrCreateActiveConfig() {
        val existing = manager.configStore.loadAll().firstOrNull()
        val cfg = existing ?: manager.createOrUpdateVaultConfig(
            displayName = "LytsoVault Primary",
            localFileName = "vault.kdbx"
        ) { it }
        currentConfig = cfg

        etDisplayName.setText(cfg.displayName)
        etRemotePath.setText(cfg.remotePath)
        spinnerProvider.setSelection(cfg.provider.ordinal)
        cbAutoSync.isChecked = cfg.autoSyncEnabled
        cbAutoPull.isChecked = cfg.autoPullOnOpen
        cbAllowHttp.isChecked = cfg.allowInsecureHttp

        spinnerS3Preset.setSelection(cfg.s3Preset.ordinal)
        etS3Endpoint.setText(cfg.s3Endpoint)
        etS3Region.setText(cfg.s3Region)
        etS3Bucket.setText(cfg.s3Bucket)
        cbS3PathStyle.isChecked = cfg.s3ForcePathStyle
        etS3AccessKey.setText(manager.secretStore.getSecret(cfg.vaultId, VaultSecretStore.KEY_S3_ACCESS_KEY))
        etS3SecretKey.setText(manager.secretStore.getSecret(cfg.vaultId, VaultSecretStore.KEY_S3_SECRET_KEY))

        etWebDavUrl.setText(cfg.webdavBaseUrl)
        etWebDavUser.setText(manager.secretStore.getSecret(cfg.vaultId, VaultSecretStore.KEY_WEBDAV_USER))
        etWebDavPassword.setText(manager.secretStore.getSecret(cfg.vaultId, VaultSecretStore.KEY_WEBDAV_PASSWORD))

        etDriveClientId.setText(cfg.driveClientId)
        etDriveFolderId.setText(cfg.driveFolderId)
        etDriveFileId.setText(cfg.driveFileId)
    }

    private fun persistForm(): VaultSyncConfig {
        val existing = currentConfig ?: manager.createOrUpdateVaultConfig(
            displayName = "LytsoVault Primary"
        ) { it }
        val provider = ProviderType.entries[spinnerProvider.selectedItemPosition]
        val preset = S3Preset.entries[spinnerS3Preset.selectedItemPosition]
        val updated = manager.createOrUpdateVaultConfig(
            existingId = existing.vaultId,
            displayName = etDisplayName.text.toString().trim().ifEmpty { "LytsoVault Primary" },
            localFileName = existing.localFileName
        ) {
            it.copy(
                displayName = etDisplayName.text.toString().trim().ifEmpty { "LytsoVault Primary" },
                provider = provider,
                remotePath = etRemotePath.text.toString().trim().ifEmpty { "vault.kdbx" },
                s3Preset = preset,
                s3Endpoint = etS3Endpoint.text.toString().trim(),
                s3Region = etS3Region.text.toString().trim().ifEmpty { preset.defaultRegion },
                s3Bucket = etS3Bucket.text.toString().trim(),
                s3ForcePathStyle = cbS3PathStyle.isChecked,
                webdavBaseUrl = etWebDavUrl.text.toString().trim(),
                allowInsecureHttp = cbAllowHttp.isChecked,
                driveClientId = etDriveClientId.text.toString().trim(),
                driveFolderId = etDriveFolderId.text.toString().trim().ifEmpty { "root" },
                driveFileId = etDriveFileId.text.toString().trim(),
                autoSyncEnabled = cbAutoSync.isChecked,
                autoPullOnOpen = cbAutoPull.isChecked
            )
        }
        manager.secretStore.putSecret(
            updated.vaultId,
            VaultSecretStore.KEY_S3_ACCESS_KEY,
            etS3AccessKey.text.toString().trim()
        )
        manager.secretStore.putSecret(
            updated.vaultId,
            VaultSecretStore.KEY_S3_SECRET_KEY,
            etS3SecretKey.text.toString().trim()
        )
        manager.secretStore.putSecret(
            updated.vaultId,
            VaultSecretStore.KEY_WEBDAV_USER,
            etWebDavUser.text.toString().trim()
        )
        manager.secretStore.putSecret(
            updated.vaultId,
            VaultSecretStore.KEY_WEBDAV_PASSWORD,
            etWebDavPassword.text.toString()
        )
        currentConfig = updated
        return updated
    }

    private fun setupListeners() {
        btnSaveConfig.setOnClickListener {
            persistForm()
            Toast.makeText(this, R.string.cloud_sync_saved, Toast.LENGTH_SHORT).show()
            refreshUi()
        }

        btnImportVault.setOnClickListener {
            importVaultLauncher.launch(arrayOf("*/*"))
        }

        btnOpenVault.setOnClickListener {
            val cfg = currentConfig ?: return@setOnClickListener
            val file = manager.managedVaultFile(cfg.vaultId, cfg.localFileName)
            if (!file.exists()) {
                Toast.makeText(this, R.string.cloud_sync_no_local_vault, Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            val intent = Intent(Intent.ACTION_VIEW, manager.managedVaultUri(cfg))
                .setClass(this, MainCredentialActivity::class.java)
            startActivity(intent)
        }

        btnSyncNow.setOnClickListener {
            val cfg = persistForm()
            btnSyncNow.isEnabled = false
            tvStatusBadge.text = getString(R.string.cloud_sync_state_syncing)
            lifecycleScope.launch {
                val activeDb = runCatching { ContextualDatabase.getInstance() }.getOrNull()
                val outcome = manager.syncVault(cfg.vaultId, activeDb)
                btnSyncNow.isEnabled = true
                currentConfig = manager.configStore.getById(cfg.vaultId)
                refreshUi()
                val message = when (outcome) {
                    SyncOutcome.UpToDate -> getString(R.string.cloud_sync_msg_uptodate)
                    is SyncOutcome.Uploaded -> getString(R.string.cloud_sync_msg_uploaded)
                    is SyncOutcome.Downloaded -> getString(R.string.cloud_sync_msg_downloaded)
                    is SyncOutcome.MergedAndUploaded -> getString(R.string.cloud_sync_msg_merged, outcome.attempts)
                    is SyncOutcome.ConflictSaved -> outcome.message
                    is SyncOutcome.RemoteMissing -> outcome.message
                    is SyncOutcome.Error -> outcome.message
                }
                Toast.makeText(this@CloudSyncSettingsActivity, message, Toast.LENGTH_LONG).show()
            }
        }

        btnCheckVersioning.setOnClickListener {
            val cfg = persistForm()
            tvVersioningResult.text = getString(R.string.cloud_sync_checking_versioning)
            lifecycleScope.launch {
                val status = runCatching {
                    manager.buildProvider(cfg).checkVersioning()
                }.getOrDefault(VersioningStatus.UNKNOWN)
                tvVersioningResult.text = when (status) {
                    VersioningStatus.ENABLED -> getString(R.string.cloud_sync_versioning_enabled)
                    VersioningStatus.DISABLED_OR_SUSPENDED -> getString(R.string.cloud_sync_versioning_disabled)
                    VersioningStatus.UNKNOWN -> getString(R.string.cloud_sync_versioning_unknown)
                }
            }
        }

        btnSnapshots.setOnClickListener {
            showSnapshotsDialog()
        }

        btnConflicts.setOnClickListener {
            showConflictsDialog()
        }

        btnReuploadMissing.setOnClickListener {
            val cfg = currentConfig ?: return@setOnClickListener
            AlertDialog.Builder(this)
                .setTitle(R.string.cloud_sync_reupload_title)
                .setMessage(R.string.cloud_sync_reupload_confirm)
                .setPositiveButton(R.string.cloud_sync_reupload_action) { _, _ ->
                    lifecycleScope.launch {
                        val outcome = manager.reuploadAfterRemoteMissing(cfg.vaultId)
                        currentConfig = manager.configStore.getById(cfg.vaultId)
                        refreshUi()
                        Toast.makeText(
                            this@CloudSyncSettingsActivity,
                            outcome.toString(),
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }

        btnDriveConnect.setOnClickListener {
            val cfg = persistForm()
            if (cfg.driveClientId.isBlank()) {
                Toast.makeText(this, R.string.cloud_sync_drive_client_id_missing, Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            runCatching {
                manager.driveOAuthHelper.launchAuthorization(this, cfg.vaultId, cfg.driveClientId)
            }.onFailure { err ->
                Toast.makeText(this, err.message ?: "OAuth launch failed", Toast.LENGTH_LONG).show()
            }
        }

        btnDrivePickFolder.setOnClickListener {
            val cfg = persistForm()
            lifecycleScope.launch {
                val provider = manager.buildProvider(cfg) as? GoogleDriveProvider ?: return@launch
                provider.listVisibleFolders()
                    .onSuccess { folders ->
                        val names = folders.map { it.second }.toTypedArray()
                        AlertDialog.Builder(this@CloudSyncSettingsActivity)
                            .setTitle(R.string.cloud_sync_drive_pick_folder)
                            .setItems(names) { _, which ->
                                etDriveFolderId.setText(folders[which].first)
                                persistForm()
                            }
                            .show()
                    }
                    .onFailure { err ->
                        Toast.makeText(
                            this@CloudSyncSettingsActivity,
                            err.message ?: "Unable to list folders",
                            Toast.LENGTH_LONG
                        ).show()
                    }
            }
        }
    }

    private fun handleOAuthRedirectIfPresent(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme != "com.lytso.vault" || data.host != "oauth2redirect") return
        val cfg = currentConfig ?: return
        if (cfg.driveClientId.isBlank()) return
        lifecycleScope.launch {
            manager.driveOAuthHelper.handleRedirect(cfg.vaultId, cfg.driveClientId, data)
                .onSuccess {
                    Toast.makeText(
                        this@CloudSyncSettingsActivity,
                        R.string.cloud_sync_drive_connected,
                        Toast.LENGTH_SHORT
                    ).show()
                    refreshUi()
                }
                .onFailure { err ->
                    Toast.makeText(
                        this@CloudSyncSettingsActivity,
                        err.message ?: "Google Drive auth failed",
                        Toast.LENGTH_LONG
                    ).show()
                }
        }
    }

    private fun importVaultUri(uri: Uri) {
        val cfg = persistForm()
        lifecycleScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching { manager.importVaultIntoManagedStorage(uri, cfg) }
            }
            res.onSuccess { file ->
                currentConfig = manager.configStore.getById(cfg.vaultId)
                refreshUi()
                Toast.makeText(
                    this@CloudSyncSettingsActivity,
                    getString(R.string.cloud_sync_imported_ok, file.name),
                    Toast.LENGTH_LONG
                ).show()
            }.onFailure { err ->
                Toast.makeText(
                    this@CloudSyncSettingsActivity,
                    err.message ?: "Import failed",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun showSnapshotsDialog() {
        val cfg = currentConfig ?: return
        val snaps = manager.snapshotsFor(cfg.vaultId).listSnapshots()
        if (snaps.isEmpty()) {
            Toast.makeText(this, R.string.cloud_sync_no_snapshots, Toast.LENGTH_SHORT).show()
            return
        }
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        val labels = snaps.map {
            "#${it.index} • ${fmt.format(Date(it.timestampMs))} • ${it.sizeBytes} B (${it.reason})"
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle(R.string.cloud_sync_snapshots_title)
            .setItems(labels) { _, which ->
                val selected = snaps[which]
                AlertDialog.Builder(this)
                    .setTitle(R.string.cloud_sync_restore_title)
                    .setMessage(getString(R.string.cloud_sync_restore_confirm, selected.index))
                    .setPositiveButton(R.string.cloud_sync_restore_action) { _, _ ->
                        runCatching {
                            val active = manager.managedVaultFile(cfg.vaultId, cfg.localFileName)
                            manager.snapshotsFor(cfg.vaultId).restoreSnapshot(selected.index, active)
                        }.onSuccess {
                            refreshUi()
                            Toast.makeText(this, R.string.cloud_sync_restored_ok, Toast.LENGTH_SHORT).show()
                        }.onFailure { err ->
                            Toast.makeText(this, err.message ?: "Restore failed", Toast.LENGTH_LONG).show()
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
            Toast.makeText(this, R.string.cloud_sync_no_conflicts, Toast.LENGTH_SHORT).show()
            return
        }
        val labels = files.map { "${it.name} (${it.length()} B)" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(R.string.cloud_sync_conflicts_title)
            .setItems(labels) { _, which ->
                val file = files[which]
                val intent = Intent(Intent.ACTION_VIEW, Uri.fromFile(file))
                    .setClass(this, MainCredentialActivity::class.java)
                startActivity(intent)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun refreshUi() {
        val cfg = currentConfig ?: return
        val localFile = manager.managedVaultFile(cfg.vaultId, cfg.localFileName)
        val snapCount = manager.snapshotsFor(cfg.vaultId).listSnapshots().size
        val conflictCount = manager.listConflictFiles().size

        tvVaultPath.text = if (localFile.exists()) {
            "${localFile.name} (${localFile.length()} B) • Protected internal storage"
        } else {
            getString(R.string.cloud_sync_no_local_vault)
        }

        tvStatusBadge.text = when (cfg.syncState) {
            SyncState.IDLE -> getString(R.string.cloud_sync_state_idle)
            SyncState.SYNCING -> getString(R.string.cloud_sync_state_syncing)
            SyncState.SYNCED -> getString(R.string.cloud_sync_state_synced)
            SyncState.MERGED -> getString(R.string.cloud_sync_state_merged)
            SyncState.CONFLICT_SAVED -> getString(R.string.cloud_sync_state_conflict)
            SyncState.REMOTE_MISSING -> getString(R.string.cloud_sync_state_missing)
            SyncState.ERROR -> getString(R.string.cloud_sync_state_error)
        }

        val lastSyncText = if (cfg.lastSyncedAt > 0L) {
            SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(cfg.lastSyncedAt))
        } else {
            "never"
        }
        val etagShort = cfg.lastEtag?.take(12) ?: "none"
        val shaShort = cfg.lastSha256?.take(12) ?: "none"
        tvStatusDetail.text = buildString {
            append("Last sync: ").append(lastSyncText)
            append("\nETag/Rev: ").append(etagShort).append("  •  SHA-256: ").append(shaShort)
            if (!cfg.lastError.isNullOrBlank()) {
                append("\nNote: ").append(cfg.lastError)
            }
        }

        btnSnapshots.text = getString(R.string.cloud_sync_snapshots_btn, snapCount)
        btnConflicts.visibility = if (conflictCount > 0) View.VISIBLE else View.GONE
        btnConflicts.text = getString(R.string.cloud_sync_conflicts_btn, conflictCount)
        btnReuploadMissing.visibility =
            if (cfg.syncState == SyncState.REMOTE_MISSING) View.VISIBLE else View.GONE
        cbAutoSync.isChecked = cfg.autoSyncEnabled

        tvDriveStatus.text = if (manager.driveOAuthHelper.isConnected(cfg.vaultId)) {
            getString(R.string.cloud_sync_drive_connected)
        } else {
            getString(R.string.cloud_sync_drive_disconnected)
        }
    }
}
