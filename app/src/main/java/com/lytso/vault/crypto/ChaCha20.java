/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 * RFC 7539 / RFC 8439 ChaCha20 stream cipher (32-byte key, 12-byte nonce, 32-bit LE counter).
 */
package com.lytso.vault.crypto;

public final class ChaCha20 {
    private static final int C0 = 0x61707865;
    private static final int C1 = 0x3320646e;
    private static final int C2 = 0x79622d32;
    private static final int C3 = 0x6b206574;

    private final int[] state = new int[16];
    private final byte[] keystream = new byte[64];
    private int ksPos = 64;

    public ChaCha20(byte[] key32, byte[] nonce12, int initialCounter) {
        if (key32 == null || key32.length != 32) throw new IllegalArgumentException("Key must be 32 bytes");
        if (nonce12 == null || nonce12.length != 12) throw new IllegalArgumentException("Nonce must be 12 bytes");
        state[0] = C0;
        state[1] = C1;
        state[2] = C2;
        state[3] = C3;
        for (int i = 0; i < 8; i++) state[4 + i] = Bytes.readI32LE(key32, i * 4);
        state[12] = initialCounter;
        state[13] = Bytes.readI32LE(nonce12, 0);
        state[14] = Bytes.readI32LE(nonce12, 4);
        state[15] = Bytes.readI32LE(nonce12, 8);
    }

    public ChaCha20(byte[] key32, byte[] nonce12) {
        this(key32, nonce12, 0);
    }

    private static int rotl(int x, int n) {
        return (x << n) | (x >>> (32 - n));
    }

    private static void qr(int[] x, int a, int b, int c, int d) {
        x[a] += x[b]; x[d] = rotl(x[d] ^ x[a], 16);
        x[c] += x[d]; x[b] = rotl(x[b] ^ x[c], 12);
        x[a] += x[b]; x[d] = rotl(x[d] ^ x[a], 8);
        x[c] += x[d]; x[b] = rotl(x[b] ^ x[c], 7);
    }

    private void nextBlock() {
        int[] w = new int[16];
        System.arraycopy(state, 0, w, 0, 16);
        for (int i = 0; i < 10; i++) {
            qr(w, 0, 4, 8, 12);
            qr(w, 1, 5, 9, 13);
            qr(w, 2, 6, 10, 14);
            qr(w, 3, 7, 11, 15);
            qr(w, 0, 5, 10, 15);
            qr(w, 1, 6, 11, 12);
            qr(w, 2, 7, 8, 13);
            qr(w, 3, 4, 9, 14);
        }
        for (int i = 0; i < 16; i++) {
            Bytes.writeI32LE(keystream, i * 4, w[i] + state[i]);
        }
        state[12]++;
        ksPos = 0;
    }

    public void process(byte[] input, int inOff, int len, byte[] output, int outOff) {
        for (int i = 0; i < len; i++) {
            if (ksPos >= 64) nextBlock();
            output[outOff + i] = (byte) (input[inOff + i] ^ keystream[ksPos++]);
        }
    }

    public byte[] process(byte[] input) {
        byte[] out = new byte[input.length];
        process(input, 0, input.length, out, 0);
        return out;
    }

    public void wipe() {
        java.util.Arrays.fill(state, 0);
        Bytes.wipe(keystream);
    }
}
