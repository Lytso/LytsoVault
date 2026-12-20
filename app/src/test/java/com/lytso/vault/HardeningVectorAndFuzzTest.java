/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 * Rigid official KAT vectors, deterministic serialization/truncation/tamper fuzzing,
 * and real loopback HTTP multi-threaded S3/WebDAV concurrency & ETag race tests.
 */
package com.lytso.vault;

import com.lytso.vault.cloudsync.AtomicVaultStorage;
import com.lytso.vault.cloudsync.CloudSyncEngine;
import com.lytso.vault.cloudsync.S3CompatibleProvider;
import com.lytso.vault.cloudsync.SyncModels;
import com.lytso.vault.cloudsync.WebDavProvider;
import com.lytso.vault.core.RecentVaultsStore;
import com.lytso.vault.crypto.Bytes;
import com.lytso.vault.crypto.NativeArgon2;
import com.lytso.vault.crypto.PasswordGenerator;
import com.lytso.vault.crypto.Twofish;
import com.lytso.vault.kdbx.KdbxCodec;
import com.lytso.vault.kdbx.KdbxConstants;
import com.lytso.vault.kdbx.KdbxDatabase;
import com.lytso.vault.kdbx.XmlNode;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

public class HardeningVectorAndFuzzTest {
    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static NativeArgon2.Provider deterministicArgon2() {
        return new NativeArgon2.Provider() {
            @Override
            public byte[] transform(int type, byte[] pw, byte[] salt, int p, int m, int t, byte[] sk, byte[] ad, int ver) {
                return Bytes.sha256(pw, salt, Bytes.i32LE(type), Bytes.i32LE(m), Bytes.i32LE(t), Bytes.i32LE(ver));
            }
        };
    }

