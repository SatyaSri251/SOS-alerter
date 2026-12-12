package org.sosalerter.app;

import android.app.Application;
import android.net.ConnectivityManager;
import android.net.Network;

import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.os.LocaleListCompat;

import org.sosalerter.app.safety.SafetyPrefs;
import org.sosalerter.app.safety.SmsHelper;

public class SafeLineApp extends Application {

    @Override
    public void onCreate() {
        super.onCreate();
        applyTheme(this);
        applyLanguage(SafetyPrefs.getLang(this));
        watchConnectivity();
    }

    public static void applyTheme(android.content.Context c) {
        int mode = SafetyPrefs.getTheme(c);
        int night = mode == SafetyPrefs.THEME_DARK ? AppCompatDelegate.MODE_NIGHT_YES
                : mode == SafetyPrefs.THEME_SYSTEM ? AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
                : AppCompatDelegate.MODE_NIGHT_NO;
        if (AppCompatDelegate.getDefaultNightMode() != night) {
            AppCompatDelegate.setDefaultNightMode(night);
        }
    }

    public static void applyLanguage(String lang) {
        LocaleListCompat want = LocaleListCompat.forLanguageTags(lang);
        if (!AppCompatDelegate.getApplicationLocales().equals(want)) {
            AppCompatDelegate.setApplicationLocales(want);
        }
    }

    /** When any network comes back, resend alerts that were queued while offline. */
    private void watchConnectivity() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            if (cm == null) return;
            cm.registerDefaultNetworkCallback(new ConnectivityManager.NetworkCallback() {
                @Override public void onAvailable(Network network) {
                    SmsHelper.flushQueue(getApplicationContext());
                }
            });
        } catch (Exception ignored) {}
    }
}
