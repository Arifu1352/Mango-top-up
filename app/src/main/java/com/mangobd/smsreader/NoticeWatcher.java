package com.mangobd.smsreader;

import android.app.Notification;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

/** Optional: warns about scam notifications. Nothing is sent to the server. */
public class NoticeWatcher extends NotificationListenerService {
    @Override public void onNotificationPosted(StatusBarNotification n) {
        String from = n.getPackageName();
        // our own notices and the SMS apps (already checked by SmsReceiver) are skipped
        if (from.equals(getPackageName()) || from.equals(android.provider.Telephony.Sms.getDefaultSmsPackage(this))) return;
        CharSequence title = n.getNotification().extras.getCharSequence(Notification.EXTRA_TITLE);
        CharSequence text = n.getNotification().extras.getCharSequence(Notification.EXTRA_TEXT);
        if (text == null) return;
        String body = title + " " + text;
        String why = Guard.check(this, from, body, true);
        if (why.contains("OTP/PIN") || why.contains("প্রতারণার") || why.contains("লিংক")) Guard.record(this, from, body, why);
    }
}
