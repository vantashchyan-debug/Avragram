package com.avragramm.rap;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.Build;
import android.os.SystemClock;
import android.util.Base64;

import com.avragramm.chess.ChessNet;

import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.voip.VoIPService;
import org.telegram.tgnet.TLRPC;
import org.vosk.Model;
import org.vosk.Recognizer;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Random;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * Rap Lab: a rap studio / 1-on-1 battle inside a private voice call.
 *
 * <h3>Sync without a server</h3>
 * Control messages are hidden messages in the private chat of the call ("#avrarap v=1 s=session t=…"), read and
 * deleted for both by the other Avragram. The <b>beat is mixed into the microphone stream of whoever is rapping
 * right now</b> (the jam host, or the player whose turn it is in a battle), and that phone also plays it locally.
 * So the other side hears exactly the same beat inside the call, in time with the voice, with no clock sync.
 * Timers and prompter words follow the "go" message on both phones (same seed → same words).
 *
 * <h3>Per phone</h3>
 * The own voice gets the chosen effect, is recognised offline (Vosk model of the session language) during the
 * own turn, judged by {@link RapJudge}, and the score is sent to the other side; the round is recorded
 * ({@link RapRecorder}) from what is sent and what is received.
 */
public final class RapEngine {

    private RapEngine() {
    }

    public static final String TAG = "#avrarap";
    public static final int MODE_JAM = 0, MODE_BATTLE = 1;
    public static final int IDLE = 0, COUNTDOWN = 1, PLAYING = 2, DONE = 3;
    private static final long COUNTDOWN_MS = 3000;

    // ---- session ------------------------------------------------------------------------------------

    public static volatile int account = -1;
    public static volatile long peer;
    public static volatile String sid;
    public static volatile boolean partnerHere;
    public static volatile int state = IDLE;
    public static volatile int mode = MODE_JAM;
    /** Round length in seconds; 0 = endless (jam only). In a battle every player gets this much. */
    public static volatile int duration = 60;
    public static volatile int beat = RapBeats.BOOM_BAP;
    public static volatile int fx = RapFx.CLEAN;
    /** Beat loudness against the voice, 0..1. */
    public static volatile float beatGain = 0.55f;
    public static volatile boolean record = true;
    /** I started the round (jam beat source / first in a battle). */
    public static volatile boolean host;
    public static volatile String lang = "ru";
    public static volatile long seed;
    public static volatile int manualPrompts;
    /** SystemClock.elapsedRealtime() when the round (after the countdown) starts on this phone. */
    public static volatile long startAt;
    public static volatile long stoppedAt;

    public static volatile float micLevel, beatLevel;

    public static RapJudge.Score myScore, theirScore;
    public static String recordingPath;
    public static final ArrayList<String> shownPrompts = new ArrayList<>();

    public interface Listener {
        /** Main thread; what: "state", "partner", "prompt", "score", "reaction", "record", "config". */
        void onRap(String what, Object arg);
    }

    private static final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();

    public static void addListener(Listener l) {
        listeners.add(l);
    }

    public static void removeListener(Listener l) {
        listeners.remove(l);
    }

    /** The other side opened the studio while the call screen was hidden: open it when the screen comes. */
    public static volatile boolean pendingOpen;

    private static void emit(String what, Object arg) {
        AndroidUtilities.runOnUIThread(() -> {
            if ("partner".equals(what) && "open".equals(arg) && org.telegram.ui.VoIPFragment.getInstance() == null) invite();
            for (Listener l : listeners) l.onRap(what, arg);
        });
    }

    /** One-tap invitation over any screen: "<name> opened Rap Lab · Open". */
    private static void invite() {
        pendingOpen = true;
        org.telegram.ui.ActionBar.BaseFragment f = org.telegram.ui.LaunchActivity.getSafeLastFragment();
        if (f == null || f.getParentActivity() == null) return;
        TLRPC.User u = org.telegram.messenger.MessagesController.getInstance(Math.max(0, account)).getUser(peer);
        String name = u == null ? "" : org.telegram.messenger.UserObject.getFirstName(u);
        final int acc = account;
        org.telegram.ui.Components.BulletinFactory.of(f).createSimpleBulletin(org.telegram.messenger.R.raw.info,
                LocaleController.formatString(org.telegram.messenger.R.string.AvraRapInvite, name),
                LocaleController.getString(org.telegram.messenger.R.string.AvraRapOpen),
                () -> org.telegram.ui.VoIPFragment.show(f.getParentActivity(), acc)).show();
    }

