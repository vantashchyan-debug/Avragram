package com.avragramm.music;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;

import androidx.core.app.NotificationManagerCompat;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.browser.Browser;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_account;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;

import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.telegram.messenger.LocaleController.getString;

/**
 * "Now playing", like Discord: the track playing on this phone in Spotify, YouTube Music, Yandex Music,
 * SoundCloud (and a few other players) or in Telegram's own player.
 *
 * <ul>
 *  <li>Reading: the system media sessions (MediaSessionManager), which needs notification access for
 *      {@link AvraMediaListener}. Title, artist and the playlist / queue name come from the player itself.</li>
 *  <li>Sharing: while music plays, the profile bio becomes "🎧 Title — Artist · Spotify · 📃 Playlist" (opt-in,
 *      per account; every Telegram app shows it, the old bio comes back when the music stops).</li>
 *  <li>Showing: Avragram reads that line in other people's bios — the chat header shows a running line with
 *      the track instead of "online" (a dot in the theme colour while they are online, grey with "last seen"
 *      otherwise), tapping it or the bio opens the track or the playlist in its service.</li>
 * </ul>
 */
public final class AvraMusic {

    private AvraMusic() {
    }

    public static final int SVC_OTHER = 0, SVC_SPOTIFY = 1, SVC_YTM = 2, SVC_YANDEX = 3, SVC_SOUNDCLOUD = 4, SVC_TELEGRAM = 5;
    /** Service names written into the bio (brand names, never translated). */
    public static final String[] SVC_NAMES = {"", "Spotify", "YouTube Music", "Yandex Music", "SoundCloud", "Telegram"};
    public static final String MARK = "🎧 ", PLAYLIST = "📃 ", SEP = " · ", DASH = " — ";

    /** Player packages that count as music (video players are ignored). */
    private static final String[][] PACKAGES = {
            {"com.spotify.music", "1"},
            {"com.google.android.apps.youtube.music", "2"},
            {"ru.yandex.music", "3"},
            {"com.yandex.music", "3"},
            {"com.soundcloud.android", "4"},
            {"com.apple.android.music", "0"},
            {"deezer.android.app", "0"},
            {"com.zvooq.openplay", "0"},
            {"com.uma.musicvk", "0"},
            {"com.vkontakte.android", "0"},
            {"com.boom.android", "0"},
            {"com.aspiro.tidal", "0"},
            {"com.amazon.mp3", "0"},
    };

    public static final class Track {
        public String title = "", artist = "", playlist = "";
        public int service = SVC_OTHER;
        /** Exact link when the player tells it (Spotify track id), else null. */
        public String url;
        public boolean playing;
        /** Package of the player (own tracks only). */
        public String pkg;

        public String line() {
            return TextUtils.isEmpty(artist) ? title : title + DASH + artist;
        }

        boolean same(Track o) {
            return o != null && o.playing == playing && TextUtils.equals(o.title, title) && TextUtils.equals(o.artist, artist)
                    && TextUtils.equals(o.playlist, playlist) && o.service == service;
        }
    }

