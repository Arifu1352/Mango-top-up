package com.mangobd.smsreader;

import android.content.Context;
import org.json.JSONObject;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;

/** Optional copy of sent payment SMS into the owner's Firebase Realtime Database (anonymous sign-in). */
final class Fire {
    private static String get(Context c, String n) { return Store.prefs(c).getString(n, ""); }

    private static JSONObject call(String method, String url, String body) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setRequestMethod(method);
        h.setConnectTimeout(15000);
        h.setReadTimeout(15000);
        h.setDoOutput(true);
        h.setRequestProperty("Content-Type", "application/json");
        try (OutputStream o = h.getOutputStream()) { o.write(body.getBytes("UTF-8")); }
        InputStream in = h.getResponseCode() < 400 ? h.getInputStream() : h.getErrorStream();
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        byte[] part = new byte[4096];
        for (int n; in != null && (n = in.read(part)) > 0; ) all.write(part, 0, n);
        if (h.getResponseCode() >= 400) throw new Exception("Firebase HTTP " + h.getResponseCode() + " " + all.toString("UTF-8"));
        return new JSONObject(all.toString("UTF-8"));
    }

    /** Signs in once, then keeps the same user so the database rules can name its UID. */
    private static synchronized String token(Context c) throws Exception {
        String key = get(c, "fbKey"), refresh = get(c, "fbRefresh");
        String id, next, uid;
        if (refresh.isEmpty()) {
            JSONObject r = call("POST", "https://identitytoolkit.googleapis.com/v1/accounts:signUp?key=" + key, "{\"returnSecureToken\":true}");
            id = r.getString("idToken"); next = r.getString("refreshToken"); uid = r.getString("localId");
        } else {
            JSONObject r = call("POST", "https://securetoken.googleapis.com/v1/token?key=" + key, new JSONObject().put("grant_type", "refresh_token").put("refresh_token", refresh).toString());
            id = r.getString("id_token"); next = r.getString("refresh_token"); uid = r.getString("user_id");
        }
        Store.prefs(c).edit().putString("fbRefresh", next).putString("fbUid", uid).commit();
        return id;
    }

    static String base(Context c) {
        String url = get(c, "fbUrl").replaceAll("/+$", "");
        if (url.isEmpty() && !get(c, "fbProject").isEmpty()) url = "https://" + get(c, "fbProject") + "-default-rtdb.firebaseio.com";
        if (!url.isEmpty() && !url.contains("://")) url = "https://" + url;
        return url;
    }

    static boolean online(Context c) {
        android.net.NetworkInfo n = ((android.net.ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE)).getActiveNetworkInfo();
        return n != null && n.isConnected();
    }

    /** Also remembers whether the last write worked, for the status line. */
    static void write(Context c, String path, JSONObject data) throws Exception {
        boolean good = false;
        try { send(c, path, data); good = true; }
        finally { Store.prefs(c).edit().putBoolean("fbGood", good).apply(); }
    }

    private static void send(Context c, String path, JSONObject data) throws Exception {
        if (!base(c).startsWith("https://") || get(c, "fbKey").isEmpty()) throw new Exception("Firebase URL ও API Key দিন");
        call("PUT", base(c) + "/smsReader/" + path + ".json?auth=" + token(c), data.toString());
    }
}
