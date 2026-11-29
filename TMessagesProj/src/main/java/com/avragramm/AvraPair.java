package com.avragramm;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.text.TextUtils;
import android.util.Base64;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;

import com.avragramm.chess.ChessNet;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.LaunchActivity;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

/**
 * "Trusted pair": two friends who both agreed see what the other one does in Avragram —
 * which chat is open, whom they are typing to, and when one of them forwards the other's messages.
 *
 * <ul>
 *  <li>Consent: an invitation carries only a hash of a 4-digit code; the inviter tells the code in person and
 *      the friend has to type it to accept. Nothing is shared until both sides agreed.</li>
 *  <li>Either side turns it off at once (Privacy settings, or the partner's profile → bottom). The other side
 *      gets a notification and its app stops too. When nothing has come from the partner's app for 3 days (it was
 *      removed), live updates pause until it speaks again.</li>
 *  <li>Transport: hidden messages in the private chat of the two (the same mechanism as AvraChess), read and
 *      deleted for both by the partner's app; protocol line "#avrapair v=1 t=… ".</li>
 * </ul>
 */
public final class AvraPair {

    private AvraPair() {
    }

    public static final String TAG = "#avrapair";
    /** OUT: invitation sent; IN: invitation received; CODE: both confirmed, the code is being typed; ACTIVE: on. */
    public static final int OUT = 0, IN = 1, ACTIVE = 2, CODE = 3;
    /** How long a code is valid after the friend confirmed. */
    public static final long CODE_MS = 5 * 60_000L;
    /** Digits drawn as emoji (the inviter can switch to plain digits). */
    public static final String[] EMOJI = {"🍎", "🐱", "🚀", "⚽", "🌙", "🎸", "🔥", "🐟", "🌵", "🎈"};
    /** Special chat name: "in the chat with you". */
    private static final String YOU = "\u0001you";
    private static final long TYPING_MS = 9_000, CHAT_MS = 15 * 60_000L;
    /** No sign of the partner's app for this long: live updates pause (they would show up as raw text in another app). */
    private static final long SILENT_MS = 3 * 24 * 3600_000L;

    private static boolean reachable(Pair p) {
        return p.state == ACTIVE && System.currentTimeMillis() - Math.max(p.lastHeard, p.since) < SILENT_MS;
    }

    public static final class Pair {
        public long peer;
        public int state;
        public String id = "", hash = "", code = "";
        public long since;
        /** CODE state: the code stops working at this moment (wall clock, so closing the window does not stop it). */
        public long deadline;
        /** I sent the invitation (I show the code; the friend types it). */
        public boolean inviter;
        public boolean bannerHidden;
        /** Last time anything came from the partner's Avragram; silence for days = their app is gone, stop sending. */
        public long lastHeard;
        // live, not stored
        public String chat;
        public long chatAt;
        public String typing;
        public long typingAt;
        String lastSent;
        long lastSentAt, lastPing;

        JSONObject toJson() throws Exception {
            return new JSONObject().put("p", peer).put("s", state).put("i", id).put("h", hash).put("c", code)
                    .put("t", since).put("b", bannerHidden).put("lh", lastHeard).put("dl", deadline).put("iv", inviter);
        }

        static Pair fromJson(JSONObject o) {
            Pair p = new Pair();
            p.peer = o.optLong("p");
            p.state = o.optInt("s");
            p.id = o.optString("i");
            p.hash = o.optString("h");
            p.code = o.optString("c");
            p.since = o.optLong("t");
            p.bannerHidden = o.optBoolean("b");
            p.deadline = o.optLong("dl");
            p.inviter = o.optBoolean("iv", p.state == OUT); // pairs saved by 1.20.x had no flag
            p.lastHeard = o.optLong("lh", p.since);
            return p;
        }
    }

    public interface Listener {
        void onPairsChanged(int account);
    }

    private static final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();
    @SuppressWarnings("unchecked")
    private static final HashMap<Long, Pair>[] cache = new HashMap[UserConfig.MAX_ACCOUNT_COUNT];

