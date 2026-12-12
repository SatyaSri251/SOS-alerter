package org.sosalerter.app;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.location.Location;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;

import org.sosalerter.app.safety.DeviceStatus;
import org.sosalerter.app.safety.GeoUtil;
import org.sosalerter.app.safety.LiveLocationProvider;
import org.sosalerter.app.safety.SafetyPrefs;
import org.sosalerter.app.widget.ZoneMapView;

import java.util.List;

/** Safety Zone Map: saved safe places, user-reported unsafe areas (with timestamps), nearby help. */
public class SafetyZonesActivity extends AppCompatActivity {

    private ZoneMapView map;
    private LiveLocationProvider live;
    private LinearLayout llZones;
    private TextView tvEmpty, tvBanner;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable loop = new Runnable() {
        @Override public void run() {
            updateBanner();
            handler.postDelayed(this, 3000L);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_zones);
        Ui.header(this, R.string.feature_zones);
        map = findViewById(R.id.zoneMap);
        llZones = findViewById(R.id.llZones);
        tvEmpty = findViewById(R.id.tvZonesEmpty);
        tvBanner = findViewById(R.id.tvZoneBanner);

        live = new LiveLocationProvider(this);
        live.setCallback(loc -> {
            map.setUser(loc.getLatitude(), loc.getLongitude(), loc.getAccuracy());
            updateBanner();
        });

        findViewById(R.id.btnZoomIn).setOnClickListener(v -> map.zoomIn());
        findViewById(R.id.btnZoomOut).setOnClickListener(v -> map.zoomOut());
        findViewById(R.id.btnRecenter).setOnClickListener(v -> map.recenter());
        findViewById(R.id.btnAddSafe).setOnClickListener(v -> addZone(true));
        findViewById(R.id.btnReportUnsafe).setOnClickListener(v -> addZone(false));
        findViewById(R.id.btnNearPolice).setOnClickListener(v -> openNearby("police station"));
        findViewById(R.id.btnNearHospital).setOnClickListener(v -> openNearby("hospital"));
        map.setOnZoneTap(z -> Toast.makeText(this, z.name + (z.note == null || z.note.isEmpty() ? "" : " – " + z.note),
                Toast.LENGTH_SHORT).show());
        reload();
    }

    @Override protected void onResume() {
        super.onResume();
        live.start();
        double la = SafetyPrefs.getFixLat(this), lo = SafetyPrefs.getFixLng(this);
        if (!Double.isNaN(la)) map.setUser(la, lo, Math.max(0, SafetyPrefs.getFixAcc(this)));
        handler.post(loop);
    }

    @Override protected void onPause() {
        super.onPause();
        live.stop();
        handler.removeCallbacks(loop);
    }

