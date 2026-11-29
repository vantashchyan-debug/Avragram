package com.avragramm.draughts;

import android.content.SharedPreferences;
import android.text.TextUtils;

import com.avragramm.chess.ChessNet;
import com.avragramm.chess.ChessSound;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;

import java.net.URLDecoder;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Random;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * AvraDraughts online, the same way as AvraChess: every move is a hidden message whose last line carries the
 * whole game ("#avradraughts v=1 g=id t=tc rk=1 w=uid b=uid m=c3-d4.f6-e5 c=ms,ms s=mv r=ratings n=name lb=…"),
 * read and deleted for both by the opponent's Avragram.
 * <p>
 * Competitive modes: a <b>rated</b> game changes the Elo rating of its time control (bullet, blitz, rapid,
 * daily — the same controls as AvraChess), a <b>friendly</b> one does not. Ratings, wins / draws / losses and
 * a leaderboard (you, everyone you played, and the best players they know) are kept on the phone.
 */
public final class DraughtsNet {

    private DraughtsNet() {
    }

    public static final String TAG = "#avradraughts";
    private static final Pattern LINE = Pattern.compile("#avradraughts ([^\\n]*)$");
    public static final int DEFAULT_RATING = 1200;

    public static final int INVITE_OUT = 0, INVITE_IN = 1, ACTIVE = 2, FINISHED = 3, DECLINED = 4;
    public static final int RESULT_NONE = 2;

    public static int category(int tc) {
        return ChessNet.TC[Math.max(0, Math.min(ChessNet.TC.length - 1, tc))][2];
    }

    public static final class Game {
        public String id;
        public int account;
        public long peer;
        public int myColor;
        public int tc;
        public boolean ranked = true;
        public final ArrayList<String> moves = new ArrayList<>();
        public long wms, bms, lastMs;
        public int state;
        public int result = RESULT_NONE;
        public String reason = "";
        public boolean applied;
        public String oppName = "";
        public int oppRating = DEFAULT_RATING;
        public boolean drawOfferIn, drawOfferOut;
        public long created;
        public int myRatingBefore, ratingDelta;
        public boolean starter, cardSent;
        public final ArrayList<Integer> inIds = new ArrayList<>(), outIds = new ArrayList<>();

        public DraughtsBoard board() {
            DraughtsBoard b = new DraughtsBoard();
            for (String n : moves) {
                DraughtsBoard.Move m = b.parse(n);
                if (m == null) break;
                b.make(m);
            }
            return b;
        }

        public int sideToMove() {
            return moves.size() % 2 == 0 ? DraughtsBoard.WHITE : DraughtsBoard.BLACK;
        }

        public boolean myTurn() {
            return state == ACTIVE && sideToMove() == myColor;
        }

        public long remaining(int color) {
            long now = ConnectionsManager.getInstance(account).getCurrentTimeMillis();
            if (ChessNet.isDaily(tc)) {
                if (state != ACTIVE || color != sideToMove()) return ChessNet.TC[tc][0] * 1000L;
                return ChessNet.TC[tc][0] * 1000L - (now - lastMs);
            }
            long stored = color == DraughtsBoard.WHITE ? wms : bms;
            if (state == ACTIVE && color == sideToMove() && lastMs > 0) stored -= now - lastMs;
            return stored;
        }

        JSONObject toJson() throws Exception {
            JSONArray ii = new JSONArray(), oi = new JSONArray();
            for (int i = Math.max(0, inIds.size() - 40); i < inIds.size(); i++) ii.put(inIds.get(i));
            for (int i = Math.max(0, outIds.size() - 40); i < outIds.size(); i++) oi.put(outIds.get(i));
            return new JSONObject().put("id", id).put("a", account).put("p", peer).put("c", myColor).put("tc", tc)
                    .put("rk", ranked).put("m", TextUtils.join(".", moves)).put("w", wms).put("b", bms).put("l", lastMs)
                    .put("s", state).put("r", result).put("why", reason).put("ap", applied).put("on", oppName)
                    .put("or", oppRating).put("di", drawOfferIn).put("do", drawOfferOut).put("cr", created)
                    .put("rb", myRatingBefore).put("rd", ratingDelta).put("st", starter).put("cs", cardSent)
                    .put("ii", ii).put("oi", oi);
        }

