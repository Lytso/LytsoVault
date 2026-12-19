/*
 * Copyright 2026 Lytso.
 * Copyright 2020-2026 Jeremy Jamet / Kunzisoft (Autofill parity).
 * GPL-3.0-or-later — Part of LytsoVault.
 * Native Android AutofillService (API 26+): domain/subdomain/package matching, blocklists,
 * unlock prompt dataset, save request launcher, close-on-fill & Magikeyboard sharing.
 */
package com.lytso.vault.core;

import android.app.PendingIntent;
import android.app.assist.AssistStructure;
import android.content.Intent;
import android.content.IntentSender;
import android.os.Build;
import android.os.CancellationSignal;
import android.service.autofill.AutofillService;
import android.service.autofill.Dataset;
import android.service.autofill.FillCallback;
import android.service.autofill.FillContext;
import android.service.autofill.FillRequest;
import android.service.autofill.FillResponse;
import android.service.autofill.SaveCallback;
import android.service.autofill.SaveInfo;
import android.service.autofill.SaveRequest;
import android.view.autofill.AutofillId;
import android.view.autofill.AutofillValue;
import android.widget.RemoteViews;

import com.lytso.vault.R;
import com.lytso.vault.kdbx.KdbxDatabase;
import com.lytso.vault.kdbx.XmlNode;
import com.lytso.vault.ui.EntryEditActivity;
import com.lytso.vault.ui.MainActivity;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@android.annotation.TargetApi(26)
public final class VaultAutofillService extends AutofillService {
    @Override
    public void onFillRequest(FillRequest request, CancellationSignal cancellationSignal, FillCallback callback) {
        if (!AppPrefs.isAutofillEnabled(this)) {
            callback.onSuccess(null);
            return;
        }
        List<FillContext> contexts = request.getFillContexts();
        if (contexts == null || contexts.isEmpty()) {
            callback.onSuccess(null);
            return;
        }
        AssistStructure structure = contexts.get(contexts.size() - 1).getStructure();
        AutofillId[] ids = new AutofillId[2]; // [0]=user, [1]=pass
        String[] webDomain = new String[1];
        for (int i = 0; i < structure.getWindowNodeCount(); i++) {
            scan(structure.getWindowNodeAt(i).getRootViewNode(), ids, webDomain);
        }
        if (ids[0] == null && ids[1] == null) {
            callback.onSuccess(null);
            return;
        }
        String pkg = structure.getActivityComponent() != null
                ? structure.getActivityComponent().getPackageName() : "";
        String domain = webDomain[0] != null ? webDomain[0].toLowerCase(Locale.US) : "";

        // Honor blocklists
        if (!pkg.isEmpty() && isBlocked(pkg, AppPrefs.getAppIdBlocklist(this))) {
            callback.onSuccess(null);
            return;
        }
        if (!domain.isEmpty() && isBlocked(domain, AppPrefs.getWebDomainBlocklist(this))) {
            callback.onSuccess(null);
            return;
        }

        FillResponse.Builder resp = new FillResponse.Builder();
        if (AppPrefs.isAutofillAskToSave(this)) {
            int saveTypes = 0;
            if (ids[0] != null) saveTypes |= SaveInfo.SAVE_DATA_TYPE_USERNAME;
            if (ids[1] != null) saveTypes |= SaveInfo.SAVE_DATA_TYPE_PASSWORD;
            AutofillId[] required = (ids[0] != null && ids[1] != null) ? ids
                    : new AutofillId[]{ ids[0] != null ? ids[0] : ids[1] };
            resp.setSaveInfo(new SaveInfo.Builder(saveTypes, required).build());
        }

        if (!VaultSession.isUnlocked() || VaultSession.database == null) {
            Intent unlockIntent = new Intent(this, MainActivity.class);
            unlockIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            int piFlags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
            IntentSender sender = PendingIntent.getActivity(this, 701, unlockIntent, piFlags).getIntentSender();
            RemoteViews authRv = new RemoteViews(getPackageName(), android.R.layout.simple_list_item_1);
            authRv.setTextViewText(android.R.id.text1, getString(R.string.app_name) + " — " + getString(R.string.btn_unlock));
            AutofillId[] targets = (ids[0] != null && ids[1] != null) ? ids
                    : new AutofillId[]{ ids[0] != null ? ids[0] : ids[1] };
            resp.setAuthentication(targets, sender, authRv);
            callback.onSuccess(resp.build());
            return;
        }

        String qDomain = domain.isEmpty() ? "" : domain;
        String qPkg = pkg.toLowerCase(Locale.US);
        boolean subdomains = AppPrefs.isSubdomainSearch(this);
        List<XmlNode> matches = new ArrayList<XmlNode>();
        collectMatches(VaultSession.database.getRootGroup(),
                VaultSession.database.getRecycleBinUuid(), qDomain, qPkg, subdomains, matches);

        int count = 0;
        for (XmlNode entry : matches) {
            if (count >= 8) break;
            String title = KdbxDatabase.getEntryString(entry, "Title");
            String user = KdbxDatabase.getEntryString(entry, "UserName");
            String pass = KdbxDatabase.getEntryString(entry, "Password");
            RemoteViews rv = new RemoteViews(getPackageName(), android.R.layout.simple_list_item_1);
            rv.setTextViewText(android.R.id.text1, title + (user.isEmpty() ? "" : " (" + user + ")"));
            Dataset.Builder ds = new Dataset.Builder(rv);
            if (ids[0] != null) ds.setValue(ids[0], AutofillValue.forText(user));
            if (ids[1] != null) ds.setValue(ids[1], AutofillValue.forText(pass));
            resp.addDataset(ds.build());
            if (count == 0 && AppPrefs.isAutofillShareMagikeyboard(this)) {
                KeyboardEntryHolder.setFromEntry(this, entry);
            }
            count++;
        }
        if (count == 0) {
            // Still return saveInfo so user can save new login
            if (!AppPrefs.isAutofillAskToSave(this)) {
                callback.onSuccess(null);
                return;
            }
        }
        callback.onSuccess(resp.build());
        if (AppPrefs.isAutofillCloseDb(this) && count > 0) {
            VaultSession.lock();
        }
    }