    private void openNearby(String what) {
        double la = SafetyPrefs.getFixLat(this), lo = SafetyPrefs.getFixLng(this);
        Uri uri = Double.isNaN(la) ? Uri.parse("geo:0,0?q=" + Uri.encode(what))
                : Uri.parse("geo:" + la + "," + lo + "?q=" + Uri.encode(what));
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, uri));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, R.string.no_maps_app, Toast.LENGTH_LONG).show();
        }
    }

    private void addZone(final boolean safe) {
        Location last = live.getLast();
        final double la = last != null ? last.getLatitude() : SafetyPrefs.getFixLat(this);
        final double lo = last != null ? last.getLongitude() : SafetyPrefs.getFixLng(this);
        if (Double.isNaN(la)) {
            Toast.makeText(this, R.string.zones_no_fix, Toast.LENGTH_LONG).show();
            return;
        }
        View v = LayoutInflater.from(this).inflate(R.layout.dialog_zone, null);
        final TextInputEditText name = v.findViewById(R.id.etZoneName);
        final TextInputEditText note = v.findViewById(R.id.etZoneNote);
        final ChipGroup radius = v.findViewById(R.id.chipsRadius);
        name.setHint(safe ? getString(R.string.zone_name_safe_hint) : getString(R.string.zone_name_unsafe_hint));
        new MaterialAlertDialogBuilder(this)
                .setTitle(safe ? R.string.zones_mark_safe : R.string.zones_report_unsafe)
                .setView(v)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.save, (d, w) -> {
                    SafetyPrefs.Zone z = new SafetyPrefs.Zone();
                    String n = String.valueOf(name.getText()).trim();
                    z.name = n.isEmpty() ? getString(safe ? R.string.zone_default_safe : R.string.zone_default_unsafe) : n;
                    z.safe = safe;
                    z.lat = la;
                    z.lng = lo;
                    int id = radius.getCheckedChipId();
                    z.radius = id == R.id.r100 ? 100 : id == R.id.r500 ? 500 : 200;
                    z.note = String.valueOf(note.getText()).trim();
                    z.time = System.currentTimeMillis();
                    SafetyPrefs.addZone(this, z);
                    SafetyPrefs.addEvent(this, SafetyPrefs.EV_ZONE,
                            getString(safe ? R.string.ev_zone_safe : R.string.ev_zone_unsafe), z.name);
                    reload();
                })
                .show();
    }

    private void reload() {
        List<SafetyPrefs.Zone> zones = SafetyPrefs.getZones(this);
        map.setZones(zones);
        llZones.removeAllViews();
        tvEmpty.setVisibility(zones.isEmpty() ? View.VISIBLE : View.GONE);
        double la = SafetyPrefs.getFixLat(this), lo = SafetyPrefs.getFixLng(this);
        for (final SafetyPrefs.Zone z : zones) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackgroundResource(R.drawable.bg_chip_status);
            int pad = Ui.dp(this, 12);
            row.setPadding(pad, pad, pad, pad);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rlp.topMargin = Ui.dp(this, 8);

            TextView dot = new TextView(this);
            dot.setText(z.safe ? "✓" : "!");
            dot.setGravity(Gravity.CENTER);
            dot.setTextColor(ContextCompat.getColor(this, z.safe ? R.color.accent_green : R.color.panic_red));
            dot.setBackgroundResource(z.safe ? R.drawable.bg_circle_soft_green : R.drawable.bg_circle_soft_red);
            dot.setTextSize(18);
            row.addView(dot, new LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40)));

            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            clp.setMarginStart(Ui.dp(this, 12));
            TextView t1 = new TextView(this);
            t1.setText(z.name);
            t1.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
            t1.setTextSize(15);
            t1.setTypeface(null, android.graphics.Typeface.BOLD);
            col.addView(t1);
            TextView t2 = new TextView(this);
            StringBuilder sb = new StringBuilder();
            sb.append(getString(z.safe ? R.string.zone_type_safe : R.string.zone_type_unsafe))
                    .append(" · ").append(Ui.dateTime(z.time))
                    .append(" (").append(Ui.ago(this, z.time)).append(")");
            if (!Double.isNaN(la)) sb.append(" · ").append(DeviceStatus.formatDistance(GeoUtil.distance(la, lo, z.lat, z.lng)));
            if (z.note != null && !z.note.isEmpty()) sb.append("\n").append(z.note);
            t2.setText(sb.toString());
            t2.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
            t2.setTextSize(12);
            col.addView(t2);
            row.addView(col, clp);

            ImageButton del = new ImageButton(this);
            del.setImageResource(R.drawable.ic_delete2);
            del.setColorFilter(ContextCompat.getColor(this, R.color.panic_red));
            del.setBackgroundResource(android.R.color.transparent);
            del.setContentDescription(getString(R.string.delete));
            del.setOnClickListener(b -> {
                SafetyPrefs.removeZone(this, z.id);
                reload();
            });
            row.addView(del, new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44)));
            llZones.addView(row, rlp);
        }
        updateBanner();
    }

    private void updateBanner() {
        double la = SafetyPrefs.getFixLat(this), lo = SafetyPrefs.getFixLng(this);
        if (Double.isNaN(la)) {
            tvBanner.setBackgroundResource(R.drawable.bg_banner_warn);
            tvBanner.setText(R.string.zones_banner_nofix);
            return;
        }
        for (SafetyPrefs.Zone z : SafetyPrefs.getZones(this)) {
            double d = GeoUtil.distance(la, lo, z.lat, z.lng);
            if (d <= z.radius) {
                tvBanner.setBackgroundResource(z.safe ? R.drawable.bg_banner_good : R.drawable.bg_banner_ok);
                tvBanner.setText(getString(z.safe ? R.string.zones_inside_safe : R.string.zones_inside_unsafe, z.name));
                return;
            }
        }
        tvBanner.setBackgroundResource(R.drawable.bg_banner_good);
        tvBanner.setText(R.string.zones_banner_ok);
    }
}
