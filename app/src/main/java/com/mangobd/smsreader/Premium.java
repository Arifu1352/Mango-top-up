package com.mangobd.smsreader;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import org.json.JSONArray;
import org.json.JSONObject;
import java.text.SimpleDateFormat;
import java.util.*;

/** 7-day income bars, TrxID search and a CSV report, all from the saved history. */
final class Premium {
    private static String day(long t, String form) { return new SimpleDateFormat(form, Locale.US).format(new Date(t)); }
    private static boolean real(JSONObject o) { return o != null && !o.optString("sender").equalsIgnoreCase("TEST"); }

    static View chart(Context c) {
        final float d = c.getResources().getDisplayMetrics().density;
        return new View(c) {
            @Override protected void onDraw(Canvas canvas) {
                double[] sum = new double[7];
                String[] key = new String[7], label = new String[7];
                for (int i = 0; i < 7; i++) {
                    Calendar k = Calendar.getInstance();
                    k.add(Calendar.DATE, i - 6);
                    key[i] = day(k.getTimeInMillis(), "yyyyMMdd");
                    label[i] = day(k.getTimeInMillis(), "dd/MM");
                }
                JSONArray h = Seen.rows(c, "time >= ?", -1, String.valueOf(System.currentTimeMillis() - 8 * 86400000L));
                for (int i = 0; i < h.length(); i++) {
                    JSONObject o = h.optJSONObject(i);
                    if (!real(o)) continue;
                    for (int n = 0; n < 7; n++) if (key[n].equals(day(o.optLong("time"), "yyyyMMdd"))) sum[n] += o.optDouble("amount", 0);
                }
                double top = 1;
                for (double v : sum) top = Math.max(top, v);
                Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
                p.setTextAlign(Paint.Align.CENTER);
                p.setTextSize(11 * d);
                float w = getWidth() / 7f, base = getHeight() - 18 * d;
                for (int i = 0; i < 7; i++) {
                    float mid = w * i + w / 2, up = base - (float) (sum[i] / top) * (base - 18 * d);
                    p.setColor(i == 6 ? 0xFFFFC83D : 0xFF00A884);
                    canvas.drawRoundRect(mid - w / 4, Math.min(up, base - 3 * d), mid + w / 4, base, 4 * d, 4 * d, p);
                    p.setColor(0xFFFFFFFF);
                    canvas.drawText("৳" + Math.round(sum[i]), mid, up - 5 * d, p);
                    canvas.drawText(label[i], mid, getHeight() - 4 * d, p);
                }
                postInvalidateDelayed(5000);
            }
        };
    }

    static String find(Context c, String trx) {
        JSONArray h = Seen.rows(c, "trx = ?", 1, trx.toUpperCase(Locale.US));
        for (int i = 0; i < h.length(); i++) {
            JSONObject o = h.optJSONObject(i);
            if (real(o) && !trx.isEmpty() && o.optString("trx").equalsIgnoreCase(trx))
                return "✓ এই ফোনে পাওয়া গেছে\n" + o.optString("sender") + "  ৳" + o.optDouble("amount", 0) + "\n" + day(o.optLong("time"), "dd/MM hh:mm a")
                        + "\nঅর্ডার দেওয়ার আগে দেখুন, এই TrxID আগে ব্যবহার হয়েছে কিনা।";
        }
        return "✕ পাওয়া যায়নি। ওয়ালেট অ্যাপে মিলিয়ে দেখুন।";
    }

    /** One order, one payment: checks the amount and whether this TrxID was already spent, then marks it. */
    static synchronized String use(Context c, String trx, String price) {
        double want;
        try { want = Double.parseDouble(price.trim()); } catch (Exception e) { return "অর্ডারের টাকার অঙ্ক লিখুন"; }
        if (want <= 0) return "অর্ডারের টাকার অঙ্ক লিখুন";
        JSONArray h = Seen.rows(c, "trx = ?", 1, trx.toUpperCase(Locale.US));
        for (int i = 0; i < h.length(); i++) {
            JSONObject o = h.optJSONObject(i);
            if (!real(o) || !o.optString("trx").equalsIgnoreCase(trx)) continue;
            String key = "|" + trx.toUpperCase(Locale.US) + "|", used = Store.prefs(c).getString("used", "|");
            if (used.contains(key)) return "⛔ এই TrxID আগেই ব্যবহার হয়েছে! অর্ডার দেবেন না।";
            double got = o.optDouble("amount", 0);
            if (got < want) return "✕ টাকা কম: এসেছে ৳" + got + ", দরকার ৳" + want;
            Store.prefs(c).edit().putString("used", used + key.substring(1)).commit();
            return "✓ ঠিক আছে: ৳" + got + " এসেছে। অর্ডার দিন। TrxID ব্যবহৃত হিসেবে রাখা হলো।"
                    + (got > want ? "\nবেশি এসেছে ৳" + (got - want) : "");
        }
        return "✕ পাওয়া যায়নি। অর্ডার দেবেন না, ওয়ালেট অ্যাপে মিলিয়ে দেখুন।";
    }

    static String report(Context c) {
        StringBuilder s = new StringBuilder("time,sender,amount,trxid,status\n");
        // a shared text cannot be very large, so the report carries the latest 2000
        JSONArray h = Seen.rows(c, null, 2000);
        for (int i = 0; i < h.length(); i++) {
            JSONObject o = h.optJSONObject(i);
            if (!real(o)) continue;
            // names and IDs come from SMS text, so strip what a spreadsheet would read as a formula or a new column
            String from = o.optString("sender").replaceAll("[,\\r\\n=+@]", " ");
            s.append(day(o.optLong("time"), "yyyy-MM-dd HH:mm")).append(',').append(from).append(',').append(o.optDouble("amount", 0))
                    .append(',').append(o.optString("trx")).append(',').append(o.optString("status")).append('\n');
        }
        return s.toString();
    }
}
