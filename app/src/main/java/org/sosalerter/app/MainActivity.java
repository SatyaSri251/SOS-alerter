package org.sosalerter.app;

import android.Manifest;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import com.google.android.material.materialswitch.MaterialSwitch;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.Spinner;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.sosalerter.app.data.db.entity.Contact;
import org.sosalerter.app.data.db.entity.EmergencySession;
import org.sosalerter.app.data.db.entity.SmsLog;
import org.sosalerter.app.data.repository.EmergencyRepository;
import org.sosalerter.app.safety.DeviceStatus;
import org.sosalerter.app.safety.LiveLocationProvider;
import org.sosalerter.app.safety.SafetyPrefs;
import org.sosalerter.app.safety.SmsHelper;
import org.sosalerter.app.safety.SuggestionEngine;
import org.sosalerter.app.service.EmergencyService;
import org.sosalerter.app.util.RiskAssessment;
import org.sosalerter.app.ui.ContactsAdapter;
import org.sosalerter.app.ui.HistoryAdapter;
import org.sosalerter.app.ui.MainViewModel;
import org.sosalerter.app.widget.SosButtonView;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import android.database.Cursor;
import android.provider.ContactsContract;
import android.net.Uri;
import android.location.LocationManager;
import androidx.appcompat.app.AppCompatDelegate;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.ArrayList;
import java.util.List;

public class MainActivity extends AppCompatActivity implements EmergencyService.ServiceListener {

    private static final int PERMISSIONS_REQUEST_CODE = 999;
    private static final int CONTACT_PICK_REQUEST_CODE = 888;

    private MainViewModel viewModel;
    private SessionManager sessionManager;
    private EmergencyRepository repository;

    // Service binding
    private EmergencyService emergencyService;
    private boolean isBound = false;

    // UI Panels
    private View panelSos;
    private View panelHistory;
    private View panelSettings;
    private BottomNavigationView bottomNavigation;

    // Header
    private android.widget.ImageButton btnTheme, btnBell;
    private TextView btnLang;
    private View bellDot;

    // Home panel
    private SosButtonView sosButton;
    private TextView tvHoldHint, tvHoldSub;
    private View layoutEmergencyButtons;
    private MaterialButton btnCancel, btnSafe;
    private LinearLayout bannerStatus;
    private ImageView ivBannerIcon;
    private TextView tvBannerTitle, tvBannerSub, tvBannerLive;
    private View dotLive;
    private TextView tvChipGps, tvChipGpsLbl, tvChipNet, tvChipNetLbl, tvChipBattery, tvChipBatteryLbl, tvChipTimer, tvChipTimerLbl;
    private ImageView tvChipGpsIcon, tvChipNetIcon, tvChipBatteryIcon, tvChipTimerIcon;
    private View cardDelivery;
    private LinearLayout llDelivery, llSuggestions, llTools;
    private TextView tvDeliveryNote;
    private TextView tvGpsStatus, tvLastEmergency;
    private TextView tvRiskLevel, tvRiskDetails;

    // Live state
    private LiveLocationProvider live;
    private boolean emergencyActive = false;
    private boolean countdownDone = false;
    private boolean highRisk = false;
    private int contactCount = -1;
    private List<Contact> currentContacts = new ArrayList<>();
    private EmergencySession latestSession;
    private LiveData<List<SmsLog>> smsLive;
    private int smsLiveSessionId = -1;
    private List<SmsLog> latestSmsLogs = new ArrayList<>();
    private String suggestionSignature = "";
    private int dashTicks = 0;

    private final Handler dashHandler = new Handler(Looper.getMainLooper());
    private final Runnable dashRunnable = new Runnable() {
        @Override
        public void run() {
            updateDashboard();
            dashHandler.postDelayed(this, 1000L);
        }
    };
    private final Handler riskUiHandler =
            new Handler(Looper.getMainLooper());
    private final Runnable riskUiRunnable = new Runnable() {
        @Override
        public void run() {
            updateRiskStatus();
            riskUiHandler.postDelayed(this, 2000);
        }
    };

    // History Panel UI
    private RecyclerView rvHistory, rvEvents;
    private HistoryAdapter historyAdapter;
    private EventAdapter eventAdapter;
    private ChipGroup chipsTimeline;
    private EditText etHistorySearch;
    private TextView tvTimelineEmpty;
    private List<EmergencySession> allSessions = new ArrayList<>();

    // Settings Panel UI
    private EditText etUserNameSetting, etMessageSetting, etSmsInterval;
    private MaterialSwitch cbPowerTriple, cbLongPress, cbVolumeCombo, cbShakeTrigger, cbVoiceTrigger;
    private RadioGroup rgAlertVolume;
    private MaterialSwitch cbSiren, cbFlashlight;
    private EditText etNewContactName, etNewContactPhone;
    private EditText etNewContactPriority;
    private MaterialButton btnAddContact, btnImportContact;
    private RecyclerView rvContacts;
    private ContactsAdapter contactsAdapter;

    // State
    private int editingContactId = -1;

    private final ServiceConnection serviceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            EmergencyService.LocalBinder binder = (EmergencyService.LocalBinder) service;
            emergencyService = binder.getService();
            isBound = true;
            emergencyService.setListener(MainActivity.this);
            // Start live risk monitoring immediately; it should not wait for an SOS event.
            emergencyService.startRiskMonitoring();
            updateRiskStatus();
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            isBound = false;
            emergencyService = null;
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        sessionManager = new SessionManager(this);
        viewModel = new ViewModelProvider(this).get(MainViewModel.class);
        repository = new EmergencyRepository(this);
        live = new LiveLocationProvider(this);

        // Bind Foreground Service
        Intent serviceIntent = new Intent(this, EmergencyService.class);
        startService(serviceIntent); // Ensure service lives independently
        bindService(serviceIntent, serviceConnection, Context.BIND_AUTO_CREATE);

        initializeUI();
        setupHeader();
        setupNavigation();
        setupSosPanel();
        buildToolkit();
        setupHistoryPanel();
        setupSettingsPanel();
        setupSafeLineSettings();

        // Request required runtime permissions so live GPS risk monitoring can start.
        checkAndRequestPermissions();

