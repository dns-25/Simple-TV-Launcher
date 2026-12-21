package com.simpletvlauncher;

import android.content.Context;
import android.graphics.Canvas;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.List;

/**
 * Вертикальный список, в котором видны только целые строки: прокрутка всегда начинается с начала строки, а то, что не
 * помещается внизу целиком, не рисуется (так же устроен список «Все приложения»). Обычный ScrollView режет крайние кнопки пополам.
 */
final class SnapList extends FrameLayout {
    /** Пока в списке есть что дальше, столько строк видно за выбранной: иначе нижние строки выглядят концом списка. */
    private static final int AHEAD = 2;
    private final LinearLayout col;
    private final int margin, row;
    private int tgt;            // положение прокрутки (начало какой-нибудь строки)
    private int first;          // номер строки, с которой начинается видимая часть
    private final int slop;
    private float downY, lastY;
    private boolean dragging;

    private boolean even;       // список настроек: одинаковые отступы при любой прокрутке

    /** Для списка настроек: первая строка стоит там же, где верхняя после прокрутки. Высоту строк список не меняет. */
    void wholeRows() {
        even = true;
        col.setPadding(0, margin, 0, 0);
        col.setClipToPadding(false);            // иначе увеличенная выбранная строка срезается по бокам
    }

    SnapList(Context c, LinearLayout col) {
        super(c);
        this.col = col;
        float s = UI.scale(c);
        margin = Math.round(8 * s);
        row = Math.round(94 * s);
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        setClipChildren(false);
        addView(col, new LayoutParams(-1, -2));
        // сразу, до отрисовки: иначе один кадр выбранная строка рисуется вне видимой области
        getViewTreeObserver().addOnGlobalFocusChangeListener((o, n) -> {
            if (n != null && n.getParent() == col && !col.isLayoutRequested()) snap(n);
        });
    }

    private android.animation.ValueAnimator sa;

    /** С анимациями tvOS список переезжает плавно, в такт стеклу выбора: мгновенный скачок строк уходил из-под плывущего стекла. */
    private void go(int y) {
        if (sa != null) { sa.cancel(); sa = null; }
        if (!UI.tvos || !isLaidOut() || getScrollY() == y) { scrollTo(0, y); return; }
        sa = android.animation.ValueAnimator.ofInt(getScrollY(), y);
        sa.setDuration(240);
        sa.setInterpolator(new android.view.animation.DecelerateInterpolator(1.8f));
        sa.addUpdateListener(a -> scrollTo(0, (Integer) a.getAnimatedValue()));
        sa.start();
    }

    private boolean gliding() { return sa != null && sa.isRunning(); }

    /** Другой раздел: список снова с самого начала. */
    void reset() {
        first = 0;
        tgt = 0;
        if (sa != null) { sa.cancel(); sa = null; }
        scrollTo(0, 0);
    }

    private List<View> rows() {
        List<View> r = new ArrayList<>();
        for (int k = 0; k < col.getChildCount(); k++) if (col.getChildAt(k).isFocusable()) r.add(col.getChildAt(k));
        return r;
    }

    private int start(View v) { return Math.max(0, v.getTop() - margin); }

    private void snap(View n) {
        List<View> rows = rows();
        int idx = rows.indexOf(n), h = getHeight();
        if (idx < 0 || h == 0) return;
        int last = rows.size() - 1;
        first = Math.max(0, Math.min(first, last));
        // сколько соседних строк держать на виду: на низком экране меньше, чтобы запас сверху и снизу помещался вместе
        int a = AHEAD;
        while (a > 0 && rows.get(Math.min(last, idx + a)).getBottom() - start(rows.get(Math.max(0, idx - a))) > h) a--;
        if (first > Math.max(0, idx - a)) first = Math.max(0, idx - a);
        View below = rows.get(Math.min(last, idx + a));
        while (first < idx && below.getBottom() > start(rows.get(first)) + h) first++;
        // строк стало меньше — не оставляем пустое место внизу
        int end = even ? rows.get(last).getBottom() : col.getHeight();
        while (first > 0 && end - start(rows.get(first - 1)) <= h) first--;
        // у самого первого ряда — самое начало; дальше список не подрезаем под высоту содержимого, иначе верхняя строка вышла бы наполовину
        tgt = first == 0 ? 0 : start(rows.get(first));
        go(tgt);
    }

