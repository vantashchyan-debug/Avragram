package com.avragramm.chess;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.media.SoundPool;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Random;

/**
 * The mate scene ("neon"): time stops with a violet wave and a shout, the winning king leaps off the board,
 * a yellow frame locks onto the mated king, the king drops on it with a road roller, a MUDA / ORA fist barrage,
 * the final blow drives the mated king into the floor and time moves again.
 * <p>
 * Sounds: the user's own files (Avragram → Fun → Secret animation), else res/raw/chess_tsx_za + chess_tsx_rr when a
 * local build adds them (they are not in the repository), otherwise the synthesised chess_ts_* sounds.
 * The timeline follows the "rr" recording.
 */
public final class ChessTimeStop {

    private ChessTimeStop() {
    }

    private static Scene running;

    public static boolean isRunning() {
        return running != null;
    }

    /** Ends a running scene at once (the screen is closing). */
    public static void cancel() {
        if (running != null) running.finish(false);
    }

    /**
     * @param tinted   views recoloured while time is stopped (the game screen, its action bar)
     * @param kingSq   square of the winning king
     * @param targetSq square of the mated king
     * @param onEnd    called with true when the scene ran to its end or was skipped by a tap, false when cancelled
     */
    public static void play(Activity activity, View[] tinted, ChessBoardView board, int kingSq, int kingPiece, int targetSq,
                            int targetPiece, Done onEnd) {
        cancel();
        if (activity == null || board == null || !board.isLaidOut()) {
            if (onEnd != null) onEnd.run(false);
            return;
        }
        ViewGroup decor = (ViewGroup) activity.getWindow().getDecorView();
        Scene s = new Scene(activity, decor, tinted, board, kingSq, kingPiece, targetSq, targetPiece, onEnd);
        running = s;
        s.start();
    }

    public interface Done {
        void run(boolean completed);
    }

    // ---- synthesised fallback sounds ---------------------------------------------------------------

    private static final String[] SYNTH = {"stop", "jump", "wry", "roller", "resume"};
    private static SoundPool pool;
    private static final int[] synthIds = new int[SYNTH.length];
    private static final java.util.HashSet<Integer> ready = new java.util.HashSet<>();

