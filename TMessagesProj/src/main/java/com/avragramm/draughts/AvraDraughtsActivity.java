package com.avragramm.draughts;

import android.os.Bundle;
import android.view.View;

import com.avragramm.chess.ChessNet;
import com.avragramm.chess.ChessSound;

import org.telegram.messenger.DialogObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;
import org.telegram.ui.DialogsActivity;

import java.util.ArrayList;

import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

/** AvraDraughts lobby: play the bot or a friend on this phone, challenge someone online, games, ratings. */
public class AvraDraughtsActivity extends UniversalFragment implements DraughtsNet.Listener {

    private static final int ID_BOT = 1, ID_LOCAL = 2, ID_ONLINE = 3, ID_LEADERS = 4, ID_RULES = 5;
    private static final int ID_GAME = 1000, ID_RATING = 2000;

    /** Opens the challenge dialogs for a given friend (0 = pick one first). */
    private final long presetPeer;
    private ArrayList<DraughtsNet.Game> games = new ArrayList<>();

    public AvraDraughtsActivity() {
        this(0);
    }

    public AvraDraughtsActivity(long peer) {
        presetPeer = peer;
    }

    @Override
    public boolean onFragmentCreate() {
        DraughtsNet.addListener(this);
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        DraughtsNet.removeListener(this);
        super.onFragmentDestroy();
    }

    @Override
    public void onResume() {
        super.onResume();
        if (listView != null) listView.adapter.update(false);
    }

    @Override
    public void onTransitionAnimationEnd(boolean isOpen, boolean backward) {
        super.onTransitionAnimationEnd(isOpen, backward);
        if (isOpen && !backward && presetPeer != 0) challenge(this, currentAccount, presetPeer);
    }

    @Override
    public void onDraughtsUpdate(DraughtsNet.Game game, boolean incoming) {
        if (listView != null) listView.adapter.update(true);
    }

    @Override
    protected CharSequence getTitle() {
        return "⛀ " + getString(R.string.AvraDraughts);
    }

    private String peerName(DraughtsNet.Game g) {
        TLRPC.User u = MessagesController.getInstance(currentAccount).getUser(g.peer);
        return u != null ? UserObject.getUserName(u) : g.oppName;
    }

