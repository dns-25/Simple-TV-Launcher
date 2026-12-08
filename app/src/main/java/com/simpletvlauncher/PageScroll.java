package com.simpletvlauncher;

import android.content.Context;
import android.graphics.Rect;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Экран выбора (обои, каталог, копии): заголовок, подпись и список прокручиваются вместе, поэтому список
 * нигде не заезжает на заголовок.
 */
final class PageScroll extends ScrollView {
    private PageScroll(Context c) { super(c); }

    /** Кладёт на экран страницу из заголовка, подписи и списка col. */
    static void attach(FrameLayout root, TextView title, TextView sub, LinearLayout col) {
        Context c = root.getContext();
        float s = UI.scale(c);
        PageScroll sv = new PageScroll(c);
        sv.setVerticalScrollBarEnabled(false);
        sv.setClipChildren(false);
        LinearLayout page = new LinearLayout(c);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setClipChildren(false);
        page.setPadding(0, Math.round(50 * s), 0, Math.round(30 * s));
        // 34: по надписи выбранной кнопки (страница с 80, кнопки с 96, отступ 24 минус увеличение около 10)
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-1, Math.round(80 * s));
        tl.leftMargin = Math.round(34 * s);
        page.addView(title, tl);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, Math.round(40 * s));
        sl.leftMargin = Math.round(34 * s);
        sl.topMargin = Math.round(2 * s);
        sl.bottomMargin = Math.round(10 * s);
        page.addView(sub, sl);
        page.addView(col, new LinearLayout.LayoutParams(-1, -2));
        sv.addView(page, new LayoutParams(-1, -2));
        FrameLayout.LayoutParams svl = new FrameLayout.LayoutParams(Math.round(1760 * s), -1);
        svl.leftMargin = Math.round(80 * s);
        root.addView(sv, svl);
    }

    /** Всё, что помещается на первом экране, показывается вместе с заголовком. Дальше — с запасом под увеличение в фокусе. */
    @Override protected int computeScrollDeltaToGetChildRectOnScreen(Rect r) {
        int room = Math.round(20 * UI.scale(getContext()));
        if (r.bottom + room <= getHeight()) return -getScrollY();
        Rect wider = new Rect(r);
        wider.inset(0, -room);
        return super.computeScrollDeltaToGetChildRectOnScreen(wider);
    }
}
