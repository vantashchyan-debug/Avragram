package com.avragramm.ui;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.media.MediaPlayer;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.view.View;

import com.avragramm.chess.ChessStyle;
import com.avragramm.chess.ChessTimeStop;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;

import static org.telegram.messenger.LocaleController.getString;

/**
 * Fun → Secret animation (off by default): the "time stop" + road roller scene on a chess mate, and the
 * sounds it plays. Built-in sounds are Avragram's own synthesised ones; the user may pick any audio file
 * for the two slots (it is copied into the app files and never leaves the phone).
 */
public class AvraSecretAnimActivity extends UniversalFragment {

    private static final int ID_ENABLED = 1, ID_STOP = 2, ID_ROLLER = 3, ID_RESET = 4;
    private static final int REQ_STOP = 7741, REQ_ROLLER = 7742;
    private static final long MAX_BYTES = 20L * 1024 * 1024;

    private MediaPlayer preview;

    @Override
    protected CharSequence getTitle() {
        return getString(R.string.AvraSecretAnim);
    }

    private static String slotName(String slot) {
        String n = ChessStyle.prefs().getString("secretName_" + slot, null);
        return ChessTimeStop.customSound(slot).exists() && n != null ? n : getString(R.string.AvraSecretSoundBuiltIn);
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        items.add(UItem.asHeader(getString(R.string.AvraSecretAnim)));
        items.add(UItem.asSwitchNoIcon(ID_ENABLED, getString(R.string.AvraSecretAnimSwitch)).setChecked(ChessStyle.epic()));
        items.add(UItem.asShadow(getString(R.string.AvraSecretAnimInfo)));
        items.add(UItem.asHeader(getString(R.string.AvraSecretSounds)));
        items.add(UItem.asButton(ID_STOP, R.drawable.msg_speed, getString(R.string.AvraSecretSoundStop), slotName(ChessTimeStop.SLOT_STOP)));
        items.add(UItem.asButton(ID_ROLLER, R.drawable.bot_music, getString(R.string.AvraSecretSoundRoller), slotName(ChessTimeStop.SLOT_ROLLER)));
        if (ChessTimeStop.customSound(ChessTimeStop.SLOT_STOP).exists() || ChessTimeStop.customSound(ChessTimeStop.SLOT_ROLLER).exists()) {
            items.add(UItem.asButton(ID_RESET, R.drawable.msg_reset, getString(R.string.AvraSecretSoundsReset)).red());
        }
        items.add(UItem.asShadow(getString(R.string.AvraSecretSoundsInfo)));
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        switch (item.id) {
            case ID_ENABLED:
                ChessStyle.setEpic(!ChessStyle.epic());
                listView.adapter.update(true);
                break;
            case ID_STOP:
                slotMenu(ChessTimeStop.SLOT_STOP, REQ_STOP);
                break;
            case ID_ROLLER:
                slotMenu(ChessTimeStop.SLOT_ROLLER, REQ_ROLLER);
                break;
            case ID_RESET:
                stopPreview();
                for (String slot : new String[]{ChessTimeStop.SLOT_STOP, ChessTimeStop.SLOT_ROLLER}) {
                    //noinspection ResultOfMethodCallIgnored
                    ChessTimeStop.customSound(slot).delete();
                    ChessStyle.prefs().edit().remove("secretName_" + slot).apply();
                }
                listView.adapter.update(true);
                break;
        }
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return false;
    }

    private void slotMenu(String slot, int req) {
        if (getParentActivity() == null) return;
        boolean custom = ChessTimeStop.customSound(slot).exists();
        ArrayList<CharSequence> options = new ArrayList<>();
        ArrayList<Integer> actions = new ArrayList<>();
        options.add(getString(R.string.AvraSecretSoundPick));
        actions.add(0);
        if (custom) {
            options.add(getString(R.string.AvraSecretSoundListen));
            actions.add(1);
            options.add(getString(R.string.AvraSecretSoundBuiltInUse));
            actions.add(2);
        }
        new AlertDialog.Builder(getParentActivity())
                .setTitle(getString(ChessTimeStop.SLOT_STOP.equals(slot) ? R.string.AvraSecretSoundStop : R.string.AvraSecretSoundRoller))
                .setItems(options.toArray(new CharSequence[0]), (d, which) -> {
                    int a = actions.get(which);
                    if (a == 0) pick(req);
                    else if (a == 1) listen(slot);
                    else {
                        stopPreview();
                        //noinspection ResultOfMethodCallIgnored
                        ChessTimeStop.customSound(slot).delete();
                        ChessStyle.prefs().edit().remove("secretName_" + slot).apply();
                        listView.adapter.update(true);
                    }
                }).show();
    }

