/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 * Full lossless KDBX 3.1 / 4.0 / 4.1 reader and writer (AES-256-CBC, ChaCha20, Twofish-256,
 * Argon2d/Argon2id via NativeArgon2, AES-KDF via javax.crypto, Salsa20 & ChaCha20 inner streams).
 */
package com.lytso.vault.kdbx;

import com.lytso.vault.crypto.AesKdf;
import com.lytso.vault.crypto.Bytes;
import com.lytso.vault.crypto.ChaCha20;
import com.lytso.vault.crypto.NativeArgon2;
import com.lytso.vault.crypto.Salsa20;
import com.lytso.vault.crypto.Twofish;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

public final class KdbxCodec {
    private static final byte[] MAGIC = {
        0x03, (byte) 0xD9, (byte) 0xA2, (byte) 0x9A,
        0x67, (byte) 0xFB, 0x4B, (byte) 0xB5
    };

    private KdbxCodec() {}

    public static boolean isLikelyKdbx(byte[] data) {
        if (data == null || data.length < 12) return false;
        for (int i = 0; i < 8; i++) if (data[i] != MAGIC[i]) return false;
        return true;
    }

    public static byte[] buildCompositeKey(byte[] passwordUtf8, byte[] keyfile32) {
        byte[] partPw = (passwordUtf8 != null && passwordUtf8.length > 0)
                ? Bytes.sha256(passwordUtf8) : null;
        if (partPw != null && keyfile32 != null) return Bytes.sha256(partPw, keyfile32);
        if (partPw != null) return Bytes.sha256(partPw);
        if (keyfile32 != null) return Bytes.sha256(keyfile32);
        return Bytes.sha256(new byte[0]);
    }

