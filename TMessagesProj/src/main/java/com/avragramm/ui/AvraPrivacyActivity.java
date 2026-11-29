package com.avragramm.ui;

import android.content.Context;
import android.os.Bundle;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;

import com.avragramm.AvraConfig;
import com.avragramm.AvraPair;
import com.avragramm.music.AvraMusic;

import org.telegram.messenger.DialogObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;
import org.telegram.ui.DialogsActivity;

import java.util.ArrayList;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

/**
 * Avragram privacy: keep deleted messages / view-once media, the presence bar, "now playing" music
 * and the trusted pair.
 */
public class AvraPrivacyActivity extends UniversalFragment implements AvraPair.Listener, AvraMusic.Listener {

    private static final int ID_SAVE_DELETED = 10, ID_SAVE_VIEW_ONCE = 11, ID_PRESENCE = 12;
    private static final int ID_MUSIC_SHARE = 20, ID_MUSIC_OTHERS = 21, ID_MUSIC_ACCESS = 22, ID_MUSIC_NOW = 23;
    private static final int ID_PAIR_INVITE = 30, ID_PAIR_ROW = 1000;

    private ArrayList<AvraPair.Pair> pairs = new ArrayList<>();

    @Override
    protected CharSequence getTitle() {
        return getString(R.string.AvraPrivacy);
    }

    @Override
    public boolean onFragmentCreate() {
        AvraPair.addListener(this);
        AvraMusic.addListener(this);
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        AvraPair.removeListener(this);
        AvraMusic.removeListener(this);
        super.onFragmentDestroy();
    }

    @Override
    public void onResume() {
        super.onResume();
        AvraMusic.start(); // access may have just been granted
        if (listView != null) listView.adapter.update(false);
    }

    @Override
    public void onPairsChanged(int account) {
        if (account == currentAccount && listView != null) listView.adapter.update(true);
    }

    @Override
    public void onTrack(AvraMusic.Track t) {
        if (listView != null) listView.adapter.update(true);
    }

