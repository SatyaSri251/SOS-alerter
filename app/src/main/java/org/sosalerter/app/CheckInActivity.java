package org.sosalerter.app;

import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.google.android.material.chip.ChipGroup;

import org.sosalerter.app.safety.SafetyMonitorService;
import org.sosalerter.app.safety.SafetyPrefs;

import org.sosalerter.app.widget.CountdownRingView;

import java.util.ArrayList;
import java.util.List;

/** Safety Check-in Timer: if you don't confirm you're safe, trusted contacts are alerted. */
public class CheckInActivity extends AppCompatActivity {

    private CountdownRingView ring;
    private View layoutPick, layoutRunning;
    private ChipGroup chips;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable loop = new Runnable() {
        @Override public void run() {
            refresh();
            handler.postDelayed(this, 500L);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_checkin);
        Ui.header(this, R.string.feature_checkin);
        ring = findViewById(R.id.ring);
        layoutPick = findViewById(R.id.layoutPick);
        layoutRunning = findViewById(R.id.layoutRunning);
        chips = findViewById(R.id.chipsDuration);

        findViewById(R.id.btnStartCheckIn).setOnClickListener(v -> start());
        findViewById(R.id.btnImSafe).setOnClickListener(v -> {
            SafetyPrefs.setCheckIn(this, 0, 0);
            SafetyPrefs.addEvent(this, SafetyPrefs.EV_CHECKIN, getString(R.string.ev_checkin_safe), "");
            SafetyMonitorService.sync(this);
            Toast.makeText(this, R.string.checkin_done, Toast.LENGTH_SHORT).show();
            refresh();
        });
        findViewById(R.id.btnExtend).setOnClickListener(v -> {
            SafetyMonitorService.send(this, SafetyMonitorService.ACTION_EXTEND, 15);
            SafetyPrefs.addEvent(this, SafetyPrefs.EV_CHECKIN, getString(R.string.ev_checkin_extended), "15 min");
            Toast.makeText(this, R.string.checkin_extended_toast, Toast.LENGTH_SHORT).show();
        });
        findViewById(R.id.btnCancelCheckIn).setOnClickListener(v -> {
            SafetyMonitorService.cancelCheckIn(this);
            refresh();
        });
    }

    private void start() {
        List<String> need = new ArrayList<>();
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED)
            need.add(Manifest.permission.ACCESS_FINE_LOCATION);
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED)
            need.add(Manifest.permission.SEND_SMS);
        if (android.os.Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            need.add(Manifest.permission.POST_NOTIFICATIONS);
        if (!need.isEmpty()) {
            ActivityCompat.requestPermissions(this, need.toArray(new String[0]), 401);
            Toast.makeText(this, R.string.grant_permissions_then_retry, Toast.LENGTH_LONG).show();
            return;
        }
        int id = chips.getCheckedChipId();
        int minutes = id == R.id.chip15 ? 15 : id == R.id.chip60 ? 60 : id == R.id.chip5 ? 5 : 30;
        SafetyMonitorService.startCheckIn(this, minutes);
        refresh();
    }

    @Override protected void onResume() { super.onResume(); handler.post(loop); }
    @Override protected void onPause() { super.onPause(); handler.removeCallbacks(loop); }

    private void refresh() {
        long end = SafetyPrefs.getCheckInEnd(this);
        boolean running = end > 0;
        layoutPick.setVisibility(running ? View.GONE : View.VISIBLE);
        layoutRunning.setVisibility(running ? View.VISIBLE : View.GONE);
        if (!running) {
            ring.setData(1f, "--:--", getString(R.string.checkin_idle), false);
            return;
        }
        long now = System.currentTimeMillis();
        long left = Math.max(0, (end - now) / 1000L);
        long total = Math.max(1, SafetyPrefs.getCheckInTotal(this));
        float p = Math.max(0f, Math.min(1f, (end - now) / (float) total));
        boolean prompting = SafetyPrefs.getPromptAt(this) > 0 && "CHECKIN".equals(SafetyPrefs.getPromptType(this));
        ring.setData(p, Ui.mmss(left), prompting ? getString(R.string.checkin_waiting) : getString(R.string.checkin_remaining), left < 60);
    }
}
