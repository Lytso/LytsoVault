/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 */
package com.lytso.vault.crypto;

public final class NativeArgon2 {
    public static final int TYPE_D = 0;
    public static final int TYPE_ID = 2;

    public interface Provider {
        byte[] transform(int type, byte[] password, byte[] salt, int parallelism,
                         int memoryKiB, int iterations, byte[] secretKey,
                         byte[] associatedData, int version);
    }

    private static volatile boolean loaded = false;
    private static volatile Provider overrideProvider = null;

    private NativeArgon2() {}

    public static void setTestProvider(Provider provider) {
        overrideProvider = provider;
    }

    private static void ensureLoaded() {
        if (!loaded) {
            synchronized (NativeArgon2.class) {
                if (!loaded) {
                    System.loadLibrary("argon2");
                    loaded = true;
                }
            }
        }
    }

    public static byte[] transform(int type, byte[] password, byte[] salt, int parallelism,
                                     int memoryKiB, int iterations, byte[] secretKey,
                                     byte[] associatedData, int version) {
        Provider p = overrideProvider;
        if (p != null) {
            return p.transform(type, password, salt, parallelism, memoryKiB, iterations,
                    secretKey, associatedData, version);
        }
        ensureLoaded();
        return nTransformKey(type, password, salt, parallelism, memoryKiB, iterations,
                secretKey, associatedData, version);
    }

    private static native byte[] nTransformKey(int type, byte[] password, byte[] salt,
                                               int parallelism, int memory, int iterations,
                                               byte[] secretKey, byte[] associatedData, int version);
}
