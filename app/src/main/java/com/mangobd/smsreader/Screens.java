package com.mangobd.smsreader;

import android.content.Context;
import android.graphics.Color;
import android.widget.*;
import org.json.JSONArray;
import org.json.JSONObject;
import java.text.SimpleDateFormat;
import java.util.*;

/** Statistics and Notifications tabs, built from the saved history and activity log. */
final class Screens {
    private static TextView line(Context c, String s, int size) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(0xFFFFFFFF);
        int p = (int) (8 * c.getResources().getDisplayMetrics().density);
        t.setPadding(p, p, p, p);
        t.setBackgroundColor(0xE60E2330);
        LinearLayout.LayoutParams m = new LinearLayout.LayoutParams(-1, -2);
        m.topMargin = p;
        t.setLayoutParams(m);
        return t;
    }

    static void stats(Context c, LinearLayout box) {
        box.removeAllViews();
        JSONArray h = Seen.rows(c, "time >= ?", -1, String.valueOf(System.currentTimeMillis() - 31 * 86400000L));
        String[] names = {"আজ", "৭ দিন", "৩০ দিন"};
        int[] days = {0, 6, 29};
        for (int k = 0; k < 3; k++) {
            Calendar from = Calendar.getInstance();
            from.add(Calendar.DATE, -days[k]);
            from.set(Calendar.HOUR_OF_DAY, 0);
            from.set(Calendar.MINUTE, 0);
            from.set(Calendar.SECOND, 0);
            int all = 0, waiting = 0, failed = 0;
            double money = 0;
            for (int i = 0; i < h.length(); i++) {
                JSONObject o = h.optJSONObject(i);
                if (o == null || o.optString("sender").equalsIgnoreCase("TEST") || o.optLong("time") < from.getTimeInMillis()) continue;
                all++;
                money += o.optDouble("amount", 0);
                if (o.optString("status").equals("wait")) waiting++;
                if (o.optString("status").equals("failed")) failed++;
            }
            box.addView(line(c, names[k] + "\nমোট SMS: " + all + "    টাকা: ৳" + Math.round(money)
                    + "\nপাঠানো: " + (all - waiting - failed) + "    বাকি: " + waiting + "    ব্যর্থ: " + failed, 15));
        }
        box.addView(Premium.chart(c), new LinearLayout.LayoutParams(-1, (int) (180 * c.getResources().getDisplayMetrics().density)));
        box.addView(line(c, "হিসাব সব সেভ করা পেমেন্ট থেকে।", 12));
    }

    /** kind: 0 all, 1 success, 2 warning, 3 error */
    static void alerts(Context c, LinearLayout box, int kind) {
        box.removeAllViews();
        LinearLayout bar = new LinearLayout(c);
        String[] names = {"সব", "সফল", "সতর্কতা", "ত্রুটি", "সব মুছুন"};
        for (int i = 0; i < names.length; i++) {
            final int n = i;
            Button b = new Button(c);
            b.setText(names[i]);
            b.setTextSize(11);
            b.setOnClickListener(v -> {
                if (n == 4) Store.prefs(c).edit().remove("log").apply();
                alerts(c, box, n == 4 ? 0 : n);
            });
            bar.addView(b, new LinearLayout.LayoutParams(0, -2, 1));
        }
        box.addView(bar);
        int shown = 0;
        for (String s : Store.prefs(c).getString("log", "").split("\n(?=\\d\\d/\\d\\d )")) {
            if (s.trim().isEmpty()) continue;
            boolean error = s.contains("Error") || s.contains("Not sent") || s.contains("HTTP 4") || s.contains("ব্যর্থ") || s.contains("Rejected");
            boolean warn = !error && (s.contains("Duplicate") || s.contains("ভুল"));
            int type = error ? 3 : warn ? 2 : 1;
            if (kind != 0 && kind != type) continue;
            TextView t = line(c, (type == 3 ? "🔴 " : type == 2 ? "🟡 " : "🟢 ") + s.trim(), 13);
            t.setBackgroundColor(type == 3 ? 0xE65B1620 : type == 2 ? 0xE65A4310 : 0xE60F3D2E);
            box.addView(t);
            shown++;
        }
        if (shown == 0) box.addView(line(c, "কোনো নোটিফিকেশন নেই", 14));
    }
}
