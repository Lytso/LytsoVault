/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 * Lossless KDBX database backed directly by the original XmlNode tree + preserved headers/binaries.
 */
package com.lytso.vault.kdbx;

import com.lytso.vault.crypto.Bytes;

import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.UUID;

public final class KdbxDatabase {
    public static final class InnerBinary {
        public final int flags;
        public final byte[] data;
        public InnerBinary(int flags, byte[] data) {
            this.flags = flags;
            this.data = data;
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

    public String kdfLabel() {
        if (!isKdbx4()) return "AES-KDF";
        byte[] uuid = kdfParameters != null ? kdfParameters.getBytes("$UUID") : null;
        if (uuid != null && Arrays.equals(uuid, KdbxConstants.KDF_ARGON2ID)) return "Argon2id";
        if (uuid != null && Arrays.equals(uuid, KdbxConstants.KDF_ARGON2D)) return "Argon2d";
        return "AES-KDF";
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

    public String getDatabaseName() {
        return getMeta().childText("DatabaseName", "LytsoVault");
    }

    public String getRecycleBinUuid() {
        String enabled = getMeta().childText("RecycleBinEnabled", "True");
        if (!"True".equalsIgnoreCase(enabled)) return null;
        String id = getMeta().childText("RecycleBinUUID", "");
        return id.isEmpty() ? null : id;
    }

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

    public int countEntries() {
        return countEntriesRec(getRootGroup());
    }

    private static int countEntriesRec(XmlNode g) {
        int c = g.childrenNamed("Entry").size();
        for (XmlNode sub : g.childrenNamed("Group")) c += countEntriesRec(sub);
        return c;
    }

    public List<XmlNode> searchEntries(String query) {
        List<XmlNode> out = new ArrayList<XmlNode>();
        String q = query == null ? "" : query.trim().toLowerCase(Locale.US);
        if (q.isEmpty()) return out;
        String recycleId = getRecycleBinUuid();
        searchRec(getRootGroup(), q, recycleId, out);
        return out;
    }

    private static void searchRec(XmlNode group, String q, String recycleId, List<XmlNode> out) {
        if (recycleId != null && recycleId.equals(group.childText("UUID", ""))) return;
        for (XmlNode e : group.childrenNamed("Entry")) {
            if (matches(e, q)) out.add(e);
        }
        for (XmlNode sub : group.childrenNamed("Group")) {
            searchRec(sub, q, recycleId, out);
        }
    }

    private static boolean matches(XmlNode entry, String q) {
        String[] fields = {"Title", "UserName", "URL", "Notes"};
        for (String f : fields) {
            if (getEntryString(entry, f).toLowerCase(Locale.US).contains(q)) return true;
        }
        return entry.childText("Tags", "").toLowerCase(Locale.US).contains(q);
    }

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
        // Insert before History if present to keep canonical KeePass ordering
        int histIdx = -1;
        for (int i = 0; i < entry.children.size(); i++) {
            if ("History".equals(entry.children.get(i).name)) {
                histIdx = i;
                break;
            }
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

    public static String getTotpValue(XmlNode entry) {
        String otp = getEntryString(entry, "otp");
        if (!otp.isEmpty()) return otp;
        String t1 = getEntryString(entry, "TimeOtp-Secret-Base32");
        if (!t1.isEmpty()) return t1;
        String t2 = getEntryString(entry, "TOTP Seed");
        if (!t2.isEmpty()) return t2;
        return "";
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
        byte[] b = Bytes.fromBase64(raw);
        if (b.length == 8) {
            long sec = Bytes.readI64LE(b, 0) - KdbxConstants.DOTNET_EPOCH_OFFSET_SEC;
            return sec * 1000L;
        }
        return 0L;
    }

    public void pushHistory(XmlNode entry) {
        XmlNode snapshot = entry.deepCopy();
        XmlNode oldHist = snapshot.child("History");
        if (oldHist != null) snapshot.children.remove(oldHist);
        XmlNode hist = entry.getOrCreateChild("History");
        hist.children.add(snapshot);
        int maxItems = 10;
        try {
            maxItems = Math.max(1, Integer.parseInt(getMeta().childText("HistoryMaxItems", "10")));
        } catch (Exception ignored) {}
        while (hist.children.size() > maxItems) {
            hist.children.remove(0);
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
        if (recycle != null && parent != recycle) {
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
        if (group == getRootGroup()) return;
        XmlNode parent = findParentOfGroup(group);
        if (parent == null) return;
        parent.children.remove(group);
        recordDeletedObject(group.childText("UUID", ""));
        dirty = true;
    }

    public static KdbxDatabase createNew(String dbName, boolean useArgon2id) {
        KdbxDatabase db = new KdbxDatabase();
        db.version = KdbxConstants.VERSION_4_1;
        db.cipherId = Arrays.copyOf(KdbxConstants.CIPHER_AES, 16);
        db.compressionFlags = 1;
        db.innerStreamId = KdbxConstants.STREAM_CHACHA20;
        SecureRandom rng = new SecureRandom();
        byte[] salt = new byte[32];
        rng.nextBytes(salt);
        VariantDictionary vd = new VariantDictionary();
        if (useArgon2id) {
            vd.putBytes("$UUID", KdbxConstants.KDF_ARGON2ID);
            vd.putBytes("S", salt);
            vd.putUInt32("P", 2);
            vd.putUInt64("M", 32L * 1024L * 1024L); // 32 MiB — fast & strong on mobile
            vd.putUInt64("I", 2L);
            vd.putUInt32("V", 0x13);
        } else {
            vd.putBytes("$UUID", KdbxConstants.KDF_AES_KDBX4);
            vd.putBytes("S", salt);
            vd.putUInt64("R", 60000L);
        }
        db.kdfParameters = vd;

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

        // Create Recycle Bin group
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
        KdbxDatabase db = createNew(dbName, false);
        db.version = KdbxConstants.VERSION_3_1;
        db.innerStreamId = KdbxConstants.STREAM_SALSA20;
        db.kdfParameters = null;
        byte[] seed = new byte[32];
        new SecureRandom().nextBytes(seed);
        db.transformSeed = seed;
        db.transformRounds = 60000L;
        // Convert timestamps to ISO-8601 UTC
        long nowMs = System.currentTimeMillis();
        String nowIso = db.formatTime(nowMs);
        db.getMeta().setChildText("DatabaseNameChanged", nowIso);
        XmlNode times = db.getRootGroup().getOrCreateChild("Times");
        times.setChildText("CreationTime", nowIso);
        times.setChildText("LastModificationTime", nowIso);
        times.setChildText("LastAccessTime", nowIso);
        return db;
    }
}
