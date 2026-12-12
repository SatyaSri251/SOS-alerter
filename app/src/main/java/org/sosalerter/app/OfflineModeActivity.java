package org.sosalerter.app;

import android.content.Intent;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.google.android.material.button.MaterialButton;

import org.sosalerter.app.data.db.AppDatabase;
import org.sosalerter.app.data.db.entity.Contact;
import org.sosalerter.app.safety.DeviceStatus;
import org.sosalerter.app.safety.LiveLocationProvider;
import org.sosalerter.app.safety.SafetyPrefs;
import org.sosalerter.app.safety.SirenPlayer;
import org.sosalerter.app.safety.SmsHelper;

import java.util.List;
import java.util.concurrent.Executors;

/** Offline Emergency Mode: siren, flashlight, local contacts and a queue for alerts that can't be sent yet. */
public class OfflineModeActivity extends AppCompatActivity {

    private TextView tvBanner, tvGps, tvNet, tvQueue;
    private MaterialButton btnSiren, btnTorch;
    private LinearLayout llContacts;
    private final SirenPlayer siren = new SirenPlayer();
    private LiveLocationProvider live;
    private CameraManager cameraManager;
    private String torchId;
    private boolean torchOn = false;
    private boolean strobe = false;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable loop = new Runnable() {
        @Override public void run() {
            refresh();
            handler.postDelayed(this, 1500L);
        }
    };
    private final Runnable strobeTick = new Runnable() {
        @Override public void run() {
            if (!strobe) return;
            setTorch(!torchOn);
            handler.postDelayed(this, 250L);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_offline);
        Ui.header(this, R.string.feature_offline);
        tvBanner = findViewById(R.id.tvOffBanner);
        tvGps = findViewById(R.id.tvOffGps);
        tvNet = findViewById(R.id.tvOffNet);
        tvQueue = findViewById(R.id.tvQueue);
        btnSiren = findViewById(R.id.btnSiren);
        btnTorch = findViewById(R.id.btnTorch);
        llContacts = findViewById(R.id.llOfflineContacts);
        live = new LiveLocationProvider(this);

        cameraManager = (CameraManager) getSystemService(CAMERA_SERVICE);
        try {
            for (String id : cameraManager.getCameraIdList()) {
                CameraCharacteristics cc = cameraManager.getCameraCharacteristics(id);
                Boolean flash = cc.get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                if (flash != null && flash) { torchId = id; break; }
            }
        } catch (Exception ignored) {}

        btnSiren.setOnClickListener(v -> toggleSiren());
        btnTorch.setOnClickListener(v -> toggleTorch());
        btnTorch.setOnLongClickListener(v -> {
            strobe = !strobe;
            if (strobe) handler.post(strobeTick); else setTorch(false);
            Toast.makeText(this, strobe ? R.string.offline_strobe_on : R.string.offline_strobe_off, Toast.LENGTH_SHORT).show();
            return true;
        });
        findViewById(R.id.btnFlush).setOnClickListener(v -> {
            SmsHelper.flushQueue(this);
            Toast.makeText(this, R.string.offline_retrying, Toast.LENGTH_SHORT).show();
        });
        findViewById(R.id.btnSendLoc).setOnClickListener(v -> sendLocation());
        loadContacts();
    }

    private void toggleSiren() {
        if (siren.isRunning()) siren.stop(); else siren.start();
        refresh();
    }

    private void toggleTorch() {
        strobe = false;
        setTorch(!torchOn);
        refresh();
    }

    private void setTorch(boolean on) {
        if (torchId == null) {
            Toast.makeText(this, R.string.offline_no_torch, Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            cameraManager.setTorchMode(torchId, on);
            torchOn = on;
        } catch (CameraAccessException | IllegalArgumentException ignored) {}
    }

    private void sendLocation() {
        if (!SmsHelper.hasSmsPermission(this)) {
            Toast.makeText(this, R.string.grant_permissions_then_retry, Toast.LENGTH_LONG).show();
            requestPermissions(new String[]{android.Manifest.permission.SEND_SMS}, 501);
            return;
        }
        String msg = "EMERGENCY: " + SmsHelper.userName(this) + " needs help. Last known location: "
                + SmsHelper.locationText(this) + " Battery " + DeviceStatus.batteryPercent(this) + "%.";
        SmsHelper.sendToContacts(this, SafetyPrefs.PERM_SOS, msg, "Offline location alert", (sent, queued, none) ->
                runOnUiThread(() -> Toast.makeText(this,
                        none > 0 ? getString(R.string.add_contact_first) : getString(R.string.share_result, sent, queued),
                        Toast.LENGTH_LONG).show()));
    }

    private void loadContacts() {
        Executors.newSingleThreadExecutor().execute(() -> {
            final List<Contact> list = AppDatabase.getDatabase(this).contactDao().getAllContactsSync();
            runOnUiThread(() -> {
                while (llContacts.getChildCount() > 2) llContacts.removeViewAt(2);
                if (list == null || list.isEmpty()) {
                    TextView t = new TextView(this);
                    t.setText(R.string.contacts_empty);
                    t.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
                    llContacts.addView(t);
                    return;
                }
                for (Contact c : list) {
                    MaterialButton b = new MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
                    b.setText(c.getName() + "  •  " + c.getPhoneNumber());
                    b.setAllCaps(false);
                    b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
                    b.setIconResource(R.drawable.ic_phone);
                    b.setOnClickListener(v -> startActivity(new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + c.getPhoneNumber()))));
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                    lp.topMargin = Ui.dp(this, 6);
                    llContacts.addView(b, lp);
                }
            });
        });
    }

    @Override protected void onResume() { super.onResume(); live.start(); handler.post(loop); loadContacts(); }

    @Override protected void onPause() {
        super.onPause();
        live.stop();
        handler.removeCallbacks(loop);
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        siren.stop();
        strobe = false;
        if (torchOn) setTorch(false);
    }

    private void refresh() {
        boolean gps = DeviceStatus.isGpsEnabled(this);
        boolean net = DeviceStatus.isOnline(this);
        tvGps.setText(getString(gps ? R.string.gps_on : R.string.gps_off));
        tvNet.setText(getString(net ? R.string.net_online : R.string.net_offline));
        tvGps.setTextColor(ContextCompat.getColor(this, gps ? R.color.accent_green : R.color.panic_red));
        tvNet.setTextColor(ContextCompat.getColor(this, net ? R.color.accent_green : R.color.accent_amber));
        tvBanner.setBackgroundResource(net && gps ? R.drawable.bg_banner_good : R.drawable.bg_banner_warn);
        tvBanner.setText(net ? R.string.offline_banner_online : R.string.offline_banner_offline);

        int q = SafetyPrefs.getQueue(this).size();
        tvQueue.setText(q == 0 ? getString(R.string.offline_queue_empty) : getString(R.string.offline_queue_count, q));
        findViewById(R.id.btnFlush).setVisibility(q == 0 ? View.GONE : View.VISIBLE);
        btnSiren.setText(siren.isRunning() ? R.string.offline_siren_stop : R.string.offline_siren);
        btnTorch.setText(torchOn ? R.string.offline_torch_off : R.string.offline_torch);
    }
}