    @Test
    public void twofish256OfficialVectorsAndCbcFuzz() {
        // Official Schneier / NIST AES submission Twofish-256 ecb_tbl.txt chain (I=1..5)
        String[][] tblVectors = {
            {"0000000000000000000000000000000000000000000000000000000000000000",
             "00000000000000000000000000000000", "57ff739d4dc92c1bd7fc01700cc8216f"},
            {"0000000000000000000000000000000000000000000000000000000000000000",
             "57ff739d4dc92c1bd7fc01700cc8216f", "d43bb7556ea32e46f2a282b7d45b4e0d"},
            {"57ff739d4dc92c1bd7fc01700cc8216f00000000000000000000000000000000",
             "d43bb7556ea32e46f2a282b7d45b4e0d", "90afe91bb288544f2c32dc239b2635e6"},
            {"d43bb7556ea32e46f2a282b7d45b4e0d57ff739d4dc92c1bd7fc01700cc8216f",
             "90afe91bb288544f2c32dc239b2635e6", "6cb4561c40bf0a9705931cb6d408e7fa"},
            {"90afe91bb288544f2c32dc239b2635e6d43bb7556ea32e46f2a282b7d45b4e0d",
             "6cb4561c40bf0a9705931cb6d408e7fa", "3059d6d61753b958d92f4781c8640e58"}
        };
        for (int i = 0; i < tblVectors.length; i++) {
            byte[] key = Bytes.fromHex(tblVectors[i][0]);
            byte[] pt = Bytes.fromHex(tblVectors[i][1]);
            byte[] expCt = Bytes.fromHex(tblVectors[i][2]);
            Twofish tf = new Twofish(key);
            byte[] ct = new byte[16];
            byte[] dec = new byte[16];
            tf.encryptBlock(pt, 0, ct, 0);
            assertEquals("Twofish-256 ecb_tbl I=" + (i + 1), tblVectors[i][2], Bytes.toHex(ct));
            tf.decryptBlock(expCt, 0, dec, 0);
            assertArrayEquals("Twofish-256 ecb_tbl dec I=" + (i + 1), pt, dec);
            tf.wipe();
        }

        // Official Schneier / NIST AES submission Twofish-256 ecb_vt.txt (KEY=0^32, I=1..10)
        String[][] vtVectors = {
            {"80000000000000000000000000000000", "23a385f617f313dac05bcb7eabd61807"},
            {"40000000000000000000000000000000", "35be2b4738602a1da3de5c9e7e871923"},
            {"20000000000000000000000000000000", "03e8bb7a568e95ba792dce77d5523c2b"},
            {"10000000000000000000000000000000", "d3acbe92c482d2e806fd837e41dbb288"},
            {"08000000000000000000000000000000", "dc3b1c37c69b4059eaadf03fcd016eb4"},
            {"04000000000000000000000000000000", "3c9d9bd904e0e6916089a4bac35e5368"},
            {"02000000000000000000000000000000", "c47da045701b93a388e76fcbcd349f22"},
            {"01000000000000000000000000000000", "52f264b196925a345ca5adc57c234b96"},
            {"00800000000000000000000000000000", "c923754c5ad2e3f842d01705a716be8a"},
            {"00400000000000000000000000000000", "630075c7563cdbacdfeadb781cc9467c"}
        };
        Twofish zeroKeyTf = new Twofish(new byte[32]);
        for (int i = 0; i < vtVectors.length; i++) {
            byte[] pt = Bytes.fromHex(vtVectors[i][0]);
            byte[] ct = new byte[16];
            byte[] dec = new byte[16];
            zeroKeyTf.encryptBlock(pt, 0, ct, 0);
            assertEquals("Twofish-256 ecb_vt I=" + (i + 1), vtVectors[i][1], Bytes.toHex(ct));
            zeroKeyTf.decryptBlock(ct, 0, dec, 0);
            assertArrayEquals("Twofish-256 ecb_vt dec I=" + (i + 1), pt, dec);
        }
        zeroKeyTf.wipe();

        // CBC/PKCS7 boundary lengths + invalid input rejection
        int[] edgeLens = {0, 1, 2, 15, 16, 17, 31, 32, 33, 255, 256, 1025};
        Random rng = new Random(20261220L);
        byte[] k = new byte[32];
        byte[] iv = new byte[16];
        rng.nextBytes(k);
        rng.nextBytes(iv);
        Twofish tf = new Twofish(k);
        for (int len : edgeLens) {
            byte[] plain = new byte[len];
            rng.nextBytes(plain);
            byte[] ct = tf.encryptCbcPkcs7(iv, plain);
            assertEquals(0, ct.length % 16);
            assertTrue(ct.length > plain.length);
            assertArrayEquals("CBC len=" + len, plain, tf.decryptCbcPkcs7(iv, ct));

            // Flipping the last ciphertext byte must break PKCS7 padding verification
            byte[] tampered = Arrays.copyOf(ct, ct.length);
            tampered[tampered.length - 1] ^= 0x5A;
            try {
                byte[] bad = tf.decryptCbcPkcs7(iv, tampered);
                assertFalse("Tampered CBC plaintext matched unexpectedly len=" + len, Arrays.equals(plain, bad));
            } catch (IllegalArgumentException expected) {
                // Expected padding rejection
            }
        }
        // Invalid IV / length checks
        assertThrowsIAE(() -> tf.encryptCbcPkcs7(new byte[8], new byte[1]));
        assertThrowsIAE(() -> tf.decryptCbcPkcs7(new byte[8], new byte[16]));
        assertThrowsIAE(() -> tf.decryptCbcPkcs7(iv, new byte[0]));
        assertThrowsIAE(() -> tf.decryptCbcPkcs7(iv, new byte[15]));
        assertThrowsIAE(() -> tf.decryptCbcPkcs7(iv, new byte[17]));

        // 200-round deterministic random key / IV / payload fuzzing
        for (int r = 0; r < 200; r++) {
            byte[] fk = new byte[32];
            byte[] fiv = new byte[16];
            byte[] fpt = new byte[rng.nextInt(512)];
            rng.nextBytes(fk);
            rng.nextBytes(fiv);
            rng.nextBytes(fpt);
            Twofish ftf = new Twofish(fk);
            byte[] fct = ftf.encryptCbcPkcs7(fiv, fpt);
            byte[] fdec = ftf.decryptCbcPkcs7(fiv, fct);
            assertArrayEquals("Twofish fuzz round " + r, fpt, fdec);
            ftf.wipe();
        }
        tf.wipe();
    }

