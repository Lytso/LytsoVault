/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 * Pure-Java Twofish-256 block cipher + CBC/PKCS7 (Schneier specification).
 */
package com.lytso.vault.crypto;

import java.util.Arrays;

public final class Twofish {
    private static final int[] Q0_T0 = {0x8, 0x1, 0x7, 0xD, 0x6, 0xF, 0x3, 0x2, 0x0, 0xB, 0x5, 0x9, 0xE, 0xC, 0xA, 0x4};
    private static final int[] Q0_T1 = {0xE, 0xC, 0xB, 0x8, 0x1, 0x2, 0x3, 0x5, 0xF, 0x4, 0xA, 0x6, 0x7, 0x0, 0x9, 0xD};
    private static final int[] Q0_T2 = {0xB, 0xA, 0x5, 0xE, 0x6, 0xD, 0x9, 0x0, 0xC, 0x8, 0xF, 0x3, 0x2, 0x4, 0x7, 0x1};
    private static final int[] Q0_T3 = {0xD, 0x7, 0xF, 0x4, 0x1, 0x2, 0x6, 0xE, 0x9, 0xB, 0x3, 0x0, 0x8, 0x5, 0xC, 0xA};

    private static final int[] Q1_T0 = {0x2, 0x8, 0xB, 0xD, 0xF, 0x7, 0x6, 0xE, 0x3, 0x1, 0x9, 0x4, 0x0, 0xA, 0xC, 0x5};
    private static final int[] Q1_T1 = {0x1, 0xE, 0x2, 0xB, 0x4, 0xC, 0x3, 0x7, 0x6, 0xD, 0xA, 0x5, 0xF, 0x9, 0x0, 0x8};
    private static final int[] Q1_T2 = {0x4, 0xC, 0x7, 0x5, 0x1, 0x6, 0x9, 0xA, 0x0, 0xE, 0xD, 0x8, 0x2, 0xB, 0x3, 0xF};
    private static final int[] Q1_T3 = {0xB, 0x9, 0x5, 0x1, 0xC, 0x3, 0xD, 0xE, 0x6, 0x4, 0x7, 0xF, 0x2, 0x0, 0x8, 0xA};

    private static final byte[] Q0 = new byte[256];
    private static final byte[] Q1 = new byte[256];
    private static final int[][] MDS = {
        {0x01, 0xEF, 0x5B, 0x5B},
        {0x5B, 0xEF, 0xEF, 0x01},
        {0xEF, 0x5B, 0x01, 0xEF},
        {0xEF, 0x01, 0xEF, 0x5B}
    };
    private static final int[][] RS = {
        {0x01, 0xA4, 0x55, 0x87, 0x5A, 0x58, 0xDB, 0x9E},
        {0xA4, 0x56, 0x82, 0xF3, 0x1E, 0xC6, 0x68, 0xE5},
        {0x02, 0xA1, 0xFC, 0xC1, 0x47, 0xAE, 0x3D, 0x19},
        {0xA4, 0x55, 0x87, 0x5A, 0x58, 0xDB, 0x9E, 0x03}
    };

    private static final int[] MDS_COL0 = new int[256];
    private static final int[] MDS_COL1 = new int[256];
    private static final int[] MDS_COL2 = new int[256];
    private static final int[] MDS_COL3 = new int[256];

    static {
        for (int i = 0; i < 256; i++) {
            Q0[i] = (byte) qPerm(i, Q0_T0, Q0_T1, Q0_T2, Q0_T3);
            Q1[i] = (byte) qPerm(i, Q1_T0, Q1_T1, Q1_T2, Q1_T3);
        }
        for (int i = 0; i < 256; i++) {
            MDS_COL0[i] = mdsPack(i, 0);
            MDS_COL1[i] = mdsPack(i, 1);
            MDS_COL2[i] = mdsPack(i, 2);
            MDS_COL3[i] = mdsPack(i, 3);
        }
    }

    private final int[] subKeys = new int[40];
    private final int[] sBox = new int[4 * 256];

