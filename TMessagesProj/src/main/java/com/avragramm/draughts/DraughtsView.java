package com.avragramm.draughts;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import java.util.ArrayList;

import static org.telegram.messenger.AndroidUtilities.dp;

/**
 * The AvraDraughts board: tap one of your pieces, then the square where it should end (a capture is shown and
 * played along its whole path). Pieces that must capture are ringed.
 */
public class DraughtsView extends View {

    public interface Delegate {
        void onMove(DraughtsBoard.Move m);
    }

    private static final int LIGHT = 0xFFF2DDB8, DARK = 0xFF9B6A43, SELECT = 0x9928C76F, LAST = 0x66F2C14E, MUST = 0xFFE0533D;

    private DraughtsBoard board = new DraughtsBoard();
    private Delegate delegate;
    private boolean flipped;
    /** Whose pieces can be moved by touch: 1 white, -1 black, 2 both, 0 none. */
    private int control;
    private int selected = -1;
    private ArrayList<DraughtsBoard.Move> legal = new ArrayList<>();

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);

    // animation of the last move
    private DraughtsBoard.Move anim;
    private int animPiece;
    private float animT = 1f;
    private ValueAnimator animator;

    public DraughtsView(Context context) {
        super(context);
        text.setTextAlign(Paint.Align.CENTER);
        text.setFakeBoldText(true);
    }

    public void setDelegate(Delegate d) {
        delegate = d;
    }

    public void setFlipped(boolean f) {
        flipped = f;
        invalidate();
    }

    public boolean isFlipped() {
        return flipped;
    }

    public void setBoard(DraughtsBoard b, int control) {
        board = b;
        this.control = control;
        selected = -1;
        legal = b.legal();
        invalidate();
    }

    /** Plays the move's animation on the board that already contains it. */
    public void animate(DraughtsBoard.Move m, Runnable done) {
        if (animator != null) animator.cancel();
        anim = m;
        animPiece = board.sq[m.to()];
        // the captured pieces are already gone: remember which of them were kings
        DraughtsBoard before = board.copy();
        before.unmake();
        for (int cap : m.caps) capWasKing[cap] = Math.abs(before.sq[cap]) == DraughtsBoard.KING;
        animT = 0f;
        long ms = 170L * Math.max(1, m.path.length - 1);
        animator = ValueAnimator.ofFloat(0f, 1f).setDuration(ms);
        animator.setInterpolator(new DecelerateInterpolator());
        animator.addUpdateListener(a -> {
            animT = (float) a.getAnimatedValue();
            invalidate();
        });
        animator.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(android.animation.Animator animation) {
                animT = 1f;
                anim = null;
                invalidate();
                if (done != null) done.run();
            }
        });
        animator.start();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = MeasureSpec.getSize(widthMeasureSpec);
        int h = MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED ? w : MeasureSpec.getSize(heightMeasureSpec);
        int s = Math.min(w, Math.max(h, dp(200)));
        if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) s = w;
        setMeasuredDimension(s, s);
    }

    private float cell() {
        return getWidth() / 8f;
    }

    private float cx(int s) {
        int f = DraughtsBoard.file(s);
        return (flipped ? 7 - f : f) * cell() + cell() / 2;
    }

    private float cy(int s) {
        int r = DraughtsBoard.rank(s);
        return (flipped ? r : 7 - r) * cell() + cell() / 2;
    }

    private int squareAt(float x, float y) {
        int f = (int) (x / cell()), row = (int) (y / cell());
        if (f < 0 || f > 7 || row < 0 || row > 7) return -1;
        if (flipped) f = 7 - f;
        int r = flipped ? row : 7 - row;
        return r * 8 + f;
    }

    private boolean canTouch() {
        return control == 2 || control == board.side;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getAction() != MotionEvent.ACTION_UP) return true;
        if (!canTouch() || anim != null) return true;
        int s = squareAt(e.getX(), e.getY());
        if (s < 0) return true;
        if (selected >= 0) {
            DraughtsBoard.Move best = null;
            for (DraughtsBoard.Move m : legal) {
                if (m.from() == selected && m.to() == s && (best == null || m.caps.length > best.caps.length)) best = m;
            }
            if (best != null) {
                selected = -1;
                if (delegate != null) delegate.onMove(best);
                return true;
            }
        }
        boolean mine = false;
        for (DraughtsBoard.Move m : legal) if (m.from() == s) mine = true;
        selected = mine ? s : -1;
        invalidate();
        return true;
    }

    @Override
    protected void onDraw(Canvas c) {
        float cs = cell();
        for (int s = 0; s < 64; s++) {
            paint.setShader(null);
            paint.setColor(DraughtsBoard.dark(s) ? DARK : LIGHT);
            float x = cx(s) - cs / 2, y = cy(s) - cs / 2;
            c.drawRect(x, y, x + cs, y + cs, paint);
        }
        // coordinates
        text.setTextSize(cs * 0.18f);
        for (int i = 0; i < 8; i++) {
            int fileSq = flipped ? 7 - i : i;
            text.setColor(i % 2 == 0 ? LIGHT : DARK);
            c.drawText(String.valueOf((char) ('a' + fileSq)), i * cs + cs * 0.88f, getHeight() - cs * 0.06f, text);
            int rankNo = flipped ? i + 1 : 8 - i;
            text.setColor(i % 2 == 0 ? DARK : LIGHT);
            c.drawText(String.valueOf(rankNo), cs * 0.1f, i * cs + cs * 0.22f, text);
        }
        DraughtsBoard.Move last = board.lastMove();
        if (last != null) {
            paint.setColor(LAST);
            for (int s : last.path) c.drawRect(cx(s) - cs / 2, cy(s) - cs / 2, cx(s) + cs / 2, cy(s) + cs / 2, paint);
        }
        if (selected >= 0) {
            paint.setColor(SELECT);
            c.drawRect(cx(selected) - cs / 2, cy(selected) - cs / 2, cx(selected) + cs / 2, cy(selected) + cs / 2, paint);
        }
        // pieces
        boolean forced = !legal.isEmpty() && legal.get(0).isCapture() && canTouch();
        for (int s = 0; s < 64; s++) {
            int p = board.sq[s];
            if (p == 0) continue;
            if (anim != null && s == anim.to()) continue; // drawn moving
            drawPiece(c, cx(s), cy(s), p, 1f);
            if (forced && selected < 0 && Integer.signum(p) == board.side) {
                for (DraughtsBoard.Move m : legal) {
                    if (m.from() == s) {
                        paint.setShader(null);
                        paint.setStyle(Paint.Style.STROKE);
                        paint.setStrokeWidth(dp(2));
                        paint.setColor(MUST);
                        c.drawCircle(cx(s), cy(s), cs * 0.45f, paint);
                        paint.setStyle(Paint.Style.FILL);
                        break;
                    }
                }
            }
        }
        if (anim != null) {
            // captured pieces fade out while the mover travels
            for (int cap : anim.caps) {
                int victim = -Integer.signum(animPiece);
                drawPiece(c, cx(cap), cy(cap), victim * (wasKing(cap) ? 2 : 1), 1f - animT);
            }
            float segs = anim.path.length - 1;
            float pos = animT * segs;
            int i = Math.min((int) pos, anim.path.length - 2);
            float t = pos - i;
            int a = anim.path[i], b = anim.path[i + 1];
            float x = cx(a) + (cx(b) - cx(a)) * t, y = cy(a) + (cy(b) - cy(a)) * t;
            int shown = animT < 1f && anim.promotes ? Integer.signum(animPiece) : animPiece;
            drawPiece(c, x, y, shown, 1f);
        }
        // targets of the selected piece
        if (selected >= 0) {
            paint.setShader(null);
            paint.setColor(0x9928C76F);
            for (DraughtsBoard.Move m : legal) {
                if (m.from() == selected) c.drawCircle(cx(m.to()), cy(m.to()), cs * 0.16f, paint);
            }
        }
    }

    private final boolean[] capWasKing = new boolean[64];

    private boolean wasKing(int sq) {
        return capWasKing[sq];
    }

    private void drawPiece(Canvas c, float x, float y, int p, float alpha) {
        if (alpha <= 0) return;
        float r = cell() * 0.38f;
        boolean white = p > 0;
        int base = white ? 0xFFF7F1E3 : 0xFF2B2B30;
        int edge = white ? 0xFFC9B48E : 0xFF0E0E10;
        int a = (int) (255 * alpha);
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(null);
        paint.setColor(0x55000000);
        paint.setAlpha((int) (0x55 * alpha));
        c.drawCircle(x, y + r * 0.12f, r, paint);
        paint.setShader(new RadialGradient(x - r * 0.3f, y - r * 0.3f, r * 1.4f, white ? 0xFFFFFFFF : 0xFF55555C, base, Shader.TileMode.CLAMP));
        paint.setAlpha(a);
        c.drawCircle(x, y, r, paint);
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(r * 0.12f);
        paint.setColor(edge);
        paint.setAlpha(a);
        c.drawCircle(x, y, r * 0.94f, paint);
        c.drawCircle(x, y, r * 0.62f, paint);
        paint.setStyle(Paint.Style.FILL);
        if (Math.abs(p) == DraughtsBoard.KING) {
            text.setTextSize(r * 1.05f);
            text.setColor(white ? 0xFFB8860B : 0xFFFFC94D);
            text.setAlpha(a);
            c.drawText("♛", x, y + r * 0.37f, text);
            text.setAlpha(255);
        }
    }
}
