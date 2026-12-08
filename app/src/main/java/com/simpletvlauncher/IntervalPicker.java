package com.simpletvlauncher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.KeyEvent;
import android.view.MotionEvent;

/**
 * Барабан выбора интервала, как у таймера в часах: ▲ и ▼ крутят значение выбранного столбца, ◄ и ► переходят между столбцами.
 * Месяц считается за 30 дней, неделя — за 7.
 */
final class IntervalPicker {
    private IntervalPicker() {}

    /** Столбцы слева направо: сколько секунд в одной единице, наибольшее значение, подписи. */
    static final long[] UNIT_SEC = {2592000, 604800, 86400, 3600, 60, 1};
    static final int[] MAX = {12, 4, 6, 23, 59, 59};
    static final String[] HEADS = {"Месяцы", "Недели", "Дни", "Часы", "Минуты", "Секунды"};
    private static final String[] SHORT = {"мес", "нед", "дн", "ч", "мин", "с"};

    /** Раскладывает секунды по столбцам, начиная с самых крупных. */
    static int[] split(long sec) {
        int[] r = new int[UNIT_SEC.length];
        for (int i = 0; i < r.length; i++) {
            r[i] = (int) Math.min(MAX[i], sec / UNIT_SEC[i]);
            sec -= r[i] * UNIT_SEC[i];
        }
        return r;
    }

    static long join(int[] v) {
        long s = 0;
        for (int i = 0; i < v.length; i++) s += v[i] * UNIT_SEC[i];
        return s;
    }

    /** «1 дн 6 ч» — только ненулевые части. */
    static String format(long sec) {
        int[] v = split(sec);
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < v.length; i++) {
            if (v[i] == 0) continue;
            if (b.length() > 0) b.append(' ');
            b.append(v[i]).append(' ').append(L.t(SHORT[i]));
        }
        return b.length() == 0 ? "0 " + L.t(SHORT[SHORT.length - 1]) : b.toString();
    }

    /** Один столбец барабана. */
    static final class Wheel extends GlassView {
        final int max;
        final String head;
        int val;
        Runnable changed;
        private float downY, lastY;
        private boolean dragged;

        Wheel(Context c, String head, int max, int val) {
            super(c);
            this.head = head;
            this.max = max;
            this.val = val;
            material = true;
            blurBack = true;
            radius = 16 * UI.scale(c);
            focusScale = 1.05f;
            painter = (cv, v) -> paintWheel(cv);
        }

        void step(int d) {
            val = (val + d + max + 1) % (max + 1);
            invalidate();
            if (changed != null) changed.run();
        }

        private void paintWheel(Canvas c) {
            float w = getWidth(), h = getHeight();
            boolean f = isFocused();
            text(c, head, w / 2f, h * 0.12f, h * 0.082f, 0xB8FFFFFF, 2, Paint.Align.CENTER, w * 0.92f);
            arrow(c, w / 2f, h * 0.22f, h * 0.028f, true, f);
            text(c, two((val + 1) % (max + 1)), w / 2f, h * 0.39f, h * 0.105f, 0x66FFFFFF, 1, Paint.Align.CENTER, 0);
            text(c, two(val), w / 2f, h * 0.60f, h * 0.2f, 0xFFFFFFFF, 2, Paint.Align.CENTER, 0);
            text(c, two((val + max) % (max + 1)), w / 2f, h * 0.76f, h * 0.105f, 0x66FFFFFF, 1, Paint.Align.CENTER, 0);
            arrow(c, w / 2f, h * 0.88f, h * 0.028f, false, f);
        }

        private void arrow(Canvas c, float x, float y, float r, boolean up, boolean bright) {
            Path a = new Path();
            float tip = up ? -r : r;
            a.moveTo(x - r * 1.5f, y - tip);
            a.lineTo(x, y + tip);
            a.lineTo(x + r * 1.5f, y - tip);
            p.setShader(null);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(r * 0.55f);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeWidth(r * 0.55f + 2 * Math.max(1f, UI.scale(getContext())));     // сначала обводка
            p.setColor(bright ? UI.ICON_EDGE : ColorUtil.alpha(UI.ICON_EDGE, 0x15));
            c.drawPath(a, p);
            p.setStrokeWidth(r * 0.55f);
            p.setColor(bright ? 0xFFFFFFFF : 0x55FFFFFF);
            c.drawPath(a, p);
        }

        private static String two(int v) { return v < 10 ? "0" + v : String.valueOf(v); }

        @Override public boolean onKeyDown(int k, KeyEvent e) {
            if (k == KeyEvent.KEYCODE_DPAD_UP) { step(1); return true; }
            if (k == KeyEvent.KEYCODE_DPAD_DOWN) { step(-1); return true; }
            return super.onKeyDown(k, e);
        }

        // касание: провести вверх или вниз, либо нажать на верхнюю или нижнюю треть
        @Override public boolean onTouchEvent(MotionEvent e) {
            if (!isEnabled()) return false;
            float y = e.getY(), notch = getHeight() * 0.13f;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downY = lastY = y;
                    dragged = false;
                    getParent().requestDisallowInterceptTouchEvent(true);
                    return true;
                case MotionEvent.ACTION_MOVE:
                    while (Math.abs(y - lastY) >= notch) {
                        int d = y < lastY ? 1 : -1;
                        step(d);
                        lastY += y < lastY ? -notch : notch;
                        dragged = true;
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    if (!dragged && Math.abs(y - downY) < notch) {
                        requestFocus();
                        if (y < getHeight() * 0.45f) step(1);
                        else if (y > getHeight() * 0.68f) step(-1);
                    }
                    return true;
                default:
                    return true;
            }
        }
    }
}
