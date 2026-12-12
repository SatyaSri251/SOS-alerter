package org.sosalerter.app.widget;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.LinearInterpolator;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import org.sosalerter.app.R;

/** Circular countdown with a pulsing glow, used by the Safety Check-in timer. */
public class CountdownRingView extends View {

    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint big = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint small = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    private float progress = 1f;
    private String bigText = "--:--";
    private String smallText = "";
    private boolean urgent = false;
    private float pulse = 0f;
    private ValueAnimator anim;
    private int colorOk, colorUrgent;

    public CountdownRingView(Context c) { super(c); init(); }
    public CountdownRingView(Context c, @Nullable AttributeSet a) { super(c, a); init(); }
    public CountdownRingView(Context c, @Nullable AttributeSet a, int s) { super(c, a, s); init(); }

    private void init() {
        colorOk = ContextCompat.getColor(getContext(), R.color.accent_green);
        colorUrgent = ContextCompat.getColor(getContext(), R.color.panic_red);
        track.setStyle(Paint.Style.STROKE);
        track.setStrokeWidth(dp(14));
        track.setColor(ContextCompat.getColor(getContext(), R.color.glass_border));
        arc.setStyle(Paint.Style.STROKE);
        arc.setStrokeWidth(dp(14));
        arc.setStrokeCap(Paint.Cap.ROUND);
        glow.setStyle(Paint.Style.STROKE);
        big.setTextAlign(Paint.Align.CENTER);
        big.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        big.setColor(ContextCompat.getColor(getContext(), R.color.text_primary));
        small.setTextAlign(Paint.Align.CENTER);
        small.setColor(ContextCompat.getColor(getContext(), R.color.text_secondary));
    }

    private float dp(float v) { return v * getResources().getDisplayMetrics().density; }

    public void setData(float progress, String bigText, String smallText, boolean urgent) {
        this.progress = Math.max(0f, Math.min(1f, progress));
        this.bigText = bigText;
        this.smallText = smallText;
        this.urgent = urgent;
        invalidate();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(1600);
        anim.setRepeatCount(ValueAnimator.INFINITE);
        anim.setInterpolator(new LinearInterpolator());
        anim.addUpdateListener(a -> { pulse = (float) a.getAnimatedValue(); invalidate(); });
        anim.start();
    }

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (anim != null) anim.cancel();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight();
        float cx = w / 2f, cy = h / 2f;
        float r = Math.min(w, h) / 2f - dp(22);
        int col = urgent ? colorUrgent : colorOk;
        rect.set(cx - r, cy - r, cx + r, cy + r);

        float wave = (float) (0.5 + 0.5 * Math.sin(pulse * Math.PI * 2));
        glow.setColor(col);
        glow.setAlpha((int) (urgent ? 40 + 70 * wave : 22 + 30 * wave));
        glow.setStrokeWidth(dp(14) + dp(16) * wave);
        canvas.drawCircle(cx, cy, r, glow);

        canvas.drawCircle(cx, cy, r, track);
        arc.setColor(col);
        canvas.drawArc(rect, -90f, 360f * progress, false, arc);

        big.setTextSize(r * 0.36f);
        canvas.drawText(bigText, cx, cy + r * 0.10f, big);
        small.setTextSize(r * 0.13f);
        canvas.drawText(smallText, cx, cy + r * 0.38f, small);
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec);
        int size = (int) Math.min(w > 0 ? w : dp(280), dp(300));
        setMeasuredDimension(size, size);
    }
}
