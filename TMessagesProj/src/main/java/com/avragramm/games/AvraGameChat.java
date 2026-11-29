package com.avragramm.games;

import android.app.Activity;
import android.content.Context;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.ImageLocation;
import org.telegram.messenger.MediaDataController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.SendMessagesHelper;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBarMenu;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.LayoutHelper;

import java.util.ArrayList;
import java.util.HashSet;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

/**
 * Chat and stickers inside every online game (AvraChess, AvraSea, AvraDraughts):
 * <ul>
 *  <li>💬 in the action bar opens the private chat with the opponent (Back returns to the game);</li>
 *  <li>🙂 opens your recent and favourite stickers; the one you tap is sent to the opponent's chat;</li>
 *  <li>while the game is open, the opponent's stickers pop up over the board and their messages appear as a
 *      bubble (tap — open the chat).</li>
 * </ul>
 * Messages are ordinary Telegram messages, so they stay in the chat as usual.
 */
public final class AvraGameChat implements NotificationCenter.NotificationCenterDelegate {

    public static final int MENU_CHAT = 9101, MENU_STICKER = 9102;

    private final BaseFragment fragment;
    private final int account;
    private long peer;
    private boolean attached;
    private View popup;

    private AvraGameChat(BaseFragment fragment, int account) {
        this.fragment = fragment;
        this.account = account;
    }

    /** Adds the two buttons to the game's action bar; {@link #setPeer} enables them for an online game. */
    public static AvraGameChat attach(BaseFragment fragment, ActionBarMenu menu, int account, long peer) {
        AvraGameChat c = new AvraGameChat(fragment, account);
        menu.addItem(MENU_CHAT, R.drawable.msg_discussion).setContentDescription(getString(R.string.AvraGameChat));
        menu.addItem(MENU_STICKER, R.drawable.input_smile).setContentDescription(getString(R.string.AvraGameSticker));
        c.items = new View[]{menu.getItem(MENU_CHAT), menu.getItem(MENU_STICKER)};
        c.setPeer(peer);
        return c;
    }

    private View[] items;

    public void setPeer(long peer) {
        this.peer = peer;
        for (View v : items) if (v != null) v.setVisibility(peer > 0 ? View.VISIBLE : View.GONE);
        if (peer > 0 && !attached) {
            NotificationCenter.getInstance(account).addObserver(this, NotificationCenter.didReceiveNewMessages);
            attached = true;
        }
    }

    public void detach() {
        if (attached) NotificationCenter.getInstance(account).removeObserver(this, NotificationCenter.didReceiveNewMessages);
        attached = false;
        removePopup();
    }

    /** Call from the action bar listener; true when the id was one of ours. */
    public boolean onMenu(int id) {
        if (id == MENU_CHAT) {
            openChat();
            return true;
        }
        if (id == MENU_STICKER) {
            pickSticker();
            return true;
        }
        return false;
    }

    private void openChat() {
        if (peer <= 0) return;
        Bundle args = new Bundle();
        args.putLong("user_id", peer);
        fragment.presentFragment(new ChatActivity(args));
    }

    // ---- sending a sticker --------------------------------------------------------------------------

