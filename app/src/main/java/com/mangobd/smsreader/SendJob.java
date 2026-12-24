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
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).build());
    }

    @Override public boolean onStartJob(JobParameters params) {
        new Thread(() -> jobFinished(params, !sendAll(this))).start();
        return true;
    }
    @Override public boolean onStopJob(JobParameters params) { return true; }

    static synchronized boolean sendAll(Context c) {
        while (true) {
            JSONArray q = Store.queue(c);
            if (q.length() == 0) return true;
            try {
                JSONObject sms = q.getJSONObject(0);
                JSONObject reply = post(c, sms);
                if (!reply.optBoolean("ok")) throw new Exception(reply.optString("message", "server refused"));
                Store.removeFirst(c);
                Store.log(c, "Sent: " + sms.getString("sender") + (reply.optBoolean("approved") ? " (approved)" : ""));
            } catch (Exception e) {
                Store.log(c, "Not sent: " + e.getMessage());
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
        try { return new JSONObject(text); }
        catch (Exception e) { throw new Exception("Server did not answer with JSON (HTTP " + h.getResponseCode() + ")"); }
    }
}
