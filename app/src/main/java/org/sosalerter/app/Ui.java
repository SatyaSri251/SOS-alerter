package org.sosalerter.app;

import android.app.Activity;
import android.content.Context;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Small UI helpers shared by the SafeLine screens. */
public final class Ui {
    private Ui() {}

    public static void header(Activity a, int titleRes) {
        TextView t = a.findViewById(R.id.tvHeaderTitle);
        if (t != null) t.setText(titleRes);
        android.view.View b = a.findViewById(R.id.btnBack);
        if (b != null) b.setOnClickListener(v -> a.finish());
    }

    public static String time(long t) {
        return new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date(t));
    }

    public static String dateTime(long t) {
        return new SimpleDateFormat("dd MMM, HH:mm", Locale.getDefault()).format(new Date(t));
    }

    public static String mmss(long seconds) {
        if (seconds < 0) seconds = 0;
        long h = seconds / 3600;
        long m = (seconds % 3600) / 60;
        long s = seconds % 60;
        if (h > 0) return String.format(Locale.US, "%d:%02d:%02d", h, m, s);
        return String.format(Locale.US, "%02d:%02d", m, s);
    }

    public static String ago(Context c, long t) {
        long s = Math.max(0, (System.currentTimeMillis() - t) / 1000L);
        if (s < 60) return c.getString(R.string.ago_now);
        if (s < 3600) return c.getString(R.string.ago_min, (int) (s / 60));
        if (s < 86400) return c.getString(R.string.ago_hours, (int) (s / 3600));
        return c.getString(R.string.ago_days, (int) (s / 86400));
    }

    public static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }
}
