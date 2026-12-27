package com.mangobd.smsreader;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONObject;
import java.util.Calendar;

/** Rule-based housekeeping, run every 15 minutes. It never approves or releases a held payment by itself. */
final class AutoManager {
    static void run(Context c) {
        SharedPreferences p = Store.prefs(c);
        long now = System.currentTimeMillis();

        // try rejected SMS again, at most once in 6 hours
        if (Store.array(c, "failedList").length() > 0 && now - p.getLong("autoRetry", 0) > 6 * 3600000L) {
            p.edit().putLong("autoRetry", now).apply();
            Store.retryFailed(c);
            SendJob.schedule(c);
            Store.log(c, "অটো ম্যানেজার: ব্যর্থ SMS আবার পাঠানো হচ্ছে");
        }

        // tell the owner when something has been waiting for over 30 minutes, at most once an hour
        JSONObject first = Store.queue(c).optJSONObject(0);
        if (first != null && now - first.optLong("smsTime", now) > 30 * 60000L && now - p.getLong("autoWarn", 0) > 3600000L) {
            p.edit().putLong("autoWarn", now).apply();
            Notify.alert(c, Store.queue(c).length() + " টি SMS অনেকক্ষণ ধরে আটকে আছে। ইন্টারনেট ও সেটিংস দেখুন।");
        }

        // one summary each night after 10 pm
        Calendar k = Calendar.getInstance();
        if (k.get(Calendar.HOUR_OF_DAY) >= 22 && !Store.today().equals(p.getString("autoDay", ""))) {
            p.edit().putString("autoDay", Store.today()).apply();
            int count = 0;
            double money = 0;
            for (String sender : new String[]{"bKash", "NAGAD", "16216", "upay"}) {
                double[] t = Store.todayFrom(c, sender);
                count += (int) t[0];
                money += t[1];
            }
            Notify.fresh(c, "আজ " + count + " টি পেমেন্ট, মোট ৳" + Math.round(money));
        }
    }
}