    public static KdbxDatabase read(byte[] fileBytes, byte[] passwordUtf8, byte[] keyfile32) throws IOException {
        if (!isLikelyKdbx(fileBytes)) {
            throw new IOException("Invalid KDBX signature");
        }
        int pos = 8;
        int version = Bytes.readI32LE(fileBytes, pos); pos += 4;
        int major = version >>> 16;
        if (major < 3 || major > 4) {
            throw new IOException("Unsupported KDBX version: " + major + "." + (version & 0xFFFF));
        }

        KdbxDatabase db = new KdbxDatabase();
        db.version = version;
        byte[] masterSeed = null;
        byte[] encIv = null;
        byte[] streamStartBytes = null;
        byte[] protectedStreamKey = null;

        while (pos < fileBytes.length) {
            int id = fileBytes[pos++] & 0xFF;
            int len;
            if (major >= 4) {
                if (pos + 4 > fileBytes.length) throw new IOException("Truncated KDBX 4 header length");
                len = Bytes.readI32LE(fileBytes, pos); pos += 4;
            } else {
                if (pos + 2 > fileBytes.length) throw new IOException("Truncated KDBX 3 header length");
                len = Bytes.readU16LE(fileBytes, pos); pos += 2;
            }
            if (len < 0 || pos + len > fileBytes.length) {
                throw new IOException("Corrupt KDBX header field " + id);
            }
            byte[] val = Arrays.copyOfRange(fileBytes, pos, pos + len);
            pos += len;

            switch (id) {
                case KdbxConstants.HDR_END:
                    break;
                case KdbxConstants.HDR_COMMENT:
                    db.comment = val;
                    break;
                case KdbxConstants.HDR_CIPHER_ID:
                    if (val.length != 16) throw new IOException("Invalid CipherID length: " + val.length);
                    db.cipherId = val;
                    break;
                case KdbxConstants.HDR_COMPRESSION_FLAGS:
                    if (val.length < 4) throw new IOException("Invalid CompressionFlags length");
                    db.compressionFlags = Bytes.readI32LE(val, 0);
                    break;
                case KdbxConstants.HDR_MASTER_SEED:
                    masterSeed = val;
                    break;
                case KdbxConstants.HDR_TRANSFORM_SEED:
                    db.transformSeed = val;
                    break;
                case KdbxConstants.HDR_TRANSFORM_ROUNDS:
                    if (val.length < 8) throw new IOException("Invalid TransformRounds length");
                    db.transformRounds = Bytes.readI64LE(val, 0);
                    break;
                case KdbxConstants.HDR_ENCRYPTION_IV:
                    encIv = val;
                    break;
                case KdbxConstants.HDR_PROTECTED_STREAM_KEY:
                    protectedStreamKey = val;
                    break;
                case KdbxConstants.HDR_STREAM_START_BYTES:
                    streamStartBytes = val;
                    break;
                case KdbxConstants.HDR_INNER_RANDOM_STREAM_ID:
                    if (val.length < 4) throw new IOException("Invalid InnerRandomStreamID length");
                    db.innerStreamId = Bytes.readI32LE(val, 0);
                    break;
                case KdbxConstants.HDR_KDF_PARAMETERS:
                    try {
                        db.kdfParameters = VariantDictionary.decode(val);
                    } catch (RuntimeException e) {
                        throw new IOException("Corrupt KDF parameters: " + e.getMessage(), e);
                    }
                    break;
                case KdbxConstants.HDR_PUBLIC_CUSTOM_DATA:
                    db.publicCustomData = val;
                    break;
                default:
                    db.unknownOuterHeaders.add(new KdbxDatabase.RawHeaderField(id, val));
                    break;
            }
            if (id == KdbxConstants.HDR_END) break;
        }
        if (masterSeed == null || encIv == null || db.cipherId == null) {
            throw new IOException("Missing required KDBX header field");
        }
        if (major < 4 && (db.transformSeed == null || streamStartBytes == null)) {
            throw new IOException("Missing required KDBX 3 header field");
        }

        byte[] headerBytes = Arrays.copyOfRange(fileBytes, 0, pos);
        byte[] composite = buildCompositeKey(passwordUtf8, keyfile32);
        byte[] transformed = deriveTransformedKey(db, composite);
        Bytes.wipe(composite);

        byte[] cipherKey = Bytes.sha256(masterSeed, transformed);
        byte[] xmlBytes;
        byte[] innerKey;

        if (major >= 4) {
            if (pos + 64 > fileBytes.length) throw new IOException("Truncated KDBX 4 header hashes");
            byte[] storedSha = Arrays.copyOfRange(fileBytes, pos, pos + 32); pos += 32;
            byte[] storedHmac = Arrays.copyOfRange(fileBytes, pos, pos + 32); pos += 32;

            byte[] actualSha = Bytes.sha256(headerBytes);
            if (!Bytes.constantTimeEquals(storedSha, actualSha)) {
                throw new IOException("KDBX header SHA-256 mismatch");
            }
            byte[] hmacKey64 = Bytes.sha512(masterSeed, transformed, new byte[]{0x01});
            Bytes.wipe(transformed);
            byte[] headerHmacKey = hmacBlockKey(hmacKey64, -1L); // UINT64_MAX
            byte[] actualHmac = Bytes.hmacSha256(headerHmacKey, headerBytes);
            Bytes.wipe(headerHmacKey);
            if (!Bytes.constantTimeEquals(storedHmac, actualHmac)) {
                Bytes.wipe(cipherKey);
                Bytes.wipe(hmacKey64);
                throw new IOException("Invalid credentials or tampered KDBX 4 header");
            }

            byte[] ciphertext = readHmacBlockStream(fileBytes, pos, hmacKey64);
            Bytes.wipe(hmacKey64);
            byte[] payload = decryptPayload(db.cipherId, cipherKey, encIv, ciphertext);
            Bytes.wipe(cipherKey);
            if (db.compressionFlags == 1) payload = gunzip(payload);

            // Parse KDBX 4 Inner Header before XML
            int ipos = 0;
            innerKey = null;
            while (ipos < payload.length) {
                int iid = payload[ipos++] & 0xFF;
                if (ipos + 4 > payload.length) {
                    throw new IOException("Truncated KDBX 4 inner header length");
                }
                int ilen = Bytes.readI32LE(payload, ipos); ipos += 4;
                if (ilen < 0 || ipos + ilen > payload.length) {
                    throw new IOException("Corrupt KDBX 4 inner header");
                }
                byte[] ival = Arrays.copyOfRange(payload, ipos, ipos + ilen);
                ipos += ilen;
                if (iid == KdbxConstants.IHDR_END) break;
                else if (iid == KdbxConstants.IHDR_INNER_RANDOM_STREAM_ID) {
                    if (ival.length < 4) throw new IOException("Invalid inner stream ID length");
                    db.innerStreamId = Bytes.readI32LE(ival, 0);
                } else if (iid == KdbxConstants.IHDR_INNER_RANDOM_STREAM_KEY) {
                    innerKey = ival;
                } else if (iid == KdbxConstants.IHDR_BINARY) {
                    int flags = ival.length > 0 ? (ival[0] & 0xFF) : 0;
                    byte[] binData = ival.length > 1 ? Arrays.copyOfRange(ival, 1, ival.length) : new byte[0];
                    db.innerBinaries.add(new KdbxDatabase.InnerBinary(flags, binData));
                } else {
                    db.unknownInnerHeaders.add(new KdbxDatabase.RawHeaderField(iid, ival));
                }
            }
            xmlBytes = Arrays.copyOfRange(payload, ipos, payload.length);
            Bytes.wipe(payload);
        } else {
            Bytes.wipe(transformed);
            byte[] ciphertext = Arrays.copyOfRange(fileBytes, pos, fileBytes.length);
            byte[] decrypted = decryptPayload(db.cipherId, cipherKey, encIv, ciphertext);
            Bytes.wipe(cipherKey);
            if (decrypted.length < 32 || streamStartBytes == null
                    || !Bytes.constantTimeEquals(Arrays.copyOf(decrypted, 32), streamStartBytes)) {
                Bytes.wipe(decrypted);
                throw new IOException("Invalid credentials (StreamStartBytes mismatch)");
            }
            byte[] rawStream = readHashedBlockStream(decrypted, 32);
            Bytes.wipe(decrypted);
            xmlBytes = (db.compressionFlags == 1) ? gunzip(rawStream) : rawStream;
            innerKey = protectedStreamKey;
        }

        String xmlText = new String(xmlBytes, StandardCharsets.UTF_8);
        Bytes.wipe(xmlBytes);
        db.rootNode = XmlNode.parse(xmlText);
        if (innerKey != null && db.innerStreamId != KdbxConstants.STREAM_NONE) {
            applyInnerStream(db.rootNode, db.innerStreamId, innerKey, false);
            Bytes.wipe(innerKey);
        }
        db.dirty = false;
        return db;
    }

