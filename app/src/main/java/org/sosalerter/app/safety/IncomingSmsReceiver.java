package org.sosalerter.app.safety;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.provider.Telephony;
import android.telephony.SmsMessage;

import org.sosalerter.app.data.db.AppDatabase;
import org.sosalerter.app.data.db.entity.Contact;

import java.util.List;

/**
 * Optional: when RECEIVE_SMS is granted, a reply from a trusted contact within 6 hours of an
 * alert marks that contact as "Responded". Message text is never stored.
 */
public class IncomingSmsReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(final Context context, Intent intent) {
        if (!Telephony.Sms.Intents.SMS_RECEIVED_ACTION.equals(intent.getAction())) return;
        long lastAlert = SafetyPrefs.sp(context).getLong("last_alert_t", 0L);
        if (System.currentTimeMillis() - lastAlert > 6L * 60 * 60 * 1000) return;
        SmsMessage[] msgs = Telephony.Sms.Intents.getMessagesFromIntent(intent);
        if (msgs == null || msgs.length == 0) return;
        final String from = SafetyPrefs.normalize(msgs[0].getOriginatingAddress());
        if (from.isEmpty()) return;
        final PendingResult pr = goAsync();
        new Thread(() -> {
            try {
                List<Contact> contacts = AppDatabase.getDatabase(context).contactDao().getAllContactsSync();
                if (contacts != null) {
                    for (Contact c : contacts) {
                        if (SafetyPrefs.normalize(c.getPhoneNumber()).equals(from)) {
                            SafetyPrefs.setResponse(context, c.getPhoneNumber(), "RESPONDED");
                            SafetyPrefs.addEvent(context, SafetyPrefs.EV_ALERT, c.getName(), "RESPONDED");
                        }
                    }
                }
            } finally {
                pr.finish();
            }
        }).start();
    }
}
