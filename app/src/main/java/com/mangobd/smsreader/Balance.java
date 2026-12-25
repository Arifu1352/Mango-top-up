package com.mangobd.smsreader;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Old balance + money received must equal the balance written in the SMS. Money is counted in paisa. */
final class Balance {
    private static final Pattern BAL = Pattern.compile("Balance\\D{0,12}?([0-9][0-9,]*(?:\\.[0-9]{1,2})?)", Pattern.CASE_INSENSITIVE);
    private static final Pattern AMOUNT = Pattern.compile("(?:Tk|BDT|৳)\\.?\\s*([0-9][0-9,]*(?:\\.[0-9]{1,2})?)", Pattern.CASE_INSENSITIVE);

    static long paisa(String s) { return Math.round(Double.parseDouble(s.replace(",", "").trim()) * 100); }
    static String name(String sender) { return "bal_" + sender.trim().toLowerCase(Locale.US); }

    static void set(Context c, String sender, String taka) {
        String n = name(sender);
        if (taka.trim().isEmpty()) Store.prefs(c).edit().remove(n).remove(n + "_time").commit();
        else Store.prefs(c).edit().putLong(n, paisa(taka)).putLong(n + "_time", System.currentTimeMillis()).commit();
    }

    static String get(Context c, String sender) {
        long v = Store.prefs(c).getLong(name(sender), -1);
        return v < 0 ? "" : String.format(Locale.US, "%.2f", v / 100.0);
    }

    /** Returns null when fine (or no starting balance was given), otherwise what is wrong. */
    static String check(Context c, String sender, String body, long time) {
        synchronized (Store.class) {
            String n = name(sender);
            long old = Store.prefs(c).getLong(n, -1);
            if (old < 0) return null;
            boolean incoming = body.toLowerCase(Locale.US).contains("received");
            Matcher b = BAL.matcher(body), a = AMOUNT.matcher(body);
            if (!b.find()) return incoming ? "SMS-এ ব্যালেন্স লেখা নেই" : null;
            long now = paisa(b.group(1));
            if (incoming) {
                if (!a.find()) return "টাকার অঙ্ক পাওয়া যায়নি";
                long expected = old + paisa(a.group(1));
                if (expected != now) return String.format(Locale.US, "ব্যালেন্স মেলেনি: হওয়ার কথা ৳%.2f, SMS-এ ৳%.2f", expected / 100.0, now / 100.0);
            }
            Store.prefs(c).edit().putLong(n, now).putLong(n + "_time", time).commit();
            return null;
        }
    }

    /** A mismatched SMS waits here until the owner decides. */
    static void hold(Context c, JSONObject sms, String why) {
        synchronized (Store.class) {
            try {
                if (Store.prefs(c).getString("dropped", "").contains("|" + sms.optString("body").hashCode() + "|")) return;
                JSONArray h = Store.array(c, "held");
                for (int i = 0; i < h.length(); i++) if (h.getJSONObject(i).optString("body").equals(sms.optString("body"))) return;
                h.put(sms.put("why", why));
                Store.prefs(c).edit().putString("held", h.toString()).commit();
                Notify.warn(c, sms.optString("sender"), why);
            } catch (Exception e) { Store.log(c, "Error: " + e.getMessage()); }
        }
    }

    /** send = the owner checked the wallet app and the money is really there. */
    static void decide(Context c, String body, boolean send) {
        synchronized (Store.class) {
            try {
                JSONArray h = Store.array(c, "held");
                for (int i = 0; i < h.length(); i++) {
                    JSONObject o = h.getJSONObject(i);
                    if (!o.optString("body").equals(body)) continue;
                    h.remove(i);
                    Store.prefs(c).edit().putString("held", h.toString()).commit();
                    if (!send) Store.prefs(c).edit().putString("dropped", Store.prefs(c).getString("dropped", "") + "|" + body.hashCode() + "|").commit();
                    if (send) {
                        Matcher b = BAL.matcher(body);
                        if (b.find()) set(c, o.optString("sender"), b.group(1));
                        o.remove("why");
                        Store.add(c, o);
                        SendJob.schedule(c);
                    }
                    return;
                }
            } catch (Exception e) { Store.log(c, "Error: " + e.getMessage()); }
        }
    }
}
