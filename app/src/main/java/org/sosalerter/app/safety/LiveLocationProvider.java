package org.sosalerter.app.safety;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

/** Lightweight GPS/network location listener used by screens while they are visible. */
public class LiveLocationProvider implements LocationListener {

    public interface Callback { void onLocation(Location location); }

    private final Context context;
    private final LocationManager lm;
    private Callback callback;
    private Location last;
    private long lastFixElapsed = 0;
    private boolean running = false;

    public LiveLocationProvider(Context context) {
        this.context = context.getApplicationContext();
        this.lm = (LocationManager) this.context.getSystemService(Context.LOCATION_SERVICE);
    }

    public void setCallback(Callback cb) { this.callback = cb; }

    public boolean hasPermission() {
        return ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    public void start() {
        if (running || lm == null || !hasPermission()) return;
        try {
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 2000L, 1f, this, Looper.getMainLooper());
                running = true;
                Location cached = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER);
                if (cached != null) publish(cached, false);
            }
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 5000L, 5f, this, Looper.getMainLooper());
                running = true;
                if (last == null) {
                    Location cached = lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER);
                    if (cached != null) publish(cached, false);
                }
            }
        } catch (SecurityException ignored) {
        } catch (Exception ignored) {
        }
    }

    public void stop() {
        if (lm != null) {
            try { lm.removeUpdates(this); } catch (Exception ignored) {}
        }
        running = false;
    }

    public Location getLast() { return last; }

    /** Seconds since the last fix, or -1 if none yet. */
    public long secondsSinceFix() {
        if (lastFixElapsed == 0) return -1;
        return (android.os.SystemClock.elapsedRealtime() - lastFixElapsed) / 1000L;
    }

    private void publish(Location l, boolean fresh) {
        last = l;
        if (fresh) lastFixElapsed = android.os.SystemClock.elapsedRealtime();
        else if (lastFixElapsed == 0) lastFixElapsed = android.os.SystemClock.elapsedRealtime() - 30000L;
        SafetyPrefs.saveLastFix(context, l.getLatitude(), l.getLongitude(), l.getAccuracy(), System.currentTimeMillis());
        if (callback != null) callback.onLocation(l);
    }

    @Override public void onLocationChanged(@NonNull Location location) { publish(location, true); }
    @Override public void onProviderEnabled(@NonNull String provider) {}
    @Override public void onProviderDisabled(@NonNull String provider) {}
    @Override @SuppressWarnings("deprecation")
    public void onStatusChanged(String provider, int status, Bundle extras) {}
}