    // ---- settings -------------------------------------------------------------------------------

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences("avra_music", 0);
    }

    /** Publish my track in the bio of this account. */
    public static boolean shareInBio(int account) {
        return prefs().getBoolean("bio_" + account, false);
    }

    public static void setShareInBio(int account, boolean on) {
        prefs().edit().putBoolean("bio_" + account, on).apply();
        if (on) {
            start();
            schedule(account, 500);
        } else {
            restoreBio(account);
        }
    }

    /** Show other people's music in the chat header and profile. */
    public static boolean showOthers() {
        return prefs().getBoolean("others", true);
    }

    public static void setShowOthers(boolean on) {
        prefs().edit().putBoolean("others", on).apply();
    }

    // ---- access ---------------------------------------------------------------------------------

    private static ComponentName component() {
        return new ComponentName(ApplicationLoader.applicationContext, AvraMediaListener.class);
    }

    public static boolean hasAccess() {
        try {
            return NotificationManagerCompat.getEnabledListenerPackages(ApplicationLoader.applicationContext)
                    .contains(ApplicationLoader.applicationContext.getPackageName());
        } catch (Throwable e) {
            return false;
        }
    }

    /** Opens the system screen where notification access is granted. */
    public static void requestAccess(Context ctx) {
        Intent i;
        if (Build.VERSION.SDK_INT >= 30) {
            i = new Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS);
            i.putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component().flattenToString());
        } else {
            i = new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS");
        }
        try {
            ctx.startActivity(i);
        } catch (Throwable e) {
            try {
                ctx.startActivity(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"));
            } catch (Throwable ignore) {
            }
        }
    }

    // ---- tracking -------------------------------------------------------------------------------

    public interface Listener {
        void onTrack(Track t);
    }

    private static final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();
    private static MediaSessionManager msm;
    private static MediaSessionManager.OnActiveSessionsChangedListener sessionsListener;
    private static final ArrayList<MediaController> controllers = new ArrayList<>();
    private static final ArrayList<MediaController.Callback> callbacks = new ArrayList<>();
    private static Track current;
    private static final Handler main = new Handler(Looper.getMainLooper());

    public static void addListener(Listener l) {
        listeners.add(l);
    }

    public static void removeListener(Listener l) {
        listeners.remove(l);
    }

    /** The track playing (or paused) on this phone right now, null when nothing. */
    public static Track current() {
        return current;
    }

    private static boolean anyShare() {
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (UserConfig.getInstance(a).isClientActivated() && shareInBio(a)) return true;
        }
        return false;
    }

    /** Main thread. Safe to call often; does nothing without notification access. */
    public static void start() {
        if (sessionsListener != null || !hasAccess()) return;
        try {
            msm = (MediaSessionManager) ApplicationLoader.applicationContext.getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (msm == null) return;
            sessionsListener = AvraMusic::onSessions;
            msm.addOnActiveSessionsChangedListener(sessionsListener, component(), main);
            onSessions(msm.getActiveSessions(component()));
        } catch (Throwable e) {
            FileLog.e(e);
            sessionsListener = null;
        }
    }

    public static void stop() {
        try {
            if (msm != null && sessionsListener != null) msm.removeOnActiveSessionsChangedListener(sessionsListener);
        } catch (Throwable ignore) {
        }
        sessionsListener = null;
        unregister();
    }

    private static void unregister() {
        for (int i = 0; i < controllers.size(); i++) {
            try {
                controllers.get(i).unregisterCallback(callbacks.get(i));
            } catch (Throwable ignore) {
            }
        }
        controllers.clear();
        callbacks.clear();
    }

    private static int serviceOf(String pkg) {
        if (pkg == null) return -1;
        if (pkg.equals(ApplicationLoader.applicationContext.getPackageName())) return SVC_TELEGRAM;
        for (String[] p : PACKAGES) if (p[0].equals(pkg)) return Integer.parseInt(p[1]);
        return -1;
    }

    private static void onSessions(List<MediaController> list) {
        unregister();
        if (list != null) {
            for (MediaController c : list) {
                if (serviceOf(c.getPackageName()) < 0) continue;
                MediaController.Callback cb = new MediaController.Callback() {
                    @Override
                    public void onPlaybackStateChanged(PlaybackState state) {
                        recompute();
                    }

                    @Override
                    public void onMetadataChanged(MediaMetadata metadata) {
                        recompute();
                    }

                    @Override
                    public void onQueueTitleChanged(CharSequence title) {
                        recompute();
                    }

                    @Override
                    public void onSessionDestroyed() {
                        recompute();
                    }
                };
                try {
                    c.registerCallback(cb, main);
                    controllers.add(c);
                    callbacks.add(cb);
                } catch (Throwable e) {
                    FileLog.e(e);
                }
            }
        }
        recompute();
    }

    private static String str(MediaMetadata m, String key) {
        CharSequence s = m == null ? null : m.getText(key);
        return s == null ? "" : s.toString().trim();
    }

    private static void recompute() {
        Track best = null;
        for (MediaController c : controllers) {
            Track t = fromController(c);
            if (t == null) continue;
            if (best == null || (t.playing && !best.playing)) best = t;
        }
        Track old = current;
        if (best == null ? old == null : best.same(old)) return;
        current = best;
        for (Listener l : listeners) l.onTrack(best);
        if (anyShare()) {
            for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
                if (UserConfig.getInstance(a).isClientActivated() && shareInBio(a)) {
                    // a skipped track or a short pause does not change the bio
                    schedule(a, best != null && best.playing ? 6000 : 45000);
                }
            }
        }
    }

    private static Track fromController(MediaController c) {
        int svc = serviceOf(c.getPackageName());
        if (svc < 0) return null;
        MediaMetadata m;
        PlaybackState st;
        try {
            m = c.getMetadata();
            st = c.getPlaybackState();
        } catch (Throwable e) {
            return null;
        }
        if (m == null) return null;
        if (svc == SVC_TELEGRAM) {
            // the in-app player also plays voice messages: only music counts
            MessageObject mo = org.telegram.messenger.MediaController.getInstance().getPlayingMessageObject();
            if (mo == null || !mo.isMusic()) return null;
        }
        Track t = new Track();
        t.service = svc;
        t.pkg = c.getPackageName();
        t.title = str(m, MediaMetadata.METADATA_KEY_TITLE);
        if (t.title.isEmpty()) t.title = str(m, MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
        t.artist = str(m, MediaMetadata.METADATA_KEY_ARTIST);
        if (t.artist.isEmpty()) t.artist = str(m, MediaMetadata.METADATA_KEY_ALBUM_ARTIST);
        if (t.artist.isEmpty()) t.artist = str(m, MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE);
        if (t.title.isEmpty()) return null;
        CharSequence q = null;
        try {
            q = c.getQueueTitle();
        } catch (Throwable ignore) {
        }
        t.playlist = q == null ? "" : q.toString().trim();
        if (t.playlist.equalsIgnoreCase(t.title) || t.playlist.equalsIgnoreCase(t.artist)) t.playlist = "";
        t.playing = st != null && (st.getState() == PlaybackState.STATE_PLAYING || st.getState() == PlaybackState.STATE_BUFFERING);
        String id = str(m, MediaMetadata.METADATA_KEY_MEDIA_ID);
        if (svc == SVC_SPOTIFY && id.startsWith("spotify:track:")) {
            t.url = "https://open.spotify.com/track/" + id.substring("spotify:track:".length());
        }
        return t;
    }

    // ---- the bio line ---------------------------------------------------------------------------

    /** "🎧 Title — Artist · Spotify · 📃 Playlist", shortened to fit {@code max} characters. */
    public static String compose(Track t, int max) {
        String base = MARK + t.line();
        String svc = SVC_NAMES[t.service];
        String withSvc = TextUtils.isEmpty(svc) ? base : base + SEP + svc;
        String full = TextUtils.isEmpty(t.playlist) ? withSvc : withSvc + SEP + PLAYLIST + t.playlist;
        if (full.length() <= max) return full;
        if (withSvc.length() <= max) return withSvc;
        if (base.length() <= max) return base;
        return base.substring(0, Math.max(MARK.length() + 1, max - 1)) + "…";
    }

    /** The track in someone's bio, or null when the bio is not a music line. */
    public static Track parse(String about) {
        if (about == null || !about.startsWith(MARK)) return null;
        String[] parts = about.substring(MARK.length()).split(SEP);
        if (parts.length == 0 || parts[0].trim().isEmpty()) return null;
        Track t = new Track();
        t.playing = true;
        String main = parts[0].trim();
        int d = main.indexOf(DASH);
        if (d > 0) {
            t.title = main.substring(0, d).trim();
            t.artist = main.substring(d + DASH.length()).trim();
        } else {
            t.title = main;
        }
        for (int i = 1; i < parts.length; i++) {
            String p = parts[i].trim();
            if (p.startsWith(PLAYLIST.trim())) {
                t.playlist = p.substring(PLAYLIST.trim().length()).trim();
                continue;
            }
            for (int s = 1; s < SVC_NAMES.length; s++) {
                if (SVC_NAMES[s].equalsIgnoreCase(p)) t.service = s;
            }
            if (p.equalsIgnoreCase("Яндекс Музыка")) t.service = SVC_YANDEX;
        }
        return t;
    }

    private static final long MIN_GAP_MS = 20_000;
    private static final long[] lastWrite = new long[UserConfig.MAX_ACCOUNT_COUNT];
    private static final Runnable[] pending = new Runnable[UserConfig.MAX_ACCOUNT_COUNT];

    private static void schedule(int account, long delay) {
        if (pending[account] != null) AndroidUtilities.cancelRunOnUIThread(pending[account]);
        long wait = Math.max(delay, lastWrite[account] + MIN_GAP_MS - System.currentTimeMillis());
        pending[account] = () -> {
            pending[account] = null;
            applyBio(account);
        };
        AndroidUtilities.runOnUIThread(pending[account], Math.max(0, wait));
    }

    private static String origKey(int account) {
        return "orig_" + account;
    }

    private static void applyBio(int account) {
        if (!UserConfig.getInstance(account).isClientActivated()) return;
        Track t = current;
        if (!shareInBio(account) || t == null || !t.playing) {
            restoreBio(account);
            return;
        }
        TLRPC.User self = UserConfig.getInstance(account).getCurrentUser();
        TLRPC.UserFull full = MessagesController.getInstance(account).getUserFull(UserConfig.getInstance(account).getClientUserId());
        if (full == null) {
            if (self != null) {
                MessagesController.getInstance(account).loadFullUser(self, 0, true, f -> {
                    if (f != null) AndroidUtilities.runOnUIThread(() -> applyBio(account), 300);
                });
            }
            return;
        }
        String now = full.about == null ? "" : full.about;
        if (!now.startsWith(MARK) && !prefs().contains(origKey(account))) {
            prefs().edit().putString(origKey(account), now).apply();
        }
        boolean premium = self != null && self.premium;
        String line = compose(t, premium ? 140 : 70);
        if (line.equals(now)) return;
        writeBio(account, line, full);
    }

    /** Puts the bio back as it was before the music (keeps it if the user changed it meanwhile). */
    public static void restoreBio(int account) {
        if (!prefs().contains(origKey(account))) return;
        String orig = prefs().getString(origKey(account), "");
        TLRPC.UserFull full = MessagesController.getInstance(account).getUserFull(UserConfig.getInstance(account).getClientUserId());
        if (full != null && full.about != null && !full.about.startsWith(MARK)) {
            prefs().edit().remove(origKey(account)).apply(); // changed by hand: leave it
            return;
        }
        writeBio(account, orig, full);
        prefs().edit().remove(origKey(account)).apply();
    }

    private static void writeBio(int account, String about, TLRPC.UserFull full) {
        lastWrite[account] = System.currentTimeMillis();
        TL_account.updateProfile req = new TL_account.updateProfile();
        req.about = about == null ? "" : about;
        req.flags |= 4;
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (error == null && response instanceof TLRPC.User) {
                TLRPC.UserFull f = full != null ? full : MessagesController.getInstance(account).getUserFull(((TLRPC.User) response).id);
                if (f != null) {
                    f.about = req.about;
                    NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.userInfoDidLoad, ((TLRPC.User) response).id, f);
                }
            } else if (error != null) {
                FileLog.e("AvraMusic bio: " + error.text);
                if (error.text != null && error.text.startsWith("FLOOD_WAIT_")) {
                    try {
                        int sec = Integer.parseInt(error.text.substring("FLOOD_WAIT_".length()));
                        lastWrite[account] = System.currentTimeMillis() + sec * 1000L;
                        schedule(account, sec * 1000L + 1000);
                    } catch (NumberFormatException ignore) {
                    }
                }
            }
        }), ConnectionsManager.RequestFlagFailOnServerErrors);
    }

    // ---- showing --------------------------------------------------------------------------------

    /** Track of another user taken from their bio (null when none or turned off). */
    public static Track of(int account, long userId) {
        if (!showOthers()) return null;
        TLRPC.UserFull f = MessagesController.getInstance(account).getUserFull(userId);
        return f == null ? null : parse(f.about);
    }

    /**
     * Chat header subtitle instead of "online" / "last seen": "🎵 ● Title — Artist" while online (dot in the
     * theme colour), "🎵 Title — Artist · last seen …" otherwise. Null when the user plays nothing.
     */
    public static CharSequence headerSubtitle(Track t, boolean online, CharSequence status) {
        if (t == null) return null;
        SpannableStringBuilder b = new SpannableStringBuilder("🎵 ");
        if (online) {
            int s = b.length();
            b.append("● ");
            b.setSpan(new ForegroundColorSpan(Theme.getColor(Theme.key_chat_status)), s, s + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            b.append(t.line());
        } else {
            b.append(t.line());
            if (!TextUtils.isEmpty(status)) b.append(SEP).append(status);
        }
        return b;
    }

    // ---- links ----------------------------------------------------------------------------------

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (Exception e) {
            return s;
        }
    }

    public static String trackUrl(Track t) {
        if (!TextUtils.isEmpty(t.url)) return t.url;
        return searchUrl(t.service, TextUtils.isEmpty(t.artist) ? t.title : t.artist + " " + t.title);
    }

    public static String playlistUrl(Track t) {
        return TextUtils.isEmpty(t.playlist) ? null : searchUrl(t.service, t.playlist);
    }

    private static String searchUrl(int service, String q) {
        switch (service) {
            case SVC_SPOTIFY:
                return "https://open.spotify.com/search/" + Uri.encode(q);
            case SVC_YANDEX:
                return "https://music.yandex.ru/search?text=" + enc(q);
            case SVC_SOUNDCLOUD:
                return "https://soundcloud.com/search?q=" + enc(q);
            case SVC_YTM:
            default:
                return "https://music.youtube.com/search?q=" + enc(q);
        }
    }

    /** Tap on a track: opens it (or asks: track / playlist). */
    public static void open(BaseFragment f, Track t) {
        if (f == null || f.getParentActivity() == null || t == null) return;
        String pl = playlistUrl(t);
        if (pl == null) {
            Browser.openUrl(f.getParentActivity(), trackUrl(t));
            return;
        }
        CharSequence[] items = {getString(R.string.AvraMusicOpenTrack) + ": " + t.line(), getString(R.string.AvraMusicOpenPlaylist) + ": " + t.playlist};
        new AlertDialog.Builder(f.getParentActivity())
                .setTitle(MARK + (t.service == SVC_OTHER ? getString(R.string.AvraMusic) : SVC_NAMES[t.service]))
                .setItems(items, (d, w) -> Browser.openUrl(f.getParentActivity(), w == 0 ? trackUrl(t) : pl))
                .show();
    }
}