    /** Peer of the current private call, 0 when there is none. */
    public static long callPeer() {
        VoIPService s = VoIPService.getSharedInstance();
        if (s == null || s.groupCall != null || s.getUser() == null) return 0;
        return s.getUser().id;
    }

    public static int callAccount() {
        VoIPService s = VoIPService.getSharedInstance();
        return s == null ? UserConfig.selectedAccount : s.getAccount();
    }

    /** The studio was opened on this phone. */
    public static void open() {
        long p = callPeer();
        if (p == 0) return;
        if (peer != p || sid == null) {
            peer = p;
            account = callAccount();
            sid = Long.toString(Math.abs(new Random().nextLong()) % 1_000_000_000L, 36);
            partnerHere = false;
            state = IDLE;
        }
        String l = LocaleController.getInstance().getCurrentLocaleInfo() != null ? LocaleController.getInstance().getCurrentLocaleInfo().getLangCode() : "ru";
        lang = l != null && l.startsWith("en") ? "en" : "ru";
        send("t=hi l=" + lang);
        prepareSpeech();
    }

    public static void close() {
        if (sid != null) send("t=by");
        if (state == PLAYING || state == COUNTDOWN) stop(true);
    }

    // ---- control -------------------------------------------------------------------------------------

    public static boolean canStart() {
        return callPeer() != 0 && (state == IDLE || state == DONE);
    }

    /** Starts a round on both phones. */
    public static void start(int m, int dur, int b) {
        if (!canStart()) return;
        if (m == MODE_BATTLE && dur <= 0) dur = 60;
        mode = m;
        duration = dur;
        beat = b;
        seed = new Random().nextLong();
        host = true;
        send("t=go m=" + m + " d=" + dur + " b=" + b + " sd=" + seed + " l=" + lang);
        begin();
    }

    private static void begin() {
        manualPrompts = 0;
        shownPrompts.clear();
        myScore = theirScore = null;
        recordingPath = null;
        startAt = SystemClock.elapsedRealtime() + COUNTDOWN_MS;
        stoppedAt = 0;
        state = COUNTDOWN;
        recorder = record ? new RapRecorder() : null;
        lines.clear();
        sttActive = false;
        emit("state", null);
        AndroidUtilities.runOnUIThread(clock);
    }

    public static void stop(boolean tell) {
        if (state != PLAYING && state != COUNTDOWN) return;
        if (tell) send("t=st");
        finishRound();
    }

    public static void setBeat(int b) {
        beat = b;
        if (state == PLAYING || state == COUNTDOWN) send("t=bt b=" + b);
        emit("config", null);
    }

    public static void nextPrompt() {
        manualPrompts++;
        send("t=nx k=" + manualPrompts);
        emit("prompt", null);
    }

    public static void react(String emoji) {
        send("t=rc e=" + Base64.encodeToString(emoji.getBytes(StandardCharsets.UTF_8), Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING));
    }

    // ---- timeline ------------------------------------------------------------------------------------

    /** Seconds since the round started (negative during the countdown). */
    public static float elapsed() {
        long end = stoppedAt > 0 ? stoppedAt : SystemClock.elapsedRealtime();
        return (end - startAt) / 1000f;
    }

    public static float total() {
        if (duration <= 0) return 0;
        return mode == MODE_BATTLE ? duration * 2 : duration;
    }

    /** 0 = host's turn, 1 = guest's turn (battle); in a jam always 0. */
    public static int turn() {
        if (mode != MODE_BATTLE) return 0;
        return elapsed() < duration ? 0 : 1;
    }

    public static boolean myTurn() {
        if (mode != MODE_BATTLE) return true;
        return (turn() == 0) == host;
    }

    /** This phone streams the beat into the call. */
    private static boolean beatSource() {
        if (state != PLAYING) return false;
        if (mode == MODE_JAM) return host;
        return myTurn();
    }

    /** Seconds left in the current turn / round; -1 = endless. */
    public static float left() {
        if (duration <= 0) return -1;
        float e = elapsed();
        float end = mode == MODE_BATTLE ? (e < duration ? duration : duration * 2) : duration;
        return Math.max(0, end - e);
    }

