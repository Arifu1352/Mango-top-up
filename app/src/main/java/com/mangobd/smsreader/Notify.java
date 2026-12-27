package com.mangobd.smsreader;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/** The status-bar notice that says the reader is on. Also puts it back after a phone restart. */
public class Notify extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        if ("repost".equals(intent.getAction())) ((NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE)).notify(1, status(context));
        else if (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction()) || Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())) show(context);
    }

    /** Rings once when an SMS cannot be sent; null clears it. */
    static void alert(Context c, String problem) {
        if (problem != null && !Store.prefs(c).getBoolean("nErr", true)) return;
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (problem == null) { nm.cancel(2); return; }
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel("alert", "পাঠাতে সমস্যা", NotificationManager.IMPORTANCE_HIGH));
            b = new Notification.Builder(c, "alert");
        } else {
            b = new Notification.Builder(c).setDefaults(Notification.DEFAULT_SOUND);
        }
        PendingIntent open = PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        nm.notify(2, pretty(c, b, 0xFFEF4444, problem).setSmallIcon(android.R.drawable.stat_notify_error)
                .setContentTitle("পেমেন্ট SMS পাঠানো যায়নি")
                .setContentText(problem)
                .setContentIntent(open)
                .setOnlyAlertOnce(true)
                .build());
    }

    static void warn(Context c, String sender, String why) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel("warn", "প্রতারণার সতর্কতা", NotificationManager.IMPORTANCE_HIGH));
            b = new Notification.Builder(c, "warn");
        } else {
            b = new Notification.Builder(c).setDefaults(Notification.DEFAULT_SOUND);
        }
        PendingIntent open = PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        nm.notify(3, pretty(c, b, 0xFFF59E0B, why).setSmallIcon(android.R.drawable.stat_sys_warning)
                .setContentTitle("সাবধান: " + sender).setContentText(why)
                .setContentIntent(open).setAutoCancel(true).build());
    }

    /** Same look for every notice: logo, colour and the full text when opened. */
    private static Notification.Builder pretty(Context c, Notification.Builder b, int color, String text) {
        return b.setColor(color).setLargeIcon(android.graphics.BitmapFactory.decodeResource(c.getResources(), R.mipmap.ic_launcher))
                .setStyle(new Notification.BigTextStyle().bigText(text));
    }

    static void fresh(Context c, String sender) {
        if (!Store.prefs(c).getBoolean("nNew", true)) return;
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel("new", "নতুন পেমেন্ট SMS", NotificationManager.IMPORTANCE_DEFAULT));
            b = new Notification.Builder(c, "new");
        } else {
            b = new Notification.Builder(c).setDefaults(Notification.DEFAULT_SOUND);
        }
        PendingIntent open = PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        nm.notify(4, b.setSmallIcon(android.R.drawable.stat_notify_chat).setContentTitle(sender.startsWith("আজ ") ? "দিনের হিসাব" : "নতুন পেমেন্ট SMS").setContentText(sender)
                .setContentIntent(open).setAutoCancel(true).build());
    }

    static void show(Context c) {
        SendJob.watch(c);
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        Intent service = new Intent(c, KeepService.class);
        if (c.checkSelfPermission(android.Manifest.permission.RECEIVE_SMS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            c.stopService(service);
            nm.cancel(1);
            return;
        }
        try {
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(service);
            else c.startService(service);
        } catch (Exception e) {
            nm.notify(1, status(c)); // Android sometimes refuses a start from the background
        }
    }

    /** Colour-changing lamp and wallet badges in the always-on notice. */
    private static Notification lamp(Context c, Notification n) {
        if (Build.VERSION.SDK_INT < 24) return n;
        int waiting = Store.queue(c).length();
        String line = waiting == 0 ? "পেমেন্ট SMS এর অপেক্ষায়" : waiting + " টি SMS পাঠানো বাকি";
        android.widget.RemoteViews small = new android.widget.RemoteViews(c.getPackageName(), R.layout.note_small);
        android.widget.RemoteViews big = new android.widget.RemoteViews(c.getPackageName(), R.layout.note_big);
        small.setTextViewText(R.id.note_text, line);
        big.setTextViewText(R.id.note_text, line);
        big.setTextViewText(R.id.note_total, "আজ পর্যন্ত সেভ করা SMS: " + Store.history(c).length());
        return Notification.Builder.recoverBuilder(c, n).setStyle(new Notification.DecoratedCustomViewStyle())
                .setLargeIcon((android.graphics.Bitmap) null).setCustomContentView(small).setCustomBigContentView(big).build();
    }

    static Notification status(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel("status", "অ্যাপের অবস্থা", NotificationManager.IMPORTANCE_LOW));
            b = new Notification.Builder(c, "status");
        } else {
            b = new Notification.Builder(c);
        }
        int waiting = Store.queue(c).length();
        PendingIntent open = PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        return lamp(c, pretty(c, b, 0xFFFF8A00, waiting == 0 ? "পেমেন্ট SMS এর অপেক্ষায়" : waiting + " টি SMS পাঠানো বাকি").setSmallIcon(android.R.drawable.stat_notify_chat)
                .setContentTitle("Arif SMS Reader চালু আছে")
                .setContentText(waiting == 0 ? "পেমেন্ট SMS এর অপেক্ষায়" : waiting + " টি SMS পাঠানো বাকি")
                .setContentIntent(open)
                // Android 14 lets this notice be swiped away, so it is put back
                .setDeleteIntent(PendingIntent.getBroadcast(c, 1, new Intent(c, Notify.class).setAction("repost"), PendingIntent.FLAG_IMMUTABLE))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .build());
    }
}