    @Test
    public void kdbx41And31SerializationFuzzTruncationAndTamper() throws Exception {
        NativeArgon2.setTestProvider(deterministicArgon2());
        try {
            Random rng = new Random(0x4C5954534F2026L);
            byte[][] ciphers = {KdbxConstants.CIPHER_AES, KdbxConstants.CIPHER_CHACHA20, KdbxConstants.CIPHER_TWOFISH};
            int[] streams = {KdbxConstants.STREAM_CHACHA20, KdbxConstants.STREAM_SALSA20};

            // 24 randomized KDBX 4.1 databases covering ciphers, streams, compression, hostile XML/UTF-8, binaries & history
            for (int iter = 0; iter < 24; iter++) {
                byte[] cipher = ciphers[iter % ciphers.length];
                KdbxDatabase db = KdbxDatabase.createNewAdvanced(
                        "FuzzVault-" + iter, true, cipher, KdbxDatabase.KdfType.ARGON2ID, 2L, 8L * 1024L * 1024L, 1);
                db.innerStreamId = streams[(iter / 3) % streams.length];
                db.compressionFlags = (iter % 2 == 0) ? 1 : 0;
                db.unknownOuterHeaders.add(new KdbxDatabase.RawHeaderField(95, new byte[]{(byte) iter, 0x42, 0x7F}));
                db.unknownInnerHeaders.add(new KdbxDatabase.RawHeaderField(94, Bytes.utf8("ext-" + iter)));

                XmlNode gCur = db.getRootGroup();
                int depth = 1 + rng.nextInt(4);
                for (int d = 0; d < depth; d++) {
                    gCur = db.createGroup(gCur, randomXmlText(rng, 24));
                }

                int entryCount = 2 + rng.nextInt(5);
                List<String> uuids = new ArrayList<String>();
                List<String> titles = new ArrayList<String>();
                List<String> passwords = new ArrayList<String>();
                List<String> notesList = new ArrayList<String>();
                List<String> customVals = new ArrayList<String>();
                List<byte[]> largeBins = new ArrayList<byte[]>();

                for (int j = 0; j < entryCount; j++) {
                    String title = randomXmlText(rng, 32);
                    String user = randomXmlText(rng, 20);
                    String pwVal = randomXmlText(rng, 48);
                    String notes = randomXmlText(rng, 180);
                    String custom = randomXmlText(rng, 96);
                    XmlNode e = db.createEntry(j % 2 == 0 ? gCur : db.getRootGroup(),
                            title, user, pwVal, "https://test.local/" + j + "?a=1&b=2", notes, "tag1,etiqueta", "");
                    KdbxDatabase.setEntryString(e, "Custom_Fuzz", custom, (j % 2 == 0));
                    KdbxDatabase.setEntryFieldOrder(e, Arrays.asList("Custom_Fuzz", "Password", "Notes"));
                    if (j == 0) {
                        db.pushHistory(e);
                        pwVal = pwVal + "-rev2";
                        KdbxDatabase.setEntryString(e, "Password", pwVal, true);
                    }
                    byte[] att = new byte[j == 0 ? 70000 : rng.nextInt(4096)];
                    rng.nextBytes(att);
                    db.addAttachment(e, "att_" + j + ".bin", att, j % 2 == 1);
                    if (j == 0) {
                        byte[] icon = Bytes.fromHex("89504e470d0a1a0a0000000d49484452");
                        String iu = db.addCustomIcon(icon, "Icon_" + iter);
                        e.setChildText("CustomIconUUID", iu);
                    }
                    uuids.add(e.childText("UUID", ""));
                    titles.add(title);
                    passwords.add(pwVal);
                    notesList.add(notes);
                    customVals.add(custom);
                    largeBins.add(att);
                }

                byte[] masterPw = Bytes.utf8("FuzzMaster#Ëçÿ🔐" + iter);
                byte[] serialized = KdbxCodec.write(db, masterPw, null);
                KdbxDatabase back = KdbxCodec.read(serialized, masterPw, null);

                assertEquals(db.innerStreamId, back.innerStreamId);
                assertEquals(db.compressionFlags, back.compressionFlags);
                assertEquals(1, back.unknownOuterHeaders.size());
                assertEquals(1, back.unknownInnerHeaders.size());
                for (int j = 0; j < entryCount; j++) {
                    XmlNode re = back.findEntryByUuid(uuids.get(j));
                    assertNotNull("Missing entry iter=" + iter + " j=" + j, re);
                    assertEquals(titles.get(j), KdbxDatabase.getEntryString(re, "Title"));
                    assertEquals(passwords.get(j), KdbxDatabase.getEntryString(re, "Password"));
                    assertEquals(notesList.get(j), KdbxDatabase.getEntryString(re, "Notes"));
                    assertEquals(customVals.get(j), KdbxDatabase.getEntryString(re, "Custom_Fuzz"));
                    assertEquals(Arrays.asList("Custom_Fuzz", "Password", "Notes"), KdbxDatabase.getEntryFieldOrder(re));
                    assertArrayEquals(largeBins.get(j), back.getAttachmentBytes(re, "att_" + j + ".bin"));
                    if (j == 0) {
                        assertNotNull(re.child("History"));
                        assertNotNull(re.child("History").child("Entry"));
                    }
                }

                // Wrong password must fail cleanly with IOException
                try {
                    KdbxCodec.read(serialized, Bytes.utf8("WRONG-PASS"), null);
                    fail("Expected IOException for wrong password iter=" + iter);
                } catch (IOException expected) {}
            }

            // Truncation & tamper fuzzing on both KDBX 4.1 and KDBX 3.1: MUST throw IOException, never NPE/AIOOBE!
            KdbxDatabase v4 = KdbxDatabase.createNew("Tamper41", true);
            v4.createEntry(v4.getRootGroup(), "Secret", "u", "p", "", "n", "", "");
            byte[] pw = Bytes.utf8("tamper-pw");
            byte[] raw4 = KdbxCodec.write(v4, pw, null);

            for (int len = 0; len < raw4.length; len += Math.max(1, len < 180 ? 1 : 23)) {
                byte[] cut = Arrays.copyOf(raw4, len);
                try {
                    KdbxCodec.read(cut, pw, null);
                    fail("Truncated KDBX 4.1 length=" + len + " should fail");
                } catch (IOException expected) {
                    // Clean failure
                }
            }
            // Flip random bytes across header + hashes + HMAC blocks
            for (int i = 0; i < 60; i++) {
                byte[] flipped = Arrays.copyOf(raw4, raw4.length);
                int idx = rng.nextInt(flipped.length);
                flipped[idx] ^= (1 << rng.nextInt(8));
                try {
                    KdbxCodec.read(flipped, pw, null);
                    fail("Bit-flipped KDBX 4.1 idx=" + idx + " should fail integrity check");
                } catch (IOException expected) {
                    // Clean rejection
                }
            }

            // KDBX 3.1 truncation fuzz
            KdbxDatabase v3 = KdbxDatabase.createNewKdbx31("Tamper31");
            v3.transformRounds = 20L;
            v3.createEntry(v3.getRootGroup(), "Legacy", "u", "p", "", "n", "", "");
            byte[] raw3 = KdbxCodec.write(v3, pw, null);
            for (int len = 0; len < Math.min(200, raw3.length); len++) {
                byte[] cut = Arrays.copyOf(raw3, len);
                try {
                    KdbxCodec.read(cut, pw, null);
                    fail("Truncated KDBX 3.1 length=" + len + " should fail");
                } catch (IOException expected) {}
            }
            // Pure garbage with valid KDBX magic header
            byte[] magic = Arrays.copyOf(raw4, 12);
            for (int i = 0; i < 100; i++) {
                byte[] garbage = new byte[12 + rng.nextInt(96)];
                System.arraycopy(magic, 0, garbage, 0, 12);
                byte[] tail = new byte[garbage.length - 12];
                rng.nextBytes(tail);
                System.arraycopy(tail, 0, garbage, 12, tail.length);
                try {
                    KdbxCodec.read(garbage, pw, null);
                    fail("Garbage KDBX should fail");
                } catch (IOException expected) {}
            }
        } finally {
            NativeArgon2.setTestProvider(null);
        }
    }

