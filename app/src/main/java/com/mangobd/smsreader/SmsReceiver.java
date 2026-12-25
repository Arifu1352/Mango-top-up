package com.mangobd.smsreader;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.provider.Telephony;
import android.telephony.SmsMessage;
import org.json.JSONObject;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class SmsReceiver extends BroadcastReceiver {
    // Only payment messages leave the phone: a payment sender AND a transaction id. OTPs and personal SMS are ignored.
    private static final Pattern TRX = Pattern.compile("(Trx\\s?ID|Txn\\s?ID|Transaction\\s?ID)", Pattern.CASE_INSENSITIVE);

    private static final Pattern ID = Pattern.compile("(?:Trx\\s?ID|Txn\\s?ID|Transaction\\s?ID)\\s*[:#]?\\s*([A-Za-z0-9]{6,20})", Pattern.CASE_INSENSITIVE);

    /** The four payment services plus the sender IDs the owner added. */
    static boolean isBuiltIn(String sender) {
        String s = sender.trim().toLowerCase(Locale.US);
        return s.equals("bkash") || s.equals("nagad") || s.equals("16216") || s.equals("upay");
    }

    static boolean isTrusted(Context c, String sender) {
        String s = sender.trim().toLowerCase(Locale.US);
        if (s.equals("bkash") || s.equals("nagad") || s.equals("16216") || s.equals("upay")) return true;
        for (String one : list(c, "white")) if (s.equals(one)) return true;
        return false;
    }

    /** A comma or line separated setting as lower case items. */
    private static java.util.List<String> list(Context c, String name) {
        java.util.List<String> out = new java.util.ArrayList<>();
        for (String one : Store.prefs(c).getString(name, "").split("[,\n]"))
            if (!one.trim().isEmpty()) out.add(one.trim().toLowerCase(Locale.US));
        return out;
    }

    static boolean isBlocked(Context c, String sender) {
        return list(c, "blockNum").contains(sender.trim().toLowerCase(Locale.US));
    }

    private static final Pattern BANK = Pattern.compile("credited|deposited|জমা", Pattern.CASE_INSENSITIVE);
    private static final Pattern OTP = Pattern.compile("(OTP|verification code|ওটিপি)\\D{0,20}\\d{4,8}", Pattern.CASE_INSENSITIVE);

    static boolean isPayment(Context c, String sender, String body) {
        if (isBlocked(c, sender) || OTP.matcher(body).find()) return false;
        boolean payment = TRX.matcher(body).find();
        // bank SMS often has no TrxID; off unless the owner turns it on, and only for senders the owner added
        boolean bank = !payment && Store.prefs(c).getBoolean("sendBank", false)
                && list(c, "white").contains(sender.trim().toLowerCase(Locale.US)) && BANK.matcher(body).find();
        if (!isTrusted(c, sender) || !(bank || (payment && Store.prefs(c).getBoolean("sendPay", true)))) return false;
        String text = body.toLowerCase(Locale.US);
        for (String word : list(c, "block")) if (text.contains(word)) return false;
        java.util.List<String> need = list(c, "need");
        if (need.isEmpty()) return true;
        for (String word : need) if (text.contains(word)) return true;
        return false;
    }

    /** TrxID, or for a bank SMS without one, a mark made from the whole text. */
    private static String key(Matcher m, String body) { return m.find() ? m.group(1) : "B" + Integer.toHexString(body.hashCode()); }

    /** Picks up payment SMS of the last 24 hours that were missed, e.g. while the app was force stopped. */
    static int scanInbox(Context c) {
        int found = 0;
        try (Cursor r = c.getContentResolver().query(Telephony.Sms.Inbox.CONTENT_URI, new String[]{"address", "body", "date"},
                "date > ?", new String[]{String.valueOf(System.currentTimeMillis() - 86400000L)}, "date ASC")) {
            while (r != null && r.moveToNext()) {
                String sender = String.valueOf(r.getString(0)), body = String.valueOf(r.getString(1));
                if (!isPayment(c, sender, body)) continue;
                Matcher m = ID.matcher(body);
                // only SMS newer than the last known balance can be checked against it
                long at = r.getLong(2);
                if (at > Store.prefs(c).getLong(Balance.name(sender) + "_time", Long.MAX_VALUE)) {
                    Matcher t = ID.matcher(body);
                    if (t.find() && Store.hasTrx(c, t.group(1))) continue;
                    String wrong = Balance.check(c, sender, body, at);
                    if (wrong != null) { Balance.hold(c, new JSONObject().put("sender", sender).put("body", body).put("smsTime", at), wrong); continue; }
                }
                if (Store.addIfNew(c, new JSONObject().put("sender", sender).put("body", body).put("smsTime", r.getLong(2)), key(m, body))) found++;
            }
        } catch (Exception e) { Store.log(c, "Error: " + e.getMessage()); }
        if (found > 0) SendJob.schedule(c);
        return found;
    }

    @Override public void onReceive(Context context, Intent intent) {
        if (!Telephony.Sms.Intents.SMS_RECEIVED_ACTION.equals(intent.getAction())) return;
        SmsMessage[] parts = Telephony.Sms.Intents.getMessagesFromIntent(intent);
        if (parts == null || parts.length == 0) return;
        String sender = String.valueOf(parts[0].getOriginatingAddress());
        StringBuilder body = new StringBuilder();
        for (SmsMessage p : parts) body.append(p.getMessageBody());
        String text = body.toString();
        String why = Guard.check(context, sender, text);
        if (!why.isEmpty()) Guard.record(context, sender, text, why);
        if (isTrusted(context, sender) && !isBlocked(context, sender)) {
            Matcher t = ID.matcher(text);
            if (t.find() && Store.hasTrx(context, t.group(1))) { Store.bumpCount(context, "dup"); return; }
            String wrong = Balance.check(context, sender, text, parts[0].getTimestampMillis());
            if (wrong != null) {
                try { Balance.hold(context, new JSONObject().put("sender", sender).put("body", text).put("smsTime", parts[0].getTimestampMillis()), wrong); }
                catch (Exception e) { Store.log(context, "Error: " + e.getMessage()); }
                return;
            }
        }
        if (!isPayment(context, sender, text)) {
            if (why.isEmpty()) Store.bumpCount(context, "spam"); // counted only, never stored or sent
            return;
        }
        try {
            Matcher m = ID.matcher(text);
            JSONObject sms = new JSONObject().put("sender", sender).put("body", text).put("smsTime", parts[0].getTimestampMillis());
            if (!Store.addIfNew(context, sms, key(m, text))) { Store.log(context, "Duplicate SMS skipped"); return; }
            SendJob.schedule(context);
            Notify.show(context);
        } catch (Exception e) { Store.log(context, "Error: " + e.getMessage()); }
    }
}
