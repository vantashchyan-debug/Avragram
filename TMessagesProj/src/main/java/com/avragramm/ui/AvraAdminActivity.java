package com.avragramm.ui;

import android.content.Context;
import android.text.InputType;
import android.text.TextUtils;
import android.util.Base64;
import android.util.TypedValue;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.avragramm.AvraMod;
import com.avragramm.AvraTrust;
import com.avragramm.AvraUpdater;

import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

/**
 * Developer-only panel (shown to @{@link AvraMod#ADMIN}): ban / unban and mute / unmute Avragram users by
 * username. Writes moderation.json on the "moderation" branch of the GitHub repository with a token that
 * is stored only on this phone (fine-grained token, Contents: read and write, this repository only).
 */
public class AvraAdminActivity extends UniversalFragment {

    private static final int ID_TOKEN = 1, ID_BAN = 2, ID_MUTE = 3, ID_REFRESH = 4;
    private static final int ID_BAN_ROW = 1000, ID_MUTE_ROW = 3000;
    private static final String API = "https://api.github.com/repos/" + AvraUpdater.REPO;

    /** Durations offered in the dialogs, seconds (0 = forever). */
    private static final long[] DURATIONS = {0, 3600, 86400, 7 * 86400L, 30 * 86400L};
    private static final int[] DURATION_NAMES = {R.string.AvraModForever, R.string.AvraModHour, R.string.AvraModDay,
            R.string.AvraModWeek, R.string.AvraModMonth};

    private ArrayList<AvraMod.Entry> bans = new ArrayList<>(), mutes = new ArrayList<>();
    private boolean busy;

    @Override
    protected CharSequence getTitle() {
        return getString(R.string.AvraModPanel);
    }