    @Test
    public void xmlNodeGeneratorAndRecentLabelGuards() {
        // XML entity, numeric ref, CDATA, comment & attr quoting
        String complex = "<Root attr=\"a&amp;b&quot;c&apos;d\"><!-- c --><V><![CDATA[<raw>&text]]></V><N>&#203;&#x1F510;</N></Root>";
        XmlNode parsed = XmlNode.parse(complex);
        assertEquals("a&b\"c'd", parsed.attr("attr"));
        assertEquals("<raw>&text", parsed.childText("V", ""));
        assertEquals("Ë\uD83D\uDD10", parsed.childText("N", ""));
        XmlNode roundTrip = XmlNode.parse(parsed.toXmlDocument());
        assertEquals(parsed.attr("attr"), roundTrip.attr("attr"));
        assertEquals(parsed.childText("V", ""), roundTrip.childText("V", ""));
        assertEquals(parsed.childText("N", ""), roundTrip.childText("N", ""));

        // Generator: Extended ASCII MUST default to false and output strictly printable ASCII
        PasswordGenerator.Options def = new PasswordGenerator.Options();
        assertFalse("Extended ASCII must default to false", def.extended);
        for (int i = 0; i < 50; i++) {
            String pw = PasswordGenerator.generate(def);
            for (int c = 0; c < pw.length(); c++) {
                char ch = pw.charAt(c);
                assertTrue("Unexpected non-ASCII char: " + (int) ch, ch >= 0x20 && ch <= 0x7E);
            }
        }
        PasswordGenerator.Options ext = new PasswordGenerator.Options();
        ext.extended = true;
        ext.upper = false;
        ext.lower = false;
        ext.digits = false;
        ext.specials = false;
        String extPw = PasswordGenerator.generate(ext);
        for (int c = 0; c < extPw.length(); c++) {
            int code = extPw.charAt(c);
            assertTrue("Expected Latin-1 extended range: " + code, code >= 0xC0 && code <= 0xFF && code != 0xD7 && code != 0xF7);
        }

        // SAF raw label detection & cleanup
        assertTrue(RecentVaultsStore.isRawDocumentLabel("msf:204263"));
        assertTrue(RecentVaultsStore.isRawDocumentLabel("document:991"));
        assertTrue(RecentVaultsStore.isRawDocumentLabel("primary:Download/vault.kdbx"));
        assertTrue(RecentVaultsStore.isRawDocumentLabel("raw:/storage/emulated/0/Download/G5.kdbx"));
        assertTrue(RecentVaultsStore.isRawDocumentLabel("content://com.android.providers.downloads/document/msf%3A204263"));
        assertTrue(RecentVaultsStore.isRawDocumentLabel("12345"));
        assertFalse(RecentVaultsStore.isRawDocumentLabel("Cofre: Trabalho"));
        assertFalse(RecentVaultsStore.isRawDocumentLabel("LytsoVault.kdbx"));

        assertEquals("vault.kdbx", RecentVaultsStore.cleanRawSegment("msf:204263", "vault.kdbx"));
        assertEquals("LytsoVault.kdbx", RecentVaultsStore.cleanRawSegment("primary:Alarms/LytsoVault.kdbx", "vault.kdbx"));
        assertEquals("G5.kdbx", RecentVaultsStore.cleanRawSegment("raw:/storage/emulated/0/Download/G5.kdbx", "vault.kdbx"));
        assertEquals("Cofre: Trabalho", RecentVaultsStore.cleanRawSegment("Cofre: Trabalho", "vault.kdbx"));
    }

