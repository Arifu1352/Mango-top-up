package com.mangobd.smsreader;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.Locale;

/** The full record of every payment, with no count limit, plus the TrxIDs already taken. */
final class Seen extends SQLiteOpenHelper {
    private static Seen one;
    private final Context app;
    private Seen(Context c) { super(c, "seen.db", null, 2); app = c; }
    private static synchronized SQLiteDatabase db(Context c) {
        if (one == null) one = new Seen(c.getApplicationContext());
        return one.getWritableDatabase();
    }

    @Override public void onCreate(SQLiteDatabase d) {
        d.execSQL("CREATE TABLE seen (trx TEXT PRIMARY KEY)");
        onUpgrade(d, 1, 2);
    }

    @Override public void onUpgrade(SQLiteDatabase d, int from, int to) {
        d.execSQL("CREATE TABLE IF NOT EXISTS log (trx TEXT PRIMARY KEY, id TEXT, sender TEXT, amount REAL, time INTEGER, status TEXT)");
        d.execSQL("CREATE INDEX IF NOT EXISTS log_time ON log (time)");
        d.execSQL("CREATE INDEX IF NOT EXISTS log_id ON log (id)");
        // bring over what the older version had saved
        try {
            JSONArray h = new JSONArray(Store.prefs(app).getString("history", "[]"));
            for (int i = 0; i < h.length(); i++) write(d, h.optJSONObject(i));
        } catch (org.json.JSONException e) { android.util.Log.w("SmsReader", e); }
    }

    private static void write(SQLiteDatabase d, JSONObject o) {
        if (o == null || o.optString("trx").isEmpty()) return;
        ContentValues s = new ContentValues();
        s.put("trx", o.optString("trx").toUpperCase(Locale.US));
        d.insertWithOnConflict("seen", null, s, SQLiteDatabase.CONFLICT_IGNORE);
        s.put("id", o.optString("id"));
        s.put("sender", o.optString("sender"));
        s.put("amount", o.optDouble("amount", 0));
        s.put("time", o.optLong("time"));
        s.put("status", o.optString("status"));
        d.insertWithOnConflict("log", null, s, SQLiteDatabase.CONFLICT_REPLACE);
    }

    static void add(Context c, JSONObject item) { write(db(c), item); }

    static void mark(Context c, String id, String status) {
        ContentValues v = new ContentValues();
        v.put("status", status);
        db(c).update("log", v, "id = ?", new String[]{id});
    }

    static boolean has(Context c, String trx) {
        try (Cursor r = db(c).rawQuery("SELECT 1 FROM seen WHERE trx = ?", new String[]{trx.toUpperCase(Locale.US)})) {
            return r.moveToFirst();
        }
    }

    /** Newest first. where is SQL with ? marks; max keeps what is loaded at once small. */
    static JSONArray rows(Context c, String where, int max, String... args) {
        JSONArray out = new JSONArray();
        try (Cursor r = db(c).query("log", new String[]{"trx", "id", "sender", "amount", "time", "status"}, where, args, null, null, "time DESC", String.valueOf(max))) {
            while (r.moveToNext())
                out.put(new JSONObject().put("trx", r.getString(0)).put("id", r.getString(1)).put("sender", r.getString(2))
                        .put("amount", r.getDouble(3)).put("time", r.getLong(4)).put("status", r.getString(5)));
        } catch (Exception e) { Store.log(c, "Error: " + e.getMessage()); }
        return out;
    }
}
