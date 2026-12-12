package org.sosalerter.app.safety;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.telephony.SmsManager;

import java.util.ArrayList;
import java.util.List;

/** Receives sent / delivered reports for SMS sent through {@link SmsHelper}. */
public class SmsStatusReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        String phone = intent.getStringExtra("phone");
        String stage = intent.getStringExtra("stage");
        String message = intent.getStringExtra("message");
        if (phone == null || stage == null) return;
        int code = getResultCode();
        if ("SENT".equals(stage)) {
            if (code == Activity.RESULT_OK) {
                SmsHelper.promote(context, phone, "SENT");
            } else {
                // No service / radio off / generic failure: keep it for when the network returns.
                if (code == SmsManager.RESULT_ERROR_NO_SERVICE || code == SmsManager.RESULT_ERROR_RADIO_OFF
                        || code == SmsManager.RESULT_ERROR_GENERIC_FAILURE) {
                    if (message != null) {
                        List<String> single = new ArrayList<>();
                        single.add(phone);
                        SafetyPrefs.enqueue(context, message, single);
                    }
                    SafetyPrefs.setResponse(context, phone, "QUEUED");
                } else {
                    SafetyPrefs.setResponse(context, phone, "FAILED");
                }
            }
        } else if ("DELIVERED".equals(stage) && code == Activity.RESULT_OK) {
            SmsHelper.promote(context, phone, "DELIVERED");
        }
    }
}