        static Game fromJson(JSONObject o) {
            Game g = new Game();
            g.id = o.optString("id");
            g.account = o.optInt("a");
            g.peer = o.optLong("p");
            g.myColor = o.optInt("c", 1);
            g.tc = o.optInt("tc");
            g.ranked = o.optBoolean("rk", true);
            String m = o.optString("m");
            if (!m.isEmpty()) Collections.addAll(g.moves, m.split("\\."));
            g.wms = o.optLong("w");
            g.bms = o.optLong("b");
            g.lastMs = o.optLong("l");
            g.state = o.optInt("s");
            g.result = o.optInt("r", RESULT_NONE);
            g.reason = o.optString("why");
            g.applied = o.optBoolean("ap");
            g.oppName = o.optString("on");
            g.oppRating = o.optInt("or", DEFAULT_RATING);
            g.drawOfferIn = o.optBoolean("di");
            g.drawOfferOut = o.optBoolean("do");
            g.created = o.optLong("cr");
            g.myRatingBefore = o.optInt("rb");
            g.ratingDelta = o.optInt("rd");
            g.starter = o.optBoolean("st");
            g.cardSent = o.optBoolean("cs");
            JSONArray ii = o.optJSONArray("ii"), oi = o.optJSONArray("oi");
            for (int i = 0; ii != null && i < ii.length(); i++) g.inIds.add(ii.optInt(i));
            for (int i = 0; oi != null && i < oi.length(); i++) g.outIds.add(oi.optInt(i));
            return g;
        }
    }

    public interface Listener {
        void onDraughtsUpdate(Game game, boolean incoming);
    }

    private static final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();
    private static HashMap<String, Game> games;
    public static String openGameId;

    public static void addListener(Listener l) {
        listeners.add(l);
    }

    public static void removeListener(Listener l) {
        listeners.remove(l);
    }