    @Test
    public void s3AndWebDavRealHttpConcurrencyAndEtagRaces() throws Exception {
        byte[] kdbxHeader = Bytes.fromHex("03d9a29a67fb4bb501000400");
        MockAtomicHttpServer server = new MockAtomicHttpServer();
        try {
            String baseUrl = "http://127.0.0.1:" + server.port;

            // --- Part A: real S3CompatibleProvider (SigV4 + path with spaces + versioning + ETagCAS) ---
            SyncModels.VaultSyncConfig s3Cfg = new SyncModels.VaultSyncConfig();
            s3Cfg.vaultId = "s3-test";
            s3Cfg.provider = SyncModels.ProviderType.S3_COMPATIBLE;
            s3Cfg.s3Preset = SyncModels.S3Preset.MINIO;
            s3Cfg.s3Endpoint = baseUrl;
            s3Cfg.s3Region = "us-east-1";
            s3Cfg.s3Bucket = "my-bucket";
            s3Cfg.s3ForcePathStyle = true;
            s3Cfg.allowInsecureHttp = true;
            s3Cfg.remotePath = "My Vault/cofre 2026.kdbx";
            S3CompatibleProvider s3 = new S3CompatibleProvider(s3Cfg, "AKIA_TEST", "SECRET_TEST");

            assertNull(s3.head());
            assertEquals(SyncModels.VersioningStatus.ENABLED, s3.checkVersioning());

            File f1 = tmp.newFile("s3_v1.kdbx");
            byte[] v1 = Bytes.concat(kdbxHeader, Bytes.utf8("s3-v1"));
            AtomicVaultStorage.writeBytesAtomically(f1, v1, null, null, true);

            SyncModels.UploadResult u1 = s3.uploadAtomic(f1, null, true);
            assertEquals(SyncModels.UploadResult.Kind.SUCCESS, u1.kind);
            assertNotNull(u1.etag);
            assertTrue(server.lastAuthHeader.startsWith("AWS4-HMAC-SHA256 "));
            assertEquals("/my-bucket/My%20Vault/cofre%202026.kdbx", server.lastPath);

            // Second initial create MUST fail with 412 Conflict
            assertEquals(SyncModels.UploadResult.Kind.CONFLICT, s3.uploadAtomic(f1, null, true).kind);
            // Wrong ETag MUST fail with 412 Conflict
            assertEquals(SyncModels.UploadResult.Kind.CONFLICT, s3.uploadAtomic(f1, "stale-etag", false).kind);
            // Correct ETag succeeds
            byte[] v2 = Bytes.concat(kdbxHeader, Bytes.utf8("s3-v2"));
            AtomicVaultStorage.writeBytesAtomically(f1, v2, null, null, true);
            SyncModels.UploadResult u2 = s3.uploadAtomic(f1, u1.etag, false);
            assertEquals(SyncModels.UploadResult.Kind.SUCCESS, u2.kind);
            assertNotEquals(u1.etag, u2.etag);

            // --- Part B: real WebDavProvider (Basic Auth + weak ETag + ETag CAS) ---
            server.reset(null, true);
            SyncModels.VaultSyncConfig davCfg = new SyncModels.VaultSyncConfig();
            davCfg.vaultId = "dav-test";
            davCfg.provider = SyncModels.ProviderType.WEBDAV;
            davCfg.webdavBaseUrl = baseUrl + "/dav";
            davCfg.remotePath = "Cofre Pessoal/test.kdbx";
            davCfg.allowInsecureHttp = true;
            WebDavProvider dav = new WebDavProvider(davCfg, "lui", "pass#1");

            SyncModels.UploadResult du1 = dav.uploadAtomic(f1, null, true);
            assertEquals(SyncModels.UploadResult.Kind.SUCCESS, du1.kind);
            assertTrue(server.lastAuthHeader.startsWith("Basic "));
            assertEquals("/dav/Cofre%20Pessoal/test.kdbx", server.lastPath);
            assertEquals(SyncModels.UploadResult.Kind.CONFLICT, dav.uploadAtomic(f1, "bad-etag", false).kind);

            // --- Part C: 8 threads hammering ONE CloudSyncEngine on same vaultId (in-process lock test) ---
            server.reset(null, false);
            File work = tmp.newFolder("race_single");
            File active = new File(work, "vault.kdbx");
            AtomicVaultStorage.writeBytesAtomically(active, Bytes.concat(kdbxHeader, Bytes.utf8("base")), null, null, true);
            AtomicVaultStorage.SnapshotRingBuffer ring = new AtomicVaultStorage.SnapshotRingBuffer(new File(work, "snaps"), 5);
            final CloudSyncEngine sharedEngine = new CloudSyncEngine(3);
            final SyncModels.VaultSyncConfig[] sharedCfg = { s3Cfg.copy() };
            sharedCfg[0].lastEtag = null;
            sharedCfg[0].lastSha256 = null;
            final AtomicInteger errCount = new AtomicInteger();

            ExecutorService pool = Executors.newFixedThreadPool(8);
            CountDownLatch start = new CountDownLatch(1);
            List<Future<?>> futs = new ArrayList<Future<?>>();
            for (int t = 0; t < 8; t++) {
                final int tid = t;
                futs.add(pool.submit(() -> {
                    try {
                        start.await();
                        SyncModels.VaultSyncConfig snap;
                        synchronized (sharedCfg) { snap = sharedCfg[0].copy(); }
                        SyncModels.SyncOutcome out = sharedEngine.sync(
                                snap, active, s3, ring, new File(work, "tmp"), new File(work, "conflicts"),
                                c -> { synchronized (sharedCfg) { sharedCfg[0] = c; } },
                                (l, r, m) -> AtomicVaultStorage.copyFileAtomically(l, m, null, null, true));
                        if (out.kind == SyncModels.SyncOutcome.Kind.ERROR) errCount.incrementAndGet();
                    } catch (Throwable ex) {
                        errCount.incrementAndGet();
                    }
                }));
            }
            start.countDown();
            for (Future<?> f : futs) f.get(20, TimeUnit.SECONDS);
            assertEquals("Unexpected errors in single-engine concurrent race", 0, errCount.get());
            assertTrue(SyncModels.isLikelyKeePassFile(active));
            assertTrue(server.acceptedWrites.get() >= 1);

            // --- Part D: 6 independent devices (separate CloudSyncEngines) racing same base ETag ---
            server.reset(Bytes.concat(kdbxHeader, Bytes.utf8("shared-base")), false);
            server.putPreDelayMs = 30;
            String baseEtag = s3.head().etag;
            String baseSha = Bytes.toHex(Bytes.sha256(Bytes.concat(kdbxHeader, Bytes.utf8("shared-base"))));
            CountDownLatch raceStart = new CountDownLatch(1);
            List<SyncModels.SyncOutcome> outcomes = Collections.synchronizedList(new ArrayList<SyncModels.SyncOutcome>());
            List<Future<?>> devFuts = new ArrayList<Future<?>>();

            for (int d = 0; d < 6; d++) {
                final int devId = d;
                devFuts.add(pool.submit(() -> {
                    try {
                        File devDir = new File(work, "dev_" + devId);
                        devDir.mkdirs();
                        File devFile = new File(devDir, "vault.kdbx");
                        AtomicVaultStorage.writeBytesAtomically(devFile,
                                Bytes.concat(kdbxHeader, Bytes.utf8("device-edit-" + devId)), null, null, true);
                        SyncModels.VaultSyncConfig devCfg = s3Cfg.copy();
                        devCfg.vaultId = "dev-" + devId;
                        devCfg.lastEtag = baseEtag;
                        devCfg.lastSha256 = baseSha;
                        AtomicVaultStorage.SnapshotRingBuffer devRing =
                                new AtomicVaultStorage.SnapshotRingBuffer(new File(devDir, "snaps"), 5);
                        CloudSyncEngine devEngine = new CloudSyncEngine(3);

                        raceStart.await();
                        SyncModels.SyncOutcome out = devEngine.sync(
                                devCfg, devFile, s3, devRing,
                                new File(devDir, "tmp"), new File(devDir, "conflicts"),
                                c -> {},
                                (l, r, m) -> {
                                    // Deterministic additive merge combining local & remote markers
                                    byte[] lb = java.nio.file.Files.readAllBytes(l.toPath());
                                    byte[] rb = java.nio.file.Files.readAllBytes(r.toPath());
                                    byte[] combined = Bytes.concat(lb, Bytes.utf8("|m|"), Arrays.copyOfRange(rb, 12, rb.length));
                                    AtomicVaultStorage.writeBytesAtomically(m, combined, null, null, true);
                                });
                        outcomes.add(out);
                        assertTrue("Device local vault disappeared!", devFile.exists());
                        assertTrue(SyncModels.isLikelyKeePassFile(devFile));
                    } catch (Throwable ex) {
                        throw new RuntimeException(ex);
                    }
                }));
            }
            raceStart.countDown();
            for (Future<?> f : devFuts) f.get(30, TimeUnit.SECONDS);

            assertEquals(6, outcomes.size());
            assertTrue("Zero blind writes allowed", server.blindWrites.get() == 0);
            int uploadedOrMergedOrConflict = 0;
            for (SyncModels.SyncOutcome o : outcomes) {
                if (o.kind == SyncModels.SyncOutcome.Kind.UPLOADED
                        || o.kind == SyncModels.SyncOutcome.Kind.MERGED
                        || o.kind == SyncModels.SyncOutcome.Kind.CONFLICT_SAVED) {
                    uploadedOrMergedOrConflict++;
                }
            }
            assertEquals("All 6 racing devices must finish safely (no silent ERROR/loss)", 6, uploadedOrMergedOrConflict);
            assertTrue("Expected at least one CAS 412 conflict under 6-way race", server.conflicts412.get() >= 1);
            assertTrue(server.currentBytes != null && server.currentBytes.length >= 12);
            assertTrue(KdbxCodec.isLikelyKdbx(server.currentBytes));

            // --- Part E: Concurrent SnapshotRingBuffer integrity (8 threads x 5 writes = 40 snapshots) ---
            File ringDir = new File(work, "ring_stress");
            final AtomicVaultStorage.SnapshotRingBuffer stressRing = new AtomicVaultStorage.SnapshotRingBuffer(ringDir, 5);
            final File srcFile = new File(work, "snap_src.kdbx");
            AtomicVaultStorage.writeBytesAtomically(srcFile, Bytes.concat(kdbxHeader, Bytes.utf8("snapshot-data")), null, null, true);
            List<Future<?>> rFuts = new ArrayList<Future<?>>();
            for (int t = 0; t < 8; t++) {
                final int tid = t;
                rFuts.add(pool.submit(() -> {
                    for (int k = 0; k < 5; k++) {
                        try {
                            stressRing.recordSnapshot(srcFile, "t" + tid + "-" + k);
                        } catch (IOException e) {
                            throw new RuntimeException(e);
                        }
                    }
                }));
            }
            for (Future<?> f : rFuts) f.get(20, TimeUnit.SECONDS);
            pool.shutdownNow();

            List<SyncModels.SnapshotMeta> metas = stressRing.listSnapshots();
            assertEquals(5, metas.size());
            for (SyncModels.SnapshotMeta m : metas) {
                File sf = new File(ringDir, m.fileName);
                assertTrue(sf.exists());
                assertEquals(m.sha256, SyncModels.sha256File(sf));
            }
        } finally {
            server.close();
        }
    }

