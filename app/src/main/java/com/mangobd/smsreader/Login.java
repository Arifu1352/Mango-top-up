package com.mangobd.smsreader;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;
import java.security.SecureRandom;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/** The app password. Only a salted hash is kept; 5 wrong tries lock it for 5 minutes. */
final class Login {
    static boolean isSet(Context c) { return !Store.prefs(c).getString("pwHash", "").isEmpty(); }

    private static String hash(String password, byte[] salt) throws Exception {
        PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, 20000, 256);
        return Base64.encodeToString(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).getEncoded(), Base64.NO_WRAP);
    }

    static void set(Context c, String password) throws Exception {
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        Store.prefs(c).edit().putString("salt", Base64.encodeToString(salt, Base64.NO_WRAP)).putString("pwHash", hash(password, salt)).commit();
    }

    /** Returns null when the password is right, otherwise what to tell the person. */
    static String check(Context c, String password) {
        SharedPreferences p = Store.prefs(c);
        if (System.currentTimeMillis() < p.getLong("lockedUntil", 0)) return "অনেকবার ভুল হয়েছে, ৫ মিনিট পরে চেষ্টা করুন";
        try {
            if (hash(password, Base64.decode(p.getString("salt", ""), Base64.NO_WRAP)).equals(p.getString("pwHash", ""))) {
                p.edit().remove("wrong").commit();
                return null;
            }
        } catch (Exception e) { return "Error: " + e.getMessage(); }
        int wrong = p.getInt("wrong", 0) + 1;
        Store.log(c, "ভুল পাসওয়ার্ড দিয়ে প্রবেশের চেষ্টা");
        p.edit().putInt("wrong", wrong % 5).putLong("lockedUntil", wrong >= 5 ? System.currentTimeMillis() + 300000 : 0).commit();
        return "ভুল পাসওয়ার্ড";
    }
}
