package org.sosalerter.app;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.Address;
import android.location.Geocoder;
import android.location.Location;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.animation.AlphaAnimation;
import android.view.animation.Animation;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.textfield.TextInputEditText;

import org.sosalerter.app.data.db.AppDatabase;
import org.sosalerter.app.data.db.entity.Contact;
import org.sosalerter.app.safety.DeviceStatus;
import org.sosalerter.app.safety.GeoUtil;
import org.sosalerter.app.safety.LiveLocationProvider;
import org.sosalerter.app.safety.SafetyMonitorService;
import org.sosalerter.app.safety.SafetyPrefs;
import org.sosalerter.app.safety.SmsHelper;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executors;

/** Live Journey Tracking: pick a destination + ETA, share live location with trusted contacts. */
public class JourneyActivity extends AppCompatActivity {

    private static final int REQ_PERMS = 301;

    private View cardActive, cardPlan;
    private TextView tvActiveDest, tvActiveEta, tvActiveEtaSub, tvActiveStats, tvPlanNote, tvRecipients;
    private ProgressBar pbJourney;
    private TextInputEditText etDestination, etMinutes;
    private ChipGroup chipsShare;
    private MaterialSwitch swArrival;
    private MaterialButton btnStart;
    private View dotLive;

    private LiveLocationProvider live;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable refresher = new Runnable() {
        @Override public void run() {
            refresh();
            handler.postDelayed(this, 1000L);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_journey);
        Ui.header(this, R.string.feature_journey);

        cardActive = findViewById(R.id.cardActive);
        cardPlan = findViewById(R.id.cardPlan);
        tvActiveDest = findViewById(R.id.tvActiveDest);
        tvActiveEta = findViewById(R.id.tvActiveEta);
        tvActiveEtaSub = findViewById(R.id.tvActiveEtaSub);
        tvActiveStats = findViewById(R.id.tvActiveStats);
        tvPlanNote = findViewById(R.id.tvPlanNote);
        tvRecipients = findViewById(R.id.tvRecipients);
        pbJourney = findViewById(R.id.pbJourney);
        etDestination = findViewById(R.id.etDestination);
        etMinutes = findViewById(R.id.etMinutes);
        chipsShare = findViewById(R.id.chipsShare);
        swArrival = findViewById(R.id.swArrival);
        btnStart = findViewById(R.id.btnStartJourney);
        dotLive = findViewById(R.id.dotLive);

        swArrival.setChecked(SafetyPrefs.isShareArrival(this));
        swArrival.setOnCheckedChangeListener((b, c) -> SafetyPrefs.setShareArrival(this, c));

        AlphaAnimation blink = new AlphaAnimation(1f, 0.2f);
        blink.setDuration(700);
        blink.setRepeatMode(Animation.REVERSE);
        blink.setRepeatCount(Animation.INFINITE);
        dotLive.startAnimation(blink);

        live = new LiveLocationProvider(this);

        btnStart.setOnClickListener(v -> startJourney());
        findViewById(R.id.btnArrived).setOnClickListener(v -> endJourney());
        findViewById(R.id.btnShareNow).setOnClickListener(v -> shareNow());
        findViewById(R.id.btnNeedHelp).setOnClickListener(v -> {
            SafetyMonitorService.send(this, SafetyMonitorService.ACTION_HELP, 0);
            Toast.makeText(this, R.string.help_alert_sent, Toast.LENGTH_LONG).show();
        });

        loadRecipients();
    }

    @Override
    protected void onResume() {
        super.onResume();
        live.start();
        handler.post(refresher);
        loadRecipients();
    }

    @Override
    protected void onPause() {
        super.onPause();
        live.stop();
        handler.removeCallbacks(refresher);
    }

    private void loadRecipients() {
        Executors.newSingleThreadExecutor().execute(() -> {
            List<Contact> contacts = AppDatabase.getDatabase(this).contactDao().getAllContactsSync();
            StringBuilder sb = new StringBuilder();
            int n = 0;
            if (contacts != null) {
                for (Contact c : contacts) {
                    if (SafetyPrefs.allows(this, c.getId(), SafetyPrefs.PERM_JOURNEY)) {
                        if (n > 0) sb.append(", ");
                        sb.append(c.getName());
                        n++;
                    }
                }
            }
            final String text = n == 0 ? getString(R.string.journey_no_recipients)
                    : getString(R.string.journey_recipients, sb.toString());
            runOnUiThread(() -> tvRecipients.setText(text));
        });
    }

