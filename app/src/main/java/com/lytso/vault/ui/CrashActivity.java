/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 * Isolated `:crash` process recovery screen: shows scrubbed error summary, copies report,
 * shares, restarts cleanly, or opens a pre-filled GitHub Issue on Lytso/LytsoVault.
 */
package com.lytso.vault.ui;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.lytso.vault.R;
import com.lytso.vault.core.CrashHandler;

import java.io.File;
import java.io.FileInputStream;
import java.nio.charset.StandardCharsets;

public final class CrashActivity extends Activity {
    private static final String ISSUES_URL = "https://github.com/Lytso/LytsoVault/issues/new";
    private static final int MAX_URL_CHARS = 7500;

    private String report = "";
    private String errorLine = "";
    private boolean showDetails = false;

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(UiKit.wrapLocale(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        final VaultTheme theme = VaultTheme.apply(this);
        report = loadReport();
        errorLine = extractErrorLine(report);

        ScrollView scroll = new ScrollView(this);
        LinearLayout body = UiKit.vbox(this);
        body.setGravity(Gravity.CENTER_HORIZONTAL);
        body.setPadding(UiKit.dp(this, 22), UiKit.dp(this, 36), UiKit.dp(this, 22), UiKit.dp(this, 28));

        FrameLayout badge = new FrameLayout(this);
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setColor(VaultTheme.withAlpha(theme.danger, 36));
        badgeBg.setCornerRadius(UiKit.dp(this, 20));
        badgeBg.setStroke(Math.max(1, UiKit.dp(this, 1)), VaultTheme.withAlpha(theme.danger, 120));
        badge.setBackground(badgeBg);
        VectorIconView bug = new VectorIconView(this, VectorIconView.ICON_BUG, theme.danger);
        badge.addView(bug, new FrameLayout.LayoutParams(UiKit.dp(this, 34), UiKit.dp(this, 34), Gravity.CENTER));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(UiKit.dp(this, 68), UiKit.dp(this, 68));
        blp.bottomMargin = UiKit.dp(this, 18);
        body.addView(badge, blp);

        TextView tvTitle = UiKit.text(this, getString(R.string.crash_title), 21, theme.text, true);
        tvTitle.setGravity(Gravity.CENTER);
        body.addView(tvTitle, UiKit.matchWrap(0, UiKit.dp(this, 8)));

        TextView tvSub = UiKit.text(this, getString(R.string.crash_subtitle), 13.5f, theme.textDim, false);
        tvSub.setGravity(Gravity.CENTER);
        body.addView(tvSub, UiKit.matchWrap(0, UiKit.dp(this, 18)));

        if (!errorLine.isEmpty()) {
            LinearLayout errCard = UiKit.vbox(this);
            GradientDrawable ebg = new GradientDrawable();
            ebg.setColor(VaultTheme.withAlpha(theme.danger, 26));
            ebg.setCornerRadius(UiKit.dp(this, 14));
            ebg.setStroke(Math.max(1, UiKit.dp(this, 1)), VaultTheme.withAlpha(theme.danger, 95));
            errCard.setBackground(ebg);
            errCard.setPadding(UiKit.dp(this, 14), UiKit.dp(this, 12), UiKit.dp(this, 14), UiKit.dp(this, 12));
            TextView tvErr = UiKit.mono(this, errorLine, 12f, theme.danger, true);
            tvErr.setMaxLines(4);
            tvErr.setTextIsSelectable(true);
            errCard.addView(tvErr);
            body.addView(errCard, UiKit.matchWrap(0, UiKit.dp(this, 20)));
        }

        Button btnReport = UiKit.primaryBtn(this, theme, getString(R.string.crash_btn_github));
        btnReport.setOnClickListener(v -> reportOnGitHub());
        body.addView(btnReport, UiKit.matchWrap(0, UiKit.dp(this, 10)));

        LinearLayout row1 = UiKit.hbox(this);
        Button btnCopy = UiKit.secondaryBtn(this, theme, getString(R.string.btn_copy));
        btnCopy.setOnClickListener(v -> {
            if (copyReport()) Toast.makeText(this, R.string.crash_copied, Toast.LENGTH_SHORT).show();
        });
        LinearLayout.LayoutParams r1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        r1.rightMargin = UiKit.dp(this, 10);
        Button btnShare = UiKit.secondaryBtn(this, theme, getString(R.string.crash_btn_share));
        btnShare.setOnClickListener(v -> shareReport());
        row1.addView(btnCopy, r1);
        row1.addView(btnShare, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        body.addView(row1, UiKit.matchWrap(0, UiKit.dp(this, 10)));

        LinearLayout row2 = UiKit.hbox(this);
        Button btnRestart = UiKit.secondaryBtn(this, theme, getString(R.string.crash_btn_restart));
        btnRestart.setOnClickListener(v -> restartApp());
        LinearLayout.LayoutParams r2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        r2.rightMargin = UiKit.dp(this, 10);
        Button btnClose = UiKit.secondaryBtn(this, theme, getString(R.string.crash_btn_close));
        btnClose.setTextColor(theme.textDim);
        btnClose.setOnClickListener(v -> finishAndRemoveTask());
        row2.addView(btnRestart, r2);
        row2.addView(btnClose, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        body.addView(row2, UiKit.matchWrap(0, UiKit.dp(this, 16)));

        TextView tvNote = UiKit.text(this, getString(R.string.crash_privacy_note), 12f, theme.textDim, false);
        tvNote.setGravity(Gravity.CENTER);
        body.addView(tvNote, UiKit.matchWrap(0, UiKit.dp(this, 12)));

        final LinearLayout detailsBox = UiKit.card(this, theme, false);
        detailsBox.setVisibility(View.GONE);
        HorizontalScrollView hsv = new HorizontalScrollView(this);
        TextView tvLog = UiKit.mono(this, report, 11f, theme.textDim, false);
        tvLog.setTextIsSelectable(true);
        hsv.addView(tvLog);
        detailsBox.addView(hsv);

        final Button btnDetails = UiKit.secondaryBtn(this, theme, getString(R.string.crash_show_details));
        btnDetails.setOnClickListener(v -> {
            showDetails = !showDetails;
            detailsBox.setVisibility(showDetails ? View.VISIBLE : View.GONE);
            btnDetails.setText(showDetails ? R.string.crash_hide_details : R.string.crash_show_details);
        });
        body.addView(btnDetails, UiKit.matchWrap(0, UiKit.dp(this, 10)));
        body.addView(detailsBox, UiKit.matchWrap(0, UiKit.dp(this, 16)));

        scroll.addView(body);
        UiKit.attachRoot(this, scroll, theme);
    }

    private String loadReport() {
        try {
            File f = CrashHandler.reportFile(this);
            if (!f.exists() || f.length() == 0) return getString(R.string.crash_no_report);
            FileInputStream fis = new FileInputStream(f);
            byte[] buf = new byte[(int) Math.min(f.length(), 150_000L)];
            int off = 0, r;
            while (off < buf.length && (r = fis.read(buf, off, buf.length - off)) > 0) off += r;
            fis.close();
            return CrashHandler.scrub(new String(buf, 0, off, StandardCharsets.UTF_8));
        } catch (Throwable ignored) {
            return getString(R.string.crash_no_report);
        }
    }

    private static String extractErrorLine(String r) {
        if (r == null || r.isEmpty()) return "";
        int idx = r.indexOf("\n\n");
        String body = idx >= 0 ? r.substring(idx + 2) : r;
        for (String line : body.split("\\n")) {
            String t = line.trim();
            if (!t.isEmpty()) return t;
        }
        return "";
    }

    private boolean copyReport() {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm == null) return false;
            cm.setPrimaryClip(ClipData.newPlainText("LytsoVault crash report", report));
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private void shareReport() {
        try {
            Intent send = new Intent(Intent.ACTION_SEND)
                    .setType("text/plain")
                    .putExtra(Intent.EXTRA_SUBJECT, "LytsoVault crash report")
                    .putExtra(Intent.EXTRA_TEXT, report);
            startActivity(Intent.createChooser(send, getString(R.string.crash_btn_share)));
        } catch (Throwable ignored) {
            Toast.makeText(this, R.string.crash_no_app, Toast.LENGTH_SHORT).show();
        }
    }

    private void reportOnGitHub() {
        copyReport();
        String title = "Crash: " + (errorLine.isEmpty() ? "Unexpected error" :
                errorLine.substring(0, Math.min(120, errorLine.length())));
        String link = buildIssueUrl(title, report, false);
        if (link.length() > MAX_URL_CHARS) {
            String[] lines = report.split("\\n");
            int keep = lines.length;
            while (link.length() > MAX_URL_CHARS && keep > 10) {
                keep = Math.max(10, keep - Math.max(1, keep / 8));
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < keep; i++) sb.append(lines[i]).append('\n');
                sb.append("…");
                link = buildIssueUrl(title, sb.toString(), true);
            }
        }
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(link)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            Toast.makeText(this, R.string.crash_github_opened, Toast.LENGTH_LONG).show();
        } catch (Throwable ignored) {
            Toast.makeText(this, R.string.crash_no_browser, Toast.LENGTH_LONG).show();
        }
    }

    private static String buildIssueUrl(String title, String text, boolean truncated) {
        StringBuilder body = new StringBuilder();
        body.append("**What were you doing when it crashed?**\n\n");
        body.append("<!-- e.g. editing an entry, opening Settings -->\n\n");
        body.append("**Crash report**\n\n```\n").append(text).append("\n```");
        if (truncated) body.append("\n\n*(Report shortened for URL; full report was copied to clipboard.)*");
        return ISSUES_URL + "?title=" + Uri.encode(title) + "&body=" + Uri.encode(body.toString());
    }

    private void restartApp() {
        Intent launch = getPackageManager().getLaunchIntentForPackage(getPackageName());
        if (launch != null) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(launch);
        }
        finishAndRemoveTask();
    }
}
