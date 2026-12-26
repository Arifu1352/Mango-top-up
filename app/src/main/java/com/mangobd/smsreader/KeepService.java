package com.mangobd.smsreader;

import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

/** Foreground service: keeps the reader alive and holds the status notice. */
public class KeepService extends Service {
    private android.net.ConnectivityManager.NetworkCallback back;

    /** Send what is waiting the moment the internet returns, without waiting for the retry delay. */
    @Override public void onCreate() {
        if (Build.VERSION.SDK_INT < 24) return;
        back = new android.net.ConnectivityManager.NetworkCallback() {
            @Override public void onAvailable(android.net.Network network) {
                if (Store.queue(KeepService.this).length() > 0) SendJob.schedule(KeepService.this);
            }
        };
        ((android.net.ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE)).registerDefaultNetworkCallback(back);
    }

    @Override public void onDestroy() {
        if (back != null) ((android.net.ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE)).unregisterNetworkCallback(back);
    }

    /** Closing the app from Recent apps must not end the watching. */
    @Override public void onTaskRemoved(Intent root) { Notify.show(getApplicationContext()); }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        try {
            if (Build.VERSION.SDK_INT >= 34) startForeground(1, Notify.status(this), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            else startForeground(1, Notify.status(this));
        } catch (Exception e) {
            Store.log(this, "Service: " + e.getMessage());
            stopSelf();
        }
        return START_STICKY;
    }
    @Override public IBinder onBind(Intent intent) { return null; }
}
