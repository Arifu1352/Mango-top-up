package com.mangobd.smsreader;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.util.Locale;

/** Remembers the last 50,000 TrxIDs in a small database, so an old SMS is not sent again. */
final class Seen extends SQLiteOpenHelper {
    private static Seen one;
    private Seen(Context c) { super(c, "seen.db", null, 1); }
    private static synchronized SQLiteDatabase db(Context c) {
        if (one == null) one = new Seen(c.getApplicationContext());
        return one.getWritableDatabase();
    }

    @Override public void onCreate(SQLiteDatabase d) { d.execSQL("CREATE TABLE seen (trx TEXT PRIMARY KEY)"); }
    @Override public void onUpgrade(SQLiteDatabase d, int from, int to) { }

    static void add(Context c, String trx) {
        ContentValues v = new ContentValues();
        v.put("trx", trx.toUpperCase(Locale.US));
        db(c).insertWithOnConflict("seen", null, v, SQLiteDatabase.CONFLICT_IGNORE);
        db(c).execSQL("DELETE FROM seen WHERE rowid <= (SELECT MAX(rowid) FROM seen) - 50000");
    }

    static boolean has(Context c, String trx) {
        try (Cursor r = db(c).rawQuery("SELECT 1 FROM seen WHERE trx = ?", new String[]{trx.toUpperCase(Locale.US)})) {
            return r.moveToFirst();
        }
    }
}
