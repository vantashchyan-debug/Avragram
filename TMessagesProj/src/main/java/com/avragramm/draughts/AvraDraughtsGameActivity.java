package com.avragramm.draughts;

import android.content.Context;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.avragramm.chess.ChessSound;
import com.avragramm.chess.ChessStyle;
import com.avragramm.games.AvraGameChat;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.DispatchQueue;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.ActionBarMenu;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

/** An AvraDraughts game: against the bot, two players on one phone, or online with a friend. */
public class AvraDraughtsGameActivity extends BaseFragment implements DraughtsNet.Listener {

    public static final int MODE_BOT = 0, MODE_LOCAL = 1, MODE_ONLINE = 2;
    private static final int MENU_FLIP = 1;

    private final int mode;
    private int level, humanColor = DraughtsBoard.WHITE;
    private String gameId;
    private DraughtsBoard board = new DraughtsBoard();
    private final DraughtsAi ai = new DraughtsAi();
    private DispatchQueue aiQueue;
    private boolean thinking, destroyed, userFlip;

    private DraughtsView boardView;
    private TextView topName, topInfo, topClock, bottomName, bottomInfo, bottomClock, status;
    private LinearLayout buttons, offerRow;
    private TextView[] bar;
    private AvraGameChat gameChat;

    private AvraDraughtsGameActivity(int mode) {
        this.mode = mode;
    }

    public static AvraDraughtsGameActivity bot(int level, int color) {
        AvraDraughtsGameActivity a = new AvraDraughtsGameActivity(MODE_BOT);
        a.level = level;
        a.humanColor = color;
        return a;
    }

    public static AvraDraughtsGameActivity local() {
        return new AvraDraughtsGameActivity(MODE_LOCAL);
    }

    public static AvraDraughtsGameActivity online(String id) {
        AvraDraughtsGameActivity a = new AvraDraughtsGameActivity(MODE_ONLINE);
        a.gameId = id;
        return a;
    }

    private DraughtsNet.Game game() {
        return mode == MODE_ONLINE ? DraughtsNet.get(gameId) : null;
    }