    public static byte[] write(KdbxDatabase db, byte[] passwordUtf8, byte[] keyfile32) throws IOException {
        SecureRandom rng = new SecureRandom();
        int major = db.version >>> 16;
        byte[] masterSeed = new byte[32];
        rng.nextBytes(masterSeed);
        byte[] encIv = new byte[Arrays.equals(db.cipherId, KdbxConstants.CIPHER_CHACHA20) ? 12 : 16];
        rng.nextBytes(encIv);
        byte[] innerKey = new byte[major >= 4 ? 64 : 32];
        rng.nextBytes(innerKey);
        byte[] streamStartBytes = new byte[32];
        if (major < 4) rng.nextBytes(streamStartBytes);

        int streamId = db.innerStreamId == KdbxConstants.STREAM_NONE
                ? (major >= 4 ? KdbxConstants.STREAM_CHACHA20 : KdbxConstants.STREAM_SALSA20)
                : db.innerStreamId;

        // Build outer header FIRST so <Meta><HeaderHash> stays strictly spec-compliant:
        // - KDBX 4.x: omit stale HeaderHash (deprecated in 4.x; KeePassDX strictly rejects a mismatched value!)
        // - KDBX 3.1: update HeaderHash to match SHA-256 of the newly emitted outer header
        ByteArrayOutputStream hdrOut = new ByteArrayOutputStream();
        hdrOut.write(MAGIC);
        writeBytes(hdrOut, Bytes.i32LE(db.version));
        // KeePassDX DatabaseHeaderKDBX rejects HDR_COMMENT (id=1) on KDBX 4.x
        if (major < 4 && db.comment != null) {
            writeHeaderField(hdrOut, major, KdbxConstants.HDR_COMMENT, db.comment);
        }
        writeHeaderField(hdrOut, major, KdbxConstants.HDR_CIPHER_ID, db.cipherId);
        writeHeaderField(hdrOut, major, KdbxConstants.HDR_COMPRESSION_FLAGS, Bytes.i32LE(db.compressionFlags));
        writeHeaderField(hdrOut, major, KdbxConstants.HDR_MASTER_SEED, masterSeed);
        if (major >= 4) {
            // Match KeePass2 / KeePassDX header order: KdfParameters (11) before EncryptionIV (7)
            writeHeaderField(hdrOut, major, KdbxConstants.HDR_KDF_PARAMETERS, db.kdfParameters.encode());
            writeHeaderField(hdrOut, major, KdbxConstants.HDR_ENCRYPTION_IV, encIv);
            if (db.publicCustomData != null) {
                writeHeaderField(hdrOut, major, KdbxConstants.HDR_PUBLIC_CUSTOM_DATA, db.publicCustomData);
            }
        } else {
            writeHeaderField(hdrOut, major, KdbxConstants.HDR_TRANSFORM_SEED, db.transformSeed);
            writeHeaderField(hdrOut, major, KdbxConstants.HDR_TRANSFORM_ROUNDS, Bytes.i64LE(db.transformRounds));
            writeHeaderField(hdrOut, major, KdbxConstants.HDR_ENCRYPTION_IV, encIv);
            writeHeaderField(hdrOut, major, KdbxConstants.HDR_PROTECTED_STREAM_KEY, innerKey);
            writeHeaderField(hdrOut, major, KdbxConstants.HDR_STREAM_START_BYTES, streamStartBytes);
            writeHeaderField(hdrOut, major, KdbxConstants.HDR_INNER_RANDOM_STREAM_ID, Bytes.i32LE(streamId));
        }
        for (KdbxDatabase.RawHeaderField f : db.unknownOuterHeaders) {
            if (major >= 4 && f.id == KdbxConstants.HDR_COMMENT) continue;
            writeHeaderField(hdrOut, major, f.id, f.value);
        }
        writeHeaderField(hdrOut, major, KdbxConstants.HDR_END, new byte[]{'\r', '\n', '\r', '\n'});
        byte[] headerBytes = hdrOut.toByteArray();
        byte[] headerSha = Bytes.sha256(headerBytes);

        // Clone XML so in-memory passwords remain plaintext and stale HeaderHash never leaks out
        XmlNode xmlCopy = db.rootNode.deepCopy();
        XmlNode metaCopy = xmlCopy.getOrCreateChild("Meta");
        if (major >= 4) {
            metaCopy.removeChildrenNamed("HeaderHash");
        } else {
            metaCopy.setChildText("HeaderHash", Bytes.toBase64(headerSha));
        }
        applyInnerStream(xmlCopy, streamId, innerKey, true);
        byte[] xmlBytes = xmlCopy.toXmlDocument().getBytes(StandardCharsets.UTF_8);

        byte[] composite = buildCompositeKey(passwordUtf8, keyfile32);
        byte[] transformed = deriveTransformedKey(db, composite);
        Bytes.wipe(composite);
        byte[] cipherKey = Bytes.sha256(masterSeed, transformed);

        ByteArrayOutputStream fileOut = new ByteArrayOutputStream();
        writeBytes(fileOut, headerBytes);

        if (major >= 4) {
            byte[] hmacKey64 = Bytes.sha512(masterSeed, transformed, new byte[]{0x01});
            Bytes.wipe(transformed);
            byte[] headerHmacKey = hmacBlockKey(hmacKey64, -1L);
            byte[] headerHmac = Bytes.hmacSha256(headerHmacKey, headerBytes);
            Bytes.wipe(headerHmacKey);
            writeBytes(fileOut, headerSha);
            writeBytes(fileOut, headerHmac);

            ByteArrayOutputStream innerOut = new ByteArrayOutputStream();
            writeInnerField(innerOut, KdbxConstants.IHDR_INNER_RANDOM_STREAM_ID, Bytes.i32LE(streamId));
            writeInnerField(innerOut, KdbxConstants.IHDR_INNER_RANDOM_STREAM_KEY, innerKey);
            for (KdbxDatabase.InnerBinary bin : db.innerBinaries) {
                byte[] packed = new byte[1 + bin.data.length];
                packed[0] = (byte) bin.flags;
                System.arraycopy(bin.data, 0, packed, 1, bin.data.length);
                writeInnerField(innerOut, KdbxConstants.IHDR_BINARY, packed);
            }
            for (KdbxDatabase.RawHeaderField f : db.unknownInnerHeaders) {
                writeInnerField(innerOut, f.id, f.value);
            }
            writeInnerField(innerOut, KdbxConstants.IHDR_END, new byte[0]);
            writeBytes(innerOut, xmlBytes);
            Bytes.wipe(xmlBytes);

            byte[] payload = innerOut.toByteArray();
            if (db.compressionFlags == 1) payload = gzip(payload);
            byte[] ciphertext = encryptPayload(db.cipherId, cipherKey, encIv, payload);
            Bytes.wipe(payload);
            Bytes.wipe(cipherKey);
            writeHmacBlockStream(fileOut, ciphertext, hmacKey64);
            Bytes.wipe(hmacKey64);
        } else {
            Bytes.wipe(transformed);
            byte[] rawPayload = (db.compressionFlags == 1) ? gzip(xmlBytes) : xmlBytes;
            ByteArrayOutputStream plainOut = new ByteArrayOutputStream();
            writeBytes(plainOut, streamStartBytes);
            writeHashedBlockStream(plainOut, rawPayload);
            byte[] plain = plainOut.toByteArray();
            byte[] ciphertext = encryptPayload(db.cipherId, cipherKey, encIv, plain);
            Bytes.wipe(plain);
            Bytes.wipe(cipherKey);
            writeBytes(fileOut, ciphertext);
        }
        Bytes.wipe(innerKey);
        return fileOut.toByteArray();
    }

