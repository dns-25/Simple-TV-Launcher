package com.simpletvlauncher;

import android.os.SystemClock;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;

/**
 * Мышь как пульт: правая кнопка — «Назад», колесо — стрелки. Ничего не стоит тем, кто мышью не пользуется:
 * обработчики вызываются только для событий от мыши, объектов и таймеров заранее нет.
 */
final class MouseNav {
    private MouseNav() {}

    interface Sink { boolean dispatchKey(KeyEvent e); }

    private static long backAt;
    private static boolean injecting, swallow;

    private static boolean press(Sink s, int code) {
        long t = SystemClock.uptimeMillis();
        injecting = true;
        boolean handled;
        try {
            handled = s.dispatchKey(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0));
            s.dispatchKey(new KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0));
        } finally { injecting = false; }
        return handled;
    }

    private static boolean downOutside;

    /** Щелчок левой кнопкой мыши за пределами панели окна закрывает окно (как «Назад»); само нажатие и отпускание дальше не идут. */
    static boolean outside(MotionEvent e, android.view.View panel, Sink s) {
        if (panel == null || !e.isFromSource(InputDevice.SOURCE_MOUSE)) return false;
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN && (e.getButtonState() & MotionEvent.BUTTON_SECONDARY) == 0 && panel.getWidth() > 0) {
            int[] at = new int[2];
            panel.getLocationOnScreen(at);
            float x = e.getRawX(), y = e.getRawY();
            downOutside = x < at[0] || y < at[1] || x > at[0] + panel.getWidth() || y > at[1] + panel.getHeight();
            return downOutside;
        }
        if (!downOutside) return false;
        if (a == MotionEvent.ACTION_UP) { downOutside = false; press(s, KeyEvent.KEYCODE_BACK); return true; }
        if (a == MotionEvent.ACTION_CANCEL) downOutside = false;
        return true;
    }

    /** Правая кнопка мыши: то же, что «Назад» на пульте. Нажатие, его движение и отпускание дальше не идут. */
    static boolean right(MotionEvent e, Sink s) {
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN && e.isFromSource(InputDevice.SOURCE_MOUSE) && (e.getButtonState() & MotionEvent.BUTTON_SECONDARY) != 0) {
            swallow = true;
            backAt = SystemClock.uptimeMillis();
            press(s, KeyEvent.KEYCODE_BACK);
            return true;
        }
        if (swallow) {
            if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) swallow = false;
            return true;
        }
        return false;
    }

    /** Система сама могла превратить правую кнопку в «Назад»: второй такой же «Назад» сразу вслед за нашим отбрасывается. */
    static boolean dup(KeyEvent e) {
        return !injecting && backAt != 0 && e.getKeyCode() == KeyEvent.KEYCODE_BACK && SystemClock.uptimeMillis() - backAt < 600;
    }

    /** Колесо вниз — вниз (или вправо), вверх — вверх (или влево): те же стрелки, что и у пульта. */
    static boolean wheel(MotionEvent e, Sink s, boolean horizontal) { return wheel(e, s, horizontal, null); }

    /**
     * Стрелку, посланную прямо в dispatchKeyEvent, окно не превращает в смену выбора: это делает не View, а система при приёме
     * настоящей клавиши. Поэтому, если никто стрелку не обработал, выбор переносим сами, с учётом режима касания.
     */
    static boolean wheel(MotionEvent e, Sink s, boolean horizontal, android.view.Window w) {
        if (e.getActionMasked() != MotionEvent.ACTION_SCROLL || !e.isFromSource(InputDevice.SOURCE_MOUSE)) return false;
        float v = e.getAxisValue(MotionEvent.AXIS_VSCROLL);
        if (v == 0) return false;
        int code = horizontal ? (v < 0 ? KeyEvent.KEYCODE_DPAD_RIGHT : KeyEvent.KEYCODE_DPAD_LEFT)
                : (v < 0 ? KeyEvent.KEYCODE_DPAD_DOWN : KeyEvent.KEYCODE_DPAD_UP);
        if (!press(s, code) && w != null) {
            android.view.View decor = w.peekDecorView();
            if (decor instanceof android.view.ViewGroup) {
                android.view.View cur = decor.findFocus();
                int dir = horizontal ? (v < 0 ? android.view.View.FOCUS_RIGHT : android.view.View.FOCUS_LEFT)
                        : (v < 0 ? android.view.View.FOCUS_DOWN : android.view.View.FOCUS_UP);
                android.view.View next = cur == null ? null : android.view.FocusFinder.getInstance().findNextFocus((android.view.ViewGroup) decor, cur, dir);
                if (next != null) {
                    if (!next.isFocusableInTouchMode()) next.setFocusableInTouchMode(true);
                    next.requestFocus();
                }
            }
        }
        return true;
    }
}