    public static synchronized void preload() {
        if (pool != null || hasRecording()) return;
        try {
            pool = new SoundPool.Builder().setMaxStreams(3).setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build();
            pool.setOnLoadCompleteListener((sp, id, status) -> {
                synchronized (ChessTimeStop.class) {
                    if (status == 0) ready.add(id);
                }
            });
            Context ctx = ApplicationLoader.applicationContext;
            for (int i = 0; i < SYNTH.length; i++) {
                int res = ctx.getResources().getIdentifier("chess_ts_" + SYNTH[i], "raw", ctx.getPackageName());
                synthIds[i] = res == 0 ? 0 : pool.load(ctx, res, 1);
            }
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }

    private static synchronized void synth(int i) {
        if (pool == null) return;
        int id = synthIds[i];
        if (id != 0 && ready.contains(id)) pool.play(id, 1f, 1f, 2, 0, 1f);
    }

    private static int raw(String name) {
        Context ctx = ApplicationLoader.applicationContext;
        return ctx.getResources().getIdentifier(name, "raw", ctx.getPackageName());
    }

    /** Sound slots of the scene: "za" from the start, "rr" from {@link #OFF} seconds to the end. */
    public static final String SLOT_STOP = "za", SLOT_ROLLER = "rr";

    /** A sound the user picked for a slot (Avragram → Fun → Secret animation), copied into the app files. */
    public static java.io.File customSound(String slot) {
        return new java.io.File(new java.io.File(ApplicationLoader.applicationContext.getFilesDir(), "avra_secret"), slot);
    }

    private static boolean hasSlot(String slot) {
        return customSound(slot).exists() || raw("chess_tsx_" + slot) != 0;
    }

    /** Own sounds (or a local build's recordings) replace the synthesised set. */
    static boolean hasRecording() {
        return hasSlot(SLOT_STOP) || hasSlot(SLOT_ROLLER);
    }

    /** Player for a slot: the user's file first, then a recording built into a local build; null if neither. */
    static MediaPlayer slotPlayer(Context ctx, String slot) {
        java.io.File f = customSound(slot);
        try {
            if (f.exists()) {
                MediaPlayer mp = new MediaPlayer();
                mp.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
                mp.setDataSource(f.getAbsolutePath());
                mp.prepare();
                return mp;
            }
            int res = raw("chess_tsx_" + slot);
            return res == 0 ? null : MediaPlayer.create(ctx, res);
        } catch (Throwable e) {
            FileLog.e(e);
            return null;
        }
    }

    // ---- timeline, seconds from the start of the scene ---------------------------------------------

    private static final float OFF = 5.0f;                     // the second recording starts here
    private static float S(float x) {
        return OFF + x;
    }

    private static final float T_JUMP0 = 1.3f, T_JUMP1 = 2.4f;
    private static final float T_LOCK = S(3.0f);
    private static final float T_DROP0 = S(4.8f), T_HIT = S(7.45f);
    private static final float T_BAR0 = S(7.6f), T_BAR1 = S(31.2f);
    private static final float T_SLAM = S(31.3f);
    private static final float T_BACK0 = S(32.4f), T_BACK1 = S(33.3f);
    private static final float T_RES0 = S(32.6f), T_RES1 = S(34.0f);
    private static final float T_END = S(34.6f);

    private static final Object[][] SUBS = {
            {1.4f, 3.3f, "Время, остановись!"},
            {S(0f), S(1.4f), "6 секунд прошло…"},
            {S(2.3f), S(3.9f), "7 секунд прошло…"},
            {S(13.9f), S(16.8f), "Уже поздно! Тебе не сбежать!"},
            {S(20.9f), S(22.7f), "8 секунд прошло…"},
            {S(24.6f), S(26.6f), "Раздавлю!!"},
            {S(33.1f), S(34.5f), "9 секунд прошло"},
    };

    private static float clamp(float x) {
        return x < 0 ? 0 : x > 1 ? 1 : x;
    }

    private static float seg(float t, float a, float len) {
        return clamp((t - a) / len);
    }

    private static float ease(float x) {
        x = clamp(x);
        return x * x * (3 - 2 * x);
    }

    private static float outBack(float x) {
        x = clamp(x) - 1;
        return 1 + x * x * (2.7f * x + 1.7f);
    }

    private static float lerp(float a, float b, float k) {
        return a + (b - a) * k;
    }

    // ---- the scene -----------------------------------------------------------------------------------

    private static final int GOLD = 0, BLUE = 1, WHITE = 2;

    private static final class Sprite {
        Bitmap bmp;
        float ox, oy; // anchor inside the bitmap
    }

    private static final class Puff {
        float t0, x, y, vx, vy, r0, r1, life;
    }

    private static final class Fist {
        float ph, sp, dx, dy, da, s;
    }

    private static final class Word {
        float t0, rx, ry, rot;
        boolean muda;
    }

    @SuppressLint("ViewConstructor")
    private static final class Scene extends View {
        private final ViewGroup decor;
        private final View[] tinted;
        private final ChessBoardView board;
        private final int kingSq, kingPiece, targetSq, targetPiece;
        private Done onEnd;

        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint layer = new Paint();
        private final Paint tintPaint = new Paint();
        private final Matrix matrix = new Matrix();
        private final RectF rect = new RectF();
        private final Path path = new Path();
        private final Random rnd = new Random();

        private float ox, oy, ex, ey, cell, k; // our king / mated king centres, square size, scale vs the 85 px mock-up
        private float boardTop, boardBottom;
        private float rw, rxc, ryc;              // road roller width, centre x, drum bottom y
        private long start;
        private boolean finished;
        private float tintNow = -1;

        private MediaPlayer za, rr;
        private boolean rrStarted;
        private final boolean recording;
        private final boolean[] synthDone = new boolean[SYNTH.length];

        private Sprite fistGold, fistBlue, roller, king, ghost, enemy;
        private final HashMap<String, Sprite> texts = new HashMap<>();
        private final ArrayList<Puff> puffs = new ArrayList<>();
        private final Fist[] fistsA = new Fist[14], fistsB = new Fist[14];
        private final ArrayList<Word> words = new ArrayList<>();
        private final float[][] particles = new float[60][5];
        private boolean puffJump, puffHit, puffSlam;

        Scene(Activity a, ViewGroup decor, View[] tinted, ChessBoardView board, int kingSq, int kingPiece, int targetSq,
              int targetPiece, Done onEnd) {
            super(a);
            this.decor = decor;
            this.tinted = tinted;
            this.board = board;
            this.kingSq = kingSq;
            this.kingPiece = kingPiece;
            this.targetSq = targetSq;
            this.targetPiece = targetPiece;
            this.onEnd = onEnd;
            this.recording = ChessStyle.sound() != ChessSound.OFF && hasRecording();
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            stroke.setStrokeJoin(Paint.Join.ROUND);
            Random r = new Random(7);
            for (int i = 0; i < 14; i++) {
                fistsA[i] = fist(r);
            }
            for (int i = 0; i < 14; i++) {
                fistsB[i] = fist(r);
            }
            float t = T_BAR0;
            while (t < T_BAR1) {
                words.add(word(r, t, true));
                words.add(word(r, t + 0.11f, false));
                t += 0.2f + r.nextFloat() * 0.1f;
            }
            for (float[] p : particles) {
                p[0] = r.nextFloat();
                p[1] = 30 + r.nextFloat() * 60;
                p[2] = 1.5f + r.nextFloat() * 2.5f;
                p[3] = r.nextFloat();
                p[4] = 0.4f + r.nextFloat() * 0.5f;
            }
        }

        private static Fist fist(Random r) {
            Fist f = new Fist();
            f.ph = r.nextFloat();
            f.sp = 6 + r.nextFloat() * 4;
            f.dx = r.nextFloat() * 2 - 1;
            f.dy = r.nextFloat() * 2 - 1;
            f.da = r.nextFloat() * 1.2f - 0.6f;
            f.s = 0.8f + r.nextFloat() * 0.45f;
            return f;
        }

        private static Word word(Random r, float t0, boolean muda) {
            Word w = new Word();
            w.t0 = t0;
            w.muda = muda;
            w.rx = r.nextFloat() * 2 - 1;
            w.ry = r.nextFloat() * 2 - 1;
            w.rot = (r.nextFloat() * 0.8f - 0.4f) * 57.3f;
            return w;
        }

        void start() {
            preload();
            decor.addView(this, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            int[] me = new int[2], b = new int[2];
            decor.getLocationInWindow(me);
            board.getLocationInWindow(b);
            float[] kc = board.squareCenter(kingSq), tc = board.squareCenter(targetSq);
            ox = b[0] - me[0] + kc[0];
            oy = b[1] - me[1] + kc[1];
            ex = b[0] - me[0] + tc[0];
            ey = b[1] - me[1] + tc[1];
            cell = board.cellSize();
            k = cell / 85f;
            boardTop = b[1] - me[1];
            boardBottom = boardTop + cell * 8;
            float w = decor.getWidth();
            rw = 290 * k;
            rxc = Math.max(rw * 0.52f, Math.min(ex, w - rw * 0.52f));
            ryc = ey + cell * 0.5f;
            buildSprites();
            board.setHiddenSquares(kingSq, -1);
            if (recording) {
                try {
                    Context ctx = getContext();
                    za = slotPlayer(ctx, SLOT_STOP);
                    rr = slotPlayer(ctx, SLOT_ROLLER);
                } catch (Throwable e) {
                    FileLog.e(e);
                }
            }
            start = SystemClock.uptimeMillis();
            if (za != null) za.start();
            else if (!recording) syncSynth(0);
            invalidate();
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (e.getAction() == MotionEvent.ACTION_UP) finish(true); // a tap skips the scene
            return true;
        }

        void finish(boolean completed) {
            if (finished) return;
            finished = true;
            for (MediaPlayer m : new MediaPlayer[]{za, rr}) {
                if (m == null) continue;
                try {
                    m.stop();
                } catch (Throwable ignore) {
                }
                m.release();
            }
            za = rr = null;
            setTint(0);
            for (View v : tinted) {
                if (v == null) continue;
                v.setLayerType(View.LAYER_TYPE_NONE, null);
                v.setTranslationX(0);
                v.setTranslationY(0);
            }
            board.setHiddenSquares(-1, -1);
            if (getParent() != null) decor.removeView(this);
            if (running == this) running = null;
            for (Sprite s : new Sprite[]{fistGold, fistBlue, roller, king, ghost, enemy}) if (s != null) s.bmp.recycle();
            for (Sprite s : texts.values()) s.bmp.recycle();
            texts.clear();
            Done r = onEnd;
            onEnd = null;
            if (r != null) r.run(completed);
        }

        /** Scene time in seconds: after the second recording starts, its start is the anchor. */
        private float now() {
            return (SystemClock.uptimeMillis() - start) / 1000f;
        }

        private void syncSynth(float t) {
            // without the recordings: the synthesised set on the same beats
            float[] at = {0, T_JUMP0, S(22.7f), T_DROP0, T_RES0};
            for (int i = 0; i < at.length; i++) {
                if (!synthDone[i] && t >= at[i]) {
                    synthDone[i] = true;
                    synth(i);
                }
            }
        }

        // ---- colour of the stopped world ----

        private static final float[] ID = {1, 0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 1, 0};
        // deep neon violet whatever the board colours: R = 25 + 0.5 L, G = 5 + 0.22 L, B = 60 + 0.62 L,
        // L = 0.3 R + 0.55 G + 0.15 B (white turns into violet, black into near-black indigo)
        private static final float[] NEON = {
                0.15f, 0.275f, 0.075f, 0, 25,
                0.066f, 0.121f, 0.033f, 0, 5,
                0.186f, 0.341f, 0.093f, 0, 60,
                0, 0, 0, 1, 0};

        private ColorMatrixColorFilter filter(float p) {
            float[] m = new float[20];
            for (int i = 0; i < 20; i++) m[i] = ID[i] + (NEON[i] - ID[i]) * p;
            return new ColorMatrixColorFilter(new ColorMatrix(m));
        }

        private void setTint(float p) {
            if (Math.abs(p - tintNow) < 0.01f && !(p == 0 && tintNow != 0)) return;
            tintNow = p;
            ColorMatrixColorFilter f = p > 0 ? filter(p) : null;
            tintPaint.setColorFilter(f);
            for (View v : tinted) {
                if (v == null) continue;
                if (p <= 0) {
                    v.setLayerType(View.LAYER_TYPE_NONE, null);
                    continue;
                }
                layer.setColorFilter(f);
                if (v.getLayerType() != View.LAYER_TYPE_HARDWARE) v.setLayerType(View.LAYER_TYPE_HARDWARE, layer);
                else v.setLayerPaint(layer);
            }
        }

        // ---- sprites drawn once ----

        private Sprite pieceSprite(int piece, int size, boolean golden) {
            Sprite s = new Sprite();
            s.bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(s.bmp);
            ChessStyle.drawPiece(c, piece, size / 2f, size / 2f, size, ChessStyle.pieceSet(), 1f);
            if (golden) {
                Paint p = new Paint();
                p.setColor(0xFFFFC23A);
                p.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP));
                c.drawRect(0, 0, size, size, p);
            }
            s.ox = s.oy = size / 2f;
            return s;
        }

        private Sprite fistSprite(int fill, int out) {
            float s = 48;
            Sprite sp = new Sprite();
            sp.bmp = Bitmap.createBitmap((int) (3.0f * s), (int) (1.45f * s), Bitmap.Config.ARGB_8888);
            sp.ox = 2.3f * s;
            sp.oy = 0.7f * s;
            Canvas c = new Canvas(sp.bmp);
            c.translate(sp.ox, sp.oy);
            Paint f = new Paint(Paint.ANTI_ALIAS_FLAG);
            Paint o = new Paint(Paint.ANTI_ALIAS_FLAG);
            o.setStyle(Paint.Style.STROKE);
            o.setStrokeWidth(0.08f * s);
            o.setColor(out);
            f.setShader(new LinearGradient(-2.2f * s, 0, -0.4f * s, 0, fill & 0x00FFFFFF, fill, Shader.TileMode.CLAMP));
            c.drawRoundRect(new RectF(-2.2f * s, -0.33f * s, -0.3f * s, 0.33f * s), 0.25f * s, 0.25f * s, f);
            f.setShader(null);
            f.setColor(fill);
            RectF palm = new RectF(-0.55f * s, -0.55f * s, 0.5f * s, 0.55f * s);
            c.drawRoundRect(palm, 0.32f * s, 0.32f * s, f);
            c.drawRoundRect(palm, 0.32f * s, 0.32f * s, o);
            for (float ky : new float[]{-0.39f, -0.13f, 0.13f, 0.39f}) {
                c.drawCircle(0.42f * s, ky * s, 0.15f * s, f);
                c.drawCircle(0.42f * s, ky * s, 0.15f * s, o);
            }
            RectF thumb = new RectF(-0.3f * s, 0.34f * s, 0.34f * s, 0.66f * s);
            c.drawOval(thumb, f);
            c.drawOval(thumb, o);
            return sp;
        }

        private Sprite rollerSprite(float w) {
            float u = w / 100f;
            Sprite sp = new Sprite();
            sp.bmp = Bitmap.createBitmap((int) (112 * u), (int) (94 * u), Bitmap.Config.ARGB_8888);
            sp.ox = 56 * u;
            sp.oy = 89 * u;
            Canvas c = new Canvas(sp.bmp);
            c.translate(sp.ox, sp.oy);
            float L = -50 * u;
            Paint f = new Paint(Paint.ANTI_ALIAS_FLAG);
            Paint o = new Paint(Paint.ANTI_ALIAS_FLAG);
            o.setStyle(Paint.Style.STROKE);
            o.setStrokeWidth(1.2f * u);
            o.setColor(0xFF1A120C);
            int yel = 0xFFF5BA0D, dk = 0xFF292930;
            // wheels, body, cab
            circle(c, f, o, L + 80 * u, -14 * u, 14 * u, dk);
            circle(c, f, o, L + 80 * u, -14 * u, 6 * u, 0xFF8C9199);
            box(c, f, o, L + 18 * u, -42 * u, L + 100 * u, -16 * u, 4 * u, yel);
            box(c, f, o, L + 64 * u, -52 * u, L + 98 * u, -40 * u, 3 * u, yel);
            box(c, f, o, L + 40 * u, -82 * u, L + 66 * u, -42 * u, 3 * u, dk);
            box(c, f, o, L + 36 * u, -86 * u, L + 70 * u, -80 * u, 2 * u, yel);
            box(c, f, o, L + 44 * u, -76 * u, L + 62 * u, -58 * u, 2 * u, 0xFF9ED4F0);
            c.save();
            c.clipRect(L + 18 * u, -42 * u, L + 32 * u, -16 * u);
            f.setColor(dk);
            for (int i = -3; i < 6; i++) {
                float sx = L + 18 * u + i * 6 * u;
                Path p = new Path();
                p.moveTo(sx, -16 * u);
                p.lineTo(sx + 3 * u, -16 * u);
                p.lineTo(sx + 29 * u, -42 * u);
                p.lineTo(sx + 26 * u, -42 * u);
                p.close();
                c.drawPath(p, f);
            }
            c.restore();
            f.setShader(new LinearGradient(0, -40 * u, 0, 0, new int[]{0xFFD9DBE3, 0xFF7A828F, 0xFF3D424A}, null, Shader.TileMode.CLAMP));
            c.drawCircle(L + 18 * u, -20 * u, 20 * u, f);
            f.setShader(null);
            c.drawCircle(L + 18 * u, -20 * u, 20 * u, o);
            circle(c, f, o, L + 18 * u, -20 * u, 7 * u, dk);
            circle(c, f, o, L + 18 * u, -20 * u, 4 * u, yel);
            f.setColor(dk);
            c.drawRect(L + 90 * u, -66 * u, L + 93 * u, -52 * u, f);
            f.setColor(0xFF261A0D);
            f.setTypeface(Typeface.DEFAULT_BOLD);
            f.setTextSize(9 * u);
            c.drawText("AVRA", L + 66 * u, -23 * u, f);
            return sp;
        }

        private static void box(Canvas c, Paint f, Paint o, float x0, float y0, float x1, float y1, float r, int col) {
            RectF rr = new RectF(x0, y0, x1, y1);
            f.setColor(col);
            c.drawRoundRect(rr, r, r, f);
            c.drawRoundRect(rr, r, r, o);
        }

        private static void circle(Canvas c, Paint f, Paint o, float x, float y, float r, int col) {
            f.setColor(col);
            c.drawCircle(x, y, r, f);
            c.drawCircle(x, y, r, o);
        }

        /** A shout rendered once: neon glow, dark outline, gradient fill, slanted. */
        private Sprite text(String s, int style, float size) {
            String key = s + "|" + style + "|" + (int) size;
            Sprite cached = texts.get(key);
            if (cached != null) return cached;
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
            p.setTextSize(size);
            float tw = p.measureText(s);
            float max = getWidth() * 0.94f;
            if (tw > max) {
                size *= max / tw;
                p.setTextSize(size);
                tw = p.measureText(s);
            }
            float pad = size * 0.5f;
            int bw = (int) (tw + pad * 2 + size * 0.25f), bh = (int) (size * 1.7f);
            Sprite sp = new Sprite();
            sp.bmp = Bitmap.createBitmap(Math.max(1, bw), Math.max(1, bh), Bitmap.Config.ARGB_8888);
            sp.ox = bw / 2f;
            sp.oy = bh / 2f;
            Canvas c = new Canvas(sp.bmp);
            c.translate(sp.ox, sp.oy);
            c.skew(-0.18f, 0);
            float x = -tw / 2, y = size * 0.36f;
            Paint st = new Paint(p);
            st.setStyle(Paint.Style.STROKE);
            st.setStrokeJoin(Paint.Join.ROUND);
            if (style != WHITE) {
                int glow = style == GOLD ? 0xFFFF8019 : 0xFF664DFF;
                for (int i = 6; i > 0; i--) {
                    st.setColor(glow);
                    st.setAlpha(26);
                    st.setStrokeWidth(size * 0.06f * i);
                    c.drawText(s, x, y, st);
                }
            }
            st.setAlpha(255);
            st.setColor(style == BLUE ? 0xFF0D0533 : style == GOLD ? 0xFF260826 : 0xFF000000);
            st.setStrokeWidth(size * (style == WHITE ? 0.12f : 0.14f));
            c.drawText(s, x, y, st);
            if (style == WHITE) {
                p.setColor(Color.WHITE);
            } else {
                int[] cols = style == GOLD ? new int[]{0xFFFFF7B3, 0xFFFFC71A, 0xFFE0660A} : new int[]{0xFFD9D9FF, 0xFF8C73FF, 0xFF4026B3};
                p.setShader(new LinearGradient(0, -size * 0.6f, 0, size * 0.4f, cols, null, Shader.TileMode.CLAMP));
            }
            c.drawText(s, x, y, p);
            texts.put(key, sp);
            return sp;
        }

        private void buildSprites() {
            fistGold = fistSprite(0xFFFFCC40, 0xFF734000);
            fistBlue = fistSprite(0xFF9480FF, 0xFF291473);
            roller = rollerSprite(rw);
            int ks = (int) Math.min(512, cell * 3.4f);
            king = pieceSprite(kingPiece, ks, false);
            ghost = pieceSprite(kingPiece, ks, true);
            enemy = pieceSprite(targetPiece, (int) cell, false);
        }

        private void sprite(Canvas c, Sprite s, float x, float y, float size, float rotDeg, float alpha) {
            if (alpha <= 0 || s == null) return;
            float sc = size / s.bmp.getWidth();
            spriteScaled(c, s, x, y, sc, sc, rotDeg, alpha);
        }

        private void spriteScaled(Canvas c, Sprite s, float x, float y, float sx, float sy, float rotDeg, float alpha) {
            if (alpha <= 0 || s == null) return;
            matrix.reset();
            matrix.postTranslate(-s.ox, -s.oy);
            matrix.postScale(sx, sy);
            matrix.postRotate(rotDeg);
            matrix.postTranslate(x, y);
            paint.setShader(null);
            paint.setAlpha((int) (255 * clamp(alpha)));
            c.drawBitmap(s.bmp, matrix, paint);
            paint.setAlpha(255);
        }

        private void shout(Canvas c, String s, int style, float x, float y, float size, float scale, float rotDeg, float alpha) {
            if (alpha <= 0) return;
            Sprite sp = text(s, style, size);
            spriteScaled(c, sp, x, y, scale, scale, rotDeg, alpha);
        }

        // ---- the frame ----

        private float[] kingState(float t) {
            float big = cell * 1.7f;
            float w = getWidth();
            if (t < T_JUMP0) {
                float pre = ease(seg(t, 0, 1.0f));
                return new float[]{ox, oy - pre * cell * 0.3f, cell * (1 + 0.25f * pre), 0};
            }
            if (t < T_JUMP1) {
                float q = ease(seg(t, T_JUMP0, T_JUMP1 - T_JUMP0));
                float x = lerp(ox, w * 0.5f, q), y = lerp(oy, -cell * 3, q) - (float) Math.sin(Math.PI * q) * cell * 2;
                return new float[]{x, y, lerp(cell * 1.25f, cell * 3.2f, (float) Math.sin(Math.PI * Math.min(1, q * 1.4f) * 0.5f)), 1};
            }
            if (t < T_DROP0) return new float[]{w * 0.5f, -cell * 4, big, 2};
            float top = ryc - rw * 0.88f;
            float kx = rxc - rw * 0.05f, ky = top - big * 0.42f;
            if (t < T_HIT) {
                float q = seg(t, T_DROP0, T_HIT - T_DROP0);
                return new float[]{kx, lerp(-rw, ky, q * q), big, 3};
            }
            if (t < T_BACK0) {
                float bob = t >= T_BAR0 && t < T_BAR1 ? (float) Math.sin(t * 40) * 4 * k : 0;
                return new float[]{kx, ky + bob, big, 4};
            }
            float q = ease(seg(t, T_BACK0, T_BACK1 - T_BACK0));
            return new float[]{lerp(kx, ox, q), lerp(ky, oy, q) - (float) Math.sin(Math.PI * q) * cell * 2.5f, lerp(big, cell, q), 5};
        }

        /** x, y, rotation (deg), alpha, squash; null before the drop */
        private float[] rollerState(float t) {
            if (t < T_DROP0) return null;
            if (t < T_HIT) {
                float q = seg(t, T_DROP0, T_HIT - T_DROP0);
                q *= q;
                return new float[]{rxc + (1 - q) * cell * 1.2f, lerp(-rw * 0.2f, ryc, q), (1 - q) * -26f, 1, 1};
            }
            if (t < T_SLAM) {
                float b = seg(t, T_HIT, 0.3f);
                float y = ryc - (b < 1 ? (float) Math.sin(Math.PI * b) * cell * 0.3f : 0);
                if (t >= T_BAR0 && t < T_BAR1) {
                    y -= ((float) Math.sin(t * 1.3f) * 0.5f + 0.5f) * cell * 0.35f + (float) Math.sin(t * 37) * 3 * k;
                }
                return new float[]{rxc, y, 0, 1, 1};
            }
            float q = seg(t, T_SLAM, 0.25f);
            float sq = 1 - 0.25f * (float) Math.sin(Math.PI * q);
            float a = 1 - ease(seg(t, T_SLAM + 0.7f, 0.8f));
            return new float[]{rxc, ryc + cell * 0.15f * Math.min(1, q * 2), 0, a, sq};
        }

        private void puffs(float t0, float x, float y, int n, float spread, float size, float life) {
            Random r = new Random((long) (t0 * 1000));
            for (int i = 0; i < n; i++) {
                Puff p = new Puff();
                double a = r.nextFloat() * Math.PI * 2;
                float v = spread * (0.5f + r.nextFloat());
                p.t0 = t0;
                p.x = x + (r.nextFloat() * 2 - 1) * spread * 0.3f;
                p.y = y;
                p.vx = (float) Math.cos(a) * v;
                p.vy = -Math.abs((float) Math.sin(a)) * v * 0.6f;
                p.r0 = size * 0.35f;
                p.r1 = size * (0.8f + r.nextFloat() * 0.8f);
                p.life = life * (0.7f + r.nextFloat() * 0.6f);
                puffs.add(p);
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (finished) return;
            float t = now();
            if (rr != null && !rrStarted && t >= OFF) {
                rrStarted = true;
                try {
                    rr.start();
                } catch (Throwable e) {
                    FileLog.e(e);
                }
                // keep the picture locked to the recording from its first sample
                start = SystemClock.uptimeMillis() - (long) (OFF * 1000);
                t = OFF;
            }
            if (!recording) syncSynth(t);
            if (t >= T_END) {
                post(() -> finish(true));
                return;
            }
            float w = getWidth(), h = getHeight();
            float diag = (float) Math.hypot(w, h);

            // the stopped world
            float p = ease(seg(t, 0.25f, 0.6f)) * (1 - ease(seg(t, T_RES0, T_RES1 - T_RES0)));
            setTint(p);

            // hide what the scene draws itself
            board.setHiddenSquares(t < T_BACK1 ? kingSq : -1, t >= T_SLAM ? targetSq : -1);

            // shake
            float shake = 0;
            if (t >= 0.25f && t < 0.55f) shake = 10 * k;
            if (t >= T_HIT && t < T_HIT + 0.6f) shake = 26 * k * (1 - (t - T_HIT) / 0.6f);
            if (t >= T_BAR0 && t < T_BAR1) shake = 5 * k;
            if (t >= T_SLAM && t < T_SLAM + 0.8f) shake = 34 * k * (1 - (t - T_SLAM) / 0.8f);
            float sx = shake > 0 ? (rnd.nextFloat() * 2 - 1) * shake : 0, sy = shake > 0 ? (rnd.nextFloat() * 2 - 1) * shake : 0;
            for (View v : tinted) {
                if (v != null) {
                    v.setTranslationX(sx);
                    v.setTranslationY(sy);
                }
            }
            canvas.save();
            canvas.translate(sx, sy);

            // the crater and the mated king sinking into the floor (drawn in the board's colours)
            if (t >= T_SLAM) {
                float sink = ease(seg(t, T_SLAM, 0.35f));
                canvas.saveLayer(ex - cell, ey - cell, ex + cell, ey + cell * 1.5f, tintPaint);
                canvas.save();
                canvas.clipRect(ex - cell / 2, ey - cell / 2, ex + cell / 2, ey + cell / 2);
                sprite(canvas, enemy, ex, ey + cell * 0.8f * sink, cell * (1 - 0.15f * sink), 0, 1);
                canvas.restore();
                float a = ease(seg(t, T_SLAM, 0.2f));
                paint.setShader(null);
                paint.setColor(Color.argb((int) (190 * a), 13, 8, 8));
                rect.set(ex - cell * 0.55f, ey + cell * 0.1f - cell * 0.25f, ex + cell * 0.55f, ey + cell * 0.1f + cell * 0.25f);
                canvas.drawOval(rect, paint);
                Random r = new Random(3);
                stroke.setShader(null);
                stroke.setColor(Color.argb((int) (215 * a), 20, 13, 13));
                stroke.setStrokeWidth(3 * k);
                for (int i = 0; i < 9; i++) {
                    double ang = i * 2 * Math.PI / 9 + r.nextFloat() * 0.4 - 0.2;
                    float len = cell * (0.7f + r.nextFloat() * 0.9f);
                    path.reset();
                    path.moveTo(ex, ey + cell * 0.1f);
                    for (int j = 1; j < 4; j++) {
                        double aj = ang + r.nextFloat() * 0.6 - 0.3;
                        path.lineTo(ex + (float) Math.cos(aj) * len * j / 3, ey + cell * 0.1f + (float) Math.sin(aj) * len * j / 3 * 0.6f);
                    }
                    canvas.drawPath(path, stroke);
                }
                canvas.restore();
            }

            // waves
            if (t >= 0.25f && t < 1.25f) {
                float q = t - 0.25f, r = diag * ease(q);
                stroke.setShader(null);
                stroke.setColor(Color.argb((int) (217 * (1 - q)), 255, 242, 255));
                stroke.setStrokeWidth(40 * k * (1 - q) + 2);
                canvas.drawCircle(ox, oy, r, stroke);
                stroke.setColor(Color.argb((int) (128 * (1 - q)), 191, 102, 255));
                stroke.setStrokeWidth(120 * k * (1 - q) + 2);
                canvas.drawCircle(ox, oy, r * 0.92f, stroke);
            }
            if (t >= T_RES0 && t < T_RES0 + 1) {
                float q = t - T_RES0, r = diag * (1 - ease(q));
                stroke.setColor(Color.argb((int) (153 * q), 255, 255, 255));
                stroke.setStrokeWidth(24 * k);
                canvas.drawCircle(ox, oy, r, stroke);
            }

            // neon particles drifting up while time stands still
            if (p > 0) {
                paint.setShader(null);
                for (float[] pt : particles) {
                    float y = ((pt[3] * h - t * pt[1] * k) % h + h) % h;
                    paint.setColor(Color.argb((int) (153 * p), 255, (int) (255 * pt[4]), 255));
                    canvas.drawCircle(pt[0] * w, y, pt[2] * k, paint);
                }
            }

            // target lock: yellow transparent outline square over the mated king
            if (t >= T_LOCK && t < T_HIT + 0.05f) {
                float q = seg(t, T_LOCK, 0.25f), pulse = 1 + 0.08f * (float) Math.sin((t - T_LOCK) * 14);
                float size = cell * lerp(2.4f, 1.05f, outBack(q)) * pulse;
                stroke.setShader(null);
                for (int i = 4; i > 0; i--) {
                    stroke.setColor(Color.argb((int) (31 * q), 255, 224, 26));
                    stroke.setStrokeWidth((5 + i * 6) * k);
                    canvas.drawRect(ex - size / 2, ey - size / 2, ex + size / 2, ey + size / 2, stroke);
                }
                stroke.setColor(Color.argb((int) (242 * q), 255, 224, 26));
                stroke.setStrokeWidth(5 * k);
                canvas.drawRect(ex - size / 2, ey - size / 2, ex + size / 2, ey + size / 2, stroke);
            }

            float[] ks = kingState(t);
            float kx = ks[0], ky = ks[1], kSize = ks[2];
            int kmode = (int) ks[3];

            if (!puffJump && t >= T_JUMP0) {
                puffJump = true;
                puffs(T_JUMP0, ox, oy, 14, cell * 0.8f, cell * 1.2f, 1.1f);
            }

            // golden aura behind our king
            float aura = ease(seg(t, 0.25f, 0.8f)) * (1 - ease(seg(t, T_BACK0, 0.6f)));
            if (aura > 0 && kmode != 2) {
                float gr = kSize * 1.4f;
                paint.setShader(new RadialGradient(kx, ky, gr, new int[]{Color.argb((int) (191 * aura), 255, 217, 90),
                        Color.argb((int) (82 * aura), 255, 166, 26), Color.argb(0, 255, 153, 0)}, new float[]{0, 0.55f, 1}, Shader.TileMode.CLAMP));
                canvas.drawCircle(kx, ky, gr, paint);
                paint.setShader(null);
                stroke.setShader(null);
                stroke.setStrokeWidth(4 * k);
                stroke.setColor(Color.argb((int) (153 * aura), 255, 224, 115));
                for (int i = 0; i < 18; i++) {
                    double a = i * 2 * Math.PI / 18 + t * 1.1;
                    float r0 = gr * 0.72f, r1 = gr * (1.05f + 0.25f * (float) Math.sin(t * 11 + i));
                    canvas.drawLine(kx + (float) Math.cos(a) * r0, ky + (float) Math.sin(a) * r0, kx + (float) Math.cos(a) * r1, ky + (float) Math.sin(a) * r1, stroke);
                }
                if (kmode == 1 || kmode == 3 || kmode == 4) {
                    sprite(canvas, ghost, kx, ky - kSize * 0.5f, kSize * 2.1f, 0, 0.45f * aura * (0.9f + 0.1f * (float) Math.sin(t * 8)));
                }
            }

            // the road roller and the barrage
            float[] rs = rollerState(t);
            boolean fight = t >= T_BAR0 && t < T_BAR1;
            if (rs != null) {
                if (fight) barrage(canvas, t, rs[0], rs[1], false);
                spriteScaled(canvas, roller, rs[0], rs[1], 1, rs[4], rs[2], rs[3]);
                if (fight) barrage(canvas, t, rs[0], rs[1], true);
            }
            if (kmode != 2) {
                float rot = fight ? (float) Math.sin(t * 30) * 3 : 0;
                sprite(canvas, king, kx, ky, kSize, rot, 1);
            }
            if (fight && rs != null) lightning(canvas, t, rs[0], rs[1]);

            if (!puffHit && t >= T_HIT) {
                puffHit = true;
                puffs(T_HIT, rxc, ryc, 28, cell * 2.5f, cell * 1.6f, 1.6f);
            }
            if (!puffSlam && t >= T_SLAM) {
                puffSlam = true;
                puffs(T_SLAM, rxc, ryc, 34, cell * 3, cell * 1.9f, 1.8f);
            }
            drawPuffs(canvas, t);

            for (float th : new float[]{T_HIT, T_SLAM}) {
                if (t >= th && t < th + 0.18f) canvas.drawColor(Color.argb((int) (178 * (1 - (t - th) / 0.18f)), 255, 255, 255));
            }

            // words
            float mid = (boardTop + boardBottom) / 2;
            float zaY = Math.max(h * 0.1f, boardTop - cell * 2.6f);
            if (t >= 0.25f && t < 3.6f) {
                float q = (t - 0.25f) / 0.3f, out = 1 - ease(seg(t, 3.2f, 0.4f));
                float sc = q < 1 ? 2.4f - 1.4f * outBack(q) : 1;
                shout(canvas, "ZA WARUDO!", GOLD, w / 2, zaY, 96 * k, sc, -6, out * clamp(q * 2));
                shout(canvas, "ザ・ワールド! 時よ止まれ!", WHITE, w / 2, zaY + cell * 1.2f, 44 * k, sc, -6, out * clamp(q * 2));
            }
            if (t >= S(4.6f) && t < T_HIT) {
                float q = seg(t, S(4.6f), 0.3f), out = 1 - ease(seg(t, T_HIT - 0.15f, 0.15f));
                shout(canvas, "ROAD ROLLER DA!", GOLD, w / 2, boardTop + cell * 3.3f, 80 * k, 0.6f + 0.4f * q, 5, q * out);
            }
            if (t >= T_HIT && t < T_HIT + 1.4f) {
                float q = (t - T_HIT) / 0.25f, out = 1 - ease(seg(t, T_HIT + 1.0f, 0.4f));
                shout(canvas, "ズドドドン!", GOLD, w * 0.4f, boardTop + cell * 4.7f, 92 * k, q < 1 ? 2 - outBack(q) : 1, -11, out);
            }
            if (fight) {
                for (Word wd : words) {
                    float q = (t - wd.t0) / 0.55f;
                    if (q < 0 || q >= 1) continue;
                    float a = 1 - q * q, sc = 0.6f + 0.8f * outBack(Math.min(1, q * 3));
                    if (wd.muda) shout(canvas, "MUDA", GOLD, rxc + wd.rx * 220 * k, ryc - rw * 1.15f + wd.ry * 90 * k, 60 * k, sc, wd.rot, a);
                    else shout(canvas, "ORA", BLUE, rxc - 120 * k + wd.rx * 200 * k, ryc + 150 * k + wd.ry * 80 * k, 60 * k, sc, wd.rot, a);
                }
                shout(canvas, "MUDA MUDA MUDA MUDA", GOLD, w / 2 + (float) Math.sin(t * 3) * 20 * k, boardTop + cell * 2.6f, 64 * k, 1, -3.4f, 0.95f);
                shout(canvas, "ORA ORA ORA ORA ORA", BLUE, w / 2 - (float) Math.sin(t * 3) * 20 * k, boardTop + cell * 5.65f, 64 * k, 1, 3.4f, 0.95f);
            }
            if (t >= S(22.7f) && t < S(24.6f)) {
                float q = seg(t, S(22.7f), 0.3f), out = 1 - ease(seg(t, S(24.3f), 0.3f));
                shout(canvas, "WRYYYYYY!", GOLD, w / 2 + (float) Math.sin(t * 50) * 6 * k, boardTop + cell * 4f, 110 * k, 0.5f + 0.5f * outBack(q), -8.6f, out);
            }
            if (t >= T_SLAM - 0.1f && t < T_SLAM + 1.0f) {
                float q = seg(t, T_SLAM - 0.1f, 0.2f), out = 1 - ease(seg(t, T_SLAM + 0.7f, 0.3f));
                shout(canvas, "MUDAAAA!!", GOLD, w / 2, boardTop + cell * 4f, 110 * k, 2.2f - 1.2f * outBack(q), -6.9f, out);
            }
            for (Object[] sub : SUBS) {
                float a = (Float) sub[0], b = (Float) sub[1];
                if (t >= a && t < b) {
                    float q = Math.min(seg(t, a, 0.2f), 1 - seg(t, b - 0.2f, 0.2f));
                    shout(canvas, (String) sub[2], WHITE, w / 2, h * 0.925f, 34 * k, 1, 0, q);
                }
            }
            if (t >= T_RES0 + 0.3f) {
                float q = ease(seg(t, T_RES0 + 0.3f, 0.4f));
                shout(canvas, "…и время снова пошло. Мат!", WHITE, w / 2, h * 0.965f, 36 * k, 1, 0, q);
            }
            canvas.restore();
            postInvalidateOnAnimation();
        }

        private void barrage(Canvas c, float t, float rx, float ry, boolean muda) {
            float top = ry - rw * 0.88f;
            Fist[] tracks = muda ? fistsA : fistsB;
            Sprite sp = muda ? fistGold : fistBlue;
            float sx, sy, tx, ty;
            if (muda) {
                sx = rx - rw * 0.05f;
                sy = top - cell * 0.4f;
                tx = rx;
                ty = top + rw * 0.35f;
            } else {
                sx = rx - rw * 0.1f;
                sy = ry + cell * 1.6f;
                tx = rx;
                ty = ry - rw * 0.25f;
            }
            for (Fist f : tracks) {
                float ph = (t * f.sp + f.ph) % 1f;
                float q = ph < 0.6f ? ph / 0.6f : 1 - (ph - 0.6f) / 0.4f;
                float bx = sx + f.dx * rw * 0.45f, by = sy + f.dy * cell * 0.6f;
                float ex2 = tx + f.dx * rw * 0.55f, ey2 = ty + f.dy * cell * 0.4f;
                float ang = (float) Math.toDegrees(Math.atan2(ey2 - by, ex2 - bx)) + f.da * 17;
                float s = cell * 0.62f * f.s / 48f;
                for (int j = 3; j > 0; j--) {
                    float qq = Math.max(0, q - j * 0.12f);
                    spriteScaled(c, sp, lerp(bx, ex2, qq), lerp(by, ey2, qq), s, s, ang, 0.18f / j);
                }
                float x = lerp(bx, ex2, q), y = lerp(by, ey2, q);
                spriteScaled(c, sp, x, y, s, s, ang, 0.9f);
                if (q > 0.95f) {
                    stroke.setShader(null);
                    stroke.setColor(0xE6FFFFE6);
                    stroke.setStrokeWidth(3 * k);
                    float r = s * 48;
                    for (int i = 0; i < 6; i++) {
                        double a = i * Math.PI / 3 + f.ph * 6;
                        c.drawLine(x + (float) Math.cos(a) * r * 0.4f, y + (float) Math.sin(a) * r * 0.4f,
                                x + (float) Math.cos(a) * r * 1.1f, y + (float) Math.sin(a) * r * 1.1f, stroke);
                    }
                }
            }
        }

        private void lightning(Canvas c, float t, float rx, float ry) {
            Random r = new Random((long) (t * 20));
            for (int i = 0; i < 3; i++) {
                float x0 = rx + (r.nextFloat() * 2 - 1) * rw * 0.4f, y0 = ry - rw * 0.9f;
                float x1 = rx + (r.nextFloat() * 2 - 1) * rw * 0.4f, y1 = ry + cell * 1.5f;
                path.reset();
                path.moveTo(x0, y0);
                for (int j = 1; j < 8; j++) {
                    float q = j / 8f;
                    path.lineTo(lerp(x0, x1, q) + (r.nextFloat() * 60 - 30) * k, lerp(y0, y1, q));
                }
                path.lineTo(x1, y1);
                stroke.setShader(null);
                stroke.setStrokeWidth(14 * k);
                stroke.setColor(0x26995CFF);
                c.drawPath(path, stroke);
                stroke.setStrokeWidth(6 * k);
                stroke.setColor(0x66CCB3FF);
                c.drawPath(path, stroke);
                stroke.setStrokeWidth(2 * k);
                stroke.setColor(Color.WHITE);
                c.drawPath(path, stroke);
            }
        }

        private void drawPuffs(Canvas c, float t) {
            paint.setShader(null);
            for (int i = puffs.size() - 1; i >= 0; i--) {
                Puff p = puffs.get(i);
                float q = (t - p.t0) / p.life;
                if (q >= 1) {
                    puffs.remove(i);
                    continue;
                }
                if (q < 0) continue;
                float e = 1 - (1 - q) * (1 - q), r = lerp(p.r0, p.r1, e);
                float x = p.x + p.vx * e, y = p.y + p.vy * e;
                paint.setColor(Color.argb((int) (153 * (1 - q)), 140, 77, 178));
                c.drawCircle(x, y, r, paint);
                paint.setColor(Color.argb((int) (89 * (1 - q)), 217, 153, 255));
                c.drawCircle(x - r * 0.25f, y - r * 0.25f, r * 0.6f, paint);
            }
        }
    }
}
