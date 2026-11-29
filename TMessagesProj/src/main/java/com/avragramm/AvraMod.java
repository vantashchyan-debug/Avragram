package com.avragramm;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.DispatchQueue;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.LaunchActivity;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

/**
 * Developer moderation of who may use Avragram. Avragram has no server, so the list is a JSON file in the
 * GitHub repository (branch {@link #BRANCH}, file {@link #FILE}) that every app reads; only the developer's
 * admin panel writes it (with a GitHub token kept on the developer's phone).
 * <pre>
 * {"v":1,
 *  "bans": [{"id":123,"u":"name","reason":"…","until":0,"at":1764400000}],     until 0 = forever (unix seconds)
 *  "mutes":[{"id":123,"u":"name","reason":"…","until":0,"at":1764400000}]}
 * </pre>
 * Ban: the app shows a full-screen notice with the reason instead of the chats.
 * Mute: the muted person cannot send messages from Avragram, and other Avragram apps hide every message
 * they send after the mute (in every chat; nothing is archived, even with "fake mute").
 * The last list is cached, so it also works offline.
 */
public final class AvraMod {

    private AvraMod() {
    }

    /** The developer account that sees the admin panel. */
    public static final String ADMIN = "obijenniy_baka";
    public static final String BRANCH = "moderation", FILE = "moderation.json";
    private static final String RAW = "https://raw.githubusercontent.com/" + AvraUpdater.REPO + "/" + BRANCH + "/" + FILE;
    private static final long REFRESH_MS = 10 * 60 * 1000L;

    public static final DispatchQueue queue = new DispatchQueue("avraMod");

    public static final class Entry {
        public long id;
        public String username = "", reason = "";
        /** Unix seconds; 0 = forever. */
        public long until;
        public long at;

        public boolean active(long now) {
            return until == 0 || until > now;
        }

        JSONObject toJson() throws Exception {
            return new JSONObject().put("id", id).put("u", username).put("reason", reason).put("until", until).put("at", at);
        }

        static Entry fromJson(JSONObject o) {
            Entry e = new Entry();
            e.id = o.optLong("id");
            e.username = o.optString("u", "");
            e.reason = o.optString("reason", "");
            e.until = o.optLong("until");
            e.at = o.optLong("at");
            return e;
        }
    }

    public static final class Lists {
        public final ArrayList<Entry> bans = new ArrayList<>();
        public final ArrayList<Entry> mutes = new ArrayList<>();

        public String toJson() {
            try {
                JSONArray b = new JSONArray(), m = new JSONArray();
                for (Entry e : bans) b.put(e.toJson());
                for (Entry e : mutes) m.put(e.toJson());
                return new JSONObject().put("v", 1).put("bans", b).put("mutes", m).toString(1);
            } catch (Exception e) {
                FileLog.e(e);
                return "{\"v\":1,\"bans\":[],\"mutes\":[]}";
            }
        }

        public static Lists parse(String json) {
            Lists l = new Lists();
            if (TextUtils.isEmpty(json)) return l;
            try {
                JSONObject o = new JSONObject(json);
                JSONArray b = o.optJSONArray("bans"), m = o.optJSONArray("mutes");
                if (b != null) for (int i = 0; i < b.length(); i++) l.bans.add(Entry.fromJson(b.getJSONObject(i)));
                if (m != null) for (int i = 0; i < m.length(); i++) l.mutes.add(Entry.fromJson(m.getJSONObject(i)));
            } catch (Exception e) {
                FileLog.e(e);
            }
            return l;
        }

        static Entry find(List<Entry> list, long id, long now) {
            for (Entry e : list) if (e.id == id && e.active(now)) return e;
            return null;
        }
    }

