/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 */
package com.lytso.vault.kdbx;

import com.lytso.vault.crypto.Bytes;

public final class KdbxConstants {
    public static final int SIG1 = 0x9AA2D903;
    public static final int SIG2 = 0xB54BFB67;

    public static final int VERSION_3_1 = 0x00030001;
    public static final int VERSION_4_0 = 0x00040000;
    public static final int VERSION_4_1 = 0x00040001;

    // Outer Header Field IDs
    public static final int HDR_END = 0;
    public static final int HDR_COMMENT = 1;
    public static final int HDR_CIPHER_ID = 2;
    public static final int HDR_COMPRESSION_FLAGS = 3;
    public static final int HDR_MASTER_SEED = 4;
    public static final int HDR_TRANSFORM_SEED = 5;   // KDBX 3.1
    public static final int HDR_TRANSFORM_ROUNDS = 6; // KDBX 3.1
    public static final int HDR_ENCRYPTION_IV = 7;
    public static final int HDR_PROTECTED_STREAM_KEY = 8; // KDBX 3.1
    public static final int HDR_STREAM_START_BYTES = 9;   // KDBX 3.1
    public static final int HDR_INNER_RANDOM_STREAM_ID = 10; // KDBX 3.1
    public static final int HDR_KDF_PARAMETERS = 11;      // KDBX 4.x
    public static final int HDR_PUBLIC_CUSTOM_DATA = 12;  // KDBX 4.x

    // Inner Header Field IDs (KDBX 4.x)
    public static final int IHDR_END = 0;
    public static final int IHDR_INNER_RANDOM_STREAM_ID = 1;
    public static final int IHDR_INNER_RANDOM_STREAM_KEY = 2;
    public static final int IHDR_BINARY = 3;

    // Random Stream IDs
    public static final int STREAM_NONE = 0;
    public static final int STREAM_SALSA20 = 2;
    public static final int STREAM_CHACHA20 = 3;

    public static final byte[] SALSA20_NONCE = Bytes.fromHex("e830094b97205d2a");

    // Payload Cipher UUIDs (16 bytes)
    public static final byte[] CIPHER_AES = Bytes.fromHex("31c1f2e6bf714350be5805216afc5aff");
    public static final byte[] CIPHER_TWOFISH = Bytes.fromHex("ad68f29f576f4bb9a36ad47af965346c");
    public static final byte[] CIPHER_CHACHA20 = Bytes.fromHex("d6038a2b8b6f4cb5a524339a31dbb59a");

    // KDF UUIDs (KDBX 4.x)
    public static final byte[] KDF_AES_KDBX4 = Bytes.fromHex("c9d9f39a628a4460bf740d08c18a4fea");
    public static final byte[] KDF_ARGON2D = Bytes.fromHex("ef636ddf8c29444b91f7a9a403e30a0c");
    public static final byte[] KDF_ARGON2ID = Bytes.fromHex("9e298b1956db4773b23dfc3ec6f0a1e6");

    // Seconds between 0001-01-01T00:00:00Z and 1970-01-01T00:00:00Z (.NET DateTime epoch)
    public static final long DOTNET_EPOCH_OFFSET_SEC = 62135596800L;

    public static final int BLOCK_SIZE = 1024 * 1024; // 1 MiB

    private KdbxConstants() {}
}
