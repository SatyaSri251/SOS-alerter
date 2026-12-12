package org.sosalerter.app.widget;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.util.AttributeSet;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.LinearInterpolator;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import org.sosalerter.app.R;

/**
 * The big glowing SOS button: animated ripples, breathing glow, press-and-hold progress ring,
 * and countdown / active states driven by the emergency service.
 */
public class SosButtonView extends View {

    public enum State { IDLE, COUNTDOWN, ACTIVE }

    public interface Listener {
        void onHoldStarted();
        void onHoldCancelled();
        void onTriggered();
    }

    public static final long HOLD_MS = 3000L;

    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bodyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mainText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint subText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arcRect = new RectF();

    private Drawable icon;
    private State state = State.IDLE;
    private String mainLabel = "SEND SOS";
    private String subLabel = "Emergency Help";
    private String countdownText = "";

    private float phase = 0f;           // 0..1 ripple phase
    private float holdProgress = 0f;    // 0..1
    private float pressScale = 1f;
    private boolean holding = false;
    private int lastTickSecond = 0;

    private ValueAnimator rippleAnim;
    private ValueAnimator holdAnim;
    private Listener listener;

    private int colLight, colMain, colDark, colGlow;

    public SosButtonView(Context c) { super(c); init(); }
    public SosButtonView(Context c, @Nullable AttributeSet a) { super(c, a); init(); }
    public SosButtonView(Context c, @Nullable AttributeSet a, int s) { super(c, a, s); init(); }

    private void init() {
        colLight = ContextCompat.getColor(getContext(), R.color.panic_red_light);
        colMain = ContextCompat.getColor(getContext(), R.color.panic_red);
        colDark = ContextCompat.getColor(getContext(), R.color.panic_red_dark);
        colGlow = colMain;
        icon = ContextCompat.getDrawable(getContext(), R.drawable.ic_sos_phone);

        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setStrokeWidth(dp(2.5f));
        bodyPaint.setStyle(Paint.Style.FILL);
        edgePaint.setStyle(Paint.Style.STROKE);
        edgePaint.setStrokeWidth(dp(3f));
        edgePaint.setColor(0x66FFFFFF);
        trackPaint.setStyle(Paint.Style.STROKE);
        trackPaint.setStrokeWidth(dp(7f));
        trackPaint.setColor(0x22000000);
        arcPaint.setStyle(Paint.Style.STROKE);
        arcPaint.setStrokeWidth(dp(7f));
        arcPaint.setStrokeCap(Paint.Cap.ROUND);
        mainText.setColor(0xFFFFFFFF);
        mainText.setTextAlign(Paint.Align.CENTER);
        mainText.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        subText.setColor(0xFFFFE4E6);
        subText.setTextAlign(Paint.Align.CENTER);
        setLayerType(LAYER_TYPE_SOFTWARE, null);
        setContentDescription("SOS emergency button. Press and hold for three seconds.");
    }

    private float dp(float v) { return v * getResources().getDisplayMetrics().density; }

    public void setListener(Listener l) { this.listener = l; }

    public void setLabels(String main, String sub) {
        this.mainLabel = main;
        this.subLabel = sub;
        invalidate();
    }

    public State getState() { return state; }

    public void setState(State s) {
        if (s == state) return;
        state = s;
        if (s != State.IDLE) cancelHold(false);
        restartRipple();
        invalidate();
    }

