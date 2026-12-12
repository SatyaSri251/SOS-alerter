package org.sosalerter.app;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.chip.ChipGroup;
import com.google.android.material.textfield.TextInputEditText;

import org.sosalerter.app.safety.SafetyPrefs;

/** Fake Call: schedule a realistic incoming call to help leave an uncomfortable situation. */
public class FakeCallActivity extends AppCompatActivity {

    private TextInputEditText etName, etNumber;
    private ChipGroup chipsDelay, chipsTone;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_fake_call);
        Ui.header(this, R.string.feature_fakecall);

        etName = findViewById(R.id.etFakeName);
        etNumber = findViewById(R.id.etFakeNumber);
        chipsDelay = findViewById(R.id.chipsDelay);
        chipsTone = findViewById(R.id.chipsTone);

        etName.setText(SafetyPrefs.getFakeName(this));
        etNumber.setText(SafetyPrefs.getFakeNumber(this));
        int d = SafetyPrefs.getFakeDelaySec(this);
        chipsDelay.check(d == 0 ? R.id.delay0 : d == 30 ? R.id.delay30 : d == 60 ? R.id.delay60
                : d == 300 ? R.id.delay300 : R.id.delay10);
        int t = SafetyPrefs.getFakeRingtone(this);
        chipsTone.check(t == 1 ? R.id.tone1 : t == 2 ? R.id.tone2 : R.id.tone0);

        findViewById(R.id.btnScheduleFake).setOnClickListener(v -> schedule());
    }

    private void schedule() {
        String name = String.valueOf(etName.getText()).trim();
        String number = String.valueOf(etNumber.getText()).trim();
        if (name.isEmpty()) name = getString(R.string.fake_default_name);
        int id = chipsDelay.getCheckedChipId();
        int delay = id == R.id.delay0 ? 0 : id == R.id.delay30 ? 30 : id == R.id.delay60 ? 60
                : id == R.id.delay300 ? 300 : 10;
        int tid = chipsTone.getCheckedChipId();
        int tone = tid == R.id.tone1 ? 1 : tid == R.id.tone2 ? 2 : 0;
        SafetyPrefs.saveFake(this, name, number, delay, tone);

        Intent i = new Intent(this, FakeCallReceiver.class);
        i.putExtra("name", name);
        i.putExtra("number", number);
        i.putExtra("tone", tone);
        long at = System.currentTimeMillis() + delay * 1000L;
        PendingIntent pi = PendingIntent.getBroadcast(this, 4242, i,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        AlarmManager am = (AlarmManager) getSystemService(Context.ALARM_SERVICE);
        try {
            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
            } else {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
            }
        } catch (SecurityException e) {
            am.set(AlarmManager.RTC_WAKEUP, at, pi);
        }
        SafetyPrefs.addEvent(this, SafetyPrefs.EV_FAKECALL, getString(R.string.ev_fake_scheduled), name);
        Toast.makeText(this, delay == 0 ? getString(R.string.fake_calling_now)
                : getString(R.string.fake_scheduled_toast, delay), Toast.LENGTH_LONG).show();
        if (delay > 0) moveTaskToBack(true);
    }
}
