package org.sosalerter.app.safety;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.VibrationEffect;
import android.os.Vibrator;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

import org.sosalerter.app.MainActivity;
import org.sosalerter.app.R;
import org.sosalerter.app.SafetyPromptActivity;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Foreground service that runs the Safety Check-in timer and Live Journey tracking
 * (location sharing, ETA overdue detection, arrival detection, route-deviation detection).
 * All state lives in {@link SafetyPrefs} so screens can simply read it.
 */
public class SafetyMonitorService extends Service implements LocationListener {

    public static final String ACTION_SYNC = "org.sosalerter.app.safety.SYNC";
    public static final String ACTION_SAFE = "org.sosalerter.app.safety.SAFE";
    public static final String ACTION_EXTEND = "org.sosalerter.app.safety.EXTEND";
    public static final String ACTION_HELP = "org.sosalerter.app.safety.HELP";
    public static final String ACTION_STOP_ALL = "org.sosalerter.app.safety.STOP_ALL";
    public static final String EXTRA_MINUTES = "minutes";

    private static final String CH_MONITOR = "safeline_monitor";
    private static final String CH_PROMPT = "safeline_prompt";
    private static final int ID_MONITOR = 7101;
    private static final int ID_PROMPT = 7102;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private LocationManager lm;
    private PowerManager.WakeLock wakeLock;
    private boolean listening = false;
    private long lastNotif = 0;
    private int tickCount = 0;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            try { onTick(); } catch (Exception ignored) {}
            handler.postDelayed(this, 1000L);
        }
    };

    // ------------------------------------------------------------------ static helpers (for screens)
    public static void sync(Context c) {
        Intent i = new Intent(c, SafetyMonitorService.class).setAction(ACTION_SYNC);
        ContextCompat.startForegroundService(c, i);
    }

    public static void startCheckIn(Context c, int minutes) {
        long now = System.currentTimeMillis();
        SafetyPrefs.setCheckIn(c, now + minutes * 60_000L, minutes * 60_000L);
        SafetyPrefs.addEvent(c, SafetyPrefs.EV_CHECKIN, "Check-in started", minutes + " min");
        sync(c);
    }

    public static void cancelCheckIn(Context c) {
        SafetyPrefs.setCheckIn(c, 0, 0);
        SafetyPrefs.addEvent(c, SafetyPrefs.EV_CHECKIN, "Check-in cancelled", "");
        sync(c);
    }

    public static void send(Context c, String action, int minutes) {
        Intent i = new Intent(c, SafetyMonitorService.class).setAction(action).putExtra(EXTRA_MINUTES, minutes);
        ContextCompat.startForegroundService(c, i);
    }

    // ------------------------------------------------------------------ lifecycle
    @Override
    public void onCreate() {
        super.onCreate();
        lm = (LocationManager) getSystemService(LOCATION_SERVICE);
        createChannels();
    }

    @Nullable @Override public IBinder onBind(Intent intent) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!enterForeground()) {
            stopSelf();
            return START_NOT_STICKY;
        }
        String action = intent == null ? ACTION_SYNC : intent.getAction();
        int minutes = intent == null ? 15 : intent.getIntExtra(EXTRA_MINUTES, 15);
        if (ACTION_SAFE.equals(action)) handleSafe();
        else if (ACTION_EXTEND.equals(action)) handleExtend(minutes);
        else if (ACTION_HELP.equals(action)) handleHelp();
        else if (ACTION_STOP_ALL.equals(action)) {
            SafetyPrefs.setCheckIn(this, 0, 0);
            if (SafetyPrefs.isJourneyActive(this)) endJourney(false);
            SafetyPrefs.setPrompt(this, "", 0);
        }
        refresh();
        return START_STICKY;
    }

    private boolean enterForeground() {
        try {
            Notification n = buildMonitorNotification();
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(ID_MONITOR, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
            } else {
                startForeground(ID_MONITOR, n);
            }
            return true;
        } catch (Exception e) {
            // Must still satisfy startForegroundService(); retry once without an explicit type.
            try {
                startForeground(ID_MONITOR, buildMonitorNotification());
                return true;
            } catch (Exception e2) {
                return false;
            }
        }
    }

    /** Starts / stops the ticker, wake lock and location updates depending on what is active. */
    private void refresh() {
        boolean active = isAnythingActive();
        handler.removeCallbacks(tick);
        if (!active) {
            stopListening();
            releaseWakeLock();
            stopForeground(true);
            stopSelf();
            return;
        }
        acquireWakeLock();
        if (SafetyPrefs.isJourneyActive(this)) startListening(); else stopListening();
        handler.post(tick);
    }

    private boolean isAnythingActive() {
        return SafetyPrefs.getCheckInEnd(this) > 0
                || SafetyPrefs.isJourneyActive(this)
                || SafetyPrefs.getPromptAt(this) > 0;
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        stopListening();
        releaseWakeLock();
        super.onDestroy();
    }

    // ------------------------------------------------------------------ ticking
    private void onTick() {
        long now = System.currentTimeMillis();
        tickCount++;

        long promptAt = SafetyPrefs.getPromptAt(this);
        if (promptAt > 0) {
            if (now >= promptAt + SafetyPrefs.PROMPT_GRACE_MS) {
                escalate(SafetyPrefs.getPromptType(this), false);
                refresh();
                return;
            }
        } else {
            long ciEnd = SafetyPrefs.getCheckInEnd(this);
            if (ciEnd > 0 && now >= ciEnd) {
                raisePrompt("CHECKIN");
            } else if (SafetyPrefs.isJourneyActive(this)) {
                long eta = SafetyPrefs.getJourneyEta(this);
                if (now >= eta) {
                    if (SafetyPrefs.journeyHasDestination(this)) {
                        raisePrompt("JOURNEY");
                    } else {
                        // share-only mode: simply finish when the time is up
                        endJourney(true);
                        refresh();
                        return;
                    }
                }
            }
        }

        // periodic live-location SMS
        if (SafetyPrefs.isJourneyActive(this)) {
            int every = SafetyPrefs.getJourneyShareMin(this);
            if (every > 0 && now - SafetyPrefs.getJourneyLastShare(this) >= every * 60_000L) {
                SafetyPrefs.setJourneyLastShare(this, now);
                sendJourneyUpdate();
            }
        }

        if (now - lastNotif >= 5000L || promptAt > 0) {
            lastNotif = now;
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(ID_MONITOR, buildMonitorNotification());
        }
    }

    // ------------------------------------------------------------------ prompts
    private void raisePrompt(String type) {
        long now = System.currentTimeMillis();
        SafetyPrefs.setPrompt(this, type, now);
        SafetyPrefs.addEvent(this, "DEVIATION".equals(type) ? SafetyPrefs.EV_DEVIATION
                : ("JOURNEY".equals(type) ? SafetyPrefs.EV_JOURNEY : SafetyPrefs.EV_CHECKIN),
                getString(R.string.ev_prompt_shown), type);
        vibrate();

        Intent open = new Intent(this, SafetyPromptActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 11, open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        Notification n = new NotificationCompat.Builder(this, CH_PROMPT)
                .setSmallIcon(R.drawable.ic_shield)
                .setContentTitle(getString(R.string.prompt_title))
                .setContentText(promptText(type))
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setFullScreenIntent(pi, true)
                .setContentIntent(pi)
                .setAutoCancel(false)
                .setOngoing(true)
                .addAction(0, getString(R.string.prompt_im_safe), servicePI(ACTION_SAFE, 0, 21))
                .build();
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) nm.notify(ID_PROMPT, n);
        try { startActivity(open); } catch (Exception ignored) {}
    }

    private String promptText(String type) {
        if ("DEVIATION".equals(type)) return getString(R.string.prompt_deviation_text);
        if ("JOURNEY".equals(type)) return getString(R.string.prompt_journey_text);
        return getString(R.string.prompt_checkin_text);
    }

    private void clearPromptUi() {
        SafetyPrefs.setPrompt(this, "", 0);
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) nm.cancel(ID_PROMPT);
        sendBroadcast(new Intent(SafetyPromptActivity.ACTION_CLOSE).setPackage(getPackageName()));
    }

    private void handleSafe() {
        String type = SafetyPrefs.getPromptType(this);
        long now = System.currentTimeMillis();
        if ("CHECKIN".equals(type)) {
            SafetyPrefs.setCheckIn(this, 0, 0);
            SafetyPrefs.addEvent(this, SafetyPrefs.EV_CHECKIN, getString(R.string.ev_checkin_safe), "");
        } else if ("JOURNEY".equals(type)) {
            SafetyPrefs.setJourneyEta(this, now + 15 * 60_000L);
            SafetyPrefs.addEvent(this, SafetyPrefs.EV_JOURNEY, getString(R.string.ev_eta_extended), "15 min");
        } else if ("DEVIATION".equals(type)) {
            SafetyPrefs.setDeviationSnooze(this, now + 10 * 60_000L);
            SafetyPrefs.setDeviationCount(this, 0);
            SafetyPrefs.addEvent(this, SafetyPrefs.EV_DEVIATION, getString(R.string.ev_deviation_safe), "");
        }
        clearPromptUi();
    }

    private void handleExtend(int minutes) {
        long now = System.currentTimeMillis();
        String type = SafetyPrefs.getPromptType(this);
        if (type.isEmpty()) {
            // extend from the check-in screen while the timer is running
            long end = SafetyPrefs.getCheckInEnd(this);
            if (end > 0) SafetyPrefs.setCheckIn(this, end + minutes * 60_000L,
                    SafetyPrefs.getCheckInTotal(this) + minutes * 60_000L);
            return;
        }
        if ("CHECKIN".equals(type)) {
            SafetyPrefs.setCheckIn(this, now + minutes * 60_000L, minutes * 60_000L);
            SafetyPrefs.addEvent(this, SafetyPrefs.EV_CHECKIN, getString(R.string.ev_checkin_extended), minutes + " min");
            clearPromptUi();
        } else {
            handleSafe();
        }
    }

    private void handleHelp() {
        String type = SafetyPrefs.getPromptType(this);
        escalate(type.isEmpty() ? "CHECKIN" : type, true);
    }

    /** Alerts trusted contacts (no response in time, or the user asked for help). */
    private void escalate(String type, boolean userRequested) {
        String name = SmsHelper.userName(this);
        String loc = SmsHelper.locationText(this);
        String dest = SafetyPrefs.getJourneyDest(this);
        if (dest.isEmpty()) dest = "their destination";
        String msg;
        int perm;
        if (userRequested) {
            msg = "HELP NEEDED: " + name + " has asked for help via SafeLine. Location: " + loc;
            perm = "CHECKIN".equals(type) ? SafetyPrefs.PERM_CHECKIN : SafetyPrefs.PERM_JOURNEY;
        } else if ("CHECKIN".equals(type)) {
            msg = "SAFETY ALERT: " + name + " did not respond to a safety check-in. Last location: " + loc
                    + ". Please try to reach them.";
            perm = SafetyPrefs.PERM_CHECKIN;
        } else if ("DEVIATION".equals(type)) {
            msg = "SAFETY ALERT: " + name + " went off the planned route to " + dest
                    + " and did not respond. Last location: " + loc;
            perm = SafetyPrefs.PERM_JOURNEY;
        } else {
            msg = "SAFETY ALERT: " + name + " has not completed their journey to " + dest
                    + " (expected by " + hhmm(SafetyPrefs.getJourneyEta(this)) + "). Last location: " + loc;
            perm = SafetyPrefs.PERM_JOURNEY;
        }
        SmsHelper.sendToContacts(this, perm, msg, userRequested ? "Help requested" : "Missed " + type.toLowerCase(Locale.US), null);
        SafetyPrefs.addEvent(this, SafetyPrefs.EV_ALERT,
                userRequested ? getString(R.string.ev_help_requested) : getString(R.string.ev_no_response), type);
        if ("CHECKIN".equals(type)) SafetyPrefs.setCheckIn(this, 0, 0);
        if ("JOURNEY".equals(type)) SafetyPrefs.setJourneyEta(this, System.currentTimeMillis() + 30 * 60_000L);
        if ("DEVIATION".equals(type)) {
            SafetyPrefs.setDeviationSnooze(this, System.currentTimeMillis() + 30 * 60_000L);
            SafetyPrefs.setDeviationCount(this, 0);
        }
        clearPromptUi();
    }

    // ------------------------------------------------------------------ journey
    private void sendJourneyUpdate() {
        String name = SmsHelper.userName(this);
        String dest = SafetyPrefs.getJourneyDest(this);
        String msg = "LIVE UPDATE: " + name + (dest.isEmpty() ? " is sharing their location."
                : " is travelling to " + dest + ".")
                + " ETA " + hhmm(SafetyPrefs.getJourneyEta(this)) + ". Now at: " + SmsHelper.locationText(this);
        SmsHelper.sendToContacts(this, SafetyPrefs.PERM_JOURNEY, msg, "Journey update", null);
    }

    private void endJourney(boolean completedByTimer) {
        String name = SmsHelper.userName(this);
        String dest = SafetyPrefs.getJourneyDest(this);
        if (completedByTimer && SafetyPrefs.isShareArrival(this)) {
            SmsHelper.sendToContacts(this, SafetyPrefs.PERM_JOURNEY,
                    name + " has stopped sharing their live location.", "Journey ended", null);
        }
        SafetyPrefs.endJourney(this);
        SafetyPrefs.addEvent(this, SafetyPrefs.EV_JOURNEY, getString(R.string.ev_journey_ended), dest);
    }

    private void onArrived() {
        String name = SmsHelper.userName(this);
        String dest = SafetyPrefs.getJourneyDest(this);
        if (SafetyPrefs.isShareArrival(this)) {
            SmsHelper.sendToContacts(this, SafetyPrefs.PERM_JOURNEY,
                    name + " has arrived safely at " + (dest.isEmpty() ? "their destination" : dest) + ".",
                    "Arrived", null);
        }
        SafetyPrefs.endJourney(this);
        SafetyPrefs.addEvent(this, SafetyPrefs.EV_JOURNEY, getString(R.string.ev_arrived), dest);
        clearPromptUi();
        refresh();
    }

    @Override
    public void onLocationChanged(@NonNull Location loc) {
        SafetyPrefs.saveLastFix(this, loc.getLatitude(), loc.getLongitude(), loc.getAccuracy(), System.currentTimeMillis());
        if (!SafetyPrefs.isJourneyActive(this) || !SafetyPrefs.journeyHasDestination(this)) return;

        double dLat = SafetyPrefs.getJourneyDestLat(this), dLng = SafetyPrefs.getJourneyDestLng(this);
        double toDest = GeoUtil.distance(loc.getLatitude(), loc.getLongitude(), dLat, dLng);
        if (toDest <= Math.max(150.0, loc.getAccuracy())) {
            onArrived();
            return;
        }

        long now = System.currentTimeMillis();
        if (SafetyPrefs.getPromptAt(this) > 0 || now < SafetyPrefs.getDeviationSnooze(this)) return;
        double sLat = SafetyPrefs.getJourneyStartLat(this), sLng = SafetyPrefs.getJourneyStartLng(this);
        if (Double.isNaN(sLat) || Double.isNaN(sLng)) return;
        double routeLen = GeoUtil.distance(sLat, sLng, dLat, dLng);
        double corridor = Math.max(400.0, Math.min(2500.0, routeLen * 0.30));
        double off = GeoUtil.distanceToSegment(loc.getLatitude(), loc.getLongitude(), sLat, sLng, dLat, dLng);
        int count = SafetyPrefs.getDeviationCount(this);
        if (off > corridor && loc.getAccuracy() < 150f) {
            count++;
            SafetyPrefs.setDeviationCount(this, count);
            if (count >= 6) {
                SafetyPrefs.setDeviationCount(this, 0);
                raisePrompt("DEVIATION");
            }
        } else if (count != 0) {
            SafetyPrefs.setDeviationCount(this, 0);
        }
    }

    @Override public void onProviderEnabled(@NonNull String provider) {}
    @Override public void onProviderDisabled(@NonNull String provider) {}
    @Override @SuppressWarnings("deprecation")
    public void onStatusChanged(String provider, int status, Bundle extras) {}

    private void startListening() {
        if (listening || lm == null) return;
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
                && ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        try {
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 5000L, 10f, this, Looper.getMainLooper());
                listening = true;
            }
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 10000L, 20f, this, Looper.getMainLooper());
                listening = true;
            }
        } catch (SecurityException ignored) {
        } catch (Exception ignored) {
        }
    }

    private void stopListening() {
        if (lm != null) {
            try { lm.removeUpdates(this); } catch (Exception ignored) {}
        }
        listening = false;
    }

    // ------------------------------------------------------------------ helpers
    private void acquireWakeLock() {
        if (wakeLock != null && wakeLock.isHeld()) return;
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SafeLine:monitor");
            wakeLock.acquire(6L * 60 * 60 * 1000);
        } catch (Exception ignored) {}
    }

    private void releaseWakeLock() {
        try { if (wakeLock != null && wakeLock.isHeld()) wakeLock.release(); } catch (Exception ignored) {}
        wakeLock = null;
    }

    private void vibrate() {
        try {
            Vibrator v = (Vibrator) getSystemService(VIBRATOR_SERVICE);
            if (v != null) v.vibrate(VibrationEffect.createWaveform(new long[]{0, 600, 300, 600, 300, 600}, -1));
        } catch (Exception ignored) {}
    }

    private static String hhmm(long t) {
        return new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date(t));
    }

    private PendingIntent servicePI(String action, int minutes, int code) {
        Intent i = new Intent(this, SafetyMonitorService.class).setAction(action).putExtra(EXTRA_MINUTES, minutes);
        return PendingIntent.getService(this, code, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private Notification buildMonitorNotification() {
        long now = System.currentTimeMillis();
        String title = getString(R.string.mon_title);
        StringBuilder text = new StringBuilder();
        long ci = SafetyPrefs.getCheckInEnd(this);
        if (ci > 0) {
            long left = Math.max(0, (ci - now) / 1000L);
            text.append(getString(R.string.mon_checkin, String.format(Locale.US, "%d:%02d", left / 60, left % 60)));
        }
        if (SafetyPrefs.isJourneyActive(this)) {
            if (text.length() > 0) text.append("  •  ");
            String dest = SafetyPrefs.getJourneyDest(this);
            text.append(getString(R.string.mon_journey, dest.isEmpty() ? getString(R.string.share_only) : dest,
                    hhmm(SafetyPrefs.getJourneyEta(this))));
        }
        if (text.length() == 0) text.append(getString(R.string.mon_idle));

        Intent open = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 10, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return new NotificationCompat.Builder(this, CH_MONITOR)
                .setSmallIcon(R.drawable.ic_shield)
                .setContentTitle(title)
                .setContentText(text.toString())
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(pi)
                .addAction(0, getString(R.string.stop), servicePI(ACTION_STOP_ALL, 0, 20))
                .build();
    }

    private void createChannels() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm == null) return;
        NotificationChannel monitor = new NotificationChannel(CH_MONITOR, getString(R.string.ch_monitor),
                NotificationManager.IMPORTANCE_LOW);
        nm.createNotificationChannel(monitor);
        NotificationChannel prompt = new NotificationChannel(CH_PROMPT, getString(R.string.ch_prompt),
                NotificationManager.IMPORTANCE_HIGH);
        prompt.enableVibration(true);
        nm.createNotificationChannel(prompt);
    }
}