    public static byte[] deriveTransformedKey(KdbxDatabase db, byte[] composite) throws IOException {
        if (!db.isKdbx4()) {
            if (db.transformSeed == null) throw new IOException("Missing KDBX 3 TransformSeed");
            return AesKdf.transform(composite, db.transformSeed, db.transformRounds);
        }
        if (db.kdfParameters == null) throw new IOException("Missing KDF parameters");
        byte[] uuid = db.kdfParameters.getBytes("$UUID");
        if (uuid == null) throw new IOException("Missing KDF UUID");
        if (Arrays.equals(uuid, KdbxConstants.KDF_AES_KDBX4)) {
            byte[] seed = db.kdfParameters.getBytes("S");
            long rounds = db.kdfParameters.getLong("R", 60000L);
            return AesKdf.transform(composite, seed, rounds);
        }
        if (Arrays.equals(uuid, KdbxConstants.KDF_ARGON2D) || Arrays.equals(uuid, KdbxConstants.KDF_ARGON2ID)) {
            int type = Arrays.equals(uuid, KdbxConstants.KDF_ARGON2ID)
                    ? NativeArgon2.TYPE_ID : NativeArgon2.TYPE_D;
            byte[] salt = db.kdfParameters.getBytes("S");
            int p = db.kdfParameters.getInt("P", 1);
            long memBytes = db.kdfParameters.getLong("M", 16L * 1024L * 1024L);
            int memKiB = (int) Math.max(8L, memBytes / 1024L);
            int t = (int) db.kdfParameters.getLong("I", 2L);
            int ver = db.kdfParameters.getInt("V", 0x13);
            byte[] secret = db.kdfParameters.getBytes("K");
            byte[] ad = db.kdfParameters.getBytes("A");
            return NativeArgon2.transform(type, composite, salt, p, memKiB, t, secret, ad, ver);
        }
        throw new IOException("Unsupported KDF UUID: " + Bytes.toHex(uuid));
    }

