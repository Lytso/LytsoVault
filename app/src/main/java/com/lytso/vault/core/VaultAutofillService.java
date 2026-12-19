/*
 * Copyright 2026 Lytso.
 * GPL-3.0-or-later — Part of LytsoVault.
 * Native Android AutofillService (API 26+, zero androidx.autofill).
 */
package com.lytso.vault.core;

import android.annotation.TargetApi;
import android.app.assist.AssistStructure;
import android.os.Build;
import android.os.CancellationSignal;
import android.service.autofill.AutofillService;
import android.service.autofill.Dataset;
import android.service.autofill.FillCallback;
import android.service.autofill.FillContext;
import android.service.autofill.FillRequest;
import android.service.autofill.FillResponse;
import android.service.autofill.SaveCallback;
import android.service.autofill.SaveRequest;
import android.view.autofill.AutofillId;
import android.view.autofill.AutofillValue;
import android.widget.RemoteViews;

import com.lytso.vault.kdbx.KdbxDatabase;
import com.lytso.vault.kdbx.XmlNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@TargetApi(Build.VERSION_CODES.O)
public final class VaultAutofillService extends AutofillService {
    @Override
    public void onFillRequest(FillRequest request, CancellationSignal cancellationSignal, FillCallback callback) {
        if (!VaultSession.isUnlocked() || VaultSession.database == null) {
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
        String query = webDomain[0];
        if (query == null || query.isEmpty()) {
            query = structure.getActivityComponent() != null
                    ? structure.getActivityComponent().getPackageName() : "";
        }
        String qLower = query.toLowerCase(Locale.US);
        List<XmlNode> matches = new ArrayList<XmlNode>();
        collectMatches(VaultSession.database.getRootGroup(), VaultSession.database.getRecycleBinUuid(), qLower, matches);
        if (matches.isEmpty()) {
            callback.onSuccess(null);
            return;
        }
        FillResponse.Builder resp = new FillResponse.Builder();
        int count = 0;
        for (XmlNode entry : matches) {
            if (count >= 5) break;
            String title = KdbxDatabase.getEntryString(entry, "Title");
            String user = KdbxDatabase.getEntryString(entry, "UserName");
            String pass = KdbxDatabase.getEntryString(entry, "Password");
            RemoteViews rv = new RemoteViews(getPackageName(), android.R.layout.simple_list_item_1);
            rv.setTextViewText(android.R.id.text1, title + (user.isEmpty() ? "" : " (" + user + ")"));
            Dataset.Builder ds = new Dataset.Builder(rv);
            if (ids[0] != null) ds.setValue(ids[0], AutofillValue.forText(user));
            if (ids[1] != null) ds.setValue(ids[1], AutofillValue.forText(pass));
            resp.addDataset(ds.build());
            count++;
        }
        callback.onSuccess(resp.build());
    }

    @Override
    public void onSaveRequest(SaveRequest request, SaveCallback callback) {
        callback.onSuccess();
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

    private static void collectMatches(XmlNode group, String recycleId, String q, List<XmlNode> out) {
        if (recycleId != null && recycleId.equals(group.childText("UUID", ""))) return;
        for (XmlNode e : group.childrenNamed("Entry")) {
            String url = KdbxDatabase.getEntryString(e, "URL").toLowerCase(Locale.US);
            String title = KdbxDatabase.getEntryString(e, "Title").toLowerCase(Locale.US);
            if (q.isEmpty() || (!url.isEmpty() && (url.contains(q) || q.contains(url))) || title.contains(q)) {
                out.add(e);
            }
        }
        for (XmlNode sub : group.childrenNamed("Group")) collectMatches(sub, recycleId, q, out);
    }
}
