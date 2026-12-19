/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 * Safety Locks #3 & #4: atomic .tmp -> fsync -> SHA-256 verify -> rename, plus 5-snapshot ring buffer.
 */
package com.lytso.vault.cloudsync;

import com.lytso.vault.crypto.Bytes;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

public final class AtomicVaultStorage {
    private AtomicVaultStorage() {}

    public static String writeBytesAtomically(File target, byte[] data, SnapshotRingBuffer ring,
                                              String reason, boolean requireMagic) throws IOException {
        return writeAtomically(target, new ByteArrayInputStream(data), ring, reason, requireMagic);
    }

    public static String copyFileAtomically(File source, File target, SnapshotRingBuffer ring,
                                            String reason, boolean requireMagic) throws IOException {
        FileInputStream in = new FileInputStream(source);
        try {
            return writeAtomically(target, in, ring, reason, requireMagic);
        } finally {
            in.close();
        }
    }

    public static String writeAtomically(File target, InputStream input, SnapshotRingBuffer ring,
                                         String reason, boolean requireMagic) throws IOException {
        File parent = target.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();

        File tmp = new File(parent, "." + target.getName() + "." + System.nanoTime() + ".tmp");
        String writtenSha;
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            FileOutputStream fos = new FileOutputStream(tmp);
            try {
                byte[] buf = new byte[16384];
                int r;
                while ((r = input.read(buf)) > 0) {
                    md.update(buf, 0, r);
                    fos.write(buf, 0, r);
                }
                fos.flush();
                fos.getFD().sync();
            } finally {
                fos.close();
            }
            writtenSha = Bytes.toHex(md.digest());

            // Verify on-disk bytes after fsync
            String diskSha = SyncModels.sha256File(tmp);
            if (!writtenSha.equalsIgnoreCase(diskSha)) {
                throw new IOException("Atomic write SHA-256 verification failed");
            }
            if (requireMagic && !SyncModels.isLikelyKeePassFile(tmp)) {
                throw new IOException("Refusing to write non-KDBX payload");
            }

            // Lock #4: snapshot existing vault before overwriting
            if (ring != null && target.exists() && target.length() > 0) {
                ring.recordSnapshot(target, reason == null ? "pre-write" : reason);
            }

            // Atomic replace
            if (!tmp.renameTo(target)) {
                if (target.exists() && !target.delete()) {
                    throw new IOException("Unable to replace target file");
                }
                if (!tmp.renameTo(target)) {
                    throw new IOException("Atomic rename failed");
                }
            }
            return writtenSha;
        } catch (IOException e) {
            if (tmp.exists()) tmp.delete();
            throw e;
        } catch (Exception e) {
            if (tmp.exists()) tmp.delete();
            throw new IOException(e.getMessage(), e);
        }
    }

    public static File saveConflictCopy(File remoteTmp, File conflictsDir, String baseName, long nowMs) throws IOException {
        if (!conflictsDir.exists()) conflictsDir.mkdirs();
        String stem = baseName.replaceFirst("(?i)\\.kdbx?$", "");
        File out = new File(conflictsDir, stem + "_conflito_" + nowMs + ".kdbx");
        copyFileAtomically(remoteTmp, out, null, null, false);
        return out;
    }

    public static final class SnapshotRingBuffer {
        private final File dir;
        private final int maxSnapshots;
        private final File manifest;

        public SnapshotRingBuffer(File dir, int maxSnapshots) {
            this.dir = dir;
            this.maxSnapshots = Math.max(1, maxSnapshots);
            this.manifest = new File(dir, "index.json");
            if (!dir.exists()) dir.mkdirs();
        }

        public synchronized List<SyncModels.SnapshotMeta> listSnapshots() {
            List<SyncModels.SnapshotMeta> list = new ArrayList<SyncModels.SnapshotMeta>();
            if (!manifest.exists()) return list;
            try {
                byte[] b = readAll(manifest);
                JSONArray arr = new JSONArray(new String(b, "UTF-8"));
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    list.add(new SyncModels.SnapshotMeta(
                            o.getInt("index"),
                            o.getLong("timestampMs"),
                            o.getLong("sizeBytes"),
                            o.optString("sha256", ""),
                            o.optString("reason", ""),
                            o.getString("fileName")
                    ));
                }
            } catch (Exception ignored) {}
            return list;
        }

        public synchronized void recordSnapshot(File activeFile, String reason) throws IOException {
            if (!activeFile.exists() || activeFile.length() == 0) return;
            if (!dir.exists()) dir.mkdirs();

            List<SyncModels.SnapshotMeta> current = listSnapshots();
            // Shift snap_N -> snap_(N+1), evicting oldest beyond maxSnapshots
            for (int i = maxSnapshots; i >= 2; i--) {
                File prev = new File(dir, "snap_" + (i - 1) + ".bak");
                File next = new File(dir, "snap_" + i + ".bak");
                if (prev.exists()) {
                    if (next.exists()) next.delete();
                    prev.renameTo(next);
                }
            }
            File snap1 = new File(dir, "snap_1.bak");
            copyFileAtomically(activeFile, snap1, null, null, false);
            String sha;
            try { sha = SyncModels.sha256File(snap1); } catch (Exception e) { sha = ""; }

            List<SyncModels.SnapshotMeta> updated = new ArrayList<SyncModels.SnapshotMeta>();
            updated.add(new SyncModels.SnapshotMeta(1, System.currentTimeMillis(), snap1.length(), sha, reason, "snap_1.bak"));
            for (SyncModels.SnapshotMeta m : current) {
                int newIdx = m.index + 1;
                if (newIdx <= maxSnapshots) {
                    File f = new File(dir, "snap_" + newIdx + ".bak");
                    if (f.exists()) {
                        updated.add(new SyncModels.SnapshotMeta(newIdx, m.timestampMs, m.sizeBytes, m.sha256, m.reason, "snap_" + newIdx + ".bak"));
                    }
                }
            }
            saveManifest(updated);
        }

        public synchronized void restoreSnapshot(int index, File activeTarget) throws IOException {
            File snap = new File(dir, "snap_" + index + ".bak");
            if (!snap.exists()) throw new IOException("Snapshot #" + index + " not found");
            // Stage BEFORE rotating ring buffer so snap_5 isn't evicted before read!
            File stage = new File(dir, ".restore_stage.tmp");
            try {
                copyFileAtomically(snap, stage, null, null, false);
                copyFileAtomically(stage, activeTarget, this, "pre-restore", false);
            } finally {
                if (stage.exists()) stage.delete();
            }
        }

        private void saveManifest(List<SyncModels.SnapshotMeta> items) throws IOException {
            try {
                JSONArray arr = new JSONArray();
                for (SyncModels.SnapshotMeta m : items) {
                    JSONObject o = new JSONObject();
                    o.put("index", m.index);
                    o.put("timestampMs", m.timestampMs);
                    o.put("sizeBytes", m.sizeBytes);
                    o.put("sha256", m.sha256);
                    o.put("reason", m.reason);
                    o.put("fileName", m.fileName);
                    arr.put(o);
                }
                writeBytesAtomically(manifest, arr.toString().getBytes("UTF-8"), null, null, false);
            } catch (Exception e) {
                throw new IOException("Manifest write failed", e);
            }
        }

        private static byte[] readAll(File f) throws IOException {
            FileInputStream in = new FileInputStream(f);
            try {
                byte[] out = new byte[(int) f.length()];
                int off = 0, r;
                while (off < out.length && (r = in.read(out, off, out.length - off)) > 0) off += r;
                return out;
            } finally {
                in.close();
            }
        }
    }
}