    private static void assertThrowsIAE(Runnable r) {
        try {
            r.run();
            fail("Expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {}
    }

    private static String randomXmlText(Random rng, int maxLen) {
        String[] tokens = {
            "a", "Z", "0", " ", "\n", "\t", "&", "<", ">", "\"", "'", "]]>",
            "ç", "Ë", "ÿ", "ã", "é", "🔐", "🛡", "漢", "Ω", "%20", "pw#1!"
        };
        int n = 1 + rng.nextInt(Math.max(1, maxLen));
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) sb.append(tokens[rng.nextInt(tokens.length)]);
        return sb.toString();
    }

    /**
     * Minimal pure-Java HTTP/1.1 loopback server implementing strict atomic ETag CAS semantics.
     */
    private static final class MockAtomicHttpServer implements Closeable {
        final ServerSocket ss;
        final int port;
        final ExecutorService exec = Executors.newCachedThreadPool();
        final AtomicBoolean running = new AtomicBoolean(true);
        final AtomicInteger acceptedWrites = new AtomicInteger();
        final AtomicInteger conflicts412 = new AtomicInteger();
        final AtomicInteger blindWrites = new AtomicInteger();

        volatile byte[] currentBytes;
        volatile String currentEtag;
        volatile boolean emitWeakEtag;
        volatile int putPreDelayMs = 0;
        volatile int version = 0;
        volatile String lastAuthHeader = "";
        volatile String lastPath = "";

        MockAtomicHttpServer() throws IOException {
            ss = new ServerSocket(0, 64, InetAddress.getLoopbackAddress());
            port = ss.getLocalPort();
            exec.submit(this::acceptLoop);
        }

        synchronized void reset(byte[] initial, boolean weakEtag) {
            currentBytes = initial == null ? null : Arrays.copyOf(initial, initial.length);
            emitWeakEtag = weakEtag;
            putPreDelayMs = 0;
            version = initial == null ? 0 : 1;
            currentEtag = initial == null ? null : "etag-" + version;
            acceptedWrites.set(0);
            conflicts412.set(0);
            blindWrites.set(0);
            lastAuthHeader = "";
            lastPath = "";
        }

        private void acceptLoop() {
            while (running.get()) {
                try {
                    final Socket sock = ss.accept();
                    exec.submit(() -> handle(sock));
                } catch (IOException e) {
                    if (running.get()) break;
                }
            }
        }

        private String wireEtag() {
            if (currentEtag == null) return null;
            return emitWeakEtag ? "W/\"" + currentEtag + "\"" : "\"" + currentEtag + "\"";
        }

        private void handle(Socket sock) {
            try {
                sock.setSoTimeout(5000);
                InputStream in = sock.getInputStream();
                OutputStream out = sock.getOutputStream();
                String reqLine = readLineAscii(in);
                if (reqLine == null || reqLine.isEmpty()) return;
                String[] parts = reqLine.split(" ");
                if (parts.length < 2) return;
                String method = parts[0].toUpperCase(Locale.US);
                String target = parts[1];
                int qIdx = target.indexOf('?');
                String path = qIdx >= 0 ? target.substring(0, qIdx) : target;
                String query = qIdx >= 0 ? target.substring(qIdx + 1) : "";

                Map<String, String> headers = new HashMap<String, String>();
                String hLine;
                while ((hLine = readLineAscii(in)) != null && !hLine.isEmpty()) {
                    int col = hLine.indexOf(':');
                    if (col > 0) {
                        headers.put(hLine.substring(0, col).trim().toLowerCase(Locale.US),
                                hLine.substring(col + 1).trim());
                    }
                }
                int contentLen = 0;
                if (headers.containsKey("content-length")) {
                    contentLen = Integer.parseInt(headers.get("content-length"));
                }
                byte[] body = contentLen > 0 ? readFully(in, contentLen) : new byte[0];

                lastPath = path;
                if (headers.containsKey("authorization")) lastAuthHeader = headers.get("authorization");

                if ("GET".equals(method) && query.contains("versioning=")) {
                    byte[] xml = Bytes.utf8("<VersioningConfiguration><Status>Enabled</Status></VersioningConfiguration>");
                    writeResp(out, 200, "OK", null, xml, false);
                    return;
                }

                if ("PUT".equals(method) && putPreDelayMs > 0) {
                    try { Thread.sleep(putPreDelayMs); } catch (InterruptedException ignored) {}
                }

                synchronized (this) {
                    if ("HEAD".equals(method)) {
                        if (currentBytes == null) writeResp(out, 404, "Not Found", null, new byte[0], true);
                        else writeResp(out, 200, "OK", wireEtag(), currentBytes, true);
                    } else if ("GET".equals(method)) {
                        if (currentBytes == null) writeResp(out, 404, "Not Found", null, new byte[0], false);
                        else writeResp(out, 200, "OK", wireEtag(), currentBytes, false);
                    } else if ("PUT".equals(method)) {
                        String ifNone = headers.get("if-none-match");
                        String ifMatch = headers.get("if-match");
                        if (ifNone != null && "*".equals(ifNone.trim())) {
                            if (currentBytes != null) {
                                conflicts412.incrementAndGet();
                                writeResp(out, 412, "Precondition Failed", wireEtag(), new byte[0], false);
                            } else {
                                currentBytes = body;
                                currentEtag = "etag-" + (++version);
                                acceptedWrites.incrementAndGet();
                                writeResp(out, 200, "OK", wireEtag(), new byte[0], false);
                            }
                        } else if (ifMatch != null) {
                            String reqEtag = SyncModels.normalizeEtag(ifMatch);
                            if (currentBytes == null) {
                                writeResp(out, 404, "Not Found", null, new byte[0], false);
                            } else if (reqEtag == null || !reqEtag.equals(currentEtag)) {
                                conflicts412.incrementAndGet();
                                writeResp(out, 412, "Precondition Failed", wireEtag(), new byte[0], false);
                            } else {
                                currentBytes = body;
                                currentEtag = "etag-" + (++version);
                                acceptedWrites.incrementAndGet();
                                writeResp(out, 200, "OK", wireEtag(), new byte[0], false);
                            }
                        } else {
                            blindWrites.incrementAndGet();
                            writeResp(out, 400, "Bad Request", null, new byte[0], false);
                        }
                    } else {
                        writeResp(out, 405, "Method Not Allowed", null, new byte[0], false);
                    }
                }
            } catch (Throwable ignored) {
            } finally {
                try { sock.close(); } catch (IOException ignored) {}
            }
        }

        private static void writeResp(OutputStream out, int code, String reason, String etag,
                                      byte[] body, boolean headOnly) throws IOException {
            StringBuilder sb = new StringBuilder();
            sb.append("HTTP/1.1 ").append(code).append(' ').append(reason).append("\r\n");
            if (etag != null) sb.append("ETag: ").append(etag).append("\r\n");
            sb.append("Content-Length: ").append(body.length).append("\r\n");
            sb.append("Connection: close\r\n\r\n");
            out.write(sb.toString().getBytes(StandardCharsets.US_ASCII));
            if (!headOnly && body.length > 0) out.write(body);
            out.flush();
        }

        private static String readLineAscii(InputStream in) throws IOException {
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            int b;
            while ((b = in.read()) != -1) {
                if (b == '\n') break;
                if (b != '\r') buf.write(b);
            }
            if (b == -1 && buf.size() == 0) return null;
            return buf.toString("US-ASCII");
        }

        private static byte[] readFully(InputStream in, int len) throws IOException {
            byte[] out = new byte[len];
            int off = 0;
            while (off < len) {
                int r = in.read(out, off, len - off);
                if (r <= 0) throw new IOException("Unexpected EOF");
                off += r;
            }
            return out;
        }

        @Override
        public void close() {
            running.set(false);
            try { ss.close(); } catch (IOException ignored) {}
            exec.shutdownNow();
        }
    }
}
