package com.overheadflights.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.SweepGradient;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.LinearInterpolator;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class RadarView extends View {

    public interface OnAircraftTapListener {
        void onAircraftTapped(AircraftInfo aircraft);
    }

    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sweepPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint userPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint planePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint heliPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint blipTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final List<AircraftInfo> aircraftList = new ArrayList<>();
    private final List<float[]> blipCoords = new ArrayList<>();
    private final RectF radarRect = new RectF();

    private double radiusKm = 5.0;
    private float sweepAngle = 0f;
    private boolean sweeping = false;
    private ValueAnimator sweepAnimator;
    private OnAircraftTapListener tapListener;

    public RadarView(Context context) {
        super(context);
        init();
    }

    public RadarView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        bgPaint.setColor(Color.parseColor("#0B1324"));
        bgPaint.setStyle(Paint.Style.FILL);

        ringPaint.setColor(Color.parseColor("#1E3A5F"));
        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setStrokeWidth(2f);

        labelPaint.setColor(Color.parseColor("#64748B"));
        labelPaint.setTextSize(26f);
        labelPaint.setTextAlign(Paint.Align.CENTER);

        userPaint.setColor(Color.parseColor("#22C55E"));
        userPaint.setStyle(Paint.Style.FILL);

        planePaint.setColor(Color.parseColor("#38BDF8"));
        planePaint.setStyle(Paint.Style.FILL);

        heliPaint.setColor(Color.parseColor("#FB923C"));
        heliPaint.setStyle(Paint.Style.FILL);

        blipTextPaint.setColor(Color.parseColor("#E2E8F0"));
        blipTextPaint.setTextSize(24f);
        blipTextPaint.setTextAlign(Paint.Align.CENTER);
    }

    public void setOnAircraftTapListener(OnAircraftTapListener listener) {
        this.tapListener = listener;
    }

    public void setData(List<AircraftInfo> list, double radiusKm) {
        this.aircraftList.clear();
        if (list != null) {
            this.aircraftList.addAll(list);
        }
        this.radiusKm = Math.max(1.0, radiusKm);
        invalidate();
    }

    public void setSweeping(boolean active) {
        if (this.sweeping == active) {
            return;
        }
        this.sweeping = active;
        if (active) {
            if (sweepAnimator == null) {
                sweepAnimator = ValueAnimator.ofFloat(0f, 360f);
                sweepAnimator.setDuration(2600L);
                sweepAnimator.setRepeatCount(ValueAnimator.INFINITE);
                sweepAnimator.setInterpolator(new LinearInterpolator());
                sweepAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                    @Override
                    public void onAnimationUpdate(ValueAnimator animation) {
                        sweepAngle = (float) animation.getAnimatedValue();
                        invalidate();
                    }
                });
            }
            if (!sweepAnimator.isStarted()) {
                sweepAnimator.start();
            }
        } else if (sweepAnimator != null) {
            sweepAnimator.cancel();
            invalidate();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        if (sweepAnimator != null) {
            sweepAnimator.cancel();
        }
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        float cx = w / 2f;
        float cy = h / 2f;
        float maxR = Math.min(cx, cy) - 24f;
        if (maxR <= 0f) {
            return;
        }

        // Background circle
        canvas.drawCircle(cx, cy, maxR, bgPaint);

        // Animated sweep sector
        if (sweeping) {
            radarRect.set(cx - maxR, cy - maxR, cx + maxR, cy + maxR);
            SweepGradient gradient = new SweepGradient(
                    cx, cy,
                    new int[]{Color.TRANSPARENT, Color.argb(90, 56, 189, 248)},
                    new float[]{0.75f, 1.0f});
            sweepPaint.setShader(gradient);
            canvas.save();
            canvas.rotate(sweepAngle - 90f, cx, cy);
            canvas.drawCircle(cx, cy, maxR, sweepPaint);
            canvas.restore();
        }

        // Range rings & crosshairs
        canvas.drawCircle(cx, cy, maxR * 0.33f, ringPaint);
        canvas.drawCircle(cx, cy, maxR * 0.66f, ringPaint);
        canvas.drawCircle(cx, cy, maxR, ringPaint);
        canvas.drawLine(cx - maxR, cy, cx + maxR, cy, ringPaint);
        canvas.drawLine(cx, cy - maxR, cx, cy + maxR, ringPaint);

        // Cardinal labels
        canvas.drawText("N", cx, cy - maxR + 28f, labelPaint);
        canvas.drawText("S", cx, cy + maxR - 10f, labelPaint);
        canvas.drawText("E", cx + maxR - 18f, cy + 9f, labelPaint);
        canvas.drawText("W", cx - maxR + 18f, cy + 9f, labelPaint);

        // Range label
        String rangeTxt = String.format(Locale.US, "%.0f km", radiusKm);
        canvas.drawText(rangeTxt, cx + maxR * 0.66f, cy - 8f, labelPaint);

        // User position dot
        canvas.drawCircle(cx, cy, 9f, userPaint);

        // Aircraft blips
        blipCoords.clear();
        for (AircraftInfo ac : aircraftList) {
            double ratio = Math.min(1.0, ac.distanceKm / radiusKm);
            double rad = Math.toRadians(ac.bearingDeg - 90.0);
            float bx = (float) (cx + Math.cos(rad) * (maxR * 0.92 * ratio));
            float by = (float) (cy + Math.sin(rad) * (maxR * 0.92 * ratio));
            blipCoords.add(new float[]{bx, by});

            Paint p = ac.isHelicopter() ? heliPaint : planePaint;
            canvas.drawCircle(bx, by, 11f, p);
            canvas.drawText(ac.getDisplayName(), bx, by - 16f, blipTextPaint);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (event.getAction() == MotionEvent.ACTION_UP && tapListener != null) {
            float tx = event.getX();
            float ty = event.getY();
            for (int i = 0; i < blipCoords.size() && i < aircraftList.size(); i++) {
                float[] pt = blipCoords.get(i);
                double d = Math.hypot(tx - pt[0], ty - pt[1]);
                if (d <= 48.0) {
                    tapListener.onAircraftTapped(aircraftList.get(i));
                    return true;
                }
            }
        }
        return true;
    }
}
