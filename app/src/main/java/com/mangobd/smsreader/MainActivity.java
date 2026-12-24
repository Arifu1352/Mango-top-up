package com.mangobd.smsreader;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import org.json.JSONObject;

public class MainActivity extends Activity {
    private static final int BG = Color.parseColor("#0B1228"), CARD = Color.parseColor("#151F3D"),
            ORANGE = Color.parseColor("#FF8A00"), GOLD = Color.parseColor("#FFC83D"),
            GREEN = Color.parseColor("#22C55E"), RED = Color.parseColor("#EF4444"), GREY = Color.parseColor("#94A3B8");

    private TextView state, today, total, approved, waiting, log;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable refresh = new Runnable() {
        public void run() { show(); handler.postDelayed(this, 2000); }
    };

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().setStatusBarColor(BG);
        LinearLayout page = column();
        page.setPadding(dp(14), dp(16), dp(14), dp(24));

        ImageView logo = new ImageView(this);
        logo.setImageResource(R.mipmap.ic_launcher);
        page.addView(logo, new LinearLayout.LayoutParams(dp(72), dp(72)));
        page.addView(text("MANGO BD", 24, GOLD, true));
        page.addView(text("SMS Reader ড্যাশবোর্ড", 14, GREY, false));

        state = text("", 16, Color.WHITE, true);
        state.setGravity(Gravity.CENTER);
        state.setPadding(dp(14), dp(18), dp(14), dp(18));
        page.addView(state, spaced());

        LinearLayout first = row(), second = row();
        today = stat(first, "আজ পাঠানো");
        total = stat(first, "মোট পাঠানো");
        approved = stat(second, "অটো অ্যাপ্রুভ");
        waiting = stat(second, "অপেক্ষায়");
        page.addView(first, spaced());
        page.addView(second, spaced());

        LinearLayout setup = card("সেটিংস");
        EditText url = field(setup, "আপনার সাইটের ঠিকানা (your-site.com)", Store.prefs(this).getString("url", ""));
        EditText key = field(setup, "Reader Key (mk_...)", Store.prefs(this).getString("key", ""));
        key.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        setup.addView(button("সেভ ও সংযোগ পরীক্ষা", ORANGE, () -> {
            url.setText(fullUrl(url.getText().toString()));
            Store.prefs(this).edit().putString("url", url.getText().toString()).putString("key", key.getText().toString().trim()).apply();
            toast("পরীক্ষা হচ্ছে...");
            new Thread(() -> {
                String result = SendJob.test(this);
                Store.log(this, result);
                runOnUiThread(() -> { toast(result); show(); });
            }).start();
        }), spaced());
        setup.addView(button("টেস্ট SMS পাঠান", Color.parseColor("#7C3AED"), () -> {
            try {
                String trx = "TEST" + System.currentTimeMillis() % 100000000L;
                Store.add(this, new JSONObject().put("sender", "TEST").put("body", "Test message from Mango SMS Reader. TrxID " + trx));
                SendJob.schedule(this);
                toast("টেস্ট SMS জমা হলো। ইন্টারনেট থাকলে এখনই যাবে।");
                show();
            } catch (Exception e) { toast("Error: " + e.getMessage()); }
        }), spaced());
        setup.addView(button("বাকি SMS আবার পাঠান", Color.parseColor("#2563EB"), () -> { SendJob.schedule(this); toast("পাঠানো হচ্ছে..."); }), spaced());
        setup.addView(button("পারমিশন / অ্যাপ সেটিংস খুলুন", Color.parseColor("#475569"), () ->
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())))), spaced());
        page.addView(setup, spaced());

        LinearLayout history = card("সাম্প্রতিক কার্যক্রম");
        log = text("", 12, Color.parseColor("#CBD5E1"), false);
        history.addView(log);
        page.addView(history, spaced());

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);
        scroll.setFillViewport(true);
        scroll.addView(page);
        setContentView(scroll);

        java.util.List<String> ask = new java.util.ArrayList<>();
        if (!allowed()) ask.add(Manifest.permission.RECEIVE_SMS);
        if (android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            ask.add(Manifest.permission.POST_NOTIFICATIONS);
        if (!ask.isEmpty()) requestPermissions(ask.toArray(new String[0]), 1);
    }

    /** Lets the owner type only the site name. */
    private static String fullUrl(String typed) {
        String u = typed.trim();
        if (u.isEmpty()) return u;
        u = u.replaceFirst("^(?i)https?://", "").replaceAll("/+$", "");
        if (!u.endsWith(".php")) u += "/api/sms.php";
        return "https://" + u;
    }

    private boolean allowed() { return checkSelfPermission(Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED; }

    private void show() {
        boolean ready = !Store.prefs(this).getString("url", "").isEmpty() && !Store.prefs(this).getString("key", "").isEmpty();
        if (!allowed()) { state.setText("● SMS পারমিশন বন্ধ"); state.setBackground(shape(RED)); }
        else if (!ready) { state.setText("● নিচে URL ও Key দিন"); state.setBackground(shape(Color.parseColor("#B45309"))); }
        else { state.setText("● অ্যাপ চালু, SMS এর অপেক্ষায়"); state.setBackground(shape(Color.parseColor("#15803D"))); }
        today.setText(String.valueOf(Store.sentToday(this)));
        total.setText(String.valueOf(Store.prefs(this).getInt("sent", 0)));
        approved.setText(String.valueOf(Store.prefs(this).getInt("approved", 0)));
        waiting.setText(String.valueOf(Store.queue(this).length()));
        String lines = Store.prefs(this).getString("log", "");
        log.setText(lines.isEmpty() ? "এখনো কিছু নেই।" : lines);
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }
    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    private GradientDrawable shape(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(16));
        return d;
    }
    private LinearLayout column() { LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); return l; }
    private LinearLayout row() { return new LinearLayout(this); }
    private LinearLayout.LayoutParams spaced() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(10);
        return p;
    }
    private TextView text(String s, int size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }
    private LinearLayout card(String title) {
        LinearLayout c = column();
        c.setBackground(shape(CARD));
        c.setPadding(dp(14), dp(14), dp(14), dp(14));
        c.addView(text(title, 15, GOLD, true));
        return c;
    }
    private TextView stat(LinearLayout row, String label) {
        LinearLayout c = column();
        c.setBackground(shape(CARD));
        c.setGravity(Gravity.CENTER);
        c.setPadding(dp(8), dp(14), dp(8), dp(14));
        TextView number = text("0", 28, label.equals("অটো অ্যাপ্রুভ") ? GREEN : ORANGE, true);
        number.setGravity(Gravity.CENTER);
        TextView name = text(label, 12, GREY, false);
        name.setGravity(Gravity.CENTER);
        c.addView(number);
        c.addView(name);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1);
        p.setMargins(dp(4), 0, dp(4), 0);
        row.addView(c, p);
        return number;
    }
    private EditText field(LinearLayout box, String hint, String value) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setHintTextColor(GREY);
        e.setTextColor(Color.WHITE);
        e.setText(value);
        e.setSingleLine(true);
        box.addView(e, spaced());
        return e;
    }
    private Button button(String label, int color, Runnable action) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setBackground(shape(color));
        b.setOnClickListener(v -> action.run());
        return b;
    }

    @Override protected void onResume() { super.onResume(); if (Store.queue(this).length() > 0) SendJob.schedule(this); Notify.show(this); refresh.run(); }
    @Override public void onRequestPermissionsResult(int code, String[] names, int[] results) { Notify.show(this); }
    @Override protected void onPause() { super.onPause(); handler.removeCallbacks(refresh); }
}
