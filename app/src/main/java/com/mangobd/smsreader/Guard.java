package com.mangobd.smsreader;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Looks for scam signs. Everything stays on this phone and the message text is never saved. */
final class Guard {
    private static final Pattern LINK = Pattern.compile("(?:https?://|www\\.)[^\\s]+|\\b(?:bit\\.ly|tinyurl\\.com|cutt\\.ly|t\\.me|wa\\.me|is\\.gd)/[^\\s]+", Pattern.CASE_INSENSITIVE);
    private static final Pattern MONEY = Pattern.compile("Trx\\s?ID|Txn\\s?ID|Transaction\\s?ID|received\\s+(?:Tk|BDT)|(?:Tk|BDT)\\s*[0-9,.]+\\s+(?:received|credited|deposited)|a/c.{0,30}credited", Pattern.CASE_INSENSITIVE);
    private static final Pattern ASK_SECRET = Pattern.compile("(?:send|share|tell|reply|পাঠান|বলুন|দিন).{0,25}(?:OTP|PIN|password|ওটিপি|পিন)|(?:OTP|PIN|ওটিপি|পিন).{0,25}(?:পাঠান|বলুন|দিন)", Pattern.CASE_INSENSITIVE);
    private static final Pattern NEGATION = Pattern.compile("never|do not|don't|দিবেন না|দেবেন না|করবেন না|বলবেন না", Pattern.CASE_INSENSITIVE);
    private static final Pattern SCAM = Pattern.compile("lottery|you (?:have )?won|prize|account.{0,20}(?:blocked|suspended)|লটারি|পুরস্কার|অ্যাকাউন্ট.{0,20}বন্ধ|ভুল করে.{0,30}টাকা", Pattern.CASE_INSENSITIVE);

    /** Returns the warning signs, or "" when nothing looks wrong. */
    static String check(Context c, String sender, String body) { return check(c, sender, body, false); }

    private static final Pattern PHONE = Pattern.compile("(\\+?88)?01[3-9][0-9]{8}");
    private static final Pattern CODE = Pattern.compile("(OTP|verification code|ওটিপি)\\D{0,20}\\d{4,8}", Pattern.CASE_INSENSITIVE);

    /** riskyLinksOnly: notifications carry ordinary links all the time. */
    static String check(Context c, String sender, String body, boolean riskyLinksOnly) {
        StringBuilder why = new StringBuilder();
        boolean trusted = SmsReceiver.isTrusted(c, sender);
        if (SmsReceiver.isBlocked(c, sender)) add(why, "ব্ল্যাকলিস্টের প্রেরক");
        if (!trusted && MONEY.matcher(body).find()) add(why, "অচেনা প্রেরক থেকে লেনদেন/ব্যাংক বার্তা");
        if (ASK_SECRET.matcher(body).find() && !NEGATION.matcher(body).find()) add(why, "OTP/PIN চাইছে");
        if (!trusted && SCAM.matcher(body).find()) add(why, "প্রতারণার পরিচিত কথা");
        if (PHONE.matcher(sender.trim()).matches() && CODE.matcher(body).find()) add(why, "ব্যক্তিগত নম্বর থেকে OTP, ভুয়া হতে পারে");
        Matcher m = LINK.matcher(body);
        while (m.find()) {
            String host = m.group().toLowerCase(Locale.US).replaceFirst("^https?://", "").split("[/?#:]")[0].replaceAll("[.,)]+$", "");
            boolean shortened = host.matches("(www\\.)?(bit\\.ly|tinyurl\\.com|cutt\\.ly|is\\.gd)");
            boolean odd = host.contains("xn--") || host.contains("@") || host.matches("[0-9.]+");
            boolean copy = host.matches(".*(bkash|nagad|upay|rocket).*") && !host.matches("(.*\\.)?(bkash\\.com|nagad\\.com\\.bd|upaybd\\.com|dutchbanglabank\\.com)");
            if (shortened || odd || copy || (!trusted && !riskyLinksOnly)) { add(why, "সন্দেহজনক লিংক: " + host); break; }
        }
        return why.toString();
    }

    private static void add(StringBuilder b, String s) { if (b.length() > 0) b.append(", "); b.append(s); }

    /** Saves a warning. A repeat of the same message only raises its count. */
    static void record(Context c, String sender, String body, String why) {
        synchronized (Store.class) {
            try {
                String mark = sender + ":" + body.hashCode();
                JSONArray old = Store.array(c, "alerts"), next = new JSONArray();
                int times = 1;
                for (int i = 0; i < old.length(); i++)
                    if (old.getJSONObject(i).optString("mark").equals(mark)) times += old.getJSONObject(i).optInt("times", 1);
                next.put(new JSONObject().put("mark", mark).put("sender", sender).put("why", why)
                        .put("times", times).put("time", System.currentTimeMillis()));
                for (int i = 0; i < old.length() && next.length() < 100; i++)
                    if (!old.getJSONObject(i).optString("mark").equals(mark)) next.put(old.get(i));
                Store.prefs(c).edit().putString("alerts", next.toString()).commit();
                if (times == 1) { Store.bumpCount(c, "fake"); Notify.warn(c, sender, why); }
            } catch (Exception e) { Store.log(c, "Error: " + e.getMessage()); }
        }
    }
}