    public static void addListener(Listener l) {
        listeners.add(l);
    }

    public static void removeListener(Listener l) {
        listeners.remove(l);
    }

    private static void changed(int account) {
        for (Listener l : listeners) l.onPairsChanged(account);
    }

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences("avra_pair", 0);
    }

    private static synchronized HashMap<Long, Pair> map(int account) {
        if (cache[account] == null) {
            HashMap<Long, Pair> m = new HashMap<>();
            try {
                JSONArray a = new JSONArray(prefs().getString("pairs_" + account, "[]"));
                for (int i = 0; i < a.length(); i++) {
                    Pair p = Pair.fromJson(a.getJSONObject(i));
                    if (p.peer != 0) m.put(p.peer, p);
                }
            } catch (Exception e) {
                FileLog.e(e);
            }
            cache[account] = m;
        }
        return cache[account];
    }

    private static synchronized void save(int account) {
        try {
            JSONArray a = new JSONArray();
            for (Pair p : map(account).values()) a.put(p.toJson());
            prefs().edit().putString("pairs_" + account, a.toString()).apply();
        } catch (Exception e) {
            FileLog.e(e);
        }
        AndroidUtilities.runOnUIThread(() -> refreshCards(account));
        changed(account);
    }

    public static ArrayList<Pair> list(int account) {
        ArrayList<Pair> out = new ArrayList<>(map(account).values());
        java.util.Collections.sort(out, (x, y) -> Long.compare(y.since, x.since));
        return out;
    }

    public static Pair get(int account, long peer) {
        return map(account).get(peer);
    }

    public static boolean isActive(int account, long peer) {
        Pair p = get(account, peer);
        return p != null && p.state == ACTIVE;
    }

    private static boolean anyActive(int account) {
        for (Pair p : map(account).values()) if (p.state == ACTIVE) return true;
        return false;
    }

    // ---- protocol: sending ------------------------------------------------------------------------

    private static String enc(String s) {
        if (s == null || s.isEmpty()) return "-";
        return Base64.encodeToString(s.getBytes(StandardCharsets.UTF_8), Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
    }

    private static String dec(String s) {
        if (s == null || s.equals("-")) return null;
        try {
            return new String(Base64.decode(s, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    private static void send(int account, long peer, String fields) {
        String text = "🤝 Avragram\n" + TAG + " v=1 " + fields;
        AndroidUtilities.runOnUIThread(() -> ChessNet.sendRaw(account, peer, text, null));
    }

    static String hash(String id, String code) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest((id + ":" + code).getBytes(StandardCharsets.UTF_8));
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < 8; i++) b.append(String.format("%02x", d[i]));
            return b.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private static final String CARD_URL = "https://github.com/vantashchyan-debug/Avragram#avrapair-";

    /** Sends the invitation: a hidden protocol line plus a visible card with Confirm / Decline. */
    public static void invite(int account, long peer) {
        SecureRandom r = new SecureRandom();
        Pair p = new Pair();
        p.peer = peer;
        p.state = OUT;
        p.inviter = true;
        p.id = Long.toString(Math.abs(r.nextLong()), 36);
        p.since = System.currentTimeMillis();
        map(account).put(peer, p);
        save(account);
        send(account, peer, "t=inv i=" + p.id);
        String head = getString(R.string.AvraPairCardTitle);
        String text = "🤝 " + head + "\n" + getString(R.string.AvraPairCardText);
        ArrayList<TLRPC.MessageEntity> entities = new ArrayList<>();
        TLRPC.TL_messageEntityTextUrl link = new TLRPC.TL_messageEntityTextUrl();
        link.offset = 3;
        link.length = head.length();
        link.url = CARD_URL + p.id + "-inv";
        entities.add(link);
        TLRPC.TL_messageEntityBold bold = new TLRPC.TL_messageEntityBold();
        bold.offset = 0;
        bold.length = 3 + head.length();
        entities.add(bold);
        AndroidUtilities.runOnUIThread(() -> org.telegram.messenger.SendMessagesHelper.getInstance(account).sendMessage(
                org.telegram.messenger.SendMessagesHelper.SendMessageParams.of(text, peer, null, null, null, false, entities, null, null, true, 0, 0, null, false)));
    }

    /** The invited friend pressed "Confirm": both get the code window, valid for 5 minutes. */
    public static void confirm(int account, long peer) {
        Pair p = get(account, peer);
        if (p == null || p.inviter || (p.state != IN && p.state != CODE)) return;
        p.state = CODE;
        p.hash = "";
        p.deadline = System.currentTimeMillis() + CODE_MS;
        save(account);
        send(account, peer, "t=cfm i=" + p.id);
    }

    public static boolean codeExpired(Pair p) {
        return p.state == CODE && System.currentTimeMillis() > p.deadline;
    }

    /** The invited friend typed the code: false when it is wrong or too late. */
    public static boolean accept(int account, long peer, String code) {
        Pair p = get(account, peer);
        if (p == null || p.state != CODE || p.inviter || TextUtils.isEmpty(p.hash) || codeExpired(p)) return false;
        if (!hash(p.id, code == null ? "" : code.trim()).equals(p.hash)) return false;
        p.state = ACTIVE;
        p.since = System.currentTimeMillis();
        p.lastHeard = p.since;
        save(account);
        send(account, peer, "t=acc i=" + p.id + " h=" + p.hash);
        AndroidUtilities.runOnUIThread(() -> sendState(account, p, true), 1500);
        return true;
    }

    public static void decline(int account, long peer) {
        Pair p = map(account).remove(peer);
        save(account);
        if (p != null) send(account, peer, "t=dec i=" + p.id);
    }

    /** Turns the pair (or a pending invitation) off on both sides. */
    public static void disable(int account, long peer) {
        Pair p = map(account).remove(peer);
        save(account);
        if (p != null) send(account, peer, "t=end i=" + p.id);
    }

    public static void setBannerHidden(int account, long peer, boolean hidden) {
        Pair p = get(account, peer);
        if (p == null) return;
        p.bannerHidden = hidden;
        save(account);
    }

    // ---- what I do --------------------------------------------------------------------------------

    private static long openDialog;
    private static int openAccount = -1;
    private static final Runnable closeLater = () -> {
        if (openAccount >= 0 && openDialog == 0) broadcast(openAccount, true);
    };

    private static String titleFor(int account, Pair p, long dialogId) {
        if (dialogId == 0) return null;
        if (dialogId == p.peer) return YOU;
        MessagesController mc = MessagesController.getInstance(account);
        if (DialogObject.isEncryptedDialog(dialogId)) return getString(R.string.AvraPairSecretChat);
        if (dialogId == UserConfig.getInstance(account).getClientUserId()) return getString(R.string.SavedMessages);
        if (DialogObject.isUserDialog(dialogId)) {
            TLRPC.User u = mc.getUser(dialogId);
            if (u == null) return null;
            String n = UserObject.getUserName(u);
            String un = UserObject.getPublicUsername(u);
            return TextUtils.isEmpty(un) ? n : n + " (@" + un + ")";
        }
        TLRPC.Chat c = mc.getChat(-dialogId);
        return c == null ? null : c.title;
    }

    /** ChatActivity.onResume. */
    public static void onChatOpened(int account, long dialogId) {
        if (!anyActive(account)) return;
        AndroidUtilities.cancelRunOnUIThread(closeLater);
        openAccount = account;
        openDialog = dialogId;
        broadcast(account, false);
    }

    /** ChatActivity.onPause. */
    public static void onChatClosed(int account, long dialogId) {
        if (openDialog != dialogId || openAccount != account) return;
        openDialog = 0;
        if (!anyActive(account)) return;
        AndroidUtilities.cancelRunOnUIThread(closeLater);
        AndroidUtilities.runOnUIThread(closeLater, 2500);
    }

    private static void broadcast(int account, boolean force) {
        for (Pair p : map(account).values()) {
            if (p.state == ACTIVE) sendState(account, p, force);
        }
    }

    private static void sendState(int account, Pair p, boolean force) {
        String chat = account == openAccount ? titleFor(account, p, openDialog) : null;
        String fields = "t=st c=" + enc(chat);
        long now = System.currentTimeMillis();
        if (!reachable(p)) {
            // silent partner: one state message a day at most, so two quiet apps wake each other up again
            if (now - p.lastPing < 24 * 3600_000L) return;
            p.lastPing = now;
        }
        if (!force && fields.equals(p.lastSent) && now - p.lastSentAt < 60_000) return;
        p.lastSent = fields;
        p.lastSentAt = now;
        send(account, p.peer, fields);
    }

    private static final HashMap<String, Long> typingSent = new HashMap<>();

    /** MessagesController.sendTyping: "typing" in some chat. */
    public static void onTyping(int account, long dialogId, int action) {
        if (action != 0 || !anyActive(account)) return;
        long now = System.currentTimeMillis();
        for (Pair p : map(account).values()) {
            if (!reachable(p)) continue;
            String key = account + ":" + p.peer + ":" + dialogId;
            Long last = typingSent.get(key);
            if (last != null && now - last < 7000) continue;
            typingSent.put(key, now);
            String to = titleFor(account, p, dialogId);
            if (to != null) send(account, p.peer, "t=ty to=" + enc(to));
        }
    }

    /** SendMessagesHelper forward: the partner's messages went to someone else. */
    public static void onForward(int account, ArrayList<MessageObject> messages, long toDialog) {
        if (messages == null || messages.isEmpty() || !anyActive(account)) return;
        HashMap<Long, Integer> counts = new HashMap<>();
        for (MessageObject m : messages) {
            if (m == null || m.isOutOwner()) continue;
            long from = m.getFromChatId();
            Pair p = get(account, from);
            if (p != null && reachable(p) && toDialog != p.peer) {
                Integer c = counts.get(from);
                counts.put(from, c == null ? 1 : c + 1);
            }
        }
        for (java.util.Map.Entry<Long, Integer> e : counts.entrySet()) {
            Pair p = get(account, e.getKey());
            String to = titleFor(account, p, toDialog);
            send(account, p.peer, "t=fwd n=" + e.getValue() + " to=" + enc(to == null ? "?" : to));
        }
    }

    // ---- protocol: receiving ------------------------------------------------------------------------

    public static boolean isProtocolText(String text) {
        return text != null && (text.startsWith("🤝 Avragram") || text.contains(TAG + " v="));
    }

    /** From AvraMute.intercept (any thread): a hidden pair message — applied, dropped and deleted for both. */
    public static boolean onMessage(int account, TLRPC.Message message) {
        if (message == null || message.message == null || message.peer_id == null) return false;
        if (message.peer_id.user_id == 0 || !message.message.contains(TAG + " v=")) return false;
        if (message.out) return true; // my own echo
        final long peer = message.peer_id.user_id;
        final String text = message.message;
        final int id = message.id;
        final long date = message.date * 1000L;
        AndroidUtilities.runOnUIThread(() -> {
            process(account, peer, text, date);
            if (id > 0) {
                ArrayList<Integer> ids = new ArrayList<>(1);
                ids.add(id);
                ChessNet.deleteRemote(account, ids);
            }
        });
        return true;
    }

    private static HashMap<String, String> fields(String text) {
        HashMap<String, String> f = new HashMap<>();
        int i = text.indexOf(TAG + " v=");
        if (i < 0) return f;
        for (String part : text.substring(i + TAG.length()).trim().split("\\s+")) {
            int eq = part.indexOf('=');
            if (eq > 0) f.put(part.substring(0, eq), part.substring(eq + 1));
        }
        return f;
    }

    private static String name(int account, long peer) {
        TLRPC.User u = MessagesController.getInstance(account).getUser(peer);
        return u == null ? "?" : UserObject.getUserName(u);
    }

    private static void process(int account, long peer, String text, long date) {
        HashMap<String, String> f = fields(text);
        String t = f.get("t");
        if (t == null) return;
        Pair p = get(account, peer);
        long now = System.currentTimeMillis();
        boolean stale = now - date > 10 * 60_000L; // state updates from a long time ago mean nothing now
        if (p != null && p.state == ACTIVE) {
            boolean wasSilent = !reachable(p);
            long prev = p.lastHeard;
            p.lastHeard = Math.max(p.lastHeard, date);
            if (wasSilent || p.lastHeard - prev > 3600_000L) save(account);
        }
        switch (t) {
            case "inv": {
                if (p != null && p.state == ACTIVE) map(account).remove(peer); // they reinstalled: a new invitation
                Pair n = new Pair();
                n.peer = peer;
                n.state = IN;
                n.id = f.get("i") == null ? "" : f.get("i");
                n.since = now;
                map(account).put(peer, n);
                save(account);
                break;
            }
            case "cfm": {
                // the friend confirmed: make the code, it works for 5 minutes
                if (p == null || !p.inviter || (p.state != OUT && p.state != CODE) || !p.id.equals(f.get("i"))) return;
                SecureRandom r = new SecureRandom();
                p.state = CODE;
                p.code = String.format("%04d", r.nextInt(10000));
                p.hash = hash(p.id, p.code);
                p.deadline = now + CODE_MS;
                save(account);
                send(account, peer, "t=code i=" + p.id + " h=" + p.hash + " d=" + p.deadline);
                notify(account, peer, formatString(R.string.AvraPairConfirmed, name(account, peer)), getString(R.string.AvraPairConfirmedInfo));
                AndroidUtilities.runOnUIThread(() -> openWindow(account, peer));
                break;
            }
            case "code": {
                if (p == null || p.inviter || p.state != CODE || !p.id.equals(f.get("i"))) return;
                p.hash = f.get("h") == null ? "" : f.get("h");
                try {
                    p.deadline = Math.min(Long.parseLong(f.get("d")), now + CODE_MS); // their clock, never longer than 5 min
                } catch (Exception ignore) {
                }
                save(account);
                break;
            }
            case "acc": {
                if (p == null || !p.inviter || p.state != CODE || !p.id.equals(f.get("i")) || !p.hash.equals(f.get("h"))) return;
                p.state = ACTIVE;
                p.since = now;
                p.lastHeard = now;
                p.code = "";
                save(account);
                notify(account, peer, formatString(R.string.AvraPairAccepted, name(account, peer)), null);
                sendState(account, p, true);
                break;
            }
            case "dec": {
                if (p == null || !p.inviter || p.state == ACTIVE || !p.id.equals(f.get("i"))) return;
                map(account).remove(peer);
                save(account);
                notify(account, peer, formatString(R.string.AvraPairDeclined, name(account, peer)), null);
                break;
            }
            case "end": {
                if (p == null) return;
                map(account).remove(peer);
                save(account);
                notify(account, peer, formatString(R.string.AvraPairEnded, name(account, peer)), null);
                break;
            }
            case "st": {
                if (p == null || p.state != ACTIVE || stale) return;
                p.chat = dec(f.get("c"));
                p.chatAt = date;
                changed(account);
                break;
            }
            case "ty": {
                if (p == null || p.state != ACTIVE || stale) return;
                p.typing = dec(f.get("to"));
                p.typingAt = Math.max(date, now - 2000);
                changed(account);
                AndroidUtilities.runOnUIThread(() -> changed(account), TYPING_MS + 200);
                break;
            }
            case "fwd": {
                if (p == null || p.state != ACTIVE) return;
                String to = dec(f.get("to"));
                int n = 1;
                try {
                    n = Integer.parseInt(f.get("n"));
                } catch (Exception ignore) {
                }
                notify(account, peer, formatString(R.string.AvraPairForwarded, name(account, peer), n, YOU.equals(to) ? getString(R.string.AvraPairYou) : to), null);
                break;
            }
        }
    }

    // ---- showing ------------------------------------------------------------------------------------

    private static String chatName(String c) {
        return YOU.equals(c) ? getString(R.string.AvraPairWithYou) : c;
    }

    /** Chat header subtitle with the partner: "✍️ typing → X" or "💬 in X", null when nothing fresh. */
    public static CharSequence subtitle(int account, long userId) {
        Pair p = get(account, userId);
        if (p == null || p.state != ACTIVE) return null;
        long now = System.currentTimeMillis();
        if (p.typing != null && now - p.typingAt < TYPING_MS) {
            return formatString(R.string.AvraPairTypingTo, chatName(p.typing));
        }
        if (p.chat != null && now - p.chatAt < CHAT_MS) {
            return formatString(R.string.AvraPairInChat, chatName(p.chat));
        }
        return null;
    }

    /** Settings / profile: one line about a pair. */
    public static String describe(int account, Pair p) {
        switch (p.state) {
            case OUT: return getString(R.string.AvraPairWaiting);
            case IN: return getString(R.string.AvraPairWantsYou);
            case CODE: return codeExpired(p) ? getString(R.string.AvraPairCodeExpired) : getString(p.inviter ? R.string.AvraPairShowCode : R.string.AvraPairEnterCodeShort);
            default: {
                CharSequence s = subtitle(account, p.peer);
                return s != null ? s.toString() : getString(R.string.AvraPairActive);
            }
        }
    }

    // ---- notifications ------------------------------------------------------------------------------

    private static final String CHANNEL = "avra_pair";

    private static void notify(int account, long peer, String title, String text) {
        BaseFragment f = LaunchActivity.getSafeLastFragment();
        if (f != null && !org.telegram.messenger.ApplicationLoader.mainInterfacePaused) {
            BulletinFactory.of(f).createSimpleBulletin(R.raw.info, title, text == null ? "" : text).show();
            return;
        }
        try {
            Context ctx = ApplicationLoader.applicationContext;
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
                if (nm.getNotificationChannel(CHANNEL) == null) {
                    nm.createNotificationChannel(new NotificationChannel(CHANNEL, getString(R.string.AvraPair), NotificationManager.IMPORTANCE_DEFAULT));
                }
            }
            android.content.Intent open = new android.content.Intent(ctx, LaunchActivity.class);
            open.setAction("com.tmessages.openchat" + Math.random() + Integer.MAX_VALUE);
            open.putExtra("userId", peer);
            open.putExtra("currentAccount", account);
            open.setFlags(32768);
            android.app.PendingIntent pi = android.app.PendingIntent.getActivity(ctx, (int) (peer & 0xffff), open,
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? android.app.PendingIntent.FLAG_IMMUTABLE : 0));
            NotificationCompat.Builder b = new NotificationCompat.Builder(ctx, CHANNEL)
                    .setSmallIcon(R.drawable.notification)
                    .setContentTitle(title)
                    .setAutoCancel(true)
                    .setContentIntent(pi);
            if (text != null) b.setContentText(text);
            NotificationManagerCompat.from(ctx).notify(0x0A1E0000 + (int) (peer & 0xffff), b.build());
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }

    // ---- the invitation card in the chat ----------------------------------------------------------

    public static final int BTN_CONFIRM = 1301, BTN_DECLINE = 1302, BTN_CODE = 1303, BTN_CANCEL = 1304;

    /** Invitation id of a card, or null. */
    public static String cardId(TLRPC.Message m) {
        if (m == null || m.entities == null || m.peer_id == null || m.peer_id.user_id == 0) return null;
        for (TLRPC.MessageEntity e : m.entities) {
            if (!(e instanceof TLRPC.TL_messageEntityTextUrl) || e.url == null) continue;
            int at = e.url.indexOf("#avrapair-");
            if (at < 0) continue;
            String[] x = e.url.substring(at + 10).split("-");
            if (x.length >= 1 && !x[0].isEmpty()) return x[0];
        }
        return null;
    }

    private static final java.util.HashMap<String, ArrayList<java.lang.ref.WeakReference<MessageObject>>> cards = new java.util.HashMap<>();

    public static void addButtons(MessageObject mo, org.telegram.messenger.BotInlineKeyboard.Builder builder) {
        if (mo == null || mo.messageOwner == null) return;
        String id = cardId(mo.messageOwner);
        if (id == null) return;
        synchronized (cards) {
            ArrayList<java.lang.ref.WeakReference<MessageObject>> l = cards.get(id);
            if (l == null) cards.put(id, l = new ArrayList<>());
            for (int i = l.size() - 1; i >= 0; i--) if (l.get(i).get() == null || l.get(i).get() == mo) l.remove(i);
            l.add(new java.lang.ref.WeakReference<>(mo));
        }
        Pair p = get(mo.currentAccount, mo.getDialogId());
        if (p == null || !p.id.equals(id)) {
            if (!mo.isOut() && p == null) builder.addRow(btn(BTN_CONFIRM, R.string.AvraPairConfirm), btn(BTN_DECLINE, R.string.AvraPairDecline));
            return;
        }
        switch (p.state) {
            case IN:
                builder.addRow(btn(BTN_CONFIRM, R.string.AvraPairConfirm), btn(BTN_DECLINE, R.string.AvraPairDecline));
                break;
            case OUT:
                builder.addRow(btn(BTN_CANCEL, R.string.AvraPairCancelInvite));
                break;
            case CODE:
                builder.addRow(btn(BTN_CODE, p.inviter ? R.string.AvraPairShowCode : R.string.AvraPairEnterCodeShort), btn(p.inviter ? BTN_CANCEL : BTN_DECLINE, p.inviter ? R.string.AvraPairCancelInvite : R.string.AvraPairDecline));
                break;
        }
    }

    private static org.telegram.messenger.BotInlineKeyboard.ButtonCustom btn(int id, int text) {
        return new org.telegram.messenger.BotInlineKeyboard.ButtonCustom(id, text, 0);
    }

    private static void refreshCards(int account) {
        synchronized (cards) {
            for (ArrayList<java.lang.ref.WeakReference<MessageObject>> l : cards.values()) {
                for (java.lang.ref.WeakReference<MessageObject> r : l) {
                    MessageObject old = r.get();
                    if (old == null || old.messageOwner == null || old.currentAccount != account) continue;
                    MessageObject n = new MessageObject(old.currentAccount, old.messageOwner, true, true);
                    NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.replaceMessagesObjects, old.getDialogId(), new ArrayList<>(java.util.Collections.singletonList(n)));
                }
            }
        }
    }

    public static boolean onButton(BaseFragment f, MessageObject mo, int id) {
        if (id < BTN_CONFIRM || id > BTN_CANCEL || mo == null) return false;
        int account = mo.currentAccount;
        long peer = mo.getDialogId();
        Pair p = get(account, peer);
        switch (id) {
            case BTN_CONFIRM:
                if (p == null || p.state != IN && p.state != CODE) {
                    BulletinFactory.of(f).createSimpleBulletin(R.raw.info, getString(R.string.AvraPairCardGone)).show();
                    return true;
                }
                confirm(account, peer);
                openWindow(account, peer);
                break;
            case BTN_DECLINE:
                if (p != null && p.state != ACTIVE) decline(account, peer);
                break;
            case BTN_CANCEL:
                if (p != null && p.state != ACTIVE) disable(account, peer);
                break;
            case BTN_CODE:
                openWindow(account, peer);
                break;
        }
        return true;
    }

    /** Opens the code window on the screen in front (both sides). */
    public static void openWindow(int account, long peer) {
        BaseFragment f = LaunchActivity.getSafeLastFragment();
        if (f == null || f.getParentActivity() == null || ApplicationLoader.mainInterfacePaused) return;
        com.avragramm.ui.AvraPairCodeDialog.show(f, account, peer);
    }

    /** Digits → "🍎🐱🚀⚽". */
    public static String emoji(String code) {
        StringBuilder b = new StringBuilder();
        for (char c : code.toCharArray()) if (c >= '0' && c <= '9') b.append(EMOJI[c - '0']);
        return b.toString();
    }
}