    private static volatile Lists lists;
    private static long lastFetch;
    private static View overlay;

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences("avra_mod", 0);
    }

    public static Lists lists() {
        Lists l = lists;
        if (l == null) {
            synchronized (AvraMod.class) {
                if (lists == null) lists = Lists.parse(prefs().getString("json", null));
                l = lists;
            }
        }
        return l;
    }

    /** After the admin panel wrote a new list: apply it at once. */
    public static void setLists(Lists l) {
        lists = l;
        prefs().edit().putString("json", l.toJson()).apply();
    }

    private static long now() {
        return System.currentTimeMillis() / 1000;
    }

    // ---- who is affected ------------------------------------------------------------------------

    public static boolean isAdmin(int account) {
        TLRPC.User u = UserConfig.getInstance(account).getCurrentUser();
        if (u == null) return false;
        if (ADMIN.equalsIgnoreCase(u.username)) return true;
        if (u.usernames != null) {
            for (TLRPC.TL_username n : u.usernames) {
                if (n != null && n.active && ADMIN.equalsIgnoreCase(n.username)) return true;
            }
        }
        return false;
    }

    /** A ban on any logged-in account closes the app (the developer is never affected). */
    public static Entry activeBan() {
        Lists l = lists();
        if (l.bans.isEmpty()) return null;
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            UserConfig uc = UserConfig.getInstance(a);
            if (!uc.isClientActivated() || isAdmin(a)) continue;
            Entry e = Lists.find(l.bans, uc.getClientUserId(), now());
            if (e != null) return e;
        }
        return null;
    }

    public static Entry muteOf(long userId) {
        Lists l = lists();
        return l.mutes.isEmpty() ? null : Lists.find(l.mutes, userId, now());
    }

    /** SendMessagesHelper: the muted user may not send anything (true = blocked, a notice is shown). */
    public static boolean blockSend(int account) {
        if (isAdmin(account)) return false;
        Entry e = muteOf(UserConfig.getInstance(account).getClientUserId());
        if (e == null) return false;
        AndroidUtilities.runOnUIThread(() -> {
            org.telegram.ui.ActionBar.BaseFragment f = LaunchActivity.getSafeLastFragment();
            if (f != null) {
                BulletinFactory.of(f).createErrorBulletin(e.until == 0 ? getString(R.string.AvraModMutedForever)
                        : formatString(R.string.AvraModMutedUntil, date(e.until))).show();
            }
        });
        return true;
    }

    private static long senderId(TLRPC.Message m) {
        if (m == null || m.from_id == null) return m != null && m.peer_id != null && !m.out ? m.peer_id.user_id : 0;
        return m.from_id.user_id;
    }

    /** New message from a muted person (any chat): never shown here. */
    public static boolean hideIncoming(int account, TLRPC.Message m) {
        if (m == null || m.out) return false;
        long from = senderId(m);
        if (from == 0 || from == UserConfig.getInstance(account).getClientUserId()) return false;
        Entry e = muteOf(from);
        return e != null && m.date >= e.at;
    }

    /** History loads: drops the muted person's messages sent after the mute (keeps a page that would become empty). */
    public static void filterLoaded(int account, ArrayList<TLRPC.Message> list) {
        if (list == null || list.isEmpty() || lists().mutes.isEmpty()) return;
        int keep = 0;
        for (TLRPC.Message m : list) if (!hideIncoming(account, m)) keep++;
        if (keep == 0 || keep == list.size()) return;
        for (int i = list.size() - 1; i >= 0; i--) {
            if (hideIncoming(account, list.get(i))) list.remove(i);
        }
    }

    // ---- fetching --------------------------------------------------------------------------------

    /** LaunchActivity.onResume: show the notice if banned, refresh the list now and then. */
    public static void onAppResume(Activity activity) {
        checkBan(activity);
        long t = System.currentTimeMillis();
        if (t - lastFetch < REFRESH_MS) return;
        lastFetch = t;
        queue.postRunnable(() -> {
            String json = download(RAW + "?t=" + (t / 60000));
            if (json == null) return;
            Lists l = Lists.parse(json);
            lists = l;
            prefs().edit().putString("json", l.toJson()).apply();
            AndroidUtilities.runOnUIThread(() -> checkBan(activity));
        });
    }

    static String download(String url) {
        try {
            AvraTrust.install();
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(15000);
            c.setReadTimeout(15000);
            c.setRequestProperty("User-Agent", "Avragram");
            c.setUseCaches(false);
            int code = c.getResponseCode();
            if (code == 404) return "{}"; // no list yet
            if (code != 200) return null;
            try (InputStream in = c.getInputStream()) {
                return readAll(in);
            }
        } catch (Throwable e) {
            FileLog.e(e);
            return null;
        }
    }

    static String readAll(InputStream in) throws java.io.IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        return out.toString("UTF-8");
    }

    // ---- the ban notice --------------------------------------------------------------------------

    public static String date(long unix) {
        return LocaleController.formatDateTime(unix, true);
    }

    public static void checkBan(Activity activity) {
        if (activity == null || activity.isFinishing()) return;
        Entry e = activeBan();
        ViewGroup decor = (ViewGroup) activity.getWindow().getDecorView();
        if (e == null) {
            if (overlay != null && overlay.getParent() != null) ((ViewGroup) overlay.getParent()).removeView(overlay);
            overlay = null;
            return;
        }
        if (overlay != null && overlay.getParent() == decor) {
            decor.removeView(overlay);
        }
        overlay = buildOverlay(activity, e);
        decor.addView(overlay, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private static View buildOverlay(Activity a, Entry e) {
        FrameLayout root = new FrameLayout(a);
        root.setBackgroundColor(0xFF101014);
        root.setClickable(true);
        root.setFocusable(true);
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(dp(32), dp(24), dp(32), dp(24));

        TextView icon = new TextView(a);
        icon.setText("⛔");
        icon.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 56);
        icon.setGravity(Gravity.CENTER);
        col.addView(icon);

        TextView title = text(a, getString(R.string.AvraModBannedTitle), 22, Color.WHITE);
        title.setTypeface(AndroidUtilities.bold());
        title.setPadding(0, dp(16), 0, dp(12));
        col.addView(title);

        if (!TextUtils.isEmpty(e.reason)) {
            col.addView(text(a, formatString(R.string.AvraModBannedReason, e.reason), 16, 0xFFE6E6EA));
        }
        TextView until = text(a, e.until == 0 ? getString(R.string.AvraModBannedForever)
                : formatString(R.string.AvraModBannedUntil, date(e.until)), 15, 0xFFB0B0B8);
        until.setPadding(0, dp(10), 0, 0);
        col.addView(until);

        TextView info = text(a, getString(R.string.AvraModBannedInfo), 14, 0xFF8A8A94);
        info.setPadding(0, dp(18), 0, dp(28));
        col.addView(info);

        TextView close = text(a, getString(R.string.AvraModBannedClose), 16, Color.WHITE);
        close.setTypeface(AndroidUtilities.bold());
        close.setPadding(dp(28), dp(12), dp(28), dp(12));
        close.setBackground(org.telegram.ui.ActionBar.Theme.createRoundRectDrawable(dp(22), 0xFF3A3A44));
        close.setOnClickListener(v -> a.finishAffinity());
        col.addView(close, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        root.addView(col, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        return root;
    }

    private static TextView text(Activity a, CharSequence s, int sp, int color) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, sp);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER);
        t.setTypeface(Typeface.DEFAULT);
        return t;
    }

    /** Admin panel helper: display name of an entry. */
    public static String title(Entry e) {
        if (!TextUtils.isEmpty(e.username)) return "@" + e.username;
        return String.valueOf(e.id);
    }

    public static ArrayList<Entry> active(List<Entry> list) {
        ArrayList<Entry> out = new ArrayList<>();
        long n = now();
        for (Entry e : list) if (e.active(n)) out.add(e);
        Collections.sort(out, (x, y) -> Long.compare(y.at, x.at));
        return out;
    }

    static String userTitle(TLRPC.User u) {
        return u == null ? "" : UserObject.getUserName(u);
    }

    static int serverTime(int account) {
        return ConnectionsManager.getInstance(account).getCurrentTime();
    }
}
