/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 * KDBX 4.x VariantDictionary encoder/decoder preserving exact insertion order and types.
 */
package com.lytso.vault.kdbx;

import com.lytso.vault.crypto.Bytes;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

public final class VariantDictionary {
    public static final int VERSION = 0x0100;
    public static final int TYPE_END = 0x00;
    public static final int TYPE_UINT32 = 0x04;
    public static final int TYPE_UINT64 = 0x05;
    public static final int TYPE_BOOL = 0x08;
    public static final int TYPE_INT32 = 0x0C;
    public static final int TYPE_INT64 = 0x0D;
    public static final int TYPE_STRING = 0x18;
    public static final int TYPE_BYTES = 0x42;

    public static final class Entry {
        public final int type;
        public final Object value;
        public Entry(int type, Object value) {
            this.type = type;
            this.value = value;
        }
    }

    public int version = VERSION;
    public final LinkedHashMap<String, Entry> entries = new LinkedHashMap<String, Entry>();

    public static VariantDictionary decode(byte[] data) {
        VariantDictionary vd = new VariantDictionary();
        if (data == null || data.length < 2) throw new IllegalArgumentException("Short VariantDictionary");
        vd.version = Bytes.readU16LE(data, 0);
        int pos = 2;
        while (pos < data.length) {
            int type = data[pos++] & 0xFF;
            if (type == TYPE_END) break;
            int nameLen = Bytes.readI32LE(data, pos); pos += 4;
            String name = new String(data, pos, nameLen, StandardCharsets.UTF_8); pos += nameLen;
            int valLen = Bytes.readI32LE(data, pos); pos += 4;
            Object val;
            switch (type) {
                case TYPE_UINT32:
                case TYPE_INT32:
                    val = Bytes.readI32LE(data, pos);
                    break;
                case TYPE_UINT64:
                case TYPE_INT64:
                    val = Bytes.readI64LE(data, pos);
                    break;
                case TYPE_BOOL:
                    val = data[pos] != 0;
                    break;
                case TYPE_STRING:
                    val = new String(data, pos, valLen, StandardCharsets.UTF_8);
                    break;
                case TYPE_BYTES:
                default:
                    byte[] copy = new byte[valLen];
                    System.arraycopy(data, pos, copy, 0, valLen);
                    val = copy;
                    break;
            }
            pos += valLen;
            vd.entries.put(name, new Entry(type, val));
        }
        return vd;
    }

    public byte[] encode() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(version & 0xFF);
        out.write((version >>> 8) & 0xFF);
        for (Map.Entry<String, Entry> mapEntry : entries.entrySet()) {
            String key = mapEntry.getKey();
            Entry e = mapEntry.getValue();
            byte[] keyBytes = key.getBytes(StandardCharsets.UTF_8);
            byte[] valBytes;
            switch (e.type) {
                case TYPE_UINT32:
                case TYPE_INT32:
                    valBytes = Bytes.i32LE(((Number) e.value).intValue());
                    break;
                case TYPE_UINT64:
                case TYPE_INT64:
                    valBytes = Bytes.i64LE(((Number) e.value).longValue());
                    break;
                case TYPE_BOOL:
                    valBytes = new byte[]{(byte) (((Boolean) e.value) ? 1 : 0)};
                    break;
                case TYPE_STRING:
                    valBytes = ((String) e.value).getBytes(StandardCharsets.UTF_8);
                    break;
                case TYPE_BYTES:
                default:
                    valBytes = (byte[]) e.value;
                    break;
            }
            out.write(e.type & 0xFF);
            writeBytes(out, Bytes.i32LE(keyBytes.length));
            writeBytes(out, keyBytes);
            writeBytes(out, Bytes.i32LE(valBytes.length));
            writeBytes(out, valBytes);
        }
        out.write(TYPE_END);
        return out.toByteArray();
    }

    private static void writeBytes(ByteArrayOutputStream out, byte[] b) {
        out.write(b, 0, b.length);
    }

    public void putUInt32(String k, int v) { entries.put(k, new Entry(TYPE_UINT32, v)); }
    public void putUInt64(String k, long v) { entries.put(k, new Entry(TYPE_UINT64, v)); }
    public void putBytes(String k, byte[] v) { entries.put(k, new Entry(TYPE_BYTES, v)); }

    public byte[] getBytes(String k) {
        Entry e = entries.get(k);
        return (e != null && e.value instanceof byte[]) ? (byte[]) e.value : null;
    }

    public long getLong(String k, long def) {
        Entry e = entries.get(k);
        if (e == null || !(e.value instanceof Number)) return def;
        return ((Number) e.value).longValue();
    }

    public int getInt(String k, int def) {
        Entry e = entries.get(k);
        if (e == null || !(e.value instanceof Number)) return def;
        return ((Number) e.value).intValue();
    }
}
