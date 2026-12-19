/*
 * Copyright 2026 Lytso.
 * Copyright 2019-2026 Jeremy Jamet / Kunzisoft (preference schema parity).
 * GPL-3.0-or-later — Part of LytsoVault.
 * Full KeePassDX preference parity + JSON import/export, zero androidx.preference bloat.
 */
package com.lytso.vault.core;

import android.content.Context;
import android.content.SharedPreferences;

import com.lytso.vault.crypto.PasswordGenerator;
import com.lytso.vault.kdbx.KdbxDatabase;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

public final class AppPrefs {
    private static final String PREFS = "lytsovault_prefs";
    public static final int BRIGHT_SYSTEM = 0;
    public static final int BRIGHT_DARK = 1;
    public static final int BRIGHT_LIGHT = 2;

    public static final int SIZE_SMALL = 0;
    public static final int SIZE_MEDIUM = 1;
    public static final int SIZE_LARGE = 2;

    private AppPrefs() {}

    public static SharedPreferences raw(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // ---------- Appearance ----------
    public static int getThemeIndex(Context ctx) { return raw(ctx).getInt("theme_idx", 0); }
    public static void setThemeIndex(Context ctx, int v) { raw(ctx).edit().putInt("theme_idx", v).apply(); }

    public static int getBrightness(Context ctx) { return raw(ctx).getInt("brightness", BRIGHT_SYSTEM); }
    public static void setBrightness(Context ctx, int v) { raw(ctx).edit().putInt("brightness", v).apply(); }

    public static String getLanguage(Context ctx) { return raw(ctx).getString("app_lang", "system"); }
    public static void setLanguage(Context ctx, String v) { raw(ctx).edit().putString("app_lang", v).apply(); }

    public static boolean showEntryColors(Context ctx) { return raw(ctx).getBoolean("show_entry_colors", true); }
    public static void setShowEntryColors(Context ctx, boolean v) { raw(ctx).edit().putBoolean("show_entry_colors", v).apply(); }

    public static boolean colorizePassword(Context ctx) { return raw(ctx).getBoolean("colorize_password", true); }
    public static void setColorizePassword(Context ctx, boolean v) { raw(ctx).edit().putBoolean("colorize_password", v).apply(); }

    public static boolean hideExpired(Context ctx) { return raw(ctx).getBoolean("hide_expired", false); }
    public static void setHideExpired(Context ctx, boolean v) { raw(ctx).edit().putBoolean("hide_expired", v).apply(); }

    public static boolean hideTemplates(Context ctx) { return raw(ctx).getBoolean("hide_templates", true); }
    public static void setHideTemplates(Context ctx, boolean v) { raw(ctx).edit().putBoolean("hide_templates", v).apply(); }

    public static boolean showUsernameInList(Context ctx) { return raw(ctx).getBoolean("show_username_list", true); }
    public static void setShowUsernameInList(Context ctx, boolean v) { raw(ctx).edit().putBoolean("show_username_list", v).apply(); }

    public static boolean showGroupEntryCount(Context ctx) { return raw(ctx).getBoolean("show_group_count", true); }
    public static void setShowGroupEntryCount(Context ctx, boolean v) { raw(ctx).edit().putBoolean("show_group_count", v).apply(); }

    public static boolean recursiveEntryCount(Context ctx) { return raw(ctx).getBoolean("recursive_group_count", true); }
    public static void setRecursiveEntryCount(Context ctx, boolean v) { raw(ctx).edit().putBoolean("recursive_group_count", v).apply(); }

    public static boolean showTags(Context ctx) { return raw(ctx).getBoolean("show_tags", true); }
    public static void setShowTags(Context ctx, boolean v) { raw(ctx).edit().putBoolean("show_tags", v).apply(); }

    public static boolean showOtpInList(Context ctx) { return raw(ctx).getBoolean("show_otp_list", true); }
    public static void setShowOtpInList(Context ctx, boolean v) { raw(ctx).edit().putBoolean("show_otp_list", v).apply(); }

    public static boolean showUuid(Context ctx) { return raw(ctx).getBoolean("show_uuid", false); }
    public static void setShowUuid(Context ctx, boolean v) { raw(ctx).edit().putBoolean("show_uuid", v).apply(); }

    public static int getListTextSize(Context ctx) { return raw(ctx).getInt("list_text_size", SIZE_MEDIUM); }
    public static void setListTextSize(Context ctx, int v) { raw(ctx).edit().putInt("list_text_size", v).apply(); }
    public static float getListTextScale(Context ctx) {
        int s = getListTextSize(ctx);
        return s == SIZE_SMALL ? 0.88f : (s == SIZE_LARGE ? 1.15f : 1.0f);
    }

    public static boolean isMonospaceFields(Context ctx) { return raw(ctx).getBoolean("monospace_fields", true); }
    public static void setMonospaceFields(Context ctx, boolean v) { raw(ctx).edit().putBoolean("monospace_fields", v).apply(); }

    public static boolean isEducationEnabled(Context ctx) { return raw(ctx).getBoolean("education_enabled", true); }
    public static void setEducationEnabled(Context ctx, boolean v) { raw(ctx).edit().putBoolean("education_enabled", v).apply(); }

    // ---------- Application ----------
    public static boolean isAllowNoPassword(Context ctx) { return raw(ctx).getBoolean("allow_no_password", false); }
    public static void setAllowNoPassword(Context ctx, boolean v) { raw(ctx).edit().putBoolean("allow_no_password", v).apply(); }

    public static boolean isDeleteEnteredPassword(Context ctx) { return raw(ctx).getBoolean("delete_entered_pw", true); }
    public static void setDeleteEnteredPassword(Context ctx, boolean v) { raw(ctx).edit().putBoolean("delete_entered_pw", v).apply(); }

    public static boolean isAutoSave(Context ctx) { return raw(ctx).getBoolean("auto_save", true); }
    public static void setAutoSave(Context ctx, boolean v) { raw(ctx).edit().putBoolean("auto_save", v).apply(); }

    public static boolean showActionMessages(Context ctx) { return raw(ctx).getBoolean("show_action_msgs", true); }
    public static void setShowActionMessages(Context ctx, boolean v) { raw(ctx).edit().putBoolean("show_action_msgs", v).apply(); }

    public static boolean autoFocusSearch(Context ctx) { return raw(ctx).getBoolean("auto_focus_search", false); }
    public static void setAutoFocusSearch(Context ctx, boolean v) { raw(ctx).edit().putBoolean("auto_focus_search", v).apply(); }

    public static boolean isKeepScreenOn(Context ctx) { return raw(ctx).getBoolean("keep_screen_on", false); }
    public static void setKeepScreenOn(Context ctx, boolean v) { raw(ctx).edit().putBoolean("keep_screen_on", v).apply(); }

    public static boolean isFlagSecure(Context ctx) { return raw(ctx).getBoolean("flag_secure", true); }
    public static void setFlagSecure(Context ctx, boolean v) { raw(ctx).edit().putBoolean("flag_secure", v).apply(); }

    public static boolean isReadOnlyDefault(Context ctx) { return raw(ctx).getBoolean("read_only_default", false); }
    public static void setReadOnlyDefault(Context ctx, boolean v) { raw(ctx).edit().putBoolean("read_only_default", v).apply(); }

    // User Verification (Eye icon / Copy password / Edit protected)
    public static final int UV_PW_FIRST = 0; // First N characters (KeePassDX default: 4)
    public static final int UV_PW_LAST = 1;  // Last N characters
    public static final int UV_PW_FULL = 2;  // Full master password
    public static final int UV_PW_MIN_CHARS = 4;

    public static boolean isUserVerificationEnabled(Context ctx) { return raw(ctx).getBoolean("user_verification_enabled", true); }
    public static void setUserVerificationEnabled(Context ctx, boolean v) { raw(ctx).edit().putBoolean("user_verification_enabled", v).apply(); }

    public static int getUserVerificationGraceSec(Context ctx) { return raw(ctx).getInt("user_verification_grace_sec", 0); }
    public static void setUserVerificationGraceSec(Context ctx, int v) { raw(ctx).edit().putInt("user_verification_grace_sec", v).apply(); }

    public static int getUvPasswordMode(Context ctx) {
        int m = raw(ctx).getInt("uv_pw_mode", UV_PW_FIRST);
        return (m >= UV_PW_FIRST && m <= UV_PW_FULL) ? m : UV_PW_FIRST;
    }
    public static void setUvPasswordMode(Context ctx, int v) {
        raw(ctx).edit().putInt("uv_pw_mode", (v >= UV_PW_FIRST && v <= UV_PW_FULL) ? v : UV_PW_FIRST).apply();
    }

    public static int getUvPasswordChars(Context ctx) {
        int n = raw(ctx).getInt("uv_pw_chars", UV_PW_MIN_CHARS);
        return Math.max(UV_PW_MIN_CHARS, Math.min(16, n));
    }
    public static void setUvPasswordChars(Context ctx, int v) {
        raw(ctx).edit().putInt("uv_pw_chars", Math.max(UV_PW_MIN_CHARS, Math.min(16, v))).apply();
    }

    // Lock
    public static int getLockTimeoutSec(Context ctx) { return raw(ctx).getInt("lock_timeout_sec", 300); }
    public static void setLockTimeoutSec(Context ctx, int v) { raw(ctx).edit().putInt("lock_timeout_sec", v).apply(); }

    public static boolean isLockOnScreenOff(Context ctx) { return raw(ctx).getBoolean("lock_screen_off", true); }
    public static void setLockOnScreenOff(Context ctx, boolean v) { raw(ctx).edit().putBoolean("lock_screen_off", v).apply(); }

    public static boolean isLockOnBackRoot(Context ctx) { return raw(ctx).getBoolean("lock_back_root", false); }
    public static void setLockOnBackRoot(Context ctx, boolean v) { raw(ctx).edit().putBoolean("lock_back_root", v).apply(); }

    public static boolean showLockButton(Context ctx) { return raw(ctx).getBoolean("show_lock_button", true); }
    public static void setShowLockButton(Context ctx, boolean v) { raw(ctx).edit().putBoolean("show_lock_button", v).apply(); }

    // Database history
    public static boolean rememberDbLocations(Context ctx) { return raw(ctx).getBoolean("remember_db_locs", true); }
    public static void setRememberDbLocations(Context ctx, boolean v) { raw(ctx).edit().putBoolean("remember_db_locs", v).apply(); }

    public static boolean rememberKeyfileLocations(Context ctx) { return raw(ctx).getBoolean("remember_kf_locs", true); }
    public static void setRememberKeyfileLocations(Context ctx, boolean v) { raw(ctx).edit().putBoolean("remember_kf_locs", v).apply(); }

    public static boolean rememberHardwareKey(Context ctx) { return raw(ctx).getBoolean("remember_hw_key", false); }
    public static void setRememberHardwareKey(Context ctx, boolean v) { raw(ctx).edit().putBoolean("remember_hw_key", v).apply(); }

    public static boolean showRecentFiles(Context ctx) { return raw(ctx).getBoolean("show_recent_files", true); }
    public static void setShowRecentFiles(Context ctx, boolean v) { raw(ctx).edit().putBoolean("show_recent_files", v).apply(); }

    public static boolean hideBrokenLocations(Context ctx) { return raw(ctx).getBoolean("hide_broken_locs", false); }
    public static void setHideBrokenLocations(Context ctx, boolean v) { raw(ctx).edit().putBoolean("hide_broken_locs", v).apply(); }

    public static String getDefaultDbUri(Context ctx) { return raw(ctx).getString("default_db_uri", ""); }
    public static void setDefaultDbUri(Context ctx, String v) { raw(ctx).edit().putString("default_db_uri", v == null ? "" : v).apply(); }

    // ---------- Device Unlock ----------
    public static boolean isBioUnlockEnabled(Context ctx) { return raw(ctx).getBoolean("bio_unlock_enabled", true); }
    public static void setBioUnlockEnabled(Context ctx, boolean v) { raw(ctx).edit().putBoolean("bio_unlock_enabled", v).apply(); }

    public static boolean isDeviceCredUnlockEnabled(Context ctx) { return raw(ctx).getBoolean("device_cred_unlock_enabled", false); }
    public static void setDeviceCredUnlockEnabled(Context ctx, boolean v) { raw(ctx).edit().putBoolean("device_cred_unlock_enabled", v).apply(); }

    public static boolean isBioAutoOpenPrompt(Context ctx) { return raw(ctx).getBoolean("bio_auto_open", true); }
    public static void setBioAutoOpenPrompt(Context ctx, boolean v) { raw(ctx).edit().putBoolean("bio_auto_open", v).apply(); }

    public static boolean isTempDeviceUnlock(Context ctx) { return raw(ctx).getBoolean("temp_device_unlock", false); }
    public static void setTempDeviceUnlock(Context ctx, boolean v) { raw(ctx).edit().putBoolean("temp_device_unlock", v).apply(); }

    public static int getTempDeviceUnlockTimeoutSec(Context ctx) { return raw(ctx).getInt("temp_device_unlock_sec", 3600); }
    public static void setTempDeviceUnlockTimeoutSec(Context ctx, int v) { raw(ctx).edit().putInt("temp_device_unlock_sec", v).apply(); }

    // ---------- Form Filling / Autofill / Clipboard ----------
    public static boolean isAutofillEnabled(Context ctx) { return raw(ctx).getBoolean("autofill_enabled", true); }
    public static void setAutofillEnabled(Context ctx, boolean v) { raw(ctx).edit().putBoolean("autofill_enabled", v).apply(); }

    public static boolean isAutofillInline(Context ctx) { return raw(ctx).getBoolean("autofill_inline", true); }
    public static void setAutofillInline(Context ctx, boolean v) { raw(ctx).edit().putBoolean("autofill_inline", v).apply(); }

    public static boolean isAutofillCloseDb(Context ctx) { return raw(ctx).getBoolean("autofill_close_db", false); }
    public static void setAutofillCloseDb(Context ctx, boolean v) { raw(ctx).edit().putBoolean("autofill_close_db", v).apply(); }

    public static boolean isAutofillManualSelection(Context ctx) { return raw(ctx).getBoolean("autofill_manual_sel", true); }
    public static void setAutofillManualSelection(Context ctx, boolean v) { raw(ctx).edit().putBoolean("autofill_manual_sel", v).apply(); }

    public static boolean isAutofillSaveSearchInfo(Context ctx) { return raw(ctx).getBoolean("autofill_save_search", true); }
    public static void setAutofillSaveSearchInfo(Context ctx, boolean v) { raw(ctx).edit().putBoolean("autofill_save_search", v).apply(); }

    public static boolean isAutofillAskToSave(Context ctx) { return raw(ctx).getBoolean("autofill_ask_save", true); }
    public static void setAutofillAskToSave(Context ctx, boolean v) { raw(ctx).edit().putBoolean("autofill_ask_save", v).apply(); }

    public static boolean isAutofillShareMagikeyboard(Context ctx) { return raw(ctx).getBoolean("autofill_share_kb", false); }
    public static void setAutofillShareMagikeyboard(Context ctx, boolean v) { raw(ctx).edit().putBoolean("autofill_share_kb", v).apply(); }

    public static boolean isSubdomainSearch(Context ctx) { return raw(ctx).getBoolean("subdomain_search", true); }
    public static void setSubdomainSearch(Context ctx, boolean v) { raw(ctx).edit().putBoolean("subdomain_search", v).apply(); }

    public static boolean isClipboardOtpNotif(Context ctx) { return raw(ctx).getBoolean("clipboard_otp_notif", false); }
    public static void setClipboardOtpNotif(Context ctx, boolean v) { raw(ctx).edit().putBoolean("clipboard_otp_notif", v).apply(); }

    public static int getClipboardClearSec(Context ctx) { return raw(ctx).getInt("clip_clear_sec", 30); }
    public static void setClipboardClearSec(Context ctx, int v) { raw(ctx).edit().putInt("clip_clear_sec", v).apply(); }

    public static boolean isAllowCopyPassword(Context ctx) { return raw(ctx).getBoolean("allow_copy_pw", true); }
    public static void setAllowCopyPassword(Context ctx, boolean v) { raw(ctx).edit().putBoolean("allow_copy_pw", v).apply(); }

    public static Set<String> getAppIdBlocklist(Context ctx) {
        return new HashSet<String>(raw(ctx).getStringSet("blocklist_apps",
                new HashSet<String>(Arrays.asList("com.android.settings", "com.android.systemui"))));
    }
    public static void setAppIdBlocklist(Context ctx, Set<String> set) {
        raw(ctx).edit().putStringSet("blocklist_apps", new HashSet<String>(set)).apply();
    }

    public static Set<String> getWebDomainBlocklist(Context ctx) {
        return new HashSet<String>(raw(ctx).getStringSet("blocklist_domains", new HashSet<String>()));
    }
    public static void setWebDomainBlocklist(Context ctx, Set<String> set) {
        raw(ctx).edit().putStringSet("blocklist_domains", new HashSet<String>(set)).apply();
    }

    // ---------- Magikeyboard ----------
    public static boolean isKbNotifEntry(Context ctx) { return raw(ctx).getBoolean("kb_notif_entry", true); }
    public static void setKbNotifEntry(Context ctx, boolean v) { raw(ctx).edit().putBoolean("kb_notif_entry", v).apply(); }

    public static boolean isKbClearOnClose(Context ctx) { return raw(ctx).getBoolean("kb_clear_close", true); }
    public static void setKbClearOnClose(Context ctx, boolean v) { raw(ctx).edit().putBoolean("kb_clear_close", v).apply(); }

    public static int getKbEntryTimeoutSec(Context ctx) { return raw(ctx).getInt("kb_timeout_sec", 60); }
    public static void setKbEntryTimeoutSec(Context ctx, int v) { raw(ctx).edit().putInt("kb_timeout_sec", v).apply(); }

    public static boolean isKbSaveSearchInfo(Context ctx) { return raw(ctx).getBoolean("kb_save_search", true); }
    public static void setKbSaveSearchInfo(Context ctx, boolean v) { raw(ctx).edit().putBoolean("kb_save_search", v).apply(); }

    public static boolean isKbAutoGo(Context ctx) { return raw(ctx).getBoolean("kb_auto_go", true); }
    public static void setKbAutoGo(Context ctx, boolean v) { raw(ctx).edit().putBoolean("kb_auto_go", v).apply(); }

    public static boolean isKbVibrate(Context ctx) { return raw(ctx).getBoolean("kb_vibrate", true); }
    public static void setKbVibrate(Context ctx, boolean v) { raw(ctx).edit().putBoolean("kb_vibrate", v).apply(); }

    public static boolean isKbSound(Context ctx) { return raw(ctx).getBoolean("kb_sound", false); }
    public static void setKbSound(Context ctx, boolean v) { raw(ctx).edit().putBoolean("kb_sound", v).apply(); }

    public static boolean isKbAutoSwitch(Context ctx) { return raw(ctx).getBoolean("kb_auto_switch", true); }
    public static void setKbAutoSwitch(Context ctx, boolean v) { raw(ctx).edit().putBoolean("kb_auto_switch", v).apply(); }

    public static boolean isKbPrevCreds(Context ctx) { return raw(ctx).getBoolean("kb_prev_creds", true); }
    public static void setKbPrevCreds(Context ctx, boolean v) { raw(ctx).edit().putBoolean("kb_prev_creds", v).apply(); }

    public static boolean isKbPrevSearch(Context ctx) { return raw(ctx).getBoolean("kb_prev_search", true); }
    public static void setKbPrevSearch(Context ctx, boolean v) { raw(ctx).edit().putBoolean("kb_prev_search", v).apply(); }

    public static boolean isKbPrevFillIn(Context ctx) { return raw(ctx).getBoolean("kb_prev_fill", true); }
    public static void setKbPrevFillIn(Context ctx, boolean v) { raw(ctx).edit().putBoolean("kb_prev_fill", v).apply(); }

    public static boolean isKbPrevLock(Context ctx) { return raw(ctx).getBoolean("kb_prev_lock", true); }
    public static void setKbPrevLock(Context ctx, boolean v) { raw(ctx).edit().putBoolean("kb_prev_lock", v).apply(); }

    // ---------- Passkeys ----------
    public static boolean isPasskeysCloseDb(Context ctx) { return raw(ctx).getBoolean("pk_close_db", false); }
    public static void setPasskeysCloseDb(Context ctx, boolean v) { raw(ctx).edit().putBoolean("pk_close_db", v).apply(); }

    public static boolean isPasskeysAutoSelect(Context ctx) { return raw(ctx).getBoolean("pk_auto_select", true); }
    public static void setPasskeysAutoSelect(Context ctx, boolean v) { raw(ctx).edit().putBoolean("pk_auto_select", v).apply(); }

    public static boolean isPasskeysUvPreferred(Context ctx) { return raw(ctx).getBoolean("pk_uv_pref", true); }
    public static void setPasskeysUvPreferred(Context ctx, boolean v) { raw(ctx).edit().putBoolean("pk_uv_pref", v).apply(); }

    public static boolean isPasskeysBackupEligibility(Context ctx) { return raw(ctx).getBoolean("pk_be", true); }
    public static void setPasskeysBackupEligibility(Context ctx, boolean v) { raw(ctx).edit().putBoolean("pk_be", v).apply(); }

    public static boolean isPasskeysBackupState(Context ctx) { return raw(ctx).getBoolean("pk_bs", true); }
    public static void setPasskeysBackupState(Context ctx, boolean v) { raw(ctx).edit().putBoolean("pk_bs", v).apply(); }

    // ---------- Sort ----------
    public static KdbxDatabase.SortOptions getSortOptions(Context ctx) {
        SharedPreferences p = raw(ctx);
        KdbxDatabase.SortOptions o = new KdbxDatabase.SortOptions();
        int m = p.getInt("sort_mode", KdbxDatabase.SortMode.TITLE.ordinal());
        KdbxDatabase.SortMode[] vals = KdbxDatabase.SortMode.values();
        o.mode = (m >= 0 && m < vals.length) ? vals[m] : KdbxDatabase.SortMode.TITLE;
        o.ascending = p.getBoolean("sort_asc", true);
        o.groupsBefore = p.getBoolean("sort_groups_before", true);
        o.recycleBinBottom = p.getBoolean("sort_rb_bottom", true);
        return o;
    }

    public static void setSortOptions(Context ctx, KdbxDatabase.SortOptions o) {
        raw(ctx).edit()
                .putInt("sort_mode", o.mode.ordinal())
                .putBoolean("sort_asc", o.ascending)
                .putBoolean("sort_groups_before", o.groupsBefore)
                .putBoolean("sort_rb_bottom", o.recycleBinBottom)
                .apply();
    }

    // ---------- Search defaults ----------
    public static KdbxDatabase.SearchParameters getSearchDefaults(Context ctx) {
        SharedPreferences p = raw(ctx);
        KdbxDatabase.SearchParameters s = new KdbxDatabase.SearchParameters();
        s.caseSensitive = p.getBoolean("srch_case", false);
        s.isRegex = p.getBoolean("srch_regex", false);
        s.searchInTitles = p.getBoolean("srch_titles", true);
        s.searchInUsernames = p.getBoolean("srch_users", true);
        s.searchInPasswords = p.getBoolean("srch_passwords", false);
        s.searchInUrls = p.getBoolean("srch_urls", true);
        s.searchInNotes = p.getBoolean("srch_notes", true);
        s.searchInOtp = p.getBoolean("srch_otp", false);
        s.searchInOther = p.getBoolean("srch_other", true);
        s.searchInUuids = p.getBoolean("srch_uuids", false);
        s.searchInTags = p.getBoolean("srch_tags", true);
        s.searchInExpired = p.getBoolean("srch_expired", true);
        s.searchInCurrentGroup = p.getBoolean("srch_current_group", false);
        s.searchInSearchableGroup = p.getBoolean("srch_searchable", true);
        s.searchInRecycleBin = p.getBoolean("srch_recycle", false);
        s.searchInTemplates = p.getBoolean("srch_templates", false);
        return s;
    }

    public static void setSearchDefaults(Context ctx, KdbxDatabase.SearchParameters s) {
        raw(ctx).edit()
                .putBoolean("srch_case", s.caseSensitive)
                .putBoolean("srch_regex", s.isRegex)
                .putBoolean("srch_titles", s.searchInTitles)
                .putBoolean("srch_users", s.searchInUsernames)
                .putBoolean("srch_passwords", s.searchInPasswords)
                .putBoolean("srch_urls", s.searchInUrls)
                .putBoolean("srch_notes", s.searchInNotes)
                .putBoolean("srch_otp", s.searchInOtp)
                .putBoolean("srch_other", s.searchInOther)
                .putBoolean("srch_uuids", s.searchInUuids)
                .putBoolean("srch_tags", s.searchInTags)
                .putBoolean("srch_expired", s.searchInExpired)
                .putBoolean("srch_current_group", s.searchInCurrentGroup)
                .putBoolean("srch_searchable", s.searchInSearchableGroup)
                .putBoolean("srch_recycle", s.searchInRecycleBin)
                .putBoolean("srch_templates", s.searchInTemplates)
                .apply();
    }

    // ---------- Generator defaults ----------
    public static PasswordGenerator.Options getPasswordGenOptions(Context ctx) {
        SharedPreferences p = raw(ctx);
        PasswordGenerator.Options o = new PasswordGenerator.Options();
        o.length = p.getInt("gen_len", 20);
        o.upper = p.getBoolean("gen_upper", true);
        o.lower = p.getBoolean("gen_lower", true);
        o.digits = p.getBoolean("gen_digits", true);
        o.minus = p.getBoolean("gen_minus", false);
        o.underline = p.getBoolean("gen_underline", false);
        o.space = p.getBoolean("gen_space", false);
        o.specials = p.getBoolean("gen_specials", true);
        o.brackets = p.getBoolean("gen_brackets", false);
        o.extended = p.getBoolean("gen_extended", false);
        o.considerChars = p.getString("gen_consider", "");
        o.ignoreChars = p.getString("gen_ignore", "");
        o.atLeastOneFromEach = p.getBoolean("gen_each", true);
        o.excludeAmbiguous = p.getBoolean("gen_no_amb", false);
        return o;
    }

    public static void setPasswordGenOptions(Context ctx, PasswordGenerator.Options o) {
        raw(ctx).edit()
                .putInt("gen_len", o.length)
                .putBoolean("gen_upper", o.upper)
                .putBoolean("gen_lower", o.lower)
                .putBoolean("gen_digits", o.digits)
                .putBoolean("gen_minus", o.minus)
                .putBoolean("gen_underline", o.underline)
                .putBoolean("gen_space", o.space)
                .putBoolean("gen_specials", o.specials)
                .putBoolean("gen_brackets", o.brackets)
                .putBoolean("gen_extended", o.extended)
                .putString("gen_consider", o.considerChars == null ? "" : o.considerChars)
                .putString("gen_ignore", o.ignoreChars == null ? "" : o.ignoreChars)
                .putBoolean("gen_each", o.atLeastOneFromEach)
                .putBoolean("gen_no_amb", o.excludeAmbiguous)
                .apply();
    }

    public static int getPhraseWords(Context ctx) { return raw(ctx).getInt("gen_phrase_words", 5); }
    public static String getPhraseSep(Context ctx) { return raw(ctx).getString("gen_phrase_sep", "-"); }
    public static int getPhraseCase(Context ctx) { return raw(ctx).getInt("gen_phrase_case", PasswordGenerator.CASE_LOWER); }
    public static void setPhraseOptions(Context ctx, int words, String sep, int wordCase) {
        raw(ctx).edit()
                .putInt("gen_phrase_words", words)
                .putString("gen_phrase_sep", sep == null ? "-" : sep)
                .putInt("gen_phrase_case", wordCase)
                .apply();
    }

    // ---------- Export / Import JSON ----------
    public static String exportJson(Context ctx) throws Exception {
        JSONObject obj = new JSONObject();
        for (java.util.Map.Entry<String, ?> e : raw(ctx).getAll().entrySet()) {
            Object val = e.getValue();
            if (val instanceof Set) {
                JSONArray arr = new JSONArray();
                for (Object item : (Set<?>) val) arr.put(String.valueOf(item));
                obj.put(e.getKey(), arr);
            } else {
                obj.put(e.getKey(), val);
            }
        }
        return obj.toString(2);
    }

    public static int importJson(Context ctx, String json) throws Exception {
        JSONObject obj = new JSONObject(json);
        SharedPreferences.Editor ed = raw(ctx).edit();
        int count = 0;
        Iterator<String> keys = obj.keys();
        while (keys.hasNext()) {
            String k = keys.next();
            Object v = obj.get(k);
            if (v instanceof Boolean) ed.putBoolean(k, (Boolean) v);
            else if (v instanceof Integer) ed.putInt(k, (Integer) v);
            else if (v instanceof Long) ed.putInt(k, ((Long) v).intValue());
            else if (v instanceof String) ed.putString(k, (String) v);
            else if (v instanceof JSONArray) {
                JSONArray arr = (JSONArray) v;
                Set<String> s = new HashSet<String>();
                for (int i = 0; i < arr.length(); i++) s.add(arr.optString(i, ""));
                ed.putStringSet(k, s);
            }
            count++;
        }
        ed.apply();
        return count;
    }

    public static List<String> getStringList(Set<String> set) {
        return new ArrayList<String>(set);
    }
}
