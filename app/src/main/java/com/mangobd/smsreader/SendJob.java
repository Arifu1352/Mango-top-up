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
    /** Every 15 minutes: pick up missed SMS, retry what is waiting and bring the notice back. */
    static void watch(Context c) {
        JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        for (JobInfo j : js.getAllPendingJobs()) if (j.getId() == 2) return;
        js.schedule(new JobInfo.Builder(2, new ComponentName(c, SendJob.class)).setPeriodic(15 * 60000L).setPersisted(true).build());
    }

    /** One payment, one Firebase entry: named by TrxID, so sending it again overwrites instead of adding. */
    static String payment(JSONObject sms) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?:TrxID|TxnID|Txn\\s?ID|Trx\\s?ID|Transaction\\s?ID)\\s*[:\\-]?\\s*([A-Z0-9]{6,})",
                java.util.regex.Pattern.CASE_INSENSITIVE).matcher(sms.optString("body"));
        return m.find() ? m.group(1).toUpperCase(java.util.Locale.US) : "B" + Integer.toHexString(sms.optString("body").hashCode());
    }

    static void schedule(Context c) {
        JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        js.schedule(new JobInfo.Builder(1, new ComponentName(c, SendJob.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true)
                .setBackoffCriteria(30000, JobInfo.BACKOFF_POLICY_LINEAR).build());
    }

    @Override public boolean onStartJob(JobParameters params) {
        if (params.getJobId() == 2) {
            new Thread(() -> {
                try {
                    if (SmsReceiver.scanInbox(this) > 0) Store.log(this, "মিস হওয়া SMS তোলা হয়েছে");
                } catch (Exception e) { Store.log(this, "Scan: " + e.getMessage()); }
                try { AutoManager.run(this); } catch (Exception e) { Store.log(this, "Auto: " + e.getMessage()); }
                if (Store.prefs(this).getBoolean("fbOn", false)) {
                    try { Fire.write(this, "devices/" + Store.deviceId(this), new org.json.JSONObject().put("model", android.os.Build.MODEL).put("lastSeen", System.currentTimeMillis()).put("waiting", Store.queue(this).length())); }
                    catch (Exception e) { Store.log(this, "Device: " + e.getMessage()); }
                }
                // scheduling again would cut off a send that is already running
                boolean sending = false;
                for (JobInfo j : ((JobScheduler) getSystemService(Context.JOB_SCHEDULER_SERVICE)).getAllPendingJobs()) sending |= j.getId() == 1;
                if (!sending && Store.queue(this).length() > 0) schedule(this);
                Notify.show(this);
                jobFinished(params, false);
            }).start();
            return true;
        }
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
            String url = Store.prefs(c).getString("url", ""), key = Secret.load(c);
            if (!url.startsWith("https://")) return "URL https:// দিয়ে শুরু হতে হবে";
            HttpURLConnection h = (HttpURLConnection) new URL(url + "?cfg=1&key=" + java.net.URLEncoder.encode(key, "UTF-8")).openConnection();
            h.setConnectTimeout(20000);
            h.setReadTimeout(20000);
            long start = System.currentTimeMillis();
            InputStream in = h.getResponseCode() < 400 ? h.getInputStream() : h.getErrorStream();
            String text = "";
            if (in != null) try (Scanner s = new Scanner(in, "UTF-8")) { text = s.useDelimiter("\\A").hasNext() ? s.next() : ""; }
            Store.apiLog(c, "TEST", h.getResponseCode(), start, text);
            if (blocked(text)) { Store.status(c, "আটকে দিচ্ছে", "সংযোগ নেই", false); return BLOCKED; }
            JSONObject r;
            try { r = new JSONObject(text); } catch (Exception e) { Store.status(c, "সমস্যা (HTTP " + h.getResponseCode() + ")", "সংযোগ নেই", false); return "সার্ভার ঠিক উত্তর দেয়নি (HTTP " + h.getResponseCode() + ")"; }
            if (!r.optBoolean("ok")) { Store.status(c, "চালু", "Key ভুল বা বন্ধ", false); return "Key ভুল বা বন্ধ আছে"; }
            Store.status(c, "চালু", "সংযুক্ত", true);
            return "সংযোগ ঠিক আছে ✓ Auto approve: " + (r.optBoolean("autoApprove") ? "চালু" : "বন্ধ");
        } catch (Exception e) {
            Store.status(c, "পৌঁছানো যাচ্ছে না", "সংযোগ নেই", false);
            return "সংযোগ হয়নি: " + e.getMessage();
        }
    }

    static synchronized boolean sendAll(Context c) {
        int skipped = 0;
        while (true) {
            JSONArray q = Store.queue(c);
            if (q.length() == 0) return true;
            if (skipped >= q.length()) return false;
            try {
                JSONObject sms = q.getJSONObject(0);
                // no server set up: Firebase is the destination itself, so it is removed only after a good write
                if (Store.prefs(c).getString("url", "").trim().isEmpty() && Store.prefs(c).getBoolean("fbOn", false)) {
                    Fire.write(c, payment(sms), new JSONObject().put("sender", sms.optString("sender")).put("body", sms.optString("body")).put("time", sms.optLong("smsTime", System.currentTimeMillis())));
                    Store.removeFirst(c);
                    Store.status(c, "নেই (শুধু Firebase)", "Firebase সংযুক্ত", true);
                    Store.mark(c, sms.optString("id"), "sent");
                    Store.countSent(c, false);
                    Notify.alert(c, null);
                    Store.log(c, "Firebase-এ গেছে: " + sms.optString("sender"));
                    continue;
                }
                JSONObject reply = post(c, sms);
                if (!reply.optBoolean("ok")) {
                    String reason = reply.optString("message", "server refused");
                    int code = reply.optInt("http");
                    // a bad key or a broken server affects every SMS, so wait instead of giving up on this one
                    if (code == 401 || code == 403 || code == 429 || code >= 500) throw new Exception(reason);
                    Store.log(c, "Rejected (HTTP " + code + "): " + reason);
                    if (Store.reject(c, reason)) Store.mark(c, sms.optString("id"), "failed");
                    else skipped++;
                    Notify.alert(c, reason);
                    continue;
                }
                if (Store.prefs(c).getBoolean("fbOn", false)) {
                    // a copy only; a Firebase problem must not stop or repeat the server send
                    try { Fire.write(c, payment(sms), new JSONObject().put("sender", sms.optString("sender")).put("body", sms.optString("body")).put("time", sms.optLong("smsTime"))); }
                    catch (Exception e) { Store.log(c, e.getMessage()); }
                }
                Store.removeFirst(c);
                Store.status(c, "চালু", "সংযুক্ত", true);
                Store.mark(c, sms.optString("id"), reply.optBoolean("approved") ? "approved" : "sent");
                Notify.alert(c, null);
                Store.countSent(c, reply.optBoolean("approved"));
                Store.log(c, "Sent: " + sms.getString("sender") + (reply.optBoolean("approved") ? " (approved)" : ""));
            } catch (Exception e) {
                Store.log(c, "Not sent: " + e.getMessage());
                Store.status(c, "পাঠানো যায়নি", "সংযোগ নেই", false);
                Notify.alert(c, String.valueOf(e.getMessage()));
                return false;
            }
        }
    }

    private static JSONObject post(Context c, JSONObject sms) throws Exception {
        String url = Store.prefs(c).getString("url", "");
        if (!url.startsWith("https://")) throw new Exception("URL must start with https://");
        JSONObject data = new JSONObject(sms.toString()).put("readerKey", Secret.load(c)).put("deviceId", Store.deviceId(c));
        data.remove("tries");
        data.remove("error");
        Fields.add(data);
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setConnectTimeout(20000);
        h.setReadTimeout(20000);
        h.setRequestMethod("POST");
        h.setRequestProperty("Content-Type", "application/json");
        h.setDoOutput(true);
        long start = System.currentTimeMillis();
        try (OutputStream out = h.getOutputStream()) { out.write(data.toString().getBytes("UTF-8")); }
        InputStream in = h.getResponseCode() < 400 ? h.getInputStream() : h.getErrorStream();
        String text = "";
        if (in != null) try (Scanner s = new Scanner(in, "UTF-8")) { text = s.useDelimiter("\\A").hasNext() ? s.next() : ""; }
        Store.apiLog(c, "POST " + sms.optString("sender"), h.getResponseCode(), start, text);
        if (blocked(text)) throw new Exception(BLOCKED);
        try { return new JSONObject(text).put("http", h.getResponseCode()); }
        catch (Exception e) { throw new Exception("Server did not answer with JSON (HTTP " + h.getResponseCode() + ")"); }
    }
}
