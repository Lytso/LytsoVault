/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 */
package com.lytso.vault;

import com.lytso.vault.cloudsync.AtomicVaultStorage;
import com.lytso.vault.cloudsync.AwsSigV4;
import com.lytso.vault.cloudsync.CloudStorageProvider;
import com.lytso.vault.cloudsync.CloudSyncEngine;
import com.lytso.vault.cloudsync.SyncModels;
import com.lytso.vault.crypto.Bytes;
import com.lytso.vault.crypto.ChaCha20;
import com.lytso.vault.crypto.KeyfileParser;
import com.lytso.vault.crypto.NativeArgon2;
import com.lytso.vault.crypto.Salsa20;
import com.lytso.vault.crypto.Totp;
import com.lytso.vault.crypto.Twofish;
import com.lytso.vault.kdbx.KdbxCodec;
import com.lytso.vault.kdbx.KdbxConstants;
import com.lytso.vault.kdbx.KdbxDatabase;
import com.lytso.vault.kdbx.KdbxMerger;
import com.lytso.vault.kdbx.XmlNode;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

public class LytsoVaultCoreTest {
    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void rfc7539ChaCha20Vector() {
        byte[] key = new byte[32];
        for (int i = 0; i < 32; i++) key[i] = (byte) i;
        byte[] nonce = Bytes.fromHex("000000090000004a00000000");
        ChaCha20 ch = new ChaCha20(key, nonce, 1);
        byte[] out = ch.process(new byte[64]);
        String expectedPrefix = "10f1e7e4d13b5915500fdd1fa32071c4";
        assertEquals(expectedPrefix, Bytes.toHex(Arrays.copyOf(out, 16)));
    }

    @Test
    public void salsa20RoundTrip() {
        byte[] key = Bytes.sha256(Bytes.utf8("lytsovault"));
        byte[] nonce = KdbxConstants.SALSA20_NONCE;
        byte[] plain = Bytes.utf8("Secret payload 12345!@#$%");
        byte[] enc = new Salsa20(key, nonce).process(plain);
        assertFalse(Arrays.equals(plain, enc));
        byte[] dec = new Salsa20(key, nonce).process(enc);
        assertArrayEquals(plain, dec);
    }

    @Test
    public void twofish256OfficialZeroVector() {
        // Schneier Twofish-256 official vector (I=1): key=0^32, pt=0^16 -> ct=57ff739d4dc92c1bd7fc01700cc8216f
        Twofish tf = new Twofish(new byte[32]);
        byte[] ct = new byte[16];
        tf.encryptBlock(new byte[16], 0, ct, 0);
        assertEquals("57ff739d4dc92c1bd7fc01700cc8216f", Bytes.toHex(ct));
        byte[] pt = new byte[16];
        tf.decryptBlock(ct, 0, pt, 0);
        assertArrayEquals(new byte[16], pt);
    }

    @Test
    public void rfc6238TotpVector() {
        // RFC 6238 seed "12345678901234567890" -> Base32 GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ
        Totp totp = Totp.parse("otpauth://totp/Test?secret=GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ&digits=8&period=30");
        assertNotNull(totp);
        assertEquals("94287082", totp.generate(59L));
    }

    @Test
    public void awsSigV4OfficialVector() {
        Map<String, String> headers = new LinkedHashMap<String, String>();
        headers.put("Host", "examplebucket.s3.amazonaws.com");
        headers.put("Range", "bytes=0-9");
        headers.put("x-amz-content-sha256", "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855");
        headers.put("x-amz-date", "20130524T000000Z");
        String auth = AwsSigV4.authorizationHeader(
                "GET", "/test.txt", "", headers,
                "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
                "AKIAIOSFODNN7EXAMPLE", "wJalrXUtnFEMI/K7MDENG/bPxRfiCYEXAMPLEKEY",
                "us-east-1", "s3", "20130524T000000Z", "20130524"
        );
        assertTrue("Got: " + auth, auth.contains("Signature=f0e8bdb87c964420e857bd35b5d6ed310bd44f0170aba48dd91039c6036bdb41"));
    }