        // Resume a running check-in / journey monitor after the app process was recreated.
        if (SafetyPrefs.getCheckInEnd(this) > 0 || SafetyPrefs.isJourneyActive(this)) {
            org.sosalerter.app.safety.SafetyMonitorService.sync(this);
        }
    }

    private void initializeUI() {
        // Tab layouts
        panelSos = findViewById(R.id.panel_sos);
        panelHistory = findViewById(R.id.panel_history);
        panelSettings = findViewById(R.id.panel_settings);
        bottomNavigation = findViewById(R.id.bottom_navigation);

        btnTheme = findViewById(R.id.btnTheme);
        btnLang = findViewById(R.id.btnLang);
        btnBell = findViewById(R.id.btnBell);
        bellDot = findViewById(R.id.bellDot);

        sosButton = findViewById(R.id.sosButton);
        tvHoldHint = findViewById(R.id.tvHoldHint);
        tvHoldSub = findViewById(R.id.tvHoldSub);
        layoutEmergencyButtons = findViewById(R.id.layoutEmergencyButtons);
        btnCancel = findViewById(R.id.btnCancel);
        btnSafe = findViewById(R.id.btnSafe);
        bannerStatus = findViewById(R.id.bannerStatus);
        ivBannerIcon = findViewById(R.id.ivBannerIcon);
        tvBannerTitle = findViewById(R.id.tvBannerTitle);
        tvBannerSub = findViewById(R.id.tvBannerSub);
        tvBannerLive = findViewById(R.id.tvBannerLive);
        dotLive = findViewById(R.id.dotLive);
        tvChipGps = findViewById(R.id.tvChipGps);
        tvChipGpsLbl = findViewById(R.id.tvChipGpsLbl);
        tvChipGpsIcon = findViewById(R.id.tvChipGpsIcon);
        tvChipNet = findViewById(R.id.tvChipNet);
        tvChipNetLbl = findViewById(R.id.tvChipNetLbl);
        tvChipNetIcon = findViewById(R.id.tvChipNetIcon);
        tvChipBattery = findViewById(R.id.tvChipBattery);
        tvChipBatteryLbl = findViewById(R.id.tvChipBatteryLbl);
        tvChipBatteryIcon = findViewById(R.id.tvChipBatteryIcon);
        tvChipTimer = findViewById(R.id.tvChipTimer);
        tvChipTimerLbl = findViewById(R.id.tvChipTimerLbl);
        tvChipTimerIcon = findViewById(R.id.tvChipTimerIcon);
        cardDelivery = findViewById(R.id.cardDelivery);
        llDelivery = findViewById(R.id.llDelivery);
        tvDeliveryNote = findViewById(R.id.tvDeliveryNote);
        llSuggestions = findViewById(R.id.llSuggestions);
        llTools = findViewById(R.id.llTools);
        tvGpsStatus = findViewById(R.id.tvGpsStatus);
        tvLastEmergency = findViewById(R.id.tvLastEmergency);
        tvRiskLevel = findViewById(R.id.tvRiskLevel);
        tvRiskDetails = findViewById(R.id.tvRiskDetails);

        // History tab UI
        rvHistory = findViewById(R.id.rvHistory);
        rvEvents = findViewById(R.id.rvEvents);
        chipsTimeline = findViewById(R.id.chipsTimeline);
        etHistorySearch = findViewById(R.id.etHistorySearch);
        tvTimelineEmpty = findViewById(R.id.tvTimelineEmpty);

        // Settings tab UI
        etUserNameSetting = findViewById(R.id.etUserNameSetting);
        etMessageSetting = findViewById(R.id.etMessageSetting);
        etSmsInterval = findViewById(R.id.etSmsInterval);

        cbPowerTriple = findViewById(R.id.cbPowerTriple);
        cbLongPress = findViewById(R.id.cbLongPress);
        cbVolumeCombo = findViewById(R.id.cbVolumeCombo);
        cbShakeTrigger = findViewById(R.id.cbShakeTrigger);
        cbVoiceTrigger = findViewById(R.id.cbVoiceTrigger);

        rgAlertVolume = findViewById(R.id.rgAlertVolume);
        cbSiren = findViewById(R.id.cbSiren);
        cbFlashlight = findViewById(R.id.cbFlashlight);

        etNewContactName = findViewById(R.id.etNewContactName);
        etNewContactPhone = findViewById(R.id.etNewContactPhone);
        etNewContactPriority = findViewById(R.id.etNewContactPriority);
        btnAddContact = findViewById(R.id.btnAddContact);
        btnImportContact = findViewById(R.id.btnImportContact);
        rvContacts = findViewById(R.id.rvContacts);
    }

    // ------------------------------------------------------------------ header
    private boolean isNightNow() {
        return (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    private void setupHeader() {
        boolean night = isNightNow();
        btnTheme.setImageResource(night ? R.drawable.ic_sun : R.drawable.ic_moon);
        btnTheme.setOnClickListener(v -> {
            SafetyPrefs.setTheme(this, isNightNow() ? SafetyPrefs.THEME_LIGHT : SafetyPrefs.THEME_DARK);
            SafeLineApp.applyTheme(this);
        });

        boolean te = "te".equals(SafetyPrefs.getLang(this));
        btnLang.setText(te ? "EN" : "తె");
        btnLang.setOnClickListener(v -> {
            String next = "te".equals(SafetyPrefs.getLang(this)) ? "en" : "te";
            SafetyPrefs.setLang(this, next);
            SafeLineApp.applyLanguage(next);
        });

        btnBell.setOnClickListener(v -> {
            bottomNavigation.setSelectedItemId(R.id.nav_history);
            Chip ev = findViewById(R.id.chipTlEvents);
            if (ev != null) ev.setChecked(true);
        });
    }

    // TAB NAVIGATION
    private void setupNavigation() {
        if (bottomNavigation == null) return;
        bottomNavigation.setOnItemSelectedListener(item -> {
            int id = item.getItemId();
            if (id == R.id.nav_sos) {
                if (panelSos != null) panelSos.setVisibility(View.VISIBLE);
                if (panelHistory != null) panelHistory.setVisibility(View.GONE);
                if (panelSettings != null) panelSettings.setVisibility(View.GONE);
                return true;
            } else if (id == R.id.nav_history) {
                if (panelSos != null) panelSos.setVisibility(View.GONE);
                if (panelHistory != null) panelHistory.setVisibility(View.VISIBLE);
                if (panelSettings != null) panelSettings.setVisibility(View.GONE);
                refreshTimeline();
                return true;
            } else if (id == R.id.nav_settings) {
                if (panelSos != null) panelSos.setVisibility(View.GONE);
                if (panelHistory != null) panelHistory.setVisibility(View.GONE);
                if (panelSettings != null) panelSettings.setVisibility(View.VISIBLE);
                return true;
            } else if (id == R.id.nav_about) {
                Intent intent = new Intent(MainActivity.this, AboutActivity.class);
                startActivity(intent);
                return false;
            }
            return false;
        });
    }

    // ------------------------------------------------------------------ SOS panel
    private void triggerSos() {
        SafetyPrefs.addEvent(this, SafetyPrefs.EV_SOS, getString(R.string.ev_sos_triggered), getString(R.string.hold_trigger));
        resetResponseStatuses();
        if (isBound) {
            emergencyService.startEmergency("SOS Button");
        } else {
            Intent i = new Intent(this, EmergencyService.class)
                    .setAction("ACTION_TRIGGER_SOS")
                    .putExtra("EXTRA_TRIGGER_SOURCE", "SOS Button");
            startService(i);
        }
    }

    private void resetResponseStatuses() {
        new Thread(() -> {
            List<Contact> list = repository.getAllContactsSync();
            if (list == null) return;
            List<String> phones = new ArrayList<>();
            for (Contact c : list) phones.add(c.getPhoneNumber());
            SafetyPrefs.clearResponses(this, phones);
            SafetyPrefs.sp(this).edit().putLong("last_alert_t", System.currentTimeMillis()).apply();
        }).start();
    }

    private void setupSosPanel() {
        sosButton.setLabels(getString(R.string.sos_label_main), getString(R.string.sos_label_sub));
        sosButton.setListener(new SosButtonView.Listener() {
            @Override public void onHoldStarted() {
                tvHoldHint.setText(R.string.hold_keep);
            }
            @Override public void onHoldCancelled() {
                tvHoldHint.setText(R.string.hold_hint);
                Toast.makeText(MainActivity.this, R.string.hold_released, Toast.LENGTH_SHORT).show();
            }
            @Override public void onTriggered() {
                tvHoldHint.setText(R.string.hold_hint);
                triggerSos();
            }
        });
        sosButton.setOnClickListener(v -> Toast.makeText(this, R.string.hold_hint, Toast.LENGTH_SHORT).show());

        btnCancel.setOnClickListener(v -> {
            if (isBound) {
                emergencyService.stopEmergency();
            }
            SafetyPrefs.addEvent(this, SafetyPrefs.EV_SOS, getString(R.string.ev_sos_cancelled), "");
        });

        btnSafe.setOnClickListener(v -> {
            if (isBound) {
                emergencyService.stopEmergency();
            }
            SafetyPrefs.addEvent(this, SafetyPrefs.EV_SOS, getString(R.string.ev_sos_safe), "");
        });

        // Observe latest session for timestamp + delivery card
        viewModel.getLatestSession().observe(this, session -> {
            latestSession = session;
            if (session != null) {
                String time = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(new Date(session.getStartTime()));
                tvLastEmergency.setText(getString(R.string.last_sos, time, session.getTriggerType()));
                if (session.getId() != smsLiveSessionId) {
                    if (smsLive != null) smsLive.removeObservers(this);
                    smsLiveSessionId = session.getId();
                    smsLive = repository.getSmsLogsForSession(session.getId());
                    smsLive.observe(this, logs -> {
                        latestSmsLogs = logs == null ? new ArrayList<>() : logs;
                        renderDelivery();
                    });
                }
            } else {
                tvLastEmergency.setText(R.string.last_sos_never);
            }
            renderDelivery();
        });

        // Quick dial
        findViewById(R.id.tileDialPolice).setOnClickListener(v -> dial("100"));
        findViewById(R.id.tileDialAmbulance).setOnClickListener(v -> dial("108"));
        findViewById(R.id.tileDialFire).setOnClickListener(v -> dial("101"));
        findViewById(R.id.tileDialHospital).setOnClickListener(v -> openMapsSearch("hospital"));
        findViewById(R.id.tileLiveShare).setOnClickListener(v -> startActivity(new Intent(this, JourneyActivity.class)));
        findViewById(R.id.tileContacts).setOnClickListener(v -> startActivity(new Intent(this, ContactsActivity.class)));
        findViewById(R.id.btnSafetyTips).setOnClickListener(v -> showSafetyTips());

        bannerStatus.setOnClickListener(v -> {
            if (!DeviceStatus.isGpsEnabled(this)) {
                startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS));
            } else if (!DeviceStatus.isOnline(this)) {
                startActivity(new Intent(this, OfflineModeActivity.class));
            } else {
                startActivity(new Intent(this, JourneyActivity.class));
            }
        });
    }

    private void dial(String number) {
        startActivity(new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + number)));
    }

    private void openMapsSearch(String what) {
        double la = SafetyPrefs.getFixLat(this), lo = SafetyPrefs.getFixLng(this);
        Uri uri = Double.isNaN(la) ? Uri.parse("geo:0,0?q=" + Uri.encode(what))
                : Uri.parse("geo:" + la + "," + lo + "?q=" + Uri.encode(what));
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, uri));
        } catch (android.content.ActivityNotFoundException e) {
            Toast.makeText(this, R.string.no_maps_app, Toast.LENGTH_LONG).show();
        }
    }

    private void showSafetyTips() {
        String[] tips = getResources().getStringArray(R.array.safety_tips);
        StringBuilder sb = new StringBuilder();
        for (String t : tips) sb.append("•  ").append(t).append("\n\n");
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.view_safety_tips)
                .setMessage(sb.toString().trim())
                .setPositiveButton(R.string.ok, null)
                .show();
    }

    // ------------------------------------------------------------------ toolkit grid
    private static class Tool {
        final int icon, title, desc; final Class<?> target;
        Tool(int icon, int title, int desc, Class<?> target) { this.icon = icon; this.title = title; this.desc = desc; this.target = target; }
    }

    private void buildToolkit() {
        Tool[] tools = new Tool[]{
                new Tool(R.drawable.ic_route, R.string.feature_journey, R.string.feature_journey_desc, JourneyActivity.class),
                new Tool(R.drawable.ic_timer, R.string.feature_checkin, R.string.feature_checkin_desc, CheckInActivity.class),
                new Tool(R.drawable.ic_phone, R.string.feature_fakecall, R.string.feature_fakecall_desc, FakeCallActivity.class),
                new Tool(R.drawable.ic_map, R.string.feature_zones, R.string.feature_zones_desc, SafetyZonesActivity.class),
                new Tool(R.drawable.ic_wifi, R.string.feature_offline, R.string.feature_offline_desc, OfflineModeActivity.class),
                new Tool(R.drawable.ic_mic, R.string.feature_evidence, R.string.feature_evidence_desc, EvidenceActivity.class),
                new Tool(R.drawable.ic_policy, R.string.feature_riskmap, R.string.feature_riskmap_desc, RiskMapActivity.class),
                new Tool(R.drawable.ic_pin, R.string.feature_saferoute, R.string.feature_saferoute_desc, SafeRouteActivity.class),
                new Tool(R.drawable.ic_forum, R.string.feature_diary, R.string.feature_diary_desc, SafetyDiaryActivity.class),
                new Tool(R.drawable.ic_tips, R.string.feature_ai, R.string.feature_ai_desc, AskAiActivity.class),
                new Tool(R.drawable.ic_settings, R.string.feature_admin, R.string.feature_admin_desc, AdminDashboardActivity.class),
        };
        llTools.removeAllViews();
        LayoutInflater inf = LayoutInflater.from(this);
        for (int i = 0; i < tools.length; i += 2) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.topMargin = Ui.dp(this, 10);
            for (int k = 0; k < 2; k++) {
                if (i + k >= tools.length) {
                    View spacer = new View(this);
                    row.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
                    continue;
                }
                final Tool t = tools[i + k];
                View tile = inf.inflate(R.layout.item_tool_tile, row, false);
                ((ImageView) tile.findViewById(R.id.ivTool)).setImageResource(t.icon);
                ((TextView) tile.findViewById(R.id.tvToolTitle)).setText(t.title);
                ((TextView) tile.findViewById(R.id.tvToolDesc)).setText(t.desc);
                LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) tile.getLayoutParams();
                lp.setMarginStart(k == 0 ? 0 : Ui.dp(this, 5));
                lp.setMarginEnd(k == 0 ? Ui.dp(this, 5) : 0);
                tile.setOnClickListener(v -> startActivity(new Intent(MainActivity.this, t.target)));
                row.addView(tile, lp);
            }
            llTools.addView(row, rlp);
        }
    }

    // ------------------------------------------------------------------ live dashboard
    private void setBanner(int bgRes, int iconRes, int iconTint, int titleColor, int subColor,
                           String title, String sub, String live, int dotColor) {
        bannerStatus.setBackgroundResource(bgRes);
        ivBannerIcon.setImageResource(iconRes);
        ivBannerIcon.setColorFilter(ContextCompat.getColor(this, iconTint));
        tvBannerTitle.setText(title);
        tvBannerTitle.setTextColor(ContextCompat.getColor(this, titleColor));
        tvBannerSub.setText(sub);
        tvBannerSub.setTextColor(ContextCompat.getColor(this, subColor));
        tvBannerLive.setText(live);
        tvBannerLive.setTextColor(ContextCompat.getColor(this, titleColor == R.color.white ? R.color.white : R.color.text_primary));
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(ContextCompat.getColor(this, dotColor));
        dotLive.setBackground(g);
    }

    private void updateDashboard() {
        dashTicks++;
        boolean gps = DeviceStatus.isGpsEnabled(this);
        boolean online = DeviceStatus.isOnline(this);
        int battery = DeviceStatus.batteryPercent(this);
        boolean charging = DeviceStatus.isCharging(this);
        long now = System.currentTimeMillis();

        // chips
        long fixTime = SafetyPrefs.getFixTime(this);
        float acc = SafetyPrefs.getFixAcc(this);
        long fixAgeSec = fixTime == 0 ? -1 : Math.max(0, (now - fixTime) / 1000L);
        if (!gps) {
            tvChipGps.setText(R.string.chip_off);
            tvChipGps.setTextColor(ContextCompat.getColor(this, R.color.panic_red));
            tvChipGpsLbl.setText(R.string.chip_gps);
        } else if (fixAgeSec < 0 || fixAgeSec > 120) {
            tvChipGps.setText(R.string.chip_searching);
            tvChipGps.setTextColor(ContextCompat.getColor(this, R.color.accent_amber));
            tvChipGpsLbl.setText(R.string.chip_gps);
        } else {
            tvChipGps.setText(acc > 0 ? "±" + Math.round(acc) + " m" : getString(R.string.chip_locked));
            tvChipGps.setTextColor(ContextCompat.getColor(this, R.color.accent_green));
            tvChipGpsLbl.setText(getString(R.string.chip_gps_updated, fixAgeSec));
        }
        tvChipNet.setText(online ? R.string.net_online : R.string.net_offline);
        tvChipNet.setTextColor(ContextCompat.getColor(this, online ? R.color.accent_green : R.color.accent_amber));
        tvChipNetLbl.setText(R.string.chip_network);
        tvChipBattery.setText(battery >= 0 ? battery + "%" : "--");
        tvChipBattery.setTextColor(ContextCompat.getColor(this,
                battery >= 0 && battery <= 15 && !charging ? R.color.panic_red : R.color.text_primary));
        tvChipBatteryLbl.setText(charging ? R.string.chip_charging : R.string.chip_battery);

        long ci = SafetyPrefs.getCheckInEnd(this);
        if (ci > 0) {
            tvChipTimer.setText(Ui.mmss(Math.max(0, (ci - now) / 1000L)));
            tvChipTimer.setTextColor(ContextCompat.getColor(this, R.color.panic_red));
            tvChipTimerLbl.setText(R.string.chip_checkin);
        } else if (SafetyPrefs.isJourneyActive(this)) {
            tvChipTimer.setText(Ui.mmss(Math.max(0, (SafetyPrefs.getJourneyEta(this) - now) / 1000L)));
            tvChipTimer.setTextColor(ContextCompat.getColor(this, R.color.panic_red));
            tvChipTimerLbl.setText(R.string.chip_journey);
        } else {
            tvChipTimer.setText("—");
            tvChipTimer.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
            tvChipTimerLbl.setText(R.string.chip_no_timer);
        }

        // banner
        if (emergencyActive) {
            setBanner(R.drawable.bg_banner_alert, R.drawable.ic_siren, R.color.white, R.color.white, R.color.white,
                    getString(R.string.banner_emergency_title), getString(R.string.banner_emergency_sub),
                    getString(R.string.banner_live), R.color.white);
        } else if (!gps) {
            setBanner(R.drawable.bg_banner_warn, R.drawable.ic_gps, R.color.accent_amber, R.color.accent_amber, R.color.text_secondary,
                    getString(R.string.banner_gps_off_title), getString(R.string.banner_gps_off_sub),
                    getString(R.string.chip_off), R.color.panic_red);
        } else if (!online) {
            setBanner(R.drawable.bg_banner_warn, R.drawable.ic_wifi, R.color.accent_amber, R.color.accent_amber, R.color.text_secondary,
                    getString(R.string.banner_offline_title), getString(R.string.banner_offline_sub),
                    getString(R.string.net_offline), R.color.accent_amber);
        } else {
            setBanner(R.drawable.bg_banner_ok, R.drawable.ic_pin, R.color.panic_red, R.color.panic_red, R.color.text_secondary,
                    getString(R.string.banner_safe_title), getString(R.string.banner_safe_sub),
                    getString(R.string.banner_live), R.color.accent_green);
        }

        bellDot.setVisibility(SafetyPrefs.getPromptAt(this) > 0 || !SafetyPrefs.getQueue(this).isEmpty()
                ? View.VISIBLE : View.GONE);

        // hint line shows what the dashboard knows about location sharing
        if (dashTicks % 2 == 0) renderDelivery();

        if (dashTicks % 5 == 1) refreshSuggestions();
    }

    private void refreshSuggestions() {
        if (contactCount < 0) return;
        List<SuggestionEngine.Suggestion> list = SuggestionEngine.build(this, contactCount, highRisk);
        StringBuilder sig = new StringBuilder();
        for (SuggestionEngine.Suggestion s : list) sig.append(s.text).append('|');
        if (sig.toString().equals(suggestionSignature)) return;
        suggestionSignature = sig.toString();
        llSuggestions.removeAllViews();
        LayoutInflater inf = LayoutInflater.from(this);
        for (final SuggestionEngine.Suggestion s : list) {
            View row = inf.inflate(R.layout.item_suggestion, llSuggestions, false);
            ImageView iv = row.findViewById(R.id.ivSg);
            iv.setImageResource(s.icon);
            iv.setColorFilter(ContextCompat.getColor(this, s.urgent ? R.color.panic_red : R.color.accent_blue));
            iv.setBackgroundResource(s.urgent ? R.drawable.bg_circle_soft_red : R.drawable.bg_circle_soft_blue);
            ((TextView) row.findViewById(R.id.tvSg)).setText(s.text);
            TextView btn = row.findViewById(R.id.btnSg);
            btn.setText(s.actionLabel);
            btn.setOnClickListener(v -> runSuggestion(s.action));
            llSuggestions.addView(row);
        }
    }

    private void runSuggestion(SuggestionEngine.Action a) {
        switch (a) {
            case ENABLE_GPS: startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)); break;
            case JOURNEY: startActivity(new Intent(this, JourneyActivity.class)); break;
            case CHECKIN: startActivity(new Intent(this, CheckInActivity.class)); break;
            case CONTACTS: startActivity(new Intent(this, ContactsActivity.class)); break;
            case OFFLINE: startActivity(new Intent(this, OfflineModeActivity.class)); break;
            case ZONES: startActivity(new Intent(this, SafetyZonesActivity.class)); break;
            case FAKECALL: startActivity(new Intent(this, FakeCallActivity.class)); break;
            case FLUSH_QUEUE:
                SmsHelper.flushQueue(this);
                Toast.makeText(this, R.string.offline_retrying, Toast.LENGTH_SHORT).show();
                break;
            default: break;
        }
    }

    // ------------------------------------------------------------------ delivery status card
    private int statusLabel(String st) {
        switch (st) {
            case "RESPONDED": return R.string.status_responded;
            case "CALLING": return R.string.status_calling;
            case "DELIVERED": return R.string.status_delivered;
            case "SENT": return R.string.status_sent;
            case "QUEUED": return R.string.status_queued;
            case "FAILED": return R.string.status_failed;
            default: return R.string.status_sending;
        }
    }

    private void renderDelivery() {
        boolean recent = latestSession != null && (System.currentTimeMillis() - latestSession.getStartTime()) < 3L * 60 * 60 * 1000;
        boolean show = (emergencyActive || recent) && !currentContacts.isEmpty();
        cardDelivery.setVisibility(show ? View.VISIBLE : View.GONE);
        if (!show) return;

        while (llDelivery.getChildCount() > 2) llDelivery.removeViewAt(2);
        tvDeliveryNote.setText(emergencyActive && !countdownDone ? R.string.delivery_waiting : R.string.delivery_note);
        LayoutInflater inf = LayoutInflater.from(this);
        for (int i = 0; i < currentContacts.size(); i++) {
            Contact c = currentContacts.get(i);
            if (!SafetyPrefs.allows(this, c.getId(), SafetyPrefs.PERM_SOS)) continue;
            String st = SafetyPrefs.getResponse(this, c.getPhoneNumber());
            // fall back to the SMS log written by the emergency service
            for (SmsLog log : latestSmsLogs) {
                if (SafetyPrefs.normalize(log.getContactPhone()).equals(SafetyPrefs.normalize(c.getPhoneNumber()))) {
                    String ls = log.getStatus() == null ? "" : log.getStatus();
                    String derived = ls.startsWith("SENT") ? "SENT" : ls.startsWith("FAILED") ? "FAILED" : "NONE";
                    if (SmsHelper.rank(derived) > SmsHelper.rank(st)) st = derived;
                }
            }
            View row = inf.inflate(R.layout.item_delivery_row, llDelivery, false);
            ((TextView) row.findViewById(R.id.tvDlInitial)).setText(c.getName().isEmpty() ? "?" : c.getName().substring(0, 1).toUpperCase());
            ((TextView) row.findViewById(R.id.tvDlName)).setText(c.getName());
            ((TextView) row.findViewById(R.id.tvDlRole)).setText(i == 0 ? R.string.role_primary : (i == 1 ? R.string.role_secondary : R.string.role_trusted));
            TextView tvSt = row.findViewById(R.id.tvDlStatus);
            tvSt.setText(statusLabel(st));
            int fg, bg;
            switch (st) {
                case "RESPONDED": case "DELIVERED": fg = R.color.accent_green; bg = R.color.soft_green_bg; break;
                case "SENT": case "CALLING": fg = R.color.accent_blue; bg = R.color.soft_blue_bg; break;
                case "QUEUED": fg = R.color.accent_amber; bg = R.color.soft_amber_bg; break;
                case "FAILED": fg = R.color.panic_red; bg = R.color.soft_red_bg; break;
                default: fg = R.color.text_secondary; bg = R.color.m3_surface_variant; break;
            }
            tvSt.setTextColor(ContextCompat.getColor(this, fg));
            GradientDrawable gd = new GradientDrawable();
            gd.setCornerRadius(Ui.dp(this, 14));
            gd.setColor(ContextCompat.getColor(this, bg));
            tvSt.setBackground(gd);
            final Contact fc = c;
            row.setOnClickListener(v -> startActivity(new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + fc.getPhoneNumber()))));
            llDelivery.addView(row);
        }
    }

    // ------------------------------------------------------------------ timeline (SOS history + safety events)
    private void setupHistoryPanel() {
        rvHistory.setLayoutManager(new LinearLayoutManager(this));
        rvEvents.setLayoutManager(new LinearLayoutManager(this));

        historyAdapter = new HistoryAdapter(repository);
        rvHistory.setAdapter(historyAdapter);
        eventAdapter = new EventAdapter();
        rvEvents.setAdapter(eventAdapter);

        viewModel.getAllSessions().observe(this, sessions -> {
            allSessions = sessions == null ? new ArrayList<>() : sessions;
            refreshTimeline();
        });

        chipsTimeline.setOnCheckedStateChangeListener((group, ids) -> refreshTimeline());
        etHistorySearch.addTextChangedListener(new SimpleTextWatcher() {
            @Override public void afterTextChanged(Editable s) { refreshTimeline(); }
        });
    }

    private void refreshTimeline() {
        if (chipsTimeline == null) return;
        String q = etHistorySearch.getText() == null ? "" : etHistorySearch.getText().toString().trim().toLowerCase();
        boolean events = chipsTimeline.getCheckedChipId() == R.id.chipTlEvents;
        rvHistory.setVisibility(events ? View.GONE : View.VISIBLE);
        rvEvents.setVisibility(events ? View.VISIBLE : View.GONE);
        int count;
        if (events) {
            List<SafetyPrefs.Event> filtered = new ArrayList<>();
            for (SafetyPrefs.Event e : SafetyPrefs.getEvents(this)) {
                String hay = (e.title + " " + e.detail + " " + e.type + " " + Ui.dateTime(e.time)).toLowerCase();
                if (q.isEmpty() || hay.contains(q)) filtered.add(e);
            }
            eventAdapter.set(filtered);
            count = filtered.size();
        } else {
            List<EmergencySession> filtered = new ArrayList<>();
            for (EmergencySession s : allSessions) {
                String hay = (s.getTriggerType() + " " + Ui.dateTime(s.getStartTime())).toLowerCase();
                if (q.isEmpty() || hay.contains(q)) filtered.add(s);
            }
            historyAdapter.setSessions(filtered);
            count = filtered.size();
        }
        tvTimelineEmpty.setVisibility(count == 0 ? View.VISIBLE : View.GONE);
    }

    private class EventAdapter extends RecyclerView.Adapter<EventAdapter.VH> {
        private List<SafetyPrefs.Event> items = new ArrayList<>();

        void set(List<SafetyPrefs.Event> list) { items = list; notifyDataSetChanged(); }

        class VH extends RecyclerView.ViewHolder {
            ImageView icon; TextView title, detail, time;
            VH(View v) {
                super(v);
                icon = v.findViewById(R.id.ivEv);
                title = v.findViewById(R.id.tvEvTitle2);
                detail = v.findViewById(R.id.tvEvDetail);
                time = v.findViewById(R.id.tvEvTime);
            }
        }

        @NonNull @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new VH(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_event, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull VH h, int position) {
            SafetyPrefs.Event e = items.get(position);
            int icon = R.drawable.ic_shield;
            switch (e.type) {
                case SafetyPrefs.EV_JOURNEY: icon = R.drawable.ic_route; break;
                case SafetyPrefs.EV_CHECKIN: icon = R.drawable.ic_timer; break;
                case SafetyPrefs.EV_DEVIATION: icon = R.drawable.ic_pin; break;
                case SafetyPrefs.EV_FAKECALL: icon = R.drawable.ic_phone; break;
                case SafetyPrefs.EV_ALERT: icon = R.drawable.ic_bell; break;
                case SafetyPrefs.EV_QUEUE: icon = R.drawable.ic_wifi; break;
                case SafetyPrefs.EV_ZONE: icon = R.drawable.ic_map; break;
                case SafetyPrefs.EV_SOS: icon = R.drawable.ic_siren; break;
                default: break;
            }
            h.icon.setImageResource(icon);
            h.title.setText(e.title);
            h.detail.setText(e.detail == null ? "" : e.detail);
            h.detail.setVisibility(e.detail == null || e.detail.isEmpty() ? View.GONE : View.VISIBLE);
            h.time.setText(Ui.dateTime(e.time));
        }

        @Override public int getItemCount() { return items.size(); }
    }

    // ------------------------------------------------------------------ extra settings (theme, language, message presets, voice phrase)
    private void setupSafeLineSettings() {
        MaterialButtonToggleGroup themeGroup = findViewById(R.id.toggleTheme);
        int theme = SafetyPrefs.getTheme(this);
        themeGroup.check(theme == SafetyPrefs.THEME_DARK ? R.id.btnThemeDark
                : theme == SafetyPrefs.THEME_SYSTEM ? R.id.btnThemeSystem : R.id.btnThemeLight);
        // Use real click listeners (not checked-state listeners): Android restores the old
        // checked state when the screen is recreated, which must never overwrite the user's choice.
        findViewById(R.id.btnThemeLight).setOnClickListener(v -> chooseTheme(SafetyPrefs.THEME_LIGHT));
        findViewById(R.id.btnThemeDark).setOnClickListener(v -> chooseTheme(SafetyPrefs.THEME_DARK));
        findViewById(R.id.btnThemeSystem).setOnClickListener(v -> chooseTheme(SafetyPrefs.THEME_SYSTEM));

        MaterialButtonToggleGroup langGroup = findViewById(R.id.toggleLang);
        langGroup.check("te".equals(SafetyPrefs.getLang(this)) ? R.id.btnLangTe : R.id.btnLangEn);
        findViewById(R.id.btnLangEn).setOnClickListener(v -> chooseLanguage("en"));
        findViewById(R.id.btnLangTe).setOnClickListener(v -> chooseLanguage("te"));

        // message presets
        ChipGroup presets = findViewById(R.id.chipsPresets);
        String[] list = getResources().getStringArray(R.array.message_presets);
        for (final String p : list) {
            Chip chip = new Chip(this);
            chip.setText(p);
            chip.setCheckable(false);
            chip.setOnClickListener(v -> {
                if (etMessageSetting != null) etMessageSetting.setText(p);
                sessionManager.saveCustomMessage(p);
                updateMessagePreview();
            });
            presets.addView(chip);
        }
        if (etMessageSetting != null) {
            etMessageSetting.addTextChangedListener(new SimpleTextWatcher() {
                @Override public void afterTextChanged(Editable s) { updateMessagePreview(); }
            });
        }
        updateMessagePreview();

        EditText phrase = findViewById(R.id.etVoicePhrase);
        phrase.setText(sessionManager.getVoicePhrase());
        phrase.addTextChangedListener(new SimpleTextWatcher() {
            @Override public void afterTextChanged(Editable s) {
                String t = s.toString().trim();
                if (!t.isEmpty()) sessionManager.saveVoicePhrase(t);
            }
        });
    }

    private void chooseTheme(int mode) {
        if (mode != SafetyPrefs.getTheme(this)) {
            SafetyPrefs.setTheme(this, mode);
            SafeLineApp.applyTheme(this);
        }
    }

    private void chooseLanguage(String lang) {
        if (!lang.equals(SafetyPrefs.getLang(this))) {
            SafetyPrefs.setLang(this, lang);
            SafeLineApp.applyLanguage(lang);
        }
    }

    // Re-apply the real saved selection after Android restores view state.
    @Override
    protected void onRestoreInstanceState(@NonNull Bundle savedInstanceState) {
        super.onRestoreInstanceState(savedInstanceState);
        MaterialButtonToggleGroup tg = findViewById(R.id.toggleTheme);
        MaterialButtonToggleGroup lg = findViewById(R.id.toggleLang);
        int theme = SafetyPrefs.getTheme(this);
        if (tg != null) tg.check(theme == SafetyPrefs.THEME_DARK ? R.id.btnThemeDark
                : theme == SafetyPrefs.THEME_SYSTEM ? R.id.btnThemeSystem : R.id.btnThemeLight);
        if (lg != null) lg.check("te".equals(SafetyPrefs.getLang(this)) ? R.id.btnLangTe : R.id.btnLangEn);
    }

    private void updateMessagePreview() {
        TextView tv = findViewById(R.id.tvMessagePreview);
        if (tv == null) return;
        String msg = sessionManager.getCustomMessage();
        if (msg == null || msg.trim().isEmpty()) msg = getString(R.string.default_sos_message);
        tv.setText(getString(R.string.message_preview, msg));
    }

    // CONFIGURATION PANEL SETUP
    private void setupSettingsPanel() {
        // Profile fields
        // Profile fields
        if (etUserNameSetting != null) {
            etUserNameSetting.setText(sessionManager.getUserName());
            etUserNameSetting.addTextChangedListener(new SimpleTextWatcher() {
                @Override
                public void afterTextChanged(Editable s) {
                    sessionManager.saveUserName(s.toString().trim());
                }
            });
        }

        if (etMessageSetting != null) {
            etMessageSetting.setText(sessionManager.getCustomMessage());
            etMessageSetting.addTextChangedListener(new SimpleTextWatcher() {
                @Override
                public void afterTextChanged(Editable s) {
                    sessionManager.saveCustomMessage(s.toString().trim());
                }
            });
        }

        if (etSmsInterval != null) {
            etSmsInterval.setText(String.valueOf(sessionManager.getSmsIntervalSeconds()));
            etSmsInterval.addTextChangedListener(new SimpleTextWatcher() {
                @Override
                public void afterTextChanged(Editable s) {
                    try {
                        int val = Integer.parseInt(s.toString().trim());
                        if (val > 5) {
                            sessionManager.saveSmsIntervalSeconds(val);
                        }
                    } catch (NumberFormatException ignored) {}
                }
            });
        }

        // Activation Checkboxes
        if (cbPowerTriple != null) {
            cbPowerTriple.setChecked(sessionManager.isTriggerPowerTriple());
            cbPowerTriple.setOnCheckedChangeListener((bView, checked) -> {
                sessionManager.setTriggerPowerTriple(checked);
                syncServiceSettings();
            });
        }

        if (cbLongPress != null) {
            // The SOS button now always needs a 3 second hold, so this legacy option is hidden.
            View longPressRow = (View) cbLongPress;
            longPressRow.setVisibility(View.GONE);
            cbLongPress.setChecked(sessionManager.isTriggerLongPress());
            cbLongPress.setOnCheckedChangeListener((bView, checked) -> {
                sessionManager.setTriggerLongPress(checked);
            });
        }

        if (cbVolumeCombo != null) {
            cbVolumeCombo.setChecked(sessionManager.isTriggerVolumeCombo());
            cbVolumeCombo.setOnCheckedChangeListener((bView, checked) -> {
                sessionManager.setTriggerVolumeCombo(checked);
                syncServiceSettings();
            });
        }

        if (cbShakeTrigger != null) {
            cbShakeTrigger.setChecked(sessionManager.isTriggerShake());
            cbShakeTrigger.setOnCheckedChangeListener((bView, checked) -> {
                sessionManager.setTriggerShake(checked);
                syncServiceSettings();
            });
        }

        if (cbVoiceTrigger != null) {
            cbVoiceTrigger.setChecked(sessionManager.isTriggerVoice());
            cbVoiceTrigger.setOnCheckedChangeListener((bView, checked) -> {
                sessionManager.setTriggerVoice(checked);
                syncServiceSettings();
            });
        }

        // Siren and Flash Options
        if (cbSiren != null) {
            cbSiren.setChecked(sessionManager.isSirenEnabled());
            cbSiren.setOnCheckedChangeListener((bView, checked) -> {
                sessionManager.setSirenEnabled(checked);
            });
        }

        if (cbFlashlight != null) {
            cbFlashlight.setChecked(sessionManager.isFlashlightEnabled());
            cbFlashlight.setOnCheckedChangeListener((bView, checked) -> {
                sessionManager.setFlashlightEnabled(checked);
            });
        }

        // Loud/Silent selection
        if (rgAlertVolume != null) {
            if (sessionManager.isLoudMode()) {
                rgAlertVolume.check(R.id.rbLoud);
            } else {
                rgAlertVolume.check(R.id.rbSilent);
            }
            rgAlertVolume.setOnCheckedChangeListener((group, checkedId) -> {
                sessionManager.setLoudMode(checkedId == R.id.rbLoud);
            });
        }

        // Contacts list management
        if (rvContacts != null) {
            rvContacts.setLayoutManager(new LinearLayoutManager(this));
            contactsAdapter = new ContactsAdapter(
                contact -> {
                    viewModel.deleteContact(contact);
                    if (editingContactId == contact.getId()) {
                        editingContactId = -1;
                        if (etNewContactName != null) etNewContactName.setText("");
                        if (etNewContactPhone != null) etNewContactPhone.setText("");
                        if (etNewContactPriority != null) etNewContactPriority.setText("");
                        if (btnAddContact != null) btnAddContact.setIcon(ContextCompat.getDrawable(this, R.drawable.ic_add));
                    }
                },
                contact -> {
                    editingContactId = contact.getId();
                    if (etNewContactName != null) etNewContactName.setText(contact.getName());
                    if (etNewContactPhone != null) etNewContactPhone.setText(contact.getPhoneNumber());
                    if (etNewContactPriority != null) etNewContactPriority.setText(String.valueOf(contact.getPriority()));
                    if (btnAddContact != null) btnAddContact.setIcon(ContextCompat.getDrawable(this, R.drawable.ic_shield));
                    Toast.makeText(this, "Editing contact: " + contact.getName(), Toast.LENGTH_SHORT).show();
                }
            );
            rvContacts.setAdapter(contactsAdapter);
        }

        // Observe contacts list
        viewModel.getAllContacts().observe(this, contacts -> {
            if (contacts != null) {
                contactsAdapter.setContacts(contacts);
                
                contactCount = contacts.size();
                currentContacts = new ArrayList<>(contacts);

                // Pre-populate priority hint if adding new contact
                if (editingContactId == -1) {
                    int nextPriority = 1;
                    for (Contact c : contacts) {
                        if (c.getPriority() >= nextPriority) {
                            nextPriority = c.getPriority() + 1;
                        }
                    }
                    etNewContactPriority.setText(String.valueOf(nextPriority));
                }
            }
        });

        // Add / Update contact action
        btnAddContact.setOnClickListener(v -> {
            String name = etNewContactName.getText().toString().trim();
            String phone = etNewContactPhone.getText().toString().trim();
            String priStr = etNewContactPriority.getText().toString().trim();

            if (name.isEmpty() || phone.isEmpty()) {
                Toast.makeText(this, "Please enter name and phone number", Toast.LENGTH_SHORT).show();
                return;
            }

            int priority = 1;
            if (!priStr.isEmpty()) {
                try {
                    priority = Integer.parseInt(priStr);
                } catch (NumberFormatException ignored) {}
            }

            if (editingContactId != -1) {
                Contact contact = new Contact(name, phone, priority);
                contact.setId(editingContactId);
                viewModel.updateContact(contact);
                editingContactId = -1;
                btnAddContact.setIcon(ContextCompat.getDrawable(this, R.drawable.ic_add));
                Toast.makeText(this, "Contact updated successfully", Toast.LENGTH_SHORT).show();
            } else {
                Contact contact = new Contact(name, phone, priority);
                viewModel.insertContact(contact);
                Toast.makeText(this, "Contact added successfully", Toast.LENGTH_SHORT).show();
            }

            etNewContactName.setText("");
            etNewContactPhone.setText("");
            etNewContactPriority.setText("");
        });

        // Import Contact Action
        btnImportContact.setOnClickListener(v -> {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.READ_CONTACTS}, 101);
            } else {
                pickContact();
            }
        });

        // About SOS Alerter button click listener
        View cardAboutApp = findViewById(R.id.cardAboutApp);
        if (cardAboutApp != null) {
            cardAboutApp.setOnClickListener(v -> {
                Intent intent = new Intent(MainActivity.this, AboutActivity.class);
                startActivity(intent);
            });
        }

        // Cloud Integration (Optional) Card
        View cardCloudIntegration = findViewById(R.id.cardCloudIntegration);
        if (cardCloudIntegration != null) {
            cardCloudIntegration.setOnClickListener(v -> showCloudSyncComingSoonDialog());
        }

        // Emergency Calling controls setup
        MaterialSwitch cbEnableCalling = findViewById(R.id.cbEnableCalling);
        Spinner spCallingContact = findViewById(R.id.spCallingContact);
        Spinner spCallingDelay = findViewById(R.id.spCallingDelay);

        if (cbEnableCalling != null && spCallingContact != null && spCallingDelay != null) {
            cbEnableCalling.setChecked(sessionManager.isEmergencyCallingEnabled());
            cbEnableCalling.setOnCheckedChangeListener((buttonView, isChecked) -> {
                if (isChecked) {
                    if (ContextCompat.checkSelfPermission(this, Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
                        cbEnableCalling.setChecked(false);
                        ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.CALL_PHONE}, 102);
                    } else {
                        sessionManager.setEmergencyCallingEnabled(true);
                    }
                } else {
                    sessionManager.setEmergencyCallingEnabled(false);
                }
            });

            // Populate Call Delay Spinner
            String[] delays = {"5 Seconds", "10 Seconds", "15 Seconds", "30 Seconds"};
            ArrayAdapter<String> delayAdapter = new ArrayAdapter<>(this,
                    android.R.layout.simple_spinner_item, delays);
            delayAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            spCallingDelay.setAdapter(delayAdapter);

            int savedDelay = sessionManager.getEmergencyCallDelay();
            if (savedDelay == 5) spCallingDelay.setSelection(0);
            else if (savedDelay == 10) spCallingDelay.setSelection(1);
            else if (savedDelay == 15) spCallingDelay.setSelection(2);
            else if (savedDelay == 30) spCallingDelay.setSelection(3);

            spCallingDelay.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                @Override
                public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                    int delay = 10;
                    if (position == 0) delay = 5;
                    else if (position == 1) delay = 10;
                    else if (position == 2) delay = 15;
                    else if (position == 3) delay = 30;
                    sessionManager.setEmergencyCallDelay(delay);
                }
                @Override
                public void onNothingSelected(AdapterView<?> parent) {}
            });

            // Populate spCallingContact dynamically from live contacts list
            viewModel.getAllContacts().observe(this, contacts -> {
                if (contacts != null) {
                    List<String> contactNames = new ArrayList<>();
                    for (Contact c : contacts) {
                        contactNames.add(c.getName() + " (" + c.getPhoneNumber() + ")");
                    }

                    if (contactNames.isEmpty()) {
                        contactNames.add("No Contacts Available");
                        spCallingContact.setEnabled(false);
                        cbEnableCalling.setEnabled(false);
                        cbEnableCalling.setChecked(false);
                        sessionManager.setEmergencyCallingEnabled(false);
                    } else {
                        spCallingContact.setEnabled(true);
                        cbEnableCalling.setEnabled(true);
                    }

                    ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                            android.R.layout.simple_spinner_item, contactNames);
                    adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
                    spCallingContact.setAdapter(adapter);

                    String savedPhone = sessionManager.getEmergencyCallPhone();
                    if (savedPhone != null && !savedPhone.isEmpty()) {
                        for (int i = 0; i < contacts.size(); i++) {
                            if (contacts.get(i).getPhoneNumber().equals(savedPhone)) {
                                spCallingContact.setSelection(i);
                                break;
                            }
                        }
                    } else if (!contacts.isEmpty()) {
                        sessionManager.setEmergencyCallPhone(contacts.get(0).getPhoneNumber());
                        spCallingContact.setSelection(0);
                    }
                }
            });

            spCallingContact.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                @Override
                public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                    List<Contact> currentContacts = viewModel.getAllContacts().getValue();
                    if (currentContacts != null && position < currentContacts.size()) {
                        Contact selected = currentContacts.get(position);
                        sessionManager.setEmergencyCallPhone(selected.getPhoneNumber());
                    }
                }
                @Override
                public void onNothingSelected(AdapterView<?> parent) {}
            });
        }
    }

    private void showCloudSyncComingSoonDialog() {
        if (isFinishing() || isDestroyed()) return;
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle("Cloud Sync")
                .setMessage("This feature is currently under development.\n\n" +
                        "Future Features:\n" +
                        "• Backup & Restore\n" +
                        "• Multi-device Sync\n" +
                        "• Emergency History Sync\n" +
                        "• Secure Media Backup")
                .setPositiveButton("OK", null)
                .show();
    }


    @Override
    protected void onResume() {
        super.onResume();
        updateGpsStatus();
        live.start();
        riskUiHandler.removeCallbacks(riskUiRunnable);
        riskUiHandler.post(riskUiRunnable);
        dashHandler.removeCallbacks(dashRunnable);
        dashHandler.post(dashRunnable);
        refreshTimeline();

        MaterialSwitch cbEnableCalling = findViewById(R.id.cbEnableCalling);
        if (cbEnableCalling != null) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
                cbEnableCalling.setChecked(false);
                sessionManager.setEmergencyCallingEnabled(false);
            } else {
                cbEnableCalling.setChecked(sessionManager.isEmergencyCallingEnabled());
            }
        }
        syncServiceSettings();
        SmsHelper.flushQueue(this);
    }

    private void updateRiskStatus() {
        if (tvRiskLevel == null || tvRiskDetails == null) {
            return;
        }

        if (emergencyService == null) {
            tvRiskLevel.setText(R.string.risk_waiting);
            tvRiskDetails.setText(R.string.risk_starting);
            return;
        }

        RiskAssessment.RiskResult result =
                emergencyService.getCurrentRiskResult();

        if (result == null) {
            tvRiskLevel.setText(R.string.risk_locating);
            tvRiskDetails.setText(R.string.risk_wait_fix);
            return;
        }

        highRisk = result.getLevel() == RiskAssessment.RiskLevel.HIGH;
        tvRiskLevel.setText(
                String.valueOf(result.getLevel())
        );

        tvRiskDetails.setText(
                result.getMessage() == null
                        ? "Risk details unavailable."
                        : result.getMessage()
        );

        if (result.getLevel()
                == RiskAssessment.RiskLevel.HIGH) {

            tvRiskLevel.setTextColor(
                    ContextCompat.getColor(
                            this,
                            R.color.panic_red
                    )
            );

        } else if (result.getLevel()
                == RiskAssessment.RiskLevel.MEDIUM) {

            tvRiskLevel.setTextColor(
                    ContextCompat.getColor(
                            this,
                            R.color.text_secondary
                    )
            );

        } else if (result.getLevel()
                == RiskAssessment.RiskLevel.NO_DATA) {

            tvRiskLevel.setTextColor(
                    ContextCompat.getColor(
                            this,
                            R.color.text_secondary
                    )
            );

        } else {

            tvRiskLevel.setTextColor(
                    ContextCompat.getColor(
                            this,
                            R.color.accent_green
                    )
            );
        }
    }

    private void updateGpsStatus() {
        if (tvGpsStatus == null) return;
        boolean hasPermission = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        LocationManager lm = (LocationManager) getSystemService(LOCATION_SERVICE);
        boolean gpsEnabled = false;
        try {
            gpsEnabled = lm != null && lm.isProviderEnabled(LocationManager.GPS_PROVIDER);
        } catch (Exception ignored) {}

        if (!hasPermission) {
            tvGpsStatus.setText(getString(R.string.gps_status_denied));
            tvGpsStatus.setTextColor(ContextCompat.getColor(this, R.color.panic_red));
        } else if (!gpsEnabled) {
            tvGpsStatus.setText(getString(R.string.gps_status_disabled));
            tvGpsStatus.setTextColor(ContextCompat.getColor(this, R.color.panic_red));
        } else {
            tvGpsStatus.setText(getString(R.string.gps_status_active));
            tvGpsStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_green));
        }
    }

    private void pickContact() {
        Intent intent = new Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI);
        startActivityForResult(intent, CONTACT_PICK_REQUEST_CODE);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == CONTACT_PICK_REQUEST_CODE && resultCode == RESULT_OK && data != null) {
            Uri contactUri = data.getData();
            if (contactUri != null) {
                String[] projection = new String[]{
                        ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                        ContactsContract.CommonDataKinds.Phone.NUMBER
                };
                try (Cursor cursor = getContentResolver().query(contactUri, projection, null, null, null)) {
                    if (cursor != null && cursor.moveToFirst()) {
                        int nameIndex = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME);
                        int phoneIndex = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER);
                        String name = nameIndex >= 0 ? cursor.getString(nameIndex) : "";
                        String phone = phoneIndex >= 0 ? cursor.getString(phoneIndex) : "";

                        etNewContactName.setText(name);
                        etNewContactPhone.setText(phone);
                        etNewContactPriority.requestFocus();
                    }
                } catch (Exception e) {
                    Toast.makeText(this, "Failed to read contact details", Toast.LENGTH_SHORT).show();
                }
            }
        }
    }

    private void syncServiceSettings() {
        if (isBound) {
            emergencyService.syncServiceState();
        }
    }

    // EMERGENCY SERVICE EVENT LISTENERS

    @Override
    public void onCountdownTick(int secondsRemaining) {
        runOnUiThread(() -> sosButton.setCountdown(secondsRemaining));
    }

    @Override
    public void onEmergencyStateChanged(boolean isActive, boolean isCountdownCompleted) {
        runOnUiThread(() -> {
            emergencyActive = isActive;
            countdownDone = isCountdownCompleted;
            if (isActive) {
                if (isCountdownCompleted) {
                    sosButton.setLabels(getString(R.string.sos_active), getString(R.string.sos_active_sub));
                    sosButton.setState(SosButtonView.State.ACTIVE);
                } else {
                    sosButton.setLabels(getString(R.string.sos_sending_in), getString(R.string.sos_label_sub));
                    sosButton.setState(SosButtonView.State.COUNTDOWN);
                }
                layoutEmergencyButtons.setVisibility(View.VISIBLE);
                btnCancel.setVisibility(isCountdownCompleted ? View.GONE : View.VISIBLE);
                btnSafe.setVisibility(isCountdownCompleted ? View.VISIBLE : View.GONE);
                tvHoldHint.setVisibility(View.GONE);
                tvHoldSub.setText(isCountdownCompleted ? R.string.sos_active_note : R.string.sos_countdown_note);
            } else {
                sosButton.setLabels(getString(R.string.sos_label_main), getString(R.string.sos_label_sub));
                sosButton.setState(SosButtonView.State.IDLE);
                layoutEmergencyButtons.setVisibility(View.GONE);
                tvHoldHint.setVisibility(View.VISIBLE);
                tvHoldHint.setText(R.string.hold_hint);
                tvHoldSub.setText(R.string.hold_sub);
            }
            renderDelivery();
            updateDashboard();
        });
    }

    @Override
    public void onMonitoringStateChanged(boolean isMonitoring) {
        // Monitoring status callback
    }

    // RUNTIME PERMISSIONS

    private void checkAndRequestPermissions() {
        List<String> listPermissionsNeeded = new ArrayList<>();
        listPermissionsNeeded.add(Manifest.permission.SEND_SMS);
        listPermissionsNeeded.add(Manifest.permission.RECORD_AUDIO);
        listPermissionsNeeded.add(Manifest.permission.CAMERA);
        listPermissionsNeeded.add(Manifest.permission.ACCESS_FINE_LOCATION);
        listPermissionsNeeded.add(Manifest.permission.ACCESS_COARSE_LOCATION);
        listPermissionsNeeded.add(Manifest.permission.RECEIVE_SMS);
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            listPermissionsNeeded.add(Manifest.permission.POST_NOTIFICATIONS);
        }

        List<String> listPermissionsToRequest = new ArrayList<>();
        for (String perm : listPermissionsNeeded) {
            if (ContextCompat.checkSelfPermission(this, perm) != PackageManager.PERMISSION_GRANTED) {
                listPermissionsToRequest.add(perm);
            }
        }

        if (!listPermissionsToRequest.isEmpty()) {
            ActivityCompat.requestPermissions(this, listPermissionsToRequest.toArray(new String[0]), PERMISSIONS_REQUEST_CODE);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == PERMISSIONS_REQUEST_CODE) {
            boolean someDenied = false;
            for (int result : grantResults) {
                if (result == PackageManager.PERMISSION_DENIED) {
                    someDenied = true;
                    break;
                }
            }
            boolean locationGranted =
                    ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                            || ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;

            if (locationGranted && emergencyService != null) {
                // GPS risk monitoring must not depend on camera/SMS/audio permissions.
                emergencyService.startRiskMonitoring();
            }

            if (someDenied) {
                Toast.makeText(this, getString(R.string.perm_some_denied), Toast.LENGTH_LONG).show();
            } else {
                Toast.makeText(this, getString(R.string.perm_done), Toast.LENGTH_SHORT).show();
                syncServiceSettings();
            }
            updateGpsStatus();
            updateRiskStatus();
        } else if (requestCode == 101) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                pickContact();
            } else {
                Toast.makeText(this, "Read contacts permission denied", Toast.LENGTH_SHORT).show();
            }
        } else if (requestCode == 102) {
            MaterialSwitch cbEnableCalling = findViewById(R.id.cbEnableCalling);
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                sessionManager.setEmergencyCallingEnabled(true);
                if (cbEnableCalling != null) cbEnableCalling.setChecked(true);
                Toast.makeText(this, "Emergency Calling enabled", Toast.LENGTH_SHORT).show();
            } else {
                sessionManager.setEmergencyCallingEnabled(false);
                if (cbEnableCalling != null) cbEnableCalling.setChecked(false);
                Toast.makeText(this, "Call Phone permission denied. Calling disabled.", Toast.LENGTH_SHORT).show();
            }
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        live.stop();
        riskUiHandler.removeCallbacks(riskUiRunnable);
        dashHandler.removeCallbacks(dashRunnable);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (isBound) {
            emergencyService.setListener(null);
            unbindService(serviceConnection);
            isBound = false;
        }
        if (historyAdapter != null) {
            historyAdapter.releaseMediaPlayer();
        }
    }

    private static abstract class SimpleTextWatcher implements TextWatcher {
        @Override
        public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

        @Override
        public void onTextChanged(CharSequence s, int start, int before, int count) {}
    }
}