    public static String prompt() {
        float e = Math.max(0, mode == MODE_BATTLE ? elapsed() % Math.max(1, duration) : elapsed());
        int n = (int) (e / RapWords.EVERY_SEC) + manualPrompts + (mode == MODE_BATTLE ? turn() * 100 : 0);
        return RapWords.prompt(seed, n, lang);
    }

    private static int lastTurn = -1;

    private static final Runnable clock = new Runnable() {
        @Override
        public void run() {
            if (state != COUNTDOWN && state != PLAYING) return;
            float e = elapsed();
            if (state == COUNTDOWN && e >= 0) {
                state = PLAYING;
                lastTurn = -1;
                startLocalBeat();
                emit("state", null);
            }
            if (state == PLAYING) {
                int t = turn();
                if (t != lastTurn) {
                    if (lastTurn >= 0) onTurnEnd();
                    lastTurn = t;
                    onTurnStart();
                    emit("state", null);
                }
                String p = prompt();
                if (shownPrompts.isEmpty() || !shownPrompts.get(shownPrompts.size() - 1).equals(p)) {
                    if (myTurn() || mode == MODE_JAM) shownPrompts.add(p);
                    emit("prompt", p);
                }
                if (total() > 0 && e >= total()) {
                    finishRound();
                    return;
                }
            }
            AndroidUtilities.runOnUIThread(this, 100);
        }
    };

    private static float turnStartSec;

    private static void onTurnStart() {
        turnStartSec = Math.max(0, elapsed());
        promptsAtTurnStart = shownPrompts.size();
        if (myTurn()) startStt();
    }

    private static int promptsAtTurnStart;

    private static void onTurnEnd() {
        if (sttActive) judgeAndSend();
    }

    private static void finishRound() {
        if (state == DONE) return;
        stoppedAt = SystemClock.elapsedRealtime();
        if (sttActive) judgeAndSend();
        state = DONE;
        stopLocalBeat();
        emit("state", null);
        RapRecorder r = recorder;
        recorder = null;
        if (r != null && r.seconds() > 2) {
            org.telegram.messenger.Utilities.globalQueue.postRunnable(() -> {
                File dir = new File(ApplicationLoader.applicationContext.getCacheDir(), "raplab");
                //noinspection ResultOfMethodCallIgnored
                dir.mkdirs();
                File f = new File(dir, "RapLab-" + new java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(new java.util.Date()) + ".m4a");
                boolean ok = r.encode(f);
                AndroidUtilities.runOnUIThread(() -> {
                    recordingPath = ok ? f.getAbsolutePath() : null;
                    emit("record", recordingPath);
                });
            });
        }
    }

    // ---- protocol ------------------------------------------------------------------------------------

    private static void send(String fields) {
        if (sid == null || peer == 0 || account < 0) return;
        String text = "🎤 Rap Lab\n" + TAG + " v=1 s=" + sid + " " + fields;
        final int acc = account;
        final long p = peer;
        AndroidUtilities.runOnUIThread(() -> ChessNet.sendRaw(acc, p, text, null));
    }

    public static boolean isProtocolText(String text) {
        return text != null && (text.startsWith("🎤 Rap Lab") || text.contains(TAG + " v="));
    }

    /** From AvraMute.intercept (any thread). */
    public static boolean onMessage(int acc, TLRPC.Message m) {
        if (m == null || m.message == null || m.peer_id == null || m.peer_id.user_id == 0 || !m.message.contains(TAG + " v=")) return false;
        if (m.out) return true;
        final long from = m.peer_id.user_id;
        final String text = m.message;
        final int id = m.id;
        final long ageMs = System.currentTimeMillis() - m.date * 1000L;
        AndroidUtilities.runOnUIThread(() -> {
            ArrayList<Integer> ids = new ArrayList<>(1);
            ids.add(id);
            ChessNet.deleteRemote(acc, ids);
            if (ageMs > 120_000) return; // old: the call is long over
            process(acc, from, text);
        });
        return true;
    }

    private static HashMap<String, String> fields(String text) {
        HashMap<String, String> f = new HashMap<>();
        int i = text.indexOf(TAG + " v=");
        for (String part : text.substring(i + TAG.length()).trim().split("\\s+")) {
            int eq = part.indexOf('=');
            if (eq > 0) f.put(part.substring(0, eq), part.substring(eq + 1));
        }
        return f;
    }

