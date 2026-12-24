package com.mangobd.smsreader;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public class MainActivity extends Activity {
    private TextView status;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable refresh = new Runnable() {
        public void run() { show(); handler.postDelayed(this, 2000); }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad, pad, pad);

        EditText url = field(box, "https://your-site.com/api/sms.php", Store.prefs(this).getString("url", ""));
        EditText key = field(box, "Reader Key (mk_...)", Store.prefs(this).getString("key", ""));
        Button save = new Button(this);
        save.setText("Save");
        save.setOnClickListener(v -> {
            Store.prefs(this).edit().putString("url", url.getText().toString().trim()).putString("key", key.getText().toString().trim()).apply();
            Store.log(this, "Saved");
            SendJob.schedule(this);
            show();
        });
        box.addView(save);
        status = new TextView(this);
        box.addView(status);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        setContentView(scroll);

        if (checkSelfPermission(Manifest.permission.RECEIVE_SMS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.RECEIVE_SMS}, 1);
    }

    private EditText field(LinearLayout box, String hint, String value) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setText(value);
        e.setSingleLine(true);
        box.addView(e);
        return e;
    }

    private void show() {
        boolean allowed = checkSelfPermission(Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED;
        status.setText((allowed ? "SMS permission: ON" : "SMS permission: OFF (allow it in phone Settings)")
                + "\nWaiting to send: " + Store.queue(this).length() + "\n\n" + Store.prefs(this).getString("log", ""));
    }
    @Override protected void onResume() { super.onResume(); refresh.run(); }
    @Override protected void onPause() { super.onPause(); handler.removeCallbacks(refresh); }
}
