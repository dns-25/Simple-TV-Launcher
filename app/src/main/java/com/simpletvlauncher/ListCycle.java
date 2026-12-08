package com.simpletvlauncher;

import android.view.KeyEvent;
import android.view.SoundEffectConstants;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import java.util.ArrayList;
import java.util.List;

/**
 * «Циклическая прокрутка списков»: вниз с последней строки — на первую, вверх с первой — на последнюю.
 * Остальные нажатия обрабатываются как обычно.
 */
final class ListCycle {
    private ListCycle() {}

    /**
     * Вызывается из dispatchKeyEvent экрана или окна. col — вертикальный список; ряд плиток внутри него считается одной строкой.
     * textAbove — над первой кнопкой лежит текст: пока он прокручен вверх за край, «вверх» сначала возвращает его.
     */
    static boolean key(LinearLayout col, KeyEvent e, boolean textAbove) {
        int k = e.getKeyCode();
        if (col == null || e.getAction() != KeyEvent.ACTION_DOWN
                || (k != KeyEvent.KEYCODE_DPAD_UP && k != KeyEvent.KEYCODE_DPAD_DOWN)
                || !new Prefs(col.getContext()).cycleLists()) return false;
        View focus = col.findFocus();
        if (focus == null) return false;
        List<List<View>> lines = new ArrayList<>();
        collect(col, lines);
        int line = -1, column = 0;
        for (int i = 0; i < lines.size() && line < 0; i++) {
            int j = lines.get(i).indexOf(focus);
            if (j >= 0) { line = i; column = j; }
        }
        boolean up = k == KeyEvent.KEYCODE_DPAD_UP;
        if (line < 0 || lines.size() < 2 || line != (up ? 0 : lines.size() - 1)) return false;
        android.view.ViewParent box = col.getParent();
        if (!(box instanceof ScrollView) && box != null) box = box.getParent();      // список внутри страницы с заголовком
        ScrollView sv = box instanceof ScrollView ? (ScrollView) box : null;
        if (up && textAbove && sv != null && sv.getScrollY() > 0) return false;
        List<View> to = lines.get(up ? lines.size() - 1 : 0);
        to.get(Math.min(column, to.size() - 1)).requestFocus();
        // на краю список докручивается до конца: вместе с крайней строкой видны подписи и отступы возле неё
        if (sv != null) {
            if (up) sv.scrollTo(0, sv.getChildAt(0).getHeight());       // ScrollView сам ограничивает значение концом списка
            else if (!textAbove) sv.scrollTo(0, 0);
        }
        col.playSoundEffect(up ? SoundEffectConstants.NAVIGATION_UP : SoundEffectConstants.NAVIGATION_DOWN);
        return true;
    }

    private static void collect(ViewGroup g, List<List<View>> out) {
        for (int i = 0; i < g.getChildCount(); i++) {
            View v = g.getChildAt(i);
            if (v.getVisibility() != View.VISIBLE) continue;
            if (v.isFocusable()) {
                List<View> one = new ArrayList<>();
                one.add(v);
                out.add(one);
            } else if (v instanceof LinearLayout && ((LinearLayout) v).getOrientation() == LinearLayout.VERTICAL) {
                collect((ViewGroup) v, out);
            } else if (v instanceof ViewGroup) {
                ViewGroup row = (ViewGroup) v;
                List<View> cells = new ArrayList<>();
                for (int j = 0; j < row.getChildCount(); j++) if (row.getChildAt(j).isFocusable()) cells.add(row.getChildAt(j));
                if (!cells.isEmpty()) out.add(cells);
            }
        }
    }
}
