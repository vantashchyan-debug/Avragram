package com.avragramm.music;

import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;

/**
 * Exists only so that Android lets Avragram read the active media sessions (MediaSessionManager.getActiveSessions
 * needs an enabled notification listener). Notifications themselves are never read or stored.
 */
public class AvraMediaListener extends NotificationListenerService {

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        ApplicationLoader.postInitApplication();
        AndroidUtilities.runOnUIThread(AvraMusic::start);
    }

    @Override
    public void onListenerDisconnected() {
        super.onListenerDisconnected();
        AndroidUtilities.runOnUIThread(AvraMusic::stop);
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
    }
}
