package com.mangobd.smsreader;

import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

/** Foreground service: keeps the reader alive and holds the status notice. */
public class KeepService extends Service {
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
