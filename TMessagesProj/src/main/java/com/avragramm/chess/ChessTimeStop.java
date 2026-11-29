package com.avragramm.chess;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.media.AudioAttributes;
import android.media.SoundPool;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;

import java.util.ArrayList;
import java.util.Random;

/**
 * The time-stop scene played on check (short) and mate (full): the world turns violet, the attacking king
 * leaps off the board with a golden spirit behind it, roars, and drops a road roller onto the other king.
 * Everything is drawn here; sounds are synthesised (Tools/chess-art/make_timestop_sounds.py).
 */
public final class ChessTimeStop {

    private ChessTimeStop() {
    }

    private static Scene running;

    public static boolean isRunning() {
        return running != null;
    }

    /** Ends a running scene at once (e.g. the screen is closing). */
    public static void cancel() {
        if (running != null) running.finish();
    }

    /**
     * @param tinted views recoloured while time is stopped (the game screen, its action bar)
     * @param kingSq square of the king that gave check / mate
     * @param targetSq square of the king in check
     */
    public static void play(Activity activity, View[] tinted, ChessBoardView board, int kingSq, int kingPiece, int targetSq,
                            boolean mate, Runnable onEnd) {
        cancel();
        if (activity == null || board == null || !board.isLaidOut()) {
            if (onEnd != null) onEnd.run();
            return;
        }
        ViewGroup decor = (ViewGroup) activity.getWindow().getDecorView();
        Scene s = new Scene(activity, decor, tinted, board, kingSq, kingPiece, targetSq, mate, onEnd);
        running = s;
        s.start();
    }

    // ---- sounds ----------------------------------------------------------------------------------

    private static final String[] SOUNDS = {"stop", "jump", "wry", "roller", "resume"};
    private static final int S_STOP = 0, S_JUMP = 1, S_WRY = 2, S_ROLLER = 3, S_RESUME = 4;
    private static SoundPool pool;
    private static final int[] ids = new int[SOUNDS.length];
    private static final java.util.HashSet<Integer> ready = new java.util.HashSet<>();

    public static synchronized void preload() {
        if (pool != null) return;
        try {
            pool = new SoundPool.Builder().setMaxStreams(4).setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build();
            pool.setOnLoadCompleteListener((sp, id, status) -> {
                synchronized (ChessTimeStop.class) {
                    if (status == 0) ready.add(id);
                }
            });
            Context ctx = ApplicationLoader.applicationContext;
            for (int i = 0; i < SOUNDS.length; i++) {
                int res = ctx.getResources().getIdentifier("chess_ts_" + SOUNDS[i], "raw", ctx.getPackageName());
                ids[i] = res == 0 ? 0 : pool.load(ctx, res, 1);
            }
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }

    private static synchronized void sound(int i) {
        if (ChessStyle.sound() == ChessSound.OFF || pool == null) return;
        int id = ids[i];
        if (id != 0 && ready.contains(id)) pool.play(id, 1f, 1f, 2, 0, 1f);
    }

    // ---- the scene ---------------------------------------------------------------------------------

    private static final class Puff {
        float x, y, vx, vy, r0, r1;
        long born, life;
    }

    @SuppressLint("ViewConstructor")
    private static final class Scene extends View {
        // timelines, ms
        private final long tStop, tJump, tWry, tRoller, tImpact, tResume, tEnd;

        private final ViewGroup decor;
        private final View[] tinted;
        private final ChessBoardView board;
        private final int kingSq, kingPiece, targetSq;
        private final boolean mate;
        private Runnable onEnd;

        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint layer = new Paint();
        private final Path path = new Path();
        private final RectF rect = new RectF();
        private final ArrayList<Puff> puffs = new ArrayList<>();
        private final Random rnd = new Random();
        private final int[] soundsDone = new int[SOUNDS.length];

        private float kx, ky, tx, ty, cell; // king / target centres and square size, in this view
        private long start;
        private boolean finished;
        private float tint = -1;
        private boolean impactPuffs, jumpPuffs;

        Scene(Activity a, ViewGroup decor, View[] tinted, ChessBoardView board, int kingSq, int kingPiece, int targetSq,
              boolean mate, Runnable onEnd) {
            super(a);
            this.decor = decor;
            this.tinted = tinted;
            this.board = board;
            this.kingSq = kingSq;
            this.kingPiece = kingPiece;
            this.targetSq = targetSq;
            this.mate = mate;
            this.onEnd = onEnd;
            if (mate) {
                tStop = 1000; tJump = 1800; tWry = 2700; tRoller = 3900; tImpact = 4900; tResume = 6400; tEnd = 8000;
            } else {
                tStop = 1000; tJump = Long.MAX_VALUE; tWry = Long.MAX_VALUE; tRoller = Long.MAX_VALUE; tImpact = Long.MAX_VALUE;
                tResume = 2200; tEnd = 2900;
            }
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeJoin(Paint.Join.ROUND);
            paint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD_ITALIC));
            stroke.setTypeface(paint.getTypeface());
        }

