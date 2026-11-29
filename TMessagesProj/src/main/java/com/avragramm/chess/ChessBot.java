package com.avragramm.chess;

import org.telegram.messenger.R;

/**
 * Bot levels. The two weakest are Avragram's own {@link ChessAi} (Stockfish cannot play below ~1350),
 * the rest are Stockfish 11 limited with UCI_Elo, the last one is Stockfish at full strength.
 * Without the engine (a CPU it was not built for) the strong levels fall back to ChessAi's strongest.
 */
public final class ChessBot {

    private ChessBot() {
    }

    public static final int LEVELS = 8;
    public static final int[] RATING = {600, 1000, 1400, 1700, 2000, 2300, 2600, 3300};
    public static final int[] NAMES = {R.string.AvraChessLevel0, R.string.AvraChessLevel1, R.string.AvraChessLevel2,
            R.string.AvraChessLevel4, R.string.AvraChessLevel3, R.string.AvraChessLevel5, R.string.AvraChessLevel6,
            R.string.AvraChessLevel7};
    /** Thinking time per move, ms. */
    private static final int[] TIME = {0, 0, 500, 700, 900, 1200, 1500, 2000};

    public static int clamp(int level) {
        return Math.max(0, Math.min(LEVELS - 1, level));
    }

    public static boolean usesStockfish(int level) {
        return clamp(level) >= 2 && Stockfish.available();
    }

    /** Picks a move for the side to move (0 = none). Background thread. */
    public static int think(ChessAi ai, ChessBoard board, int level) {
        level = clamp(level);
        if (level >= 2 && Stockfish.available()) {
            int elo = level == LEVELS - 1 ? 0 : RATING[level];
            Stockfish.Search s = Stockfish.search(board.toFen(), elo, 1, 0, TIME[level]);
            if (s != null && s.best != null) {
                int m = board.copy().parseUci(s.best);
                if (m != 0) return m;
            }
        }
        return ai.think(board, Math.min(level, ChessAi.LEVELS - 1));
    }
}