    @Override
    public boolean onFragmentCreate() {
        if (mode == MODE_ONLINE) {
            DraughtsNet.Game g = game();
            if (g == null) return false;
            board = g.board();
            humanColor = g.myColor;
            DraughtsNet.addListener(this);
            DraughtsNet.sync(currentAccount, g.peer, null);
            DraughtsNet.openGameId = gameId;
        }
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        destroyed = true;
        if (gameChat != null) gameChat.detach();
        DraughtsNet.removeListener(this);
        if (gameId != null && gameId.equals(DraughtsNet.openGameId)) DraughtsNet.openGameId = null;
        AndroidUtilities.cancelRunOnUIThread(ticker);
        super.onFragmentDestroy();
    }

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle("⛀ " + getString(R.string.AvraDraughts));
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (gameChat != null && gameChat.onMenu(id)) return;
                if (id == -1) {
                    finishFragment();
                } else if (id == MENU_FLIP) {
                    userFlip = !userFlip;
                    refresh();
                }
            }
        });
        ActionBarMenu menu = actionBar.createMenu();
        DraughtsNet.Game g = game();
        gameChat = AvraGameChat.attach(this, menu, currentAccount, g != null ? g.peer : 0);
        menu.addItem(MENU_FLIP, R.drawable.msg_switch);

        ScrollView scroll = new ScrollView(context);
        scroll.setFillViewport(true);
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(root, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        root.addView(playerBar(context), LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 56, 8, 6, 8, 6));
        topName = bar[0];
        topInfo = bar[1];
        topClock = bar[2];

        boardView = new DraughtsView(context);
        boardView.setDelegate(this::playerMove);
        root.addView(boardView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL, 4, 0, 4, 0));

        root.addView(playerBar(context), LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 56, 8, 6, 8, 6));
        bottomName = bar[0];
        bottomInfo = bar[1];
        bottomClock = bar[2];

        status = new TextView(context);
        status.setGravity(Gravity.CENTER);
        status.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        status.setTypeface(AndroidUtilities.bold());
        root.addView(status, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 12, 2, 12, 4));

        offerRow = new LinearLayout(context);
        offerRow.setGravity(Gravity.CENTER);
        root.addView(offerRow, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 12, 0, 12, 4));

        buttons = new LinearLayout(context);
        buttons.setGravity(Gravity.CENTER);
        root.addView(buttons, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 52, 8, 4, 8, 12));

        fragmentView = scroll;
        scroll.setBackgroundColor(ChessStyle.bg());
        actionBar.setBackgroundColor(ChessStyle.surface());
        actionBar.setTitleColor(ChessStyle.text());
        actionBar.setItemsColor(ChessStyle.text(), false);
        actionBar.setItemsBackgroundColor(0x22000000 | (ChessStyle.accent() & 0xFFFFFF), false);
        for (TextView t : new TextView[]{topName, bottomName, status}) t.setTextColor(ChessStyle.text());
        for (TextView t : new TextView[]{topInfo, bottomInfo}) t.setTextColor(ChessStyle.muted());
        refresh();
        if (mode == MODE_BOT && board.side != humanColor) AndroidUtilities.runOnUIThread(this::botMove, 500);
        AndroidUtilities.runOnUIThread(ticker, 250);
        return fragmentView;
    }

    private LinearLayout playerBar(Context context) {
        LinearLayout b = new LinearLayout(context);
        b.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout texts = new LinearLayout(context);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView name = new TextView(context);
        name.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        name.setTypeface(AndroidUtilities.bold());
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        TextView info = new TextView(context);
        info.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        info.setSingleLine(true);
        texts.addView(name);
        texts.addView(info);
        b.addView(texts, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));
        TextView clock = new TextView(context);
        clock.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 22);
        clock.setTypeface(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD);
        clock.setPadding(dp(12), dp(4), dp(12), dp(4));
        b.addView(clock, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT));
        bar = new TextView[]{name, info, clock};
        return b;
    }

    private TextView button(String text, boolean accent, View.OnClickListener l) {
        TextView t = new TextView(getContext());
        t.setText(text);
        t.setGravity(Gravity.CENTER);
        t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        t.setTypeface(AndroidUtilities.bold());
        t.setTextColor(accent ? 0xFFFFFFFF : ChessStyle.text());
        t.setPadding(dp(14), 0, dp(14), 0);
        t.setBackground(Theme.createRoundRectDrawable(dp(12), accent ? ChessStyle.accent() : ChessStyle.surface()));
        t.setOnClickListener(l);
        return t;
    }

    // ---- state ------------------------------------------------------------------------------------

    private boolean isOver() {
        DraughtsNet.Game g = game();
        if (g != null) return g.state == DraughtsNet.FINISHED || g.state == DraughtsNet.DECLINED;
        return board.status() != DraughtsBoard.ONGOING;
    }

    private int control() {
        if (isOver() || thinking) return 0;
        if (mode == MODE_LOCAL) return 2;
        DraughtsNet.Game g = game();
        if (g != null) return g.myTurn() ? g.myColor : 0;
        return humanColor;
    }

    private String opponentName() {
        DraughtsNet.Game g = game();
        if (g == null) return "";
        TLRPC.User u = MessagesController.getInstance(currentAccount).getUser(g.peer);
        String n = u != null ? UserObject.getUserName(u) : g.oppName;
        return TextUtils.isEmpty(n) ? getString(R.string.AvraSeaOpponent) : n;
    }

    private String nameOf(int color) {
        String side = getString(color == 1 ? R.string.AvraDraughtsWhite : R.string.AvraDraughtsBlack);
        if (mode == MODE_LOCAL) return side;
        if (color == humanColor) return getString(R.string.AvraChessYou) + " · " + side;
        if (mode == MODE_BOT) return "🤖 AvraBot · " + formatString(R.string.AvraDraughtsLevelN, level + 1);
        return opponentName() + " · " + side;
    }

    private String infoOf(int color) {
        int mine = board.count(color, 0), kings = board.count(color, DraughtsBoard.KING);
        String pieces = "⛀ " + mine + (kings > 0 ? "  ♛ " + kings : "");
        DraughtsNet.Game g = game();
        if (g != null) {
            int cat = DraughtsNet.category(g.tc);
            int r = color == g.myColor ? DraughtsNet.rating(cat) : g.oppRating;
            String delta = g.state == DraughtsNet.FINISHED && color == g.myColor && g.ratingDelta != 0
                    ? (g.ratingDelta > 0 ? " (+" : " (") + g.ratingDelta + ")" : "";
            return (g.ranked ? r + delta + "  " : "") + pieces;
        }
        if (mode == MODE_BOT && color != humanColor) return "~" + DraughtsAi.RATING[level] + "  " + pieces;
        return pieces;
    }

    private static String clock(long ms) {
        if (ms < 0) ms = 0;
        long s = (ms + 999) / 1000;
        if (s >= 3600 * 24) return (s / 86400) + "d";
        if (s >= 3600) return (s / 3600) + "h" + String.format("%02d", (s / 60) % 60);
        return (s / 60) + ":" + String.format("%02d", s % 60);
    }

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            if (destroyed) return;
            updateClocks();
            AndroidUtilities.runOnUIThread(this, 250);
        }
    };

    private void updateClocks() {
        if (topClock == null) return;
        DraughtsNet.Game g = game();
        int topColor = boardView.isFlipped() ? DraughtsBoard.WHITE : DraughtsBoard.BLACK;
        if (g == null || g.state != DraughtsNet.ACTIVE && g.state != DraughtsNet.FINISHED) {
            topClock.setText("");
            bottomClock.setText("");
            return;
        }
        long top = g.remaining(topColor), bottom = g.remaining(-topColor);
        topClock.setText(clock(top));
        bottomClock.setText(clock(bottom));
        int running = g.state == DraughtsNet.ACTIVE ? g.sideToMove() : 0;
        topClock.setTextColor(running == topColor ? ChessStyle.accent() : ChessStyle.muted());
        bottomClock.setTextColor(running == -topColor ? ChessStyle.accent() : ChessStyle.muted());
        if (g.state == DraughtsNet.ACTIVE && g.remaining(g.sideToMove()) <= 0) DraughtsNet.claimTimeout(g);
    }

    private void refresh() {
        if (boardView == null) return;
        boolean flip = (humanColor == DraughtsBoard.BLACK && mode != MODE_LOCAL) != userFlip;
        boardView.setFlipped(flip);
        boardView.setBoard(board, control());
        int topColor = flip ? DraughtsBoard.WHITE : DraughtsBoard.BLACK;
        topName.setText(nameOf(topColor));
        topInfo.setText(infoOf(topColor));
        bottomName.setText(nameOf(-topColor));
        bottomInfo.setText(infoOf(-topColor));
        status.setText(statusText());
        buildButtons();
        updateClocks();
    }

    private String statusText() {
        DraughtsNet.Game g = game();
        if (g != null) {
            switch (g.state) {
                case DraughtsNet.INVITE_IN: return getString(R.string.AvraDraughtsInvitedYou);
                case DraughtsNet.INVITE_OUT: return getString(R.string.AvraDraughtsWaiting);
                case DraughtsNet.DECLINED: return getString(R.string.AvraChessDeclined);
                case DraughtsNet.FINISHED: return DraughtsNet.resultText(g);
            }
            return g.myTurn() ? getString(R.string.AvraChessYourMove) : formatString(R.string.AvraDraughtsTheirMove, opponentName());
        }
        int st = board.status();
        if (st == DraughtsBoard.WIN_WHITE) return getString(R.string.AvraDraughtsWhiteWins);
        if (st == DraughtsBoard.WIN_BLACK) return getString(R.string.AvraDraughtsBlackWins);
        if (st == DraughtsBoard.DRAW) return getString(R.string.AvraChessDraw);
        if (thinking) return getString(R.string.AvraChessBotThinking);
        String side = getString(board.side == 1 ? R.string.AvraDraughtsWhite : R.string.AvraDraughtsBlack);
        boolean forced = !board.legal().isEmpty() && board.legal().get(0).isCapture();
        String s = mode == MODE_BOT && board.side == humanColor ? getString(R.string.AvraChessYourMove) : formatString(R.string.AvraDraughtsSideMove, side);
        return forced ? s + " · " + getString(R.string.AvraDraughtsMustCapture) : s;
    }

    private void buildButtons() {
        buttons.removeAllViews();
        offerRow.removeAllViews();
        DraughtsNet.Game g = game();
        LinearLayout.LayoutParams lp = LayoutHelper.createLinear(0, 44, 1f, 4, 0, 4, 0);
        if (g != null) {
            if (g.state == DraughtsNet.INVITE_IN) {
                buttons.addView(button(getString(R.string.AvraChessBtnAccept), true, v -> DraughtsNet.accept(g)), lp);
                buttons.addView(button(getString(R.string.AvraChessBtnDecline), false, v -> {
                    DraughtsNet.decline(g);
                    finishFragment();
                }), LayoutHelper.createLinear(0, 44, 1f, 4, 0, 4, 0));
                return;
            }
            if (g.state == DraughtsNet.INVITE_OUT) {
                buttons.addView(button(getString(R.string.AvraChessBtnCancel), false, v -> {
                    DraughtsNet.decline(g);
                    finishFragment();
                }), lp);
                return;
            }
            if (g.state == DraughtsNet.ACTIVE) {
                if (g.drawOfferIn) {
                    TextView q = new TextView(getContext());
                    q.setText(getString(R.string.AvraChessDrawOffered));
                    q.setTextColor(ChessStyle.text());
                    offerRow.addView(q);
                    offerRow.addView(button(getString(R.string.AvraChessBtnAccept), true, v -> DraughtsNet.offerDraw(g)), LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 36, 8, 0, 4, 0));
                    offerRow.addView(button(getString(R.string.AvraChessBtnDecline), false, v -> DraughtsNet.declineDraw(g)), LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 36, 4, 0, 0, 0));
                }
                buttons.addView(button(getString(g.drawOfferOut ? R.string.AvraDraughtsDrawSent : R.string.AvraDraughtsBtnDraw), false, v -> {
                    if (!g.drawOfferOut) DraughtsNet.offerDraw(g);
                }), lp);
                buttons.addView(button(getString(R.string.AvraDraughtsBtnResign), false, v -> confirmResign(() -> DraughtsNet.resign(g))),
                        LayoutHelper.createLinear(0, 44, 1f, 4, 0, 4, 0));
                return;
            }
            if (g.state == DraughtsNet.FINISHED) {
                buttons.addView(button(getString(R.string.AvraChessBtnRematch), true, v -> AvraDraughtsActivity.challenge(this, currentAccount, g.peer)), lp);
            }
            return;
        }
        if (isOver()) {
            buttons.addView(button(getString(R.string.AvraDraughtsNewGame), true, v -> {
                board = new DraughtsBoard();
                refresh();
                if (mode == MODE_BOT && board.side != humanColor) AndroidUtilities.runOnUIThread(this::botMove, 400);
            }), lp);
            return;
        }
        if (board.moveCount() > 0 && !thinking) {
            buttons.addView(button(getString(R.string.AvraDraughtsUndo), false, v -> {
                if (thinking) return;
                board.unmake();
                if (mode == MODE_BOT && board.side != humanColor && board.moveCount() > 0) board.unmake();
                refresh();
            }), lp);
        }
        if (mode == MODE_BOT) {
            buttons.addView(button(getString(R.string.AvraDraughtsBtnResign), false, v -> confirmResign(() -> {
                board = new DraughtsBoard();
                refresh();
                if (board.side != humanColor) AndroidUtilities.runOnUIThread(this::botMove, 400);
            })), LayoutHelper.createLinear(0, 44, 1f, 4, 0, 4, 0));
        }
    }

    private void confirmResign(Runnable r) {
        if (getParentActivity() == null) return;
        new AlertDialog.Builder(getParentActivity())
                .setTitle(getString(R.string.AvraDraughtsBtnResign))
                .setMessage(getString(R.string.AvraDraughtsResignConfirm))
                .setPositiveButton(getString(R.string.AvraDraughtsBtnResign), (d, w) -> r.run())
                .setNegativeButton(getString(R.string.Cancel), null)
                .show();
    }

    // ---- moves ------------------------------------------------------------------------------------

    private void sound(DraughtsBoard.Move m) {
        ChessSound.play(m.isCapture() ? ChessSound.CAPTURE : ChessSound.MOVE);
    }

    private void playerMove(DraughtsBoard.Move m) {
        DraughtsNet.Game g = game();
        if (g != null) {
            if (!g.myTurn()) return;
            board.make(m);
            sound(m);
            DraughtsNet.move(g, m);
            boardView.setBoard(board, 0);
            boardView.animate(m, this::refresh);
            return;
        }
        board.make(m);
        sound(m);
        boardView.setBoard(board, 0);
        boardView.animate(m, () -> {
            refresh();
            if (isOver()) ChessSound.play(ChessSound.END);
            else if (mode == MODE_BOT) botMove();
        });
    }

    private void botMove() {
        if (destroyed || mode != MODE_BOT || isOver() || board.side == humanColor || thinking) return;
        thinking = true;
        refresh();
        if (aiQueue == null) aiQueue = new DispatchQueue("avraDraughtsAi");
        final DraughtsBoard snapshot = board.copy();
        final int lvl = level;
        final long started = System.currentTimeMillis();
        aiQueue.postRunnable(() -> {
            DraughtsBoard.Move m = ai.think(snapshot, lvl);
            long wait = Math.max(0, 450 - (System.currentTimeMillis() - started));
            AndroidUtilities.runOnUIThread(() -> {
                thinking = false;
                if (destroyed || fragmentView == null || isOver() || board.side == humanColor || board.key() != snapshot.key()) {
                    refresh();
                    return;
                }
                if (m != null) {
                    board.make(m);
                    sound(m);
                    boardView.setBoard(board, 0);
                    boardView.animate(m, () -> {
                        refresh();
                        if (isOver()) ChessSound.play(ChessSound.END);
                    });
                } else {
                    refresh();
                }
            }, wait);
        });
    }

    @Override
    public void onDraughtsUpdate(DraughtsNet.Game g, boolean incoming) {
        if (destroyed || g == null || !g.id.equals(gameId) || boardView == null) return;
        DraughtsBoard fresh = g.board();
        if (fresh.moveCount() == board.moveCount() + 1) {
            DraughtsBoard.Move m = fresh.lastMove();
            board = fresh;
            if (incoming) sound(m);
            boardView.setBoard(board, 0);
            boardView.animate(m, this::refresh);
        } else {
            board = fresh;
            refresh();
        }
    }
}
