/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 * Salsa20/20 stream cipher (32-byte key, 8-byte nonce, 64-bit LE counter) for KDBX 3.1 inner stream.
 */
package com.lytso.vault.crypto;

public final class Salsa20 {
    private static final int C0 = 0x61707865;
    private static final int C1 = 0x3320646e;
    private static final int C2 = 0x79622d32;
    private static final int C3 = 0x6b206574;

    private final int[] state = new int[16];
    private final byte[] keystream = new byte[64];
    private int ksPos = 64;

    public Salsa20(byte[] key32, byte[] nonce8) {
        if (key32 == null || key32.length != 32) throw new IllegalArgumentException("Key must be 32 bytes");
        if (nonce8 == null || nonce8.length != 8) throw new IllegalArgumentException("Nonce must be 8 bytes");
        state[0] = C0;
        state[1] = Bytes.readI32LE(key32, 0);
        state[2] = Bytes.readI32LE(key32, 4);
        state[3] = Bytes.readI32LE(key32, 8);
        state[4] = Bytes.readI32LE(key32, 12);
        state[5] = C1;
        state[6] = Bytes.readI32LE(nonce8, 0);
        state[7] = Bytes.readI32LE(nonce8, 4);
        state[8] = 0;
        state[9] = 0;
        state[10] = C2;
        state[11] = Bytes.readI32LE(key32, 16);
        state[12] = Bytes.readI32LE(key32, 20);
        state[13] = Bytes.readI32LE(key32, 24);
        state[14] = Bytes.readI32LE(key32, 28);
        state[15] = C3;
    }

    private static int rotl(int x, int n) {
        return (x << n) | (x >>> (32 - n));
    }

    private void nextBlock() {
        int[] x = new int[16];
        System.arraycopy(state, 0, x, 0, 16);
        for (int i = 0; i < 10; i++) {
            // column round
            x[4] ^= rotl(x[0] + x[12], 7);  x[8] ^= rotl(x[4] + x[0], 9);
            x[12] ^= rotl(x[8] + x[4], 13); x[0] ^= rotl(x[12] + x[8], 18);
            x[9] ^= rotl(x[5] + x[1], 7);   x[13] ^= rotl(x[9] + x[5], 9);
            x[1] ^= rotl(x[13] + x[9], 13); x[5] ^= rotl(x[1] + x[13], 18);
            x[14] ^= rotl(x[10] + x[6], 7); x[2] ^= rotl(x[14] + x[10], 9);
            x[6] ^= rotl(x[2] + x[14], 13); x[10] ^= rotl(x[6] + x[2], 18);
            x[3] ^= rotl(x[15] + x[11], 7); x[7] ^= rotl(x[3] + x[15], 9);
            x[11] ^= rotl(x[7] + x[3], 13); x[15] ^= rotl(x[11] + x[7], 18);
            // row round
            x[1] ^= rotl(x[0] + x[3], 7);   x[2] ^= rotl(x[1] + x[0], 9);
            x[3] ^= rotl(x[2] + x[1], 13);  x[0] ^= rotl(x[3] + x[2], 18);
            x[6] ^= rotl(x[5] + x[4], 7);   x[7] ^= rotl(x[6] + x[5], 9);
            x[4] ^= rotl(x[7] + x[6], 13);  x[5] ^= rotl(x[4] + x[7], 18);
            x[11] ^= rotl(x[10] + x[9], 7); x[8] ^= rotl(x[11] + x[10], 9);
            x[9] ^= rotl(x[8] + x[11], 13); x[10] ^= rotl(x[9] + x[8], 18);
            x[12] ^= rotl(x[15] + x[14], 7);x[13] ^= rotl(x[12] + x[15], 9);
            x[14] ^= rotl(x[13] + x[12], 13);x[15] ^= rotl(x[14] + x[13], 18);
        }
        for (int i = 0; i < 16; i++) {
            Bytes.writeI32LE(keystream, i * 4, x[i] + state[i]);
        }
        state[8]++;
        if (state[8] == 0) state[9]++;
        ksPos = 0;
    }

    public byte[] process(byte[] input) {
        byte[] out = new byte[input.length];
        for (int i = 0; i < input.length; i++) {
            if (ksPos >= 64) nextBlock();
            out[i] = (byte) (input[i] ^ keystream[ksPos++]);
        }
        return out;
    }

    public void wipe() {
        java.util.Arrays.fill(state, 0);
        Bytes.wipe(keystream);
    }
}
