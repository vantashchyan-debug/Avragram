package com.avragramm;

import com.exteragram.messenger.ExteraConfig;
import com.exteragram.messenger.speech.VoiceRecognitionController;
import com.exteragram.messenger.speech.ui.RecognitionModelDialogs;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.TranscribeButton;

import java.util.List;

import static org.telegram.messenger.LocaleController.getString;

/**
 * Speech to text for voice messages and round videos.
 * <ul>
 *  <li>The button next to the waveform is shown only until the first voice message is played in this app
 *      session; after that it disappears everywhere (an opened transcription keeps its button to close it).</li>
 *  <li>Long press on a voice message → "Speech to text" always works.</li>
 *  <li>Without Telegram Premium or free trials it uses exteraGram's offline recognition (Vosk): the first time
 *      the model for the app language is offered for download.</li>
 * </ul>
 */
public final class AvraTranscribe {

    private AvraTranscribe() {
    }

    private static volatile boolean voicePlayed;

    private static boolean isVoice(MessageObject m) {
        return m != null && m.messageOwner != null && (m.isVoice() || m.isRoundVideo());
    }

    public static boolean isOpen(MessageObject m) {
        return m != null && m.messageOwner != null && m.messageOwner.voiceTranscriptionOpen;
    }

    /** Called by ChatMessageCell when it decides whether to draw the button. */
    public static boolean buttonVisible(MessageObject m) {
        return !voicePlayed || isOpen(m);
    }

    /** Playback started; true the first time a voice message / round video is played (then cells are refreshed). */
    public static boolean onPlay(MessageObject m) {
        if (voicePlayed || !isVoice(m)) return false;
        voicePlayed = true;
        return true;
    }

    public static boolean menuAvailable(MessageObject m) {
        if (!isVoice(m) || !m.isSent() || m.isQuickReply()) return false;
        return m.messageOwner.media == null || m.messageOwner.media.ttl_seconds == 0;
    }

    private static boolean hasRoute(MessageObject m) {
        return UserConfig.getInstance(m.currentAccount).isPremium()
                || VoiceRecognitionController.isCustomRecognitionEnabled()
                || TranscribeButton.canTranscribeTrial(m);
    }

    public static void fromMenu(ChatActivity f, MessageObject m) {
        if (!menuAvailable(m)) return;
        if (isOpen(m)) {
            TranscribeButton.avraTranscribe(m, false, null);
            return;
        }
        if (hasRoute(m)) {
            start(f, m);
            return;
        }
        // no Premium and no free tries left: offline recognition with the app language's model
        String lang = LocaleController.getInstance().getCurrentLocaleInfo() != null
                ? LocaleController.getInstance().getCurrentLocaleInfo().getLangCode() : "en";
        if (lang == null) lang = "en";
        int dash = lang.indexOf('_') >= 0 ? lang.indexOf('_') : lang.indexOf('-');
        if (dash > 0) lang = lang.substring(0, dash);
        VoiceRecognitionController c = VoiceRecognitionController.getInstance();
        VoiceRecognitionController.RecognitionModel model = find(c.listDownloadedModels("vosk"), lang);
        final String finalLang = lang;
        if (model != null) {
            ExteraConfig.setRecognitionLanguage(lang);
            start(f, m);
            return;
        }
        model = find(c.listAvailableModels("vosk"), lang);
        if (model == null) {
            lang = "en";
            model = find(c.listAvailableModels("vosk"), lang);
        }
        if (model == null) {
            BulletinFactory.of(f).createErrorBulletin(getString(R.string.AvraTranscribeUnavailable)).show();
            return;
        }
        final String useLang = model.getLanguage();
        RecognitionModelDialogs.showDownloadDialog(f, useLang, model, () -> {
            ExteraConfig.setRecognitionLanguage(useLang);
            start(f, m);
        });
    }

    /** The waveform button was tapped: with no way to transcribe, offer the offline model instead (true = handled). */
    public static boolean interceptTap(MessageObject m) {
        if (!isVoice(m) || hasRoute(m)) return false;
        org.telegram.ui.ActionBar.BaseFragment f = org.telegram.ui.LaunchActivity.getSafeLastFragment();
        if (!(f instanceof ChatActivity)) return false;
        fromMenu((ChatActivity) f, m);
        return true;
    }

    private static VoiceRecognitionController.RecognitionModel find(List<VoiceRecognitionController.RecognitionModel> list, String lang) {
        if (list == null) return null;
        for (VoiceRecognitionController.RecognitionModel x : list) {
            if (lang.equals(x.getLanguage())) return x;
        }
        return null;
    }

    private static void start(ChatActivity f, MessageObject m) {
        BulletinFactory.of(f).createSimpleBulletin(R.raw.info, getString(R.string.AvraTranscribing)).show();
        TranscribeButton.avraTranscribe(m, true, null);
    }
}