    private String userName(long id) {
        TLRPC.User u = MessagesController.getInstance(currentAccount).getUser(id);
        return u == null ? String.valueOf(id) : UserObject.getUserName(u);
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        AvraConfig.ensureLoaded();
        items.add(UItem.asHeader(getString(R.string.AvraPrivacy)));
        items.add(UItem.asSwitchNoIcon(ID_SAVE_DELETED, getString(R.string.AvraShowDeleted)).setChecked(AvraConfig.saveDeleted));
        items.add(UItem.asSwitchNoIcon(ID_SAVE_VIEW_ONCE, getString(R.string.AvraSaveViewOnce)).setChecked(AvraConfig.saveViewOnce));
        items.add(UItem.asShadow(getString(R.string.AvraPrivacyInfo)));
        items.add(UItem.asHeader(getString(R.string.AvraPresenceTitle)));
        items.add(UItem.asSwitchNoIcon(ID_PRESENCE, getString(R.string.AvraPresenceSwitch)).setChecked(AvraConfig.presenceBar));
        items.add(UItem.asShadow(getString(R.string.AvraPresenceInfo)));

        // music
        items.add(UItem.asHeader(getString(R.string.AvraMusic)));
        items.add(UItem.asSwitchNoIcon(ID_MUSIC_SHARE, getString(R.string.AvraMusicShare)).setChecked(AvraMusic.shareInBio(currentAccount) && AvraMusic.hasAccess()));
        items.add(UItem.asSwitchNoIcon(ID_MUSIC_OTHERS, getString(R.string.AvraMusicOthers)).setChecked(AvraMusic.showOthers()));
        if (!AvraMusic.hasAccess()) {
            items.add(UItem.asButton(ID_MUSIC_ACCESS, R.drawable.msg_permissions, getString(R.string.AvraMusicAccess)).accent());
        } else {
            AvraMusic.Track t = AvraMusic.current();
            items.add(UItem.asButton(ID_MUSIC_NOW, R.drawable.bot_music, getString(R.string.AvraMusicNow),
                    t == null ? getString(R.string.AvraMusicNothing) : (t.playing ? "▶ " : "⏸ ") + t.line()));
        }
        items.add(UItem.asShadow(getString(R.string.AvraMusicInfo)));

        // trusted pair
        pairs = AvraPair.list(currentAccount);
        items.add(UItem.asHeader(getString(R.string.AvraPair)));
        for (int i = 0; i < pairs.size(); i++) {
            AvraPair.Pair p = pairs.get(i);
            String icon = p.state == AvraPair.ACTIVE ? "🤝 " : p.state == AvraPair.IN ? "📩 " : p.state == AvraPair.CODE ? "🔑 " : "⏳ ";
            items.add(UItem.asButtonWithSubtext(ID_PAIR_ROW + i, R.drawable.msg_contacts, icon + userName(p.peer),
                    AvraPair.describe(currentAccount, p), 64, 60));
        }
        items.add(UItem.asButton(ID_PAIR_INVITE, R.drawable.msg_add, getString(R.string.AvraPairInvite)).accent());
        items.add(UItem.asShadow(getString(R.string.AvraPairInfo)));
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        int id = item.id;
        if (id == ID_SAVE_DELETED || id == ID_SAVE_VIEW_ONCE || id == ID_PRESENCE) {
            if (id == ID_SAVE_DELETED) AvraConfig.saveDeleted = !AvraConfig.saveDeleted;
            else if (id == ID_SAVE_VIEW_ONCE) AvraConfig.saveViewOnce = !AvraConfig.saveViewOnce;
            else AvraConfig.presenceBar = !AvraConfig.presenceBar;
            AvraConfig.save();
            listView.adapter.update(true);
        } else if (id == ID_MUSIC_SHARE) {
            boolean on = !(AvraMusic.shareInBio(currentAccount) && AvraMusic.hasAccess());
            if (on && !AvraMusic.hasAccess()) {
                askAccess(true);
                return;
            }
            if (on) {
                new AlertDialog.Builder(getParentActivity())
                        .setTitle(getString(R.string.AvraMusicShare))
                        .setMessage(getString(R.string.AvraMusicShareWarn))
                        .setPositiveButton(getString(R.string.AvraMusicShareOn), (d, w) -> {
                            AvraMusic.setShareInBio(currentAccount, true);
                            listView.adapter.update(true);
                        })
                        .setNegativeButton(getString(R.string.Cancel), null)
                        .show();
            } else {
                AvraMusic.setShareInBio(currentAccount, false);
                listView.adapter.update(true);
            }
        } else if (id == ID_MUSIC_OTHERS) {
            AvraMusic.setShowOthers(!AvraMusic.showOthers());
            listView.adapter.update(true);
        } else if (id == ID_MUSIC_ACCESS) {
            askAccess(false);
        } else if (id == ID_MUSIC_NOW) {
            AvraMusic.Track t = AvraMusic.current();
            if (t != null) AvraMusic.open(this, t);
        } else if (id == ID_PAIR_INVITE) {
            pickFriend();
        } else if (id >= ID_PAIR_ROW && id < ID_PAIR_ROW + pairs.size()) {
            pairMenu(pairs.get(id - ID_PAIR_ROW));
        }
    }

    private void askAccess(boolean thenShare) {
        new AlertDialog.Builder(getParentActivity())
                .setTitle(getString(R.string.AvraMusicAccess))
                .setMessage(getString(R.string.AvraMusicAccessInfo))
                .setPositiveButton(getString(R.string.AvraMusicAccessOpen), (d, w) -> {
                    if (thenShare) AvraMusic.setShareInBio(currentAccount, true);
                    AvraMusic.requestAccess(getParentActivity());
                })
                .setNegativeButton(getString(R.string.Cancel), null)
                .show();
    }

