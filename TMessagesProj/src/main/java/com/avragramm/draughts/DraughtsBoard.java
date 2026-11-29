package com.avragramm.draughts;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Random;

/**
 * Russian draughts (шашки): 8×8, 12 men each, white moves first, the dark squares (a1 is dark).
 * <ul>
 *  <li>men move one square diagonally forward and capture forward and backward;</li>
 *  <li>capturing is compulsory, any capturing sequence may be chosen but it must be completed;</li>
 *  <li>a king ("дамка") moves and captures along a whole diagonal and lands on any free square behind the
 *      captured piece (when some of those squares allow a further capture, it must land on one of them);</li>
 *  <li>a man reaching the last row during a capture becomes a king at once and goes on capturing as a king;</li>
 *  <li>captured pieces leave the board only after the whole move ("Turkish strike": a piece is never jumped twice);</li>
 *  <li>who cannot move loses; draw by threefold repetition or 30 plies of king moves without captures.</li>
 * </ul>
 */
public final class DraughtsBoard {

    public static final int WHITE = 1, BLACK = -1;
    public static final int MAN = 1, KING = 2;
    public static final int ONGOING = 0, WIN_WHITE = 1, WIN_BLACK = 2, DRAW = 3;

    /** sq[r * 8 + f]: 0 empty, ±1 man, ±2 king (+ white, − black). r = 0 is White's first row. */
    public final int[] sq = new int[64];
    public int side = WHITE;
    /** Plies in a row with only king moves and no captures. */
    public int quiet;
    public final ArrayList<Move> history = new ArrayList<>();
    private final ArrayList<int[]> undoSq = new ArrayList<>();
    private final ArrayList<int[]> undoMeta = new ArrayList<>();
    private final HashMap<Long, Integer> seen = new HashMap<>();
    private final ArrayList<Long> keys = new ArrayList<>();

