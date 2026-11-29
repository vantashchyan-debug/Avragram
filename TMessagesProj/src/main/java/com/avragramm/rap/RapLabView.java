package com.avragramm.rap;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.media.MediaPlayer;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.NumberPicker;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import com.exteragram.messenger.speech.VoiceRecognitionController;

import org.telegram.messenger.AccountInstance;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.SendMessagesHelper;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;

import java.io.File;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

/** The Rap Lab studio: a translucent panel over the call screen. */
@SuppressLint("ViewConstructor")
public class RapLabView extends FrameLayout implements RapEngine.Listener {

    private static final int ACCENT = 0xFFB86BFF, ACCENT2 = 0xFFFF4FA3, TEXT = 0xFFFFFFFF, MUTED = 0xB3FFFFFF, CHIP = 0x26FFFFFF;

    private final Activity activity;
    private final Runnable onClose;
    private final LinearLayout content;
    private TextView status, timer, turnLabel, promptView, liveText, countdown, startBtn, modelBtn, recordBtn;
    private LinearLayout setup, live, reactions, results;
    private final TextView[] modeChips = new TextView[2], durChips = new TextView[3], beatChips = new TextView[4], fxChips = new TextView[3];
    private Visualizer viz;
    private int pickMode = RapEngine.MODE_JAM, pickDur = 60;
    private int customDur = 90;
    private MediaPlayer player;
    private boolean resultsShown;
    private long doneAt;

    public RapLabView(Activity activity, Runnable onClose) {
        super(activity);
        this.activity = activity;
        this.onClose = onClose;
        setBackgroundColor(0xE60C0A14);
        setClickable(true);
        ScrollView scroll = new ScrollView(activity);
        content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(10), dp(16), dp(24));
        scroll.addView(content);
        addView(scroll, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        build(activity);
        RapEngine.addListener(this);
        refresh();
        AndroidUtilities.runOnUIThread(ticker);
    }

    // ---- building ----------------------------------------------------------------------------------

    private TextView text(Context c, int sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(AndroidUtilities.bold());
        return t;
    }

