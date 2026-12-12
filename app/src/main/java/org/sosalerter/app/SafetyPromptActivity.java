package org.sosalerter.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import org.sosalerter.app.safety.SafetyMonitorService;
import org.sosalerter.app.safety.SafetyPrefs;
import org.sosalerter.app.widget.CountdownRingView;

/** Full-screen "Are you safe?" prompt shown for check-ins, overdue journeys and route deviations. */
public class SafetyPromptActivity extends AppCompatActivity {

    public static final String ACTION_CLOSE = "org.sosalerter.app.safety.CLOSE_PROMPT";

    private CountdownRingView ring;
    private Ringtone alarm;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable loop = new Runnable() {
        @Override public void run() {
            long at = SafetyPrefs.getPromptAt(SafetyPromptActivity.this);
            if (at == 0) { finish(); return; }
            long left = Math.max(0, (at + SafetyPrefs.PROMPT_GRACE_MS - System.currentTimeMillis()) / 1000L);
            ring.setData(left / 60f, String.valueOf(left), getString(R.string.prompt_seconds_left), true);
            handler.postDelayed(this, 250L);
        }
    };
    private final BroadcastReceiver closer = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) { finish(); }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        } else {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                    | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(R.layout.activity_prompt);

        ring = findViewById(R.id.promptRing);
        String type = SafetyPrefs.getPromptType(this);
        TextView text = findViewById(R.id.tvPromptText);
        text.setText("DEVIATION".equals(type) ? R.string.prompt_deviation_text
                : "JOURNEY".equals(type) ? R.string.prompt_journey_text : R.string.prompt_checkin_text);
        if ("DEVIATION".equals(type)) findViewById(R.id.btnPromptExtend).setVisibility(View.GONE);

        findViewById(R.id.btnPromptSafe).setOnClickListener(v -> {
            SafetyMonitorService.send(this, SafetyMonitorService.ACTION_SAFE, 0);
            finish();
        });
        findViewById(R.id.btnPromptExtend).setOnClickListener(v -> {
            SafetyMonitorService.send(this, SafetyMonitorService.ACTION_EXTEND, 15);
            finish();
        });
        findViewById(R.id.btnPromptHelp).setOnClickListener(v -> {
            SafetyMonitorService.send(this, SafetyMonitorService.ACTION_HELP, 0);
            finish();
        });

        ContextCompat.registerReceiver(this, closer, new IntentFilter(ACTION_CLOSE), ContextCompat.RECEIVER_NOT_EXPORTED);
        startAlarm();
    }

    private void startAlarm() {
        try {
            Uri uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
            if (uri == null) uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
            alarm = RingtoneManager.getRingtone(this, uri);
            if (alarm != null) {
                if (Build.VERSION.SDK_INT >= 28) alarm.setLooping(true);
                alarm.play();
            }
        } catch (Exception ignored) {}
    }

    @Override protected void onResume() { super.onResume(); handler.post(loop); }
    @Override protected void onPause() { super.onPause(); handler.removeCallbacks(loop); }

    @Override
    protected void onDestroy() {
        try { if (alarm != null) alarm.stop(); } catch (Exception ignored) {}
        try { unregisterReceiver(closer); } catch (Exception ignored) {}
        super.onDestroy();
    }
}