    private static byte[] decryptPayload(byte[] cipherId, byte[] key, byte[] iv, byte[] ct) throws IOException {
        try {
            if (Arrays.equals(cipherId, KdbxConstants.CIPHER_CHACHA20)) {
                ChaCha20 ch = new ChaCha20(key, iv, 0);
                byte[] res = ch.process(ct);
                ch.wipe();
                return res;
            }
            if (Arrays.equals(cipherId, KdbxConstants.CIPHER_TWOFISH)) {
                Twofish tf = new Twofish(key);
                byte[] res = tf.decryptCbcPkcs7(iv, ct);
                tf.wipe();
                return res;
            }
            Cipher c = Cipher.getInstance("AES/CBC/PKCS5Padding");
            c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(iv));
            return c.doFinal(ct);
        } catch (Exception e) {
            throw new IOException("Payload decryption failed: " + e.getMessage(), e);
        }
    }

    private static byte[] encryptPayload(byte[] cipherId, byte[] key, byte[] iv, byte[] pt) throws IOException {
        try {
            if (Arrays.equals(cipherId, KdbxConstants.CIPHER_CHACHA20)) {
                ChaCha20 ch = new ChaCha20(key, iv, 0);
                byte[] res = ch.process(pt);
                ch.wipe();
                return res;
            }
            if (Arrays.equals(cipherId, KdbxConstants.CIPHER_TWOFISH)) {
                Twofish tf = new Twofish(key);
                byte[] res = tf.encryptCbcPkcs7(iv, pt);
                tf.wipe();
                return res;
            }
            Cipher c = Cipher.getInstance("AES/CBC/PKCS5Padding");
            c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(iv));
            return c.doFinal(pt);
        } catch (Exception e) {
            throw new IOException("Payload encryption failed: " + e.getMessage(), e);
        }
    }

    private static byte[] hmacBlockKey(byte[] hmacKey64, long blockIndex) {
        return Bytes.sha512(Bytes.i64LE(blockIndex), hmacKey64);
    }

    private static byte[] readHmacBlockStream(byte[] data, int off, byte[] hmacKey64) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int pos = off;
        long idx = 0L;
        while (pos < data.length) {
            if (pos + 36 > data.length) throw new IOException("Truncated HMAC block");
            byte[] storedMac = Arrays.copyOfRange(data, pos, pos + 32); pos += 32;
            byte[] lenBytes = Arrays.copyOfRange(data, pos, pos + 4); pos += 4;
            int blockLen = Bytes.readI32LE(lenBytes, 0);
            if (blockLen < 0 || pos + blockLen > data.length) throw new IOException("Corrupt HMAC block len");
            byte[] blockData = Arrays.copyOfRange(data, pos, pos + blockLen); pos += blockLen;

            byte[] key = hmacBlockKey(hmacKey64, idx);
            byte[] actualMac = Bytes.hmacSha256(key, Bytes.i64LE(idx), lenBytes, blockData);
            Bytes.wipe(key);
            if (!Bytes.constantTimeEquals(storedMac, actualMac)) {
                throw new IOException("HMAC block integrity failed at block " + idx);
            }
            if (blockLen == 0) break;
            writeBytes(out, blockData);
            idx++;
        }
        return out.toByteArray();
    }

    private static void writeHmacBlockStream(ByteArrayOutputStream out, byte[] data, byte[] hmacKey64) {
        long idx = 0L;
        int pos = 0;
        while (pos < data.length) {
            int len = Math.min(KdbxConstants.BLOCK_SIZE, data.length - pos);
            byte[] block = Arrays.copyOfRange(data, pos, pos + len);
            byte[] lenBytes = Bytes.i32LE(len);
            byte[] key = hmacBlockKey(hmacKey64, idx);
            byte[] mac = Bytes.hmacSha256(key, Bytes.i64LE(idx), lenBytes, block);
            Bytes.wipe(key);
            writeBytes(out, mac);
            writeBytes(out, lenBytes);
            writeBytes(out, block);
            pos += len;
            idx++;
        }
        // Final empty terminating block
        byte[] lenBytes = Bytes.i32LE(0);
        byte[] key = hmacBlockKey(hmacKey64, idx);
        byte[] mac = Bytes.hmacSha256(key, Bytes.i64LE(idx), lenBytes);
        Bytes.wipe(key);
        writeBytes(out, mac);
        writeBytes(out, lenBytes);
    }

    private static byte[] readHashedBlockStream(byte[] data, int off) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int pos = off;
        while (pos < data.length) {
            if (pos + 40 > data.length) throw new IOException("Truncated KDBX 3 block");
            pos += 4; // block index
            byte[] storedHash = Arrays.copyOfRange(data, pos, pos + 32); pos += 32;
            int blockLen = Bytes.readI32LE(data, pos); pos += 4;
            if (blockLen == 0) break;
            if (blockLen < 0 || pos + blockLen > data.length) throw new IOException("Corrupt KDBX 3 block len");
            byte[] blockData = Arrays.copyOfRange(data, pos, pos + blockLen); pos += blockLen;
            byte[] actualHash = Bytes.sha256(blockData);
            if (!Bytes.constantTimeEquals(storedHash, actualHash)) {
                throw new IOException("KDBX 3 block hash mismatch");
            }
            writeBytes(out, blockData);
        }
        return out.toByteArray();
    }

    private static void writeHashedBlockStream(ByteArrayOutputStream out, byte[] data) {
        int idx = 0;
        int pos = 0;
        while (pos < data.length) {
            int len = Math.min(KdbxConstants.BLOCK_SIZE, data.length - pos);
            byte[] block = Arrays.copyOfRange(data, pos, pos + len);
            writeBytes(out, Bytes.i32LE(idx++));
            writeBytes(out, Bytes.sha256(block));
            writeBytes(out, Bytes.i32LE(len));
            writeBytes(out, block);
            pos += len;
        }
        writeBytes(out, Bytes.i32LE(idx));
        writeBytes(out, new byte[32]);
        writeBytes(out, Bytes.i32LE(0));
    }

    private static void applyInnerStream(XmlNode root, int streamId, byte[] innerKey, boolean encrypt) {
        ChaCha20 chacha = null;
        Salsa20 salsa = null;
        if (streamId == KdbxConstants.STREAM_CHACHA20) {
            byte[] h = Bytes.sha512(innerKey);
            chacha = new ChaCha20(Arrays.copyOfRange(h, 0, 32), Arrays.copyOfRange(h, 32, 44), 0);
            Bytes.wipe(h);
        } else if (streamId == KdbxConstants.STREAM_SALSA20) {
            byte[] h = Bytes.sha256(innerKey);
            salsa = new Salsa20(h, KdbxConstants.SALSA20_NONCE);
            Bytes.wipe(h);
        } else {
            return;
        }
        transformProtectedValues(root, chacha, salsa, encrypt);
        if (chacha != null) chacha.wipe();
        if (salsa != null) salsa.wipe();
    }

    private static void transformProtectedValues(XmlNode node, ChaCha20 ch, Salsa20 s20, boolean encrypt) {
        if ("Value".equals(node.name) && node.isProtected() && node.children.isEmpty()) {
            if (node.text != null && !node.text.isEmpty()) {
                byte[] in = encrypt ? Bytes.utf8(node.text) : Bytes.fromBase64(node.text);
                byte[] out = ch != null ? ch.process(in) : s20.process(in);
                node.text = encrypt ? Bytes.toBase64(out) : new String(out, StandardCharsets.UTF_8);
                Bytes.wipe(in);
                Bytes.wipe(out);
            }
        }
        for (XmlNode c : node.children) transformProtectedValues(c, ch, s20, encrypt);
    }

    private static void writeHeaderField(ByteArrayOutputStream out, int major, int id, byte[] val) {
        out.write(id & 0xFF);
        writeBytes(out, major >= 4 ? Bytes.i32LE(val.length) : Bytes.u16LE(val.length));
        writeBytes(out, val);
    }

    private static void writeInnerField(ByteArrayOutputStream out, int id, byte[] val) {
        out.write(id & 0xFF);
        writeBytes(out, Bytes.i32LE(val.length));
        writeBytes(out, val);
    }

    private static void writeBytes(ByteArrayOutputStream out, byte[] b) {
        out.write(b, 0, b.length);
    }

    private static byte[] gzip(byte[] raw) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        GZIPOutputStream gz = new GZIPOutputStream(out);
        gz.write(raw);
        gz.finish();
        gz.close();
        return out.toByteArray();
    }

    private static byte[] gunzip(byte[] gzBytes) throws IOException {
        GZIPInputStream gz = new GZIPInputStream(new ByteArrayInputStream(gzBytes));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int r;
        while ((r = gz.read(buf)) >= 0) out.write(buf, 0, r);
        gz.close();
        return out.toByteArray();
    }
}
