package com.avragramm.draughts;

import android.text.TextUtils;

import com.avragramm.chess.ChessNet;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.BotInlineKeyboard;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.SendMessagesHelper;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.BulletinFactory;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;

/**
 * AvraDraughts cards in the chat: the challenge "⛀ Тебе бросили вызов! Игра: Шашки" with Accept / Decline and
 * the result card with Rematch / Board. Same mechanism as the AvraChess and AvraSea cards.
 */
public final class DraughtsCards {

    private DraughtsCards() {
    }

    private static final String URL = "https://github.com/vantashchyan-debug/Avragram#avradraughts-";
    private static final String KIND_INVITE = "inv", KIND_END = "end";

    public static final int BTN_ACCEPT = 1201, BTN_DECLINE = 1202, BTN_OPEN = 1203, BTN_CANCEL = 1204, BTN_REMATCH = 1205, BTN_REVIEW = 1206;

    private static void sendCard(DraughtsNet.Game g, String text, int linkStart, int linkLength, String kind) {
        ArrayList<TLRPC.MessageEntity> entities = new ArrayList<>();
        TLRPC.TL_messageEntityTextUrl link = new TLRPC.TL_messageEntityTextUrl();
        link.offset = linkStart;
        link.length = linkLength;
        link.url = URL + g.id + "-" + kind;
        entities.add(link);
        TLRPC.TL_messageEntityBold bold = new TLRPC.TL_messageEntityBold();
        bold.offset = 0;
        bold.length = text.indexOf('\n') > 0 ? text.indexOf('\n') : text.length();
        entities.add(bold);
        AndroidUtilities.runOnUIThread(() -> SendMessagesHelper.getInstance(g.account).sendMessage(
                SendMessagesHelper.SendMessageParams.of(text, g.peer, null, null, null, false, entities, null, null, true, 0, 0, null, false)));
    }

    public static void sendInvite(DraughtsNet.Game g) {
        String game = LocaleController.getString(R.string.AvraDraughts);
        String head = LocaleController.getString(R.string.AvraDraughtsCardInvite);
        String line = LocaleController.formatString(R.string.AvraChessCardGame, game);
        String mode = ChessNet.tcTitle(g.tc) + " · " + LocaleController.getString(g.ranked ? R.string.AvraDraughtsRanked : R.string.AvraDraughtsFriendly);
        String text = head + "\n" + line + "\n" + mode;
        int start = head.length() + 1 + line.indexOf(game);
        sendCard(g, text, start, game.length(), KIND_INVITE);
    }

    public static void sendResult(DraughtsNet.Game g) {
        String over = LocaleController.getString(R.string.AvraChessCardOver);
        long self = UserConfig.getInstance(g.account).getClientUserId();
        String who;
        if (g.result == 0) {
            who = LocaleController.getString(R.string.AvraChessDraw);
        } else {
            long winner = g.result == g.myColor ? self : g.peer;
            who = LocaleController.formatString(R.string.AvraSeaCardWon, name(g.account, winner));
        }
        String text = "🏁 " + over + " " + who + "\n⛀ " + LocaleController.getString(R.string.AvraDraughts) + " · "
                + DraughtsNet.reasonText(g.reason) + " · " + ChessNet.tcTitle(g.tc);
        sendCard(g, text, 3, over.length(), KIND_END);
    }

    private static String name(int account, long id) {
        TLRPC.User u = MessagesController.getInstance(account).getUser(id);
        if (u == null) return "ID " + id;
        String un = UserObject.getPublicUsername(u);
        return !TextUtils.isEmpty(un) ? "@" + un : UserObject.getUserName(u);
    }

