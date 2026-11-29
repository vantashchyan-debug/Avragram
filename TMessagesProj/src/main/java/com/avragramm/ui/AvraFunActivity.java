package com.avragramm.ui;

import android.view.View;

import com.avragramm.AvraConfig;
import com.avragramm.AvraGames;

import org.telegram.messenger.R;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;

import java.util.ArrayList;

import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

/**
 * "Fun" — opened from the ⋮ menu of a chat (instead of the old "Spam" item) or from Settings.
 * Games, tools (soundpad), settings and built-in plugins
 * (send game results, /calc"…" in messages, "Said behind your back").
 */
public class AvraFunActivity extends UniversalFragment {

    private static final int ID_GAME = 100, ID_SOUNDPAD = 200,
            ID_SEND_RESULTS = 300, ID_CALC_COMMAND = 301, ID_BEHIND = 302,
            ID_CHESS = 250, ID_SEA = 251, ID_DRAUGHTS = 252, ID_DOWNLOAD_SPEED = 400, ID_PHONE_REGION = 401, ID_AVRA_BADGE = 402, ID_INTRO = 303, ID_SECRET = 304;

    /** Chat the section was opened from (0 = from Settings: no spam, results are not sent). */
    private final long dialogId;

    public AvraFunActivity(long dialogId) {
        this.dialogId = dialogId;
    }

    @Override
    protected CharSequence getTitle() {
        return getString(R.string.AvraFun);
    }