        void start() {
            preload();
            decor.addView(this, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            int[] me = new int[2], b = new int[2];
            decor.getLocationInWindow(me);
            board.getLocationInWindow(b);
            float[] k = board.squareCenter(kingSq), t = board.squareCenter(targetSq);
            kx = b[0] - me[0] + k[0];
            ky = b[1] - me[1] + k[1];
            tx = b[0] - me[0] + t[0];
            ty = b[1] - me[1] + t[1];
            cell = board.cellSize();
            start = SystemClock.uptimeMillis();
            sound(S_STOP);
            soundsDone[S_STOP] = 1;
            invalidate();
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            // a tap skips the scene
            if (e.getAction() == MotionEvent.ACTION_UP) finish();
            return true;
        }

        void finish() {
            if (finished) return;
            finished = true;
            setTint(0);
            for (View v : tinted) {
                if (v == null) continue;
                v.setLayerType(View.LAYER_TYPE_NONE, null);
                v.setTranslationX(0);
                v.setTranslationY(0);
            }
            board.setHiddenSquare(-1);
            if (getParent() != null) decor.removeView(this);
            if (running == this) running = null;
            Runnable r = onEnd;
            onEnd = null;
            if (r != null) r.run();
        }

        // ---- colour of the stopped world ----

        private void setTint(float p) {
            if (Math.abs(p - tint) < 0.004f) return;
            tint = p;
            for (View v : tinted) {
                if (v == null) continue;
                if (p <= 0) {
                    v.setLayerType(View.LAYER_TYPE_NONE, null);
                    continue;
                }
                // identity -> inverted, violet-tinted negative
                float[] id = {1, 0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 1, 0};
                float[] neg = {
                        -0.55f, -0.25f, -0.10f, 0, 235,
                        -0.20f, -0.45f, -0.10f, 0, 175,
                        -0.20f, -0.30f, -0.45f, 0, 255,
                        0, 0, 0, 1, 0};
                float[] m = new float[20];
                for (int i = 0; i < 20; i++) m[i] = id[i] + (neg[i] - id[i]) * p;
                layer.setColorFilter(new ColorMatrixColorFilter(new ColorMatrix(m)));
                if (v.getLayerType() != View.LAYER_TYPE_HARDWARE) v.setLayerType(View.LAYER_TYPE_HARDWARE, layer);
                else v.setLayerPaint(layer);
            }
        }

        private static float clamp(float x) {
            return x < 0 ? 0 : x > 1 ? 1 : x;
        }

        private static float ease(float x) {
            x = clamp(x);
            return x * x * (3 - 2 * x);
        }

        private static float outBack(float x) {
            x = clamp(x) - 1;
            return 1 + x * x * (2.7f * x + 1.7f);
        }

        private float seg(long now, long a, long len) {
            return clamp((now - a) / (float) len);
        }

        private void once(int s, long now, long at) {
            if (soundsDone[s] == 0 && now >= at) {
                soundsDone[s] = 1;
                sound(s);
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (finished) return;
            long now = SystemClock.uptimeMillis() - start;
            if (now >= tEnd) {
                post(this::finish);
                return;
            }
            float w = getWidth(), h = getHeight();
            float diag = (float) Math.hypot(w, h);

            once(S_JUMP, now, tJump);
            once(S_WRY, now, tWry);
            once(S_ROLLER, now, tRoller);
            if (mate) once(S_RESUME, now, tResume);

            // --- the world stops (violet wave), and later resumes
            float stopP = ease(seg(now, tStop, 600));
            float resumeP = ease(seg(now, tResume, mate ? 1500 : 600));
            setTint(stopP * (1 - resumeP));

            // --- screen shake
            float shake = 0;
            if (now >= tWry && now < tRoller) shake = 0.012f * cell;
            if (now >= tImpact && now < tImpact + 700) shake = cell * 0.18f * (1 - (now - tImpact) / 700f);
            if (now >= tStop && now < tStop + 250) shake = Math.max(shake, cell * 0.06f);
            float sx = shake > 0 ? (rnd.nextFloat() * 2 - 1) * shake : 0, sy = shake > 0 ? (rnd.nextFloat() * 2 - 1) * shake : 0;
            for (View v : tinted) if (v != null) {
                v.setTranslationX(sx);
                v.setTranslationY(sy);
            }
            canvas.save();
            canvas.translate(sx, sy);

            // --- the wave front
            if (now >= tStop && now < tStop + 900) {
                float p = (now - tStop) / 900f;
                float r = diag * ease(p);
                stroke.setShader(null);
                stroke.setColor(Color.argb((int) (220 * (1 - p)), 255, 240, 255));
                stroke.setStrokeWidth(cell * 0.5f * (1 - p) + 2);
                canvas.drawCircle(kx, ky, r, stroke);
                stroke.setColor(Color.argb((int) (140 * (1 - p)), 170, 90, 255));
                stroke.setStrokeWidth(cell * 1.4f * (1 - p) + 2);
                canvas.drawCircle(kx, ky, r * 0.93f, stroke);
            }
            if (now >= tResume && now < tResume + 900) {
                float p = (now - tResume) / 900f;
                float r = diag * (1 - ease(p));
                stroke.setShader(null);
                stroke.setColor(Color.argb((int) (160 * p), 255, 255, 255));
                stroke.setStrokeWidth(cell * 0.3f + 2);
                canvas.drawCircle(kx, ky, r, stroke);
            }

            // --- where is the king
            float kingX, kingY, kingSize;
            float hx = w / 2f, hy = Math.max(cell * 3f, ky - cell * 4.5f);
            if (mate) {
                float up = ease(seg(now, tJump, 750));
                float back = ease(seg(now, tResume, 700));
                float arc = (float) Math.sin(Math.PI * clamp((now - tJump) / 750f)) * cell * 1.2f * (1 - back);
                float pre = (now < tJump) ? ease(seg(now, 0, 900)) * 0.25f : 0;
                float lx = kx + (hx - kx) * up, ly = ky + (hy - ky) * up - arc;
                kingX = lx + (kx - lx) * back;
                kingY = ly + (ky - ly) * back - pre * cell * 0.4f * (1 - up);
                float big = Math.min(w, h) * 0.36f;
                kingSize = cell * (1 + pre) + (big - cell) * up * (1 - back);
            } else {
                float up = ease(seg(now, 0, 900)) * (1 - ease(seg(now, tResume, 600)));
                kingX = kx;
                kingY = ky - cell * 0.9f * up;
                kingSize = cell * (1 + 0.7f * up);
            }
            boolean kingOut = mate ? now >= tJump && now < tResume + 700 : now < tEnd - 100;
            board.setHiddenSquare(kingOut || (mate && now < tJump) ? kingSq : -1);

            // smoke where it took off
            if (mate && now >= tJump && !jumpPuffs) {
                jumpPuffs = true;
                for (int i = 0; i < 14; i++) puff(kx, ky, cell * 0.6f, cell * (1.0f + rnd.nextFloat()), now, 900 + rnd.nextInt(600));
            }

            // --- golden spirit behind the king
            float glow = mate ? ease(seg(now, tJump + 400, 700)) * (1 - ease(seg(now, tResume, 600)))
                    : ease(seg(now, 0, 800)) * (1 - ease(seg(now, tResume, 500)));
            if (glow > 0) {
                float gr = kingSize * (mate ? 1.7f : 1.3f);
                paint.setShader(new RadialGradient(kingX, kingY, gr, new int[]{Color.argb((int) (200 * glow), 255, 214, 90),
                        Color.argb((int) (90 * glow), 255, 170, 30), Color.argb(0, 255, 150, 0)}, new float[]{0, 0.55f, 1}, Shader.TileMode.CLAMP));
                canvas.drawCircle(kingX, kingY, gr, paint);
                paint.setShader(null);
                // speed lines
                stroke.setShader(null);
                stroke.setStrokeCap(Paint.Cap.ROUND);
                for (int i = 0; i < 18; i++) {
                    double a = i * Math.PI * 2 / 18 + now / 900.0;
                    float r0 = gr * 0.75f, r1 = gr * (1.05f + 0.25f * (float) Math.sin(now / 90.0 + i));
                    stroke.setStrokeWidth(cell * 0.06f);
                    stroke.setColor(Color.argb((int) (170 * glow), 255, 225, 120));
                    canvas.drawLine(kingX + (float) Math.cos(a) * r0, kingY + (float) Math.sin(a) * r0,
                            kingX + (float) Math.cos(a) * r1, kingY + (float) Math.sin(a) * r1, stroke);
                }
                if (mate) {
                    // the spirit: a huge golden ghost of the king rising behind it
                    float pulse = 1 + 0.03f * (float) Math.sin(now / 120.0);
                    float gs = kingSize * 1.9f * pulse;
                    drawGhost(canvas, kingX, kingY - kingSize * 0.35f, gs, glow * 0.6f);
                }
            }

            // --- the king itself
            canvas.save();
            float wob = mate && now >= tWry && now < tRoller ? (float) Math.sin(now / 45.0) * 4 : 0;
            canvas.rotate(wob, kingX, kingY);
            ChessStyle.drawPiece(canvas, kingPiece, kingX, kingY, kingSize, ChessStyle.pieceSet(), 1f);
            canvas.restore();

            // --- the road roller
            if (mate && now >= tRoller && now < tEnd) {
                float fall = clamp((now - tRoller) / (float) (tImpact - tRoller));
                float rw = cell * 4.2f;
                float landY = ty - rw * 0.18f;
                float ry = -rw + (landY + rw) * fall * fall;
                float rx = tx + (1 - fall) * cell * 1.5f;
                float rot = (1 - fall) * -28f;
                if (now >= tImpact) {
                    float b = (now - tImpact) / 260f;
                    ry = landY - (b < 1 ? (float) Math.sin(Math.PI * b) * cell * 0.35f : 0);
                    rx = tx;
                    rot = 0;
                }
                float alpha = 1 - ease(seg(now, tResume + 400, 900));
                drawRoller(canvas, rx, ry, rw, rot, alpha);
                if (!impactPuffs && now >= tImpact) {
                    impactPuffs = true;
                    for (int i = 0; i < 26; i++) puff(tx, ty + cell * 0.6f, cell * 2.2f, cell * (1.2f + rnd.nextFloat() * 1.5f), now, 1100 + rnd.nextInt(900));
                }
            }

            drawPuffs(canvas, now);

            // --- words
            if (now >= tStop) {
                float p = (now - tStop) / 300f;
                float out = mate ? 1 - ease(seg(now, tWry - 300, 300)) : 1 - ease(seg(now, tResume, 400));
                if (out > 0) {
                    float sc = p < 1 ? 2.4f - 1.4f * outBack(p) : 1;
                    shout(canvas, "ZA WARUDO!", w / 2f, h * 0.16f, Math.min(w, h) * 0.13f, sc, -6, out * clamp(p * 2));
                }
            }
            if (mate && now >= tWry) {
                float p = ease(seg(now, tWry, 350));
                float out = 1 - ease(seg(now, tRoller + 400, 400));
                if (out > 0) shout(canvas, "WRYYYYY!", -w * 0.6f + (w * 0.5f + w * 0.6f) * p, h * 0.12f, Math.min(w, h) * 0.15f, 1, -10, out);
            }
            if (mate && now >= tRoller) {
                float p = ease(seg(now, tRoller, 300));
                float out = 1 - ease(seg(now, tImpact, 250));
                if (out > 0) shout(canvas, "ROAD ROLLER!", w / 2f, h * 0.1f, Math.min(w, h) * 0.11f, 0.6f + 0.4f * p, 5, out * p);
            }
            if (mate && now >= tImpact) {
                float p = (now - tImpact) / 250f;
                float out = 1 - ease(seg(now, tResume, 500));
                float sc = p < 1 ? 2f - outBack(p) : 1;
                if (out > 0) shout(canvas, "ズドドドン!", tx, ty - cell * 3.2f, Math.min(w, h) * 0.14f, sc, -12, out);
            }
            if (mate && now >= tResume + 300) {
                float p = ease(seg(now, tResume + 300, 400)) * (1 - ease(seg(now, tEnd - 500, 400)));
                paint.setShader(null);
                paint.setTextAlign(Paint.Align.CENTER);
                paint.setTextSize(Math.min(w, h) * 0.055f);
                paint.setColor(Color.argb((int) (255 * p), 255, 255, 255));
                paint.setShadowLayer(8, 0, 2, Color.argb((int) (200 * p), 0, 0, 0));
                canvas.drawText(LocaleController.getString(R.string.AvraChessTimeResumes), w / 2f, h * 0.9f, paint);
                paint.clearShadowLayer();
            }
            canvas.restore();
            postInvalidateOnAnimation();
        }

        private void puff(float x, float y, float spread, float size, long now, long life) {
            Puff p = new Puff();
            p.x = x + (rnd.nextFloat() * 2 - 1) * spread * 0.4f;
            p.y = y + (rnd.nextFloat() * 2 - 1) * spread * 0.15f;
            double a = rnd.nextFloat() * Math.PI * 2;
            float v = spread * (0.6f + rnd.nextFloat());
            p.vx = (float) Math.cos(a) * v;
            p.vy = -Math.abs((float) Math.sin(a)) * v * 0.6f;
            p.r0 = size * 0.35f;
            p.r1 = size;
            p.born = now;
            p.life = life;
            puffs.add(p);
        }

        private void drawPuffs(Canvas canvas, long now) {
            paint.setShader(null);
            for (int i = puffs.size() - 1; i >= 0; i--) {
                Puff p = puffs.get(i);
                float t = (now - p.born) / (float) p.life;
                if (t >= 1) {
                    puffs.remove(i);
                    continue;
                }
                float e = 1 - (1 - t) * (1 - t);
                float r = p.r0 + (p.r1 - p.r0) * e;
                paint.setColor(Color.argb((int) (150 * (1 - t)), 120, 95, 120));
                canvas.drawCircle(p.x + p.vx * e, p.y + p.vy * e, r, paint);
                paint.setColor(Color.argb((int) (90 * (1 - t)), 190, 165, 185));
                canvas.drawCircle(p.x + p.vx * e - r * 0.25f, p.y + p.vy * e - r * 0.25f, r * 0.6f, paint);
            }
        }

        private PorterDuffColorFilter gold;

        private void drawGhost(Canvas canvas, float x, float y, float size, float alpha) {
            if (gold == null) gold = new PorterDuffColorFilter(0xFFFFC23A, PorterDuff.Mode.SRC_ATOP);
            canvas.saveLayerAlpha(x - size, y - size, x + size, y + size, (int) (255 * clamp(alpha)));
            ChessStyle.drawPiece(canvas, kingPiece, x, y, size, ChessStyle.pieceSet(), 1f);
            paint.setShader(null);
            paint.setColorFilter(null);
            paint.setColor(0xFFFFC23A);
            paint.setXfermode(new android.graphics.PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP));
            canvas.drawRect(x - size, y - size, x + size, y + size, paint);
            paint.setXfermode(null);
            canvas.restore();
        }

        private void shout(Canvas canvas, String s, float x, float y, float size, float scale, float angle, float alpha) {
            if (alpha <= 0) return;
            canvas.save();
            canvas.translate(x, y);
            canvas.rotate(angle);
            canvas.scale(scale, scale);
            canvas.skew(-0.18f, 0);
            paint.setTextAlign(Paint.Align.CENTER);
            stroke.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(size);
            stroke.setTextSize(size);
            // fit the width of the screen
            float tw = paint.measureText(s);
            float max = getWidth() * 0.92f / Math.max(0.01f, scale);
            if (tw > max) {
                float k = max / tw;
                paint.setTextSize(size * k);
                stroke.setTextSize(size * k);
                size *= k;
            }
            int a = (int) (255 * clamp(alpha));
            stroke.setShader(null);
            stroke.setStrokeWidth(size * 0.16f);
            stroke.setColor(Color.argb(a, 40, 10, 40));
            canvas.drawText(s, 0, size * 0.35f, stroke);
            paint.setShader(new LinearGradient(0, -size * 0.6f, 0, size * 0.4f, new int[]{0xFFFFF4B0, 0xFFFFC21A, 0xFFE0680A},
                    null, Shader.TileMode.CLAMP));
            paint.setAlpha(a);
            canvas.drawText(s, 0, size * 0.35f, paint);
            paint.setShader(null);
            paint.setAlpha(255);
            canvas.restore();
        }

        /** A side-view road roller, w wide, its drum bottom at (x, y + w * 0.18). */
        private void drawRoller(Canvas canvas, float x, float y, float w, float rot, float alpha) {
            if (alpha <= 0) return;
            canvas.saveLayerAlpha(x - w, y - w, x + w, y + w, (int) (255 * clamp(alpha)));
            canvas.rotate(rot, x, y);
            paint.setShader(null);
            float u = w / 100f; // units
            float left = x - 50 * u, ground = y + 18 * u;
            // shadow
            paint.setColor(0x55000000);
            rect.set(left - 4 * u, ground - 3 * u, left + 104 * u, ground + 4 * u);
            canvas.drawOval(rect, paint);
            // rear wheel
            paint.setColor(0xFF1E1E22);
            canvas.drawCircle(left + 80 * u, ground - 14 * u, 14 * u, paint);
            paint.setColor(0xFF8A8F99);
            canvas.drawCircle(left + 80 * u, ground - 14 * u, 6 * u, paint);
            // body
            paint.setColor(0xFFF2B705);
            rect.set(left + 18 * u, ground - 42 * u, left + 100 * u, ground - 16 * u);
            canvas.drawRoundRect(rect, 4 * u, 4 * u, paint);
            // engine hood
            rect.set(left + 64 * u, ground - 52 * u, left + 98 * u, ground - 40 * u);
            canvas.drawRoundRect(rect, 3 * u, 3 * u, paint);
            // cab
            paint.setColor(0xFF2A2A30);
            rect.set(left + 40 * u, ground - 82 * u, left + 66 * u, ground - 42 * u);
            canvas.drawRoundRect(rect, 3 * u, 3 * u, paint);
            paint.setColor(0xFFF2B705);
            rect.set(left + 36 * u, ground - 86 * u, left + 70 * u, ground - 80 * u);
            canvas.drawRoundRect(rect, 2 * u, 2 * u, paint);
            paint.setColor(0xFF9FD3F0);
            rect.set(left + 44 * u, ground - 76 * u, left + 62 * u, ground - 58 * u);
            canvas.drawRoundRect(rect, 2 * u, 2 * u, paint);
            // hazard stripes on the front frame
            canvas.save();
            rect.set(left + 18 * u, ground - 42 * u, left + 32 * u, ground - 16 * u);
            canvas.clipRect(rect);
            paint.setColor(0xFF1E1E22);
            for (int i = -3; i < 6; i++) {
                path.reset();
                float sx = left + 18 * u + i * 6 * u;
                path.moveTo(sx, ground - 16 * u);
                path.lineTo(sx + 3 * u, ground - 16 * u);
                path.lineTo(sx + 3 * u + 26 * u, ground - 42 * u);
                path.lineTo(sx + 26 * u, ground - 42 * u);
                path.close();
                canvas.drawPath(path, paint);
            }
            canvas.restore();
            // front drum
            float dcx = left + 18 * u, dcy = ground - 20 * u;
            paint.setShader(new LinearGradient(0, dcy - 20 * u, 0, dcy + 20 * u, new int[]{0xFFD5D9E0, 0xFF7B828E, 0xFF3D424B},
                    null, Shader.TileMode.CLAMP));
            canvas.drawCircle(dcx, dcy, 20 * u, paint);
            paint.setShader(null);
            paint.setColor(0xFF2A2A30);
            canvas.drawCircle(dcx, dcy, 7 * u, paint);
            paint.setColor(0xFFF2B705);
            canvas.drawCircle(dcx, dcy, 4 * u, paint);
            // exhaust pipe
            paint.setColor(0xFF2A2A30);
            rect.set(left + 90 * u, ground - 66 * u, left + 93 * u, ground - 52 * u);
            canvas.drawRect(rect, paint);
            canvas.restore();
        }
    }
}
