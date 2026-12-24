package com.mangobd.smsreader;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Scanner;

/** Sends queued SMS to the server. Android retries it when there is no internet. */
public class SendJob extends JobService {
    static void schedule(Context c) {
        JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        js.schedule(new JobInfo.Builder(1, new ComponentName(c, SendJob.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true)
                .setBackoffCriteria(30000, JobInfo.BACKOFF_POLICY_LINEAR).build());
    }

    @Override public boolean onStartJob(JobParameters params) {
        new Thread(() -> {
            boolean done = sendAll(this);
            Notify.show(this);
            jobFinished(params, !done);
        }).start();
        return true;
    }
    @Override public boolean onStopJob(JobParameters params) { return true; }

    private static final String BLOCKED = "আপনার হোস্টিং অ্যাপের রিকোয়েস্ট আটকে দিচ্ছে (ব্রাউজার যাচাই পেজ)";
    private static boolean blocked(String reply) { return reply.contains("slowAES") || reply.contains("__test="); }

    /** Asks the server whether the URL and key are right. */
    static String test(Context c) {
        try {
            String url = Store.prefs(c).getString("url", ""), key = Store.prefs(c).getString("key", "");
            if (!url.startsWith("https://")) return "URL https:// দিয়ে শুরু হতে হবে";
            HttpURLConnection h = (HttpURLConnection) new URL(url + "?cfg=1&key=" + java.net.URLEncoder.encode(key, "UTF-8")).openConnection();
            h.setConnectTimeout(20000);
            h.setReadTimeout(20000);
            InputStream in = h.getResponseCode() < 400 ? h.getInputStream() : h.getErrorStream();
            String text = "";
            if (in != null) try (Scanner s = new Scanner(in, "UTF-8")) { text = s.useDelimiter("\\A").hasNext() ? s.next() : ""; }
            if (blocked(text)) return BLOCKED;
            JSONObject r;
            try { r = new JSONObject(text); } catch (Exception e) { return "সার্ভার ঠিক উত্তর দেয়নি (HTTP " + h.getResponseCode() + ")"; }
            if (!r.optBoolean("ok")) return "Key ভুল বা বন্ধ আছে";
            return "সংযোগ ঠিক আছে ✓ Auto approve: " + (r.optBoolean("autoApprove") ? "চালু" : "বন্ধ");
        } catch (Exception e) { return "সংযোগ হয়নি: " + e.getMessage(); }
    }

    static synchronized boolean sendAll(Context c) {
        while (true) {
            JSONArray q = Store.queue(c);
            if (q.length() == 0) return true;
            try {
                JSONObject sms = q.getJSONObject(0);
                JSONObject reply = post(c, sms);
                if (!reply.optBoolean("ok")) throw new Exception(reply.optString("message", "server refused"));
                Store.removeFirst(c);
                Store.mark(c, sms.optString("id"), reply.optBoolean("approved") ? "approved" : "sent");
                Notify.alert(c, null);
                Store.countSent(c, reply.optBoolean("approved"));
                Store.log(c, "Sent: " + sms.getString("sender") + (reply.optBoolean("approved") ? " (approved)" : ""));
            } catch (Exception e) {
                Store.log(c, "Not sent: " + e.getMessage());
                Notify.alert(c, String.valueOf(e.getMessage()));
                return false;
            }
        }
    }

    private static JSONObject post(Context c, JSONObject sms) throws Exception {
        String url = Store.prefs(c).getString("url", "");
        if (!url.startsWith("https://")) throw new Exception("URL must start with https://");
        JSONObject data = new JSONObject(sms.toString()).put("readerKey", Store.prefs(c).getString("key", ""));
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setConnectTimeout(20000);
        h.setReadTimeout(20000);
        h.setRequestMethod("POST");
        h.setRequestProperty("Content-Type", "application/json");
        h.setDoOutput(true);
        try (OutputStream out = h.getOutputStream()) { out.write(data.toString().getBytes("UTF-8")); }
        InputStream in = h.getResponseCode() < 400 ? h.getInputStream() : h.getErrorStream();
        String text = "";
        if (in != null) try (Scanner s = new Scanner(in, "UTF-8")) { text = s.useDelimiter("\\A").hasNext() ? s.next() : ""; }
        if (blocked(text)) throw new Exception(BLOCKED);
        try { return new JSONObject(text); }
        catch (Exception e) { throw new Exception("Server did not answer with JSON (HTTP " + h.getResponseCode() + ")"); }
    }
}
