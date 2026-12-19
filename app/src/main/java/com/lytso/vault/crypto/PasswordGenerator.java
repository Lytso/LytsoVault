/*
 * Copyright 2026 Lytso.
 * Copyright 2019-2022 Jeremy Jamet / Kunzisoft (generator feature parity).
 * GPL-3.0-or-later — Part of LytsoVault.
 * Full password & passphrase generator matching KeePassDX options using SecureRandom.
 */
package com.lytso.vault.crypto;

import android.content.Context;

import com.lytso.vault.R;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public final class PasswordGenerator {
    public static final String UPPER = "ABCDEFGHIJKLMNOPQRSTUVWXYZ";
    public static final String LOWER = "abcdefghijklmnopqrstuvwxyz";
    public static final String DIGITS = "0123456789";
    public static final String MINUS = "-";
    public static final String UNDERLINE = "_";
    public static final String SPACE = " ";
    public static final String SPECIALS = "!@#$%^&*+=,.;:/?~`'|\\\"";
    public static final String BRACKETS = "()[]{}<>";
    public static final String AMBIGUOUS = "0Oo1lI|";

    public static final int CASE_LOWER = 0;
    public static final int CASE_UPPER = 1;
    public static final int CASE_TITLE = 2;

    private static final SecureRandom RNG = new SecureRandom();
    private static volatile String[] cachedWords;

    public static String extendedChars() {
        StringBuilder sb = new StringBuilder();
        for (int c = 0xC0; c <= 0xFF; c++) {
            if (c != 0xD7 && c != 0xF7) sb.append((char) c);
        }
        return sb.toString();
    }

    public static final class Options {
        public int length = 20;
        public boolean upper = true;
        public boolean lower = true;
        public boolean digits = true;
        public boolean minus = false;
        public boolean underline = false;
        public boolean space = false;
        public boolean specials = true;
        public boolean brackets = false;
        public boolean extended = false;
        public String considerChars = "";
        public String ignoreChars = "";
        public boolean atLeastOneFromEach = true;
        public boolean excludeAmbiguous = false;
    }

    private PasswordGenerator() {}

    public static String generate(Options o) {
        int len = Math.max(1, Math.min(128, o.length));
        String ignore = (o.ignoreChars == null ? "" : o.ignoreChars) + (o.excludeAmbiguous ? AMBIGUOUS : "");

        List<String> groups = new ArrayList<String>();
        if (o.upper) addFilteredGroup(groups, UPPER, ignore);
        if (o.lower) addFilteredGroup(groups, LOWER, ignore);
        if (o.digits) addFilteredGroup(groups, DIGITS, ignore);
        if (o.minus) addFilteredGroup(groups, MINUS, ignore);
        if (o.underline) addFilteredGroup(groups, UNDERLINE, ignore);
        if (o.space) addFilteredGroup(groups, SPACE, ignore);
        if (o.specials) addFilteredGroup(groups, SPECIALS, ignore);
        if (o.brackets) addFilteredGroup(groups, BRACKETS, ignore);
        if (o.extended) addFilteredGroup(groups, extendedChars(), ignore);
        if (o.considerChars != null && !o.considerChars.isEmpty()) {
            addFilteredGroup(groups, o.considerChars, ignore);
        }
        if (groups.isEmpty()) {
            throw new IllegalArgumentException("Select at least one character group");
        }

        StringBuilder pool = new StringBuilder();
        for (String g : groups) {
            for (int i = 0; i < g.length(); i++) {
                char c = g.charAt(i);
                if (pool.indexOf(String.valueOf(c)) < 0) pool.append(c);
            }
        }
        if (pool.length() == 0) {
            throw new IllegalArgumentException("No usable characters after exclusions");
        }

        char[] out = new char[len];
        List<Integer> positions = new ArrayList<Integer>(len);
        for (int i = 0; i < len; i++) positions.add(i);
        Collections.shuffle(positions, RNG);

        int idx = 0;
        if (o.atLeastOneFromEach) {
            for (String g : groups) {
                if (idx >= len) break;
                out[positions.get(idx++)] = g.charAt(RNG.nextInt(g.length()));
            }
        }
        while (idx < len) {
            out[positions.get(idx++)] = pool.charAt(RNG.nextInt(pool.length()));
        }
        return new String(out);
    }

    public static String generate(int length, boolean upper, boolean lower, boolean digits,
                                  boolean specials, boolean excludeAmbiguous) {
        Options o = new Options();
        o.length = length;
        o.upper = upper;
        o.lower = lower;
        o.digits = digits;
        o.specials = specials;
        o.excludeAmbiguous = excludeAmbiguous;
        return generate(o);
    }

    private static void addFilteredGroup(List<String> groups, String src, String ignore) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < src.length(); i++) {
            char c = src.charAt(i);
            if (ignore.indexOf(c) < 0 && sb.indexOf(String.valueOf(c)) < 0) sb.append(c);
        }
        if (sb.length() > 0) groups.add(sb.toString());
    }

    public static String generatePassphrase(Context ctx, int wordCount, String separator, int wordCase) {
        String[] words = loadWords(ctx);
        return generatePassphrase(words, wordCount, separator, wordCase);
    }

    public static String generatePassphrase(String[] words, int wordCount, String separator, int wordCase) {
        int count = Math.max(2, Math.min(20, wordCount));
        String sep = separator == null ? "-" : separator;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < count; i++) {
            if (i > 0) sb.append(sep);
            String w = words[RNG.nextInt(words.length)];
            if (wordCase == CASE_UPPER) w = w.toUpperCase(Locale.US);
            else if (wordCase == CASE_TITLE && w.length() > 0) {
                w = Character.toUpperCase(w.charAt(0)) + w.substring(1).toLowerCase(Locale.US);
            }
            sb.append(w);
        }
        return sb.toString();
    }

    public static String[] loadWords(Context ctx) {
        String[] local = cachedWords;
        if (local != null) return local;
        synchronized (PasswordGenerator.class) {
            if (cachedWords != null) return cachedWords;
            List<String> list = new ArrayList<String>(1300);
            try {
                InputStream in = ctx.getResources().openRawResource(R.raw.eff_words);
                BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
                String line;
                while ((line = br.readLine()) != null) {
                    String w = line.trim();
                    if (!w.isEmpty()) list.add(w);
                }
                br.close();
            } catch (Throwable ignored) {}
            if (list.isEmpty()) {
                Collections.addAll(list, FALLBACK_WORDS);
            }
            cachedWords = list.toArray(new String[0]);
            return cachedWords;
        }
    }

    public static int estimatePassphraseBits(int wordCount, int dictionarySize) {
        if (wordCount <= 0 || dictionarySize <= 1) return 0;
        return (int) Math.round(wordCount * (Math.log(dictionarySize) / Math.log(2.0)));
    }

    public static int estimateEntropyBits(String pw) {
        if (pw == null || pw.isEmpty()) return 0;
        boolean hasL = false, hasU = false, hasD = false, hasS = false, hasSp = false, hasExt = false;
        for (int i = 0; i < pw.length(); i++) {
            char c = pw.charAt(i);
            if (c >= 'a' && c <= 'z') hasL = true;
            else if (c >= 'A' && c <= 'Z') hasU = true;
            else if (c >= '0' && c <= '9') hasD = true;
            else if (c == ' ') hasSp = true;
            else if (c > 127) hasExt = true;
            else hasS = true;
        }
        int pool = 0;
        if (hasL) pool += 26;
        if (hasU) pool += 26;
        if (hasD) pool += 10;
        if (hasS) pool += 32;
        if (hasSp) pool += 1;
        if (hasExt) pool += 64;
        if (pool == 0) return 0;
        return (int) Math.round(pw.length() * (Math.log(pool) / Math.log(2.0)));
    }

    private static final String[] FALLBACK_WORDS = {
        "anchor", "atlas", "badge", "basin", "beacon", "blade", "bloom", "border",
        "breeze", "bridge", "bronze", "canyon", "carbon", "castle", "cedar", "cipher",
        "cobalt", "comet", "compass", "copper", "coral", "crater", "crimson", "crystal",
        "dagger", "delta", "desert", "drift", "eagle", "ember", "falcon", "flint",
        "forest", "forge", "frost", "galaxy", "glacier", "granite", "harbor", "horizon",
        "iron", "island", "ivory", "jasper", "kernel", "lantern", "ledger", "lumen",
        "lunar", "magnet", "maple", "matrix", "meadow", "mercury", "meteor", "mirror",
        "nebula", "nectar", "nordic", "oak", "obsidian", "ocean", "onyx", "orbit",
        "osprey", "oxide", "palm", "pebble", "phoenix", "pine", "planet", "plasma",
        "prism", "pulse", "quartz", "radar", "raven", "reef", "ridge", "ripple",
        "river", "rocket", "ruby", "saddle", "saffron", "sage", "saturn", "scout",
        "shadow", "shield", "silver", "siren", "slate", "solar", "sonar", "spark",
        "sphere", "spiral", "spruce", "steel", "stone", "storm", "strata", "summit",
        "surge", "swift", "symbol", "tango", "tempo", "terra", "thistle", "thunder",
        "tiger", "timber", "titan", "token", "torch", "trail", "tundra", "turbo",
        "umbra", "union", "valley", "vector", "velvet", "vertex", "vortex", "willow",
        "winter", "zenith", "zephyr", "zinc"
    };
}
