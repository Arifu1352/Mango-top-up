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
        bumpCount(c, "captured");
        JSONArray q = queue(c);
        q.put(sms);
        prefs(c).edit().putString("queue", q.toString()).commit();
    }
    static synchronized boolean addIfNew(Context c, JSONObject sms, String trx) {
        if (!trx.isEmpty() && hasTrx(c, trx)) { bumpCount(c, "dup"); return false; }
        add(c, sms);
        Notify.fresh(c, sms.optString("sender"));
        return true;
    }
    static synchronized JSONArray array(Context c, String name) {
        try { return new JSONArray(prefs(c).getString(name, "[]")); } catch (Exception e) { return new JSONArray(); }
    }
    /** A rejected SMS goes to the back of the queue, and after 5 tries to the failed list, so others are not stuck. */
    static synchronized boolean reject(Context c, String reason) {
        try {
            JSONArray q = queue(c);
            JSONObject o = q.getJSONObject(0);
            q.remove(0);
            o.put("tries", o.optInt("tries") + 1).put("error", reason);
            boolean gaveUp = o.getInt("tries") >= 5;
            SharedPreferences.Editor e = prefs(c).edit();
            if (gaveUp) e.putString("failedList", array(c, "failedList").put(o).toString());
            else q.put(o);
            e.putString("queue", q.toString()).commit();
            return gaveUp;
        } catch (Exception e) { log(c, "Error: " + e.getMessage()); return false; }
    }
    static synchronized void retryFailed(Context c) {
        try {
            JSONArray q = queue(c), f = array(c, "failedList");
            for (int i = 0; i < f.length(); i++) {
                JSONObject o = f.getJSONObject(i);
                o.remove("tries");
                q.put(o);
                mark(c, o.optString("id"), "wait");
            }
            prefs(c).edit().putString("queue", q.toString()).remove("failedList").commit();
        } catch (Exception e) { log(c, "Error: " + e.getMessage()); }
    }
    static synchronized String deviceId(Context c) {
        String id = prefs(c).getString("deviceId", "");
        if (id.isEmpty()) prefs(c).edit().putString("deviceId", id = java.util.UUID.randomUUID().toString()).commit();
        return id;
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

    /** Keeps the last 2000 payment SMS for the list and the totals. */
    private static void remember(Context c, JSONObject sms) {
        try {
            String id = String.valueOf(System.nanoTime()), body = sms.optString("body");
            sms.put("id", id);
            Matcher a = AMOUNT.matcher(body), t = TRXID.matcher(body);
            // only money that came in is counted, not payments or cash outs
            String low = body.toLowerCase(Locale.US);
            boolean incoming = low.contains("received") || low.contains("credited") || low.contains("cash in") || low.contains("add money") || low.contains("deposit");
            JSONObject item = new JSONObject().put("id", id).put("time", sms.optLong("smsTime", System.currentTimeMillis()))
                    .put("sender", sms.optString("sender")).put("status", "wait")
                    .put("trx", t.find() ? t.group(1) : "B" + Integer.toHexString(body.hashCode()))
                    .put("amount", incoming && a.find() ? Double.parseDouble(a.group(1).replace(",", "")) : 0);
            JSONArray old = history(c), next = new JSONArray().put(item);
            for (int i = 0; i < old.length() && i < 1999; i++) next.put(old.get(i));
            prefs(c).edit().putString("history", next.toString()).commit();
            Seen.add(c, item);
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
            Seen.mark(c, id, status);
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

    static synchronized void bumpCount(Context c, String name) {
        prefs(c).edit().putInt(name, prefs(c).getInt(name, 0) + 1).apply();
    }
    /** Remembers what the last talk with the server looked like. */
    static void status(Context c, String server, String api, boolean synced) {
        SharedPreferences.Editor e = prefs(c).edit().putString("server", server).putString("api", api);
        if (synced) e.putLong("lastSync", System.currentTimeMillis());
        e.apply();
    }
    static boolean hasTrx(Context c, String trx) {
        if (Seen.has(c, trx)) return true;
        JSONArray h = history(c);
        for (int i = 0; i < h.length(); i++) {
            JSONObject o = h.optJSONObject(i);
            if (o != null && o.optString("trx").equalsIgnoreCase(trx)) return true;
        }
        return false;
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

    /** The last 100 talks with the server. */
    static synchronized void apiLog(Context c, String what, int code, long start, String result) {
        try {
            JSONArray old = array(c, "apiLog"), next = new JSONArray();
            next.put(new SimpleDateFormat("dd/MM HH:mm:ss", Locale.US).format(new Date()) + "  " + what + "  HTTP " + code
                    + "  " + (System.currentTimeMillis() - start) + "ms\n" + (result.length() > 120 ? result.substring(0, 120) : result));
            for (int i = 0; i < old.length() && i < 99; i++) next.put(old.get(i));
            prefs(c).edit().putString("apiLog", next.toString()).apply();
        } catch (Exception e) { log(c, "Error: " + e.getMessage()); }
    }

    static synchronized void log(Context c, String line) {
        String time = new SimpleDateFormat("dd/MM HH:mm", Locale.US).format(new Date());
        String all = time + "  " + line + "\n" + prefs(c).getString("log", "");
        prefs(c).edit().putString("log", all.length() > 3000 ? all.substring(0, 3000) : all).commit();
    }
}