    private void pick(int req) {
        Activity activity = getParentActivity();
        if (activity == null) return;
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("audio/*");
        try {
            startActivityForResult(Intent.createChooser(intent, getString(R.string.AvraSecretSoundPick)), req);
        } catch (Exception e) {
            BulletinFactory.of(this).createErrorBulletin(getString(R.string.AvraSecretSoundFailed)).show();
        }
    }

    @Override
    public void onActivityResultFragment(int requestCode, int resultCode, Intent data) {
        if (requestCode != REQ_STOP && requestCode != REQ_ROLLER) return;
        if (resultCode != Activity.RESULT_OK || data == null || data.getData() == null) return;
        final String slot = requestCode == REQ_STOP ? ChessTimeStop.SLOT_STOP : ChessTimeStop.SLOT_ROLLER;
        final Uri uri = data.getData();
        stopPreview();
        Utilities.globalQueue.postRunnable(() -> {
            String name = importSound(uri, slot);
            AndroidUtilities.runOnUIThread(() -> {
                if (name != null) {
                    ChessStyle.prefs().edit().putString("secretName_" + slot, name).apply();
                    BulletinFactory.of(this).createSimpleBulletin(R.raw.contact_check, getString(R.string.AvraSecretSoundSaved)).show();
                } else {
                    BulletinFactory.of(this).createErrorBulletin(getString(R.string.AvraSecretSoundFailed)).show();
                }
                if (listView != null) listView.adapter.update(true);
            });
        });
    }

    /** Copies the picked file into the app files; returns its display name, null when it is not a playable sound. */
    private static String importSound(Uri uri, String slot) {
        File dst = ChessTimeStop.customSound(slot);
        File tmp = new File(dst.getParentFile(), slot + ".tmp");
        try {
            //noinspection ResultOfMethodCallIgnored
            dst.getParentFile().mkdirs();
            long total = 0;
            try (InputStream in = ApplicationLoader.applicationContext.getContentResolver().openInputStream(uri);
                 OutputStream out = new FileOutputStream(tmp)) {
                if (in == null) return null;
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) {
                    total += n;
                    if (total > MAX_BYTES) return null;
                    out.write(buf, 0, n);
                }
            }
            MediaPlayer check = new MediaPlayer();
            try {
                check.setDataSource(tmp.getAbsolutePath());
                check.prepare();
                if (check.getDuration() <= 0) return null;
            } finally {
                check.release();
            }
            //noinspection ResultOfMethodCallIgnored
            dst.delete();
            if (!tmp.renameTo(dst)) return null;
            String name = null;
            try (Cursor c = ApplicationLoader.applicationContext.getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                if (c != null && c.moveToFirst()) name = c.getString(0);
            } catch (Throwable ignore) {
            }
            return name == null ? uri.getLastPathSegment() : name;
        } catch (Throwable e) {
            FileLog.e(e);
            return null;
        } finally {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
        }
    }

    private void listen(String slot) {
        stopPreview();
        try {
            preview = new MediaPlayer();
            preview.setDataSource(ChessTimeStop.customSound(slot).getAbsolutePath());
            preview.prepare();
            preview.setOnCompletionListener(mp -> stopPreview());
            preview.start();
        } catch (Throwable e) {
            FileLog.e(e);
            stopPreview();
        }
    }

    private void stopPreview() {
        if (preview == null) return;
        try {
            preview.stop();
        } catch (Throwable ignore) {
        }
        preview.release();
        preview = null;
    }

    @Override
    public void onFragmentDestroy() {
        stopPreview();
        super.onFragmentDestroy();
    }
}
