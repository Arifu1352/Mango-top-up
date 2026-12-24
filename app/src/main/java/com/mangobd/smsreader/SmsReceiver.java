package com.mangobd.smsreader;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.provider.Telephony;
import android.telephony.SmsMessage;
import org.json.JSONObject;
import java.util.Locale;
import java.util.regex.Pattern;

public class SmsReceiver extends BroadcastReceiver {
    // Only payment messages leave the phone: a payment sender AND a transaction id. OTPs and personal SMS are ignored.
    private static final Pattern TRX = Pattern.compile("(Trx\\s?ID|Txn\\s?ID|Transaction\\s?ID)", Pattern.CASE_INSENSITIVE);

    static boolean isPayment(String sender, String body) {
        String s = sender.toLowerCase(Locale.US);
        boolean known = s.equals("bkash") || s.equals("nagad") || s.equals("16216") || s.equals("upay");
        return known && TRX.matcher(body).find();
    }

    @Override public void onReceive(Context context, Intent intent) {
        if (!Telephony.Sms.Intents.SMS_RECEIVED_ACTION.equals(intent.getAction())) return;
        SmsMessage[] parts = Telephony.Sms.Intents.getMessagesFromIntent(intent);
        if (parts == null || parts.length == 0) return;
        String sender = String.valueOf(parts[0].getOriginatingAddress());
        StringBuilder body = new StringBuilder();
        for (SmsMessage p : parts) body.append(p.getMessageBody());
        if (!isPayment(sender, body.toString())) return;
        try {
            Store.add(context, new JSONObject().put("sender", sender).put("body", body.toString()));
            SendJob.schedule(context);
            Notify.show(context);
        } catch (Exception e) { Store.log(context, "Error: " + e.getMessage()); }
    }
}
