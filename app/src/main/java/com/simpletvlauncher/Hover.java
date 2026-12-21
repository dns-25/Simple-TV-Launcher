package com.simpletvlauncher;

import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;

/**
 * Наведение мыши ставит выбор на элемент под курсором, как стрелки пульта.
 * Ничего не стоит тем, кто мышью не пользуется: обработчик вызывается только событиями наведения от мыши, ни объектов, ни таймеров, ни слушателей заранее нет.
 * Для движения внутри уже выбранного элемента поиск не повторяется.
 */
final class Hover {
    private Hover() {}

    /** @return true, если событие было наведением мыши (выбор мог смениться); обработку дальше оно не требует. */
    static boolean handle(Window w, MotionEvent e) {
        if (e.getActionMasked() != MotionEvent.ACTION_HOVER_MOVE && e.getActionMasked() != MotionEvent.ACTION_HOVER_ENTER) return false;
        if (!e.isFromSource(InputDevice.SOURCE_MOUSE)) return false;
        View decor = w.peekDecorView();
        if (!(decor instanceof ViewGroup)) return true;
        float x = e.getX(), y = e.getY();
        View cur = decor.findFocus();
        if (cur != null && !container(cur) && inside(cur, decor, x, y)) { edgeUp(cur, y); return true; }         // выбор уже здесь: поиск не нужен
        View v = find((ViewGroup) decor, x, y);
        if (v != null && v != cur) {
            if (!v.isFocusableInTouchMode()) v.setFocusableInTouchMode(true);        // после щелчка мыши окно в режиме касания: без этого фокус не поставить
            v.requestFocus();
            edgeUp(v, y);
        }
        return true;
    }

    /**
     * Список в окне прокручен вниз, а курсор стоит у его верхнего края, на самой верхней видимой строке: предыдущая строка спрятана и под
     * курсором её нет, поэтому выбор сам вверх не пойдёт. Переносим его на предыдущую строку, как внизу его переносит на следующую.
     */
    private static void edgeUp(View f, float y) {
        if (!(f.getParent() instanceof LinearLayout) || !(f.getParent().getParent() instanceof ViewGroup)) return;
        LinearLayout col = (LinearLayout) f.getParent();
        ViewGroup sc = (ViewGroup) col.getParent();
        if (col.getOrientation() != LinearLayout.VERTICAL || sc.getScrollY() <= 0 || f.getTop() - sc.getScrollY() >= f.getHeight()) return;
        int[] at = new int[2];
        sc.getLocationInWindow(at);
        if (y > at[1] + f.getHeight() * 0.6f) return;
        for (int i = col.indexOfChild(f) - 1; i >= 0; i--) {
            View p = col.getChildAt(i);
            if (p.getVisibility() == View.VISIBLE && p.isFocusable() && p.isEnabled()) {
                if (!p.isFocusableInTouchMode()) p.setFocusableInTouchMode(true);
                p.requestFocus();
                return;
            }
        }
    }

    /**
     * Выбираемый контейнер с выбираемыми внутри (накладка окна, ScrollView): сам он целью наведения не бывает. Иначе курсор мимо кнопок
     * отдавал выбор накладке, а она занимает весь экран, и дальше поиск кнопок «не нужен».
     */
    private static boolean container(View v) {
        if (!(v instanceof ViewGroup)) return false;
        ViewGroup g = (ViewGroup) v;
        for (int i = 0; i < g.getChildCount(); i++) {
            View c = g.getChildAt(i);
            if (c.getVisibility() == View.VISIBLE && (c.isFocusable() || container(c))) return true;
        }
        return false;
    }

    private static boolean inside(View v, View root, float x, float y) {
        // положение вида в координатах окна: поднимаемся по родителям, учитывая прокрутку и сдвиг
        float lx = x, ly = y;
        java.util.ArrayDeque<View> chain = new java.util.ArrayDeque<>();
        for (View p = v; p != null && p != root; p = p.getParent() instanceof View ? (View) p.getParent() : null) chain.push(p);
        for (View p : chain) {
            ViewGroup g = (ViewGroup) p.getParent();
            lx = lx + g.getScrollX() - p.getLeft() - p.getTranslationX();
            ly = ly + g.getScrollY() - p.getTop() - p.getTranslationY();
        }
        return lx >= 0 && ly >= 0 && lx < v.getWidth() && ly < v.getHeight();
    }

    private static View find(ViewGroup g, float x, float y) {
        for (int i = g.getChildCount() - 1; i >= 0; i--) {
            View c = g.getChildAt(i);
            if (c.getVisibility() != View.VISIBLE || c.getAlpha() < 0.05f) continue;
            float lx = x + g.getScrollX() - c.getLeft() - c.getTranslationX();
            float ly = y + g.getScrollY() - c.getTop() - c.getTranslationY();
            if (lx < 0 || ly < 0 || lx >= c.getWidth() || ly >= c.getHeight()) continue;
            if (c instanceof ViewGroup) {
                View r = find((ViewGroup) c, lx, ly);
                if (r != null) return r;
            }
            if (c.isFocusable() && c.isEnabled() && !container(c)) return c;
        }
        return null;
    }
}