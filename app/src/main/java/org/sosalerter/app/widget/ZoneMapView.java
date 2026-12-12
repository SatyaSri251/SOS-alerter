package org.sosalerter.app.widget;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.animation.LinearInterpolator;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import org.sosalerter.app.R;
import org.sosalerter.app.safety.SafetyPrefs;

import java.util.ArrayList;
import java.util.List;

/** Offline canvas map: user position, saved safe places and user-reported unsafe areas. */
public class ZoneMapView extends View {

    public interface OnZoneTap { void onZone(SafetyPrefs.Zone zone); }

    private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint grid = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint user = new Paint(Paint.ANTI_ALIAS_FLAG);

    private double userLat = Double.NaN, userLng = Double.NaN;
    private float userAcc = 0f;
    private List<SafetyPrefs.Zone> zones = new ArrayList<>();
    private double metersPerPx = 3.0;
    private float panX = 0, panY = 0;
    private float lastX, lastY;
    private boolean dragging;
    private float pulse = 0f;
    private ValueAnimator anim;
    private OnZoneTap tapListener;
    private final ScaleGestureDetector scaleDetector;
    private int cSafe, cUnsafe, cUser, cText, cBg, cGrid;

    public ZoneMapView(Context c) { this(c, null); }
    public ZoneMapView(Context c, @Nullable AttributeSet a) { this(c, a, 0); }
    public ZoneMapView(Context c, @Nullable AttributeSet a, int s) {
        super(c, a, s);
        cSafe = ContextCompat.getColor(c, R.color.accent_green);
        cUnsafe = ContextCompat.getColor(c, R.color.panic_red);
        cUser = ContextCompat.getColor(c, R.color.accent_blue);
        cText = ContextCompat.getColor(c, R.color.text_primary);
        cBg = ContextCompat.getColor(c, R.color.soft_blue_bg);
        cGrid = ContextCompat.getColor(c, R.color.glass_border);
        grid.setStyle(Paint.Style.STROKE);
        grid.setStrokeWidth(dp(1));
        grid.setColor(cGrid);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(dp(2));
        text.setTextSize(dp(11));
        text.setColor(cText);
        text.setTextAlign(Paint.Align.CENTER);
        scaleDetector = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector d) {
                metersPerPx = Math.max(0.5, Math.min(60.0, metersPerPx / d.getScaleFactor()));
                invalidate();
                return true;
            }
        });
    }

    private float dp(float v) { return v * getResources().getDisplayMetrics().density; }

    public void setOnZoneTap(OnZoneTap l) { tapListener = l; }

    public void setUser(double lat, double lng, float accuracy) {
        userLat = lat; userLng = lng; userAcc = accuracy;
        invalidate();
    }

    public void setZones(List<SafetyPrefs.Zone> z) { zones = z == null ? new ArrayList<>() : z; invalidate(); }

    public void zoomIn() { metersPerPx = Math.max(0.5, metersPerPx / 1.5); invalidate(); }
    public void zoomOut() { metersPerPx = Math.min(60.0, metersPerPx * 1.5); invalidate(); }
    public void recenter() { panX = 0; panY = 0; invalidate(); }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(1800);
        anim.setRepeatCount(ValueAnimator.INFINITE);
        anim.setInterpolator(new LinearInterpolator());
        anim.addUpdateListener(a -> { pulse = (float) a.getAnimatedValue(); invalidate(); });
        anim.start();
    }

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (anim != null) anim.cancel();
    }

    /** Projects lat/lng to screen using the user (or first zone) as the origin. */
    private float[] project(double lat, double lng) {
        double oLat = !Double.isNaN(userLat) ? userLat : (zones.isEmpty() ? 0 : zones.get(0).lat);
        double oLng = !Double.isNaN(userLng) ? userLng : (zones.isEmpty() ? 0 : zones.get(0).lng);
        double dx = (lng - oLng) * 111_320.0 * Math.cos(Math.toRadians(oLat));
        double dy = (lat - oLat) * 111_320.0;
        float x = (float) (getWidth() / 2f + panX + dx / metersPerPx);
        float y = (float) (getHeight() / 2f + panY - dy / metersPerPx);
        return new float[]{x, y};
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight();
        bg.setColor(cBg);
        canvas.drawRoundRect(0, 0, w, h, dp(20), dp(20), bg);

        // grid every ~100 m
        float step = (float) (100.0 / metersPerPx);
        if (step > dp(18)) {
            float ox = (w / 2f + panX) % step, oy = (h / 2f + panY) % step;
            for (float x = ox; x < w; x += step) canvas.drawLine(x, 0, x, h, grid);
            for (float y = oy; y < h; y += step) canvas.drawLine(0, y, w, y, grid);
        }

        // zones
        for (SafetyPrefs.Zone z : zones) {
            float[] p = project(z.lat, z.lng);
            float rad = (float) (z.radius / metersPerPx);
            int col = z.safe ? cSafe : cUnsafe;
            fill.setColor(col);
            fill.setAlpha(55);
            canvas.drawCircle(p[0], p[1], Math.max(rad, dp(10)), fill);
            stroke.setColor(col);
            canvas.drawCircle(p[0], p[1], Math.max(rad, dp(10)), stroke);
            fill.setAlpha(255);
            canvas.drawCircle(p[0], p[1], dp(5), fill);
            text.setColor(cText);
            canvas.drawText(z.name == null ? "" : z.name, p[0], p[1] - Math.max(rad, dp(10)) - dp(4), text);
        }

        // user
        if (!Double.isNaN(userLat)) {
            float[] p = project(userLat, userLng);
            float accR = (float) (userAcc / metersPerPx);
            fill.setColor(cUser);
            fill.setAlpha(36);
            canvas.drawCircle(p[0], p[1], Math.max(accR, dp(14)), fill);
            fill.setAlpha((int) (110 * (1f - pulse)));
            canvas.drawCircle(p[0], p[1], dp(10) + dp(26) * pulse, fill);
            user.setColor(0xFFFFFFFF);
            canvas.drawCircle(p[0], p[1], dp(9), user);
            user.setColor(cUser);
            canvas.drawCircle(p[0], p[1], dp(6.5f), user);
        } else {
            text.setTextSize(dp(13));
            canvas.drawText(getContext().getString(R.string.zone_waiting_fix), w / 2f, h / 2f, text);
            text.setTextSize(dp(11));
        }

        // scale bar
        float barPx = (float) (100.0 / metersPerPx);
        stroke.setColor(cText);
        canvas.drawLine(dp(14), h - dp(16), dp(14) + barPx, h - dp(16), stroke);
        text.setTextAlign(Paint.Align.LEFT);
        canvas.drawText("100 m", dp(14), h - dp(22), text);
        text.setTextAlign(Paint.Align.CENTER);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        scaleDetector.onTouchEvent(e);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
                lastX = e.getX(); lastY = e.getY(); dragging = false;
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!scaleDetector.isInProgress() && e.getPointerCount() == 1) {
                    float dx = e.getX() - lastX, dy = e.getY() - lastY;
                    if (Math.abs(dx) + Math.abs(dy) > dp(3)) dragging = true;
                    panX += dx; panY += dy;
                    lastX = e.getX(); lastY = e.getY();
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_UP:
                if (!dragging && tapListener != null) {
                    for (SafetyPrefs.Zone z : zones) {
                        float[] p = project(z.lat, z.lng);
                        float rad = Math.max((float) (z.radius / metersPerPx), dp(14));
                        if (Math.hypot(e.getX() - p[0], e.getY() - p[1]) <= rad) { tapListener.onZone(z); break; }
                    }
                }
                return true;
            default:
                return true;
        }
    }
}