    private static final int[][] DIRS = {{1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
    private static final long[][] Z = new long[5][64];
    private static final long Z_SIDE;

    static {
        Random r = new Random(0xD8A06475L);
        for (int p = 0; p < 5; p++) for (int s = 0; s < 64; s++) Z[p][s] = r.nextLong();
        Z_SIDE = r.nextLong();
    }

    public static final class Move {
        /** Squares visited: from, landing squares…, to. */
        public final int[] path;
        /** Squares of the captured pieces, in order. */
        public final int[] caps;
        public final boolean promotes;

        Move(int[] path, int[] caps, boolean promotes) {
            this.path = path;
            this.caps = caps;
            this.promotes = promotes;
        }

        public int from() {
            return path[0];
        }

        public int to() {
            return path[path.length - 1];
        }

        public boolean isCapture() {
            return caps.length > 0;
        }

        /** "c3-d4" or "c3:e5:c7". */
        public String notation() {
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < path.length; i++) {
                if (i > 0) b.append(isCapture() ? ':' : '-');
                b.append(square(path[i]));
            }
            return b.toString();
        }
    }

    public DraughtsBoard() {
        reset();
    }

    public void reset() {
        for (int i = 0; i < 64; i++) sq[i] = 0;
        for (int r = 0; r < 8; r++) {
            for (int f = 0; f < 8; f++) {
                if (!dark(r * 8 + f)) continue;
                if (r <= 2) sq[r * 8 + f] = MAN;
                else if (r >= 5) sq[r * 8 + f] = -MAN;
            }
        }
        side = WHITE;
        quiet = 0;
        history.clear();
        undoSq.clear();
        undoMeta.clear();
        seen.clear();
        keys.clear();
        remember();
    }

    public DraughtsBoard copy() {
        DraughtsBoard b = new DraughtsBoard();
        System.arraycopy(sq, 0, b.sq, 0, 64);
        b.side = side;
        b.quiet = quiet;
        b.history.addAll(history);
        b.seen.clear();
        b.seen.putAll(seen);
        b.keys.clear();
        b.keys.addAll(keys);
        for (int[] u : undoSq) b.undoSq.add(u.clone());
        for (int[] u : undoMeta) b.undoMeta.add(u.clone());
        return b;
    }

    public static boolean dark(int s) {
        return ((s >> 3) + (s & 7)) % 2 == 0;
    }

    public static int rank(int s) {
        return s >> 3;
    }

    public static int file(int s) {
        return s & 7;
    }

    public static String square(int s) {
        return "" + (char) ('a' + file(s)) + (char) ('1' + rank(s));
    }

    public static int parseSquare(String t) {
        if (t == null || t.length() != 2) return -1;
        int f = t.charAt(0) - 'a', r = t.charAt(1) - '1';
        if (f < 0 || f > 7 || r < 0 || r > 7) return -1;
        return r * 8 + f;
    }

    private static int colorOf(int p) {
        return p > 0 ? WHITE : p < 0 ? BLACK : 0;
    }

    private static boolean on(int r, int f) {
        return r >= 0 && r < 8 && f >= 0 && f < 8;
    }

    public long key() {
        long k = side == WHITE ? Z_SIDE : 0;
        for (int s = 0; s < 64; s++) if (sq[s] != 0) k ^= Z[sq[s] + 2][s];
        return k;
    }

    private void remember() {
        long k = key();
        keys.add(k);
        Integer n = seen.get(k);
        seen.put(k, n == null ? 1 : n + 1);
    }

    // ---- move generation ------------------------------------------------------------------------

    /** Every legal move of the side to move (captures only, when there is one). */
    public ArrayList<Move> legal() {
        ArrayList<Move> caps = new ArrayList<>();
        for (int s = 0; s < 64; s++) {
            if (colorOf(sq[s]) == side) captures(s, caps);
        }
        if (!caps.isEmpty()) return caps;
        ArrayList<Move> out = new ArrayList<>();
        for (int s = 0; s < 64; s++) {
            int p = sq[s];
            if (colorOf(p) != side) continue;
            int r = rank(s), f = file(s);
            boolean king = Math.abs(p) == KING;
            for (int[] d : DIRS) {
                if (!king && d[0] != side) continue; // men go forward only
                int rr = r + d[0], ff = f + d[1];
                while (on(rr, ff) && sq[rr * 8 + ff] == 0) {
                    int to = rr * 8 + ff;
                    boolean promote = !king && (side == WHITE ? rr == 7 : rr == 0);
                    out.add(new Move(new int[]{s, to}, new int[0], promote));
                    if (!king) break;
                    rr += d[0];
                    ff += d[1];
                }
            }
        }
        return out;
    }

    private void captures(int from, ArrayList<Move> out) {
        int piece = sq[from];
        sq[from] = 0; // the moving piece has left its square
        ArrayList<Integer> path = new ArrayList<>();
        path.add(from);
        boolean[] taken = new boolean[64];
        dfs(from, Math.abs(piece) == KING, false, path, new ArrayList<>(), taken, out);
        sq[from] = piece;
    }

    private void dfs(int cur, boolean king, boolean promoted, ArrayList<Integer> path, ArrayList<Integer> caps, boolean[] taken, ArrayList<Move> out) {
        boolean any = false;
        int r = rank(cur), f = file(cur);
        for (int[] d : DIRS) {
            if (king) {
                int rr = r + d[0], ff = f + d[1];
                while (on(rr, ff) && sq[rr * 8 + ff] == 0) {
                    rr += d[0];
                    ff += d[1];
                }
                if (!on(rr, ff)) continue;
                int victim = rr * 8 + ff;
                if (taken[victim] || colorOf(sq[victim]) != -side) continue;
                ArrayList<Integer> landings = new ArrayList<>();
                int lr = rr + d[0], lf = ff + d[1];
                while (on(lr, lf) && sq[lr * 8 + lf] == 0) {
                    landings.add(lr * 8 + lf);
                    lr += d[0];
                    lf += d[1];
                }
                if (landings.isEmpty()) continue;
                taken[victim] = true;
                // landings that allow a further capture are compulsory when they exist
                ArrayList<Integer> continuing = new ArrayList<>();
                for (int l : landings) if (canCaptureFrom(l, true, taken)) continuing.add(l);
                ArrayList<Integer> use = continuing.isEmpty() ? landings : continuing;
                for (int l : use) {
                    any = true;
                    path.add(l);
                    caps.add(victim);
                    dfs(l, true, promoted, path, caps, taken, out);
                    caps.remove(caps.size() - 1);
                    path.remove(path.size() - 1);
                }
                taken[victim] = false;
            } else {
                int vr = r + d[0], vf = f + d[1], lr = r + 2 * d[0], lf = f + 2 * d[1];
                if (!on(lr, lf)) continue;
                int victim = vr * 8 + vf, land = lr * 8 + lf;
                if (taken[victim] || colorOf(sq[victim]) != -side || sq[land] != 0) continue;
                any = true;
                taken[victim] = true;
                path.add(land);
                caps.add(victim);
                boolean becomesKing = side == WHITE ? lr == 7 : lr == 0;
                dfs(land, becomesKing, promoted || becomesKing, path, caps, taken, out);
                caps.remove(caps.size() - 1);
                path.remove(path.size() - 1);
                taken[victim] = false;
            }
        }
        if (!any && !caps.isEmpty()) {
            int[] p = new int[path.size()], c = new int[caps.size()];
            for (int i = 0; i < p.length; i++) p[i] = path.get(i);
            for (int i = 0; i < c.length; i++) c[i] = caps.get(i);
            out.add(new Move(p, c, promoted));
        }
    }

    private boolean canCaptureFrom(int cur, boolean king, boolean[] taken) {
        int r = rank(cur), f = file(cur);
        for (int[] d : DIRS) {
            int rr = r + d[0], ff = f + d[1];
            if (king) {
                while (on(rr, ff) && sq[rr * 8 + ff] == 0) {
                    rr += d[0];
                    ff += d[1];
                }
            }
            if (!on(rr, ff)) continue;
            int victim = rr * 8 + ff;
            if (taken[victim] || colorOf(sq[victim]) != -side) continue;
            int lr = rr + d[0], lf = ff + d[1];
            if (on(lr, lf) && sq[lr * 8 + lf] == 0) return true;
        }
        return false;
    }

    // ---- making moves -----------------------------------------------------------------------------

    public void make(Move m) {
        undoSq.add(sq.clone());
        undoMeta.add(new int[]{side, quiet});
        int p = sq[m.from()];
        sq[m.from()] = 0;
        for (int c : m.caps) sq[c] = 0;
        if (m.promotes) p = side * KING;
        sq[m.to()] = p;
        quiet = !m.isCapture() && Math.abs(p) == KING && !m.promotes ? quiet + 1 : 0;
        side = -side;
        history.add(m);
        remember();
    }

    public void unmake() {
        if (undoSq.isEmpty()) return;
        long k = keys.remove(keys.size() - 1);
        Integer n = seen.get(k);
        if (n != null) {
            if (n <= 1) seen.remove(k);
            else seen.put(k, n - 1);
        }
        int[] s = undoSq.remove(undoSq.size() - 1);
        System.arraycopy(s, 0, sq, 0, 64);
        int[] meta = undoMeta.remove(undoMeta.size() - 1);
        side = meta[0];
        quiet = meta[1];
        history.remove(history.size() - 1);
    }

    public int moveCount() {
        return history.size();
    }

    public Move lastMove() {
        return history.isEmpty() ? null : history.get(history.size() - 1);
    }

    /** The legal move written as "c3-d4" / "c3:e5:c7"; null when it is not legal here. */
    public Move parse(String n) {
        if (n == null) return null;
        for (Move m : legal()) if (m.notation().equals(n)) return m;
        return null;
    }

    public int status() {
        if (legal().isEmpty()) return side == WHITE ? WIN_BLACK : WIN_WHITE;
        Integer n = seen.get(keys.get(keys.size() - 1));
        if (n != null && n >= 3) return DRAW;
        if (quiet >= 30) return DRAW;
        return ONGOING;
    }

    public int count(int color, int type) {
        int n = 0;
        for (int p : sq) if (colorOf(p) == color && (type == 0 || Math.abs(p) == type)) n++;
        return n;
    }
}
