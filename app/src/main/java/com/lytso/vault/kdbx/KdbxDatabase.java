/*
 * Copyright 2026 Lytso.
 * Copyright 2019-2026 Jeremy Jamet / Kunzisoft (KeePassDX database feature parity).
 * GPL-3.0-or-later — Part of LytsoVault.
 * Lossless KDBX 3.1/4.x database model backed directly by the original XmlNode tree
 * with full header/binary/custom-icon/history/template/search/sort/security parity.
 */
package com.lytso.vault.kdbx;

import com.lytso.vault.crypto.Bytes;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.TreeSet;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

public final class KdbxDatabase {
    public enum KdfType { AES_KDF, ARGON2D, ARGON2ID }
    public enum SortMode {
        DB_ORDER, TITLE, USERNAME, CREATION_TIME, LAST_MODIFICATION_TIME, LAST_ACCESS_TIME, EXPIRY_TIME
    }

    public static final class RawHeaderField {
        public final int id;
        public final byte[] value;
        public RawHeaderField(int id, byte[] value) {
            this.id = id;
            this.value = value == null ? new byte[0] : Arrays.copyOf(value, value.length);
        }
    }

    public static final class InnerBinary {
        public final int flags;
        public final byte[] data;
        public InnerBinary(int flags, byte[] data) {
            this.flags = flags;
            this.data = data == null ? new byte[0] : data;
        }
        public boolean isProtected() {
            return (flags & 0x01) != 0;
        }
    }

    public static final class CustomIcon {
        public final String uuid;
        public final String name;
        public final byte[] data;
        public CustomIcon(String uuid, String name, byte[] data) {
            this.uuid = uuid;
            this.name = name == null ? "" : name;
            this.data = data == null ? new byte[0] : data;
        }
    }

    public static final class AttachmentRef {
        public final String key;
        public final int refIndex;
        public final int sizeBytes;
        public AttachmentRef(String key, int refIndex, int sizeBytes) {
            this.key = key;
            this.refIndex = refIndex;
            this.sizeBytes = sizeBytes;
        }
    }

    public static final class SearchParameters {
        public String query = "";
        public boolean caseSensitive = false;
        public boolean isRegex = false;
        public boolean searchInTitles = true;
        public boolean searchInUsernames = true;
        public boolean searchInPasswords = false;
        public boolean searchInUrls = true;
        public boolean searchInNotes = true;
        public boolean searchInOtp = false;
        public boolean searchInOther = true;
        public boolean searchInUuids = false;
        public boolean searchInTags = true;
        public boolean searchInExpired = true;
        public boolean searchInCurrentGroup = false;
        public boolean searchInSearchableGroup = true;
        public boolean searchInRecycleBin = false;
        public boolean searchInTemplates = false;
        public String filterTag = "";

        public SearchParameters copy() {
            SearchParameters p = new SearchParameters();
            p.query = query;
            p.caseSensitive = caseSensitive;
            p.isRegex = isRegex;
            p.searchInTitles = searchInTitles;
            p.searchInUsernames = searchInUsernames;
            p.searchInPasswords = searchInPasswords;
            p.searchInUrls = searchInUrls;
            p.searchInNotes = searchInNotes;
            p.searchInOtp = searchInOtp;
            p.searchInOther = searchInOther;
            p.searchInUuids = searchInUuids;
            p.searchInTags = searchInTags;
            p.searchInExpired = searchInExpired;
            p.searchInCurrentGroup = searchInCurrentGroup;
            p.searchInSearchableGroup = searchInSearchableGroup;
            p.searchInRecycleBin = searchInRecycleBin;
            p.searchInTemplates = searchInTemplates;
            p.filterTag = filterTag;
            return p;
        }
    }

    public static final class SortOptions {
        public SortMode mode = SortMode.TITLE;
        public boolean ascending = true;
        public boolean groupsBefore = true;
        public boolean recycleBinBottom = true;
    }

    public static final class BenchmarkResult {
        public final KdfType kdfType;
        public final long rounds;
        public final long memoryBytes;
        public final int parallelism;
        public final long elapsedMs;
        public BenchmarkResult(KdfType kdfType, long rounds, long memoryBytes, int parallelism, long elapsedMs) {
            this.kdfType = kdfType;
            this.rounds = rounds;
            this.memoryBytes = memoryBytes;
            this.parallelism = parallelism;
            this.elapsedMs = elapsedMs;
        }
    }

    public int version = KdbxConstants.VERSION_4_1;
    public byte[] cipherId = Arrays.copyOf(KdbxConstants.CIPHER_AES, 16);
    public int compressionFlags = 1; // GZIP
    public int innerStreamId = KdbxConstants.STREAM_CHACHA20;
    public byte[] transformSeed; // KDBX 3.1
    public long transformRounds = 60000L; // KDBX 3.1
    public VariantDictionary kdfParameters; // KDBX 4.x
    public byte[] publicCustomData; // KDBX 4.x optional
    public byte[] comment; // optional

    public final List<RawHeaderField> unknownOuterHeaders = new ArrayList<RawHeaderField>();
    public final List<RawHeaderField> unknownInnerHeaders = new ArrayList<RawHeaderField>();
    public final List<InnerBinary> innerBinaries = new ArrayList<InnerBinary>();
    public XmlNode rootNode;
    public boolean dirty = false;

    public boolean isKdbx4() {
        return (version >>> 16) >= 4;
    }

    public String versionLabel() {
        return (version >>> 16) + "." + (version & 0xFFFF);
    }

    public String cipherLabel() {
        if (Arrays.equals(cipherId, KdbxConstants.CIPHER_CHACHA20)) return "ChaCha20";
        if (Arrays.equals(cipherId, KdbxConstants.CIPHER_TWOFISH)) return "Twofish-256";
        return "AES-256-CBC";
    }

    public void setCipher(byte[] newCipherId) {
        if (newCipherId == null || newCipherId.length != 16) return;
        this.cipherId = Arrays.copyOf(newCipherId, 16);
        dirty = true;
    }

    public KdfType getKdfType() {
        if (!isKdbx4() || kdfParameters == null) return KdfType.AES_KDF;
        byte[] uuid = kdfParameters.getBytes("$UUID");
        if (uuid != null && Arrays.equals(uuid, KdbxConstants.KDF_ARGON2ID)) return KdfType.ARGON2ID;
        if (uuid != null && Arrays.equals(uuid, KdbxConstants.KDF_ARGON2D)) return KdfType.ARGON2D;
        return KdfType.AES_KDF;
    }

    public String kdfLabel() {
        KdfType t = getKdfType();
        if (t == KdfType.ARGON2ID) return "Argon2id";
        if (t == KdfType.ARGON2D) return "Argon2d";
        return "AES-KDF";
    }

    public long getKdfRounds() {
        if (!isKdbx4() || kdfParameters == null) return Math.max(1L, transformRounds);
        if (getKdfType() == KdfType.AES_KDF) return Math.max(1L, kdfParameters.getLong("R", 60000L));
        return Math.max(1L, kdfParameters.getLong("I", 3L));
    }

    public long getKdfMemoryBytes() {
        if (!isKdbx4() || kdfParameters == null || getKdfType() == KdfType.AES_KDF) return 0L;
        return Math.max(8L * 1024L, kdfParameters.getLong("M", 16L * 1024L * 1024L));
    }

    public int getKdfParallelism() {
        if (!isKdbx4() || kdfParameters == null || getKdfType() == KdfType.AES_KDF) return 1;
        return Math.max(1, kdfParameters.getInt("P", 2));
    }