    public Twofish(byte[] key32) {
        if (key32 == null || key32.length != 32) {
            throw new IllegalArgumentException("Twofish-256 requires 32-byte key");
        }
        int k = 4; // 256-bit => 4 pairs of 32-bit words
        int[] me = new int[k];
        int[] mo = new int[k];
        int[] s = new int[k];
        for (int i = 0; i < k; i++) {
            me[i] = Bytes.readI32LE(key32, i * 8);
            mo[i] = Bytes.readI32LE(key32, i * 8 + 4);
            s[k - 1 - i] = rsMult(key32, i * 8);
        }
        int rho = 0x01010101;
        for (int i = 0; i < 20; i++) {
            int a = hFunc(2 * i * rho, me);
            int b = Integer.rotateLeft(hFunc((2 * i + 1) * rho, mo), 8);
            subKeys[2 * i] = a + b;
            subKeys[2 * i + 1] = Integer.rotateLeft(a + 2 * b, 9);
        }
        int s0 = s[0], s1 = s[1], s2 = s[2], s3 = s[3];
        for (int x = 0; x < 256; x++) {
            // Exact Schneier Twofish-256 P_4..P_0 stages: [1,0,0,1], [1,1,0,0], [0,1,0,1], [0,0,1,1], [1,0,1,0]
            int y0 = q1(x) ^ (s3 & 0xFF);
            y0 = q1(y0) ^ (s2 & 0xFF);
            y0 = q0(y0) ^ (s1 & 0xFF);
            y0 = q0(y0) ^ (s0 & 0xFF);
            sBox[x] = mdsPack(q1(y0), 0);

            int y1 = q0(x) ^ ((s3 >>> 8) & 0xFF);
            y1 = q1(y1) ^ ((s2 >>> 8) & 0xFF);
            y1 = q1(y1) ^ ((s1 >>> 8) & 0xFF);
            y1 = q0(y1) ^ ((s0 >>> 8) & 0xFF);
            sBox[256 + x] = mdsPack(q0(y1), 1);

            int y2 = q0(x) ^ ((s3 >>> 16) & 0xFF);
            y2 = q0(y2) ^ ((s2 >>> 16) & 0xFF);
            y2 = q0(y2) ^ ((s1 >>> 16) & 0xFF);
            y2 = q1(y2) ^ ((s0 >>> 16) & 0xFF);
            sBox[512 + x] = mdsPack(q1(y2), 2);

            int y3 = q1(x) ^ ((s3 >>> 24) & 0xFF);
            y3 = q0(y3) ^ ((s2 >>> 24) & 0xFF);
            y3 = q1(y3) ^ ((s1 >>> 24) & 0xFF);
            y3 = q1(y3) ^ ((s0 >>> 24) & 0xFF);
            sBox[768 + x] = mdsPack(q0(y3), 3);
        }
    }

    private static int q0(int x) { return Q0[x & 0xFF] & 0xFF; }
    private static int q1(int x) { return Q1[x & 0xFF] & 0xFF; }

    private static int qPerm(int x, int[] t0, int[] t1, int[] t2, int[] t3) {
        int a0 = x >>> 4, b0 = x & 0x0F;
        int a1 = a0 ^ b0;
        int b1 = a0 ^ ror4(b0) ^ ((8 * a0) & 0x0F);
        int a2 = t0[a1], b2 = t1[b1];
        int a3 = a2 ^ b2;
        int b3 = a2 ^ ror4(b2) ^ ((8 * a2) & 0x0F);
        int a4 = t2[a3], b4 = t3[b3];
        return (b4 << 4) | a4;
    }

    private static int ror4(int v) {
        return ((v >>> 1) | ((v & 1) << 3)) & 0x0F;
    }

    private static int gfMult(int a, int b, int poly) {
        int res = 0;
        for (int i = 0; i < 8; i++) {
            if ((b & 1) != 0) res ^= a;
            boolean hi = (a & 0x80) != 0;
            a = (a << 1) & 0xFF;
            if (hi) a ^= (poly & 0xFF);
            b >>>= 1;
        }
        return res;
    }

    private static int mdsPack(int val, int col) {
        int r0 = gfMult(val, MDS[0][col], 0x169);
        int r1 = gfMult(val, MDS[1][col], 0x169);
        int r2 = gfMult(val, MDS[2][col], 0x169);
        int r3 = gfMult(val, MDS[3][col], 0x169);
        return r0 | (r1 << 8) | (r2 << 16) | (r3 << 24);
    }