    @Test
    public void kdbx41LosslessRoundTripAllCiphers() throws Exception {
        byte[][] ciphers = {
            KdbxConstants.CIPHER_AES,
            KdbxConstants.CIPHER_CHACHA20,
            KdbxConstants.CIPHER_TWOFISH
        };
        // Use deterministic mock Argon2 for pure-JVM testing
        NativeArgon2.setTestProvider(new NativeArgon2.Provider() {
            @Override
            public byte[] transform(int type, byte[] pw, byte[] salt, int p, int m, int t, byte[] sk, byte[] ad, int ver) {
                return Bytes.sha256(pw, salt, Bytes.i32LE(type), Bytes.i32LE(m), Bytes.i32LE(t), Bytes.i32LE(ver));
            }
        });
        try {
            byte[] pw = Bytes.utf8("Lui&Lumi#2026!");
            for (byte[] cipher : ciphers) {
                KdbxDatabase db = KdbxDatabase.createNew("TestVault", true);
                db.cipherId = Arrays.copyOf(cipher, 16);
                db.innerBinaries.add(new KdbxDatabase.InnerBinary(1, Bytes.utf8("binary-attachment-data")));
                db.getMeta().getOrCreateChild("CustomIcons").setChildText("CustomIcon", "keep-me");
                XmlNode e = db.createEntry(db.getRootGroup(), "GitHub", "lytso", "s3cr3t&<>\"" , "https://github.com", "line1\nline2", "dev,code", "JBSWY3DPEHPK3PXP");
                KdbxDatabase.setEntryString(e, "Passkey_Extra", "untouched-custom-field", false);
                db.pushHistory(e);
                KdbxDatabase.setEntryString(e, "Password", "updated-pw-999", true);

                byte[] raw = KdbxCodec.write(db, pw, null);
                assertTrue(KdbxCodec.isLikelyKdbx(raw));

                KdbxDatabase reopened = KdbxCodec.read(raw, pw, null);
                assertEquals("4.1", reopened.versionLabel());
                assertEquals("Argon2id", reopened.kdfLabel());
                assertEquals(1, reopened.innerBinaries.size());
                assertEquals("binary-attachment-data", new String(reopened.innerBinaries.get(0).data, "UTF-8"));
                assertEquals("keep-me", reopened.getMeta().child("CustomIcons").childText("CustomIcon", ""));
                XmlNode re = reopened.findEntryByUuid(e.childText("UUID", ""));
                assertNotNull(re);
                assertEquals("updated-pw-999", KdbxDatabase.getEntryString(re, "Password"));
                assertEquals("untouched-custom-field", KdbxDatabase.getEntryString(re, "Passkey_Extra"));
                assertEquals("JBSWY3DPEHPK3PXP", KdbxDatabase.getEntryString(re, "otp"));
                assertEquals("s3cr3t&<>\"", KdbxDatabase.getEntryString(re.child("History").child("Entry"), "Password"));
            }
        } finally {
            NativeArgon2.setTestProvider(null);
        }
    }

    @Test
    public void kdbx31RoundTripWithKeyfileV2() throws Exception {
        byte[] key32 = Bytes.sha256(Bytes.utf8("my-keyfile"));
        String hash8 = Bytes.toHex(Bytes.sha256(key32)).substring(0, 8);
        String xmlKf = "<?xml version=\"1.0\"?><KeyFile><Meta><Version>2.0</Version></Meta><Key><Data Hash=\""
                + hash8 + "\">" + Bytes.toHex(key32) + "</Data></Key></KeyFile>";
        byte[] kfBytes = KeyfileParser.parse(Bytes.utf8(xmlKf));
        assertArrayEquals(key32, kfBytes);

        byte[] pw = Bytes.utf8("classic31");
        KdbxDatabase db = KdbxDatabase.createNewKdbx31("Legacy");
        db.transformRounds = 100L;
        XmlNode e = db.createEntry(db.getRootGroup(), "Bank", "lui", "pass31!", "https://bank.local", "note", "", "");
        byte[] raw = KdbxCodec.write(db, pw, kfBytes);
        KdbxDatabase out = KdbxCodec.read(raw, pw, kfBytes);
        assertEquals("3.1", out.versionLabel());
        assertEquals("pass31!", KdbxDatabase.getEntryString(out.findEntryByUuid(e.childText("UUID", "")), "Password"));
    }

    @Test
    public void kdbxMergeRespectsTimestampsAndDeletes() {
        KdbxDatabase local = KdbxDatabase.createNew("Vault", false);
        KdbxDatabase remote = KdbxDatabase.createNew("Vault", false);
        remote.getRootGroup().setChildText("UUID", local.getRootGroup().childText("UUID", ""));

        XmlNode e1 = local.createEntry(local.getRootGroup(), "Shared", "u", "old-pw", "", "", "", "");
        local.setTimeEpochMs(e1, "LastModificationTime", 1000_000L);
        String sharedUuid = e1.childText("UUID", "");

        XmlNode e1Remote = e1.deepCopy();
        KdbxDatabase.setEntryString(e1Remote, "Password", "new-remote-pw", true);
        remote.setTimeEpochMs(e1Remote, "LastModificationTime", 2000_000L);
        remote.getRootGroup().children.add(e1Remote);

        XmlNode deletedEntry = local.createEntry(local.getRootGroup(), "Gone", "u", "x", "", "", "", "");
        local.setTimeEpochMs(deletedEntry, "LastModificationTime", 1000_000L);
        XmlNode d = new XmlNode("DeletedObject");
        d.setChildText("UUID", deletedEntry.childText("UUID", ""));
        d.setChildText("DeletionTime", remote.formatTime(3000_000L));
        remote.getDeletedObjects().children.add(d);

        KdbxMerger.mergeInto(local, remote);
        assertEquals("new-remote-pw", KdbxDatabase.getEntryString(local.findEntryByUuid(sharedUuid), "Password"));
        assertNotNull(local.findEntryByUuid(sharedUuid).child("History"));
        assertNull(local.findEntryByUuid(deletedEntry.childText("UUID", "")));
    }

