package com.mangobd.smsreader;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Settings, the unsent queue and a short log, all kept on this phone. */
final class Store {
    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("mango", Context.MODE_PRIVATE); }

    static synchronized void add(Context c, JSONObject sms) {
        JSONArray q = queue(c);
        q.put(sms);
        prefs(c).edit().putString("queue", q.toString()).commit();
    }
    static synchronized JSONArray queue(Context c) {
        try { return new JSONArray(prefs(c).getString("queue", "[]")); } catch (Exception e) { return new JSONArray(); }
    }
    static synchronized void removeFirst(Context c) {
        JSONArray q = queue(c);
        if (q.length() > 0) q.remove(0);
        prefs(c).edit().putString("queue", q.toString()).commit();
    }
    static synchronized void log(Context c, String line) {
        String time = new SimpleDateFormat("dd/MM HH:mm", Locale.US).format(new Date());
        String all = time + "  " + line + "\n" + prefs(c).getString("log", "");
        prefs(c).edit().putString("log", all.length() > 3000 ? all.substring(0, 3000) : all).commit();
    }
}
