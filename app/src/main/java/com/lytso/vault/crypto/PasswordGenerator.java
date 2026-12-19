/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 */
package com.lytso.vault.crypto;

import java.security.SecureRandom;

public final class PasswordGenerator {
    private static final SecureRandom RNG = new SecureRandom();
    private static final String UPPER = "ABCDEFGHIJKLMNOPQRSTUVWXYZ";
    private static final String LOWER = "abcdefghijklmnopqrstuvwxyz";
    private static final String DIGITS = "0123456789";
    private static final String SYMBOLS = "!@#$%^&*()-_=+[]{}|;:,.<>?";
    private static final String AMBIG = "O0Il1|";

    private static final String[] WORDS = {
        "anchor","atlas","amber","argon","arrow","audio","azure","badge","basalt","beacon",
        "binary","blade","bloom","bolt","border","brass","breeze","brick","bridge","bronze",
        "cable","cache","cairo","camel","canopy","canvas","carbon","cedar","celtic","charge",
        "cipher","circle","citadel","cliff","cloud","clover","cobalt","comet","copper","coral",
        "core","cortex","cosmos","crater","crest","crimson","crown","crystal","current","cyber",
        "dagger","delta","desert","dial","diamond","drift","dune","echo","edge","ember",
        "emerald","engine","epoch","ether","falcon","fathom","fiber","field","flame","flash",
        "flint","forge","fort","fossil","frost","fusion","galaxy","gamma","gate","ghost",
        "glacier","glyph","granite","graph","grid","guard","harbor","hawk","hazel","helix",
        "horizon","hunter","hydra","ice","index","indigo","ion","iron","island","ivory",
        "jade","jasper","jet","joker","jungle","kappa","kernel","key","knight","krypton",
        "lagoon","lance","laser","latch","laurel","lava","ledge","legend","lemon","lens",
        "light","linen","lion","lithium","lock","locus","logic","lotus","lunar","lynx",
        "magnet","maple","marble","marine","matrix","meadow","mercury","mesa","metal","meteor",
        "mint","mirror","mist","modern","monolith","moon","moss","motion","nexus","night",
        "nimbus","noble","node","nordic","nova","oak","oasis","obsidian","ocean","omega",
        "onyx","opal","orbit","orchid","origin","otter","oxide","ozone","palm","panda",
        "panel","panther","paper","pass","patch","path","peak","pearl","pebble","phase",
        "phoenix","photon","pilot","pine","pivot","pixel","planet","plasma","plume","polar",
        "portal","power","prism","pulse","pyramid","quartz","quest","quick","radar","radius",
        "rapid","raven","reactor","reef","relay","ridge","ring","river","rocket","root",
        "rose","router","ruby","rune","saber","saffron","sage","sail","salt","sand",
        "saturn","scale","scope","seal","sector","seed","sensor","shadow","shard","shield",
        "signal","silk","silver","slate","smoke","solar","solid","sonic","spark","sphere",
        "spire","spring","spruce","stable","stack","star","static","steel","stone","storm",
        "stream","stride","string","summit","sun","surge","swift","sword","symbol","synth",
        "tango","temple","terra","thorn","thread","thunder","tide","tiger","timber","titan",
        "token","torch","tower","trace","track","trail","trench","trial","tundra","tunnel",
        "turbo","umber","union","unity","uplink","urban","valley","valve","vault","vector",
        "velvet","vent","vertex","vibe","viper","vision","vivid","void","volt","vortex",
        "wave","willow","wind","winter","wire","wolf","zenith","zero","zinc","zone"
    };

    private PasswordGenerator() {}

    public static String generateChars(int length, boolean upper, boolean lower,
                                       boolean digits, boolean symbols, boolean excludeAmbig) {
        StringBuilder pool = new StringBuilder();
        if (upper) pool.append(UPPER);
        if (lower) pool.append(LOWER);
        if (digits) pool.append(DIGITS);
        if (symbols) pool.append(SYMBOLS);
        if (pool.length() == 0) pool.append(LOWER).append(DIGITS);
        String charset = excludeAmbig ? strip(pool.toString(), AMBIG) : pool.toString();
        if (charset.isEmpty()) charset = LOWER;
        char[] out = new char[Math.max(4, Math.min(128, length))];
        for (int i = 0; i < out.length; i++) {
            out[i] = charset.charAt(RNG.nextInt(charset.length()));
        }
        return new String(out);
    }

    public static String generatePassphrase(int wordCount, String sep) {
        int n = Math.max(3, Math.min(12, wordCount));
        String s = (sep == null || sep.isEmpty()) ? "-" : sep;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) {
            if (i > 0) sb.append(s);
            sb.append(WORDS[RNG.nextInt(WORDS.length)]);
        }
        return sb.toString();
    }

    public static int estimateEntropyBits(String pw) {
        if (pw == null || pw.isEmpty()) return 0;
        boolean hasL = false, hasU = false, hasD = false, hasS = false;
        for (int i = 0; i < pw.length(); i++) {
            char c = pw.charAt(i);
            if (c >= 'a' && c <= 'z') hasL = true;
            else if (c >= 'A' && c <= 'Z') hasU = true;
            else if (c >= '0' && c <= '9') hasD = true;
            else hasS = true;
        }
        int pool = 0;
        if (hasL) pool += 26;
        if (hasU) pool += 26;
        if (hasD) pool += 10;
        if (hasS) pool += 32;
        if (pool <= 1) return 0;
        return (int) Math.round(pw.length() * (Math.log(pool) / Math.log(2.0)));
    }

    private static String strip(String s, String chars) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (chars.indexOf(c) < 0) sb.append(c);
        }
        return sb.toString();
    }
}
