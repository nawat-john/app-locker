package dev.applocker;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;

/** 3×3 pattern input. Dots are numbered 0..8 row by row; the result is the visit order, e.g. "0124". */
@SuppressLint({"ViewConstructor", "ClickableViewAccessibility"}) // built in code only; PIN is the accessible option
final class PatternView extends View {
    interface Listener { void onPattern(String dots); }

    private static final int N = 3;
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final StringBuilder seq = new StringBuilder();
    private final float[] cx = new float[N * N], cy = new float[N * N];
    private float radius, fingerX, fingerY;
    private final Listener listener;

    PatternView(Context c, Listener l) {
        super(c);
        listener = l;
        float d = getResources().getDisplayMetrics().density;
        dot.setColor(0xFFFFFFFF);
        line.setColor(0x99FFFFFF);
        line.setStrokeWidth(6 * d);
        line.setStrokeCap(Paint.Cap.ROUND);
    }

    /** Dot passed over when going a→b in a straight line (e.g. 0→2 passes 1), or -1. */
    static int between(int a, int b) {
        int r = (a / N) + (b / N), c = (a % N) + (b % N);
        if (r % 2 != 0 || c % 2 != 0) return -1;
        int mid = (r / 2) * N + c / 2;
        return mid == a || mid == b ? -1 : mid;
    }

    @Override protected void onMeasure(int w, int h) {
        int size = Math.min(MeasureSpec.getSize(w), MeasureSpec.getSize(h));
        setMeasuredDimension(size, size);
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        float cell = w / (float) N;
        radius = cell / 11;
        for (int i = 0; i < N * N; i++) {
            cx[i] = cell * (i % N + 0.5f);
            cy[i] = cell * (i / N + 0.5f);
        }
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        fingerX = e.getX();
        fingerY = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                seq.setLength(0);
                // fall through
            case MotionEvent.ACTION_MOVE:
                hit();
                break;
            case MotionEvent.ACTION_UP:
                if (seq.length() > 0) listener.onPattern(seq.toString());
                // fall through
            case MotionEvent.ACTION_CANCEL:
                seq.setLength(0);
                break;
        }
        invalidate();
        return true;
    }

    private void hit() {
        float touch = radius * 3; // generous hit area
        for (int i = 0; i < N * N; i++) {
            if (Math.hypot(fingerX - cx[i], fingerY - cy[i]) > touch || used(i)) continue;
            if (seq.length() > 0) {
                int mid = between(seq.charAt(seq.length() - 1) - '0', i);
                if (mid >= 0 && !used(mid)) seq.append(mid);
            }
            seq.append(i);
        }
    }

    private boolean used(int i) {
        return seq.indexOf(String.valueOf(i)) >= 0;
    }

    @Override protected void onDraw(Canvas c) {
        for (int k = 1; k < seq.length(); k++) {
            int a = seq.charAt(k - 1) - '0', b = seq.charAt(k) - '0';
            c.drawLine(cx[a], cy[a], cx[b], cy[b], line);
        }
        if (seq.length() > 0) {
            int last = seq.charAt(seq.length() - 1) - '0';
            c.drawLine(cx[last], cy[last], fingerX, fingerY, line);
        }
        for (int i = 0; i < N * N; i++) c.drawCircle(cx[i], cy[i], used(i) ? radius * 1.6f : radius, dot);
    }
}
