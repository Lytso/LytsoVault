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

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Stores cloud provider secrets (S3 secret key, WebDAV password, Drive OAuth tokens)
 * encrypted with an AndroidKeyStore AES-256-GCM key inside dedicated SharedPreferences
 * excluded from Android Auto Backup.
 */
class VaultSecretStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
        if (existing != null) return existing.secretKey

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val packed = ByteArray(1 + iv.size + ciphertext.size)
        packed[0] = iv.size.toByte()
        System.arraycopy(iv, 0, packed, 1, iv.size)
        System.arraycopy(ciphertext, 0, packed, 1 + iv.size, ciphertext.size)
        return Base64.encodeToString(packed, Base64.NO_WRAP)
    }

    private fun decrypt(encoded: String): String? {
        return try {
            val packed = Base64.decode(encoded, Base64.NO_WRAP)
            if (packed.size < 2) return null
            val ivLen = packed[0].toInt() and 0xFF
            if (packed.size <= 1 + ivLen) return null
            val iv = packed.copyOfRange(1, 1 + ivLen)
            val ciphertext = packed.copyOfRange(1 + ivLen, packed.size)
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    fun putSecret(vaultId: String, key: String, value: String) {
        val prefKey = "${vaultId}__${key}"
        if (value.isEmpty()) {
            prefs.edit().remove(prefKey).apply()
        } else {
            prefs.edit().putString(prefKey, encrypt(value)).apply()
        }
    }

    fun getSecret(vaultId: String, key: String): String {
        val encoded = prefs.getString("${vaultId}__${key}", null) ?: return ""
        return decrypt(encoded).orEmpty()
    }

    fun clearVaultSecrets(vaultId: String) {
        val prefix = "${vaultId}__"
        val editor = prefs.edit()
        prefs.all.keys.filter { it.startsWith(prefix) }.forEach { editor.remove(it) }
        editor.apply()
    }

    companion object {
        const val PREFS_NAME = "cloudsync_secrets"
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "lytsovault_cloudsync_master_key"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"

        const val KEY_S3_ACCESS_KEY = "s3_access_key"
        const val KEY_S3_SECRET_KEY = "s3_secret_key"
        const val KEY_WEBDAV_USER = "webdav_user"
        const val KEY_WEBDAV_PASSWORD = "webdav_password"
        const val KEY_DRIVE_ACCESS_TOKEN = "drive_access_token"
        const val KEY_DRIVE_REFRESH_TOKEN = "drive_refresh_token"
        const val KEY_DRIVE_TOKEN_EXPIRES_AT = "drive_token_expires_at"
    }
}