    public void setKdfType(KdfType type) {
        if (type != KdfType.AES_KDF && !isKdbx4()) {
            upgradeToKdbx41();
        }
        SecureRandom rng = new SecureRandom();
        byte[] salt = new byte[32];
        rng.nextBytes(salt);
        if (!isKdbx4()) {
            transformSeed = salt;
            if (transformRounds < 1L) transformRounds = 60000L;
            dirty = true;
            return;
        }
        VariantDictionary vd = new VariantDictionary();
        if (type == KdfType.AES_KDF) {
            vd.putBytes("$UUID", KdbxConstants.KDF_AES_KDBX4);
            vd.putBytes("S", salt);
            vd.putUInt64("R", 60000L);
        } else {
            vd.putBytes("$UUID", type == KdfType.ARGON2ID ? KdbxConstants.KDF_ARGON2ID : KdbxConstants.KDF_ARGON2D);
            vd.putBytes("S", salt);
            vd.putUInt32("P", 2);
            vd.putUInt64("M", 32L * 1024L * 1024L);
            vd.putUInt64("I", 3L);
            vd.putUInt32("V", 0x13);
        }
        kdfParameters = vd;
        dirty = true;
    }

    public void setKdfRounds(long rounds) {
        long r = Math.max(1L, rounds);
        if (!isKdbx4()) {
            transformRounds = r;
        } else if (kdfParameters != null) {
            if (getKdfType() == KdfType.AES_KDF) kdfParameters.putUInt64("R", r);
            else kdfParameters.putUInt64("I", r);
        }
        dirty = true;
    }

    public void setKdfMemoryBytes(long memBytes) {
        if (!isKdbx4() || kdfParameters == null || getKdfType() == KdfType.AES_KDF) return;
        long clamped = Math.max(8L * 1024L, Math.min(1024L * 1024L * 1024L, memBytes));
        kdfParameters.putUInt64("M", clamped);
        dirty = true;
    }

    public void setKdfParallelism(int parallelism) {
        if (!isKdbx4() || kdfParameters == null || getKdfType() == KdfType.AES_KDF) return;
        int clamped = Math.max(1, Math.min(16, parallelism));
        kdfParameters.putUInt32("P", clamped);
        dirty = true;
    }

    public void regenerateKdfSalt() {
        byte[] salt = new byte[32];
        new SecureRandom().nextBytes(salt);
        if (!isKdbx4()) {
            transformSeed = salt;
        } else if (kdfParameters != null) {
            kdfParameters.putBytes("S", salt);
        }
        dirty = true;
    }

    public void upgradeToKdbx41() {
        if (isKdbx4() && version >= KdbxConstants.VERSION_4_1) return;
        boolean wasKdbx3 = !isKdbx4();
        version = KdbxConstants.VERSION_4_1;
        innerStreamId = KdbxConstants.STREAM_CHACHA20;
        if (kdfParameters == null) {
            byte[] salt = transformSeed != null && transformSeed.length == 32 ? Arrays.copyOf(transformSeed, 32) : new byte[32];
            if (transformSeed == null) new SecureRandom().nextBytes(salt);
            kdfParameters = new VariantDictionary();
            kdfParameters.putBytes("$UUID", KdbxConstants.KDF_AES_KDBX4);
            kdfParameters.putBytes("S", salt);
            kdfParameters.putUInt64("R", Math.max(1L, transformRounds));
        }
        if (wasKdbx3) {
            // Migrate Meta/Binaries into InnerHeader binaries
            XmlNode meta = getMeta();
            XmlNode bins = meta.child("Binaries");
            if (bins != null) {
                Map<String, Integer> remap = new HashMap<String, Integer>();
                for (XmlNode b : bins.childrenNamed("Binary")) {
                    String id = b.attr("ID");
                    if (id == null) continue;
                    byte[] raw = Bytes.fromBase64(b.text == null ? "" : b.text.trim());
                    if ("True".equalsIgnoreCase(b.attr("Compressed"))) {
                        try { raw = gunzip(raw); } catch (Throwable ignored) {}
                    }
                    int idx = innerBinaries.size();
                    innerBinaries.add(new InnerBinary(0, raw));
                    remap.put(id, idx);
                }
                remapBinaryRefsRec(getRootGroup(), remap);
                meta.removeChild(bins);
            }
            // Convert ISO-8601 timestamps to KDBX4 Base64 LE seconds
            convertTimestampsRec(rootNode);
        }
        dirty = true;
    }

    private void convertTimestampsRec(XmlNode node) {
        if ("Times".equals(node.name)) {
            for (XmlNode c : node.children) {
                if ("Expires".equals(c.name) || "UsageCount".equals(c.name)) continue;
                long ms = parseTime(c.text);
                if (ms > 0) c.text = formatTime(ms);
            }
        }
        for (XmlNode c : node.children) convertTimestampsRec(c);
    }