    private TextView chip(Context c, String s, View.OnClickListener l) {
        TextView t = text(c, 14, TEXT, true);
        t.setText(s);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(14), dp(8), dp(14), dp(8));
        t.setOnClickListener(l);
        return t;
    }

    private void select(TextView t, boolean on) {
        if (t == null) return;
        t.setBackground(Theme.createRoundRectDrawable(dp(18), on ? ACCENT : CHIP));
    }

    private TextView section(Context c, int title) {
        TextView t = text(c, 13, MUTED, true);
        t.setText(getString(title).toUpperCase());
        t.setPadding(dp(2), dp(14), 0, dp(6));
        return t;
    }

    private LinearLayout row(Context c) {
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        return r;
    }

    private HorizontalScrollView scrollRow(Context c, LinearLayout r) {
        HorizontalScrollView h = new HorizontalScrollView(c);
        h.setHorizontalScrollBarEnabled(false);
        h.addView(r);
        return h;
    }

    private LinearLayout.LayoutParams chipLp() {
        return LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0, 0, 8, 0);
    }

    private void build(Context c) {
        // header
        LinearLayout head = row(c);
        TextView title = text(c, 22, TEXT, true);
        title.setText("🎧 Rap Lab");
        head.addView(title, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));
        TextView close = text(c, 22, TEXT, false);
        close.setText("✕");
        close.setPadding(dp(12), dp(4), dp(4), dp(4));
        close.setOnClickListener(v -> close());
        head.addView(close);
        content.addView(head);
        status = text(c, 13, MUTED, false);
        content.addView(status);

        // setup
        setup = new LinearLayout(c);
        setup.setOrientation(LinearLayout.VERTICAL);
        setup.addView(section(c, R.string.AvraRapMode));
        LinearLayout modes = row(c);
        modeChips[0] = chip(c, "🎶 " + getString(R.string.AvraRapJam), v -> {
            pickMode = RapEngine.MODE_JAM;
            refresh();
        });
        modeChips[1] = chip(c, "⚔️ " + getString(R.string.AvraRapBattle), v -> {
            pickMode = RapEngine.MODE_BATTLE;
            if (pickDur == 0) pickDur = 60;
            refresh();
        });
        for (TextView t : modeChips) modes.addView(t, chipLp());
        setup.addView(scrollRow(c, modes));
        setup.addView(section(c, R.string.AvraRapTimer));
        LinearLayout durs = row(c);
        durChips[0] = chip(c, getString(R.string.AvraRapOneMinute), v -> {
            pickDur = 60;
            refresh();
        });
        durChips[1] = chip(c, "", v -> pickCustom());
        durChips[2] = chip(c, "∞ " + getString(R.string.AvraRapEndless), v -> {
            pickDur = 0;
            refresh();
        });
        for (TextView t : durChips) durs.addView(t, chipLp());
        setup.addView(scrollRow(c, durs));
        startBtn = text(c, 17, TEXT, true);
        startBtn.setGravity(Gravity.CENTER);
        startBtn.setPadding(0, dp(14), 0, dp(14));
        startBtn.setBackground(gradient());
        startBtn.setOnClickListener(v -> RapEngine.start(pickMode, pickDur, RapEngine.beat));
        setup.addView(startBtn, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 16, 0, 0));
        content.addView(setup);

        // live
        live = new LinearLayout(c);
        live.setOrientation(LinearLayout.VERTICAL);
        live.setGravity(Gravity.CENTER_HORIZONTAL);
        countdown = text(c, 64, TEXT, true);
        countdown.setGravity(Gravity.CENTER);
        live.addView(countdown);
        timer = text(c, 44, TEXT, true);
        timer.setGravity(Gravity.CENTER);
        timer.setTypeface(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD);
        live.addView(timer);
        turnLabel = text(c, 16, ACCENT, true);
        turnLabel.setGravity(Gravity.CENTER);
        live.addView(turnLabel);
        LinearLayout promptCard = new LinearLayout(c);
        promptCard.setOrientation(LinearLayout.VERTICAL);
        promptCard.setGravity(Gravity.CENTER);
        promptCard.setPadding(dp(16), dp(14), dp(16), dp(14));
        promptCard.setBackground(Theme.createRoundRectDrawable(dp(20), 0x33B86BFF));
        TextView pl = text(c, 12, MUTED, true);
        pl.setText(getString(R.string.AvraRapPrompter).toUpperCase());
        promptCard.addView(pl);
        promptView = text(c, 30, TEXT, true);
        promptView.setGravity(Gravity.CENTER);
        promptCard.addView(promptView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 6, 0, 6));
        TextView next = chip(c, "⟳ " + getString(R.string.AvraRapNextWord), v -> RapEngine.nextPrompt());
        next.setBackground(Theme.createRoundRectDrawable(dp(16), CHIP));
        promptCard.addView(next);
        live.addView(promptCard, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 12, 0, 8));
        liveText = text(c, 14, MUTED, false);
        liveText.setGravity(Gravity.CENTER);
        liveText.setMaxLines(3);
        liveText.setEllipsize(TextUtils.TruncateAt.START);
        live.addView(liveText, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        reactions = row(c);
        reactions.setGravity(Gravity.CENTER);
        for (String e : new String[]{"🔥", "😂", "👏", "💀", "🤯"}) {
            TextView r = text(c, 26, TEXT, false);
            r.setText(e);
            r.setPadding(dp(8), dp(4), dp(8), dp(4));
            r.setOnClickListener(v -> {
                RapEngine.react(e);
                fly(e, false);
            });
            reactions.addView(r);
        }
        live.addView(reactions);
        TextView stop = chip(c, "■ " + getString(R.string.AvraRapStop), v -> RapEngine.stop(true));
        stop.setBackground(Theme.createRoundRectDrawable(dp(18), 0x66FF3B30));
        live.addView(stop, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL, 0, 10, 0, 0));
        content.addView(live);

        // visualizer
        viz = new Visualizer(c);
        content.addView(viz, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 64, 0, 14, 0, 0));

        // beat pad
        content.addView(section(c, R.string.AvraRapBeats));
        LinearLayout beats = row(c);
        for (int i = 0; i < 4; i++) {
            final int b = i;
            beatChips[i] = chip(c, RapBeats.EMOJI[i] + " " + RapBeats.NAMES[i] + " · " + RapBeats.BPM[i], v -> {
                RapEngine.setBeat(b);
                refresh();
            });
            beats.addView(beatChips[i], chipLp());
        }
        content.addView(scrollRow(c, beats));
        LinearLayout vol = row(c);
        TextView vb = text(c, 13, MUTED, false);
        vb.setText("🥁 " + getString(R.string.AvraRapBeat));
        vol.addView(vb);
        SeekBar seek = new SeekBar(c);
        seek.setMax(100);
        seek.setProgress((int) (RapEngine.beatGain * 100));
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int p, boolean user) {
                RapEngine.beatGain = p / 100f;
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar s) {
            }
        });
        vol.addView(seek, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));
        TextView vv = text(c, 13, MUTED, false);
        vv.setText(getString(R.string.AvraRapVoice) + " 🎤");
        vol.addView(vv);
        content.addView(vol, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 8, 0, 0));

        // effects + record
        content.addView(section(c, R.string.AvraRapEffects));
        LinearLayout fxRow = row(c);
        int[] fxNames = {R.string.AvraRapFxClean, R.string.AvraRapFxAutotune, R.string.AvraRapFxEcho};
        String[] fxEmoji = {"🎙", "🤖", "🏟"};
        for (int i = 0; i < 3; i++) {
            final int f = i;
            fxChips[i] = chip(c, fxEmoji[i] + " " + getString(fxNames[i]), v -> {
                RapEngine.fx = f;
                refresh();
            });
            fxRow.addView(fxChips[i], chipLp());
        }
        recordBtn = chip(c, "", v -> {
            RapEngine.record = !RapEngine.record;
            refresh();
        });
        fxRow.addView(recordBtn, chipLp());
        content.addView(scrollRow(c, fxRow));

        modelBtn = chip(c, "", v -> downloadModel());
        modelBtn.setBackground(Theme.createRoundRectDrawable(dp(14), CHIP));
        content.addView(modelBtn, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 14, 0, 0));

        results = new LinearLayout(c);
        results.setOrientation(LinearLayout.VERTICAL);
        content.addView(results, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 12, 0, 0));
    }

    private android.graphics.drawable.Drawable gradient() {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT, new int[]{ACCENT, ACCENT2});
        g.setCornerRadius(dp(22));
        return g;
    }

    // ---- state ---------------------------------------------------------------------------------------

    private String peerName() {
        TLRPC.User u = MessagesController.getInstance(Math.max(0, RapEngine.account)).getUser(RapEngine.peer);
        return u == null ? "?" : UserObject.getFirstName(u);
    }

    private static String mmss(float sec) {
        int s = (int) Math.ceil(sec);
        return s / 60 + ":" + String.format("%02d", s % 60);
    }

    private void refresh() {
        int st = RapEngine.state;
        boolean playing = st == RapEngine.PLAYING || st == RapEngine.COUNTDOWN;
        status.setText(RapEngine.partnerHere ? formatString(R.string.AvraRapPartnerIn, peerName()) : getString(R.string.AvraRapPartnerWait));
        setup.setVisibility(playing ? GONE : VISIBLE);
        live.setVisibility(playing ? VISIBLE : GONE);
        for (int i = 0; i < 2; i++) select(modeChips[i], pickMode == i);
        durChips[1].setText("⏱ " + (pickDur > 0 && pickDur != 60 ? mmss(pickDur) : getString(R.string.AvraRapCustom)));
        select(durChips[0], pickDur == 60);
        select(durChips[1], pickDur > 0 && pickDur != 60);
        select(durChips[2], pickDur == 0);
        durChips[2].setVisibility(pickMode == RapEngine.MODE_BATTLE ? GONE : VISIBLE);
        startBtn.setText(RapEngine.canStart() ? "▶ " + getString(pickMode == RapEngine.MODE_BATTLE ? R.string.AvraRapStartBattle : R.string.AvraRapStartJam) : getString(R.string.AvraRapNoCall));
        for (int i = 0; i < 4; i++) select(beatChips[i], RapEngine.beat == i);
        for (int i = 0; i < 3; i++) select(fxChips[i], RapEngine.fx == i);
        recordBtn.setText((RapEngine.record ? "⏺ " : "○ ") + getString(RapEngine.record ? R.string.AvraRapRecordOn : R.string.AvraRapRecordOff));
        select(recordBtn, RapEngine.record);
        boolean model = RapEngine.hasModel();
        modelBtn.setVisibility(model ? GONE : VISIBLE);
        if (!model && !downloading) modelBtn.setText("🧠 " + getString(R.string.AvraRapNeedModel));
        tick();
    }

    private void tick() {
        int st = RapEngine.state;
        if (st == RapEngine.COUNTDOWN) {
            countdown.setVisibility(VISIBLE);
            countdown.setText(String.valueOf((int) Math.ceil(-RapEngine.elapsed())));
            timer.setText("");
            turnLabel.setText(RapEngine.mode == RapEngine.MODE_BATTLE ? (RapEngine.myTurn() ? getString(R.string.AvraRapYouFirst) : formatString(R.string.AvraRapTheyFirst, peerName())) : getString(R.string.AvraRapGetReady));
        } else if (st == RapEngine.PLAYING) {
            countdown.setVisibility(GONE);
            float left = RapEngine.left();
            timer.setText(left < 0 ? mmss(RapEngine.elapsed()) : mmss(left));
            timer.setTextColor(left >= 0 && left < 10 ? 0xFFFF5A5A : TEXT);
            boolean mine = RapEngine.myTurn();
            if (RapEngine.mode == RapEngine.MODE_BATTLE) {
                turnLabel.setText(mine ? "🎤 " + getString(R.string.AvraRapYourTurn) : formatString(R.string.AvraRapTheirTurn, peerName()));
            } else {
                turnLabel.setText("🎶 " + getString(R.string.AvraRapJam));
            }
            reactions.setVisibility(RapEngine.mode == RapEngine.MODE_BATTLE && !mine ? VISIBLE : GONE);
            promptView.setText(RapEngine.prompt());
            String lt = RapEngine.liveText;
            liveText.setText(mine ? lt : "");
        }
        viz.invalidate();
    }

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            if (getParent() == null && resultsShown) return;
            tick();
            AndroidUtilities.runOnUIThread(this, 60);
        }
    };

    @Override
    public void onRap(String what, Object arg) {
        switch (what) {
            case "reaction":
                fly((String) arg, true);
                break;
            case "state":
                if (RapEngine.state == RapEngine.COUNTDOWN) {
                    results.removeAllViews();
                    resultsShown = false;
                }
                if (RapEngine.state == RapEngine.DONE) {
                    doneAt = System.currentTimeMillis();
                    AndroidUtilities.runOnUIThread(this::maybeResults, 14_000);
                }
                refresh();
                break;
            case "score":
                maybeResults();
                break;
            case "record":
                showRecording((String) arg);
                break;
            default:
                refresh();
        }
    }

    private void pickCustom() {
        LinearLayout box = new LinearLayout(activity);
        box.setGravity(Gravity.CENTER);
        NumberPicker min = new NumberPicker(activity), sec = new NumberPicker(activity);
        min.setMinValue(0);
        min.setMaxValue(10);
        sec.setMinValue(0);
        sec.setMaxValue(59);
        min.setValue(customDur / 60);
        sec.setValue(customDur % 60);
        TextView colon = text(activity, 22, Theme.getColor(Theme.key_dialogTextBlack), true);
        colon.setText(":");
        box.addView(min);
        box.addView(colon);
        box.addView(sec);
        new AlertDialog.Builder(activity).setTitle(getString(R.string.AvraRapCustomTitle)).setView(box)
                .setPositiveButton(getString(R.string.OK), (d, w) -> {
                    int v = Math.max(10, min.getValue() * 60 + sec.getValue());
                    customDur = v;
                    pickDur = v;
                    refresh();
                }).setNegativeButton(getString(R.string.Cancel), null).show();
    }

    private boolean downloading;

    private void downloadModel() {
        if (downloading) return;
        VoiceRecognitionController c = VoiceRecognitionController.getInstance();
        VoiceRecognitionController.RecognitionModel m = null;
        for (VoiceRecognitionController.RecognitionModel x : c.listAvailableModels("vosk")) if (x.getLanguage().equals(RapEngine.lang)) m = x;
        if (m == null) return;
        downloading = true;
        modelBtn.setText(formatString(R.string.AvraRapModelLoading, 0));
        c.downloadModel("vosk", m.getName(), new VoiceRecognitionController.DownloadModelCallback() {
            @Override
            public void onProgress(float progress) {
                AndroidUtilities.runOnUIThread(() -> modelBtn.setText(formatString(R.string.AvraRapModelLoading, (int) (progress * 100))));
            }

            @Override
            public void onCompleted() {
                AndroidUtilities.runOnUIThread(() -> {
                    downloading = false;
                    RapEngine.open(); // loads the model
                    refresh();
                });
            }

            @Override
            public void onError(Exception e) {
                AndroidUtilities.runOnUIThread(() -> {
                    downloading = false;
                    modelBtn.setText("⚠ " + getString(R.string.AvraRapModelError));
                });
            }
        });
    }

    // ---- results -------------------------------------------------------------------------------------

    private void maybeResults() {
        if (RapEngine.state != RapEngine.DONE || resultsShown || RapEngine.myScore == null) return;
        boolean battle = RapEngine.mode == RapEngine.MODE_BATTLE;
        // wait a little for the other phone's score
        if (RapEngine.theirScore == null && RapEngine.partnerHere && System.currentTimeMillis() - doneAt < 13_000) return;
        resultsShown = true;
        results.removeAllViews();
        Context c = getContext();
        RapJudge.Score me = RapEngine.myScore, them = RapEngine.theirScore;
        TextView head = text(c, 22, TEXT, true);
        head.setGravity(Gravity.CENTER);
        String winner;
        if (them == null) winner = getString(R.string.AvraRapResults);
        else if (me.total() == them.total()) winner = "🤝 " + getString(R.string.AvraRapDraw);
        else winner = "🏆 " + formatString(R.string.AvraRapWinner, me.total() > them.total() ? getString(R.string.AvraRapYou) : peerName());
        head.setText(battle || them != null ? winner : getString(R.string.AvraRapResults));
        results.addView(head, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 6, 0, 10));
        LinearLayout cols = row(c);
        cols.setGravity(Gravity.TOP);
        cols.addView(card(c, getString(R.string.AvraRapYou), me), LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, 0, 0, 4, 0));
        if (them != null) cols.addView(card(c, peerName(), them), LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, 4, 0, 0, 0));
        results.addView(cols);
        if (them == null) {
            TextView w = text(c, 13, MUTED, false);
            w.setText(getString(R.string.AvraRapNoPartnerScore));
            results.addView(w);
        }
    }

    private View card(Context c, String who, RapJudge.Score s) {
        LinearLayout k = new LinearLayout(c);
        k.setOrientation(LinearLayout.VERTICAL);
        k.setPadding(dp(12), dp(12), dp(12), dp(12));
        k.setBackground(Theme.createRoundRectDrawable(dp(18), 0x2AFFFFFF));
        TextView n = text(c, 16, TEXT, true);
        n.setText(who + " · " + s.total());
        k.addView(n);
        String[] rows = {
                "🎯 " + getString(R.string.AvraRapScoreRhymes) + " " + s.rhyme + "/40",
                "🧠 " + getString(R.string.AvraRapScoreMeaning) + " " + s.meaning + "/25",
                "💡 " + getString(R.string.AvraRapScoreWords) + " " + s.bonus + "/15",
                "🥁 " + getString(R.string.AvraRapScoreRhythm) + " " + s.rhythm + "/20"};
        for (String r : rows) {
            TextView t = text(c, 13, MUTED, false);
            t.setText(r);
            k.addView(t);
        }
        if (!s.rhymes.isEmpty()) {
            TextView t = text(c, 12, ACCENT, false);
            t.setText("🔗 " + TextUtils.join(", ", s.rhymes));
            k.addView(t, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 4, 0, 0));
        }
        if (!s.bonusWords.isEmpty()) {
            TextView t = text(c, 12, ACCENT2, false);
            t.setText("💡 " + TextUtils.join(", ", s.bonusWords));
            k.addView(t);
        }
        TextView body = text(c, 13, TEXT, false);
        body.setText(TextUtils.isEmpty(s.text) ? getString(R.string.AvraRapNothingHeard) : "«" + s.text + "»");
        k.addView(body, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 8, 0, 0));
        return k;
    }

    private void showRecording(String path) {
        if (path == null) return;
        Context c = getContext();
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(14), dp(12), dp(14), dp(14));
        box.setBackground(Theme.createRoundRectDrawable(dp(18), 0x33B86BFF));
        TextView t = text(c, 16, TEXT, true);
        t.setText("💿 " + getString(R.string.AvraRapTrackReady));
        box.addView(t);
        TextView play = chip(c, "▶ " + getString(R.string.AvraRapListen), null);
        play.setBackground(Theme.createRoundRectDrawable(dp(16), CHIP));
        play.setOnClickListener(v -> {
            if (player != null) {
                stopPlayer();
                play.setText("▶ " + getString(R.string.AvraRapListen));
                return;
            }
            try {
                player = new MediaPlayer();
                player.setDataSource(path);
                player.prepare();
                player.setOnCompletionListener(mp -> {
                    stopPlayer();
                    play.setText("▶ " + getString(R.string.AvraRapListen));
                });
                player.start();
                play.setText("⏸ " + getString(R.string.AvraRapPause));
            } catch (Throwable e) {
                FileLog.e(e);
            }
        });
        box.addView(play, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0, 8, 0, 8));
        LinearLayout actions = row(c);
        TextView saved = chip(c, "⭐ " + getString(R.string.AvraRapToSaved), v -> sendTo(path, UserConfig.getInstance(RapEngine.account).getClientUserId()));
        TextView chat = chip(c, "📨 " + getString(R.string.AvraRapToChat), v -> sendTo(path, RapEngine.peer));
        TextView dl = chip(c, "⬇ " + getString(R.string.AvraRapDownload), v -> MediaController.saveFile(path, activity, 2, new File(path).getName(), "audio/mp4"));
        for (TextView x : new TextView[]{saved, chat, dl}) {
            x.setBackground(Theme.createRoundRectDrawable(dp(16), CHIP));
            actions.addView(x, chipLp());
        }
        box.addView(scrollRow(c, actions));
        results.addView(box, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 12, 0, 0));
    }

    private void sendTo(String path, long dialog) {
        if (dialog == 0 || RapEngine.account < 0) return;
        SendMessagesHelper.prepareSendingDocument(AccountInstance.getInstance(RapEngine.account), path, path, null, "🎧 Rap Lab", "audio/mp4",
                dialog, null, null, null, null, null, true, 0, null, null, false);
        android.widget.Toast.makeText(activity, getString(R.string.AvraRapSent), android.widget.Toast.LENGTH_SHORT).show();
    }

    private void stopPlayer() {
        if (player == null) return;
        try {
            player.stop();
        } catch (Throwable ignore) {
        }
        player.release();
        player = null;
    }

    // ---- reactions --------------------------------------------------------------------------------------

    private void fly(String emoji, boolean incoming) {
        TextView t = text(getContext(), 44, TEXT, false);
        t.setText(emoji);
        addView(t, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.BOTTOM | (incoming ? Gravity.START : Gravity.END), 40, 0, 40, 160));
        t.animate().translationY(-dp(320)).alpha(0f).scaleX(1.6f).scaleY(1.6f).setDuration(1600)
                .withEndAction(() -> removeView(t)).start();
    }

    public void close() {
        stopPlayer();
        RapEngine.removeListener(this);
        AndroidUtilities.cancelRunOnUIThread(ticker);
        if (getParent() != null) ((ViewGroup) getParent()).removeView(this);
        if (onClose != null) onClose.run();
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        return true;
    }

    /** Live equaliser: bars that follow the voice and the beat. */
    private static class Visualizer extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float[] bars = new float[28];
        private long t0 = System.currentTimeMillis();

        Visualizer(Context c) {
            super(c);
        }

        @Override
        protected void onDraw(Canvas c) {
            int n = bars.length;
            float w = getWidth() / (float) n;
            float voice = RapEngine.micLevel, beat = RapEngine.beatLevel;
            float time = (System.currentTimeMillis() - t0) / 1000f;
            p.setShader(new LinearGradient(0, getHeight(), 0, 0, ACCENT, ACCENT2, Shader.TileMode.CLAMP));
            for (int i = 0; i < n; i++) {
                float low = i < n / 3 ? beat : beat * 0.4f;
                float mid = voice * (0.6f + 0.4f * (float) Math.sin(time * 9 + i * 0.7f));
                float target = Math.min(1f, 0.06f + low * 0.9f + mid * 0.9f);
                bars[i] += (target - bars[i]) * 0.35f;
                float h = bars[i] * getHeight();
                c.drawRoundRect(i * w + w * 0.18f, getHeight() - h, (i + 1) * w - w * 0.18f, getHeight(), dp(3), dp(3), p);
            }
            if (RapEngine.state == RapEngine.PLAYING || voice > 0.01f) postInvalidateOnAnimation();
        }
    }
}
