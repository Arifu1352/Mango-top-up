package com.mangobd.smsreader;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Settings, the unsent queue and a short log, all kept on this phone. */
final class Store {
    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("mango", Context.MODE_PRIVATE); }

    static synchronized void add(Context c, JSONObject sms) {
        remember(c, sms);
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
    private static final Pattern AMOUNT = Pattern.compile("(?:Tk|BDT|৳)\\s*([0-9][0-9,]*(?:\\.[0-9]{1,2})?)", Pattern.CASE_INSENSITIVE);
    private static final Pattern TRXID = Pattern.compile("(?:Trx\\s?ID|Txn\\s?ID|Transaction\\s?ID)\\s*[:#]?\\s*([A-Za-z0-9]{6,20})", Pattern.CASE_INSENSITIVE);

    /** Keeps the last 300 payment SMS for the list and the totals. */
    private static void remember(Context c, JSONObject sms) {
        try {
            String id = String.valueOf(System.nanoTime()), body = sms.optString("body");
            sms.put("id", id);
            Matcher a = AMOUNT.matcher(body), t = TRXID.matcher(body);
            // only money that came in is counted, not payments or cash outs
            boolean incoming = body.toLowerCase(Locale.US).contains("received");
            JSONObject item = new JSONObject().put("id", id).put("time", System.currentTimeMillis())
                    .put("sender", sms.optString("sender")).put("status", "wait")
                    .put("trx", t.find() ? t.group(1) : "")
                    .put("amount", incoming && a.find() ? Double.parseDouble(a.group(1).replace(",", "")) : 0);
            JSONArray old = history(c), next = new JSONArray().put(item);
            for (int i = 0; i < old.length() && i < 299; i++) next.put(old.get(i));
            prefs(c).edit().putString("history", next.toString()).commit();
        } catch (Exception e) { log(c, "Error: " + e.getMessage()); }
    }
    static synchronized JSONArray history(Context c) {
        try { return new JSONArray(prefs(c).getString("history", "[]")); } catch (Exception e) { return new JSONArray(); }
    }
    static synchronized void mark(Context c, String id, String status) {
        try {
            JSONArray h = history(c);
            for (int i = 0; i < h.length(); i++) {
                JSONObject o = h.getJSONObject(i);
                if (o.optString("id").equals(id)) o.put("status", status);
            }
            prefs(c).edit().putString("history", h.toString()).commit();
        } catch (Exception e) { log(c, "Error: " + e.getMessage()); }
    }
    /** {number of SMS, money received} from one sender today. */
    static double[] todayFrom(Context c, String sender) {
        double[] out = new double[2];
        JSONArray h = history(c);
        String day = today();
        SimpleDateFormat f = new SimpleDateFormat("yyyyMMdd", Locale.US);
        for (int i = 0; i < h.length(); i++) {
            JSONObject o = h.optJSONObject(i);
            if (o != null && o.optString("sender").equalsIgnoreCase(sender) && f.format(new Date(o.optLong("time"))).equals(day)) {
                out[0]++;
                out[1] += o.optDouble("amount", 0);
            }
        }
        return out;
    }

    static String today() { return new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date()); }
    /** Counts one sent SMS for the dashboard. */
    static synchronized void countSent(Context c, boolean approved) {
        SharedPreferences p = prefs(c);
        int day = today().equals(p.getString("day", "")) ? p.getInt("daySent", 0) : 0;
        p.edit().putString("day", today()).putInt("daySent", day + 1)
                .putInt("sent", p.getInt("sent", 0) + 1)
                .putInt("approved", p.getInt("approved", 0) + (approved ? 1 : 0)).apply();
    }
    static int sentToday(Context c) { return today().equals(prefs(c).getString("day", "")) ? prefs(c).getInt("daySent", 0) : 0; }

    static synchronized void log(Context c, String line) {
        String time = new SimpleDateFormat("dd/MM HH:mm", Locale.US).format(new Date());
        String all = time + "  " + line + "\n" + prefs(c).getString("log", "");
        prefs(c).edit().putString("log", all.length() > 3000 ? all.substring(0, 3000) : all).commit();
    }
}
