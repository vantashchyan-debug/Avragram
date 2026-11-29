package com.avragramm.ui;

import android.content.Context;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.avragramm.AvraPair;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBarMenuSubItem;
import org.telegram.ui.ActionBar.ActionBarPopupWindow;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.LayoutHelper;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

/**
 * Trusted pair code window. The inviter sees the code as four emoji (⋮ → show as digits), the invited friend
 * types it on an emoji keypad. The code works 5 minutes from the friend's "Confirm"; the countdown is
 * wall-clock, so closing and reopening the window does not restart it.
 */
public final class AvraPairCodeDialog implements AvraPair.Listener {

    private static AvraPairCodeDialog open;

    private final BaseFragment fragment;
    private final int account;
    private final long peer;
    private AlertDialog dialog;
    private TextView title, codeView, timer, hint;
    private final StringBuilder typed = new StringBuilder();
    private boolean digits, closed;

    private AvraPairCodeDialog(BaseFragment f, int account, long peer) {
        this.fragment = f;
        this.account = account;
        this.peer = peer;
    }

    public static void show(BaseFragment f, int account, long peer) {
        if (open != null && open.peer == peer && open.dialog != null && open.dialog.isShowing()) return;
        if (open != null) open.close();
        AvraPair.Pair p = AvraPair.get(account, peer);
        if (p == null || p.state != AvraPair.CODE) return;
        open = new AvraPairCodeDialog(f, account, peer);
        open.build();
    }

    private String name() {
        TLRPC.User u = MessagesController.getInstance(account).getUser(peer);
        return u == null ? "" : UserObject.getFirstName(u);
    }