    public static void deleteCards(DraughtsNet.Game g, boolean inviteOnly) {
        MessagesController mc = MessagesController.getInstance(g.account);
        TLRPC.InputPeer ip = mc.getInputPeer(g.peer);
        if (ip == null) return;
        TLRPC.TL_messages_search req = new TLRPC.TL_messages_search();
        req.peer = ip;
        req.q = "";
        req.filter = new TLRPC.TL_inputMessagesFilterUrl();
        req.limit = 60;
        ConnectionsManager.getInstance(g.account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (!(response instanceof TLRPC.messages_Messages)) return;
            ArrayList<Integer> ids = new ArrayList<>();
            for (TLRPC.Message m : ((TLRPC.messages_Messages) response).messages) {
                String[] c = parse(m);
                if (c != null && c[0].equals(g.id) && (!inviteOnly || KIND_INVITE.equals(c[1]))) ids.add(m.id);
            }
            if (!ids.isEmpty()) mc.deleteMessages(ids, null, null, g.peer, 0, true, 0);
        }));
    }

    public static String[] parse(TLRPC.Message m) {
        if (m == null || m.entities == null || m.peer_id == null || m.peer_id.user_id == 0) return null;
        for (int i = 0; i < m.entities.size(); i++) {
            TLRPC.MessageEntity e = m.entities.get(i);
            if (!(e instanceof TLRPC.TL_messageEntityTextUrl) || e.url == null) continue;
            int at = e.url.indexOf("#avradraughts-");
            if (at < 0) continue;
            String[] p = e.url.substring(at + 14).split("-");
            if (p.length >= 2 && !p[0].isEmpty()) return new String[]{p[0], p[1]};
        }
        return null;
    }

    private static final HashMap<String, ArrayList<WeakReference<MessageObject>>> shown = new HashMap<>();

    public static void addButtons(MessageObject mo, BotInlineKeyboard.Builder builder) {
        if (mo == null || mo.messageOwner == null) return;
        String[] c = parse(mo.messageOwner);
        if (c == null) return;
        try {
            synchronized (shown) {
                ArrayList<WeakReference<MessageObject>> list = shown.get(c[0]);
                if (list == null) shown.put(c[0], list = new ArrayList<>());
                for (int i = list.size() - 1; i >= 0; i--) if (list.get(i).get() == null || list.get(i).get() == mo) list.remove(i);
                if (list.size() < 8) list.add(new WeakReference<>(mo));
            }
            DraughtsNet.Game g = DraughtsNet.get(c[0]);
            boolean out = mo.isOut();
            if (KIND_INVITE.equals(c[1])) {
                int state = g == null ? (out ? -1 : DraughtsNet.INVITE_IN) : g.state;
                switch (state) {
                    case DraughtsNet.INVITE_IN:
                        builder.addRow(button(BTN_ACCEPT, R.string.AvraChessBtnAccept), button(BTN_DECLINE, R.string.AvraChessBtnDecline));
                        break;
                    case DraughtsNet.INVITE_OUT:
                        builder.addRow(button(BTN_OPEN, R.string.AvraChessBtnOpen), button(BTN_CANCEL, R.string.AvraChessBtnCancel));
                        break;
                    case DraughtsNet.ACTIVE:
                        builder.addRow(button(BTN_OPEN, R.string.AvraChessBtnOpen));
                        break;
                    case DraughtsNet.FINISHED:
                        builder.addRow(button(BTN_REMATCH, R.string.AvraChessBtnRematch), button(BTN_REVIEW, R.string.AvraDraughtsBtnBoard));
                        break;
                }
            } else if (KIND_END.equals(c[1]) && g != null) {
                builder.addRow(button(BTN_REMATCH, R.string.AvraChessBtnRematch), button(BTN_REVIEW, R.string.AvraDraughtsBtnBoard));
            }
        } catch (Throwable t) {
            org.telegram.messenger.FileLog.e(t);
        }
    }

    private static BotInlineKeyboard.ButtonCustom button(int id, int text) {
        return new BotInlineKeyboard.ButtonCustom(id, text, 0);
    }

    static void refresh(DraughtsNet.Game g) {
        ArrayList<WeakReference<MessageObject>> list;
        synchronized (shown) {
            list = shown.get(g.id);
            if (list == null) return;
            list = new ArrayList<>(list);
        }
        HashMap<Long, ArrayList<MessageObject>> byDialog = new HashMap<>();
        for (WeakReference<MessageObject> r : list) {
            MessageObject old = r.get();
            if (old == null || old.messageOwner == null) continue;
            MessageObject fresh = new MessageObject(old.currentAccount, old.messageOwner, true, true);
            ArrayList<MessageObject> l = byDialog.get(old.getDialogId());
            if (l == null) byDialog.put(old.getDialogId(), l = new ArrayList<>());
            l.add(fresh);
        }
        for (HashMap.Entry<Long, ArrayList<MessageObject>> e : byDialog.entrySet()) {
            NotificationCenter.getInstance(g.account).postNotificationName(NotificationCenter.replaceMessagesObjects, e.getKey(), e.getValue());
        }
    }

    public static boolean onButton(BaseFragment fragment, MessageObject mo, int buttonId) {
        if (buttonId < BTN_ACCEPT || buttonId > BTN_REVIEW || mo == null) return false;
        String[] c = parse(mo.messageOwner);
        if (c == null) return true;
        DraughtsNet.Game g = DraughtsNet.get(c[0]);
        if (g == null) {
            int account = mo.currentAccount;
            DraughtsNet.sync(account, mo.getDialogId(), () -> {
                if (DraughtsNet.get(c[0]) != null) onButton(fragment, mo, buttonId);
                else BulletinFactory.of(fragment).createSimpleBulletin(R.raw.error, LocaleController.getString(R.string.AvraChessCardGone)).show();
            });
            return true;
        }
        switch (buttonId) {
            case BTN_ACCEPT:
                if (g.state == DraughtsNet.INVITE_IN) DraughtsNet.accept(g);
                fragment.presentFragment(AvraDraughtsGameActivity.online(g.id));
                break;
            case BTN_DECLINE:
                if (g.state == DraughtsNet.INVITE_IN) {
                    DraughtsNet.decline(g);
                    BulletinFactory.of(fragment).createSimpleBulletin(R.raw.chats_infotip, LocaleController.getString(R.string.AvraChessDeclined)).show();
                }
                break;
            case BTN_CANCEL:
                if (g.state == DraughtsNet.INVITE_OUT) DraughtsNet.decline(g);
                break;
            case BTN_OPEN:
            case BTN_REVIEW:
                fragment.presentFragment(AvraDraughtsGameActivity.online(g.id));
                break;
            case BTN_REMATCH:
                AvraDraughtsActivity.challenge(fragment, g.account, g.peer);
                break;
        }
        return true;
    }
}