    private String gameState(DraughtsNet.Game g) {
        String mode = ChessNet.tcTitle(g.tc) + " · " + getString(g.ranked ? R.string.AvraDraughtsRanked : R.string.AvraDraughtsFriendly);
        switch (g.state) {
            case DraughtsNet.INVITE_IN: return "📩 " + getString(R.string.AvraDraughtsInvitedYou) + " · " + mode;
            case DraughtsNet.INVITE_OUT: return "⏳ " + getString(R.string.AvraDraughtsWaiting) + " · " + mode;
            case DraughtsNet.ACTIVE: return (g.myTurn() ? "🟢 " + getString(R.string.AvraChessYourMove) : "⌛ " + getString(R.string.AvraDraughtsOpponentsTurn)) + " · " + mode;
            case DraughtsNet.FINISHED: {
                String res = g.result == 0 ? "½" : g.result == g.myColor ? "🏆" : "✖";
                String delta = g.ranked && g.ratingDelta != 0 ? (g.ratingDelta > 0 ? " +" : " ") + g.ratingDelta : "";
                return res + " " + DraughtsNet.resultText(g) + delta;
            }
            default: return getString(R.string.AvraChessDeclined);
        }
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        items.add(UItem.asHeader(getString(R.string.AvraDraughtsPlay)));
        items.add(UItem.asButtonWithSubtext(ID_ONLINE, R.drawable.msg_contacts, "⚔️ " + getString(R.string.AvraDraughtsChallenge), getString(R.string.AvraDraughtsChallengeInfo), 64, 60));
        items.add(UItem.asButtonWithSubtext(ID_BOT, R.drawable.dialog_media_game_20, "🤖 " + getString(R.string.AvraDraughtsVsBot), getString(R.string.AvraDraughtsVsBotInfo), 64, 60));
        items.add(UItem.asButtonWithSubtext(ID_LOCAL, R.drawable.msg_groups, "👥 " + getString(R.string.AvraDraughtsLocal), getString(R.string.AvraDraughtsLocalInfo), 64, 60));
        items.add(UItem.asShadow(null));

        games = DraughtsNet.list(currentAccount);
        if (!games.isEmpty()) {
            items.add(UItem.asHeader(getString(R.string.AvraDraughtsGames)));
            for (int i = 0; i < games.size() && i < 30; i++) {
                DraughtsNet.Game g = games.get(i);
                items.add(UItem.asButtonWithSubtext(ID_GAME + i, R.drawable.dialog_media_game_20, peerName(g), gameState(g), 64, 60));
            }
            items.add(UItem.asShadow(null));
        }

        items.add(UItem.asHeader(getString(R.string.AvraDraughtsRatings)));
        for (int c = 0; c < 4; c++) {
            int[] wdl = DraughtsNet.wdl(c);
            String value = DraughtsNet.games(c) > 0 ? DraughtsNet.rating(c) + "" : "—";
            items.add(UItem.asButton(ID_RATING + c, ChessNet.CAT_EMOJI[c] + " " + getString(ChessNet.CAT_NAMES[c])
                    + (DraughtsNet.games(c) > 0 ? "   " + wdl[0] + "/" + wdl[1] + "/" + wdl[2] : ""), value));
        }
        items.add(UItem.asButton(ID_LEADERS, R.drawable.msg_stats, getString(R.string.AvraDraughtsLeaders)));
        items.add(UItem.asShadow(getString(R.string.AvraDraughtsRatingsInfo)));
        items.add(UItem.asButton(ID_RULES, R.drawable.msg_info, getString(R.string.AvraDraughtsRulesTitle)));
        items.add(UItem.asShadow(null));
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        int id = item.id;
        if (id == ID_BOT) {
            pickBot();
        } else if (id == ID_LOCAL) {
            ChessSound.play(ChessSound.START);
            presentFragment(AvraDraughtsGameActivity.local());
        } else if (id == ID_ONLINE) {
            challenge(this, currentAccount, 0);
        } else if (id == ID_LEADERS) {
            showLeaders();
        } else if (id == ID_RULES) {
            new AlertDialog.Builder(getParentActivity()).setTitle(getString(R.string.AvraDraughtsRulesTitle))
                    .setMessage(getString(R.string.AvraDraughtsRules)).setPositiveButton(getString(R.string.OK), null).show();
        } else if (id >= ID_GAME && id < ID_GAME + games.size()) {
            presentFragment(AvraDraughtsGameActivity.online(games.get(id - ID_GAME).id));
        }
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        int id = item.id;
        if (id >= ID_GAME && id < ID_GAME + games.size()) {
            DraughtsNet.Game g = games.get(id - ID_GAME);
            if (g.state == DraughtsNet.FINISHED || g.state == DraughtsNet.DECLINED) {
                new AlertDialog.Builder(getParentActivity()).setTitle(peerName(g))
                        .setItems(new CharSequence[]{getString(R.string.Delete)}, (d, w) -> {
                            DraughtsNet.delete(g.id);
                            listView.adapter.update(true);
                        }).show();
                return true;
            }
        }
        return false;
    }

    private void pickBot() {
        CharSequence[] levels = new CharSequence[DraughtsAi.LEVELS];
        for (int i = 0; i < levels.length; i++) {
            levels[i] = "🤖 " + formatString(R.string.AvraDraughtsLevelN, i + 1) + " · ~" + DraughtsAi.RATING[i];
        }
        new AlertDialog.Builder(getParentActivity()).setTitle(getString(R.string.AvraChessPickLevel)).setItems(levels, (d, lvl) ->
                pickColor(getParentActivity(), color -> {
                    ChessSound.play(ChessSound.START);
                    presentFragment(AvraDraughtsGameActivity.bot(lvl, color == 0 ? (Math.random() < 0.5 ? 1 : -1) : color));
                })).show();
    }