    private void build() {
        Context ctx = fragment.getParentActivity();
        AvraPair.Pair p = AvraPair.get(account, peer);
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(dp(20), dp(18), dp(20), dp(8));

        FrameLayout head = new FrameLayout(ctx);
        title = text(ctx, 18, true);
        title.setGravity(Gravity.CENTER);
        head.addView(title, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER, 36, 0, 36, 0));
        if (p.inviter) {
            ImageView dots = new ImageView(ctx);
            dots.setImageResource(R.drawable.ic_ab_other);
            dots.setColorFilter(Theme.getColor(Theme.key_dialogTextBlack));
            dots.setScaleType(ImageView.ScaleType.CENTER);
            dots.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector), 1));
            dots.setOnClickListener(this::menu);
            head.addView(dots, LayoutHelper.createFrame(36, 36, Gravity.END | Gravity.CENTER_VERTICAL));
        }
        box.addView(head, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        codeView = text(ctx, 40, true);
        codeView.setGravity(Gravity.CENTER);
        codeView.setLetterSpacing(0.12f);
        box.addView(codeView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 14, 0, 4));

        timer = text(ctx, 15, false);
        timer.setGravity(Gravity.CENTER);
        box.addView(timer, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        hint = text(ctx, 14, false);
        hint.setGravity(Gravity.CENTER);
        hint.setTextColor(Theme.getColor(Theme.key_dialogTextGray3));
        hint.setOnClickListener(v -> { // invited friend, code expired: ask for a new one
            AvraPair.Pair q = AvraPair.get(account, peer);
            if (q != null && !q.inviter && AvraPair.codeExpired(q)) {
                typed.setLength(0);
                AvraPair.confirm(account, peer);
                update();
            }
        });
        box.addView(hint, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 8, 0, 8));

        if (!p.inviter) box.addView(keypad(ctx), LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL, 0, 4, 0, 6));

        AlertDialog.Builder b = new AlertDialog.Builder(ctx);
        b.setView(box);
        b.setNegativeButton(getString(R.string.Close), null);
        dialog = b.create();
        dialog.setOnDismissListener(d -> close());
        AvraPair.addListener(this);
        fragment.showDialog(dialog);
        update();
        tick.run();
    }

    private TextView text(Context ctx, int sp, boolean bold) {
        TextView t = new TextView(ctx);
        t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, sp);
        t.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        if (bold) t.setTypeface(AndroidUtilities.bold());
        return t;
    }

    private View keypad(Context ctx) {
        GridLayout g = new GridLayout(ctx);
        g.setColumnCount(4);
        int[] order = {1, 2, 3, 4, 5, 6, 7, 8, 9, 0};
        for (int d : order) g.addView(key(ctx, AvraPair.EMOJI[d], String.valueOf(d), v -> press(d)), keyLp());
        g.addView(key(ctx, "⌫", "", v -> {
            if (typed.length() > 0) typed.setLength(typed.length() - 1);
            update();
        }), keyLp());
        return g;
    }

    private GridLayout.LayoutParams keyLp() {
        GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
        lp.width = dp(60);
        lp.height = dp(56);
        lp.setMargins(dp(3), dp(3), dp(3), dp(3));
        return lp;
    }

    private View key(Context ctx, String big, String small, View.OnClickListener l) {
        LinearLayout k = new LinearLayout(ctx);
        k.setOrientation(LinearLayout.VERTICAL);
        k.setGravity(Gravity.CENTER);
        k.setBackground(Theme.createRoundRectDrawable(dp(12), Theme.getColor(Theme.key_dialogBackgroundGray)));
        TextView a = text(ctx, 22, false);
        a.setText(big);
        a.setGravity(Gravity.CENTER);
        k.addView(a);
        if (!small.isEmpty()) {
            TextView s = text(ctx, 10, false);
            s.setText(small);
            s.setTextColor(Theme.getColor(Theme.key_dialogTextGray3));
            k.addView(s);
        }
        k.setOnClickListener(l);
        return k;
    }

    private void press(int d) {
        AvraPair.Pair p = AvraPair.get(account, peer);
        if (p == null || p.state != AvraPair.CODE || AvraPair.codeExpired(p) || p.hash.isEmpty() || typed.length() >= 4) return;
        typed.append(d);
        update();
        if (typed.length() == 4) {
            String code = typed.toString();
            if (AvraPair.accept(account, peer, code)) {
                BulletinFactory.of(fragment).createSimpleBulletin(R.raw.contact_check, formatString(R.string.AvraPairAccepted, name())).show();
                close();
            } else {
                typed.setLength(0);
                hint.setText(getString(R.string.AvraPairWrongCode));
                AndroidUtilities.shakeViewSpring(codeView, 6);
                codeView.setText("○ ○ ○ ○");
            }
        }
    }

    private void menu(View anchor) {
        ActionBarPopupWindow.ActionBarPopupWindowLayout layout = new ActionBarPopupWindow.ActionBarPopupWindowLayout(anchor.getContext());
        ActionBarMenuSubItem item = new ActionBarMenuSubItem(anchor.getContext(), true, true);
        item.setTextAndIcon(getString(digits ? R.string.AvraPairShowEmoji : R.string.AvraPairShowDigits), R.drawable.msg_switch);
        layout.addView(item);
        ActionBarPopupWindow w = new ActionBarPopupWindow(layout, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        item.setOnClickListener(v -> {
            digits = !digits;
            update();
            w.dismiss();
        });
        w.setOutsideTouchable(true);
        w.setFocusable(true);
        w.showAsDropDown(anchor, -dp(150), 0);
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (closed) return;
            update();
            AndroidUtilities.runOnUIThread(this, 1000);
        }
    };

    private void update() {
        AvraPair.Pair p = AvraPair.get(account, peer);
        if (p == null) {
            close();
            return;
        }
        if (p.state == AvraPair.ACTIVE) {
            if (p.inviter) BulletinFactory.of(fragment).createSimpleBulletin(R.raw.contact_check, formatString(R.string.AvraPairAccepted, name())).show();
            close();
            return;
        }
        long left = p.deadline - System.currentTimeMillis();
        boolean expired = left <= 0;
        title.setText(getString(p.inviter ? R.string.AvraPairCodeTitle : R.string.AvraPairEnterCode));
        timer.setText(expired ? getString(R.string.AvraPairCodeExpired)
                : formatString(R.string.AvraPairCodeLeft, (left / 1000) / 60 + ":" + String.format("%02d", (left / 1000) % 60)));
        timer.setTextColor(expired || left < 30_000 ? Theme.getColor(Theme.key_text_RedRegular) : Theme.getColor(Theme.key_dialogTextBlack));
        if (p.inviter) {
            codeView.setText(expired ? "— — — —" : digits ? p.code.replace("", " ").trim() : AvraPair.emoji(p.code));
            hint.setText(expired ? getString(R.string.AvraPairExpiredInviter) : formatString(R.string.AvraPairTellCode, name()));
        } else if (p.hash.isEmpty() && !expired) {
            codeView.setText("○ ○ ○ ○");
            hint.setText(formatString(R.string.AvraPairWaitCode, name()));
        } else {
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < 4; i++) {
                if (i > 0) b.append(' ');
                b.append(i < typed.length() ? AvraPair.EMOJI[typed.charAt(i) - '0'] : "○");
            }
            codeView.setText(b);
            if (expired) hint.setText(getString(R.string.AvraPairExpiredFriend));
            else if (typed.length() == 0 && !getString(R.string.AvraPairWrongCode).contentEquals(hint.getText())) hint.setText(formatString(R.string.AvraPairTypeCode, name()));
        }
    }

    @Override
    public void onPairsChanged(int acc) {
        if (acc == account) update();
    }

    private void close() {
        if (closed) return;
        closed = true;
        AvraPair.removeListener(this);
        AndroidUtilities.cancelRunOnUIThread(tick);
        try {
            if (dialog != null && dialog.isShowing()) dialog.dismiss();
        } catch (Throwable ignore) {
        }
        if (open == this) open = null;
    }
}