    private static android.content.SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences("avra_mod_admin", 0);
    }

    private static String token() {
        return prefs().getString("token", "");
    }

    @Override
    public boolean onFragmentCreate() {
        reloadLocal();
        refresh();
        return super.onFragmentCreate();
    }

    private void reloadLocal() {
        AvraMod.Lists l = AvraMod.lists();
        bans = AvraMod.active(l.bans);
        mutes = AvraMod.active(l.mutes);
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        items.add(UItem.asHeader(getString(R.string.AvraModAccess)));
        items.add(UItem.asButton(ID_TOKEN, R.drawable.msg_permissions, getString(R.string.AvraModToken),
                getString(TextUtils.isEmpty(token()) ? R.string.AvraModTokenNone : R.string.AvraModTokenSet)));
        items.add(UItem.asShadow(getString(R.string.AvraModTokenInfo)));

        items.add(UItem.asHeader(getString(R.string.AvraModActions)));
        items.add(UItem.asButton(ID_BAN, R.drawable.msg_block2, getString(R.string.AvraModBan)).red());
        items.add(UItem.asButton(ID_MUTE, R.drawable.msg_mute, getString(R.string.AvraModMute)));
        items.add(UItem.asButton(ID_REFRESH, R.drawable.msg_retry, getString(busy ? R.string.AvraModLoading : R.string.AvraModRefresh)));
        items.add(UItem.asShadow(null));

        items.add(UItem.asHeader(formatString(R.string.AvraModBanned, bans.size())));
        if (bans.isEmpty()) items.add(UItem.asShadow(getString(R.string.AvraModNobody)));
        for (int i = 0; i < bans.size(); i++) {
            AvraMod.Entry e = bans.get(i);
            items.add(UItem.asButton(ID_BAN_ROW + i, AvraMod.title(e), describe(e)));
        }
        if (!bans.isEmpty()) items.add(UItem.asShadow(getString(R.string.AvraModTapToLift)));

        items.add(UItem.asHeader(formatString(R.string.AvraModMuted, mutes.size())));
        if (mutes.isEmpty()) items.add(UItem.asShadow(getString(R.string.AvraModNobody)));
        for (int i = 0; i < mutes.size(); i++) {
            AvraMod.Entry e = mutes.get(i);
            items.add(UItem.asButton(ID_MUTE_ROW + i, AvraMod.title(e), describe(e)));
        }
        if (!mutes.isEmpty()) items.add(UItem.asShadow(getString(R.string.AvraModTapToLift)));
    }

    private static String describe(AvraMod.Entry e) {
        return e.until == 0 ? getString(R.string.AvraModForever) : formatString(R.string.AvraModUntilShort, AvraMod.date(e.until));
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        int id = item.id;
        if (id == ID_TOKEN) {
            askToken();
        } else if (id == ID_BAN) {
            askAction(true);
        } else if (id == ID_MUTE) {
            askAction(false);
        } else if (id == ID_REFRESH) {
            refresh();
        } else if (id >= ID_BAN_ROW && id < ID_BAN_ROW + bans.size()) {
            lift(true, bans.get(id - ID_BAN_ROW));
        } else if (id >= ID_MUTE_ROW && id < ID_MUTE_ROW + mutes.size()) {
            lift(false, mutes.get(id - ID_MUTE_ROW));
        }
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return false;
    }

    private void update() {
        if (listView != null) listView.adapter.update(true);
    }

    // ---- dialogs ----------------------------------------------------------------------------------

    private EditText field(Context ctx, String hint, int type) {
        EditText e = new EditText(ctx);
        e.setHint(hint);
        e.setInputType(type);
        e.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        e.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        e.setHintTextColor(Theme.getColor(Theme.key_dialogTextHint));
        return e;
    }

    private void askToken() {
        Context ctx = getParentActivity();
        if (ctx == null) return;
        EditText e = field(ctx, "github_pat_…", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        e.setText(token());
        LinearLayout box = new LinearLayout(ctx);
        box.setPadding(dp(24), dp(4), dp(24), 0);
        box.addView(e, new LinearLayout.LayoutParams(-1, -2));
        new AlertDialog.Builder(ctx)
                .setTitle(getString(R.string.AvraModToken))
                .setMessage(getString(R.string.AvraModTokenInfo))
                .setView(box)
                .setPositiveButton(getString(R.string.OK), (d, w) -> {
                    prefs().edit().putString("token", e.getText().toString().trim()).apply();
                    update();
                })
                .setNegativeButton(getString(R.string.Cancel), null)
                .show();
    }

    private void askAction(boolean ban) {
        Context ctx = getParentActivity();
        if (ctx == null) return;
        if (TextUtils.isEmpty(token())) {
            BulletinFactory.of(this).createErrorBulletin(getString(R.string.AvraModNeedToken)).show();
            return;
        }
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(24), dp(4), dp(24), 0);
        EditText user = field(ctx, getString(R.string.AvraModUsername), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        EditText reason = field(ctx, getString(ban ? R.string.AvraModReason : R.string.AvraModReasonOptional),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        box.addView(user, new LinearLayout.LayoutParams(-1, -2));
        box.addView(reason, new LinearLayout.LayoutParams(-1, -2));
        TextView durLabel = new TextView(ctx);
        durLabel.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        durLabel.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        durLabel.setPadding(0, dp(14), 0, dp(4));
        final int[] dur = {0};
        Runnable label = () -> durLabel.setText(formatString(R.string.AvraModDuration, getString(DURATION_NAMES[dur[0]])));
        label.run();
        durLabel.setOnClickListener(v -> {
            CharSequence[] names = new CharSequence[DURATIONS.length];
            for (int i = 0; i < names.length; i++) names[i] = getString(DURATION_NAMES[i]);
            new AlertDialog.Builder(ctx).setTitle(getString(R.string.AvraModDurationTitle)).setItems(names, (d, w) -> {
                dur[0] = w;
                label.run();
            }).show();
        });
        durLabel.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector), 2));
        box.addView(durLabel, new LinearLayout.LayoutParams(-1, -2));
        new AlertDialog.Builder(ctx)
                .setTitle(getString(ban ? R.string.AvraModBan : R.string.AvraModMute))
                .setView(box)
                .setPositiveButton(getString(ban ? R.string.AvraModBanDo : R.string.AvraModMuteDo), (d, w) -> {
                    String name = user.getText().toString().trim();
                    if (name.startsWith("@")) name = name.substring(1);
                    if (name.startsWith("https://t.me/")) name = name.substring("https://t.me/".length());
                    String why = reason.getText().toString().trim();
                    if (TextUtils.isEmpty(name)) return;
                    if (ban && TextUtils.isEmpty(why)) {
                        BulletinFactory.of(this).createErrorBulletin(getString(R.string.AvraModNeedReason)).show();
                        return;
                    }
                    resolveAndApply(ban, name, why, DURATIONS[dur[0]]);
                })
                .setNegativeButton(getString(R.string.Cancel), null)
                .show();
    }

    private void resolveAndApply(boolean ban, String username, String reason, long seconds) {
        if (AvraMod.ADMIN.equalsIgnoreCase(username)) {
            BulletinFactory.of(this).createErrorBulletin(getString(R.string.AvraModNotSelf)).show();
            return;
        }
        TLRPC.TL_contacts_resolveUsername req = new TLRPC.TL_contacts_resolveUsername();
        req.username = username;
        setBusy(true);
        ConnectionsManager.getInstance(currentAccount).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            long id = 0;
            String uname = username;
            if (response instanceof TLRPC.TL_contacts_resolvedPeer) {
                TLRPC.TL_contacts_resolvedPeer r = (TLRPC.TL_contacts_resolvedPeer) response;
                MessagesController.getInstance(currentAccount).putUsers(r.users, false);
                if (r.peer != null && r.peer.user_id != 0) {
                    id = r.peer.user_id;
                    for (TLRPC.User u : r.users) {
                        if (u.id == id && !TextUtils.isEmpty(u.username)) uname = u.username;
                    }
                }
            }
            if (id == 0) {
                setBusy(false);
                BulletinFactory.of(this).createErrorBulletin(formatString(R.string.AvraModUserNotFound, username)).show();
                return;
            }
            final long uid = id;
            final String fu = uname;
            final long now = ConnectionsManager.getInstance(currentAccount).getCurrentTime();
            write(l -> {
                java.util.List<AvraMod.Entry> list = ban ? l.bans : l.mutes;
                for (int i = list.size() - 1; i >= 0; i--) if (list.get(i).id == uid) list.remove(i);
                AvraMod.Entry e = new AvraMod.Entry();
                e.id = uid;
                e.username = fu;
                e.reason = reason;
                e.at = now;
                e.until = seconds == 0 ? 0 : now + seconds;
                list.add(e);
                return (ban ? "ban " : "mute ") + fu;
            }, formatString(ban ? R.string.AvraModBanDone : R.string.AvraModMuteDone, "@" + fu));
        }));
    }

    private void lift(boolean ban, AvraMod.Entry entry) {
        Context ctx = getParentActivity();
        if (ctx == null) return;
        String who = AvraMod.title(entry);
        String info = (TextUtils.isEmpty(entry.reason) ? "" : formatString(R.string.AvraModBannedReason, entry.reason) + "\n")
                + describe(entry);
        new AlertDialog.Builder(ctx)
                .setTitle(who)
                .setMessage(info)
                .setPositiveButton(getString(ban ? R.string.AvraModUnban : R.string.AvraModUnmute), (d, w) -> {
                    if (TextUtils.isEmpty(token())) {
                        BulletinFactory.of(this).createErrorBulletin(getString(R.string.AvraModNeedToken)).show();
                        return;
                    }
                    setBusy(true);
                    write(l -> {
                        java.util.List<AvraMod.Entry> list = ban ? l.bans : l.mutes;
                        for (int i = list.size() - 1; i >= 0; i--) if (list.get(i).id == entry.id) list.remove(i);
                        return (ban ? "unban " : "unmute ") + entry.username;
                    }, formatString(ban ? R.string.AvraModUnbanDone : R.string.AvraModUnmuteDone, who));
                })
                .setNegativeButton(getString(R.string.Cancel), null)
                .show();
    }

    private void setBusy(boolean b) {
        busy = b;
        update();
    }

    // ---- GitHub ------------------------------------------------------------------------------------

    private interface Change {
        /** Edits the list; returns the commit message. */
        String apply(AvraMod.Lists l);
    }

    private void refresh() {
        setBusy(true);
        final String t = token();
        AvraMod.queue.postRunnable(() -> {
            AvraMod.Lists l = null;
            try {
                l = TextUtils.isEmpty(t) ? null : AvraMod.Lists.parse(readFile(t)[0]);
            } catch (Throwable e) {
                FileLog.e(e);
            }
            AvraMod.Lists result = l;
            AndroidUtilities.runOnUIThread(() -> {
                if (result != null) AvraMod.setLists(result);
                reloadLocal();
                setBusy(false);
            });
        });
    }

    private void write(Change change, String doneText) {
        setBusy(true);
        final String t = token();
        AvraMod.queue.postRunnable(() -> {
            String error = null;
            AvraMod.Lists result = null;
            try {
                String[] file = readFile(t);
                AvraMod.Lists l = AvraMod.Lists.parse(file[0]);
                String message = change.apply(l);
                putFile(t, l.toJson(), file[1], message);
                result = l;
            } catch (Throwable e) {
                FileLog.e(e);
                error = e.getMessage();
            }
            final AvraMod.Lists r = result;
            final String err = error;
            AndroidUtilities.runOnUIThread(() -> {
                setBusy(false);
                if (r != null) {
                    AvraMod.setLists(r);
                    reloadLocal();
                    update();
                    BulletinFactory.of(this).createSimpleBulletin(R.raw.contact_check, doneText).show();
                    if (getParentActivity() != null) AvraMod.checkBan(getParentActivity());
                } else {
                    BulletinFactory.of(this).createErrorBulletin(formatString(R.string.AvraModWriteFailed, err == null ? "?" : err)).show();
                }
            });
        });
    }

    private static HttpURLConnection open(String url, String method, String token) throws Exception {
        AvraTrust.install();
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod(method);
        c.setConnectTimeout(15000);
        c.setReadTimeout(20000);
        c.setUseCaches(false);
        c.setRequestProperty("User-Agent", "Avragram");
        c.setRequestProperty("Accept", "application/vnd.github+json");
        c.setRequestProperty("Authorization", "Bearer " + token);
        return c;
    }

    private static String body(HttpURLConnection c) throws Exception {
        InputStream in = c.getResponseCode() >= 400 ? c.getErrorStream() : c.getInputStream();
        if (in == null) return "";
        try (InputStream x = in) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = x.read(buf)) > 0) out.write(buf, 0, n);
            return out.toString("UTF-8");
        }
    }

    private static String send(String url, String method, String token, JSONObject json) throws Exception {
        HttpURLConnection c = open(url, method, token);
        if (json != null) {
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            try (OutputStream o = c.getOutputStream()) {
                o.write(json.toString().getBytes(StandardCharsets.UTF_8));
            }
        }
        int code = c.getResponseCode();
        String b = body(c);
        if (code >= 400) throw new Exception("HTTP " + code + " " + new JSONObject(b.isEmpty() ? "{}" : b).optString("message"));
        return b;
    }

    /** {json, sha}; an empty list and null sha when the file or the branch do not exist yet. */
    private static String[] readFile(String token) throws Exception {
        HttpURLConnection c = open(API + "/contents/" + AvraMod.FILE + "?ref=" + AvraMod.BRANCH, "GET", token);
        int code = c.getResponseCode();
        String b = body(c);
        if (code == 404) return new String[]{"{}", null};
        if (code >= 400) throw new Exception("HTTP " + code + " " + new JSONObject(b.isEmpty() ? "{}" : b).optString("message"));
        JSONObject o = new JSONObject(b);
        String content = new String(Base64.decode(o.optString("content", ""), Base64.DEFAULT), StandardCharsets.UTF_8);
        return new String[]{content, o.optString("sha", null)};
    }

    private static void putFile(String token, String json, String sha, String message) throws Exception {
        if (sha == null) ensureBranch(token);
        JSONObject req = new JSONObject()
                .put("message", message)
                .put("content", Base64.encodeToString(json.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP))
                .put("branch", AvraMod.BRANCH);
        if (sha != null) req.put("sha", sha);
        send(API + "/contents/" + AvraMod.FILE, "PUT", token, req);
    }

    /** Creates the moderation branch from main the first time. */
    private static void ensureBranch(String token) throws Exception {
        HttpURLConnection c = open(API + "/git/ref/heads/" + AvraMod.BRANCH, "GET", token);
        if (c.getResponseCode() == 200) return;
        JSONObject main = new JSONObject(send(API + "/git/ref/heads/main", "GET", token, null));
        String sha = main.getJSONObject("object").getString("sha");
        send(API + "/git/refs", "POST", token, new JSONObject().put("ref", "refs/heads/" + AvraMod.BRANCH).put("sha", sha));
    }
}
