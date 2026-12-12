package org.sosalerter.app;

import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.app.NotificationManager;
import android.content.Context;
import android.media.AudioManager;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.media.ToneGenerator;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.View;
import android.view.WindowManager;
import android.animation.ValueAnimator;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import org.sosalerter.app.safety.SafetyPrefs;

/** Realistic-looking incoming call screen used by the Fake Call feature. */
public class FakeCallRingingActivity extends AppCompatActivity {

    private Ringtone ringtone;
    private ToneGenerator tone;
    private Vibrator vibrator;
    private ObjectAnimator pulse;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private long answeredAt = 0;
    private boolean ringing = true;
    private int toneMode = 0;

    private final Runnable beep = new Runnable() {
        @Override public void run() {
            if (!ringing) return;
            if (tone != null) tone.startTone(ToneGenerator.TONE_SUP_RINGTONE, 1500);
            handler.postDelayed(this, 3500L);
        }
    };
    private final Runnable clock = new Runnable() {
        @Override public void run() {
            if (answeredAt > 0) {
                ((TextView) findViewById(R.id.tvCallState)).setText(
                        Ui.mmss((SystemClock.elapsedRealtime() - answeredAt) / 1000L));
                handler.postDelayed(this, 500L);
            }
        }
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
        setContentView(R.layout.activity_fake_ringing);

        String name = getIntent().getStringExtra("name");
        String number = getIntent().getStringExtra("number");
        toneMode = getIntent().getIntExtra("tone", 0);
        if (name == null || name.isEmpty()) name = getString(R.string.fake_default_name);
        ((TextView) findViewById(R.id.tvCallName)).setText(name);
        ((TextView) findViewById(R.id.tvCallNumber)).setText(number == null ? "" : number);
        ((TextView) findViewById(R.id.tvAvatar)).setText(name.substring(0, 1).toUpperCase());

        View ring = findViewById(R.id.avatarPulse);
        pulse = ObjectAnimator.ofPropertyValuesHolder(ring,
                PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.35f),
                PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.35f),
                PropertyValuesHolder.ofFloat(View.ALPHA, 1f, 0f));
        pulse.setDuration(1300);
        pulse.setRepeatCount(ValueAnimator.INFINITE);
        pulse.start();

        findViewById(R.id.btnDecline).setOnClickListener(v -> finishCall());
        findViewById(R.id.btnEnd).setOnClickListener(v -> finishCall());
        findViewById(R.id.btnAccept).setOnClickListener(v -> answer());

        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) nm.cancel(4244);
        startRinging();
    }

    private void startRinging() {
        try {
            if (toneMode == 0) {
                ringtone = RingtoneManager.getRingtone(this, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE));
                if (ringtone != null) {
                    if (Build.VERSION.SDK_INT >= 28) ringtone.setLooping(true);
                    ringtone.play();
                }
            } else if (toneMode == 1) {
                tone = new ToneGenerator(AudioManager.STREAM_RING, 90);
                handler.post(beep);
            }
            vibrator = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
            if (vibrator != null) {
                vibrator.vibrate(VibrationEffect.createWaveform(new long[]{0, 900, 700}, 0));
            }
        } catch (Exception ignored) {}
    }

    private void stopRinging() {
        ringing = false;
        handler.removeCallbacks(beep);
        try { if (ringtone != null) ringtone.stop(); } catch (Exception ignored) {}
        try { if (tone != null) { tone.release(); tone = null; } } catch (Exception ignored) {}
        try { if (vibrator != null) vibrator.cancel(); } catch (Exception ignored) {}
    }

    private void answer() {
        stopRinging();
        if (pulse != null) pulse.cancel();
        findViewById(R.id.avatarPulse).setVisibility(View.INVISIBLE);
        findViewById(R.id.layoutRinging).setVisibility(View.GONE);
        findViewById(R.id.layoutInCall).setVisibility(View.VISIBLE);
        answeredAt = SystemClock.elapsedRealtime();
        handler.post(clock);
    }

    private void finishCall() {
        stopRinging();
        answeredAt = 0;
        SafetyPrefs.addEvent(this, SafetyPrefs.EV_FAKECALL, getString(R.string.ev_fake_done), "");
        finish();
    }

    @Override
    protected void onDestroy() {
        stopRinging();
        if (pulse != null) pulse.cancel();
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
