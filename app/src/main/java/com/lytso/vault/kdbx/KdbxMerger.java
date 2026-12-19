/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 * UUID + LastModificationTime + DeletedObjects + History aware KDBX database merger.
 */
package com.lytso.vault.kdbx;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public final class KdbxMerger {
    private KdbxMerger() {}

    /**
     * Merges [remote] into [local] in place (respecting DeletedObjects, newest LastModificationTime,
     * and preserving superseded versions in Entry History).
     */
    public static void mergeInto(KdbxDatabase local, KdbxDatabase remote) {
        Map<String, Long> deleted = new HashMap<String, Long>();
        collectDeleted(local, deleted);
        collectDeleted(remote, deleted);

        mergeGroup(local, local.getRootGroup(), remote.getRootGroup(), deleted);

        // Apply DeletedObjects where deletion is strictly newer than item modification
        pruneDeleted(local.getRootGroup(), deleted);

        // Rebuild unified DeletedObjects list
        XmlNode delNode = local.getDeletedObjects();
        delNode.children.clear();
        for (Map.Entry<String, Long> e : deleted.entrySet()) {
            XmlNode d = new XmlNode("DeletedObject");
            d.setChildText("UUID", e.getKey());
            d.setChildText("DeletionTime", local.formatTime(e.getValue()));
            delNode.children.add(d);
        }
        local.dirty = true;
    }

    private static void collectDeleted(KdbxDatabase db, Map<String, Long> out) {
        for (XmlNode d : db.getDeletedObjects().childrenNamed("DeletedObject")) {
            String uuid = d.childText("UUID", "");
            if (uuid.isEmpty()) continue;
            long ts = KdbxDatabase.parseTime(d.childText("DeletionTime", ""));
            Long prev = out.get(uuid);
            if (prev == null || ts > prev) out.put(uuid, ts);
        }
    }

    private static void mergeGroup(KdbxDatabase localDb, XmlNode target, XmlNode source,
                                   Map<String, Long> deleted) {
        long targetMod = localDb.getTimeEpochMs(target, "LastModificationTime");
        long sourceMod = KdbxDatabase.parseTime(
                source.child("Times") != null ? source.child("Times").childText("LastModificationTime", "") : "");
        if (sourceMod > targetMod) {
            target.setChildText("Name", source.childText("Name", target.childText("Name", "")));
            target.setChildText("Notes", source.childText("Notes", target.childText("Notes", "")));
            target.setChildText("IconID", source.childText("IconID", target.childText("IconID", "48")));
            localDb.setTimeEpochMs(target, "LastModificationTime", sourceMod);
        }

        // Merge entries
        Map<String, XmlNode> localEntries = new HashMap<String, XmlNode>();
        for (XmlNode e : target.childrenNamed("Entry")) {
            localEntries.put(e.childText("UUID", ""), e);
        }
        for (XmlNode srcEntry : source.childrenNamed("Entry")) {
            String uuid = srcEntry.childText("UUID", "");
            if (uuid.isEmpty()) continue;
            XmlNode locEntry = localEntries.get(uuid);
            if (locEntry == null) {
                // Only add if not present anywhere else in local DB
                XmlNode existingElsewhere = localDb.findEntryByUuid(uuid);
                if (existingElsewhere == null) {
                    target.children.add(srcEntry.deepCopy());
                } else {
                    mergeEntryPair(localDb, existingElsewhere, srcEntry);
                }
            } else {
                mergeEntryPair(localDb, locEntry, srcEntry);
            }
        }

        // Merge subgroups
        Map<String, XmlNode> localGroups = new HashMap<String, XmlNode>();
        for (XmlNode g : target.childrenNamed("Group")) {
            localGroups.put(g.childText("UUID", ""), g);
        }
        for (XmlNode srcGroup : source.childrenNamed("Group")) {
            String uuid = srcGroup.childText("UUID", "");
            if (uuid.isEmpty()) continue;
            XmlNode locGroup = localGroups.get(uuid);
            if (locGroup == null) {
                XmlNode elsewhere = localDb.findGroupByUuid(uuid);
                if (elsewhere == null) {
                    target.children.add(srcGroup.deepCopy());
                } else {
                    mergeGroup(localDb, elsewhere, srcGroup, deleted);
                }
            } else {
                mergeGroup(localDb, locGroup, srcGroup, deleted);
            }
        }
    }

    private static void mergeEntryPair(KdbxDatabase localDb, XmlNode loc, XmlNode src) {
        long locMod = timeOf(loc);
        long srcMod = timeOf(src);
        if (srcMod > locMod) {
            // Preserve local version in history before replacing with newer remote
            localDb.pushHistory(loc);
            XmlNode locHist = loc.child("History");
            XmlNode srcCopy = src.deepCopy();
            XmlNode srcHist = srcCopy.child("History");
            if (srcHist != null) srcCopy.children.remove(srcHist);

            // Merge history lists
            XmlNode mergedHist = new XmlNode("History");
            Set<Long> seenTimes = new HashSet<Long>();
            if (locHist != null) {
                for (XmlNode h : locHist.childrenNamed("Entry")) {
                    if (seenTimes.add(timeOf(h))) mergedHist.children.add(h.deepCopy());
                }
            }
            if (srcHist != null) {
                for (XmlNode h : srcHist.childrenNamed("Entry")) {
                    if (seenTimes.add(timeOf(h))) mergedHist.children.add(h.deepCopy());
                }
            }
            loc.attrs.clear();
            loc.attrs.putAll(srcCopy.attrs);
            loc.children.clear();
            loc.children.addAll(srcCopy.children);
            if (!mergedHist.children.isEmpty()) loc.children.add(mergedHist);
        } else if (locMod > srcMod) {
            // Keep newer local, preserve older remote in history if not already present
            XmlNode locHist = loc.getOrCreateChild("History");
            long srcTime = timeOf(src);
            boolean exists = false;
            for (XmlNode h : locHist.childrenNamed("Entry")) {
                if (timeOf(h) == srcTime) {
                    exists = true;
                    break;
                }
            }
            if (!exists) {
                XmlNode snap = src.deepCopy();
                XmlNode nested = snap.child("History");
                if (nested != null) snap.children.remove(nested);
                locHist.children.add(snap);
            }
        }
    }

    private static void pruneDeleted(XmlNode group, Map<String, Long> deleted) {
        for (int i = group.children.size() - 1; i >= 0; i--) {
            XmlNode c = group.children.get(i);
            if ("Entry".equals(c.name)) {
                String uuid = c.childText("UUID", "");
                Long delTs = deleted.get(uuid);
                if (delTs != null && delTs >= timeOf(c)) {
                    group.children.remove(i);
                }
            } else if ("Group".equals(c.name)) {
                String uuid = c.childText("UUID", "");
                Long delTs = deleted.get(uuid);
                if (delTs != null && delTs >= timeOf(c)) {
                    group.children.remove(i);
                } else {
                    pruneDeleted(c, deleted);
                }
            }
        }
    }

    private static long timeOf(XmlNode node) {
        XmlNode times = node.child("Times");
        if (times == null) return 0L;
        return KdbxDatabase.parseTime(times.childText("LastModificationTime", ""));
    }
}