    public static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences("avra_draughts", 0);
    }

    private static synchronized HashMap<String, Game> map() {
        if (games == null) {
            games = new HashMap<>();
            try {
                JSONArray a = new JSONArray(prefs().getString("games", "[]"));
                for (int i = 0; i < a.length(); i++) {
                    Game g = Game.fromJson(a.getJSONObject(i));
                    games.put(g.id, g);
                }
            } catch (Exception e) {
                FileLog.e(e);
            }
        }
        return games;
    }

    private static synchronized void save() {
        try {
            ArrayList<Game> list = new ArrayList<>(map().values());
            Collections.sort(list, (x, y) -> Long.compare(y.created, x.created));
            JSONArray a = new JSONArray();
            int finished = 0;
            for (Game g : list) {
                if ((g.state == FINISHED || g.state == DECLINED) && ++finished > 30) {
                    games.remove(g.id);
                    continue;
                }
                a.put(g.toJson());
            }
            prefs().edit().putString("games", a.toString()).apply();
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    public static Game get(String id) {
        return map().get(id);
    }

    public static ArrayList<Game> list(int account) {
        ArrayList<Game> out = new ArrayList<>();
        for (Game g : map().values()) if (g.account == account) out.add(g);
        Collections.sort(out, (x, y) -> {
            int px = priority(x), py = priority(y);
            if (px != py) return Integer.compare(px, py);
            return Long.compare(Math.max(y.lastMs, y.created), Math.max(x.lastMs, x.created));
        });
        return out;
    }

    private static int priority(Game g) {
        if (g.state == INVITE_IN) return 0;
        if (g.myTurn()) return 1;
        if (g.state == ACTIVE) return 2;
        if (g.state == INVITE_OUT) return 3;
        return 4;
    }

    public static void delete(String id) {
        map().remove(id);
        save();
    }

    public static int pending(int account) {
        int n = 0;
        for (Game g : map().values()) if (g.account == account && (g.state == INVITE_IN || g.myTurn())) n++;
        return n;
    }

    // ---- ratings ----------------------------------------------------------------------------------

    public static int rating(int cat) {
        return prefs().getInt("rating_" + cat, DEFAULT_RATING);
    }

    public static int games(int cat) {
        return prefs().getInt("games_" + cat, 0);
    }

    public static int[] wdl(int cat) {
        return new int[]{prefs().getInt("w_" + cat, 0), prefs().getInt("d_" + cat, 0), prefs().getInt("l_" + cat, 0)};
    }

    public static int bestRating() {
        int best = 0;
        for (int c = 0; c < 4; c++) if (games(c) > 0) best = Math.max(best, rating(c));
        return best == 0 ? DEFAULT_RATING : best;
    }

    private static void applyRating(Game g) {
        if (g.applied) return;
        g.applied = true;
        if (!g.ranked || g.result == RESULT_NONE || g.moves.size() < 2) return;
        int cat = category(g.tc);
        int r = rating(cat), n = games(cat);
        double score = g.result == 0 ? 0.5 : g.result == g.myColor ? 1 : 0;
        double expected = 1.0 / (1 + Math.pow(10, (g.oppRating - r) / 400.0));
        int delta = (int) Math.round((n < 20 ? 40 : 20) * (score - expected));
        g.myRatingBefore = r;
        g.ratingDelta = delta;
        String k = score == 1 ? "w_" : score == 0 ? "l_" : "d_";
        prefs().edit().putInt("rating_" + cat, Math.max(100, r + delta)).putInt("games_" + cat, n + 1)
                .putInt(k + cat, prefs().getInt(k + cat, 0) + 1).apply();
        Player p = player(g.peer, true);
        p.ratings[cat] = Math.max(100, g.oppRating - delta);
        p.direct = true;
        p.updated = System.currentTimeMillis();
        savePlayers();
    }

    // ---- leaderboard ------------------------------------------------------------------------------

    public static final class Player {
        public long id;
        public String name = "";
        public final int[] ratings = new int[4];
        public boolean direct;
        public long updated;
        public int heard;

        public int best() {
            int b = 0;
            for (int r : ratings) b = Math.max(b, r);
            return b > 0 ? b : heard;
        }
    }

    private static HashMap<Long, Player> players;

    private static synchronized HashMap<Long, Player> players() {
        if (players == null) {
            players = new HashMap<>();
            try {
                JSONArray a = new JSONArray(prefs().getString("players", "[]"));
                for (int i = 0; i < a.length(); i++) {
                    JSONObject o = a.getJSONObject(i);
                    Player p = new Player();
                    p.id = o.optLong("id");
                    p.name = o.optString("n");
                    JSONArray r = o.optJSONArray("r");
                    for (int c = 0; r != null && c < 4 && c < r.length(); c++) p.ratings[c] = r.optInt(c);
                    p.direct = o.optBoolean("d");
                    p.updated = o.optLong("u");
                    p.heard = o.optInt("h");
                    players.put(p.id, p);
                }
            } catch (Exception e) {
                FileLog.e(e);
            }
        }
        return players;
    }

    private static synchronized void savePlayers() {
        try {
            ArrayList<Player> list = new ArrayList<>(players().values());
            Collections.sort(list, (x, y) -> Integer.compare(y.best(), x.best()));
            JSONArray a = new JSONArray();
            for (int i = 0; i < list.size() && i < 300; i++) {
                Player p = list.get(i);
                JSONArray r = new JSONArray();
                for (int c = 0; c < 4; c++) r.put(p.ratings[c]);
                a.put(new JSONObject().put("id", p.id).put("n", p.name).put("r", r).put("d", p.direct).put("u", p.updated).put("h", p.heard));
            }
            prefs().edit().putString("players", a.toString()).apply();
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    private static Player player(long id, boolean create) {
        Player p = players().get(id);
        if (p == null && create) {
            p = new Player();
            p.id = id;
            players().put(id, p);
        }
        return p;
    }

    /** Everyone known plus you, best first (category -1 = best of all time controls). */
    public static ArrayList<Player> leaderboard(int account, int category) {
        ArrayList<Player> out = new ArrayList<>();
        long self = UserConfig.getInstance(account).getClientUserId();
        for (Player p : players().values()) {
            if (p.id == self) continue;
            if ((category < 0 ? p.best() : p.ratings[category]) > 0) out.add(p);
        }
        Player me = new Player();
        me.id = self;
        me.direct = true;
        me.name = selfName(account);
        for (int c = 0; c < 4; c++) me.ratings[c] = games(c) > 0 ? rating(c) : 0;
        if (category < 0 && me.best() == 0) me.ratings[ChessNet.CAT_RAPID] = DEFAULT_RATING;
        if (category < 0 || me.ratings[category] > 0) out.add(me);
        final int cat = category;
        Collections.sort(out, (x, y) -> Integer.compare(cat < 0 ? y.best() : y.ratings[cat], cat < 0 ? x.best() : x.ratings[cat]));
        return out;
    }

    public static String displayName(int account, Player p) {
        TLRPC.User u = MessagesController.getInstance(account).getUser(p.id);
        if (u != null) {
            String un = UserObject.getPublicUsername(u);
            if (!TextUtils.isEmpty(un)) return "@" + un;
            String n = UserObject.getUserName(u);
            if (!TextUtils.isEmpty(n)) return n;
        }
        return !TextUtils.isEmpty(p.name) ? p.name : "ID " + p.id;
    }

    private static String selfName(int account) {
        TLRPC.User u = UserConfig.getInstance(account).getCurrentUser();
        if (u == null) return "";
        String un = UserObject.getPublicUsername(u);
        return !TextUtils.isEmpty(un) ? "@" + un : UserObject.getUserName(u);
    }

    private static String gossip(int account) {
        StringBuilder b = new StringBuilder();
        int n = 0;
        for (Player p : leaderboard(account, -1)) {
            if (n++ >= 8) break;
            if (b.length() > 0) b.append(',');
            b.append(p.id).append(':').append(p.best()).append(':').append(enc(p.name));
        }
        return b.toString();
    }

    private static void readGossip(int account, String lb) {
        if (TextUtils.isEmpty(lb)) return;
        long self = UserConfig.getInstance(account).getClientUserId();
        for (String e : lb.split(",")) {
            String[] x = e.split(":", 3);
            if (x.length < 2) continue;
            try {
                long id = Long.parseLong(x[0]);
                int r = Integer.parseInt(x[1]);
                if (id == self || r < 100 || r > 3500) continue;
                Player p = player(id, true);
                if (!p.direct) {
                    p.heard = r;
                    p.updated = System.currentTimeMillis();
                }
                if (x.length > 2 && TextUtils.isEmpty(p.name)) p.name = dec(x[2]);
            } catch (Exception ignore) {
            }
        }
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s == null ? "" : s, "UTF-8");
        } catch (Exception e) {
            return "";
        }
    }

    private static String dec(String s) {
        try {
            return URLDecoder.decode(s, "UTF-8");
        } catch (Exception e) {
            return "";
        }
    }

    // ---- sending ----------------------------------------------------------------------------------

    private static String newId() {
        String a = "abcdefghijkmnpqrstuvwxyz23456789";
        Random r = new Random();
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 6; i++) b.append(a.charAt(r.nextInt(a.length())));
        return b.toString();
    }

    private static long now(int account) {
        return ConnectionsManager.getInstance(account).getCurrentTimeMillis();
    }

    /** color: 1 white, -1 black, 0 random. */
    public static Game invite(int account, long peer, int tc, int color, boolean ranked) {
        Game g = new Game();
        g.id = newId();
        g.account = account;
        g.peer = peer;
        g.tc = tc;
        g.ranked = ranked;
        g.myColor = color == 0 ? (new Random().nextBoolean() ? 1 : -1) : color;
        g.wms = g.bms = ChessNet.TC[tc][0] * 1000L;
        g.state = INVITE_OUT;
        g.created = System.currentTimeMillis();
        g.starter = true;
        TLRPC.User u = MessagesController.getInstance(account).getUser(peer);
        if (u != null) g.oppName = UserObject.getUserName(u);
        Player p = players().get(peer);
        if (p != null && p.ratings[category(tc)] > 0) g.oppRating = p.ratings[category(tc)];
        map().put(g.id, g);
        save();
        send(g, "inv", LocaleController.getString(R.string.AvraDraughtsMsgInvite));
        DraughtsCards.sendInvite(g);
        notifyListeners(g, false);
        return g;
    }

    public static void accept(Game g) {
        if (g.state != INVITE_IN) return;
        g.state = ACTIVE;
        g.lastMs = now(g.account);
        save();
        send(g, "acc", LocaleController.getString(R.string.AvraChessMsgAccepted));
        ChessSound.play(ChessSound.START);
        notifyListeners(g, false);
    }

    public static void decline(Game g) {
        if (g.state != INVITE_IN && g.state != INVITE_OUT) return;
        boolean wasIn = g.state == INVITE_IN;
        g.state = DECLINED;
        save();
        send(g, "dec", LocaleController.getString(wasIn ? R.string.AvraChessMsgDeclined : R.string.AvraChessMsgCancelled));
        if (g.starter) DraughtsCards.deleteCards(g, true);
        notifyListeners(g, false);
    }

    public static void move(Game g, DraughtsBoard.Move m) {
        if (!g.myTurn()) return;
        if (!ChessNet.isDaily(g.tc)) {
            long left = g.remaining(g.myColor) + ChessNet.TC[g.tc][1] * 1000L;
            if (g.myColor == 1) g.wms = Math.max(0, left);
            else g.bms = Math.max(0, left);
        }
        g.lastMs = now(g.account);
        g.moves.add(m.notation());
        g.drawOfferIn = false;
        String human = LocaleController.formatString(R.string.AvraChessMsgMove, (g.moves.size() + 1) / 2, m.notation());
        String status = g.drawOfferOut ? "dof" : "mv";
        checkEnd(g);
        if (g.state == FINISHED) human += " · " + resultText(g);
        save();
        send(g, status, human);
        notifyListeners(g, false);
    }

    public static void resign(Game g) {
        if (g.state != ACTIVE) return;
        finish(g, -g.myColor, "resign");
        send(g, "res", LocaleController.getString(R.string.AvraChessMsgResign));
        notifyListeners(g, false);
    }

    public static void offerDraw(Game g) {
        if (g.state != ACTIVE) return;
        if (g.drawOfferIn) {
            finish(g, 0, "agreed");
            send(g, "dac", LocaleController.getString(R.string.AvraChessMsgDrawAgreed));
        } else {
            g.drawOfferOut = true;
            save();
            send(g, "dof", LocaleController.getString(R.string.AvraChessMsgDrawOffer));
        }
        notifyListeners(g, false);
    }

    public static void declineDraw(Game g) {
        if (!g.drawOfferIn) return;
        g.drawOfferIn = false;
        save();
        send(g, "ddc", LocaleController.getString(R.string.AvraChessMsgDrawDeclined));
        notifyListeners(g, false);
    }

    public static void claimTimeout(Game g) {
        if (g.state != ACTIVE) return;
        int side = g.sideToMove();
        if (g.remaining(side) > 0) return;
        finish(g, -side, "time");
        send(g, "flag", resultText(g));
        notifyListeners(g, false);
    }

    private static void send(Game g, String status, String human) {
        StringBuilder b = new StringBuilder();
        b.append("⛀ AvraDraughts · ").append(ChessNet.tcTitle(g.tc)).append('\n').append(human).append('\n');
        long self = UserConfig.getInstance(g.account).getClientUserId();
        long white = g.myColor == 1 ? self : g.peer, black = g.myColor == 1 ? g.peer : self;
        b.append(TAG).append(" v=1 g=").append(g.id).append(" t=").append(g.tc).append(" rk=").append(g.ranked ? 1 : 0)
                .append(" w=").append(white).append(" b=").append(black)
                .append(" m=").append(g.moves.isEmpty() ? "-" : TextUtils.join(".", g.moves))
                .append(" c=").append(g.wms).append(',').append(g.bms)
                .append(" s=").append(status);
        if (g.state == FINISHED) b.append(" res=").append(g.result).append(" why=").append(g.reason);
        StringBuilder r = new StringBuilder();
        for (int c = 0; c < 4; c++) {
            if (c > 0) r.append(',');
            r.append(games(c) > 0 || c == category(g.tc) ? rating(c) : 0);
        }
        b.append(" r=").append(r);
        String name = selfName(g.account);
        if (!TextUtils.isEmpty(name)) b.append(" n=").append(enc(name));
        String lb = gossip(g.account);
        if (!lb.isEmpty()) b.append(" lb=").append(lb);
        String text = b.toString();
        AndroidUtilities.runOnUIThread(() -> ChessNet.sendRaw(g.account, g.peer, text, id -> {
            g.outIds.add(id);
            save();
        }));
    }

    // ---- receiving --------------------------------------------------------------------------------

    public static boolean onMessage(int account, TLRPC.Message message) {
        if (message == null || message.message == null || message.peer_id == null) return false;
        if (message.peer_id.user_id == 0 || !message.message.contains(TAG + " v=")) return false;
        final long peer = message.peer_id.user_id;
        final boolean out = message.out;
        final String text = message.message;
        final long date = message.date * 1000L;
        final int id = message.id;
        AndroidUtilities.runOnUIThread(() -> {
            long self = UserConfig.getInstance(account).getClientUserId();
            Game g = process(account, out ? self : peer, text, date, !out);
            if (!out && id > 0) {
                ArrayList<Integer> ids = new ArrayList<>(1);
                ids.add(id);
                ChessNet.deleteRemote(account, ids);
                if (g != null && !g.inIds.contains(id)) {
                    g.inIds.add(id);
                    save();
                }
            }
        });
        return true;
    }

    /** Re-reads the last AvraDraughts messages with a person. */
    public static void sync(int account, long peer, Runnable done) {
        TLRPC.InputPeer ip = MessagesController.getInstance(account).getInputPeer(peer);
        if (ip == null) {
            if (done != null) done.run();
            return;
        }
        TLRPC.TL_messages_search req = new TLRPC.TL_messages_search();
        req.peer = ip;
        req.q = TAG;
        req.filter = new TLRPC.TL_inputMessagesFilterEmpty();
        req.limit = 40;
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (response instanceof TLRPC.messages_Messages) {
                ArrayList<TLRPC.Message> list = new ArrayList<>(((TLRPC.messages_Messages) response).messages);
                Collections.sort(list, (x, y) -> Integer.compare(x.date, y.date));
                long self = UserConfig.getInstance(account).getClientUserId();
                ArrayList<Integer> read = new ArrayList<>();
                for (TLRPC.Message m : list) {
                    if (m.message == null) continue;
                    process(account, m.out ? self : peer, m.message, m.date * 1000L, !m.out);
                    if (!m.out) read.add(m.id);
                }
                ChessNet.deleteRemote(account, read);
            }
            if (done != null) done.run();
        }));
    }

    private static HashMap<String, String> fields(String text) {
        Matcher mt = LINE.matcher(text);
        if (!mt.find()) return null;
        HashMap<String, String> f = new HashMap<>();
        for (String part : mt.group(1).trim().split("\\s+")) {
            int i = part.indexOf('=');
            if (i > 0) f.put(part.substring(0, i), part.substring(i + 1));
        }
        return f;
    }

    private static boolean legal(ArrayList<String> moves) {
        DraughtsBoard b = new DraughtsBoard();
        for (String n : moves) {
            if (b.status() != DraughtsBoard.ONGOING) return false;
            DraughtsBoard.Move m = b.parse(n);
            if (m == null) return false;
            b.make(m);
        }
        return true;
    }

    private static Game process(int account, long sender, String text, long dateMs, boolean incoming) {
        try {
            HashMap<String, String> f = fields(text);
            if (f == null || !f.containsKey("g")) return null;
            long self = UserConfig.getInstance(account).getClientUserId();
            long white = Long.parseLong(f.get("w")), black = Long.parseLong(f.get("b"));
            if (white != self && black != self) return null;
            long peer = white == self ? black : white;
            if (incoming && sender != peer) return null;
            int tc = Integer.parseInt(f.get("t"));
            if (tc < 0 || tc >= ChessNet.TC.length) return null;
            String id = f.get("g"), status = f.get("s");
            Game g = map().get(id);
            boolean isNew = false;
            if (g == null) {
                if (!"inv".equals(status) && !incoming) return null;
                g = new Game();
                g.id = id;
                g.account = account;
                g.peer = peer;
                g.tc = tc;
                g.ranked = !"0".equals(f.get("rk"));
                g.myColor = white == self ? 1 : -1;
                g.wms = g.bms = ChessNet.TC[tc][0] * 1000L;
                g.state = incoming ? INVITE_IN : INVITE_OUT;
                g.created = dateMs;
                if (!"inv".equals(status)) g.state = ACTIVE;
                g.starter = !incoming && "inv".equals(status);
                map().put(id, g);
                isNew = true;
            }
            if (g.account != account) return null;
            if (incoming) {
                String n = f.get("n");
                if (n != null) g.oppName = dec(n);
                String r = f.get("r");
                if (r != null) {
                    String[] rs = r.split(",");
                    Player p = player(peer, true);
                    p.direct = true;
                    if (!TextUtils.isEmpty(g.oppName)) p.name = g.oppName;
                    for (int c = 0; c < 4 && c < rs.length; c++) {
                        int v = Integer.parseInt(rs[c]);
                        if (v > 0) p.ratings[c] = v;
                    }
                    int cat = category(tc);
                    int mine = cat < rs.length ? Integer.parseInt(rs[cat]) : 0;
                    if (mine > 0 && g.state != FINISHED) g.oppRating = mine;
                    p.updated = System.currentTimeMillis();
                }
                readGossip(account, f.get("lb"));
                savePlayers();
            }
            String m = f.get("m");
            ArrayList<String> theirs = new ArrayList<>();
            if (m != null && !m.equals("-") && !m.isEmpty()) Collections.addAll(theirs, m.split("\\."));
            boolean moved = false;
            if (theirs.size() > g.moves.size() && startsWith(theirs, g.moves) && legal(theirs)) {
                g.moves.clear();
                g.moves.addAll(theirs);
                moved = true;
            }
            String c = f.get("c");
            if (c != null && (moved || isNew)) {
                String[] cs = c.split(",");
                g.wms = Long.parseLong(cs[0]);
                g.bms = Long.parseLong(cs[1]);
            }
            if (moved || isNew) g.lastMs = dateMs;
            if (theirs.size() != g.moves.size()) status = "";
            switch (status == null ? "" : status) {
                case "inv":
                    break;
                case "acc":
                    if (g.state == INVITE_OUT || g.state == INVITE_IN) {
                        g.state = ACTIVE;
                        g.lastMs = dateMs;
                        if (incoming) ChessSound.play(ChessSound.START);
                    }
                    break;
                case "dec":
                    if (g.state == INVITE_OUT || g.state == INVITE_IN) {
                        g.state = DECLINED;
                        if (g.starter && incoming) DraughtsCards.deleteCards(g, true);
                    }
                    break;
                case "res":
                    if (g.state == ACTIVE) finish(g, incoming ? g.myColor : -g.myColor, "resign");
                    break;
                case "dof":
                    if (g.state == ACTIVE && incoming) g.drawOfferIn = true;
                    break;
                case "ddc":
                    if (incoming) g.drawOfferOut = false;
                    break;
                case "dac":
                    if (g.state == ACTIVE) finish(g, 0, "agreed");
                    break;
                case "flag":
                    if (g.state == ACTIVE && f.containsKey("res")) finish(g, Integer.parseInt(f.get("res")), "time");
                    break;
                default:
                    if (g.state == INVITE_OUT || g.state == INVITE_IN) g.state = ACTIVE;
                    break;
            }
            if (moved && incoming) {
                g.drawOfferOut = false;
                if ("dof".equals(status)) g.drawOfferIn = true;
            } else if (moved) {
                g.drawOfferIn = false;
            }
            if (g.state == ACTIVE) checkEnd(g);
            save();
            if (incoming && moved && !id.equals(openGameId)) ChessSound.play(ChessSound.NOTIFY);
            notifyListeners(g, incoming);
            return g;
        } catch (Exception e) {
            FileLog.e(e);
            return null;
        }
    }

    private static boolean startsWith(ArrayList<String> a, ArrayList<String> prefix) {
        if (prefix.size() > a.size()) return false;
        for (int i = 0; i < prefix.size(); i++) if (!a.get(i).equals(prefix.get(i))) return false;
        return true;
    }

    private static void checkEnd(Game g) {
        int st = g.board().status();
        if (st == DraughtsBoard.ONGOING) return;
        if (st == DraughtsBoard.DRAW) finish(g, 0, "draw");
        else finish(g, st == DraughtsBoard.WIN_WHITE ? 1 : -1, "blocked");
    }

    private static void finish(Game g, int result, String reason) {
        if (g.state == FINISHED) return;
        g.state = FINISHED;
        g.result = result;
        g.reason = reason;
        g.drawOfferIn = g.drawOfferOut = false;
        applyRating(g);
        save();
        ChessSound.play(ChessSound.END);
        final Game fg = g;
        AndroidUtilities.runOnUIThread(() -> {
            if (fg.starter && !fg.cardSent) {
                fg.cardSent = true;
                save();
                DraughtsCards.sendResult(fg);
                DraughtsCards.deleteCards(fg, true);
            }
            ChessNet.deleteRemote(fg.account, new ArrayList<>(fg.inIds));
        }, 1500);
    }

    public static String resultText(Game g) {
        String who = g.result == 1 ? LocaleController.getString(R.string.AvraDraughtsWhiteWins)
                : g.result == -1 ? LocaleController.getString(R.string.AvraDraughtsBlackWins)
                : LocaleController.getString(R.string.AvraChessDraw);
        return who + " · " + reasonText(g.reason);
    }

    public static String reasonText(String reason) {
        switch (reason == null ? "" : reason) {
            case "resign": return LocaleController.getString(R.string.AvraChessReasonResign);
            case "time": return LocaleController.getString(R.string.AvraChessReasonTime);
            case "agreed": return LocaleController.getString(R.string.AvraChessReasonAgreed);
            case "draw": return LocaleController.getString(R.string.AvraDraughtsReasonDraw);
            default: return LocaleController.getString(R.string.AvraDraughtsReasonBlocked);
        }
    }

    private static void notifyListeners(Game g, boolean incoming) {
        DraughtsCards.refresh(g);
        for (Listener l : listeners) {
            try {
                l.onDraughtsUpdate(g, incoming);
            } catch (Exception e) {
                FileLog.e(e);
            }
        }
    }
}