    private void pickSticker() {
        Activity a = fragment.getParentActivity();
        if (a == null || peer <= 0) return;
        MediaDataController mdc = MediaDataController.getInstance(account);
        ArrayList<TLRPC.Document> list = new ArrayList<>();
        HashSet<Long> seen = new HashSet<>();
        for (int type : new int[]{MediaDataController.TYPE_FAVE, MediaDataController.TYPE_IMAGE}) {
            ArrayList<TLRPC.Document> docs = mdc.getRecentStickers(type);
            if (docs == null) continue;
            for (TLRPC.Document d : docs) if (d != null && seen.add(d.id) && list.size() < 40) list.add(d);
        }
        if (list.isEmpty()) {
            for (TLRPC.TL_messages_stickerSet set : mdc.getStickerSets(MediaDataController.TYPE_IMAGE)) {
                if (set == null || set.documents == null) continue;
                for (TLRPC.Document d : set.documents) if (d != null && seen.add(d.id) && list.size() < 40) list.add(d);
                if (list.size() >= 40) break;
            }
        }
        if (list.isEmpty()) {
            BulletinFactory.of(fragment).createErrorBulletin(getString(R.string.AvraGameNoStickers)).show();
            return;
        }
        BottomSheet.Builder b = new BottomSheet.Builder(a);
        b.setTitle(getString(R.string.AvraGameSticker), true);
        ScrollView scroll = new ScrollView(a);
        GridLayout grid = new GridLayout(a);
        int cols = 5;
        grid.setColumnCount(cols);
        int size = (AndroidUtilities.displaySize.x - dp(24)) / cols;
        final BottomSheet[] sheet = new BottomSheet[1];
        for (TLRPC.Document d : list) {
            BackupImageView iv = new BackupImageView(a);
            iv.setAspectFit(true);
            TLRPC.PhotoSize thumb = FileLoader.getClosestPhotoSizeWithSize(d.thumbs, 90);
            iv.setImage(ImageLocation.getForDocument(d), "80_80", ImageLocation.getForDocument(thumb, d), "80_80", null, d);
            iv.setPadding(dp(6), dp(6), dp(6), dp(6));
            iv.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector), 2));
            iv.setOnClickListener(v -> {
                send(d);
                if (sheet[0] != null) sheet[0].dismiss();
            });
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = size;
            lp.height = size;
            grid.addView(iv, lp);
        }
        grid.setPadding(dp(12), dp(4), dp(12), dp(12));
        scroll.addView(grid);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.min(dp(360), size * ((list.size() + cols - 1) / cols) + dp(16))));
        b.setCustomView(box);
        sheet[0] = b.create();
        fragment.showDialog(sheet[0]);
    }

    private void send(TLRPC.Document d) {
        SendMessagesHelper.getInstance(account).sendSticker(d, null, peer, null, null, null, null, null, true, 0, 0, false, null, null, 0, 0, null);
        showSticker(d, true);
    }

    // ---- receiving ----------------------------------------------------------------------------------

    @Override
    public void didReceivedNotification(int id, int acc, Object... args) {
        if (id != NotificationCenter.didReceiveNewMessages || acc != account || peer <= 0) return;
        long did = (Long) args[0];
        if (did != peer || (args.length > 2 && args[2] instanceof Boolean && (Boolean) args[2])) return;
        @SuppressWarnings("unchecked")
        ArrayList<MessageObject> arr = (ArrayList<MessageObject>) args[1];
        for (MessageObject m : arr) {
            if (m == null || m.isOutOwner()) continue;
            if (m.isSticker() || m.isAnimatedSticker()) {
                TLRPC.Document d = m.getDocument();
                if (d != null) showSticker(d, false);
            } else if (!TextUtils.isEmpty(m.messageText)) {
                showText(m.messageText);
            }
        }
    }

    private ViewGroup decor() {
        Activity a = fragment.getParentActivity();
        if (a == null || fragment.getFragmentView() == null || fragment.getParentLayout() == null) return null;
        return (ViewGroup) a.getWindow().getDecorView();
    }

    private void removePopup() {
        if (popup != null && popup.getParent() != null) ((ViewGroup) popup.getParent()).removeView(popup);
        popup = null;
    }

    private void show(View v, int gravity, int ms) {
        ViewGroup decor = decor();
        if (decor == null) return;
        removePopup();
        FrameLayout holder = new FrameLayout(decor.getContext());
        holder.addView(v, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, gravity, 16, 90, 16, 90));
        decor.addView(holder, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        popup = holder;
        holder.setClickable(false);
        v.setScaleX(0.3f);
        v.setScaleY(0.3f);
        v.setAlpha(0f);
        v.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(260).start();
        final View me = holder;
        AndroidUtilities.runOnUIThread(() -> {
            if (popup != me) return;
            v.animate().alpha(0f).scaleX(0.8f).scaleY(0.8f).setDuration(220).withEndAction(() -> {
                if (popup == me) removePopup();
            }).start();
        }, ms);
    }

    private String opponentName() {
        TLRPC.User u = MessagesController.getInstance(account).getUser(peer);
        return u == null ? "" : UserObject.getFirstName(u);
    }

    private void showSticker(TLRPC.Document d, boolean mine) {
        Context ctx = fragment.getParentActivity();
        if (ctx == null) return;
        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        BackupImageView iv = new BackupImageView(ctx);
        iv.setAspectFit(true);
        TLRPC.PhotoSize thumb = FileLoader.getClosestPhotoSizeWithSize(d.thumbs, 90);
        iv.setImage(ImageLocation.getForDocument(d), "160_160", ImageLocation.getForDocument(thumb, d), "160_160", null, d);
        col.addView(iv, LayoutHelper.createLinear(150, 150));
        TextView who = new TextView(ctx);
        who.setText(mine ? getString(R.string.AvraGameYouSent) : opponentName());
        who.setTextColor(0xFFFFFFFF);
        who.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        who.setPadding(dp(10), dp(3), dp(10), dp(3));
        who.setBackground(Theme.createRoundRectDrawable(dp(12), 0x88000000));
        col.addView(who, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL, 0, 4, 0, 0));
        show(col, mine ? Gravity.BOTTOM | Gravity.END : Gravity.TOP | Gravity.START, 2600);
    }

    private void showText(CharSequence text) {
        Context ctx = fragment.getParentActivity();
        if (ctx == null) return;
        TextView t = new TextView(ctx);
        String s = text.toString();
        if (s.length() > 140) s = s.substring(0, 140) + "…";
        t.setText("💬 " + opponentName() + ": " + s);
        t.setTextColor(0xFFFFFFFF);
        t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        t.setMaxWidth(AndroidUtilities.displaySize.x - dp(48));
        t.setPadding(dp(14), dp(10), dp(14), dp(10));
        t.setBackground(Theme.createRoundRectDrawable(dp(16), 0xDD1F2A37));
        t.setOnClickListener(v -> {
            removePopup();
            openChat();
        });
        show(t, Gravity.TOP | Gravity.CENTER_HORIZONTAL, 4500);
    }
}
