/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 * Catches uncaught exceptions on any thread, records a non-secret diagnostic report
 * (zero passwords, vault names, URIs or entry data), and opens CrashActivity in `:crash`.
 */
package com.lytso.vault.core;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.Process;
import android.os.SystemClock;

import com.lytso.vault.ui.CrashActivity;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Deque;
import java.util.Locale;

public final class CrashHandler {
    private static final String CRASH_PROCESS_SUFFIX = ":crash";
    private static final int MAX_REPORT_CHARS = 120_000;
    private static final int MAX_BREADCRUMBS = 12;

    private static final Deque<String> BREADCRUMBS = new ArrayDeque<String>();
    private static volatile boolean inForeground = false;
    private static volatile int startedCount = 0;

    private CrashHandler() {}

    public static void install(final Application app) {
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        if (isCrashProcess(app)) return;
        try {
            app.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
                @Override public void onActivityCreated(Activity a, Bundle b) { addCrumb("create " + a.getClass().getSimpleName()); }
                @Override public void onActivityStarted(Activity a) { startedCount++; inForeground = true; }
                @Override public void onActivityResumed(Activity a) { addCrumb("resume " + a.getClass().getSimpleName()); }
                @Override public void onActivityPaused(Activity a) {}
                @Override public void onActivityStopped(Activity a) { startedCount = Math.max(0, startedCount - 1); inForeground = startedCount > 0; }
                @Override public void onActivitySaveInstanceState(Activity a, Bundle b) {}
                @Override public void onActivityDestroyed(Activity a) {}
            });
        } catch (Throwable ignored) {}

        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override public void uncaughtException(Thread t, Throwable e) {
                boolean shown = false;
                try {
                    File out = reportFile(app);
                    File parent = out.getParentFile();
                    if (parent != null && !parent.exists()) parent.mkdirs();
                    String report = buildReport(app, t, e);
                    FileOutputStream fos = new FileOutputStream(out, false);
                    fos.write(report.getBytes(StandardCharsets.UTF_8));
                    fos.flush();
                    fos.close();

                    Intent i = new Intent(app, CrashActivity.class);
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                    app.startActivity(i);
                    shown = true;
                } catch (Throwable ignored) {}
                if (!shown) {
                    if (prev != null) prev.uncaughtException(t, e);
                    return;
                }
                Process.killProcess(Process.myPid());
                System.exit(10);
            }
        });
    }

    private static synchronized void addCrumb(String line) {
        if (BREADCRUMBS.size() >= MAX_BREADCRUMBS) BREADCRUMBS.removeFirst();
        BREADCRUMBS.addLast(line);
    }

    private static synchronized String formatCrumbs() {
        if (BREADCRUMBS.isEmpty()) return "  none";
        StringBuilder sb = new StringBuilder();
        for (String c : BREADCRUMBS) sb.append("  ").append(c).append('\n');
        return sb.toString().trim();
    }

    public static boolean isCrashProcess(Context ctx) {
        try {
            if (Build.VERSION.SDK_INT >= 28) {
                String n = Application.getProcessName();
                return n != null && n.endsWith(CRASH_PROCESS_SUFFIX);
            }
            FileInputStream fis = new FileInputStream("/proc/self/cmdline");
            byte[] b = new byte[256];
            int n = fis.read(b);
            fis.close();
            if (n <= 0) return false;
            String s = new String(b, 0, n, StandardCharsets.UTF_8).replace("\0", "");
            return s.endsWith(CRASH_PROCESS_SUFFIX);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static File reportFile(Context ctx) {
        return new File(new File(ctx.getFilesDir(), "crash"), "last_crash.txt");
    }

    public static String scrub(String raw) {
        if (raw == null) return "";
        // Strip accidental otpauth secrets or document URIs so nothing sensitive can leave the device.
        String out = raw.replaceAll("otpauth://[^\\s\"')]+", "otpauth://[redacted]");
        out = out.replaceAll("content://[^\\s\"')]+", "content://[redacted]");
        out = out.replaceAll("file:///[^\\s\"')]+", "file://[redacted]");
        return out;
    }

    private static String buildReport(Context ctx, Thread thread, Throwable err) {
        String trace;
        try {
            StringWriter sw = new StringWriter();
            err.printStackTrace(new PrintWriter(sw));
            trace = sw.toString();
        } catch (Throwable t2) {
            trace = String.valueOf(err);
        }
        StringBuilder sb = new StringBuilder();
        sb.append("LytsoVault crash report\n");
        sb.append("Time: ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(new Date())).append('\n');
        try {
            android.content.pm.PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            sb.append("App: ").append(pi.versionName).append(" (").append(
                    Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode).append(")\n");
        } catch (Throwable ignored) {
            sb.append("App: unknown\n");
        }
        sb.append("Package: ").append(ctx.getPackageName()).append('\n');
        sb.append("Android: ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append(")\n");
        sb.append("Device: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n');
        sb.append("CPU: ").append(joinAbis()).append('\n');
        sb.append("Thread: ").append(thread != null ? thread.getName() : "unknown").append('\n');
        try {
            long upMs = SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime();
            sb.append("Uptime: ").append(formatDur(upMs)).append('\n');
        } catch (Throwable ignored) {}
        sb.append("On screen: ").append(inForeground ? "yes" : "no").append('\n');
        try {
            Runtime rt = Runtime.getRuntime();
            long mb = 1024L * 1024L;
            sb.append("Memory: used ").append((rt.totalMemory() - rt.freeMemory()) / mb)
                    .append(" MB of max ").append(rt.maxMemory() / mb).append(" MB\n");
            ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null) {
                ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
                am.getMemoryInfo(mi);
                sb.append("Phone memory: ").append(mi.availMem / mb).append(" MB free of ")
                        .append(mi.totalMem / mb).append(" MB (low=").append(mi.lowMemory).append(")\n");
            }
        } catch (Throwable ignored) {}
        try {
            long mb = 1024L * 1024L;
            sb.append("Storage: ").append(ctx.getFilesDir().getUsableSpace() / mb).append(" MB free of ")
                    .append(ctx.getFilesDir().getTotalSpace() / mb).append(" MB\n");
        } catch (Throwable ignored) {}
        sb.append("Last screens (oldest first):\n  ").append(formatCrumbs()).append("\n\n");
        sb.append(scrub(trace));
        String full = sb.toString();
        return full.length() > MAX_REPORT_CHARS ? full.substring(0, MAX_REPORT_CHARS) + "\n… (cut)" : full;
    }

    private static String joinAbis() {
        try {
            String[] abis = Build.SUPPORTED_ABIS;
            if (abis == null || abis.length == 0) return "unknown";
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < abis.length; i++) {
                if (i > 0) sb.append(", ");
                sb.append(abis[i]);
            }
            return sb.toString();
        } catch (Throwable ignored) {
            return "unknown";
        }
    }

    private static String formatDur(long ms) {
        long s = Math.max(0L, ms / 1000L);
        if (s < 60) return s + " s";
        if (s < 3600) return (s / 60) + " min " + (s % 60) + " s";
        return (s / 3600) + " h " + ((s % 3600) / 60) + " min";
    }
}