    @Test
    public void cloudSyncAllFiveSafetyLocks() throws Exception {
        File work = tmp.newFolder("cs");
        File active = new File(work, "vault.kdbx");
        File tmpDir = new File(work, "tmp");
        File conflictsDir = new File(work, "conflicts");
        AtomicVaultStorage.SnapshotRingBuffer ring = new AtomicVaultStorage.SnapshotRingBuffer(new File(work, "snaps"), 5);

        byte[] header = Bytes.fromHex("03d9a29a67fb4bb501000400");
        byte[] v1 = Bytes.concat(header, Bytes.utf8("version-1"));
        AtomicVaultStorage.writeBytesAtomically(active, v1, ring, "init", true);
        for (int i = 2; i <= 7; i++) {
            AtomicVaultStorage.writeBytesAtomically(active, Bytes.concat(header, Bytes.utf8("v" + i)), ring, "save-" + i, true);
        }
        List<SyncModels.SnapshotMeta> snaps = ring.listSnapshots();
        assertEquals(5, snaps.size());
        ring.restoreSnapshot(5, active);
        assertTrue(active.exists());

        // Lock #5: 404 ghost-deletion lock pauses auto-sync and keeps local intact
        final boolean[] sawIfMatch = {false};
        CloudStorageProvider missingProvider = new CloudStorageProvider() {
            @Override public SyncModels.CloudObjectMeta head() { return null; }
            @Override public SyncModels.DownloadResult downloadTo(File d) { return SyncModels.DownloadResult.notFound("404"); }
            @Override public SyncModels.UploadResult uploadAtomic(File s, String e, boolean init) {
                if (!init && e != null) sawIfMatch[0] = true;
                return SyncModels.UploadResult.notFound("404");
            }
            @Override public SyncModels.VersioningStatus checkVersioning() { return SyncModels.VersioningStatus.UNKNOWN; }
        };
        final SyncModels.VaultSyncConfig cfg = new SyncModels.VaultSyncConfig();
        cfg.vaultId = "v1";
        cfg.lastEtag = "etag-prev";
        cfg.autoSyncEnabled = true;
        final SyncModels.VaultSyncConfig[] saved = new SyncModels.VaultSyncConfig[1];
        CloudSyncEngine engine = new CloudSyncEngine(3);
        SyncModels.SyncOutcome out404 = engine.sync(cfg, active, missingProvider, ring, tmpDir, conflictsDir,
                new CloudSyncEngine.ConfigPersistence() {
                    @Override public void updateConfig(SyncModels.VaultSyncConfig c) { saved[0] = c; }
                }, null);
        assertEquals(SyncModels.SyncOutcome.Kind.REMOTE_MISSING, out404.kind);
        assertFalse(saved[0].autoSyncEnabled);
        assertTrue(active.exists());

        // Lock #2: persistent 412 conflict retries 3 times and saves conflict copy
        final int[] attempts = {0};
        CloudStorageProvider conflictProvider = new CloudStorageProvider() {
            @Override public SyncModels.CloudObjectMeta head() { return new SyncModels.CloudObjectMeta("etag-2", 10L, false); }
            @Override public SyncModels.DownloadResult downloadTo(File d) {
                try {
                    FileOutputStream fos = new FileOutputStream(d);
                    fos.write(v1);
                    fos.close();
                    return SyncModels.DownloadResult.success(d, "etag-2", SyncModels.sha256File(d));
                } catch (Exception e) {
                    return SyncModels.DownloadResult.error(e.getMessage());
                }
            }
            @Override public SyncModels.UploadResult uploadAtomic(File s, String e, boolean init) {
                attempts[0]++;
                return SyncModels.UploadResult.conflict("etag-3", "412");
            }
            @Override public SyncModels.VersioningStatus checkVersioning() { return SyncModels.VersioningStatus.ENABLED; }
        };
        cfg.autoSyncEnabled = true;
        SyncModels.SyncOutcome outConf = engine.sync(cfg, active, conflictProvider, ring, tmpDir, conflictsDir,
                new CloudSyncEngine.ConfigPersistence() {
                    @Override public void updateConfig(SyncModels.VaultSyncConfig c) { saved[0] = c; }
                },
                new CloudSyncEngine.DatabaseMerger() {
                    @Override public void merge(File l, File r, File m) throws Exception {
                        AtomicVaultStorage.copyFileAtomically(l, m, null, null, true);
                    }
                });
        assertEquals(SyncModels.SyncOutcome.Kind.CONFLICT_SAVED, outConf.kind);
        assertEquals(3, attempts[0]);
        assertTrue(outConf.conflictFile.exists());
    }
}
