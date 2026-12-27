package com.mangobd.smsreader;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.PowerManager;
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
import org.json.JSONArray;
import org.json.JSONObject;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class MainActivity extends Activity {
    private static int BG = Color.parseColor("#06121A"), CARD = Color.parseColor("#E60E2330"),
            ORANGE = Color.parseColor("#00A884"), GOLD = Color.parseColor("#3DF5C4"),
            GREEN = Color.parseColor("#22C55E"), RED = Color.parseColor("#EF4444"), GREY = Color.parseColor("#94A3B8"), INK = Color.WHITE;

    private TextView state, total, sent, failed, approved, fake, spam, server, device, perms, log;
    private final java.util.LinkedHashMap<String, TextView> methodText = new java.util.LinkedHashMap<>();
    private final Button[] tabs = new Button[5];
    private final LinearLayout[] pages = new LinearLayout[5];
    private LinearLayout list;
    private String shownHistory, shownAlerts, query = "", only = "";
    private long since, until = Long.MAX_VALUE;
    private LinearLayout alerts;
    private boolean unlocked, asking, loggedIn;
    private android.app.Dialog login;
    private EditText blockField;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable refresh = new Runnable() {
        public void run() { show(); handler.postDelayed(this, 2000); }
    };

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        boolean night = Store.prefs(this).getBoolean("night", false);
        BG = Color.parseColor(night ? "#000000" : "#06121A");
        CARD = Color.parseColor(night ? "#F2101010" : "#E60E2330");
        getWindow().setStatusBarColor(BG);
        LinearLayout page = column();
        page.setPadding(dp(14), dp(16), dp(14), dp(24));

        LinearLayout header = row();
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(14), dp(14), dp(14), dp(14));
        GradientDrawable gold = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{Color.parseColor("#00664F"), Color.parseColor("#0E2330")});
        gold.setCornerRadius(dp(20));
        gold.setStroke(dp(1), GOLD);
        header.setBackground(gold);
        ImageView logo = new ImageView(this);
        if (Theme.custom(this)) logo.setImageBitmap(Theme.photo(this)); else logo.setImageResource(R.mipmap.ic_launcher);
        logo.setScaleType(ImageView.ScaleType.CENTER_CROP);
        header.addView(logo, new LinearLayout.LayoutParams(dp(56), dp(56)));
        LinearLayout names = column();
        names.setPadding(dp(12), 0, 0, 0);
        names.addView(text("ARIF SMS READER", 20, Color.WHITE, true));
        names.addView(text("পেমেন্ট SMS নজরদারি", 13, Color.parseColor("#DCE6FF"), false));
        header.addView(names, new LinearLayout.LayoutParams(0, -2, 1));
        TextView menu = text("☰", 30, Color.WHITE, true);
        menu.setPadding(dp(12), dp(4), dp(4), dp(4));
        menu.setOnClickListener(v -> {
            android.widget.PopupMenu m = new android.widget.PopupMenu(this, v);
            final java.util.List<Runnable> go = new java.util.ArrayList<>();
            String[] tabNames = {"হোম", "SMS ইতিহাস", "হিসাব ও চার্ট", "নোটিফিকেশন", "সেটিংস"};
            int[] tabPages = {0, 1, 3, 4, 2};
            for (int i = 0; i < 5; i++) { final int n = tabPages[i]; m.getMenu().add(0, go.size(), go.size(), tabNames[i]); go.add(() -> open(n)); }
            // every card on the home and settings pages becomes a menu entry by its own title
            for (int n : new int[]{0, 2}) for (int i = 0; i < pages[n].getChildCount(); i++) {
                android.view.View card = pages[n].getChildAt(i);
                if (!(card instanceof LinearLayout) || ((LinearLayout) card).getChildCount() == 0) continue;
                android.view.View first = ((LinearLayout) card).getChildAt(0);
                if (!(first instanceof TextView) || first instanceof Button) continue;
                m.getMenu().add(0, go.size(), go.size(), ((TextView) first).getText());
                final int page_ = n;
                go.add(() -> {
                    open(page_);
                    ScrollView sv = (ScrollView) pages[page_].getParent().getParent();
                    sv.post(() -> sv.smoothScrollTo(0, pages[page_].getTop() + card.getTop()));
                });
            }
            m.getMenu().add(0, go.size(), go.size(), "বন্ধ করুন");
            go.add(this::finish);
            coloredMenu(m.getMenu(), go);
        });
        menu.setVisibility(android.view.View.GONE); // menu removed at the owner's request
        page.addView(header);

        LinearLayout bar = row();
        String[] titles = {"হোম", "ইতিহাস", "সেটিংস", "হিসাব", "নোটিশ"};
        for (int i : new int[]{0, 1, 3, 4, 2}) {
            final int n = i;
            tabs[i] = button(titles[i], CARD, () -> open(n));
            pages[i] = column();
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1);
            p.setMargins(dp(2), 0, dp(2), 0);
            tabs[i].setTextSize(11);
            tabs[i].setPadding(0, 0, 0, 0);
            bar.addView(tabs[i], p);
        }
        for (LinearLayout p : pages) page.addView(p);

        state = text("", 16, Color.WHITE, true);
        state.setGravity(Gravity.CENTER);
        state.setPadding(dp(14), dp(18), dp(14), dp(18));
        pages[0].addView(new RadarView(this), new LinearLayout.LayoutParams(-1, dp(210)));
        pages[0].addView(state, spaced());

        LinearLayout first = row(), second = row(), third = row();
        total = stat(first, "মোট SMS");
        sent = stat(first, "সফল");
        failed = stat(second, "ব্যর্থ / বাকি");
        approved = stat(second, "অটো অ্যাপ্রুভ");
        fake = stat(third, "ফেক সন্দেহ");
        spam = stat(third, "স্প্যাম / অন্যান্য");
        pages[0].addView(first, spaced());
        pages[0].addView(second, spaced());
        pages[0].addView(third, spaced());

        LinearLayout connection = card("সংযোগ");
        server = text("", 14, INK, false);
        connection.addView(server);
        pages[0].addView(connection, spaced());

        LinearLayout methods = card("আজ কোথা থেকে এলো");
        addGateway(methods, "বিকাশ", "bKash", "#E2136E");
        addGateway(methods, "নগদ", "NAGAD", "#EC1C24");
        addGateway(methods, "রকেট", "16216", "#8C3494");
        addGateway(methods, "উপায়", "upay", "#B7791F");
        java.util.List<String> mine = new java.util.ArrayList<>();
        for (String one : Store.prefs(this).getString("white", "").split(",")) {
            String id = one.trim();
            if (id.isEmpty() || SmsReceiver.isBuiltIn(id)) continue;
            mine.add(id.toLowerCase(Locale.US));
            addGateway(methods, id, id, "#0F766E");
        }
        // not trusted until the owner confirms the Sender ID seen on a real SMS
        for (String name : new String[]{"CellFin", "tap", "SureCash", "mCash", "OKWallet"}) {
            if (mine.contains(name.toLowerCase(Locale.US))) continue;
            Button add = button("＋ " + name + " যোগ করুন", Color.parseColor("#475569"), () -> askGateway(name));
            methods.addView(add, spaced());
        }
        methods.addView(button("＋ অন্য গেটওয়ে যোগ করুন", ORANGE, () -> askGateway("")), spaced());
        pages[0].addView(methods, spaced());

        LinearLayout week = card("📊 ৭ দিনের আয়");
        week.addView(Premium.chart(this), new LinearLayout.LayoutParams(-1, dp(170)));
        week.addView(button("রিপোর্ট শেয়ার করুন (CSV)", Color.parseColor("#2563EB"), () ->
                startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, Premium.report(this)), "রিপোর্ট"))), spaced());
        pages[0].addView(week, spaced());

        LinearLayout check = card("🔍 TrxID যাচাই");
        EditText wanted = field(check, "গ্রাহকের TrxID লিখুন", "");
        TextView answer = text("", 14, INK, false);
        check.addView(button("খুঁজুন", ORANGE, () -> answer.setText(Premium.find(this, wanted.getText().toString().trim()))), spaced());
        EditText price = field(check, "অর্ডারের টাকা (৳)", "");
        price.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        check.addView(button("মিলিয়ে অর্ডার নিশ্চিত করুন", Color.parseColor("#B45309"), () -> answer.setText(Premium.use(this, wanted.getText().toString().trim(), price.getText().toString()))), spaced());
        check.addView(answer, spaced());
        pages[0].addView(check, spaced());

        LinearLayout phone = card("ডিভাইস");
        device = text("", 14, INK, false);
        phone.addView(device);
        pages[0].addView(phone, spaced());

        EditText search = field(pages[1], "SMS খুঁজুন (প্রেরক, TrxID)", "");
        search.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence a, int b, int c, int d) { }
            public void onTextChanged(CharSequence a, int b, int c, int d) { query = a.toString().trim().toLowerCase(Locale.US); shownHistory = null; showList(); }
            public void afterTextChanged(android.text.Editable e) { }
        });
        LinearLayout states = row(), dates = row();
        String[][] pick = {{"সব", ""}, {"Sent", "sent"}, {"Pending", "wait"}, {"Failed", "failed"}};
        for (String[] one : pick) states.addView(button(one[0], Color.parseColor("#1B6BFF"), () -> { only = one[1]; shownHistory = null; showList(); }), new LinearLayout.LayoutParams(0, -2, 1));
        dates.addView(button("সব দিন", Color.parseColor("#475569"), () -> range(0, Long.MAX_VALUE)), new LinearLayout.LayoutParams(0, -2, 1));
        dates.addView(button("আজ", Color.parseColor("#475569"), () -> day(java.util.Calendar.getInstance())), new LinearLayout.LayoutParams(0, -2, 1));
        dates.addView(button("তারিখ বাছুন", Color.parseColor("#475569"), () -> {
            java.util.Calendar now = java.util.Calendar.getInstance();
            new android.app.DatePickerDialog(this, (v, y, m, d) -> { java.util.Calendar k = java.util.Calendar.getInstance(); k.set(y, m, d); day(k); },
                    now.get(java.util.Calendar.YEAR), now.get(java.util.Calendar.MONTH), now.get(java.util.Calendar.DATE)).show();
        }), new LinearLayout.LayoutParams(0, -2, 1));
        pages[1].addView(states, spaced());
        pages[1].addView(dates, spaced());
        alerts = column();
        pages[1].addView(alerts);
        list = column();
        pages[1].addView(list);

        LinearLayout setup = card("সেটিংস");
        EditText url = field(setup, "আপনার সাইটের ঠিকানা (your-site.com)", Store.prefs(this).getString("url", ""));
        EditText key = field(setup, "Reader Key (mk_...)", Secret.load(this));
        key.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        setup.addView(button("সেভ ও সংযোগ পরীক্ষা", ORANGE, () -> {
            url.setText(fullUrl(url.getText().toString()));
            Store.prefs(this).edit().putString("url", url.getText().toString()).apply();
            Secret.save(this, key.getText().toString().trim());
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
                Store.add(this, new JSONObject().put("sender", "TEST").put("body", "Test message from Arif SMS Reader. TrxID " + trx));
                SendJob.schedule(this);
                toast("টেস্ট SMS জমা হলো। ইন্টারনেট থাকলে এখনই যাবে।");
                show();
            } catch (Exception e) { toast("Error: " + e.getMessage()); }
        }), spaced());
        setup.addView(button("বাকি SMS আবার পাঠান", Color.parseColor("#2563EB"), () -> { SendJob.schedule(this); toast("পাঠানো হচ্ছে..."); }), spaced());
        setup.addView(button("পারমিশন / অ্যাপ সেটিংস খুলুন", Color.parseColor("#475569"), () ->
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())))), spaced());
        setup.addView(button("ইনবক্স থেকে মিস হওয়া SMS তুলুন (৫ দিন)", Color.parseColor("#0F766E"), () -> {
            if (checkSelfPermission(Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) { askPermissions(); return; }
            toast(SmsReceiver.scanInbox(this) + " টি নতুন পেমেন্ট SMS পাওয়া গেছে");
            show();
        }), spaced());
        pages[2].addView(setup, spaced());

        LinearLayout fire = card("🔥 Project Settings");
        fire.addView(text("Full Database URL, Web API Key ও App ID দিন", 12, GREY, false));
        fire.addView(button("Firebase Console খুলুন", Color.parseColor("#334155"), () -> openPage("https://console.firebase.google.com/")), spaced());
        fire.addView(text("🔗 Full Database URL", 14, INK, true), spaced());
        EditText fbUrl = field(fire, "Firebase Database URL", Store.prefs(this).getString("fbUrl", ""));
        fire.addView(text("📁 Project ID", 14, INK, true), spaced());
        EditText fbProject = field(fire, "Project ID", Store.prefs(this).getString("fbProject", ""));
        fire.addView(text("🆔 App ID", 14, INK, true), spaced());
        EditText fbApp = field(fire, "1:000000000000:web:xxxxxxxx", Store.prefs(this).getString("fbApp", ""));
        fire.addView(text("🔑 API Key", 14, INK, true), spaced());
        EditText fbKey = field(fire, "Firebase API Key", Store.prefs(this).getString("fbKey", ""));
        fire.addView(text("🔗 Storage Bucket URL", 14, INK, true), spaced());
        EditText fbBucket = field(fire, "project-id.firebasestorage.app", Store.prefs(this).getString("fbBucket", ""));
        fire.addView(button("সেভ ও পরীক্ষা", ORANGE, () -> {
            android.content.SharedPreferences.Editor e = Store.prefs(this).edit();
            if (!fbKey.getText().toString().trim().equals(Store.prefs(this).getString("fbKey", ""))) e.remove("fbRefresh").remove("fbUid");
            e.putString("fbBucket", fbBucket.getText().toString().trim());
            e.putString("fbApp", fbApp.getText().toString().trim());
            e.putString("fbUrl", fbUrl.getText().toString().trim()).putString("fbProject", fbProject.getText().toString().trim())
                    .putString("fbKey", fbKey.getText().toString().trim()).apply();
            new Thread(() -> {
                String result;
                try { Fire.write(this, "test", new JSONObject().put("time", System.currentTimeMillis())); result = "Firebase সংযোগ ঠিক আছে"; }
                catch (Exception x) { result = x.getMessage(); }
                String shownResult = result + "\nUID: " + Store.prefs(this).getString("fbUid", "-");
                Store.log(this, shownResult);
                runOnUiThread(() -> new android.app.AlertDialog.Builder(this).setMessage(shownResult).setPositiveButton("ঠিক আছে", null).show());
            }).start();
        }), spaced());
        fire.addView(button("Documentation দেখুন", Color.parseColor("#334155"), () -> openPage("https://firebase.google.com/docs/database")), spaced());
        fire.addView(button("অন্য প্রজেক্টের Config পেস্ট করুন", Color.parseColor("#2563EB"), () -> {
            EditText paste = new EditText(this);
            paste.setHint("const firebaseConfig = { ... }");
            new android.app.AlertDialog.Builder(this).setTitle("firebaseConfig পেস্ট করুন").setView(paste)
                    .setPositiveButton("বসান", (d, w) -> {
                        String all = paste.getText().toString();
                        String[] tags = {"databaseURL", "projectId", "appId", "apiKey", "storageBucket"};
                        EditText[] boxes = {fbUrl, fbProject, fbApp, fbKey, fbBucket};
                        int found = 0;
                        for (int i = 0; i < 5; i++) {
                            java.util.regex.Matcher m = java.util.regex.Pattern.compile(tags[i] + "[\"']?\\s*:\\s*[\"']([^\"']+)[\"']").matcher(all);
                            // a value missing from the new project must not keep the old project's value
                            if (m.find()) { boxes[i].setText(m.group(1)); found++; } else boxes[i].setText("");
                        }
                        toast(found + " টি তথ্য বসেছে, এবার সেভ ও পরীক্ষা চাপুন");
                    }).setNegativeButton("বাতিল", null).show();
        }), spaced());
        fire.addView(toggle("Firebase-এ SMS কপি রাখা", "fbOn", false), spaced());
        fire.addView(button("টেস্ট SMS পাঠান", Color.parseColor("#7C3AED"), () -> {
            if (Store.prefs(this).getString("url", "").trim().isEmpty() && !Store.prefs(this).getBoolean("fbOn", false)) { toast("আগে কপি রাখা: চালু করুন"); return; }
            try {
                String trx = "TEST" + System.currentTimeMillis() % 100000000L;
                Store.add(this, new JSONObject().put("sender", "TEST").put("body", "Test message from Arif SMS Reader. TrxID " + trx));
                SendJob.schedule(this);
                toast("টেস্ট SMS জমা হলো, SMS তালিকায় ফল দেখুন");
                show();
            } catch (Exception e) { toast("Error: " + e.getMessage()); }
        }), spaced());
        pages[2].addView(fire, spaced());

        LinearLayout more = card("পেমেন্ট মেথড যোগ করুন");
        EditText sender = field(more, "SMS-এ যে Sender নাম/নম্বর আসে", "");
        more.addView(button("যোগ করুন", ORANGE, () -> {
            String s = sender.getText().toString().trim();
            if (s.isEmpty() || s.contains(",") || s.matches("(\\+?88)?01[0-9]{9}")) { toast("অফিসিয়াল Sender ID দিন, সাধারণ মোবাইল নম্বর নয়"); return; }
            String old = Store.prefs(this).getString("white", "");
            Store.prefs(this).edit().putString("white", old.isEmpty() ? s : old + "," + s).apply();
            toast(s + " যোগ হয়েছে");
            recreate();
        }), spaced());
        pages[2].addView(more, spaced());

        LinearLayout ring = card("নোটিফিকেশন সেটিংস");
        ring.addView(toggle("নতুন SMS-এর নোটিফিকেশন", "nNew", true), spaced());
        ring.addView(toggle("Error-এর নোটিফিকেশন", "nErr", true), spaced());
        pages[2].addView(ring, spaced());

        LinearLayout look = card("থিম");
        boolean isNight = Store.prefs(this).getBoolean("night", false);
        look.addView(button(isNight ? "মোড: 🌙 Night (চাপলে Dark)" : "মোড: 🌑 Dark (চাপলে Night)", Color.parseColor("#1F2937"), () -> {
            Store.prefs(this).edit().putBoolean("night", !isNight).apply();
            recreate();
        }), spaced());
        look.addView(button("থিমের ছবি বাছাই করুন", Color.parseColor("#7C3AED"), () ->
                startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), 8)), spaced());
        look.addView(button("আগের ছবিতে ফিরুন", Color.parseColor("#475569"), () -> { Theme.reset(this); recreate(); }), spaced());
        pages[2].addView(look, spaced());

        LinearLayout money = card("ব্যালেন্স যাচাই");
        money.addView(text("এখন অ্যাকাউন্টে যত টাকা আছে তা লিখুন। খালি রাখলে যাচাই বন্ধ।", 12, GREY, false));
        String[] wallets = {"bKash", "NAGAD", "16216", "upay"}, shown = {"বিকাশ", "নগদ", "রকেট", "উপায়"};
        EditText[] amounts = new EditText[4];
        for (int i = 0; i < 4; i++) {
            amounts[i] = field(money, shown[i] + " ব্যালেন্স", Balance.get(this, wallets[i]));
            amounts[i].setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        }
        money.addView(button("ব্যালেন্স সেভ করুন", ORANGE, () -> {
            try {
                for (int i = 0; i < 4; i++) {
                    String typed = amounts[i].getText().toString();
                    // an untouched box must not overwrite a balance that moved since this screen opened
                    if (!typed.equals(amounts[i].getTag() == null ? "" : amounts[i].getTag())) { Balance.set(this, wallets[i], typed); amounts[i].setTag(typed); }
                }
                toast("ব্যালেন্স সেভ হয়েছে");
            } catch (Exception e) { toast("শুধু সংখ্যা লিখুন"); }
        }), spaced());
        for (EditText e : amounts) e.setTag(e.getText().toString());
        pages[2].addView(money, spaced());

        LinearLayout filters = card("হোয়াইটলিস্ট ও ফিল্টার");
        filters.addView(text("একাধিক হলে কমা দিয়ে লিখুন। TrxID ছাড়া কোনো SMS যাবে না।", 12, GREY, false));
        EditText white = field(filters, "বাড়তি বিশ্বস্ত Sender ID (হোয়াইটলিস্ট)", Store.prefs(this).getString("white", ""));
        EditText need = field(filters, "SMS-এ যে শব্দ থাকতে হবে, যেমন: received", Store.prefs(this).getString("need", ""));
        EditText block = field(filters, "যে শব্দ থাকলে পাঠাবে না, যেমন: cash out", Store.prefs(this).getString("block", ""));
        filters.addView(button("ফিল্টার সেভ করুন", ORANGE, () -> {
            Store.prefs(this).edit().putString("white", white.getText().toString())
                    .putString("need", need.getText().toString())
                    .putString("block", block.getText().toString()).apply();
            toast("ফিল্টার সেভ হয়েছে");
        }), spaced());
        pages[2].addView(filters, spaced());

        LinearLayout safety = card("নিরাপত্তা");
        EditText numbers = field(safety, "ব্ল্যাকলিস্ট নম্বর/Sender (কমা দিয়ে)", Store.prefs(this).getString("blockNum", ""));
        blockField = numbers;
        safety.addView(button("ব্ল্যাকলিস্ট সেভ করুন", ORANGE, () -> {
            Store.prefs(this).edit().putString("blockNum", numbers.getText().toString()).apply();
            toast("সেভ হয়েছে");
        }), spaced());
        safety.addView(button("অ্যাপ লক চালু/বন্ধ (ফোনের লক দিয়ে)", Color.parseColor("#475569"), () -> {
            if (!((android.app.KeyguardManager) getSystemService(KEYGUARD_SERVICE)).isDeviceSecure()) { toast("আগে ফোনে PIN বা প্যাটার্ন লক দিন"); return; }
            boolean on = !Store.prefs(this).getBoolean("lock", false);
            Store.prefs(this).edit().putBoolean("lock", on).apply();
            unlocked = true;
            toast(on ? "অ্যাপ লক চালু" : "অ্যাপ লক বন্ধ");
        }), spaced());
        safety.addView(button("নোটিফিকেশন যাচাই চালু/বন্ধ", Color.parseColor("#2563EB"), () ->
                startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))), spaced());
        safety.addView(button("ব্যর্থ SMS আবার পাঠান", Color.parseColor("#B45309"), () -> { Store.retryFailed(this); SendJob.schedule(this); toast("সারিতে ফেরত গেছে"); }), spaced());
        safety.addView(button("সমস্যার রিপোর্ট পাঠান", Color.parseColor("#0F766E"), () -> {
            String report = "Arif SMS Reader\n" + device.getText() + "\n" + server.getText() + "\n\n" + Store.prefs(this).getString("log", "");
            startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, report), "রিপোর্ট"));
        }), spaced());
        safety.addView(button("অ্যাপ PIN দিন/বদলান", Color.parseColor("#475569"), () -> {
            Pin.show(this, "নতুন PIN দিন", true, pin1 -> {
                Pin.show(this, "PIN আবার দিন", true, again -> {
                    if (!again.equals(pin1)) return "PIN মেলেনি";
                    try { Login.set(this, again); Store.prefs(this).edit().putBoolean("pinPad", true).apply(); loggedIn = true; toast("PIN সেভ হয়েছে"); return null; }
                    catch (Exception e) { return "Error: " + e.getMessage(); }
                });
                return null;
            });
        }), spaced());
        safety.addView(toggle("পেমেন্ট SMS পাঠানো", "sendPay", true), spaced());
        safety.addView(toggle("ব্যাংক SMS পাঠানো (হোয়াইটলিস্টের প্রেরক)", "sendBank", false), spaced());
        safety.addView(button("API লগ দেখুন", Color.parseColor("#2563EB"), () -> {
            JSONArray a = Store.array(this, "apiLog");
            StringBuilder s = new StringBuilder();
            for (int i = 0; i < a.length(); i++) s.append(a.optString(i)).append("\n\n");
            new android.app.AlertDialog.Builder(this).setTitle("API লগ").setMessage(s.length() == 0 ? "এখনো কিছু নেই" : s).setPositiveButton("ঠিক আছে", null).show();
        }), spaced());
        safety.addView(button("সন্দেহজনক নম্বরের তালিকা", Color.parseColor("#B45309"), this::showSuspects), spaced());
        safety.addView(text("Device ID: " + Store.deviceId(this), 12, GREY, false));
        pages[2].addView(safety, spaced());

        LinearLayout access = card("পারমিশন");
        perms = text("", 14, INK, false);
        access.addView(perms);
        access.addView(button("পারমিশন দিন", ORANGE, this::askPermissions), spaced());
        access.addView(button("ব্যাটারি অপ্টিমাইজেশন বন্ধ করুন", Color.parseColor("#2563EB"), () -> {
            if (batteryFree()) toast("আগে থেকেই বন্ধ আছে");
            else startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName())));
        }), spaced());
        pages[2].addView(access, spaced());

        LinearLayout history = card("সাম্প্রতিক কার্যক্রম");
        log = text("", 12, Color.parseColor("#CBD5E1"), false);
        history.addView(log);
        pages[2].addView(history, spaced());

        ScrollView scroll = new ScrollView(this);
        getWindow().setBackgroundDrawable(Theme.background(this));
        scroll.setFillViewport(true);
        scroll.addView(page);
        // the three tabs stay at the bottom while the page scrolls above them
        LinearLayout screen = new LinearLayout(this);
        screen.setOrientation(LinearLayout.VERTICAL);
        screen.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        bar.setPadding(dp(6), dp(6), dp(6), dp(6));
        bar.setBackgroundColor(Color.parseColor(Store.prefs(this).getBoolean("night", false) ? "#000000" : "#F206121A"));
        screen.addView(bar, new LinearLayout.LayoutParams(-1, -2));
        setContentView(screen);
        open(Secret.load(this).isEmpty() ? 2 : 0);

        askPermissions();
        if (!Secret.load(this).isEmpty()) new Thread(() -> SendJob.test(this)).start();
    }

    private void askPermissions() {
        java.util.List<String> ask = new java.util.ArrayList<>();
        if (!allowed()) ask.add(Manifest.permission.RECEIVE_SMS);
        if (checkSelfPermission(Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) ask.add(Manifest.permission.READ_SMS);
        if (android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            ask.add(Manifest.permission.POST_NOTIFICATIONS);
        if (!ask.isEmpty()) requestPermissions(ask.toArray(new String[0]), 1);
    }

    private boolean batteryFree() {
        return ((PowerManager) getSystemService(POWER_SERVICE)).isIgnoringBatteryOptimizations(getPackageName());
    }

    private String mark(boolean ok, String name) { return (ok ? "✅ " : "❌ ") + name + "\n"; }

    private boolean granted(String p) { return checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED; }

    private void showDevice() {
        long last = Store.prefs(this).getLong("lastSync", 0);
        server.setText("সার্ভার: " + Store.prefs(this).getString("server", "পরীক্ষা হয়নি")
                + "\nAPI সংযোগ: " + Store.prefs(this).getString("api", "পরীক্ষা হয়নি")
                + "\nশেষ Sync: " + (last == 0 ? "এখনো হয়নি" : new SimpleDateFormat("dd/MM hh:mm a", Locale.US).format(new Date(last))));
        server.append("\nFirebase: " + (Store.prefs(this).getBoolean("fbGood", false) && Fire.online(this) ? "Connected" : "Disconnected"));
        NetworkInfo net = ((ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE)).getActiveNetworkInfo();
        int battery = ((BatteryManager) getSystemService(BATTERY_SERVICE)).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
        String version = "";
        try { version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception ignored) { }
        device.setText("মডেল: " + Build.MANUFACTURER + " " + Build.MODEL
                + "\nAndroid: " + Build.VERSION.RELEASE
                + "\nঅ্যাপ ভার্সন: " + version
                + "\nইন্টারনেট: " + (net != null && net.isConnected() ? net.getTypeName() : "নেই")
                + "\nব্যাটারি: " + battery + "%");
        perms.setText(mark(allowed(), "Receive SMS")
                + mark(granted(Manifest.permission.READ_SMS), "Read SMS")
                + mark(granted(Manifest.permission.INTERNET), "Internet Access")
                + mark(granted(Manifest.permission.RECEIVE_BOOT_COMPLETED), "Boot Completed")
                + mark(Build.VERSION.SDK_INT < 28 || granted(Manifest.permission.FOREGROUND_SERVICE), "Foreground Service")
                + mark(Build.VERSION.SDK_INT < 33 || granted(Manifest.permission.POST_NOTIFICATIONS), "Notification")
                + mark(batteryFree(), "Battery Optimization Exemption"));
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

    private void open(int n) {
        if (pages[n].getParent() != null && pages[n].getParent().getParent() instanceof ScrollView)
            ((ScrollView) pages[n].getParent().getParent()).scrollTo(0, 0);
        if (n == 3) Screens.stats(this, pages[3]);
        if (n == 4) Screens.alerts(this, pages[4], 0);
        for (int i = 0; i < 5; i++) {
            pages[i].setVisibility(i == n ? LinearLayout.VISIBLE : LinearLayout.GONE);
            tabs[i].setBackground(shape(i == n ? ORANGE : CARD));
            tabs[i].setTextColor(i == n ? Color.WHITE : INK);
        }
    }

    private void showList() {
        JSONArray h = query.isEmpty() && only.isEmpty() && since == 0 && until == Long.MAX_VALUE ? Store.history(this)
                : Seen.rows(this, "time >= ? AND time < ? AND (? = '' OR status = ? OR (? = 'sent' AND status = 'approved')) AND instr(lower(sender || ' ' || trx), ?) >= (CASE WHEN ? = '' THEN 0 ELSE 1 END)",
                100, String.valueOf(since), String.valueOf(until), only, only, only, query, query);
        String now = h.toString();
        if (now.equals(shownHistory)) return;
        shownHistory = now;
        list.removeAllViews();
        if (h.length() == 0) list.addView(text("এখনো কোনো পেমেন্ট SMS আসেনি।", 14, GREY, false), spaced());
        SimpleDateFormat time = new SimpleDateFormat("dd/MM hh:mm a", Locale.US);
        for (int i = 0, seen = 0; i < h.length() && seen < 100; i++) {
            JSONObject o = h.optJSONObject(i);
            if (o == null || o.optLong("time") < since || o.optLong("time") >= until
                    || (!only.isEmpty() && !(o.optString("status").equals(only) || (only.equals("sent") && o.optString("status").equals("approved"))))
                    || (!query.isEmpty() && !(o.optString("sender") + " " + o.optString("trx")).toLowerCase(Locale.US).contains(query))) continue;
            seen++;
            String status = o.optString("status");
            LinearLayout item = card(o.optString("sender") + (o.optDouble("amount", 0) > 0 ? "   ৳" + money(o.optDouble("amount")) : ""));
            item.addView(text("TrxID: " + o.optString("trx"), 13, INK, false));
            item.addView(text(time.format(new Date(o.optLong("time"))), 12, GREY, false));
            item.addView(text(status.equals("failed") ? "✕ সার্ভার নেয়নি (সেটিংস থেকে আবার পাঠান)" : status.equals("approved") ? "✓ অটো অ্যাপ্রুভ হয়েছে" : status.equals("sent") ? "✓ সার্ভারে গেছে" : "⏳ প্রসেসিং…",
                    13, status.equals("approved") ? GREEN : status.equals("sent") ? Color.parseColor("#60A5FA") : GOLD, true));
            list.addView(item, spaced());
        }
    }

    private static String money(double v) { return String.format(Locale.US, v == Math.floor(v) ? "%,.0f" : "%,.2f", v); }

    private void showAlerts() {
        JSONArray a = Store.array(this, "alerts"), f = Store.array(this, "failedList");
        JSONArray held = Store.array(this, "held");
        String now = a.toString() + f + held;
        if (now.equals(shownAlerts)) return;
        shownAlerts = now;
        alerts.removeAllViews();
        SimpleDateFormat time = new SimpleDateFormat("dd/MM hh:mm a", Locale.US);
        for (int i = 0; i < held.length(); i++) {
            JSONObject o = held.optJSONObject(i);
            String body = o.optString("body");
            LinearLayout item = card("⏸ আটকে আছে: " + o.optString("sender"));
            item.addView(text(o.optString("why") + "\n\n" + body, 13, INK, false));
            item.addView(button("ওয়ালেটে টাকা দেখেছি, পাঠান", GREEN, () -> { Balance.decide(this, body, true); show(); }), spaced());
            item.addView(button("নকল, বাদ দিন", RED, () -> { Balance.decide(this, body, false); show(); }), spaced());
            alerts.addView(item, spaced());
        }
        for (int i = 0; i < f.length(); i++) {
            JSONObject o = f.optJSONObject(i);
            LinearLayout item = card("✕ ব্যর্থ: " + o.optString("sender"));
            item.addView(text(o.optString("error"), 13, INK, false));
            alerts.addView(item, spaced());
        }
        for (int i = 0; i < a.length() && i < 20; i++) {
            JSONObject o = a.optJSONObject(i);
            LinearLayout item = card("⚠ " + o.optString("sender") + (o.optInt("times") > 1 ? "  (" + o.optInt("times") + " বার)" : ""));
            item.addView(text(o.optString("why"), 13, INK, false));
            item.addView(text(time.format(new Date(o.optLong("time"))), 12, GREY, false));
            alerts.addView(item, spaced());
        }
    }

    private EditText password() {
        EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        return e;
    }

    private void askPassword() {
        if (!Login.isSet(this) || loggedIn || (login != null && login.isShowing())) return;
        findViewById(android.R.id.content).setVisibility(android.view.View.INVISIBLE);
        if (Store.prefs(this).getBoolean("pinPad", false)) {
            login = Pin.show(this, "🔒 PIN দিন", false, pin -> {
                String problem = Login.check(this, pin);
                if (problem == null) { loggedIn = true; findViewById(android.R.id.content).setVisibility(android.view.View.VISIBLE); }
                return problem;
            });
            login.setOnKeyListener((x, key, ev) -> { if (key == android.view.KeyEvent.KEYCODE_BACK) { finish(); return true; } return false; });
            return;
        }
        EditText pw = password();
        android.app.AlertDialog old = new android.app.AlertDialog.Builder(this).setTitle("পাসওয়ার্ড দিন").setView(pw).setCancelable(false)
                .setPositiveButton("লগইন", null).setNegativeButton("বন্ধ", (d, w) -> finish()).create();
        login = old;
        old.show();
        old.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String problem = Login.check(this, pw.getText().toString());
            if (problem != null) { toast(problem); return; }
            loggedIn = true;
            login.dismiss();
            findViewById(android.R.id.content).setVisibility(android.view.View.VISIBLE);
        });
    }

    private Button toggle(String label, String name, boolean start) {
        Button b = button("", Color.parseColor("#0F766E"), () -> { });
        Runnable paint = () -> b.setText(label + ": " + (Store.prefs(this).getBoolean(name, start) ? "চালু" : "বন্ধ"));
        paint.run();
        b.setOnClickListener(v -> { Store.prefs(this).edit().putBoolean(name, !Store.prefs(this).getBoolean(name, start)).apply(); paint.run(); });
        return b;
    }

    private void showSuspects() {
        JSONArray a = Store.array(this, "alerts");
        java.util.LinkedHashMap<String, Integer> count = new java.util.LinkedHashMap<>();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            String s = o.optString("sender");
            count.put(s, (count.containsKey(s) ? count.get(s) : 0) + o.optInt("times", 1));
        }
        String[] names = count.keySet().toArray(new String[0]), rows = new String[names.length];
        for (int i = 0; i < names.length; i++) rows[i] = names[i] + "  (" + count.get(names[i]) + " বার)";
        android.app.AlertDialog.Builder d = new android.app.AlertDialog.Builder(this).setNegativeButton("বন্ধ", null)
                .setTitle(names.length == 0 ? "কোনো সন্দেহজনক নম্বর নেই" : "চাপ দিলে ব্ল্যাকলিস্টে যাবে");
        d.setItems(rows, (x, i) -> {
            String old = Store.prefs(this).getString("blockNum", "");
            Store.prefs(this).edit().putString("blockNum", old.isEmpty() ? names[i] : old + "," + names[i]).apply();
            if (blockField != null) blockField.setText(Store.prefs(this).getString("blockNum", ""));
            toast(names[i] + " ব্ল্যাকলিস্টে গেছে");
        }).show();
    }

    private void addGateway(LinearLayout box, String label, String sender, String color) {
        LinearLayout line = row();
        line.setPadding(dp(12), dp(10), dp(12), dp(10));
        line.setBackground(shape(Color.parseColor(color)));
        line.addView(text(label, 15, Color.WHITE, true), new LinearLayout.LayoutParams(0, -2, 1));
        TextView value = text("", 14, Color.WHITE, true);
        line.addView(value);
        methodText.put(sender, value);
        box.addView(line, spaced());
    }

    private void askGateway(String suggested) {
        EditText id = new EditText(this);
        id.setText(suggested);
        new android.app.AlertDialog.Builder(this).setTitle("SMS-এ যে Sender ID আসে, হুবহু লিখুন").setView(id)
                .setPositiveButton("যোগ করুন", (d, w) -> {
                    String v = id.getText().toString().trim();
                    if (v.isEmpty() || v.contains(",") || v.matches("(\\+?88)?01[0-9]{9}")) { toast("অফিসিয়াল Sender ID দিন, সাধারণ মোবাইল নম্বর নয়"); return; }
                    String old = Store.prefs(this).getString("white", "");
                    Store.prefs(this).edit().putString("white", old.isEmpty() ? v : old + "," + v).apply();
                    recreate();
                }).setNegativeButton("বাতিল", null).show();
    }

    private void day(java.util.Calendar k) {
        k.set(java.util.Calendar.HOUR_OF_DAY, 0);
        k.set(java.util.Calendar.MINUTE, 0);
        k.set(java.util.Calendar.SECOND, 0);
        k.set(java.util.Calendar.MILLISECOND, 0);
        range(k.getTimeInMillis(), k.getTimeInMillis() + 86400000L);
    }

    private void range(long from, long to) { since = from; until = to; shownHistory = null; showList(); }

    /** The menu entries as a column of buttons, one colour each. */
    private void coloredMenu(android.view.Menu items, java.util.List<Runnable> go) {
        String[] colors = {"#0B5BEA", "#12A150", "#F76B15", "#7C2FD6", "#D6336C", "#0F766E", "#B45309", "#4F46E5", "#0891B2", "#65741F"};
        android.app.Dialog box = new android.app.Dialog(this);
        box.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        LinearLayout list = column();
        list.setPadding(dp(14), dp(10), dp(14), dp(14));
        list.setBackgroundColor(Color.WHITE);
        for (int i = 0; i < items.size(); i++) {
            final int n = i;
            boolean last = i == items.size() - 1;
            list.addView(button(items.getItem(i).getTitle().toString(), Color.parseColor(last ? "#DC2626" : colors[i % colors.length]),
                    () -> { box.dismiss(); go.get(n).run(); }), spaced());
        }
        ScrollView sv = new ScrollView(this);
        sv.addView(list);
        box.setContentView(sv);
        box.show();
    }

    private void openPage(String url) {
        try { startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))); }
        catch (Exception e) { toast("ব্রাউজার পাওয়া যায়নি"); }
    }

    private void lockScreen() {
        boolean need = Store.prefs(this).getBoolean("lock", false) && !unlocked;
        findViewById(android.R.id.content).setVisibility(need ? android.view.View.INVISIBLE : android.view.View.VISIBLE);
        android.app.KeyguardManager k = (android.app.KeyguardManager) getSystemService(KEYGUARD_SERVICE);
        if (!need || asking) return;
        Intent ask = k.createConfirmDeviceCredentialIntent("Arif SMS Reader", "অ্যাপ খুলতে ফোনের লক দিন");
        if (ask == null) { unlocked = true; lockScreen(); return; } // the phone lock was removed
        asking = true;
        startActivityForResult(ask, 7);
    }

    @Override protected void onActivityResult(int code, int result, Intent data) {
        if (code == 8) {
            if (result == RESULT_OK && data != null) {
                try { Theme.save(this, data.getData()); recreate(); } catch (Exception e) { toast("ছবি নেওয়া যায়নি"); }
            }
            return;
        }
        if (code != 7) return;
        asking = false;
        unlocked = result == RESULT_OK;
        if (!unlocked) { Store.log(this, "অ্যাপ আনলক ব্যর্থ"); finish(); }
    }

    @Override protected void onStop() { super.onStop(); if (!asking) { unlocked = false; loggedIn = false; if (login != null) login.dismiss(); } }

    private void show() {
        showAlerts();
        boolean ready = !Store.prefs(this).getString("url", "").isEmpty() && !Secret.load(this).isEmpty();
        if (!allowed()) { state.setText("● SMS পারমিশন বন্ধ"); state.setBackground(shape(RED)); }
        else if (!ready) { state.setText("● সেটিংস ট্যাবে URL ও Key দিন"); state.setBackground(shape(Color.parseColor("#B45309"))); }
        else if (!batteryFree()) { state.setText("● ব্যাটারি অপ্টিমাইজেশন বন্ধ করুন"); state.setBackground(shape(Color.parseColor("#B45309"))); }
        else { state.setText("● অ্যাপ চালু, SMS এর অপেক্ষায়"); state.setBackground(shape(Color.parseColor("#15803D"))); }
        for (java.util.Map.Entry<String, TextView> one : methodText.entrySet()) {
            double[] t = Store.todayFrom(this, one.getKey());
            one.getValue().setText((int) t[0] + " টি SMS  •  ৳" + money(t[1]));
        }
        showList();
        total.setText(String.valueOf(Store.prefs(this).getInt("captured", 0)));
        sent.setText(String.valueOf(Store.prefs(this).getInt("sent", 0)));
        failed.setText(String.valueOf(Store.queue(this).length() + Store.array(this, "failedList").length()));
        approved.setText(String.valueOf(Store.prefs(this).getInt("approved", 0)));
        fake.setText(String.valueOf(Store.prefs(this).getInt("fake", 0)));
        spam.setText(String.valueOf(Store.prefs(this).getInt("spam", 0)));
        showDevice();
        String lines = Store.prefs(this).getString("log", "");
        log.setText(lines.isEmpty() ? "এখনো কিছু নেই।" : lines);
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }
    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    private GradientDrawable shape(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(18));
        d.setStroke(dp(1), 0x55C3B5FF);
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
        String[] tile = {"#0B5BEA", "#12A150", "#E5484D", "#7C2FD6", "#F76B15", "#475569"};
        String order = "মোট সফল ব্যর্থ অটো ফেক স্প্যাম";
        int which = 0;
        for (String w : order.split(" ")) { if (label.startsWith(w)) break; which++; }
        c.setBackground(shape(CARD));
        c.setGravity(Gravity.CENTER);
        c.setPadding(dp(8), dp(14), dp(8), dp(14));
        TextView number = text("0", 28, Color.WHITE, true);
        number.setGravity(Gravity.CENTER);
        TextView name = text(label, 12, Color.WHITE, false);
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
        e.setTextColor(INK);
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

    @Override protected void onResume() { super.onResume(); lockScreen(); askPassword(); if (Store.queue(this).length() > 0) SendJob.schedule(this); Notify.show(this); refresh.run(); }
    @Override public void onRequestPermissionsResult(int code, String[] names, int[] results) { Notify.show(this); }
    @Override protected void onPause() { super.onPause(); handler.removeCallbacks(refresh); }
}
