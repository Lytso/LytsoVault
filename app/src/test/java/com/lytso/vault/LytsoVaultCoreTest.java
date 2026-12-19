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
import com.lytso.vault.crypto.PasswordGenerator;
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
    public void customDataFieldOrderAndGroupInherit() throws Exception {
        KdbxDatabase db = KdbxDatabase.createNew("OrderTest", false);
        XmlNode parent = db.createGroup(db.getRootGroup(), "Parent");
        parent.setChildText("EnableSearching", "False");
        XmlNode child = db.createGroup(parent, "Child");
        child.setChildText("EnableSearching", "null");
        assertFalse(db.resolveEffectiveGroupBool(child, "EnableSearching", true));
        child.setChildText("EnableSearching", "True");
        assertTrue(db.resolveEffectiveGroupBool(child, "EnableSearching", false));
        assertEquals(1, KdbxDatabase.countSubgroupsRec(parent));

        XmlNode e = db.createEntry(child, "Ordered", "u1", "pw1", "https://a.test", "n1\nn2", "t1", "");
        KdbxDatabase.setEntryString(e, "RecoveryCode", "AAA\nBBB", true);
        KdbxDatabase.setEntryFieldOrder(e, Arrays.asList("RecoveryCode", "UserName", "Password", "URL", "Notes"));
        assertEquals(Arrays.asList("RecoveryCode", "UserName", "Password", "URL", "Notes"),
                KdbxDatabase.getEntryFieldOrder(e));

        byte[] pw = Bytes.utf8("order-pw");
        KdbxDatabase back = KdbxCodec.read(KdbxCodec.write(db, pw, null), pw, null);
        XmlNode be = back.findEntryByUuid(e.childText("UUID", ""));
        assertNotNull(be);
        assertEquals(Arrays.asList("RecoveryCode", "UserName", "Password", "URL", "Notes"),
                KdbxDatabase.getEntryFieldOrder(be));
        assertEquals("AAA\nBBB", KdbxDatabase.getEntryString(be, "RecoveryCode"));

        // Clearing removes CustomData cleanly
        KdbxDatabase.setEntryFieldOrder(be, null);
        assertNull(be.child("CustomData"));
        assertTrue(KdbxDatabase.getEntryFieldOrder(be).isEmpty());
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

    @Test
    public void otpUrlEncodedSteamHotpAndKeePass2Fields() {
        // Regression test for real-device crash: IllegalArgumentException: Invalid Base32 char: %
        Totp enc = Totp.parse("otpauth://totp/GitHub:lui%40mail.com?secret=JBSWY3DPEHPK3PXP%3D%3D&issuer=GitHub");
        assertNotNull(enc);
        assertEquals(6, enc.safeGenerate(1700000000L).length());

        Totp dblEnc = Totp.parse("otpauth://totp/Test?secret=GEZDGNBVGY3TQOJQ%253D%253D");
        assertNotNull(dblEnc);
        assertFalse(dblEnc.safeGenerate(59L).isEmpty());

        // HOTP RFC 4226 official vectors for "12345678901234567890"
        Totp hotp = Totp.parse("otpauth://hotp/Test?secret=GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ&counter=0&digits=6");
        assertNotNull(hotp);
        assertEquals(Totp.Type.HOTP, hotp.type);
        assertEquals("755224", hotp.generate(0));

        // Steam Guard 5-char token
        Totp steam = Totp.parse("otpauth://totp/Steam:user?secret=JBSWY3DPEHPK3PXP&encoder=steam&digits=5");
        assertNotNull(steam);
        assertEquals(Totp.TokenType.STEAM, steam.tokenType);
        String sc = steam.safeGenerate(1700000000L);
        assertEquals(5, sc.length());

        // KeePass2 TimeOtp-* fields
        KdbxDatabase db = KdbxDatabase.createNew("OtpDb", false);
        XmlNode e = db.createEntry(db.getRootGroup(), "KP2", "u", "p", "", "", "", "");
        KdbxDatabase.setEntryString(e, "TimeOtp-Secret-Base32", "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ", true);
        KdbxDatabase.setEntryString(e, "TimeOtp-Length", "8", false);
        KdbxDatabase.setEntryString(e, "TimeOtp-Period", "30", false);
        KdbxDatabase.setEntryString(e, "TimeOtp-Algorithm", "HMAC-SHA-1", false);
        Totp kp2 = Totp.parseFromEntry(e);
        assertNotNull(kp2);
        assertEquals("94287082", kp2.generate(59L));

        // HOTP counter increment helper
        XmlNode he = db.createEntry(db.getRootGroup(), "HOTP", "u", "p", "", "", "", "");
        hotp.applyToEntry(he, "HOTP", "u", true);
        Totp next = Totp.incrementHotpCounter(he);
        assertEquals(1L, next.counter);
        assertEquals("287082", next.generate(0));

        // TOTP Seed + TOTP Settings (Steam)
        XmlNode te = db.createEntry(db.getRootGroup(), "Tray", "u", "p", "", "", "", "");
        KdbxDatabase.setEntryString(te, "TOTP Seed", "JBSWY3DPEHPK3PXP", true);
        KdbxDatabase.setEntryString(te, "TOTP Settings", "30;S", false);
        Totp tray = Totp.parseFromEntry(te);
        assertNotNull(tray);
        assertEquals(Totp.TokenType.STEAM, tray.tokenType);
        assertEquals(5, tray.safeGenerate(1700000000L).length());

        // Never crashes even on garbage
        assertNull(Totp.parse("%%%not-base32%%%"));
    }

    @Test
    public void fullKeePassDxDatabaseParityOperations() throws Exception {
        // Password & passphrase generators
        PasswordGenerator.Options o = new PasswordGenerator.Options();
        o.length = 24;
        o.minus = true;
        o.underline = true;
        o.brackets = true;
        o.excludeAmbiguous = true;
        o.atLeastOneFromEach = true;
        String pw = PasswordGenerator.generate(o);
        assertEquals(24, pw.length());
        assertFalse(pw.contains("0") || pw.contains("O") || pw.contains("l") || pw.contains("I"));
        String phrase = PasswordGenerator.generatePassphrase(
                new String[]{"alpha", "bravo", "delta", "echo"}, 4, ".", PasswordGenerator.CASE_TITLE);
        assertEquals(4, phrase.split("\\.").length);

        // KDBX 4.1 advanced creation, attachments, unlinked cleanup, icons, move/copy/dup, recycle bin, search, sort
        KdbxDatabase db = KdbxDatabase.createNewAdvanced("Parity", true,
                KdbxConstants.CIPHER_CHACHA20, KdbxDatabase.KdfType.AES_KDF, 100L, 0L, 1);
        assertEquals("ChaCha20", db.cipherLabel());
        assertEquals("AES-KDF", db.kdfLabel());
        db.setDatabaseName("RenamedVault");
        db.setDatabaseDescription("Full parity");
        db.setDefaultUsername("default_lui");
        db.setColorHex("#22D3EE");

        String iconUuid = db.addCustomIcon(Bytes.utf8("fake-png"), "ico.png");
        assertEquals(1, db.getCustomIcons().size());
        assertNotNull(db.getCustomIconBytes(iconUuid));

        XmlNode g1 = db.createGroup(db.getRootGroup(), "Work");
        XmlNode e1 = db.createEntry(g1, "Alpha", "alice", "pw1", "https://alpha.test", "secret note", "work,vip", "");
        db.addAttachment(e1, "keep.txt", Bytes.utf8("keep-data"), true);
        db.innerBinaries.add(new KdbxDatabase.InnerBinary(0, Bytes.utf8("orphan-data")));
        assertEquals(1, db.removeUnlinkedBinaries());
        assertEquals("keep-data", new String(db.getAttachmentBytes(e1, "keep.txt"), "UTF-8"));

        XmlNode dup = db.duplicateEntry(e1);
        assertNotEquals(e1.childText("UUID", ""), dup.childText("UUID", ""));
        db.deleteEntry(dup, false);
        assertTrue(db.isInRecycleBin(dup));
        db.emptyRecycleBin();
        assertNull(db.findEntryByUuid(dup.childText("UUID", "")));

        KdbxDatabase.SearchParameters sp = new KdbxDatabase.SearchParameters();
        sp.query = "^Alp.*";
        sp.isRegex = true;
        assertEquals(1, db.searchEntries(sp, db.getRootGroup()).size());

        // Round-trip unknown outer/inner header field preservation
        db.unknownOuterHeaders.add(new KdbxDatabase.RawHeaderField(99, Bytes.utf8("ext")));
        db.unknownInnerHeaders.add(new KdbxDatabase.RawHeaderField(98, Bytes.utf8("iext")));
        byte[] raw = KdbxCodec.write(db, Bytes.utf8("pass"), null);
        KdbxDatabase back = KdbxCodec.read(raw, Bytes.utf8("pass"), null);
        assertEquals("RenamedVault", back.getDatabaseName());
        assertEquals("default_lui", back.getDefaultUsername());
        assertEquals("#22D3EE", back.getColorHex());
        assertEquals(1, back.unknownOuterHeaders.size());
        assertEquals(1, back.unknownInnerHeaders.size());

        // Upgrade KDBX 3.1 -> 4.1 migrates Meta/Binaries
        KdbxDatabase old31 = KdbxDatabase.createNewKdbx31("Old");
        XmlNode oe = old31.createEntry(old31.getRootGroup(), "OldEntry", "u", "p", "", "", "", "");
        old31.addAttachment(oe, "doc.txt", Bytes.utf8("old-att"), false);
        old31.upgradeToKdbx41();
        assertTrue(old31.isKdbx4());
        assertEquals("old-att", new String(old31.getAttachmentBytes(oe, "doc.txt"), "UTF-8"));
    }

    @Test
    public void kdbxHeaderHashOrderCommentAndIconDedup() throws Exception {
        NativeArgon2.setTestProvider(new NativeArgon2.Provider() {
            @Override
            public byte[] transform(int type, byte[] pw, byte[] salt, int p, int m, int t, byte[] sk, byte[] ad, int ver) {
                return Bytes.sha256(pw, salt, Bytes.i32LE(type), Bytes.i32LE(m), Bytes.i32LE(t), Bytes.i32LE(ver));
            }
        });
        try {
            byte[] pw = Bytes.utf8("Compat#2026!");

            // Simulate a KeePassDX-saved KDBX 4.1 database containing a stale <Meta><HeaderHash> + HDR_COMMENT
            KdbxDatabase db4 = KdbxDatabase.createNew("Compat41", true);
            db4.comment = Bytes.utf8("legacy-comment");
            db4.getMeta().setChildText("HeaderHash", Bytes.toBase64(new byte[32]));
            byte[] fakePng = Bytes.fromHex("89504e470d0a1a0a0000000d49484452");
            String u1 = db4.addCustomIcon(fakePng, "Games");
            String u2 = db4.addCustomIcon(fakePng, "GamesCopy");
            assertEquals("Identical PNGs must deduplicate to one CustomIcon UUID", u1, u2);
            assertEquals(1, db4.getCustomIcons().size());

            byte[] raw4 = KdbxCodec.write(db4, pw, null);
            // Walk outer header: must omit HDR_COMMENT (1) and emit KDF (11) BEFORE IV (7)
            int pos = 12;
            int idxKdf = -1, idxIv = -1, ord = 0;
            while (pos < raw4.length) {
                int id = raw4[pos++] & 0xFF;
                int len = Bytes.readI32LE(raw4, pos); pos += 4;
                assertNotEquals("HDR_COMMENT must be omitted on KDBX 4.x", KdbxConstants.HDR_COMMENT, id);
                if (id == KdbxConstants.HDR_KDF_PARAMETERS) idxKdf = ord;
                if (id == KdbxConstants.HDR_ENCRYPTION_IV) idxIv = ord;
                pos += len;
                ord++;
                if (id == KdbxConstants.HDR_END) break;
            }
            assertTrue("KDF (11) must precede EncryptionIV (7)", idxKdf >= 0 && idxIv >= 0 && idxKdf < idxIv);
            KdbxDatabase re4 = KdbxCodec.read(raw4, pw, null);
            assertNull("KDBX 4.x must omit stale Meta/HeaderHash", re4.getMeta().child("HeaderHash"));

            // KDBX 3.1 MUST refresh Meta/HeaderHash to exact SHA-256 of the newly written header
            KdbxDatabase db3 = KdbxDatabase.createNewKdbx31("Compat31");
            db3.transformRounds = 50L;
            db3.getMeta().setChildText("HeaderHash", Bytes.toBase64(new byte[32]));
            byte[] raw3 = KdbxCodec.write(db3, pw, null);
            int p3 = 12;
            while (p3 < raw3.length) {
                int id = raw3[p3++] & 0xFF;
                int len = Bytes.readU16LE(raw3, p3); p3 += 2;
                p3 += len;
                if (id == KdbxConstants.HDR_END) break;
            }
            String expectedSha = Bytes.toBase64(Bytes.sha256(Arrays.copyOfRange(raw3, 0, p3)));
            KdbxDatabase re3 = KdbxCodec.read(raw3, pw, null);
            assertEquals("KDBX 3.1 Meta/HeaderHash must match SHA-256(header)",
                    expectedSha, re3.getMeta().childText("HeaderHash", ""));

            // Partial master password verification (first N / last N / min 4 / UTF-8)
            byte[] secret = Bytes.utf8("Água#Forte2026!");
            assertTrue(com.lytso.vault.core.VaultSession.matchesPartialUtf8(secret, "Água".toCharArray(), false, 4));
            assertFalse(com.lytso.vault.core.VaultSession.matchesPartialUtf8(secret, "agua".toCharArray(), false, 4));
            assertTrue(com.lytso.vault.core.VaultSession.matchesPartialUtf8(secret, "026!".toCharArray(), true, 4));
            assertTrue(com.lytso.vault.core.VaultSession.matchesPartialUtf8(secret, "Água#".toCharArray(), false, 5));
            assertTrue(com.lytso.vault.core.VaultSession.matchesPartialUtf8(secret, "2026!".toCharArray(), true, 5));
            assertFalse(com.lytso.vault.core.VaultSession.matchesPartialUtf8(secret, "Águ".toCharArray(), false, 4));
            // Short password (<= 4 chars) checks entire password
            assertTrue(com.lytso.vault.core.VaultSession.matchesPartialUtf8(Bytes.utf8("abc"), "abc".toCharArray(), false, 4));
            assertFalse(com.lytso.vault.core.VaultSession.matchesPartialUtf8(Bytes.utf8("abc"), "ab".toCharArray(), false, 4));
        } finally {
            NativeArgon2.setTestProvider(null);
        }
    }
}