    private static int rsMult(byte[] key, int off) {
        int out = 0;
        for (int r = 0; r < 4; r++) {
            int acc = 0;
            for (int c = 0; c < 8; c++) {
                acc ^= gfMult(key[off + c] & 0xFF, RS[r][c], 0x14D);
            }
            out |= (acc << (r * 8));
        }
        return out;
    }

    private static int hFunc(int x, int[] l) {
        int b0 = x & 0xFF, b1 = (x >>> 8) & 0xFF, b2 = (x >>> 16) & 0xFF, b3 = (x >>> 24) & 0xFF;
        // Stage P_4: [1,0,0,1]
        b0 = q1(b0) ^ (l[3] & 0xFF);
        b1 = q0(b1) ^ ((l[3] >>> 8) & 0xFF);
        b2 = q0(b2) ^ ((l[3] >>> 16) & 0xFF);
        b3 = q1(b3) ^ ((l[3] >>> 24) & 0xFF);
        // Stage P_3: [1,1,0,0]
        b0 = q1(b0) ^ (l[2] & 0xFF);
        b1 = q1(b1) ^ ((l[2] >>> 8) & 0xFF);
        b2 = q0(b2) ^ ((l[2] >>> 16) & 0xFF);
        b3 = q0(b3) ^ ((l[2] >>> 24) & 0xFF);
        // Stage P_2: [0,1,0,1]
        b0 = q0(b0) ^ (l[1] & 0xFF);
        b1 = q1(b1) ^ ((l[1] >>> 8) & 0xFF);
        b2 = q0(b2) ^ ((l[1] >>> 16) & 0xFF);
        b3 = q1(b3) ^ ((l[1] >>> 24) & 0xFF);
        // Stage P_1: [0,0,1,1]
        b0 = q0(b0) ^ (l[0] & 0xFF);
        b1 = q0(b1) ^ ((l[0] >>> 8) & 0xFF);
        b2 = q1(b2) ^ ((l[0] >>> 16) & 0xFF);
        b3 = q1(b3) ^ ((l[0] >>> 24) & 0xFF);
        // Stage P_0: [1,0,1,0] multiplied by MDS columns 0,1,2,3
        return MDS_COL0[q1(b0)] ^ MDS_COL1[q0(b1)] ^ MDS_COL2[q1(b2)] ^ MDS_COL3[q0(b3)];
    }

    private int gFunc(int x) {
        return sBox[x & 0xFF]
                ^ sBox[256 + ((x >>> 8) & 0xFF)]
                ^ sBox[512 + ((x >>> 16) & 0xFF)]
                ^ sBox[768 + ((x >>> 24) & 0xFF)];
    }

    public void encryptBlock(byte[] in, int inOff, byte[] out, int outOff) {
        int r0 = Bytes.readI32LE(in, inOff) ^ subKeys[0];
        int r1 = Bytes.readI32LE(in, inOff + 4) ^ subKeys[1];
        int r2 = Bytes.readI32LE(in, inOff + 8) ^ subKeys[2];
        int r3 = Bytes.readI32LE(in, inOff + 12) ^ subKeys[3];
        for (int i = 0; i < 16; i++) {
            int t0 = gFunc(r0);
            int t1 = gFunc(Integer.rotateLeft(r1, 8));
            int f0 = t0 + t1 + subKeys[2 * i + 8];
            int f1 = t0 + 2 * t1 + subKeys[2 * i + 9];
            int n2 = Integer.rotateRight(r2 ^ f0, 1);
            int n3 = Integer.rotateLeft(r3, 1) ^ f1;
            r2 = r0; r3 = r1; r0 = n2; r1 = n3;
        }
        Bytes.writeI32LE(out, outOff, r2 ^ subKeys[4]);
        Bytes.writeI32LE(out, outOff + 4, r3 ^ subKeys[5]);
        Bytes.writeI32LE(out, outOff + 8, r0 ^ subKeys[6]);
        Bytes.writeI32LE(out, outOff + 12, r1 ^ subKeys[7]);
    }