    private static int num(String s, int def) {
        try {
            return Integer.parseInt(s);
        } catch (Exception e) {
            return def;
        }
    }

    private static void process(int acc, long from, String text) {
        if (from != callPeer()) return;
        HashMap<String, String> f = fields(text);
        String t = f.get("t");
        String s = f.get("s");
        if (t == null || s == null) return;
        if ("hi".equals(t)) {
            account = acc;
            peer = from;
            if (sid == null || state == IDLE || state == DONE) sid = s;
            partnerHere = true;
            lang = f.get("l") != null ? f.get("l") : lang;
            send("t=yo");
            emit("partner", "open");
            return;
        }
        if ("yo".equals(t)) {
            partnerHere = true;
            emit("partner", null);
            return;
        }
        if ("by".equals(t)) {
            partnerHere = false;
            emit("partner", null);
            return;
        }
        if ("go".equals(t)) {
            account = acc;
            peer = from;
            sid = s;
            partnerHere = true;
            mode = num(f.get("m"), MODE_JAM);
            duration = num(f.get("d"), 60);
            beat = num(f.get("b"), 0);
            try {
                seed = Long.parseLong(f.get("sd"));
            } catch (Exception e) {
                seed = 1;
            }
            if (f.get("l") != null) lang = f.get("l");
            host = false;
            prepareSpeech();
            emit("partner", "open");
            begin();
            return;
        }
        if (!s.equals(sid)) return;
        switch (t) {
            case "st":
                stop(false);
                break;
            case "bt":
                beat = num(f.get("b"), beat);
                emit("config", null);
                break;
            case "nx":
                manualPrompts = Math.max(manualPrompts, num(f.get("k"), manualPrompts));
                emit("prompt", null);
                break;
            case "rc":
                try {
                    emit("reaction", new String(Base64.decode(f.get("e"), Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING), StandardCharsets.UTF_8));
                } catch (Exception ignore) {
                }
                break;
            case "sc":
                try {
                    String json = new String(Base64.decode(f.get("j"), Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING), StandardCharsets.UTF_8);
                    theirScore = RapJudge.Score.fromJson(new JSONObject(json));
                    emit("score", null);
                } catch (Exception e) {
                    FileLog.e(e);
                }
                break;
        }
    }

    // ---- speech to text --------------------------------------------------------------------------------

    private static Model model;
    private static String modelLang;
    private static volatile Recognizer recognizer;
    private static volatile boolean sttActive;
    private static final ArrayList<RapJudge.Line> lines = new ArrayList<>();
    private static final LinkedBlockingQueue<short[]> sttQueue = new LinkedBlockingQueue<>();
    private static Thread sttThread;
    private static final Object sttLock = new Object();
    public static volatile String liveText = "";

    public static File modelDir(String l) {
        return new File(new File(ApplicationLoader.applicationContext.getExternalFilesDir(null), "Vosk Models"), l);
    }

    public static boolean hasModel() {
        File d = modelDir(lang);
        String[] list = d.list();
        return list != null && list.length > 0;
    }

    private static void prepareSpeech() {
        if (!hasModel() || lang.equals(modelLang)) return;
        final String l = lang;
        org.telegram.messenger.Utilities.globalQueue.postRunnable(() -> {
            try {
                Model m = new Model(modelDir(l).getAbsolutePath());
                synchronized (RapEngine.class) {
                    model = m;
                    modelLang = l;
                }
            } catch (Throwable e) {
                FileLog.e(e);
            }
        });
    }

    private static void startStt() {
        synchronized (RapEngine.class) {
            if (model == null) {
                sttActive = true; // still judged (empty text) so the results card appears
                lines.clear();
                return;
            }
            try {
                Recognizer r = new Recognizer(model, 16000f);
                r.setWords(true);
                recognizer = r;
            } catch (Throwable e) {
                FileLog.e(e);
                recognizer = null;
            }
        }
        lines.clear();
        liveText = "";
        sttQueue.clear();
        sttActive = true;
        if (sttThread == null || !sttThread.isAlive()) {
            sttThread = new Thread(RapEngine::sttLoop, "RapLabStt");
            sttThread.start();
        }
    }

