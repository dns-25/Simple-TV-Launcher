package com.simpletvlauncher;

import android.app.Activity;
import android.content.res.Configuration;
import android.os.Bundle;
import android.util.DisplayMetrics;

/**
 * Основа всех экранов, кроме рабочего стола (у того своя такая же проверка). Масштаб считается один раз при создании,
 * а смену разрешения и плотности экраны по манифесту обрабатывают сами — поэтому после неё экран строится заново.
 */
public class ScreenActivity extends Activity {
    private String builtFor;

    /** Наведение мыши выбирает элемент под курсором, как стрелки пульта (см. Hover). */
    @Override public boolean dispatchGenericMotionEvent(android.view.MotionEvent e) {
        return MouseNav.wheel(e, this::dispatchKeyEvent, false, getWindow()) || Hover.handle(getWindow(), e) || super.dispatchGenericMotionEvent(e);
    }

    /** Правая кнопка мыши — «Назад». */
    @Override public boolean dispatchTouchEvent(android.view.MotionEvent e) {
        return MouseNav.right(e, this::dispatchKeyEvent) || super.dispatchTouchEvent(e);
    }

    @Override public boolean dispatchKeyEvent(android.view.KeyEvent e) {
        return MouseNav.dup(e) || super.dispatchKeyEvent(e);
    }

    private String screen() {
        DisplayMetrics m = getResources().getDisplayMetrics(), r = new DisplayMetrics();
        try { getWindowManager().getDefaultDisplay().getRealMetrics(r); } catch (Throwable t) { r = m; }
        return m.widthPixels + "x" + m.heightPixels + " " + r.widthPixels + "x" + r.heightPixels + " " + m.densityDpi;
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (UI.anim == Prefs.ANIM_NONE) overridePendingTransition(0, 0);        // без анимаций экраны открываются сразу
    }

    @Override public void finish() {
        super.finish();
        if (UI.anim == Prefs.ANIM_NONE) overridePendingTransition(0, 0);
    }

    @Override protected void onPostCreate(Bundle b) {
        super.onPostCreate(b);
        builtFor = screen();
    }

    @Override public void onConfigurationChanged(Configuration cfg) {
        super.onConfigurationChanged(cfg);
        rescale();
    }

    @Override protected void onResume() {
        super.onResume();
        rescale();      // разрешение могли сменить, пока экран был закрыт другим
    }

    private void rescale() {
        if (builtFor == null || isFinishing() || builtFor.equals(screen())) return;
        builtFor = null;
        beforeRescale();
        recreate();
    }

    /** Экран запоминает, что открыто, чтобы после перестроения вернуться туда же. */
    void beforeRescale() {}
}
