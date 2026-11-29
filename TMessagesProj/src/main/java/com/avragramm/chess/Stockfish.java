package com.avragramm.chess;

import android.os.SystemClock;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;

/**
 * Stockfish 11 (GPL-3, https://github.com/official-stockfish/Stockfish, tag sf_11) as a separate process.
 * The engine ships as jniLibs/&lt;abi&gt;/libstockfish.so — a PIE executable, not a library: Android extracts
 * native libs into nativeLibraryDir (useLegacyPackaging), the one place an app may execute files from.
 * Build: Tools/stockfish/build.sh. Talks UCI over stdin / stdout; all calls block, so use a background thread.
 * The process stops after a minute without work.
 */
public final class Stockfish {

    private Stockfish() {
    }

    /** Same convention as {@link ChessAi}: mate in n plies = ±(MATE - n). */
    public static final int MATE = 100_000;
    /** UCI_Elo range of Stockfish 11. */
    public static final int MIN_ELO = 1350, MAX_ELO = 2850;

    private static final long IDLE_MS = 60_000;

    private static Process process;
    private static Writer stdin;
    private static BufferedReader stdout;
    private static Boolean available;
    private static int limitElo = -1;
    private static final Runnable idleStop = Stockfish::stop;

    public static File binary() {
        return new File(ApplicationLoader.applicationContext.getApplicationInfo().nativeLibraryDir, "libstockfish.so");
    }

    /** The engine exists for this phone's CPU (arm / arm64 builds). */
    public static synchronized boolean available() {
        if (available == null) {
            try {
                available = binary().canExecute() || binary().exists();
            } catch (Throwable e) {
                available = false;
            }
        }
        return available;
    }

    private static synchronized boolean ensure() {
        AndroidUtilities.cancelRunOnUIThread(idleStop);
        if (process != null) {
            try {
                process.exitValue();
                close(); // it died
            } catch (IllegalThreadStateException alive) {
                return true;
            }
        }
        if (!available()) return false;
        try {
            process = new ProcessBuilder(binary().getAbsolutePath()).redirectErrorStream(true).start();
            stdin = new OutputStreamWriter(process.getOutputStream(), StandardCharsets.US_ASCII);
            stdout = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.US_ASCII));
            send("uci");
            if (waitFor("uciok", 5000) == null) {
                close();
                available = false;
                return false;
            }
            int cores = Runtime.getRuntime().availableProcessors();
            send("setoption name Threads value " + (cores >= 4 ? 2 : 1));
            send("setoption name Hash value 16");
            limitElo = -1;
            send("isready");
            waitFor("readyok", 5000);
            return true;
        } catch (Throwable e) {
            FileLog.e(e);
            close();
            available = false;
            return false;
        }
    }

    private static void scheduleStop() {
        AndroidUtilities.cancelRunOnUIThread(idleStop);
        AndroidUtilities.runOnUIThread(idleStop, IDLE_MS);
    }

    public static synchronized void stop() {
        if (process == null) return;
        try {
            send("quit");
        } catch (Throwable ignore) {
        }
        close();
    }

    private static void close() {
        try {
            if (process != null) process.destroy();
        } catch (Throwable ignore) {
        }
        process = null;
        stdin = null;
        stdout = null;
    }

    private static void send(String cmd) throws java.io.IOException {
        stdin.write(cmd);
        stdin.write('\n');
        stdin.flush();
    }

    /** Reads until a line starting with {@code prefix}; null on timeout or end of stream. */
    private static String waitFor(String prefix, long timeoutMs) throws java.io.IOException {
        long until = SystemClock.elapsedRealtime() + timeoutMs;
        String line;
        while ((line = stdout.readLine()) != null) {
            if (line.startsWith(prefix)) return line;
            if (SystemClock.elapsedRealtime() > until) return null;
        }
        return null;
    }

    private static void setStrength(int elo) throws java.io.IOException {
        if (elo == limitElo) return;
        if (elo <= 0) {
            send("setoption name UCI_LimitStrength value false");
            send("setoption name Skill Level value 20");
        } else {
            send("setoption name UCI_LimitStrength value true");
            send("setoption name UCI_Elo value " + Math.max(MIN_ELO, Math.min(MAX_ELO, elo)));
        }
        limitElo = elo;
    }

    /** Result of one search: best move (UCI) and scores of the best lines, side to move's point of view. */
    public static final class Search {
        public String best;
        /** Score of line 1 / line 2 (Integer.MIN_VALUE when there was no second line). */
        public int score1 = 0, score2 = Integer.MIN_VALUE;
    }

    /**
     * @param elo      0 = full strength, else UCI_Elo ({@link #MIN_ELO}..{@link #MAX_ELO})
     * @param multiPv  1 or 2 lines
     * @param depth    depth limit, 0 = none
     * @param ms       time limit
     * @return null when the engine is not available
     */
    public static synchronized Search search(String fen, int elo, int multiPv, int depth, int ms) {
        if (!ensure()) return null;
        try {
            setStrength(elo);
            send("setoption name MultiPV value " + multiPv);
            send("position fen " + fen);
            send("isready");
            if (waitFor("readyok", 5000) == null) {
                close();
                return null;
            }
            send("go" + (depth > 0 ? " depth " + depth : "") + " movetime " + ms);
            Search s = new Search();
            long until = SystemClock.elapsedRealtime() + ms + 10_000;
            String line;
            while ((line = stdout.readLine()) != null) {
                if (line.startsWith("bestmove")) {
                    String[] p = line.split(" ");
                    s.best = p.length > 1 && !p[1].equals("(none)") ? p[1] : null;
                    break;
                }
                if (line.startsWith("info") && line.contains(" score ") && !line.contains("bound")) {
                    int pv = intAfter(line, " multipv ", 1);
                    int score = parseScore(line);
                    if (pv == 1) s.score1 = score;
                    else if (pv == 2) s.score2 = score;
                }
                if (SystemClock.elapsedRealtime() > until) {
                    send("stop");
                }
            }
            if (line == null) {
                close();
                return null;
            }
            return s;
        } catch (Throwable e) {
            FileLog.e(e);
            close();
            return null;
        } finally {
            scheduleStop();
        }
    }

    private static int intAfter(String line, String key, int def) {
        int i = line.indexOf(key);
        if (i < 0) return def;
        i += key.length();
        int j = i;
        while (j < line.length() && (Character.isDigit(line.charAt(j)) || line.charAt(j) == '-')) j++;
        try {
            return Integer.parseInt(line.substring(i, j));
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static int parseScore(String line) {
        if (line.contains(" score mate ")) {
            int n = intAfter(line, " score mate ", 0);
            if (n > 0) return MATE - (2 * n - 1);
            return -(MATE - 2 * Math.abs(n));
        }
        return intAfter(line, " score cp ", 0);
    }
}
