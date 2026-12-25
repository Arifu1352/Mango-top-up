package com.mangobd.smsreader;

import org.json.JSONObject;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Adds trxId, amount, method and senderNumber, read from the SMS text, to what the server receives. */
final class Fields {
    private static final Pattern TRX = Pattern.compile("(?:TrxID|TxnID|Txn\\s?ID|Trx\\s?ID|Transaction\\s?ID)\\s*[:\\-]?\\s*([A-Z0-9]{6,})", Pattern.CASE_INSENSITIVE);
    private static final Pattern AMOUNT = Pattern.compile("(?:Tk|BDT|৳)\\.?\\s*([0-9][0-9,]*(?:\\.[0-9]{1,2})?)", Pattern.CASE_INSENSITIVE);
    private static final Pattern FROM = Pattern.compile("(?:from|Sender)\\s*:?\\s*(?:A/C\\s*:?\\s*)?(?<![0-9])(01[3-9][0-9]{8})(?![0-9])", Pattern.CASE_INSENSITIVE);

    static void add(JSONObject data) throws Exception {
        String body = data.optString("body"), sender = data.optString("sender").trim().toLowerCase(Locale.US);
        Matcher t = TRX.matcher(body), a = AMOUNT.matcher(body), f = FROM.matcher(body);
        data.put("trxId", t.find() ? t.group(1) : "");
        data.put("amount", a.find() ? Double.parseDouble(a.group(1).replace(",", "")) : 0);
        data.put("method", sender.equals("16216") ? "rocket" : sender);
        data.put("senderNumber", f.find() ? f.group(1) : "");
    }
}