    @Override
    public void onSaveRequest(SaveRequest request, SaveCallback callback) {
        if (!AppPrefs.isAutofillAskToSave(this) || !VaultSession.isUnlocked()) {
            callback.onSuccess();
            return;
        }
        try {
            List<FillContext> contexts = request.getFillContexts();
            AssistStructure structure = contexts.get(contexts.size() - 1).getStructure();
            String[] captured = new String[3]; // [0]=user, [1]=pass, [2]=domain
            for (int i = 0; i < structure.getWindowNodeCount(); i++) {
                captureValues(structure.getWindowNodeAt(i).getRootViewNode(), captured);
            }
            String pkg = structure.getActivityComponent() != null
                    ? structure.getActivityComponent().getPackageName() : "";
            String title = (captured[2] != null && !captured[2].isEmpty()) ? captured[2] : pkg;
            String url = (captured[2] != null && !captured[2].isEmpty())
                    ? "https://" + captured[2] : (pkg.isEmpty() ? "" : "androidapp://" + pkg);
            Intent i = new Intent(this, EntryEditActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            i.putExtra(EntryEditActivity.EXTRA_PREFILL_TITLE, title);
            i.putExtra(EntryEditActivity.EXTRA_PREFILL_USER, captured[0] == null ? "" : captured[0]);
            i.putExtra(EntryEditActivity.EXTRA_PREFILL_PASS, captured[1] == null ? "" : captured[1]);
            i.putExtra(EntryEditActivity.EXTRA_PREFILL_URL, url);
            startActivity(i);
        } catch (Throwable ignored) {}
        callback.onSuccess();
    }

    private static boolean isBlocked(String val, Set<String> list) {
        String low = val.toLowerCase(Locale.US);
        for (String b : list) {
            String bl = b.trim().toLowerCase(Locale.US);
            if (!bl.isEmpty() && (low.equals(bl) || low.endsWith("." + bl))) return true;
        }
        return false;
    }

    private static void scan(AssistStructure.ViewNode node, AutofillId[] ids, String[] domain) {
        if (node == null) return;
        if (domain[0] == null && node.getWebDomain() != null) domain[0] = node.getWebDomain();
        String[] hints = node.getAutofillHints();
        if (hints != null) {
            for (String h : hints) {
                if ("password".equalsIgnoreCase(h) && ids[1] == null) ids[1] = node.getAutofillId();
                if (("username".equalsIgnoreCase(h) || "emailAddress".equalsIgnoreCase(h)) && ids[0] == null) {
                    ids[0] = node.getAutofillId();
                }
            }
        }
        String hint = node.getHint();
        if (hint != null) {
            String hl = hint.toLowerCase(Locale.US);
            if (ids[1] == null && (hl.contains("pass") || hl.contains("senha"))) ids[1] = node.getAutofillId();
            if (ids[0] == null && (hl.contains("user") || hl.contains("email") || hl.contains("usu"))) ids[0] = node.getAutofillId();
        }
        for (int i = 0; i < node.getChildCount(); i++) scan(node.getChildAt(i), ids, domain);
    }

    private static void captureValues(AssistStructure.ViewNode node, String[] out) {
        if (node == null) return;
        if (out[2] == null && node.getWebDomain() != null) out[2] = node.getWebDomain();
        AutofillValue av = node.getAutofillValue();
        String text = (av != null && av.isText()) ? String.valueOf(av.getTextValue()) : "";
        String[] hints = node.getAutofillHints();
        if (!text.isEmpty() && hints != null) {
            for (String h : hints) {
                if ("password".equalsIgnoreCase(h)) out[1] = text;
                else if ("username".equalsIgnoreCase(h) || "emailAddress".equalsIgnoreCase(h)) out[0] = text;
            }
        }
        for (int i = 0; i < node.getChildCount(); i++) captureValues(node.getChildAt(i), out);
    }

    private static void collectMatches(XmlNode group, String recycleId, String domain,
                                       String pkg, boolean subdomains, List<XmlNode> out) {
        if (recycleId != null && recycleId.equals(group.childText("UUID", ""))) return;
        String baseDomain = rootDomain(domain);
        for (XmlNode e : group.childrenNamed("Entry")) {
            String url = KdbxDatabase.getEntryString(e, "URL").toLowerCase(Locale.US);
            String title = KdbxDatabase.getEntryString(e, "Title").toLowerCase(Locale.US);
            String appField = KdbxDatabase.getEntryString(e, "AndroidApp").toLowerCase(Locale.US);
            boolean hit = false;
            if (!domain.isEmpty()) {
                if (url.contains(domain) || title.contains(domain)) hit = true;
                else if (subdomains && !baseDomain.isEmpty() && (url.contains(baseDomain) || title.contains(baseDomain))) hit = true;
            }
            if (!hit && !pkg.isEmpty()) {
                if ((!appField.isEmpty() && appField.contains(pkg)) || url.contains(pkg)) hit = true;
                else {
                    String shortPkg = pkg.contains(".") ? pkg.substring(pkg.lastIndexOf('.') + 1) : pkg;
                    if (shortPkg.length() >= 4 && title.contains(shortPkg)) hit = true;
                }
            }
            if (hit) out.add(e);
        }
        for (XmlNode sub : group.childrenNamed("Group")) {
            collectMatches(sub, recycleId, domain, pkg, subdomains, out);
        }
    }

    private static String rootDomain(String host) {
        if (host == null || host.isEmpty()) return "";
        String[] parts = host.split("\\.");
        if (parts.length >= 2) return parts[parts.length - 2] + "." + parts[parts.length - 1];
        return host;
    }
}