    private interface IntCallback {
        void run(int v);
    }

    private static void pickColor(android.content.Context ctx, IntCallback cb) {
        CharSequence[] colors = {"⚪ " + getString(R.string.AvraDraughtsWhite), "⚫ " + getString(R.string.AvraDraughtsBlack), "🎲 " + getString(R.string.AvraChessRandom)};
        new AlertDialog.Builder(ctx).setTitle(getString(R.string.AvraChessPickColor)).setItems(colors, (d, w) ->
                cb.run(w == 0 ? 1 : w == 1 ? -1 : 0)).show();
    }

    /** Challenge flow: friend (when 0) → rated / friendly → time control → colour → the game screen. */
    public static void challenge(BaseFragment f, int account, long peer) {
        if (f.getParentActivity() == null) return;
        if (peer == 0) {
            Bundle args = new Bundle();
            args.putBoolean("onlySelect", true);
            args.putInt("dialogsType", DialogsActivity.DIALOGS_TYPE_USERS_ONLY);
            args.putBoolean("allowGlobalSearch", false);
            DialogsActivity picker = new DialogsActivity(args);
            picker.setDelegate((fragment, dids, message, param, notify, scheduleDate, scheduleRepeatPeriod, topicsFragment) -> {
                if (dids.isEmpty()) return false;
                long did = dids.get(0).dialogId;
                fragment.finishFragment();
                TLRPC.User u = DialogObject.isUserDialog(did) ? MessagesController.getInstance(account).getUser(did) : null;
                if (u == null || u.bot || UserObject.isUserSelf(u)) {
                    BulletinFactory.of(f).createErrorBulletin(getString(R.string.AvraChessPickFriendError)).show();
                    return true;
                }
                challenge(f, account, did);
                return true;
            });
            f.presentFragment(picker);
            return;
        }
        CharSequence[] modes = {"🏆 " + getString(R.string.AvraDraughtsRanked) + " — " + getString(R.string.AvraDraughtsRankedInfo),
                "🤝 " + getString(R.string.AvraDraughtsFriendly) + " — " + getString(R.string.AvraDraughtsFriendlyInfo)};
        new AlertDialog.Builder(f.getParentActivity()).setTitle(getString(R.string.AvraDraughtsMode)).setItems(modes, (d0, mode) -> {
            CharSequence[] tcs = new CharSequence[ChessNet.TC.length];
            for (int i = 0; i < tcs.length; i++) tcs[i] = ChessNet.tcTitle(i);
            new AlertDialog.Builder(f.getParentActivity()).setTitle(getString(R.string.AvraChessPickClock)).setItems(tcs, (d1, tc) ->
                    pickColor(f.getParentActivity(), color -> {
                        DraughtsNet.Game g = DraughtsNet.invite(account, peer, tc, color, mode == 0);
                        f.presentFragment(AvraDraughtsGameActivity.online(g.id));
                    })).show();
        }).show();
    }

    private void showLeaders() {
        ArrayList<DraughtsNet.Player> list = DraughtsNet.leaderboard(currentAccount, -1);
        StringBuilder b = new StringBuilder();
        long self = org.telegram.messenger.UserConfig.getInstance(currentAccount).getClientUserId();
        for (int i = 0; i < list.size() && i < 30; i++) {
            DraughtsNet.Player p = list.get(i);
            String medal = i == 0 ? "🥇" : i == 1 ? "🥈" : i == 2 ? "🥉" : (i + 1) + ".";
            b.append(medal).append(' ').append(p.id == self ? getString(R.string.AvraChessYou) : DraughtsNet.displayName(currentAccount, p))
                    .append(" — ").append(p.best()).append(p.direct ? "" : " ·").append('\n');
        }
        new AlertDialog.Builder(getParentActivity()).setTitle("🏆 " + getString(R.string.AvraDraughtsLeaders))
                .setMessage(b.toString().trim()).setPositiveButton(getString(R.string.OK), null).show();
    }
}
