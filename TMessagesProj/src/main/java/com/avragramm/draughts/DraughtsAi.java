package com.avragramm.draughts;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Random;

/**
 * The draughts bot: alpha-beta with iterative deepening, forced captures searched further, material
 * (king = 3 men), advancement, centre and back-row guard. Five levels.
 */
public final class DraughtsAi {

    public static final int LEVELS = 5;
    public static final int[] RATING = {600, 1000, 1400, 1800, 2200};
    private static final int[] DEPTH = {2, 4, 6, 9, 14};
    private static final long[] TIME_MS = {300, 600, 1100, 1800, 2800};
    private static final int[] NOISE = {90, 30, 8, 0, 0};
    private static final int[] BLUNDER_PCT = {30, 10, 0, 0, 0};

    private static final int INF = 1_000_000, WIN = 100_000;
    private final Random random = new Random();
    private long deadline;
    private boolean stopped;
    private int nodes;

    /** Best move for the side to move, null when none. Background thread. */
    public DraughtsBoard.Move think(DraughtsBoard src, int level) {
        level = Math.max(0, Math.min(LEVELS - 1, level));
        DraughtsBoard b = src.copy();
        ArrayList<DraughtsBoard.Move> moves = b.legal();
        if (moves.isEmpty()) return null;
        if (moves.size() == 1) return moves.get(0);
        if (random.nextInt(100) < BLUNDER_PCT[level]) return moves.get(random.nextInt(moves.size()));
        deadline = System.currentTimeMillis() + TIME_MS[level];
        stopped = false;
        DraughtsBoard.Move best = moves.get(0);
        for (int depth = 1; depth <= DEPTH[level]; depth++) {
            int alpha = -INF, bestScore = -INF;
            DraughtsBoard.Move bestHere = null;
            ArrayList<Object[]> scored = new ArrayList<>();
            for (DraughtsBoard.Move m : moves) {
                b.make(m);
                int score = -search(b, depth - 1, -INF, NOISE[level] > 0 ? INF : -alpha, 1);
                b.unmake();
                if (stopped) break;
                if (NOISE[level] > 0) score += random.nextInt(NOISE[level] * 2 + 1) - NOISE[level];
                scored.add(new Object[]{m, score});
                if (score > bestScore) {
                    bestScore = score;
                    bestHere = m;
                }
                if (score > alpha) alpha = score;
            }
            if (bestHere != null && (!stopped || scored.size() == moves.size())) best = bestHere;
            if (stopped) break;
            Collections.sort(scored, (x, y) -> Integer.compare((Integer) y[1], (Integer) x[1]));
            moves.clear();
            for (Object[] s : scored) moves.add((DraughtsBoard.Move) s[0]);
            if (bestScore > WIN - 1000) break;
        }
        return best;
    }

    private int search(DraughtsBoard b, int depth, int alpha, int beta, int ply) {
        if ((++nodes & 1023) == 0 && System.currentTimeMillis() > deadline) stopped = true;
        if (stopped) return 0;
        ArrayList<DraughtsBoard.Move> moves = b.legal();
        if (moves.isEmpty()) return -(WIN - ply);
        boolean forced = moves.get(0).isCapture();
        if (depth <= 0 && !forced) return evaluate(b);
        if (depth <= -6) return evaluate(b); // long capture chains: stop somewhere
        if (b.quiet >= 30) return 0;
        // captures with more pieces first
        if (forced && moves.size() > 1) Collections.sort(moves, (x, y) -> Integer.compare(y.caps.length, x.caps.length));
        for (DraughtsBoard.Move m : moves) {
            b.make(m);
            int score = -search(b, depth - 1, -beta, -alpha, ply + 1);
            b.unmake();
            if (stopped) return 0;
            if (score >= beta) return beta;
            if (score > alpha) alpha = score;
        }
        return alpha;
    }

    /** Side to move's point of view. */
    public static int evaluate(DraughtsBoard b) {
        int score = 0;
        int men = 0;
        for (int p : b.sq) if (Math.abs(p) == DraughtsBoard.MAN) men++;
        boolean endgame = men <= 6;
        for (int s = 0; s < 64; s++) {
            int p = b.sq[s];
            if (p == 0) continue;
            int color = p > 0 ? 1 : -1;
            int r = DraughtsBoard.rank(s), f = DraughtsBoard.file(s);
            int v;
            if (Math.abs(p) == DraughtsBoard.KING) {
                v = 300;
                if (r + f == 7 || r == f) v += 10; // long diagonals
            } else {
                int adv = color == 1 ? r : 7 - r;
                v = 100 + adv * (endgame ? 8 : 4);
                if (f >= 2 && f <= 5 && r >= 2 && r <= 5) v += 6;
                if (adv == 0 && !endgame) v += 8; // back row guards against kings
                if (f == 0 || f == 7) v -= 4;
            }
            score += color * v;
        }
        return b.side == DraughtsBoard.WHITE ? score : -score;
    }
}