    @Override protected void onMeasure(int ws, int hs) {
        int w = MeasureSpec.getSize(ws);
        setMeasuredDimension(w, MeasureSpec.getSize(hs));
        col.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        View f = col.getFocusedChild();
        if (f != null) snap(f);
    }

    /**
     * Фон кнопки окна (Backdrop) рисуется по тому месту экрана, где она сейчас стоит. После прокрутки Android сам кнопки
     * не перерисовывает: у ряда, нарисованного за нижним краем экрана, низ оставался без фона — кнопка выглядела разрезанной.
     */
    @Override protected void onScrollChanged(int l, int t, int ol, int ot) {
        super.onScrollChanged(l, t, ol, ot);
        for (int k = 0; k < col.getChildCount(); k++) col.getChildAt(k).invalidate();
    }

    @Override protected void dispatchDraw(Canvas c) {
        // выделение не должно уходить от видимой области дальше чем на строку: если ушло (кадры не успевали) — список догоняет мгновенно
        View f = col.getFocusedChild();
        if (f != null && !col.isLayoutRequested() && !gliding()) {
            int sy = getScrollY();
            int off = f.getTop() < sy ? sy - f.getTop() : Math.max(0, f.getBottom() - (sy + getHeight()));
            if (off > row) snap(f);
        }
        int top = getScrollY(), lim = top + getHeight(), best = 0;
        if (gliding()) { top = Math.min(top, tgt); lim = Math.max(getScrollY(), tgt) + getHeight(); }
        for (View v : rows()) if (v.getBottom() <= lim) best = Math.max(best, v.getBottom());
        int save = c.save();
        // по бокам запас: увеличенная выбранная строка чуть шире списка и не должна срезаться
        c.clipRect(-getWidth(), top, 2 * getWidth(), best > 0 ? Math.min(lim, best + margin - 2) : lim);
        super.dispatchDraw(c);
        c.restoreToCount(save);
    }

    // ---- прокрутка пальцем или мышью: после отпускания список встаёт на начало строки ----
    @Override public boolean onInterceptTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            downY = lastY = e.getY();
            dragging = false;
        } else if (e.getActionMasked() == MotionEvent.ACTION_MOVE && Math.abs(e.getY() - downY) > slop && col.getHeight() > getHeight()) {
            dragging = true;
        }
        return dragging;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        int max = Math.max(0, col.getHeight() - getHeight());
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_MOVE:
                if (sa != null) { sa.cancel(); sa = null; }
                if (!dragging && Math.abs(e.getY() - downY) > slop) dragging = true;
                if (dragging) scrollTo(0, Math.max(0, Math.min(max, getScrollY() + Math.round(lastY - e.getY()))));
                lastY = e.getY();
                tgt = getScrollY();
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (dragging) {
                    List<View> rows = rows();
                    int y = getScrollY();
                    first = 0;
                    for (int k = 1; k < rows.size(); k++)
                        if (Math.abs(start(rows.get(k)) - y) < Math.abs((first == 0 ? 0 : start(rows.get(first))) - y)) first = k;
                    tgt = first == 0 ? 0 : start(rows.get(first));
                    scrollTo(0, tgt);
                }
                dragging = false;
                return true;
            default:
                return true;
        }
    }

    /** Свою прокрутку при выборе строки не даём делать никому: положение считает только сам список. */
    @Override public boolean requestChildRectangleOnScreen(View child, android.graphics.Rect rect, boolean immediate) {
        return false;
    }

    @Override protected boolean checkLayoutParams(ViewGroup.LayoutParams p) { return p instanceof LayoutParams; }
}
