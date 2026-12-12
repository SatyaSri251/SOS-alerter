package org.sosalerter.app.safety;

import android.Manifest;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.telephony.SmsManager;

import androidx.core.content.ContextCompat;

import org.sosalerter.app.SessionManager;
import org.sosalerter.app.data.db.AppDatabase;
import org.sosalerter.app.data.db.entity.Contact;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Sends SMS alerts for journeys, check-ins and queued messages, tracks sent/delivered
 * status per contact and queues messages when the network is unavailable.
 */
public final class SmsHelper {
    private SmsHelper() {}

    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static long lastFlush = 0;

    public interface Result { void done(int sent, int queued, int noContacts); }

    /** Status ranking so a later "SENT" never overwrites "DELIVERED" / "RESPONDED". */
    public static int rank(String status) {
        if (status == null) return 0;
        switch (status) {
            case "FAILED": return 1;
            case "QUEUED": return 1;
            case "SENT": return 2;
            case "DELIVERED": return 3;
            case "CALLING": return 4;
            case "RESPONDED": return 5;
            default: return 0;
        }
    }

    public static void promote(Context c, String phone, String status) {
        String cur = SafetyPrefs.getResponse(c, phone);
        if (rank(status) >= rank(cur) || "FAILED".equals(cur) || "QUEUED".equals(cur)) {
            SafetyPrefs.setResponse(c, phone, status);
        }
    }

    public static boolean hasSmsPermission(Context c) {
        return ContextCompat.checkSelfPermission(c, Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED;
    }

    public static String userName(Context c) {
        String n = new SessionManager(c).getUserName();
        return (n == null || n.trim().isEmpty()) ? "The user" : n.trim();
    }

    public static String locationText(Context c) {
        double lat = SafetyPrefs.getFixLat(c);
        double lng = SafetyPrefs.getFixLng(c);
        if (Double.isNaN(lat) || Double.isNaN(lng)) return "Location unavailable";
        long ageSec = Math.max(0, (System.currentTimeMillis() - SafetyPrefs.getFixTime(c)) / 1000L);
        String age = ageSec < 90 ? ageSec + "s" : (ageSec / 60) + "m";
        return DeviceStatus.mapLink(lat, lng) + " (" + age + " ago)";
    }

    /** Sends [message] to every contact that has [perm]; runs on a background thread. */
    public static void sendToContacts(final Context ctx, final int perm, final String message,
                                      final String kind, final Result cb) {
        final Context c = ctx.getApplicationContext();
        IO.execute(() -> {
            List<Contact> contacts = AppDatabase.getDatabase(c).contactDao().getAllContactsSync();
            List<String> phones = new ArrayList<>();
            if (contacts != null) {
                for (Contact ct : contacts) {
                    if (SafetyPrefs.allows(c, ct.getId(), perm)) phones.add(ct.getPhoneNumber());
                }
            }
            if (phones.isEmpty()) {
                if (cb != null) cb.done(0, 0, 1);
                return;
            }
            SafetyPrefs.sp(c).edit().putLong("last_alert_t", System.currentTimeMillis()).apply();
            int sent = 0, queued = 0;
            boolean permOk = hasSmsPermission(c);
            for (String p : phones) {
                if (permOk && sendSms(c, p, message, kind)) {
                    sent++;
                } else {
                    queued++;
                    List<String> single = new ArrayList<>();
                    single.add(p);
                    SafetyPrefs.enqueue(c, message, single);
                    SafetyPrefs.setResponse(c, p, "QUEUED");
                }
            }
            SafetyPrefs.addEvent(c, SafetyPrefs.EV_ALERT, kind,
                    sent + " sent, " + queued + " queued");
            if (cb != null) cb.done(sent, queued, 0);
        });
    }

    /** Low level send with sent/delivered tracking. Returns false if sending threw. */
    public static boolean sendSms(Context c, String phone, String message, String kind) {
        try {
            SmsManager sm = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S
                    ? c.getSystemService(SmsManager.class) : SmsManager.getDefault();
            ArrayList<String> parts = sm.divideMessage(message);
            ArrayList<PendingIntent> sentPIs = new ArrayList<>();
            ArrayList<PendingIntent> delPIs = new ArrayList<>();
            for (int i = 0; i < parts.size(); i++) {
                sentPIs.add(statusIntent(c, phone, message, kind, "SENT"));
                delPIs.add(statusIntent(c, phone, message, kind, "DELIVERED"));
            }
            SafetyPrefs.setResponse(c, phone, "NONE");
            if (parts.size() > 1) {
                sm.sendMultipartTextMessage(phone, null, parts, sentPIs, delPIs);
            } else {
                sm.sendTextMessage(phone, null, message, sentPIs.get(0), delPIs.get(0));
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public static PendingIntent deliveredIntent(Context c, String phone, String message, String kind) {
        return statusIntent(c, phone, message, kind, "DELIVERED");
    }

    private static PendingIntent statusIntent(Context c, String phone, String message, String kind, String stage) {
        Intent i = new Intent(c, SmsStatusReceiver.class);
        i.setAction("org.sosalerter.app.SMS_" + stage);
        i.putExtra("phone", phone);
        i.putExtra("message", message);
        i.putExtra("kind", kind);
        i.putExtra("stage", stage);
        int code = (int) (System.nanoTime() & 0x7fffffff);
        return PendingIntent.getBroadcast(c, code, i,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    /** Re-sends everything that was queued while offline. Safe to call repeatedly. */
    public static void flushQueue(final Context ctx) {
        final Context c = ctx.getApplicationContext();
        IO.execute(() -> {
            long now = System.currentTimeMillis();
            if (now - lastFlush < 20_000L) return;
            List<SafetyPrefs.Queued> q = SafetyPrefs.getQueue(c);
            if (q.isEmpty() || !hasSmsPermission(c)) return;
            lastFlush = now;
            SafetyPrefs.clearQueue(c);
            int n = 0;
            for (SafetyPrefs.Queued item : q) {
                for (String p : item.phones) {
                    if (sendSms(c, p, item.message, "QUEUED")) {
                        n++;
                    } else {
                        List<String> single = new ArrayList<>();
                        single.add(p);
                        SafetyPrefs.enqueue(c, item.message, single);
                    }
                }
            }
            if (n > 0) {
                SafetyPrefs.addEvent(c, SafetyPrefs.EV_QUEUE, "Queued alerts sent", n + "");
            }
        });
    }
}