    // ---- trusted pair -------------------------------------------------------------------------------

    private void pickFriend() {
        Bundle args = new Bundle();
        args.putBoolean("onlySelect", true);
        args.putInt("dialogsType", DialogsActivity.DIALOGS_TYPE_USERS_ONLY);
        args.putBoolean("allowGlobalSearch", false);
        DialogsActivity picker = new DialogsActivity(args);
        picker.setDelegate((fragment, dids, message, param, notify, scheduleDate, scheduleRepeatPeriod, topicsFragment) -> {
            if (dids.isEmpty()) return false;
            long did = dids.get(0).dialogId;
            fragment.finishFragment();
            TLRPC.User u = DialogObject.isUserDialog(did) ? MessagesController.getInstance(currentAccount).getUser(did) : null;
            if (u == null || u.bot || UserObject.isUserSelf(u)) {
                BulletinFactory.of(this).createErrorBulletin(getString(R.string.AvraChessPickFriendError)).show();
                return true;
            }
            AvraPair.Pair existing = AvraPair.get(currentAccount, did);
            if (existing != null && existing.state == AvraPair.ACTIVE) {
                BulletinFactory.of(this).createSimpleBulletin(R.raw.info, getString(R.string.AvraPairAlready)).show();
                return true;
            }
            AvraPair.invite(currentAccount, did);
            BulletinFactory.of(this).createSimpleBulletin(R.raw.contact_check, formatString(R.string.AvraPairInviteSent, UserObject.getFirstName(u))).show();
            return true;
        });
        presentFragment(picker);
    }

    private void pairMenu(AvraPair.Pair p) {
        String name = userName(p.peer);
        if (p.state == AvraPair.IN) {
            new AlertDialog.Builder(getParentActivity()).setTitle(formatString(R.string.AvraPairInvited, name))
                    .setMessage(getString(R.string.AvraPairCardText))
                    .setPositiveButton(getString(R.string.AvraPairConfirm), (d, w) -> {
                        AvraPair.confirm(currentAccount, p.peer);
                        AvraPairCodeDialog.show(this, currentAccount, p.peer);
                    })
                    .setNegativeButton(getString(R.string.AvraPairDecline), (d, w) -> AvraPair.decline(currentAccount, p.peer))
                    .show();
            return;
        }
        if (p.state == AvraPair.CODE) {
            AvraPairCodeDialog.show(this, currentAccount, p.peer);
            return;
        }
        ArrayList<CharSequence> options = new ArrayList<>();
        ArrayList<Runnable> actions = new ArrayList<>();
        if (p.state == AvraPair.OUT) {
            options.add(getString(R.string.AvraPairCancelInvite));
            actions.add(() -> AvraPair.disable(currentAccount, p.peer));
        } else {
            if (p.bannerHidden) {
                options.add(getString(R.string.AvraPairPillShow));
                actions.add(() -> AvraPair.setBannerHidden(currentAccount, p.peer, false));
            }
            options.add(getString(R.string.AvraPairDisable));
            actions.add(() -> new AlertDialog.Builder(getParentActivity())
                    .setTitle(getString(R.string.AvraPairDisable))
                    .setMessage(getString(R.string.AvraPairDisableInfo))
                    .setPositiveButton(getString(R.string.AvraPairDisableDo), (d, w) -> {
                        AvraPair.disable(currentAccount, p.peer);
                        BulletinFactory.of(this).createSimpleBulletin(R.raw.info, getString(R.string.AvraPairDisabled)).show();
                    })
                    .setNegativeButton(getString(R.string.Cancel), null)
                    .show());
        }
        new AlertDialog.Builder(getParentActivity())
                .setTitle(name)
                .setItems(options.toArray(new CharSequence[0]), (d, w) -> actions.get(w).run())
                .show();
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return false;
    }
}
