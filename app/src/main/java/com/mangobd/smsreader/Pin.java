package com.mangobd.smsreader;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.widget.*;

/** Full-screen number pad. done gets the PIN; returning null closes the pad, a message keeps it open. */
final class Pin {
    interface Done { String entered(String pin); }

    static Dialog show(Activity a, String title, boolean cancelable, Done done) {
        float d = a.getResources().getDisplayMetrics().density;
        Dialog box = new Dialog(a, android.R.style.Theme_Material_NoActionBar);
        LinearLayout page = new LinearLayout(a);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setGravity(Gravity.CENTER);
        page.setBackground(Theme.background(a));
        TextView head = label(a, title, 20), dots = label(a, "○ ○ ○ ○ ○ ○", 28), note = label(a, "৪ থেকে ৬ সংখ্যা, তারপর ✓", 14);
        dots.setTextColor(0xFF0B4FE0);
        page.addView(head); page.addView(dots); page.addView(note);
        StringBuilder pin = new StringBuilder();
        GridLayout pad = new GridLayout(a);
        pad.setColumnCount(3);
        for (String k : new String[]{"1", "2", "3", "4", "5", "6", "7", "8", "9", "⌫", "0", "✓"}) {
            TextView key = label(a, k, 26);
            GradientDrawable round = new GradientDrawable();
            round.setShape(GradientDrawable.OVAL);
            round.setColor(k.equals("✓") ? 0xFF12A150 : 0xFF0B4FE0);
            round.setStroke((int) d, 0xFF0B4FE0);
            key.setBackground(round);
            key.setTextColor(0xFFFFFFFF);
            key.setOnClickListener(v -> {
                if (k.equals("⌫")) { if (pin.length() > 0) pin.setLength(pin.length() - 1); }
                else if (!k.equals("✓")) { if (pin.length() < 6) pin.append(k); }
                else if (pin.length() < 4) note.setText("কমপক্ষে ৪ সংখ্যা দিন");
                else {
                    String problem = done.entered(pin.toString());
                    if (problem == null) { box.dismiss(); return; }
                    note.setText(problem);
                    pin.setLength(0);
                }
                StringBuilder s = new StringBuilder();
                for (int i = 0; i < 6; i++) s.append(i < pin.length() ? "● " : "○ ");
                dots.setText(s.toString().trim());
            });
            GridLayout.LayoutParams p = new GridLayout.LayoutParams();
            p.width = p.height = (int) (72 * d);
            p.setMargins((int) (10 * d), (int) (10 * d), (int) (10 * d), (int) (10 * d));
            pad.addView(key, p);
        }
        page.addView(pad, new LinearLayout.LayoutParams(-2, -2));
        box.setContentView(page);
        box.setCancelable(cancelable);
        box.show();
        return box;
    }

    private static TextView label(Activity a, String s, int size) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(0xFFFFFFFF);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, 12, 0, 12);
        return t;
    }
}