    @Override
    public void onResume() {
        super.onResume();
        if (listView != null) listView.adapter.update(false); // fresh records after a game
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        AvraConfig.ensureLoaded();
        items.add(UItem.asHeader(getString(R.string.AvraFunGames)));
        int chessPending = com.avragramm.chess.ChessNet.pending(currentAccount);
        items.add(UItem.asButtonWithSubtext(ID_CHESS, R.drawable.dialog_media_game_20, "♟  AvraChess",
                chessPending > 0 ? formatString(R.string.AvraChessPending, chessPending) : getString(R.string.AvraChessInfo), 64, 60));
        int seaPending = com.avragramm.sea.SeaNet.pending(currentAccount);
        items.add(UItem.asButtonWithSubtext(ID_SEA, R.drawable.dialog_media_game_20, "🚢  " + getString(R.string.AvraSeaTitle),
                seaPending > 0 ? formatString(R.string.AvraChessPending, seaPending) : getString(R.string.AvraSeaInfo), 64, 60));
        int draughtsPending = com.avragramm.draughts.DraughtsNet.pending(currentAccount);
        items.add(UItem.asButtonWithSubtext(ID_DRAUGHTS, R.drawable.dialog_media_game_20, "⛀  " + getString(R.string.AvraDraughts),
                draughtsPending > 0 ? formatString(R.string.AvraChessPending, draughtsPending) : getString(R.string.AvraDraughtsInfo), 64, 60));
        for (int i = 0; i < AvraGames.IDS.length; i++) {
            int best = AvraGames.bestAny(i);
            String sub = getString(AvraGames.DESCRIPTIONS[i]);
            if (best > 0) sub = formatString(R.string.AvraGameBestShort, best) + " · " + sub;
            items.add(UItem.asButtonWithSubtext(ID_GAME + i, R.drawable.dialog_media_game_20,
                    AvraGames.EMOJI[i] + "  " + AvraGames.TITLES[i], sub, 64, 60));
        }
        items.add(UItem.asShadow(getString(dialogId != 0 ? R.string.AvraFunGamesInfo : R.string.AvraFunGamesInfoNoChat)));

        items.add(UItem.asHeader(getString(R.string.AvraFunTools)));
        items.add(UItem.asButtonWithSubtext(ID_SOUNDPAD, R.drawable.bot_music, getString(R.string.AvraSoundpad), getString(R.string.AvraSoundpadInfoShort), 64, 60));
        items.add(UItem.asShadow(null));

        items.add(UItem.asHeader(getString(R.string.AvraFunSettings)));
        items.add(UItem.asSwitchNoIcon(ID_SEND_RESULTS, getString(R.string.AvraGameSendSwitch)).setChecked(AvraGames.sendResults()));
        items.add(UItem.asSwitchNoIcon(ID_CALC_COMMAND, getString(R.string.AvraCalcCommandSwitch)).setChecked(AvraConfig.calcCommand));
        items.add(UItem.asButton(ID_INTRO, R.drawable.msg_view_file, getString(R.string.AvraIntroScreen), getString(!AvraConfig.introVideo ? R.string.AvraIntroOff
                : AvraConfig.introType == AvraConfig.INTRO_PHOTO ? R.string.AvraIntroOwnPhoto
                : AvraConfig.introType == AvraConfig.INTRO_VIDEO ? R.string.AvraIntroOwnVideo : R.string.AvraIntroDefault)));
        items.add(UItem.asButton(ID_BEHIND, R.drawable.msg_block2, getString(R.string.AvraBehind)));
        items.add(UItem.asButton(ID_SECRET, R.drawable.msg_speed, getString(R.string.AvraSecretAnim),
                getString(com.avragramm.chess.ChessStyle.epic() ? R.string.AvraOn : R.string.AvraOff)));
        items.add(UItem.asShadow(getString(R.string.AvraFunSettingsInfo)));

        items.add(UItem.asHeader(getString(R.string.AvraFunPlugins)));
        items.add(UItem.asCheck(ID_DOWNLOAD_SPEED, getString(R.string.AvraDownloadSpeed), getString(R.string.AvraDownloadSpeedInfo), true).setChecked(AvraConfig.downloadSpeed));
        items.add(UItem.asCheck(ID_PHONE_REGION, getString(R.string.AvraPhoneRegion), getString(R.string.AvraPhoneRegionInfo), true).setChecked(AvraConfig.phoneRegion));
        items.add(UItem.asCheck(ID_AVRA_BADGE, getString(R.string.AvraBadge), getString(R.string.AvraBadgeSetting), true).setChecked(AvraConfig.avraBadge));
        items.add(UItem.asShadow(getString(R.string.AvraBadgeSettingInfo)));
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        int id = item.id;
        if (id >= ID_GAME && id < ID_GAME + AvraGames.IDS.length) {
            presentFragment(new AvraGameActivity(id - ID_GAME, dialogId));
        } else if (id == ID_DRAUGHTS) {
            presentFragment(new com.avragramm.draughts.AvraDraughtsActivity(dialogId > 0 ? dialogId : 0));
        } else if (id == ID_SEA) {
            presentFragment(new com.avragramm.sea.AvraSeaActivity(dialogId));
        } else if (id == ID_CHESS) {
            presentFragment(new com.avragramm.chess.AvraChessActivity(dialogId));
        } else if (id == ID_SOUNDPAD) {
            if (getParentActivity() != null) {
                new AvraSoundpadSheet(getParentActivity(), org.telegram.ui.ActionBar.Theme.isCurrentThemeDark()).show();
            }
        } else if (id == ID_INTRO) {
            presentFragment(new AvraIntroActivity());
        } else if (id == ID_AVRA_BADGE) {
            AvraConfig.avraBadge = !AvraConfig.avraBadge;
            AvraConfig.save();
            if (!AvraConfig.avraBadge) com.avragramm.AvraBadge.clear();
            listView.adapter.update(true);
        } else if (id == ID_DOWNLOAD_SPEED) {
            AvraConfig.downloadSpeed = !AvraConfig.downloadSpeed;
            AvraConfig.save();
            listView.adapter.update(true);
        } else if (id == ID_PHONE_REGION) {
            AvraConfig.phoneRegion = !AvraConfig.phoneRegion;
            AvraConfig.save();
            listView.adapter.update(true);
        } else if (id == ID_SEND_RESULTS) {
            AvraGames.setSendResults(!AvraGames.sendResults());
            listView.adapter.update(true);
        } else if (id == ID_CALC_COMMAND) {
            AvraConfig.calcCommand = !AvraConfig.calcCommand;
            AvraConfig.save();
            listView.adapter.update(true);
        } else if (id == ID_SECRET) {
            presentFragment(new AvraSecretAnimActivity());
        } else if (id == ID_BEHIND) {
            presentFragment(new AvraBehindActivity());
        }
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return false;
    }
}