    public void decryptBlock(byte[] in, int inOff, byte[] out, int outOff) {
        int r0 = Bytes.readI32LE(in, inOff) ^ subKeys[4];
        int r1 = Bytes.readI32LE(in, inOff + 4) ^ subKeys[5];
        int r2 = Bytes.readI32LE(in, inOff + 8) ^ subKeys[6];
        int r3 = Bytes.readI32LE(in, inOff + 12) ^ subKeys[7];
        for (int i = 15; i >= 0; i--) {
            int t0 = gFunc(r0);
            int t1 = gFunc(Integer.rotateLeft(r1, 8));
            int f0 = t0 + t1 + subKeys[2 * i + 8];
            int f1 = t0 + 2 * t1 + subKeys[2 * i + 9];
            int n2 = Integer.rotateLeft(r2, 1) ^ f0;
            int n3 = Integer.rotateRight(r3 ^ f1, 1);
            r2 = r0; r3 = r1; r0 = n2; r1 = n3;
        }
        Bytes.writeI32LE(out, outOff, r2 ^ subKeys[0]);
        Bytes.writeI32LE(out, outOff + 4, r3 ^ subKeys[1]);
        Bytes.writeI32LE(out, outOff + 8, r0 ^ subKeys[2]);
        Bytes.writeI32LE(out, outOff + 12, r1 ^ subKeys[3]);
    }

    public byte[] encryptCbcPkcs7(byte[] iv16, byte[] plaintext) {
        if (iv16 == null || iv16.length < 16) {
            throw new IllegalArgumentException("Twofish CBC requires 16-byte IV");
        }
        if (plaintext == null) {
            throw new IllegalArgumentException("Null plaintext");
        }
        int pad = 16 - (plaintext.length % 16);
        byte[] padded = Arrays.copyOf(plaintext, plaintext.length + pad);
        Arrays.fill(padded, plaintext.length, padded.length, (byte) pad);
        byte[] out = new byte[padded.length];
        byte[] prev = Arrays.copyOf(iv16, 16);
        byte[] blk = new byte[16];
        for (int off = 0; off < padded.length; off += 16) {
            for (int i = 0; i < 16; i++) blk[i] = (byte) (padded[off + i] ^ prev[i]);
            encryptBlock(blk, 0, out, off);
            System.arraycopy(out, off, prev, 0, 16);
        }
        Bytes.wipe(padded);
        Bytes.wipe(blk);
        Bytes.wipe(prev);
        return out;
    }

    public byte[] decryptCbcPkcs7(byte[] iv16, byte[] ciphertext) {
        if (iv16 == null || iv16.length < 16) {
            throw new IllegalArgumentException("Twofish CBC requires 16-byte IV");
        }
        if (ciphertext == null || ciphertext.length == 0 || (ciphertext.length % 16) != 0) {
            throw new IllegalArgumentException("Invalid Twofish CBC length");
        }
        byte[] out = new byte[ciphertext.length];
        byte[] prev = Arrays.copyOf(iv16, 16);
        byte[] dec = new byte[16];
        for (int off = 0; off < ciphertext.length; off += 16) {
            decryptBlock(ciphertext, off, dec, 0);
            for (int i = 0; i < 16; i++) out[off + i] = (byte) (dec[i] ^ prev[i]);
            System.arraycopy(ciphertext, off, prev, 0, 16);
        }
        Bytes.wipe(dec);
        Bytes.wipe(prev);
        int pad = out[out.length - 1] & 0xFF;
        if (pad < 1 || pad > 16 || pad > out.length) {
            Bytes.wipe(out);
            throw new IllegalArgumentException("Invalid PKCS7 padding");
        }
        for (int i = out.length - pad; i < out.length; i++) {
            if ((out[i] & 0xFF) != pad) {
                Bytes.wipe(out);
                throw new IllegalArgumentException("Bad PKCS7 padding");
            }
        }
        byte[] res = Arrays.copyOf(out, out.length - pad);
        Bytes.wipe(out);
        return res;
    }

    public void wipe() {
        Arrays.fill(subKeys, 0);
        Arrays.fill(sBox, 0);
    }
}