    private static void sttLoop() {
        while (true) {
            try {
                short[] chunk = sttQueue.poll(3, java.util.concurrent.TimeUnit.SECONDS);
                Recognizer r = recognizer;
                if (chunk == null) {
                    if (!sttActive) return;
                    continue;
                }
                synchronized (sttLock) {
                    if (r == null || r != recognizer) continue;
                    if (r.acceptWaveForm(chunk, chunk.length)) {
                        addResult(r.getResult());
                    } else {
                        String partial = new JSONObject(r.getPartialResult()).optString("partial");
                        liveText = lineText() + (partial.isEmpty() ? "" : (lines.isEmpty() ? "" : "\n") + partial);
                    }
                }
            } catch (Throwable e) {
                FileLog.e(e);
            }
        }
    }

    private static String lineText() {
        StringBuilder b = new StringBuilder();
        synchronized (lines) {
            for (RapJudge.Line l : lines) {
                if (b.length() > 0) b.append('\n');
                b.append(l.text());
            }
        }
        return b.toString();
    }

    private static void addResult(String json) {
        try {
            JSONObject o = new JSONObject(json);
            org.json.JSONArray words = o.optJSONArray("result");
            if (words == null || words.length() == 0) return;
            RapJudge.Line l = new RapJudge.Line();
            for (int i = 0; i < words.length(); i++) {
                JSONObject w = words.getJSONObject(i);
                l.words.add(new RapJudge.Word(w.optString("word"), (float) w.optDouble("start") + turnStartSec, (float) w.optDouble("end") + turnStartSec));
            }
            synchronized (lines) {
                lines.add(l);
            }
            liveText = lineText();
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    private static void judgeAndSend() {
        sttActive = false;
        synchronized (sttLock) {
            Recognizer r = recognizer;
            recognizer = null;
            if (r != null) {
                try {
                    addResult(r.getFinalResult());
                    r.close();
                } catch (Throwable e) {
                    FileLog.e(e);
                }
            }
        }
        ArrayList<RapJudge.Line> copy;
        synchronized (lines) {
            copy = new ArrayList<>(lines);
        }
        ArrayList<String> prompts = new ArrayList<>(shownPrompts.subList(Math.min(promptsAtTurnStart, shownPrompts.size()), shownPrompts.size()));
        float secs = mode == MODE_BATTLE ? duration : Math.max(1, elapsed());
        RapJudge.Score s = RapJudge.judge(copy, prompts, RapBeats.BPM[beat], secs);
        myScore = s;
        String b64 = Base64.encodeToString(s.toJson().toString().getBytes(StandardCharsets.UTF_8), Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
        send("t=sc j=" + b64);
        emit("score", null);
    }

    // ---- audio ---------------------------------------------------------------------------------------

    private static volatile RapRecorder recorder;
    private static final RapFx micFx = new RapFx();
    private static short[] micTmp = new short[0], playTmp = new short[0];
    private static double sourcePos;
    private static int sourceBeat = -1;

    /** Next beat sample for the mic mix at {@code rate} (48 kHz loop), advancing the source position. */
    private static float beatSample(short[] loop, double step) {
        int i = (int) sourcePos;
        if (i >= loop.length - 1) {
            sourcePos -= loop.length;
            i = Math.max(0, (int) sourcePos);
        }
        float f = (float) (sourcePos - i);
        float v = loop[i] + (loop[Math.min(loop.length - 1, i + 1)] - loop[i]) * f;
        sourcePos += step;
        return v;
    }

    /** Microphone capture thread (WebRtcAudioRecord), after the voice changer and the soundpad. */
    public static void onMic(ByteBuffer buf, int bytes, int rate, int channels) {
        int st = state;
        if (st != PLAYING || buf == null || bytes <= 0 || channels != 1) {
            if (st != PLAYING) micLevel = 0;
            return;
        }
        try {
            ByteBuffer d = buf.duplicate();
            d.clear();
            d.limit(Math.min(bytes, d.capacity()));
            java.nio.ShortBuffer sb = d.slice().order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
            int n = sb.remaining();
            if (micTmp.length < n) micTmp = new short[n];
            short[] s = micTmp;
            sb.get(s, 0, n);
            // speech recognition gets the dry voice at 16 kHz
            if (sttActive && recognizer != null) {
                int m = n * 16000 / rate;
                short[] c = new short[m];
                for (int i = 0; i < m; i++) c[i] = s[(int) ((long) i * rate / 16000)];
                sttQueue.offer(c);
            }
            micFx.process(s, n, rate, fx);
            double rms = 0;
            for (int i = 0; i < n; i++) rms += s[i] * (double) s[i];
            micLevel = (float) Math.min(1, Math.sqrt(rms / n) / 6000);
            if (beatSource()) {
                short[] loop = RapBeats.loop(beat);
                if (sourceBeat != beat) {
                    sourceBeat = beat; // switching on the fly: keep the position inside the bar
                    sourcePos = sourcePos % loop.length;
                }
                double step = (double) RapBeats.SR / rate;
                float g = beatGain * 0.9f;
                float peak = 0;
                for (int i = 0; i < n; i++) {
                    float b = beatSample(loop, step) * g;
                    peak = Math.max(peak, Math.abs(b));
                    s[i] = (short) Math.max(-32768, Math.min(32767, s[i] + b));
                }
                beatLevel = peak / 30000f;
            }
            RapRecorder r = recorder;
            if (r != null) r.addOut(s, n, rate);
            sb.position(0);
            sb.put(s, 0, n);
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }

    /** Call playout thread (WebRtcAudioTrack): what the other side sends. */
    public static void onPlayout(ByteBuffer buf, int bytes, int rate, int channels) {
        RapRecorder r = recorder;
        if (r == null || state != PLAYING || buf == null || bytes <= 0) return;
        try {
            ByteBuffer d = buf.duplicate();
            d.clear();
            d.limit(Math.min(bytes, d.capacity()));
            java.nio.ShortBuffer sb = d.slice().order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
            int total = sb.remaining();
            int frames = total / Math.max(1, channels);
            if (playTmp.length < total) playTmp = new short[total];
            sb.get(playTmp, 0, total);
            short[] mono = new short[frames];
            float peak = 0;
            for (int i = 0; i < frames; i++) {
                int v = 0;
                for (int c = 0; c < channels; c++) v += playTmp[i * channels + c];
                mono[i] = (short) (v / channels);
                peak = Math.max(peak, Math.abs(mono[i]));
            }
            if (!beatSource()) beatLevel = Math.min(1, peak / 20000f);
            r.addIn(mono, frames, rate);
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }

    // the beat the rapper hears himself: a separate track (not the call playout, so echo cancelling leaves
    // the beat in the microphone mix alone)
    private static volatile AudioTrack track;
    private static Thread trackThread;

    private static void startLocalBeat() {
        sourcePos = 0;
        sourceBeat = beat;
        stopLocalBeat();
        try {
            int sr = RapBeats.SR;
            int min = AudioTrack.getMinBufferSize(sr, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
            AudioAttributes aa = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();
            AudioFormat af = new AudioFormat.Builder().setSampleRate(sr).setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build();
            AudioTrack t = Build.VERSION.SDK_INT >= 23
                    ? new AudioTrack.Builder().setAudioAttributes(aa).setAudioFormat(af).setBufferSizeInBytes(Math.max(min, sr / 5)).build()
                    : new AudioTrack(aa, af, Math.max(min, sr / 5), AudioTrack.MODE_STREAM, 0);
            t.play();
            track = t;
            trackThread = new Thread(() -> {
                short[] out = new short[sr / 50];
                double pos = 0;
                int playing = -1;
                while (track == t) {
                    boolean on = beatSource();
                    short[] loop = RapBeats.loop(beat);
                    if (playing != beat) {
                        playing = beat;
                        pos = pos % loop.length;
                    }
                    float g = on ? beatGain : 0;
                    for (int i = 0; i < out.length; i++) {
                        out[i] = (short) (loop[(int) pos] * g);
                        pos += 1;
                        if (pos >= loop.length) pos -= loop.length;
                    }
                    t.write(out, 0, out.length);
                }
            }, "RapLabBeat");
            trackThread.start();
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }

    private static void stopLocalBeat() {
        AudioTrack t = track;
        track = null;
        if (t != null) {
            try {
                t.stop();
                t.release();
            } catch (Throwable ignore) {
            }
        }
    }

    /** The call ended: everything stops. */
    public static void onCallEnded() {
        if (state == PLAYING || state == COUNTDOWN) finishRound();
        partnerHere = false;
        sid = null;
        peer = 0;
        emit("partner", "closed");
    }
}