    public BenchmarkResult benchmarkKdf(long targetMs) throws IOException {
        KdfType t = getKdfType();
        int procs = Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors()));
        byte[] dummy = new byte[32];
        byte[] salt = new byte[32];
        new SecureRandom().nextBytes(salt);
        if (t == KdfType.AES_KDF) {
            long probeRounds = 20000L;
            KdbxDatabase tmp = new KdbxDatabase();
            tmp.version = isKdbx4() ? version : KdbxConstants.VERSION_3_1;
            tmp.transformSeed = salt;
            tmp.transformRounds = probeRounds;
            if (isKdbx4()) {
                tmp.kdfParameters = new VariantDictionary();
                tmp.kdfParameters.putBytes("$UUID", KdbxConstants.KDF_AES_KDBX4);
                tmp.kdfParameters.putBytes("S", salt);
                tmp.kdfParameters.putUInt64("R", probeRounds);
            }
            long t0 = System.nanoTime();
            KdbxCodec.deriveTransformedKey(tmp, dummy);
            long dtMs = Math.max(1L, (System.nanoTime() - t0) / 1_000_000L);
            long estRounds = Math.max(60000L, Math.min(5_000_000L, (probeRounds * targetMs) / dtMs));
            return new BenchmarkResult(t, estRounds, 0L, 1, dtMs);
        } else {
            long mem = 32L * 1024L * 1024L;
            KdbxDatabase tmp = new KdbxDatabase();
            tmp.version = KdbxConstants.VERSION_4_1;
            tmp.kdfParameters = new VariantDictionary();
            tmp.kdfParameters.putBytes("$UUID", t == KdfType.ARGON2ID ? KdbxConstants.KDF_ARGON2ID : KdbxConstants.KDF_ARGON2D);
            tmp.kdfParameters.putBytes("S", salt);
            tmp.kdfParameters.putUInt32("P", procs);
            tmp.kdfParameters.putUInt64("M", mem);
            tmp.kdfParameters.putUInt64("I", 1L);
            tmp.kdfParameters.putUInt32("V", 0x13);
            long t0 = System.nanoTime();
            KdbxCodec.deriveTransformedKey(tmp, dummy);
            long dtMs = Math.max(1L, (System.nanoTime() - t0) / 1_000_000L);
            long iters = Math.max(2L, Math.min(10L, Math.round((double) targetMs / dtMs)));
            return new BenchmarkResult(t, iters, mem, procs, dtMs);
        }
    }

    public XmlNode getMeta() {
        return rootNode.getOrCreateChild("Meta");
    }

    public XmlNode getRootGroup() {
        XmlNode root = rootNode.getOrCreateChild("Root");
        return root.getOrCreateChild("Group");
    }

    public XmlNode getDeletedObjects() {
        XmlNode root = rootNode.getOrCreateChild("Root");
        return root.getOrCreateChild("DeletedObjects");
    }

    public String getDatabaseName() { return getMeta().childText("DatabaseName", "LytsoVault"); }
    public void setDatabaseName(String name) {
        getMeta().setChildText("DatabaseName", name == null ? "" : name.trim());
        getMeta().setChildText("DatabaseNameChanged", formatTime(System.currentTimeMillis()));
        dirty = true;
    }

    public String getDatabaseDescription() { return getMeta().childText("DatabaseDescription", ""); }
    public void setDatabaseDescription(String desc) {
        getMeta().setChildText("DatabaseDescription", desc == null ? "" : desc);
        getMeta().setChildText("DatabaseDescriptionChanged", formatTime(System.currentTimeMillis()));
        dirty = true;
    }

    public String getDefaultUsername() { return getMeta().childText("DefaultUserName", ""); }
    public void setDefaultUsername(String user) {
        getMeta().setChildText("DefaultUserName", user == null ? "" : user);
        getMeta().setChildText("DefaultUserNameChanged", formatTime(System.currentTimeMillis()));
        dirty = true;
    }

    public String getColorHex() { return getMeta().childText("Color", ""); }
    public void setColorHex(String hex) {
        getMeta().setChildText("Color", hex == null ? "" : hex);
        dirty = true;
    }

    public boolean isCompressed() { return compressionFlags == 1; }
    public void setCompressed(boolean on) {
        compressionFlags = on ? 1 : 0;
        dirty = true;
    }

    public boolean isRecycleBinEnabled() {
        return "True".equalsIgnoreCase(getMeta().childText("RecycleBinEnabled", "True"));
    }
    public void setRecycleBinEnabled(boolean on) {
        getMeta().setChildText("RecycleBinEnabled", on ? "True" : "False");
        getMeta().setChildText("RecycleBinChanged", formatTime(System.currentTimeMillis()));
        dirty = true;
    }

    public String getRecycleBinUuidRaw() { return getMeta().childText("RecycleBinUUID", ""); }
    public String getRecycleBinUuid() {
        if (!isRecycleBinEnabled()) return null;
        String id = getRecycleBinUuidRaw();
        return id.isEmpty() ? null : id;
    }
    public void setRecycleBinUuid(String uuidB64) {
        getMeta().setChildText("RecycleBinUUID", uuidB64 == null ? "" : uuidB64);
        getMeta().setChildText("RecycleBinChanged", formatTime(System.currentTimeMillis()));
        dirty = true;
    }

    public boolean isTemplatesEnabled() {
        String id = getMeta().childText("EntryTemplatesGroup", "");
        return !id.isEmpty() && !isZeroUuid(id);
    }
    public String getTemplatesGroupUuid() {
        String id = getMeta().childText("EntryTemplatesGroup", "");
        return (id.isEmpty() || isZeroUuid(id)) ? null : id;
    }
    public void setTemplatesGroupUuid(String uuidB64) {
        getMeta().setChildText("EntryTemplatesGroup", uuidB64 == null ? "" : uuidB64);
        getMeta().setChildText("EntryTemplatesGroupChanged", formatTime(System.currentTimeMillis()));
        dirty = true;
    }

    public int getHistoryMaxItems() {
        try { return Integer.parseInt(getMeta().childText("HistoryMaxItems", "10")); }
        catch (Throwable e) { return 10; }
    }
    public void setHistoryMaxItems(int maxItems) {
        getMeta().setChildText("HistoryMaxItems", String.valueOf(Math.max(-1, maxItems)));
        dirty = true;
    }

    public long getHistoryMaxSizeBytes() {
        try { return Long.parseLong(getMeta().childText("HistoryMaxSize", "6291456")); }
        catch (Throwable e) { return 6291456L; }
    }
    public void setHistoryMaxSizeBytes(long bytes) {
        getMeta().setChildText("HistoryMaxSize", String.valueOf(Math.max(-1L, bytes)));
        dirty = true;
    }

    public int getMasterKeyChangeRec() {
        try { return Integer.parseInt(getMeta().childText("MasterKeyChangeRec", "-1")); }
        catch (Throwable e) { return -1; }
    }
    public int getMasterKeyChangeForce() {
        try { return Integer.parseInt(getMeta().childText("MasterKeyChangeForce", "-1")); }
        catch (Throwable e) { return -1; }
    }
    public boolean isMasterKeyChangeForceOnce() {
        return "True".equalsIgnoreCase(getMeta().childText("MasterKeyChangeForceOnce", "False"));
    }
    public void markMasterKeyChangedNow() {
        getMeta().setChildText("MasterKeyChanged", formatTime(System.currentTimeMillis()));
        getMeta().setChildText("MasterKeyChangeForceOnce", "False");
        dirty = true;
    }

    public static boolean isZeroUuid(String b64) {
        if (b64 == null || b64.isEmpty()) return true;
        byte[] b = Bytes.fromBase64(b64);
        if (b.length == 0) return true;
        for (byte x : b) if (x != 0) return false;
        return true;
    }

    // ---------- Custom Icons (Meta/CustomIcons/Icon) ----------
    public List<CustomIcon> getCustomIcons() {
        List<CustomIcon> out = new ArrayList<CustomIcon>();
        XmlNode ci = getMeta().child("CustomIcons");
        if (ci == null) return out;
        for (XmlNode ic : ci.childrenNamed("Icon")) {
            String uuid = ic.childText("UUID", "");
            String name = ic.childText("Name", "");
            byte[] data = Bytes.fromBase64(ic.childText("Data", ""));
            if (!uuid.isEmpty() && data.length > 0) out.add(new CustomIcon(uuid, name, data));
        }
        return out;
    }

    public byte[] getCustomIconBytes(String uuidB64) {
        if (uuidB64 == null || uuidB64.isEmpty() || isZeroUuid(uuidB64)) return null;
        XmlNode ci = getMeta().child("CustomIcons");
        if (ci == null) return null;
        for (XmlNode ic : ci.childrenNamed("Icon")) {
            if (uuidB64.equals(ic.childText("UUID", ""))) {
                byte[] data = Bytes.fromBase64(ic.childText("Data", ""));
                return data.length > 0 ? data : null;
            }
        }
        return null;
    }

    public String addCustomIcon(byte[] pngBytes, String name) {
        if (pngBytes == null || pngBytes.length == 0) return "";
        XmlNode ci = getMeta().getOrCreateChild("CustomIcons");
        // Reuse existing UUID if identical PNG bytes are already stored in Meta/CustomIcons
        for (XmlNode existing : ci.childrenNamed("Icon")) {
            String exUuid = existing.childText("UUID", "");
            if (exUuid.isEmpty()) continue;
            byte[] exData = Bytes.fromBase64(existing.childText("Data", ""));
            if (Arrays.equals(exData, pngBytes)) {
                return exUuid;
            }
        }
        String uuid = newUuidBase64();
        XmlNode ic = new XmlNode("Icon");
        ic.setChildText("UUID", uuid);
        ic.setChildText("Data", Bytes.toBase64(pngBytes));
        if (name != null && !name.isEmpty()) ic.setChildText("Name", name);
        ic.setChildText("LastModificationTime", formatTime(System.currentTimeMillis()));
        ci.children.add(ic);
        dirty = true;
        return uuid;
    }

    public void deleteCustomIcon(String uuidB64) {
        XmlNode ci = getMeta().child("CustomIcons");
        if (ci == null) return;
        for (int i = ci.children.size() - 1; i >= 0; i--) {
            XmlNode ic = ci.children.get(i);
            if ("Icon".equals(ic.name) && uuidB64.equals(ic.childText("UUID", ""))) {
                ci.children.remove(i);
            }
        }
        dirty = true;
    }

    // ---------- Binary Attachments (KDBX 4 InnerHeader + KDBX 3 Meta/Binaries) ----------
    public List<AttachmentRef> getEntryAttachments(XmlNode entry) {
        List<AttachmentRef> out = new ArrayList<AttachmentRef>();
        for (XmlNode b : entry.childrenNamed("Binary")) {
            String key = b.childText("Key", "");
            XmlNode v = b.child("Value");
            if (v == null) continue;
            String ref = v.attr("Ref");
            int idx = -1;
            int size = 0;
            if (ref != null) {
                try { idx = Integer.parseInt(ref.trim()); } catch (Throwable ignored) {}
                byte[] data = getBinaryBytesByRef(idx);
                if (data != null) size = data.length;
            } else if (v.text != null && !v.text.isEmpty()) {
                byte[] data = Bytes.fromBase64(v.text.trim());
                size = data.length;
            }
            out.add(new AttachmentRef(key, idx, size));
        }
        return out;
    }

    public byte[] getAttachmentBytes(XmlNode entry, String key) {
        for (XmlNode b : entry.childrenNamed("Binary")) {
            if (!key.equals(b.childText("Key", ""))) continue;
            XmlNode v = b.child("Value");
            if (v == null) return null;
            String ref = v.attr("Ref");
            if (ref != null) {
                try { return getBinaryBytesByRef(Integer.parseInt(ref.trim())); }
                catch (Throwable e) { return null; }
            }
            if (v.text != null && !v.text.isEmpty()) {
                byte[] raw = Bytes.fromBase64(v.text.trim());
                if ("True".equalsIgnoreCase(v.attr("Compressed"))) {
                    try { return gunzip(raw); } catch (Throwable ignored) {}
                }
                return raw;
            }
        }
        return null;
    }

    private byte[] getBinaryBytesByRef(int refIdx) {
        if (refIdx < 0) return null;
        if (isKdbx4()) {
            if (refIdx >= innerBinaries.size()) return null;
            return innerBinaries.get(refIdx).data;
        }
        XmlNode bins = getMeta().child("Binaries");
        if (bins == null) return null;
        String id = String.valueOf(refIdx);
        for (XmlNode b : bins.childrenNamed("Binary")) {
            if (id.equals(b.attr("ID"))) {
                byte[] raw = Bytes.fromBase64(b.text == null ? "" : b.text.trim());
                if ("True".equalsIgnoreCase(b.attr("Compressed"))) {
                    try { return gunzip(raw); } catch (Throwable ignored) {}
                }
                return raw;
            }
        }
        return null;
    }

    public void addAttachment(XmlNode entry, String name, byte[] data, boolean isProtected) {
        removeAttachment(entry, name);
        int idx;
        if (isKdbx4()) {
            idx = innerBinaries.size();
            innerBinaries.add(new InnerBinary(isProtected ? 1 : 0, Arrays.copyOf(data, data.length)));
        } else {
            XmlNode bins = getMeta().getOrCreateChild("Binaries");
            idx = 0;
            for (XmlNode b : bins.childrenNamed("Binary")) {
                try { idx = Math.max(idx, Integer.parseInt(b.attr("ID")) + 1); } catch (Throwable ignored) {}
            }
            XmlNode binNode = new XmlNode("Binary");
            binNode.attrs.put("ID", String.valueOf(idx));
            try {
                byte[] gz = gzip(data);
                binNode.attrs.put("Compressed", "True");
                binNode.text = Bytes.toBase64(gz);
            } catch (Throwable e) {
                binNode.text = Bytes.toBase64(data);
            }
            bins.children.add(binNode);
        }
        XmlNode b = new XmlNode("Binary");
        b.setChildText("Key", name);
        XmlNode v = new XmlNode("Value");
        v.attrs.put("Ref", String.valueOf(idx));
        b.children.add(v);
        int histIdx = -1;
        for (int i = 0; i < entry.children.size(); i++) {
            if ("History".equals(entry.children.get(i).name)) { histIdx = i; break; }
        }
        if (histIdx >= 0) entry.children.add(histIdx, b);
        else entry.children.add(b);
        setTimeNow(entry, "LastModificationTime");
        dirty = true;
    }

    public void removeAttachment(XmlNode entry, String name) {
        for (int i = entry.children.size() - 1; i >= 0; i--) {
            XmlNode c = entry.children.get(i);
            if ("Binary".equals(c.name) && name.equals(c.childText("Key", ""))) {
                entry.children.remove(i);
                dirty = true;
            }
        }
    }

    public int removeUnlinkedBinaries() {
        Set<String> used = new HashSet<String>();
        collectUsedBinaryRefs(getRootGroup(), used);
        int removed = 0;
        if (isKdbx4()) {
            List<InnerBinary> kept = new ArrayList<InnerBinary>();
            Map<String, Integer> remap = new HashMap<String, Integer>();
            for (int i = 0; i < innerBinaries.size(); i++) {
                String k = String.valueOf(i);
                if (used.contains(k)) {
                    remap.put(k, kept.size());
                    kept.add(innerBinaries.get(i));
                } else {
                    removed++;
                }
            }
            innerBinaries.clear();
            innerBinaries.addAll(kept);
            remapBinaryRefsRec(getRootGroup(), remap);
        } else {
            XmlNode bins = getMeta().child("Binaries");
            if (bins != null) {
                for (int i = bins.children.size() - 1; i >= 0; i--) {
                    XmlNode b = bins.children.get(i);
                    if (!"Binary".equals(b.name)) continue;
                    String id = b.attr("ID");
                    if (id == null || !used.contains(id)) {
                        bins.children.remove(i);
                        removed++;
                    }
                }
            }
        }
        if (removed > 0) dirty = true;
        return removed;
    }

    private static void collectUsedBinaryRefs(XmlNode node, Set<String> used) {
        if ("Binary".equals(node.name)) {
            XmlNode v = node.child("Value");
            if (v != null && v.attr("Ref") != null) used.add(v.attr("Ref").trim());
        }
        for (XmlNode c : node.children) collectUsedBinaryRefs(c, used);
    }

    private static void remapBinaryRefsRec(XmlNode node, Map<String, Integer> remap) {
        if ("Binary".equals(node.name)) {
            XmlNode v = node.child("Value");
            if (v != null && v.attr("Ref") != null) {
                Integer next = remap.get(v.attr("Ref").trim());
                if (next != null) v.attrs.put("Ref", String.valueOf(next));
            }
        }
        for (XmlNode c : node.children) remapBinaryRefsRec(c, remap);
    }

    // ---------- Tree Navigation, Tags, Templates ----------
    public XmlNode findGroupByUuid(String uuidBase64) {
        if (uuidBase64 == null || uuidBase64.isEmpty()) return null;
        return findGroupRec(getRootGroup(), uuidBase64);
    }

    private static XmlNode findGroupRec(XmlNode group, String uuid) {
        if (uuid.equals(group.childText("UUID", ""))) return group;
        for (XmlNode g : group.childrenNamed("Group")) {
            XmlNode hit = findGroupRec(g, uuid);
            if (hit != null) return hit;
        }
        return null;
    }

    public XmlNode findEntryByUuid(String uuidBase64) {
        if (uuidBase64 == null || uuidBase64.isEmpty()) return null;
        return findEntryRec(getRootGroup(), uuidBase64);
    }

    private static XmlNode findEntryRec(XmlNode group, String uuid) {
        for (XmlNode e : group.childrenNamed("Entry")) {
            if (uuid.equals(e.childText("UUID", ""))) return e;
        }
        for (XmlNode g : group.childrenNamed("Group")) {
            XmlNode hit = findEntryRec(g, uuid);
            if (hit != null) return hit;
        }
        return null;
    }

    public XmlNode findParentOfEntry(XmlNode targetEntry) {
        return findParentOfEntryRec(getRootGroup(), targetEntry);
    }

    private static XmlNode findParentOfEntryRec(XmlNode group, XmlNode target) {
        for (XmlNode e : group.childrenNamed("Entry")) {
            if (e == target) return group;
        }
        for (XmlNode g : group.childrenNamed("Group")) {
            XmlNode hit = findParentOfEntryRec(g, target);
            if (hit != null) return hit;
        }
        return null;
    }

    public XmlNode findParentOfGroup(XmlNode targetGroup) {
        return findParentOfGroupRec(getRootGroup(), targetGroup);
    }

    private static XmlNode findParentOfGroupRec(XmlNode group, XmlNode target) {
        for (XmlNode g : group.childrenNamed("Group")) {
            if (g == target) return group;
            XmlNode hit = findParentOfGroupRec(g, target);
            if (hit != null) return hit;
        }
        return null;
    }

    public List<XmlNode> getAllGroups() {
        List<XmlNode> out = new ArrayList<XmlNode>();
        collectGroups(getRootGroup(), out);
        return out;
    }

    private static void collectGroups(XmlNode g, List<XmlNode> out) {
        out.add(g);
        for (XmlNode sub : g.childrenNamed("Group")) collectGroups(sub, out);
    }

    public List<String> getGroupPath(XmlNode target) {
        List<String> path = new ArrayList<String>();
        buildGroupPath(getRootGroup(), target, path);
        return path;
    }

    private static boolean buildGroupPath(XmlNode cur, XmlNode target, List<String> out) {
        out.add(cur.childText("Name", "Group"));
        if (cur == target) return true;
        for (XmlNode sub : cur.childrenNamed("Group")) {
            if (buildGroupPath(sub, target, out)) return true;
        }
        out.remove(out.size() - 1);
        return false;
    }

    public boolean isInRecycleBin(XmlNode node) {
        String rId = getRecycleBinUuid();
        if (rId == null) return false;
        XmlNode rb = findGroupByUuid(rId);
        if (rb == null) return false;
        return rb == node || containsNodeRec(rb, node);
    }

    private static boolean containsNodeRec(XmlNode parent, XmlNode target) {
        for (XmlNode c : parent.children) {
            if (c == target) return true;
            if (("Group".equals(c.name)) && containsNodeRec(c, target)) return true;
        }
        return false;
    }

    public int countEntries() {
        return countEntriesRec(getRootGroup());
    }

    public static int countEntriesRec(XmlNode g) {
        int c = g.childrenNamed("Entry").size();
        for (XmlNode sub : g.childrenNamed("Group")) c += countEntriesRec(sub);
        return c;
    }

    public static int countSubgroupsRec(XmlNode g) {
        int c = 0;
        for (XmlNode sub : g.childrenNamed("Group")) {
            c += 1 + countSubgroupsRec(sub);
        }
        return c;
    }

    public boolean resolveEffectiveGroupBool(XmlNode group, String tag, boolean fallback) {
        XmlNode cur = group;
        int guard = 0;
        while (cur != null && guard++ < 64) {
            String raw = cur.childText(tag, "null");
            if ("True".equalsIgnoreCase(raw)) return true;
            if ("False".equalsIgnoreCase(raw)) return false;
            if (cur == getRootGroup()) break;
            cur = findParentOfGroup(cur);
        }
        return fallback;
    }

    public List<String> getAllTags() {
        Set<String> tags = new TreeSet<String>(String.CASE_INSENSITIVE_ORDER);
        collectTagsRec(getRootGroup(), tags);
        return new ArrayList<String>(tags);
    }

    private static void collectTagsRec(XmlNode g, Set<String> out) {
        addTagsFromNode(g, out);
        for (XmlNode e : g.childrenNamed("Entry")) addTagsFromNode(e, out);
        for (XmlNode sub : g.childrenNamed("Group")) collectTagsRec(sub, out);
    }

    private static void addTagsFromNode(XmlNode n, Set<String> out) {
        String raw = n.childText("Tags", "");
        if (raw.isEmpty()) return;
        for (String t : raw.split("[,;]")) {
            String trimmed = t.trim();
            if (!trimmed.isEmpty()) out.add(trimmed);
        }
    }

    public List<XmlNode> getTemplates() {
        String tplId = getTemplatesGroupUuid();
        if (tplId == null) return new ArrayList<XmlNode>();
        XmlNode g = findGroupByUuid(tplId);
        return g == null ? new ArrayList<XmlNode>() : g.childrenNamed("Entry");
    }

    public XmlNode createEntryFromTemplate(XmlNode parentGroup, XmlNode templateEntry) {
        XmlNode copy = templateEntry.deepCopy();
        copy.setChildText("UUID", newUuidBase64());
        copy.removeChildrenNamed("History");
        String now = formatTime(System.currentTimeMillis());
        XmlNode times = copy.getOrCreateChild("Times");
        times.setChildText("CreationTime", now);
        times.setChildText("LastModificationTime", now);
        times.setChildText("LastAccessTime", now);
        times.setChildText("UsageCount", "0");
        parentGroup.children.add(copy);
        dirty = true;
        return copy;
    }

    public XmlNode ensureTemplatesGroup() {
        String existing = getTemplatesGroupUuid();
        XmlNode g = existing != null ? findGroupByUuid(existing) : null;
        if (g == null) {
            g = createGroup(getRootGroup(), "Templates");
            g.setChildText("IconID", "57");
            setTemplatesGroupUuid(g.childText("UUID", ""));
        }
        return g;
    }

    public XmlNode ensureRecycleBinGroup() {
        String existing = getRecycleBinUuidRaw();
        XmlNode g = existing != null && !existing.isEmpty() ? findGroupByUuid(existing) : null;
        if (g == null) {
            g = createGroup(getRootGroup(), "Recycle Bin");
            g.setChildText("IconID", "43");
            setRecycleBinUuid(g.childText("UUID", ""));
        }
        setRecycleBinEnabled(true);
        return g;
    }

    // ---------- Expiration ----------
    public boolean isExpired(XmlNode node) {
        XmlNode times = node.child("Times");
        if (times == null) return false;
        if (!"True".equalsIgnoreCase(times.childText("Expires", "False"))) return false;
        long exp = parseTime(times.childText("ExpiryTime", ""));
        return exp > 0 && exp <= System.currentTimeMillis();
    }

    // ---------- Full Search & Sort ----------
    public List<XmlNode> searchEntries(String query) {
        SearchParameters p = new SearchParameters();
        p.query = query == null ? "" : query;
        return searchEntries(p, null);
    }

    public List<XmlNode> searchEntries(SearchParameters params, XmlNode currentGroup) {
        List<XmlNode> out = new ArrayList<XmlNode>();
        if (params == null) return out;
        String q = params.query == null ? "" : params.query.trim();
        String tagFilter = params.filterTag == null ? "" : params.filterTag.trim().toLowerCase(Locale.US);
        if (q.isEmpty() && tagFilter.isEmpty()) return out;

        Pattern regex = null;
        if (params.isRegex && !q.isEmpty()) {
            try {
                int flags = params.caseSensitive ? 0 : Pattern.CASE_INSENSITIVE;
                regex = Pattern.compile(q, flags);
            } catch (Throwable ignored) {
                return out;
            }
        }
        String recycleId = getRecycleBinUuid();
        String tplId = getTemplatesGroupUuid();
        XmlNode start = (params.searchInCurrentGroup && currentGroup != null) ? currentGroup : getRootGroup();
        searchRec(start, params, q, tagFilter, regex, recycleId, tplId, out);
        return out;
    }

    private void searchRec(XmlNode group, SearchParameters p, String q, String tagFilter,
                           Pattern regex, String recycleId, String tplId, List<XmlNode> out) {
        String gUuid = group.childText("UUID", "");
        if (!p.searchInRecycleBin && recycleId != null && recycleId.equals(gUuid)) return;
        if (!p.searchInTemplates && tplId != null && tplId.equals(gUuid)) return;
        if (p.searchInSearchableGroup && "False".equalsIgnoreCase(group.childText("EnableSearching", ""))) return;

        for (XmlNode e : group.childrenNamed("Entry")) {
            if (!p.searchInExpired && isExpired(e)) continue;
            if (!tagFilter.isEmpty()) {
                String tags = e.childText("Tags", "").toLowerCase(Locale.US);
                if (!tags.contains(tagFilter)) continue;
            }
            if (q.isEmpty() || matches(e, p, q, regex)) out.add(e);
        }
        for (XmlNode sub : group.childrenNamed("Group")) {
            searchRec(sub, p, q, tagFilter, regex, recycleId, tplId, out);
        }
    }

    private static boolean matches(XmlNode entry, SearchParameters p, String q, Pattern regex) {
        if (p.searchInTitles && hit(getEntryString(entry, "Title"), q, p.caseSensitive, regex)) return true;
        if (p.searchInUsernames && hit(getEntryString(entry, "UserName"), q, p.caseSensitive, regex)) return true;
        if (p.searchInPasswords && hit(getEntryString(entry, "Password"), q, p.caseSensitive, regex)) return true;
        if (p.searchInUrls && hit(getEntryString(entry, "URL"), q, p.caseSensitive, regex)) return true;
        if (p.searchInNotes && hit(getEntryString(entry, "Notes"), q, p.caseSensitive, regex)) return true;
        if (p.searchInTags && hit(entry.childText("Tags", ""), q, p.caseSensitive, regex)) return true;
        if (p.searchInUuids && hit(entry.childText("UUID", ""), q, p.caseSensitive, regex)) return true;
        if (p.searchInOtp || p.searchInOther) {
            for (XmlNode s : entry.childrenNamed("String")) {
                String k = s.childText("Key", "");
                if ("Title".equals(k) || "UserName".equals(k) || "Password".equals(k)
                        || "URL".equals(k) || "Notes".equals(k)) continue;
                boolean isOtp = "otp".equals(k) || "TOTP Seed".equals(k) || k.startsWith("TimeOtp-") || k.startsWith("HmacOtp-");
                if (isOtp && !p.searchInOtp) continue;
                if (!isOtp && !p.searchInOther) continue;
                XmlNode v = s.child("Value");
                String txt = v != null ? v.text : "";
                if (hit(k, q, p.caseSensitive, regex) || hit(txt, q, p.caseSensitive, regex)) return true;
            }
        }
        return false;
    }

    private static boolean hit(String haystack, String q, boolean cs, Pattern regex) {
        if (haystack == null || haystack.isEmpty()) return false;
        if (regex != null) return regex.matcher(haystack).find();
        return cs ? haystack.contains(q) : haystack.toLowerCase(Locale.US).contains(q.toLowerCase(Locale.US));
    }

    public List<XmlNode> sortGroups(List<XmlNode> list, final SortOptions opts) {
        List<XmlNode> out = new ArrayList<XmlNode>(list);
        if (opts == null || opts.mode == SortMode.DB_ORDER) return out;
        final String recycleId = getRecycleBinUuid();
        Collections.sort(out, new Comparator<XmlNode>() {
            @Override
            public int compare(XmlNode a, XmlNode b) {
                if (opts.recycleBinBottom && recycleId != null) {
                    boolean ra = recycleId.equals(a.childText("UUID", ""));
                    boolean rb = recycleId.equals(b.childText("UUID", ""));
                    if (ra != rb) return ra ? 1 : -1;
                }
                int cmp;
                switch (opts.mode) {
                    case CREATION_TIME: cmp = Long.compare(getTimeEpochMs(a, "CreationTime"), getTimeEpochMs(b, "CreationTime")); break;
                    case LAST_MODIFICATION_TIME: cmp = Long.compare(getTimeEpochMs(a, "LastModificationTime"), getTimeEpochMs(b, "LastModificationTime")); break;
                    case LAST_ACCESS_TIME: cmp = Long.compare(getTimeEpochMs(a, "LastAccessTime"), getTimeEpochMs(b, "LastAccessTime")); break;
                    case EXPIRY_TIME: cmp = Long.compare(getTimeEpochMs(a, "ExpiryTime"), getTimeEpochMs(b, "ExpiryTime")); break;
                    default: cmp = a.childText("Name", "").compareToIgnoreCase(b.childText("Name", "")); break;
                }
                return opts.ascending ? cmp : -cmp;
            }
        });
        return out;
    }

    public List<XmlNode> sortEntries(List<XmlNode> list, final SortOptions opts) {
        List<XmlNode> out = new ArrayList<XmlNode>(list);
        if (opts == null || opts.mode == SortMode.DB_ORDER) return out;
        Collections.sort(out, new Comparator<XmlNode>() {
            @Override
            public int compare(XmlNode a, XmlNode b) {
                int cmp;
                switch (opts.mode) {
                    case USERNAME: cmp = getEntryString(a, "UserName").compareToIgnoreCase(getEntryString(b, "UserName")); break;
                    case CREATION_TIME: cmp = Long.compare(getTimeEpochMs(a, "CreationTime"), getTimeEpochMs(b, "CreationTime")); break;
                    case LAST_MODIFICATION_TIME: cmp = Long.compare(getTimeEpochMs(a, "LastModificationTime"), getTimeEpochMs(b, "LastModificationTime")); break;
                    case LAST_ACCESS_TIME: cmp = Long.compare(getTimeEpochMs(a, "LastAccessTime"), getTimeEpochMs(b, "LastAccessTime")); break;
                    case EXPIRY_TIME: cmp = Long.compare(getTimeEpochMs(a, "ExpiryTime"), getTimeEpochMs(b, "ExpiryTime")); break;
                    default: cmp = getEntryString(a, "Title").compareToIgnoreCase(getEntryString(b, "Title")); break;
                }
                return opts.ascending ? cmp : -cmp;
            }
        });
        return out;
    }

    // ---------- Entry Strings & Helpers ----------
    public static String newUuidBase64() {
        UUID u = UUID.randomUUID();
        byte[] b = new byte[16];
        long msb = u.getMostSignificantBits();
        long lsb = u.getLeastSignificantBits();
        for (int i = 0; i < 8; i++) b[i] = (byte) (msb >>> (56 - i * 8));
        for (int i = 0; i < 8; i++) b[8 + i] = (byte) (lsb >>> (56 - i * 8));
        return Bytes.toBase64(b);
    }

    public static String getEntryString(XmlNode entry, String key) {
        for (XmlNode s : entry.childrenNamed("String")) {
            if (key.equals(s.childText("Key", ""))) {
                XmlNode v = s.child("Value");
                return (v == null || v.text == null) ? "" : v.text;
            }
        }
        return "";
    }

    public static boolean isEntryStringProtected(XmlNode entry, String key) {
        for (XmlNode s : entry.childrenNamed("String")) {
            if (key.equals(s.childText("Key", ""))) {
                XmlNode v = s.child("Value");
                return v != null && v.isProtected();
            }
        }
        return false;
    }

    public static void setEntryString(XmlNode entry, String key, String value, boolean isProtected) {
        for (XmlNode s : entry.childrenNamed("String")) {
            if (key.equals(s.childText("Key", ""))) {
                XmlNode v = s.getOrCreateChild("Value");
                if (isProtected) v.attrs.put("Protected", "True");
                else v.attrs.remove("Protected");
                v.text = value == null ? "" : value;
                return;
            }
        }
        XmlNode s = new XmlNode("String");
        s.setChildText("Key", key);
        XmlNode v = new XmlNode("Value");
        if (isProtected) v.attrs.put("Protected", "True");
        v.text = value == null ? "" : value;
        s.children.add(v);
        int histIdx = -1;
        for (int i = 0; i < entry.children.size(); i++) {
            if ("History".equals(entry.children.get(i).name)) { histIdx = i; break; }
        }
        if (histIdx >= 0) entry.children.add(histIdx, s);
        else entry.children.add(s);
    }

    public static void removeEntryString(XmlNode entry, String key) {
        for (int i = entry.children.size() - 1; i >= 0; i--) {
            XmlNode c = entry.children.get(i);
            if ("String".equals(c.name) && key.equals(c.childText("Key", ""))) {
                entry.children.remove(i);
            }
        }
    }

    // ---------- Entry CustomData (cross-app compatible extension metadata) ----------
    public static final String CUSTOM_DATA_FIELD_ORDER = "lytsovault.field_order";

    public static String getEntryCustomData(XmlNode entry, String key) {
        if (entry == null || key == null) return "";
        XmlNode cd = entry.child("CustomData");
        if (cd == null) return "";
        for (XmlNode item : cd.childrenNamed("Item")) {
            if (key.equals(item.childText("Key", ""))) {
                return item.childText("Value", "");
            }
        }
        return "";
    }

    public static void setEntryCustomData(XmlNode entry, String key, String value) {
        if (entry == null || key == null || key.isEmpty()) return;
        XmlNode cd = entry.child("CustomData");
        if (value == null || value.isEmpty()) {
            if (cd == null) return;
            for (int i = cd.children.size() - 1; i >= 0; i--) {
                XmlNode item = cd.children.get(i);
                if ("Item".equals(item.name) && key.equals(item.childText("Key", ""))) {
                    cd.children.remove(i);
                }
            }
            if (cd.children.isEmpty()) entry.removeChild(cd);
            return;
        }
        if (cd == null) {
            cd = new XmlNode("CustomData");
            int histIdx = -1;
            for (int i = 0; i < entry.children.size(); i++) {
                if ("History".equals(entry.children.get(i).name)) { histIdx = i; break; }
            }
            if (histIdx >= 0) entry.children.add(histIdx, cd);
            else entry.children.add(cd);
        }
        for (XmlNode item : cd.childrenNamed("Item")) {
            if (key.equals(item.childText("Key", ""))) {
                item.setChildText("Value", value);
                return;
            }
        }
        XmlNode item = new XmlNode("Item");
        item.setChildText("Key", key);
        item.setChildText("Value", value);
        cd.children.add(item);
    }

    public static List<String> getEntryFieldOrder(XmlNode entry) {
        List<String> out = new ArrayList<String>();
        String raw = getEntryCustomData(entry, CUSTOM_DATA_FIELD_ORDER);
        if (raw.isEmpty()) return out;
        Set<String> seen = new HashSet<String>();
        for (String line : raw.split("\\r?\\n")) {
            String k = line.trim();
            if (!k.isEmpty() && seen.add(k)) out.add(k);
        }
        return out;
    }

    public static void setEntryFieldOrder(XmlNode entry, List<String> orderedKeys) {
        if (orderedKeys == null || orderedKeys.isEmpty()) {
            setEntryCustomData(entry, CUSTOM_DATA_FIELD_ORDER, "");
            return;
        }
        StringBuilder sb = new StringBuilder();
        Set<String> seen = new HashSet<String>();
        for (String k : orderedKeys) {
            if (k == null) continue;
            String trimmed = k.trim();
            if (!trimmed.isEmpty() && seen.add(trimmed)) {
                if (sb.length() > 0) sb.append('\n');
                sb.append(trimmed);
            }
        }
        setEntryCustomData(entry, CUSTOM_DATA_FIELD_ORDER, sb.toString());
    }

    public static String getTotpValue(XmlNode entry) {
        String otp = getEntryString(entry, "otp");
        if (!otp.isEmpty()) return otp;
        String t1 = getEntryString(entry, "TimeOtp-Secret-Base32");
        if (!t1.isEmpty()) return t1;
        String t2 = getEntryString(entry, "TOTP Seed");
        if (!t2.isEmpty()) return t2;
        return "";
    }

    public static int getNodeIconId(XmlNode node, int fallback) {
        try {
            int id = Integer.parseInt(node.childText("IconID", String.valueOf(fallback)).trim());
            return (id >= 0 && id < 69) ? id : fallback;
        } catch (Throwable e) {
            return fallback;
        }
    }

    public long getTimeEpochMs(XmlNode container, String tag) {
        XmlNode times = container.child("Times");
        if (times == null) return 0L;
        return parseTime(times.childText(tag, ""));
    }

    public void setTimeNow(XmlNode container, String tag) {
        setTimeEpochMs(container, tag, System.currentTimeMillis());
    }

    public void setTimeEpochMs(XmlNode container, String tag, long epochMs) {
        XmlNode times = container.getOrCreateChild("Times");
        times.setChildText(tag, formatTime(epochMs));
    }

    public String formatTime(long epochMs) {
        if (isKdbx4()) {
            long sec = (epochMs / 1000L) + KdbxConstants.DOTNET_EPOCH_OFFSET_SEC;
            return Bytes.toBase64(Bytes.i64LE(sec));
        }
        SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        iso.setTimeZone(TimeZone.getTimeZone("UTC"));
        return iso.format(new Date(epochMs));
    }

    public static long parseTime(String raw) {
        if (raw == null || raw.isEmpty()) return 0L;
        if (raw.contains("T") && raw.endsWith("Z")) {
            try {
                SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
                iso.setTimeZone(TimeZone.getTimeZone("UTC"));
                Date d = iso.parse(raw);
                return d == null ? 0L : d.getTime();
            } catch (Exception e) {
                return 0L;
            }
        }
        try {
            byte[] b = Bytes.fromBase64(raw);
            if (b.length == 8) {
                long sec = Bytes.readI64LE(b, 0) - KdbxConstants.DOTNET_EPOCH_OFFSET_SEC;
                return sec * 1000L;
            }
        } catch (Throwable ignored) {}
        return 0L;
    }

    public void pushHistory(XmlNode entry) {
        XmlNode snapshot = entry.deepCopy();
        XmlNode oldHist = snapshot.child("History");
        if (oldHist != null) snapshot.children.remove(oldHist);
        XmlNode hist = entry.getOrCreateChild("History");
        hist.children.add(snapshot);
        int maxItems = getHistoryMaxItems();
        if (maxItems >= 0) {
            while (hist.children.size() > maxItems) hist.children.remove(0);
        }
        long maxSize = getHistoryMaxSizeBytes();
        if (maxSize > 0) {
            while (hist.children.size() > 1 && hist.toXmlDocument().length() > maxSize) {
                hist.children.remove(0);
            }
        }
    }

    public void clearEntryHistory(XmlNode entry) {
        XmlNode hist = entry.child("History");
        if (hist != null) {
            hist.children.clear();
            dirty = true;
        }
    }

    public void deleteHistoryItem(XmlNode entry, XmlNode snapshot) {
        XmlNode hist = entry.child("History");
        if (hist != null && hist.children.remove(snapshot)) {
            dirty = true;
        }
    }

    public XmlNode createEntry(XmlNode parentGroup, String title, String user, String pass,
                               String url, String notes, String tags, String totp) {
        XmlNode entry = new XmlNode("Entry");
        entry.setChildText("UUID", newUuidBase64());
        entry.setChildText("IconID", "0");
        entry.setChildText("Tags", tags == null ? "" : tags);
        XmlNode times = entry.getOrCreateChild("Times");
        String now = formatTime(System.currentTimeMillis());
        times.setChildText("CreationTime", now);
        times.setChildText("LastModificationTime", now);
        times.setChildText("LastAccessTime", now);
        times.setChildText("ExpiryTime", now);
        times.setChildText("Expires", "False");
        times.setChildText("UsageCount", "0");
        setEntryString(entry, "Title", title, false);
        setEntryString(entry, "UserName", user, false);
        setEntryString(entry, "Password", pass, true);
        setEntryString(entry, "URL", url, false);
        setEntryString(entry, "Notes", notes, false);
        if (totp != null && !totp.trim().isEmpty()) {
            setEntryString(entry, "otp", totp.trim(), true);
        }
        parentGroup.children.add(entry);
        dirty = true;
        return entry;
    }

    public XmlNode duplicateEntry(XmlNode entry) {
        XmlNode parent = findParentOfEntry(entry);
        if (parent == null) parent = getRootGroup();
        XmlNode dup = entry.deepCopy();
        dup.setChildText("UUID", newUuidBase64());
        dup.removeChildrenNamed("History");
        String t = getEntryString(dup, "Title");
        setEntryString(dup, "Title", t + " (Copy)", false);
        setTimeNow(dup, "CreationTime");
        setTimeNow(dup, "LastModificationTime");
        setTimeNow(dup, "LastAccessTime");
        parent.children.add(dup);
        dirty = true;
        return dup;
    }

    public void moveEntry(XmlNode entry, XmlNode targetGroup) {
        XmlNode parent = findParentOfEntry(entry);
        if (parent == null || targetGroup == null || parent == targetGroup) return;
        parent.children.remove(entry);
        targetGroup.children.add(entry);
        setTimeNow(entry, "LastModificationTime");
        dirty = true;
    }

    public XmlNode copyEntryToGroup(XmlNode entry, XmlNode targetGroup) {
        if (entry == null || targetGroup == null) return null;
        XmlNode copy = entry.deepCopy();
        copy.setChildText("UUID", newUuidBase64());
        copy.removeChildrenNamed("History");
        setTimeNow(copy, "CreationTime");
        setTimeNow(copy, "LastModificationTime");
        targetGroup.children.add(copy);
        dirty = true;
        return copy;
    }

    public void moveGroup(XmlNode group, XmlNode targetGroup) {
        if (group == getRootGroup() || targetGroup == null || group == targetGroup) return;
        if (containsNodeRec(group, targetGroup)) return; // Prevent cycle
        XmlNode parent = findParentOfGroup(group);
        if (parent == null || parent == targetGroup) return;
        parent.children.remove(group);
        targetGroup.children.add(group);
        setTimeNow(group, "LastModificationTime");
        dirty = true;
    }

    public XmlNode createGroup(XmlNode parentGroup, String name) {
        XmlNode g = new XmlNode("Group");
        g.setChildText("UUID", newUuidBase64());
        g.setChildText("Name", name);
        g.setChildText("IconID", "48");
        g.setChildText("IsExpanded", "True");
        String now = formatTime(System.currentTimeMillis());
        XmlNode times = g.getOrCreateChild("Times");
        times.setChildText("CreationTime", now);
        times.setChildText("LastModificationTime", now);
        times.setChildText("LastAccessTime", now);
        times.setChildText("Expires", "False");
        times.setChildText("UsageCount", "0");
        parentGroup.children.add(g);
        dirty = true;
        return g;
    }

    public void recordDeletedObject(String uuidBase64) {
        if (uuidBase64 == null || uuidBase64.isEmpty()) return;
        XmlNode del = new XmlNode("DeletedObject");
        del.setChildText("UUID", uuidBase64);
        del.setChildText("DeletionTime", formatTime(System.currentTimeMillis()));
        getDeletedObjects().children.add(del);
    }

    public void deleteEntry(XmlNode entry, boolean forcePermanent) {
        XmlNode parent = findParentOfEntry(entry);
        if (parent == null) return;
        String recycleId = getRecycleBinUuid();
        XmlNode recycle = (!forcePermanent && recycleId != null) ? findGroupByUuid(recycleId) : null;
        if (recycle == null && !forcePermanent && isRecycleBinEnabled()) {
            recycle = ensureRecycleBinGroup();
        }
        if (recycle != null && parent != recycle && !containsNodeRec(recycle, entry)) {
            parent.children.remove(entry);
            recycle.children.add(entry);
            setTimeNow(entry, "LastModificationTime");
        } else {
            parent.children.remove(entry);
            recordDeletedObject(entry.childText("UUID", ""));
        }
        dirty = true;
    }

    public void deleteGroup(XmlNode group) {
        deleteGroup(group, false);
    }

    public void deleteGroup(XmlNode group, boolean forcePermanent) {
        if (group == getRootGroup()) return;
        XmlNode parent = findParentOfGroup(group);
        if (parent == null) return;
        String recycleId = getRecycleBinUuid();
        XmlNode recycle = (!forcePermanent && recycleId != null) ? findGroupByUuid(recycleId) : null;
        if (recycle != null && group != recycle && !containsNodeRec(recycle, group)) {
            parent.children.remove(group);
            recycle.children.add(group);
            setTimeNow(group, "LastModificationTime");
        } else {
            parent.children.remove(group);
            recordDeletedObject(group.childText("UUID", ""));
        }
        dirty = true;
    }

    public void emptyRecycleBin() {
        String rId = getRecycleBinUuid();
        if (rId == null) return;
        XmlNode rb = findGroupByUuid(rId);
        if (rb == null) return;
        for (XmlNode e : new ArrayList<XmlNode>(rb.childrenNamed("Entry"))) {
            rb.children.remove(e);
            recordDeletedObject(e.childText("UUID", ""));
        }
        for (XmlNode g : new ArrayList<XmlNode>(rb.childrenNamed("Group"))) {
            rb.children.remove(g);
            recordDeletedObject(g.childText("UUID", ""));
        }
        dirty = true;
    }

    public void restoreFromRecycleBin(XmlNode node) {
        if (node == null) return;
        XmlNode target = getRootGroup();
        if ("Entry".equals(node.name)) moveEntry(node, target);
        else if ("Group".equals(node.name)) moveGroup(node, target);
    }

    public static KdbxDatabase createNew(String dbName, boolean useArgon2id) {
        return createNewAdvanced(dbName, true, KdbxConstants.CIPHER_AES,
                useArgon2id ? KdfType.ARGON2ID : KdfType.AES_KDF,
                useArgon2id ? 3L : 60000L, 32L * 1024L * 1024L, 2);
    }

    public static KdbxDatabase createNewAdvanced(String dbName, boolean kdbx41, byte[] cipherId,
                                                 KdfType kdfType, long rounds, long memBytes, int parallelism) {
        KdbxDatabase db = new KdbxDatabase();
        db.version = kdbx41 ? KdbxConstants.VERSION_4_1 : KdbxConstants.VERSION_3_1;
        db.cipherId = Arrays.copyOf(cipherId != null ? cipherId : KdbxConstants.CIPHER_AES, 16);
        db.compressionFlags = 1;
        db.innerStreamId = kdbx41 ? KdbxConstants.STREAM_CHACHA20 : KdbxConstants.STREAM_SALSA20;
        SecureRandom rng = new SecureRandom();
        byte[] salt = new byte[32];
        rng.nextBytes(salt);
        if (kdbx41) {
            VariantDictionary vd = new VariantDictionary();
            if (kdfType == KdfType.AES_KDF) {
                vd.putBytes("$UUID", KdbxConstants.KDF_AES_KDBX4);
                vd.putBytes("S", salt);
                vd.putUInt64("R", Math.max(1L, rounds));
            } else {
                vd.putBytes("$UUID", kdfType == KdfType.ARGON2D ? KdbxConstants.KDF_ARGON2D : KdbxConstants.KDF_ARGON2ID);
                vd.putBytes("S", salt);
                vd.putUInt32("P", Math.max(1, Math.min(16, parallelism)));
                vd.putUInt64("M", Math.max(8L * 1024L, memBytes));
                vd.putUInt64("I", Math.max(1L, rounds));
                vd.putUInt32("V", 0x13);
            }
            db.kdfParameters = vd;
        } else {
            db.transformSeed = salt;
            db.transformRounds = Math.max(1L, rounds);
        }

        XmlNode root = new XmlNode("KeePassFile");
        XmlNode meta = root.getOrCreateChild("Meta");
        String now = db.formatTime(System.currentTimeMillis());
        meta.setChildText("Generator", "LytsoVault");
        meta.setChildText("DatabaseName", dbName == null || dbName.trim().isEmpty() ? "LytsoVault" : dbName.trim());
        meta.setChildText("DatabaseNameChanged", now);
        meta.setChildText("RecycleBinEnabled", "True");
        meta.setChildText("RecycleBinUUID", newUuidBase64());
        meta.setChildText("HistoryMaxItems", "10");
        meta.setChildText("HistoryMaxSize", "6291456");

        XmlNode rootWrapper = root.getOrCreateChild("Root");
        XmlNode rootGroup = new XmlNode("Group");
        rootGroup.setChildText("UUID", newUuidBase64());
        rootGroup.setChildText("Name", meta.childText("DatabaseName", "LytsoVault"));
        rootGroup.setChildText("IconID", "48");
        rootGroup.setChildText("IsExpanded", "True");
        XmlNode gTimes = rootGroup.getOrCreateChild("Times");
        gTimes.setChildText("CreationTime", now);
        gTimes.setChildText("LastModificationTime", now);
        gTimes.setChildText("LastAccessTime", now);
        rootWrapper.children.add(rootGroup);

        XmlNode recycle = new XmlNode("Group");
        recycle.setChildText("UUID", meta.childText("RecycleBinUUID", newUuidBase64()));
        recycle.setChildText("Name", "Recycle Bin");
        recycle.setChildText("IconID", "43");
        recycle.setChildText("IsExpanded", "False");
        rootGroup.children.add(recycle);

        rootWrapper.getOrCreateChild("DeletedObjects");
        db.rootNode = root;
        return db;
    }

    public static KdbxDatabase createNewKdbx31(String dbName) {
        return createNewAdvanced(dbName, false, KdbxConstants.CIPHER_AES, KdfType.AES_KDF, 60000L, 0L, 1);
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