    /** Called every second by the countdown. */
    public void setCountdown(int secondsRemaining) {
        countdownText = String.valueOf(secondsRemaining);
        invalidate();
    }

    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); restartRipple(); }

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (rippleAnim != null) rippleAnim.cancel();
        if (holdAnim != null) holdAnim.cancel();
    }

    private void restartRipple() {
        if (rippleAnim != null) rippleAnim.cancel();
        long duration = state == State.IDLE ? 2600L : (state == State.COUNTDOWN ? 900L : 1500L);
        rippleAnim = ValueAnimator.ofFloat(0f, 1f);
        rippleAnim.setDuration(duration);
        rippleAnim.setRepeatCount(ValueAnimator.INFINITE);
        rippleAnim.setInterpolator(new LinearInterpolator());
        rippleAnim.addUpdateListener(a -> {
            phase = (float) a.getAnimatedValue();
            invalidate();
        });
        rippleAnim.start();
    }

    // ------------------------------------------------------------------ touch / hold
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (state != State.IDLE) return super.onTouchEvent(e);
        float cx = getWidth() / 2f, cy = getHeight() / 2f;
        float radius = Math.min(getWidth(), getHeight()) * 0.32f;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (Math.hypot(e.getX() - cx, e.getY() - cy) > radius * 1.25f) return false;
                getParent().requestDisallowInterceptTouchEvent(true);
                startHold();
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (holding) cancelHold(true);
                return true;
            default:
                return true;
        }
    }

    private void startHold() {
        holding = true;
        lastTickSecond = 0;
        pressScale = 0.965f;
        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        if (listener != null) listener.onHoldStarted();
        if (holdAnim != null) holdAnim.cancel();
        holdAnim = ValueAnimator.ofFloat(holdProgress, 1f);
        holdAnim.setDuration((long) ((1f - holdProgress) * HOLD_MS));
        holdAnim.setInterpolator(new LinearInterpolator());
        holdAnim.addUpdateListener(a -> {
            holdProgress = (float) a.getAnimatedValue();
            int sec = (int) (holdProgress * HOLD_MS / 1000f);
            if (sec > lastTickSecond && holdProgress < 1f) {
                lastTickSecond = sec;
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                buzz(40);
            }
            invalidate();
            if (holdProgress >= 1f && holding) {
                holding = false;
                pressScale = 1f;
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                buzz(250);
                holdProgress = 0f;
                if (listener != null) listener.onTriggered();
            }
        });
        holdAnim.start();
    }

    private void cancelHold(boolean notify) {
        boolean was = holding || holdProgress > 0f;
        holding = false;
        pressScale = 1f;
        if (holdAnim != null) holdAnim.cancel();
        if (holdProgress > 0f) {
            ValueAnimator back = ValueAnimator.ofFloat(holdProgress, 0f);
            back.setDuration(250);
            back.addUpdateListener(a -> { holdProgress = (float) a.getAnimatedValue(); invalidate(); });
            back.start();
        }
        if (was && notify && listener != null) listener.onHoldCancelled();
        invalidate();
    }

    private void buzz(long ms) {
        try {
            Vibrator v = (Vibrator) getContext().getSystemService(Context.VIBRATOR_SERVICE);
            if (v == null) return;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                v.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE));
            } else {
                v.vibrate(ms);
            }
        } catch (Exception ignored) {}
    }

    @Override public boolean performClick() { return super.performClick(); }

    // ------------------------------------------------------------------ drawing
    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight();
        float cx = w / 2f, cy = h / 2f;
        float half = Math.min(w, h) / 2f;
        float r = half * 0.64f * pressScale;
        float breathe = 1f + 0.018f * (float) Math.sin(phase * Math.PI * 2);
        float rr = r * breathe;

        // soft glow
        glowPaint.setShader(new RadialGradient(cx, cy, half,
                new int[]{(colGlow & 0x00FFFFFF) | 0x66000000, (colGlow & 0x00FFFFFF) | 0x22000000, 0x00000000},
                new float[]{0.45f, 0.75f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawCircle(cx, cy, half, glowPaint);

        // expanding ripples
        for (int i = 0; i < 3; i++) {
            float p = (phase + i / 3f) % 1f;
            float rad = rr + (half - rr) * p;
            ringPaint.setColor(colMain);
            ringPaint.setAlpha((int) (140 * (1f - p)));
            canvas.drawCircle(cx, cy, rad, ringPaint);
        }

        // body
        bodyPaint.setShader(new RadialGradient(cx - rr * 0.3f, cy - rr * 0.35f, rr * 1.5f,
                new int[]{colLight, colMain, colDark}, new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        bodyPaint.setShadowLayer(dp(14), 0, dp(6), 0x66E11D2E);
        canvas.drawCircle(cx, cy, rr, bodyPaint);
        bodyPaint.setShadowLayer(0, 0, 0, 0);
        canvas.drawCircle(cx, cy, rr - dp(4), edgePaint);

        // hold progress ring
        float ringR = rr + dp(12);
        arcRect.set(cx - ringR, cy - ringR, cx + ringR, cy + ringR);
        if (holdProgress > 0f) {
            canvas.drawCircle(cx, cy, ringR, trackPaint);
            arcPaint.setColor(colDark);
            canvas.drawArc(arcRect, -90f, 360f * holdProgress, false, arcPaint);
        }

        // content
        float t = rr / dp(100);
        if (state == State.COUNTDOWN) {
            mainText.setTextSize(dp(64) * t);
            canvas.drawText(countdownText, cx, cy + dp(10) * t, mainText);
            subText.setTextSize(dp(13) * t);
            canvas.drawText(mainLabel, cx, cy + dp(42) * t, subText);
        } else if (state == State.ACTIVE) {
            drawIcon(canvas, cx, cy - dp(26) * t, dp(40) * t);
            mainText.setTextSize(dp(22) * t);
            canvas.drawText(mainLabel, cx, cy + dp(34) * t, mainText);
            subText.setTextSize(dp(12) * t);
            canvas.drawText(subLabel, cx, cy + dp(54) * t, subText);
        } else {
            drawIcon(canvas, cx, cy - dp(30) * t, dp(46) * t);
            mainText.setTextSize(dp(24) * t);
            canvas.drawText(mainLabel, cx, cy + dp(34) * t, mainText);
            subText.setTextSize(dp(12.5f) * t);
            canvas.drawText(subLabel, cx, cy + dp(54) * t, subText);
        }
    }

    private void drawIcon(Canvas canvas, float cx, float cy, float size) {
        if (icon == null) return;
        int s = (int) size;
        icon.setBounds((int) cx - s / 2, (int) cy - s / 2, (int) cx + s / 2, (int) cy + s / 2);
        icon.draw(canvas);
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec);
        int size = (int) Math.min(w > 0 ? w : dp(300), dp(320));
        setMeasuredDimension(size, size);
    }
}