    private boolean ensurePermissions() {
        List<String> need = new ArrayList<>();
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED)
            need.add(Manifest.permission.ACCESS_FINE_LOCATION);
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED)
            need.add(Manifest.permission.SEND_SMS);
        if (android.os.Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            need.add(Manifest.permission.POST_NOTIFICATIONS);
        if (need.isEmpty()) return true;
        ActivityCompat.requestPermissions(this, need.toArray(new String[0]), REQ_PERMS);
        Toast.makeText(this, R.string.grant_permissions_then_retry, Toast.LENGTH_LONG).show();
        return false;
    }

    private void startJourney() {
        if (!ensurePermissions()) return;
        int minutes;
        try {
            minutes = Integer.parseInt(String.valueOf(etMinutes.getText()).trim());
        } catch (NumberFormatException e) {
            minutes = 0;
        }
        if (minutes < 1) {
            etMinutes.setError(getString(R.string.enter_minutes));
            return;
        }
        final int fMinutes = minutes;
        final String destText = String.valueOf(etDestination.getText()).trim();
        int checked = chipsShare.getCheckedChipId();
        final int shareEvery = checked == R.id.chipShare5 ? 5 : checked == R.id.chipShare15 ? 15
                : checked == R.id.chipShareOff ? 0 : 10;

        btnStart.setEnabled(false);
        tvPlanNote.setText(R.string.journey_preparing);

        Executors.newSingleThreadExecutor().execute(() -> {
            List<Contact> contacts = AppDatabase.getDatabase(this).contactDao().getAllContactsSync();
            if (contacts == null || contacts.isEmpty()) {
                runOnUiThread(() -> {
                    btnStart.setEnabled(true);
                    tvPlanNote.setText("");
                    Toast.makeText(this, R.string.add_contact_first, Toast.LENGTH_LONG).show();
                    startActivity(new Intent(this, ContactsActivity.class));
                });
                return;
            }

            double dLat = Double.NaN, dLng = Double.NaN;
            String label = destText;
            boolean resolved = false;
            if (!destText.isEmpty()) {
                double[] ll = GeoUtil.parseLatLng(destText);
                if (ll != null) {
                    dLat = ll[0]; dLng = ll[1]; resolved = true;
                } else {
                    try {
                        if (Geocoder.isPresent()) {
                            List<Address> res = new Geocoder(this, Locale.getDefault()).getFromLocationName(destText, 1);
                            if (res != null && !res.isEmpty()) {
                                dLat = res.get(0).getLatitude();
                                dLng = res.get(0).getLongitude();
                                resolved = true;
                            }
                        }
                    } catch (Exception ignored) {}
                }
            }

            Location last = live.getLast();
            double sLat = last != null ? last.getLatitude() : SafetyPrefs.getFixLat(this);
            double sLng = last != null ? last.getLongitude() : SafetyPrefs.getFixLng(this);

            final boolean fResolved = resolved;
            final double fdLat = dLat, fdLng = dLng;
            final String fLabel = label;
            runOnUiThread(() -> {
                long eta = System.currentTimeMillis() + fMinutes * 60_000L;
                SafetyPrefs.startJourney(this, fLabel, fdLat, fdLng, sLat, sLng, eta, shareEvery);
                SafetyPrefs.addEvent(this, SafetyPrefs.EV_JOURNEY, getString(R.string.ev_journey_started),
                        fLabel.isEmpty() ? getString(R.string.share_only) : fLabel);
                SafetyMonitorService.sync(this);

                String name = SmsHelper.userName(this);
                String msg = name + " started a journey" + (fLabel.isEmpty() ? " and is sharing their live location."
                        : " to " + fLabel + ".") + " Expected arrival " + Ui.time(eta) + "."
                        + (shareEvery > 0 ? " You'll get location updates every " + shareEvery + " min." : "")
                        + " Current location: " + SmsHelper.locationText(this);
                SmsHelper.sendToContacts(this, SafetyPrefs.PERM_JOURNEY, msg, "Journey started", null);

                btnStart.setEnabled(true);
                if (!destText.isEmpty() && !fResolved) {
                    Toast.makeText(this, R.string.journey_unresolved, Toast.LENGTH_LONG).show();
                }
                refresh();
            });
        });
    }

    private void shareNow() {
        if (!ensurePermissions()) return;
        String msg = "LIVE LOCATION: " + SmsHelper.userName(this) + " is at " + SmsHelper.locationText(this);
        SmsHelper.sendToContacts(this, SafetyPrefs.PERM_JOURNEY, msg, "Location shared", (sent, queued, none) ->
                runOnUiThread(() -> Toast.makeText(this,
                        none > 0 ? getString(R.string.add_contact_first)
                                : getString(R.string.share_result, sent, queued), Toast.LENGTH_LONG).show()));
        SafetyPrefs.setJourneyLastShare(this, System.currentTimeMillis());
    }

    private void endJourney() {
        String name = SmsHelper.userName(this);
        String dest = SafetyPrefs.getJourneyDest(this);
        if (SafetyPrefs.isShareArrival(this)) {
            SmsHelper.sendToContacts(this, SafetyPrefs.PERM_JOURNEY,
                    name + " has arrived safely" + (dest.isEmpty() ? "." : " at " + dest + "."), "Arrived", null);
        }
        SafetyPrefs.endJourney(this);
        SafetyPrefs.addEvent(this, SafetyPrefs.EV_JOURNEY, getString(R.string.ev_arrived), dest);
        SafetyMonitorService.sync(this);
        refresh();
        Toast.makeText(this, R.string.journey_ended_toast, Toast.LENGTH_SHORT).show();
    }

    private void refresh() {
        boolean active = SafetyPrefs.isJourneyActive(this);
        cardActive.setVisibility(active ? View.VISIBLE : View.GONE);
        cardPlan.setVisibility(active ? View.GONE : View.VISIBLE);
        if (!active) {
            if (!btnStart.isEnabled()) return;
            boolean gps = DeviceStatus.isGpsEnabled(this);
            tvPlanNote.setText(gps ? R.string.journey_note_gps_ok : R.string.journey_note_gps_off);
            return;
        }
        long now = System.currentTimeMillis();
        long eta = SafetyPrefs.getJourneyEta(this);
        long start = SafetyPrefs.getJourneyStart(this);
        String dest = SafetyPrefs.getJourneyDest(this);
        tvActiveDest.setText(dest.isEmpty() ? getString(R.string.share_only) : dest);
        long left = (eta - now) / 1000L;
        if (left >= 0) {
            tvActiveEta.setText(Ui.mmss(left));
            tvActiveEtaSub.setText(getString(R.string.journey_eta_at, Ui.time(eta)));
        } else {
            tvActiveEta.setText("+" + Ui.mmss(-left));
            tvActiveEtaSub.setText(R.string.journey_overdue);
        }
        long total = Math.max(1, eta - start);
        pbJourney.setProgress((int) Math.min(1000, Math.max(0, (now - start) * 1000L / total)));

        StringBuilder sb = new StringBuilder();
        double fLat = SafetyPrefs.getFixLat(this), fLng = SafetyPrefs.getFixLng(this);
        if (SafetyPrefs.journeyHasDestination(this) && !Double.isNaN(fLat)) {
            sb.append(getString(R.string.journey_remaining, DeviceStatus.formatDistance(
                    GeoUtil.distance(fLat, fLng, SafetyPrefs.getJourneyDestLat(this), SafetyPrefs.getJourneyDestLng(this)))))
                    .append('\n');
        }
        long fixAge = SafetyPrefs.getFixTime(this);
        sb.append(fixAge > 0 ? getString(R.string.journey_gps_updated, Ui.ago(this, fixAge))
                : getString(R.string.journey_gps_waiting)).append('\n');
        int every = SafetyPrefs.getJourneyShareMin(this);
        if (every > 0) {
            long next = SafetyPrefs.getJourneyLastShare(this) + every * 60_000L - now;
            sb.append(getString(R.string.journey_next_update, Ui.mmss(next / 1000L)));
        } else {
            sb.append(getString(R.string.journey_updates_off));
        }
        if (SafetyPrefs.journeyHasDestination(this)) {
            sb.append('\n').append(getString(R.string.journey_deviation_on));
        }
        tvActiveStats.setText(sb.toString());
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        live.start();
    }
}
