package com.simpletvlauncher;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;
import java.util.Set;

/**
 * Полный список приложений.
 * OK открывает меню приложения (или, по настройке, сразу запускает его); в режимах «скрыть сразу несколько» и «в избранное» — отмечает его.
 * Удерживайте OK — меню (открыть, скрыть/показать, удалить, о приложении).
 */
public class ManageActivity extends ScreenActivity {
    private Prefs prefs;
    private float s;
    private boolean favMode, hideMode, hiddenExpanded;
    private LinearLayout col;
    private Snap sv;
    private TextView sub;
    private List<AppRepo.AppItem> all;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = new Prefs(this);
        // экран теперь открывается и чужими программами (действие ALL_APPS): при детской защите из лаунчера он закрыт, значит и снаружи тоже
        if (MainActivity.kidLocked(prefs)) { finish(); return; }
        s = UI.scale(this);
        favMode = getIntent().getBooleanExtra("fav", false);
        hideMode = getIntent().getBooleanExtra("hide", false);
        int W = getResources().getDisplayMetrics().widthPixels;
        scrW = W;
        grid = prefs.menuGrid();

        FrameLayout root = new FrameLayout(this);
        root.setClipChildren(false);
        root.addView(bgView = new BgView(this, prefs.bgColor()), new FrameLayout.LayoutParams(-1, -1));

        TextView title = UI.text(this, L.t("Все приложения"), 58 * s, 0xFFFFFFFF, GlassView.MED);
        FrameLayout.LayoutParams tl = new FrameLayout.LayoutParams(Math.round(W - 192 * s), Math.round(80 * s));
        tl.leftMargin = Math.round(119 * s);     // по надписи выбранной кнопки (список с 96 + поле строки 12 + отступ 25 − увеличение 14)
        tl.topMargin = Math.round(50 * s);
        root.addView(title, tl);

        TextView cap = UI.text(this, L.t("Отображение на главном экране"), 26 * s, 0xA6FFFFFF, GlassView.REG);
        cap.setGravity(android.view.Gravity.RIGHT | android.view.Gravity.CENTER_VERTICAL);
        cap.setPadding(0, 0, Math.round(38.4f * s), 0);       // правый край — над столбцом «Показано» / «Скрыто»
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(Math.round(W - 192 * s), Math.round(40 * s));
        cl.leftMargin = Math.round(96 * s);
        cl.topMargin = Math.round(132 * s);
        if (!grid) root.addView(cap, cl);
        sub = UI.text(this, "", 26 * s, 0xA6FFFFFF, GlassView.REG);
        FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(Math.round(W - 192 * s), Math.round(40 * s));
        sl.leftMargin = Math.round(119 * s);
        sl.topMargin = Math.round(132 * s);
        root.addView(sub, sl);
        if (!favMode && !hideMode) {            // строка под заголовком меню «Все приложения»
            ((OutlineText) sub).tinyHaze();
            if (!grid) ((OutlineText) cap).tinyHaze();
        }

        sv = new Snap(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setClipChildren(false);
        sv.setClipToPadding(false);
        // на экране только целые кнопки: список прокручивается ровно на строку, а то, что не помещается целиком, не рисуется
        sv.getViewTreeObserver().addOnGlobalFocusChangeListener((o, n) -> {
            View top = topOf(n);
            if (top == null) return;
            Object t = n.getTag();
            if (t instanceof String) lastPkg = (String) t;
            lastIdx = rows().indexOf(top);
            if (!rebuilding) snapTo(n);       // сразу, до отрисовки: иначе один кадр выбранная строка рисуется вне видимой области
        });
        col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setClipChildren(false);
        col.setPadding(0, margin(), 0, 0);      // первая строка стоит там же, где верхняя строка после прокрутки
        col.setClipToPadding(false);
        sv.addView(col, new ViewGroup.LayoutParams(-1, -2));
        FrameLayout.LayoutParams svl = new FrameLayout.LayoutParams(Math.round(W - 192 * s), -1);     // по высоте окна: оно бывает ниже экрана
        svl.leftMargin = Math.round(96 * s);
        svl.topMargin = Math.round(190 * s);
        root.addView(sv, svl);
        setContentView(root);
        LiquidGlass.watch(getWindow());

        android.content.IntentFilter f = new android.content.IntentFilter();
        f.addAction(Intent.ACTION_PACKAGE_ADDED);
        f.addAction(Intent.ACTION_PACKAGE_REMOVED);
        f.addAction(Intent.ACTION_PACKAGE_REPLACED);
        f.addAction(Intent.ACTION_PACKAGE_CHANGED);      // приложение включили или отключили
        f.addDataScheme("package");
        registerReceiver(pkgChanged, f);
    }

    /** Колесо мыши листает список: вниз — к следующему, вверх — к предыдущему (выбор уже стоит под курсором). */
    @Override public boolean dispatchGenericMotionEvent(android.view.MotionEvent e) {
        if (MouseNav.wheel(e, this::dispatchKeyEvent, false, getWindow())) return true;
        return super.dispatchGenericMotionEvent(e);
    }

    @Override public boolean dispatchKeyEvent(android.view.KeyEvent e) {
        int kc = e.getKeyCode();
        if (swallowKey != 0 && kc == swallowKey) {        // отпускание клавиши, которой закончили перемещение: ни щелчка по строке, ни «Назад»
            if (e.getAction() == android.view.KeyEvent.ACTION_UP) swallowKey = 0;
            return true;
        }
        if (movingRow != null) {
            if (e.getAction() == android.view.KeyEvent.ACTION_DOWN) {
                if (grid && (kc == android.view.KeyEvent.KEYCODE_DPAD_UP || kc == android.view.KeyEvent.KEYCODE_DPAD_DOWN
                        || kc == android.view.KeyEvent.KEYCODE_DPAD_LEFT || kc == android.view.KeyEvent.KEYCODE_DPAD_RIGHT)) gridCarryStep(kc);
                else if (kc == android.view.KeyEvent.KEYCODE_DPAD_UP) carryStep(-1);
                else if (kc == android.view.KeyEvent.KEYCODE_DPAD_DOWN) carryStep(1);
                else if (kc == android.view.KeyEvent.KEYCODE_DPAD_CENTER || kc == android.view.KeyEvent.KEYCODE_ENTER
                        || kc == android.view.KeyEvent.KEYCODE_NUMPAD_ENTER || kc == android.view.KeyEvent.KEYCODE_BACK) {
                    if (e.getRepeatCount() == 0) { swallowKey = kc; endCarry(); }
                }
            }
            return true;        // пока строку несут, остальные клавиши ничего не делают
        }
        if (grid && gridKey(e)) return true;
        return (!grid && ListCycle.key(col, e, false)) || super.dispatchKeyEvent(e);
    }

    @Override public void onBackPressed() {
        if (movingRow != null) { endCarry(); return; }
        super.onBackPressed();
    }

    // ------------------------------------------------------------ перемещение избранного
    private GlassView movingRow;        // строка, которую сейчас несут стрелками
    private int swallowKey;
    private final java.util.HashMap<View, android.animation.Animator> sliding = new java.util.HashMap<>();

    private GlassView rowOf(String pkg) {
        if (grid) {         // в сетке строка — это значок внутри ряда
            for (List<View> line : gridLines()) for (View v : line) if (v instanceof GlassView && pkg.equals(v.getTag())) return (GlassView) v;
            return null;
        }
        for (int k = 0; k < col.getChildCount(); k++) {
            View v = col.getChildAt(k);
            if (v instanceof GlassView && pkg.equals(v.getTag())) return (GlassView) v;
        }
        return null;
    }

    /** Строка избранного приложения, видимая в списке: только среди таких строки меняются местами. */
    private boolean favRow(View v) {
        Object t = v.getTag();
        if (!(v instanceof GlassView) || !(t instanceof String)) return false;
        if (carryHidden) return prefs.menuHidden().contains(t);       // несут приложение из раздела «Скрытые приложения»: меняются местами только его строки
        return prefs.favs().contains(t) && (favMode || hideMode || !prefs.menuHidden().contains(t));
    }

    private boolean carryHidden;

    /** Сколько приложений показано в раскрытом разделе «Скрытые приложения». */
    private int hiddenShown() {
        Set<String> hs = prefs.menuHidden();
        int n = 0;
        for (int k = 0; k < col.getChildCount(); k++) if (col.getChildAt(k) instanceof GlassView && hs.contains(col.getChildAt(k).getTag())) n++;
        return n;
    }

    private void startCarry(AppRepo.AppItem a) {
        GlassView r = rowOf(a.pkg);
        if (r == null) return;
        movingRow = r;
        carryHidden = !favMode && !hideMode && prefs.menuHidden().contains(a.pkg);
        r.carry = true;
        r.invalidate();
        r.requestFocus();
        updateSub();
    }

    private void endCarry() {
        if (movingRow == null) return;
        movingRow.carry = false;
        movingRow.invalidate();
        movingRow = null;
        carryHidden = false;
        updateSub();
    }

    /** Сетка: значок сдвигается среди закреплённых на соседнюю клетку (по ряду или между рядами); порядок записывается сразу. */
    private void gridCarryStep(int kc) {
        String pkg = (String) movingRow.getTag();
        List<String> shown = new java.util.ArrayList<>();
        for (List<View> line : gridLines()) for (View v : line) if (favRow(v)) shown.add((String) v.getTag());
        int i = shown.indexOf(pkg), n = shown.size(), cols = Math.max(1, gridCols), j = i;
        if (kc == android.view.KeyEvent.KEYCODE_DPAD_LEFT) j = i - 1;
        else if (kc == android.view.KeyEvent.KEYCODE_DPAD_RIGHT) j = i + 1;
        else if (kc == android.view.KeyEvent.KEYCODE_DPAD_UP) j = i - cols;
        else j = i + cols < n ? i + cols : i / cols < (n - 1) / cols ? n - 1 : i;      // ниже неполный ряд: на его последнюю клетку
        if (i < 0 || j < 0 || j >= n || j == i) return;
        shown.add(j, shown.remove(i));
        List<String> f = prefs.favs();
        f.removeAll(shown);
        shown.addAll(f);            // закреплённые, которых в списке не видно, остаются после показанных
        prefs.setFavs(shown);
        lastPkg = pkg;
        populate(pkg);              // сетка строится заново; значок остаётся несомым
        GlassView cell = rowOf(pkg);
        if (cell == null) return;
        movingRow = cell;
        cell.carry = true;
        cell.invalidate();
        cell.requestFocus();
        updateSub();
    }

    /** Строка уступает место соседу в нужную сторону; порядок записывается сразу, поэтому он сохранится при любом выходе. */
    private void carryStep(int d) {
        int i = col.indexOfChild(movingRow), j = i + d;
        View other = j >= 0 && j < col.getChildCount() ? col.getChildAt(j) : null;
        if (other == null || !favRow(other)) return;
        final float t1 = movingRow.getTop(), t2 = other.getTop();
        final View mv = movingRow;
        col.removeViewAt(j);
        col.addView(other, i);          // в обоих случаях сосед встаёт на прежнее место несомого, а тот сдвигается на его место
        List<String> order = new java.util.ArrayList<>();
        for (int k = 0; k < col.getChildCount(); k++) if (favRow(col.getChildAt(k))) order.add((String) col.getChildAt(k).getTag());
        if (carryHidden) prefs.setMenuHiddenOrder(order);
        else {
            List<String> f = prefs.favs();
            f.removeAll(order);
            order.addAll(f);                // избранные, которых в списке не видно, остаются после показанных
            prefs.setFavs(order);
        }
        final View oth = other;
        // Сдвиг ставится сразу, до раскладки (строки одной высоты): иначе стеклянная пластина tvOS успевает увидеть строку на новом
        // месте без сдвига и запускает свой перелёт поверх анимации строки. Ещё не закончившийся прежний сдвиг учитывается.
        final float seenMv = t1 + mv.getTranslationY(), seenOth = t2 + oth.getTranslationY();
        if (UI.anim != Prefs.ANIM_NONE) {       // при выключенных анимациях строки меняются местами сразу
            glideRow(mv, seenMv - t2, true);
            glideRow(oth, seenOth - t1, false);
        }
        col.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                col.getViewTreeObserver().removeOnPreDrawListener(this);
                aim(mv);
                sv.jump(tgt);
                return true;
            }
        });
    }

    private void glideRow(final View v, float dy, boolean carried) {
        android.animation.Animator old = sliding.remove(v);
        if (old != null) old.cancel();
        v.setTranslationY(dy);
        if (dy == 0) return;
        // свой аниматор: v.animate() занят увеличением выбранной строки
        android.animation.ObjectAnimator a = android.animation.ObjectAnimator.ofFloat(v, View.TRANSLATION_Y, dy, 0f);
        a.setDuration(220);
        a.setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f));
        if (carried) v.setTranslationZ(1f);
        a.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator x) { v.setTranslationZ(0f); }
        });
        sliding.put(v, a);
        a.start();
    }

    private int tgt;                // положение прокрутки, к которому идёт список (начало какой-нибудь строки)
    private int first;              // номер строки, с которой начинается видимая часть списка
    private String lastPkg;         // приложение, на котором стоял фокус (чтобы вернуть его после перестройки списка)
    private int lastIdx;            // и номер его строки, если приложения уже нет в списке (например, удалили)
    private boolean rebuilding;     // список только что перестроен и ещё не разложен по экрану: прокручивать рано
    private boolean centerNext;
    private ViewTreeObserver.OnPreDrawListener pre;

    private int margin() { return Math.round(8 * s); }

    /** Одинаковое число целых строк с разделителем приоритетных и без него. */
    private int rowHeight(int height) {
        int base = Math.round(84 * s), gap = Math.round(10 * s);
        int count = Math.max(1, height / (base + gap));
        int separator = Math.max(2, Math.round(3 * s)) + Math.round(26 * s);
        return Math.max(1, Math.min(base, (height - separator) / count - gap));
    }

    private List<View> rows() {
        List<View> r = new java.util.ArrayList<>();
        for (int k = 0; k < col.getChildCount(); k++) if (col.getChildAt(k).isFocusable() || col.getChildAt(k) instanceof GridRow) r.add(col.getChildAt(k));
        return r;
    }

    /** Считает, к какому положению прокрутить список, чтобы строка n была видна целиком (список всегда начинается с начала строки). */
    private void aim(View n) {
        List<View> rows = rows();
        View top = topOf(n);
        if (top != null) n = top;
        int idx = rows.indexOf(n), m = margin(), hgt = sv.getHeight();
        if (idx < 0) return;
        View bottom = hiddenExpanded && "@hidden".equals(n.getTag()) && idx + 1 < rows.size() ? rows.get(idx + 1) : n;
        first = Math.max(0, Math.min(first, rows.size() - 1));
        if (idx < first) first = idx;
        else while (first < idx && bottom.getBottom() > rows.get(first).getTop() - m + hgt) first++;
        // строк стало меньше — не оставляем пустое место внизу
        while (first > 0 && rows.get(rows.size() - 1).getBottom() - (rows.get(first - 1).getTop() - m) <= hgt) first--;
        tgt = start(rows, first);
    }

    /** Список всегда стоит на начале строки, в том числе в самом конце: иначе строки сдвигались бы на доли своей высоты. */
    private int start(List<View> rows, int k) { return k == 0 ? 0 : Math.max(0, rows.get(k).getTop() - margin()); }

    private void snapTo(View n) {
        aim(n);
        sv.jump(tgt);       // без плавной анимации: список двигается сразу вместе с выделением
    }

    /**
     * Свой список вместо ScrollView: тот сам «доводит» выбранную строку на экран в момент перестройки списка и сбивает
     * положение (то обрезанная строка сверху, то пустой экран). Здесь прокручивается только то, что решили мы.
     */
    private class Snap extends FrameLayout {
        Snap(android.content.Context c) { super(c); }

        @Override protected void onMeasure(int ws, int hs) {
            int w = MeasureSpec.getSize(ws), h = MeasureSpec.getSize(hs);
            setMeasuredDimension(w, h);
            int height = rowHeight(h);
            for (int i = 0; i < col.getChildCount(); i++) {
                View row = col.getChildAt(i);
                if (!(row instanceof GlassView)) continue;
                ViewGroup.LayoutParams lp = row.getLayoutParams();
                if (lp.height != height) { lp.height = height; row.setLayoutParams(lp); }
            }
            View c = getChildAt(0);
            if (c != null) c.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        }

        void jump(int y) {
            scrollTo(0, y);
        }

        @Override protected void dispatchDraw(android.graphics.Canvas c) {
            // выделение не должно уходить от видимой области дальше чем на строку: если ушло (кадры не успевали) — список догоняет мгновенно
            View f = col.getFocusedChild();
            if (f != null && !rebuilding) {
                int sy = getScrollY(), row = f.getHeight() + Math.round(10 * s);
                int off = f.getTop() < sy ? sy - f.getTop() : Math.max(0, f.getBottom() - (sy + getHeight()));
                if (off > row) { aim(f); jump(tgt); }
            }
            int lim = tgt + getHeight(), best = 0;
            for (View v : rows()) if (v.getBottom() <= lim) best = Math.max(best, v.getBottom());
            if (best == 0) { super.dispatchDraw(c); return; }
            c.save();
            // по бокам запас: увеличенная выбранная строка чуть шире списка и не должна срезаться
            c.clipRect(-getWidth(), getScrollY(), 2 * getWidth(), Math.min(getScrollY() + getHeight(), best + Math.round(6 * s)));
            super.dispatchDraw(c);
            c.restore();
        }
    }
    private int langV = L.version;
    private BgView bgView;

    @Override protected void onResume() {
        super.onResume();
        if (L.version != langV) { recreate(); return; }      // язык сменили, пока экран был закрыт
        bgView.syncLook();
        reload.run();
    }

    private boolean stale;          // список изменился, пока поверх был открыт диалог: перестроим, когда он закроется

    private final Runnable reload = new Runnable() {
        @Override public void run() {
            Weather.IO.execute(() -> {
                final List<AppRepo.AppItem> l = AppRepo.loadAll(ManageActivity.this);
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    all = l;
                    // под открытым меню строки не подменяем: меню держит ссылку на свою строку
                    if (col.getChildCount() > 0 && !hasWindowFocus()) stale = true; else populate();
                });
            });
        }
    };

    /** Приложение установили, удалили или обновили, пока список открыт (например, по ADB). */
    private final android.content.BroadcastReceiver pkgChanged = new android.content.BroadcastReceiver() {
        @Override public void onReceive(android.content.Context c, Intent i) {
            // при обновлении система сначала сообщает об «удалении»: ждём сообщения об установке, чтобы строка не пропадала
            if (Intent.ACTION_PACKAGE_REMOVED.equals(i.getAction()) && i.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return;
            col.removeCallbacks(reload);
            col.postDelayed(reload, 400);       // несколько сообщений подряд — одно обновление списка
        }
    };

    @Override public void onWindowFocusChanged(boolean has) {
        super.onWindowFocusChanged(has);
        if (has && stale) { stale = false; col.post(() -> { if (!isDestroyed()) populate(); }); }
    }

    /** Вернулись из выбора файла значка — окно значков открывается снова. */
    @Override protected void onActivityResult(int req, int res, Intent data) {
        final AppRepo.AppItem a = iconsFor;
        iconsFor = null;
        if (a != null) col.post(() -> { if (!isDestroyed()) icons(a, iconsFocus); });
    }

    @Override protected void onDestroy() {
        unregisterReceiver(pkgChanged);
        col.removeCallbacks(reload);
        super.onDestroy();
    }

    private void updateSub() {
        int hidden = 0, pinned = 0;
        Set<String> hs = prefs.hidden();
        List<String> ps = prefs.favs();
        for (AppRepo.AppItem a : all) {
            if (hs.contains(a.pkg)) hidden++;
            if (ps.contains(a.pkg)) pinned++;
        }
        String text;
        if (movingRow != null) text = L.t(grid ? "Стрелки — переместить · OK или «Назад» — готово" : "Вверх и вниз — переместить · OK или «Назад» — готово");
        else if (favMode) text = L.t("OK — поднять вверх списка или убрать · удержание — меню");
        else if (hideMode) text = L.t("OK — скрыть или показать на главном экране · удержание — меню");
        else text = L.t("Всего: ") + all.size() + L.t(" · вверху этого списка: ") + pinned
                + L.t(" · скрыто с главного экрана: ") + hidden;
        sub.setText(OutlineText.centerDots(text));
    }

    private void populate() { populate(null); }

    /** focusPkg — приложение, на которое вернуть фокус после перестройки списка (иначе на то, где он стоял; если его уже нет — на ту же позицию). */
    private void populate(String focusPkg) {
        final boolean center = centerNext;
        centerNext = false;
        if (focusPkg == null) focusPkg = lastPkg;
        final int prevIdx = lastIdx;
        col.removeAllViews();
        movingRow = null;         // строки созданы заново: несомой больше нет
        carryHidden = false;
        int want = -1, n = 0;
        final List<AppRepo.AppItem> lst = AppRepo.favFirst(all, prefs);
        final Set<String> menuHidden = prefs.menuHidden();
        final boolean menu = !favMode && !hideMode;
        if (menu) for (int q = lst.size() - 1; q >= 0; q--) if (menuHidden.contains(lst.get(q).pkg)) lst.remove(q);
        final int visibleCount = lst.size();
        boolean hasHidden = menu && visibleCount < all.size();
        if (menu && hiddenExpanded) {
            List<AppRepo.AppItem> hid = new java.util.ArrayList<>();
            for (AppRepo.AppItem a : all) if (menuHidden.contains(a.pkg)) hid.add(a);
            final List<String> ord = prefs.menuHiddenOrder();      // свой порядок скрытых; остальные после них по алфавиту
            java.util.Collections.sort(hid, (x, y) -> {
                int i = ord.indexOf(x.pkg), j = ord.indexOf(y.pkg);
                return Integer.compare(i < 0 ? Integer.MAX_VALUE : i, j < 0 ? Integer.MAX_VALUE : j);
            });
            lst.addAll(hid);
        }
        final List<String> fav = prefs.favs();
        View wantView = null;
        if (grid) wantView = buildGrid(lst, menu, visibleCount, hasHidden, fav, focusPkg);
        else for (final AppRepo.AppItem a : lst) {
            if (menu && n == visibleCount) {
                if ("@hidden".equals(focusPkg)) want = col.getChildCount();
                hiddenButton();
            }
            final GlassView r = new GlassView(this);
            r.left = true;
            r.label = a.label;
            r.appIcon = a.ownSquare == null ? a.icon : new android.graphics.drawable.BitmapDrawable(getResources(), a.ownSquare);
            r.radius = 22 * s;
            r.focusScale = 1.02f;
            r.setTag(a.pkg);
            style(r, a);
            r.setOnClickListener(v -> {
                if (favMode) toggleFav(a); else if (hideMode) toggle(r, a);
                else if (prefs.oneTap()) launch(a);     // меню действий тогда — по удержанию
                else menu(r, a);     // OK: открыть, показать/скрыть, избранное, удалить, о приложении
            });
            r.setOnLongClickListener(v -> { menu(r, a); return true; });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.round(84 * s));
            lp.bottomMargin = Math.round(10 * s);
            lp.leftMargin = Math.round(12 * s);
            lp.rightMargin = Math.round(12 * s);
            col.addView(r, lp);
            if (a.pkg.equals(focusPkg)) want = col.getChildCount() - 1;
            // отсечка между избранными и остальными
            if (fav.contains(a.pkg) && n + 1 < lst.size() && !fav.contains(lst.get(n + 1).pkg)) {
                View sep = new View(this);
                sep.setBackgroundColor(0x66A0A0A8);
                LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, Math.max(2, Math.round(3 * s)));
                sl.topMargin = Math.round(8 * s);
                sl.bottomMargin = Math.round(18 * s);
                sl.leftMargin = Math.round(40 * s);
                sl.rightMargin = Math.round(40 * s);
                col.addView(sep, sl);
            }
            n++;
        }
        if (!grid && hasHidden && !hiddenExpanded) {
            if ("@hidden".equals(focusPkg)) want = col.getChildCount();
            hiddenButton();
        }
        updateSub();
        View target = wantView != null ? wantView : want >= 0 ? col.getChildAt(want) : null;
        if (target == null) {                  // приложения больше нет (удалили) или фокуса ещё не было: та же позиция
            List<View> rs = rows();
            if (!rs.isEmpty()) target = rs.get(Math.max(0, Math.min(prevIdx, rs.size() - 1)));
        }
        if (target instanceof GridRow) target = ((GridRow) target).getChildAt(0);
        if (pre != null && sv.getViewTreeObserver().isAlive()) sv.getViewTreeObserver().removeOnPreDrawListener(pre);
        pre = null;
        if (target == null) { rebuilding = false; return; }
        final View ft = target;
        rebuilding = true;           // пока строки не разложены по экрану, положение прокрутки не считаем
        ft.requestFocus();
        // как только список разложен, но ещё до первого кадра — ставим прокрутку так, чтобы выбранная строка была видна целиком
        pre = new ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                if (sv.getViewTreeObserver().isAlive()) sv.getViewTreeObserver().removeOnPreDrawListener(this);
                pre = null;
                rebuilding = false;
                View fv = getCurrentFocus();
                if (fv == null || topOf(fv) == null) fv = ft;
                if (center) {
                    List<View> rs = rows();
                    View ftop = topOf(fv);
                    int idx = rs.indexOf(ftop);
                    int y = ftop.getTop() + ftop.getHeight() / 2 - sv.getHeight() / 2;
                    first = 0;
                    while (first + 1 < idx && Math.abs(rs.get(first + 1).getTop() - margin() - y)
                            < Math.abs(rs.get(first).getTop() - margin() - y)) first++;
                    tgt = start(rs, first);
                } else aim(fv);
                sv.jump(tgt);
                return true;
            }
        };
        sv.getViewTreeObserver().addOnPreDrawListener(pre);
        sv.invalidate();
    }


    // ------------------------------------------------------------ режим сетки (квадратные значки)
    private boolean grid;
    private int scrW;
    private int gridCols = 4;   // значков в ряду сетки
    private int memCol;         // в каком столбце сетки стояли, когда ушли на кнопку: сюда же возвращаемся

    /** Ряд сетки: строка списка, в которой несколько значков. Сам не фокусируется. */
    private static final class GridRow extends LinearLayout {
        GridRow(android.content.Context c) { super(c); setOrientation(HORIZONTAL); setClipChildren(false); setClipToPadding(false); }
    }

    /** Квадратный значок. Подпись лежит под ним, отдельно; глаз, замок и рамка выбора рисуются на самом значке. */
    private final class Cell extends MainActivity.AppTile {
        Cell(AppRepo.AppItem a) {
            super(ManageActivity.this, a, prefs.tileColor());
            square = true;
            round = prefs.tileShape() == Prefs.SHAPE_ROUND;     // круглые значки на главном экране — круглые и в сетке
            plain = true;           // ни подложки, ни рамки: всё рисуется ниже
            floating = true;
            focusScale = 1.08f;
        }
        @Override protected void drawContent(android.graphics.Canvas c) {
            int w = getWidth(), h = getHeight();
            float m = w * 0.07f, k = (w - 2 * m) / w;
            float side = w - 2 * m, r = side * 0.085f, rad = side * (round ? 0.5f : 0.21f);
            rr.set(m, m, w - m, h - m);
            clip.rewind();
            clip.addRoundRect(rr, rad, rad, android.graphics.Path.Direction.CW);
            c.save();
            c.clipPath(clip);
            c.translate(m, m);
            c.scale(k, k);
            super.drawContent(c);       // сам значок: скрытые не затемняются, о скрытости говорит только глаз
            c.restore();
            boolean f = (isFocused() && !UI.tvos) || carry;
            if (f) {
                if (prefs.glow() && !carry) {
                    p.setStyle(android.graphics.Paint.Style.STROKE);
                    p.setShader(null);
                    for (int g = 5; g >= 1; g--) {
                        p.setStrokeWidth(g * m * 0.24f);
                        p.setColor(((int) (0x30 * (6 - g) / 5f) << 24) | 0xFFFFFF);
                        rr.set(m, m, w - m, h - m);
                        c.drawRoundRect(rr, rad + g * 2, rad + g * 2, p);
                    }
                }
                float sw = Math.max(3f, h / 40f), gap = Math.max(2.5f, h / 56f);
                p.setStyle(android.graphics.Paint.Style.STROKE);
                p.setShader(null);
                p.setStrokeWidth(sw);
                p.setColor(carry ? 0xFFFFC53D : 0xFFFFFFFF);        // несомый значок — жёлтая рамка, как у перемещаемой плитки
                rr.set(m - sw / 2 + 1, m - sw / 2 + 1, w - m + sw / 2 - 1, h - m + sw / 2 - 1);
                c.drawRoundRect(rr, rad + sw / 2, rad + sw / 2, p);
                p.setStrokeWidth(gap);        // тёмный зазор внутри белой кромки: на белых значках кромка не сливается с ними
                p.setColor(0xF2101018);
                rr.set(m + gap / 2, m + gap / 2, w - m - gap / 2, h - m - gap / 2);
                c.drawRoundRect(rr, rad, rad, p);
            }
            if (eye != 0) mark(c, Icons.EYE, w - m - r * 3.0f, h - m - r * 2.0f, r, eye == 1 ? 0xFFFFFFFF : 0x38FFFFFF, eye == 1 ? 0x99000000 : 0x22000000);       // скрытое с главного экрана: глаз едва виден
            if (lock) mark(c, Icons.LOCK, m + r * 3.0f, h - m - r * 2.0f, r * 1.05f, 0xFFFFC53D, 0x99000000);
        }
        private final android.graphics.RectF rr = new android.graphics.RectF();
        private final android.graphics.Path clip = new android.graphics.Path();
        private void mark(android.graphics.Canvas c, int icon, float cx, float cy, float r, int col, int shade) {
            float d = Math.max(1.5f, r * 0.12f);
            Icons.draw(c, icon, cx + d, cy + d, r, p, shade);       // тень вместо тёмного кружка: значок читается и на белом
            Icons.draw(c, icon, cx, cy, r, p, col);
        }
    }

    /** Строка списка, в которой лежит этот вид (значок сетки или сама кнопка). */
    private View topOf(View n) {
        while (n != null && n.getParent() instanceof View) {
            View par = (View) n.getParent();
            if (par == col) return n;
            n = par;
        }
        return null;
    }

    /** Строки для клавиш: ряды значков (по порядку) и одиночные кнопки. */
    private List<List<View>> gridLines() {
        List<List<View>> out = new java.util.ArrayList<>();
        for (int k = 0; k < col.getChildCount(); k++) {
            View v = col.getChildAt(k);
            if (v instanceof GridRow) {
                List<View> cells = new java.util.ArrayList<>();
                GridRow gr = (GridRow) v;
                for (int j = 0; j < gr.getChildCount(); j++) cells.add(((ViewGroup) gr.getChildAt(j)).getChildAt(0));
                if (!cells.isEmpty()) out.add(cells);
            } else if (v.isFocusable()) {
                List<View> one = new java.util.ArrayList<>();
                one.add(v);
                out.add(one);
            }
        }
        return out;
    }

    /** Стрелки в сетке: вправо с последнего значка — на первый следующего ряда (с циклической прокруткой — по кругу внутри ряда); вниз и вверх держат столбец. */
    private boolean gridKey(android.view.KeyEvent e) {
        int kc = e.getKeyCode();
        if (e.getAction() != android.view.KeyEvent.ACTION_DOWN
                || (kc != android.view.KeyEvent.KEYCODE_DPAD_LEFT && kc != android.view.KeyEvent.KEYCODE_DPAD_RIGHT
                && kc != android.view.KeyEvent.KEYCODE_DPAD_UP && kc != android.view.KeyEvent.KEYCODE_DPAD_DOWN)) return false;
        View f = col.findFocus();
        if (f == null) return false;
        List<List<View>> lines = gridLines();
        int line = -1, c = 0;
        for (int i = 0; i < lines.size() && line < 0; i++) {
            int j = lines.get(i).indexOf(f);
            if (j >= 0) { line = i; c = j; }
        }
        if (line < 0) return false;
        boolean cyc = prefs.cycleLists();
        View to = null;
        List<View> cur = lines.get(line);
        if (kc == android.view.KeyEvent.KEYCODE_DPAD_RIGHT || kc == android.view.KeyEvent.KEYCODE_DPAD_LEFT) {
            boolean right = kc == android.view.KeyEvent.KEYCODE_DPAD_RIGHT;
            if (right ? c + 1 < cur.size() : c > 0) to = cur.get(c + (right ? 1 : -1));
            else if (cur.size() > 1 && cyc) to = cur.get(right ? 0 : cur.size() - 1);
            else if (right && line + 1 < lines.size()) to = lines.get(line + 1).get(0);
            else if (!right && line > 0) { List<View> pv = lines.get(line - 1); to = pv.get(pv.size() - 1); }
            else return true;
            memCol = lines.get(indexOfLine(lines, to)).indexOf(to);
        } else {
            boolean down = kc == android.view.KeyEvent.KEYCODE_DPAD_DOWN;
            if (cur.size() > 1) memCol = c;
            int nl = line + (down ? 1 : -1);
            if (nl < 0 || nl >= lines.size()) {
                if (!cyc) return true;
                nl = down ? 0 : lines.size() - 1;
            }
            List<View> tl = lines.get(nl);
            to = tl.get(Math.min(memCol, tl.size() - 1));
        }
        to.requestFocus();
        col.playSoundEffect(kc == android.view.KeyEvent.KEYCODE_DPAD_UP ? android.view.SoundEffectConstants.NAVIGATION_UP
                : kc == android.view.KeyEvent.KEYCODE_DPAD_DOWN ? android.view.SoundEffectConstants.NAVIGATION_DOWN
                : kc == android.view.KeyEvent.KEYCODE_DPAD_LEFT ? android.view.SoundEffectConstants.NAVIGATION_LEFT : android.view.SoundEffectConstants.NAVIGATION_RIGHT);
        return true;
    }

    private static int indexOfLine(List<List<View>> lines, View v) {
        for (int i = 0; i < lines.size(); i++) if (lines.get(i).contains(v)) return i;
        return 0;
    }

    /** Значок сетки с подписью под ним; кладёт его в ряд. */
    private Cell addCell(GridRow cur, final AppRepo.AppItem a, int cw, int chh, float gap) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setClipChildren(false);
        final Cell r = new Cell(a);
        r.radius = cw * (prefs.tileShape() == Prefs.SHAPE_ROUND ? 0.5f : 0.2f);
        r.setTag(a.pkg);
        r.eye = prefs.hidden().contains(a.pkg) ? 2 : 1;
        r.lock = prefs.isLocked(a.pkg);
        r.setOnClickListener(v -> {
            if (favMode) toggleFav(a); else if (hideMode) toggle(r, a);
            else if (prefs.oneTap()) launch(a);
            else menu(r, a);
        });
        r.setOnLongClickListener(v -> { menu(r, a); return true; });
        box.addView(r, new LinearLayout.LayoutParams(cw, cw));
        TextView name = UI.text(this, a.label, 21 * s, 0xF2FFFFFF, GlassView.REG);
        name.setGravity(android.view.Gravity.CENTER);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        box.addView(name, new LinearLayout.LayoutParams(cw, Math.round(labelH0())));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(cw, chh);
        if (cur.getChildCount() > 0) lp.leftMargin = Math.round(gap);
        cur.addView(box, lp);
        return r;
    }

    private float labelH0() { return 34 * s; }

    /** Строит сетку: избранные, черта, остальные, кнопка «Скрытые приложения» и (если раскрыто) скрытые. Возвращает значок, на который вернуть фокус. */
    private View buildGrid(List<AppRepo.AppItem> lst, boolean menu, int visibleCount, boolean hasHidden, List<String> fav, String focusPkg) {
        float gap = 16 * s, avail = scrW - 192 * s - 24 * s, iconW = 128 * s, labelH = 34 * s;
        int cols = Math.max(4, (int) ((avail + gap) / (iconW + gap)));
        gridCols = cols;
        int cw = Math.round((avail - (cols - 1) * gap) / cols), chh = Math.round(cw + labelH);
        View want = null;
        GridRow cur = null;
        int n = 0;
        for (final AppRepo.AppItem a : lst) {
            if (menu && n == visibleCount) {
                cur = null;
                hiddenButton(true);
                if ("@hidden".equals(focusPkg)) want = col.getChildAt(col.getChildCount() - 1);
            }
            if (cur == null || cur.getChildCount() >= cols) {
                cur = new GridRow(this);
                LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, chh);
                rl.bottomMargin = Math.round(gap * 0.6f);
                rl.leftMargin = Math.round(12 * s);
                rl.rightMargin = Math.round(12 * s);
                col.addView(cur, rl);
            }
            final Cell r = addCell(cur, a, cw, chh, gap);
            if (a.pkg.equals(focusPkg)) want = r;
            if (fav.contains(a.pkg) && n + 1 < lst.size() && !fav.contains(lst.get(n + 1).pkg)) {
                cur = null;
                View sep = new View(this);
                sep.setBackgroundColor(0x66A0A0A8);
                LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, Math.max(2, Math.round(3 * s)));
                sl.topMargin = Math.round(18 * s);
                sl.bottomMargin = Math.round(32 * s);
                sl.leftMargin = Math.round(40 * s);
                sl.rightMargin = Math.round(40 * s);
                col.addView(sep, sl);
            }
            n++;
        }
        if (hasHidden && !hiddenExpanded) {
            hiddenButton(true);
            if ("@hidden".equals(focusPkg)) want = col.getChildAt(col.getChildCount() - 1);
        }
        return want;
    }
    private void hiddenButton() { hiddenButton(false); }

    private void hiddenButton(boolean gridMode) {
        GlassView g = new GlassView(this);
        g.left = true;
        g.label = (hiddenExpanded ? "▾ " : "▸ ") + L.t("Скрытые приложения");
        g.radius = 22 * s;
        g.focusScale = 1.02f;
        g.setTag("@hidden");
        g.setOnClickListener(v -> { hiddenExpanded = !hiddenExpanded; populate("@hidden"); });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.round(84 * s));
        lp.setMargins(Math.round(12 * s), gridMode ? Math.round(26 * s) : 0, Math.round(12 * s), Math.round(10 * s));
        col.addView(g, lp);
    }

    private void style(GlassView r, AppRepo.AppItem a) {
        boolean hid = prefs.hidden().contains(a.pkg);
        r.lock = prefs.isLocked(a.pkg);
        r.eye = hid ? 2 : 1;        // глаз: показано — 100%, скрыто — 50%
        r.invalidate();
    }

    private void toggle(GlassView r, AppRepo.AppItem a) {
        Set<String> hs = prefs.hidden();
        if (!hs.remove(a.pkg)) {
            hs.add(a.pkg);
        } else {
            // вернувшееся приложение ставим последним на главном экране (по центру — справа)
            List<AppRepo.AppItem> order = AppRepo.visible(all, prefs);      // само оно здесь ещё скрыто
            order.add(a);
            AppRepo.saveOrder(prefs, order);
        }
        prefs.setHidden(hs);
        style(r, a);
        updateSub();
    }

    private void toggleFav(final AppRepo.AppItem a) {
        List<String> f = prefs.favs();
        Set<String> hidden = prefs.menuHidden();
        if (hidden.remove(a.pkg)) {
            prefs.setMenuHidden(hidden);
            f.remove(a.pkg);
            f.add(0, a.pkg);
            centerNext = true;
        } else if (!f.remove(a.pkg)) f.add(a.pkg);
        prefs.setFavs(f);
        populate(a.pkg);
    }

    /** Сколько избранных приложений показано в списке: меньше двух — переставлять нечего. */
    private int shownFavs() {
        int n = 0;
        if (grid) {
            for (List<View> line : gridLines()) for (View v : line) if (favRow(v)) n++;
            return n;
        }
        for (int k = 0; k < col.getChildCount(); k++) if (favRow(col.getChildAt(k))) n++;
        return n;
    }

    private void launch(final AppRepo.AppItem a) {
        android.app.Dialog d = Parental.guard(this, prefs, a.pkg, a.label, () -> {
            Intent i = new Intent(Intent.ACTION_MAIN).setComponent(a.component())
                    .addCategory(Intent.CATEGORY_LAUNCHER).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            UI.start(this, i);
        });
        if (d != null) d.show();
    }

    /** Защита приложения PIN-кодом: первый раз попросим придумать код, снять защиту можно только зная код. */
    private void toggleLock(final GlassView r, final AppRepo.AppItem a) {
        if (prefs.isLocked(a.pkg)) {
            Parental.askPin(this, prefs, a.label, L.t("Введите PIN-код, чтобы снять защиту"), () -> {
                java.util.Set<String> ls = prefs.locked();
                ls.remove(a.pkg);
                prefs.setLocked(ls);
                style(r, a);
            }).show();
            return;
        }
        final Runnable lockIt = () -> {
            java.util.Set<String> ls = prefs.locked();
            ls.add(a.pkg);
            prefs.setLocked(ls);
            style(r, a);
        };
        if (prefs.hasPin()) lockIt.run();
        else Parental.createPin(this, prefs, lockIt).show();
    }

    /** Своё имя приложения. Пустое поле (или прежнее название) возвращает название, с которым приложение установлено. */
    private void rename(final AppRepo.AppItem a) {
        GlassDialog.input(this, L.t("Задать пользовательское имя"), a.original, a.label, text -> {
            String name = text.replaceAll("\\s+", " ").trim();
            if (name.length() > 60) name = name.substring(0, 60).trim();
            prefs.setAppName(a.pkg, name.equals(a.original) ? "" : name);
            lastPkg = a.pkg;        // имя меняет место в алфавитном списке — фокус уходит следом за приложением
            reload.run();
        }).show();
    }

    private GlassDialog menu(final GlassView r, final AppRepo.AppItem a) {
        boolean hid = prefs.hidden().contains(a.pkg);
        boolean lk = prefs.isLocked(a.pkg);
        final List<String> fl = prefs.favs();
        final boolean fv = fl.contains(a.pkg) && !prefs.menuHidden().contains(a.pkg);
        List<String> its = new java.util.ArrayList<>();
        final List<Integer> ids = new java.util.ArrayList<>();
        String[] base = {L.t("Открыть"), hid ? L.t("Показать на рабочем столе") : L.t("Скрыть с рабочего стола"),
                fv ? L.t("Убрать из верхней части списка") : L.t("Поднять вверх списка"),
                lk ? L.t("Снять защиту PIN-кодом") : L.t("Защитить PIN-кодом"), L.t("Удалить"), L.t("О приложении")};
        for (int k : new int[]{0, 2, 1, 3, 4, 5}) {
            if (k == 1 && !favMode && !hideMode) {
                boolean mh = prefs.menuHidden().contains(a.pkg);
                its.add(L.t(mh ? "Убрать из скрытых" : "Скрыть из этого списка"));
                ids.add(13);
                if (mh && !grid && hiddenShown() > 1) { its.add(L.t("Переместить")); ids.add(10); }
            }
            its.add(base[k]); ids.add(k);
            if (k == 3) {
                its.add(L.t("Задать пользовательское имя")); ids.add(12);
                its.add(L.t("Задать свою иконку")); ids.add(14);
            }
            if (k == 2 && fv && shownFavs() > 1) { its.add(L.t("Переместить")); ids.add(10); }
        }
        GlassDialog dialog = GlassDialog.menuAll(this, a.label, its.toArray(new String[0]), i -> {
            switch (ids.get(i)) {
                case 0: launch(a); break;
                case 1: toggle(r, a); break;
                case 2: toggleFav(a); break;
                case 3: toggleLock(r, a); break;
                case 4: UI.start(this, new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + a.pkg))); break;
                case 5: UI.start(this, new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + a.pkg))); break;
                case 10: startCarry(a); break;
                case 12: rename(a); break;
                case 13: toggleMenuHidden(a); break;
                case 14: icons(a, 0); break;
            }
        });
        if (prefs.showAppVersion()) try { dialog.setTitleNote(getPackageManager().getPackageInfo(a.pkg, 0).versionName); } catch (Exception ignored) {}
        dialog.show();
        return dialog;
    }

    private AppRepo.AppItem iconsFor;       // для этого приложения открыт выбор файла значка
    private int iconsFocus;

    /** Свои значки: квадрат и баннер, под каждым — сброс. focus: 0 — квадрат, 1 — баннер. */
    private void icons(final AppRepo.AppItem a, int focus) {
        a.ownSquare = AppIcons.load(this, a.pkg, false);
        a.ownBanner = AppIcons.load(this, a.pkg, true);
        MainActivity.AppTile[] pics = new MainActivity.AppTile[2];
        AppRepo.AppItem copy = new AppRepo.AppItem();
        copy.pkg = a.pkg;
        copy.icon = copy(a.icon);
        copy.banner = copy(a.banner);
        copy.ownSquare = a.ownSquare;
        copy.ownBanner = a.ownBanner;
        for (int i = 0; i < 2; i++) {
            pics[i] = new MainActivity.AppTile(this, copy, prefs.tileColor());     // выглядит так же, как плитка на рабочем столе
            pics[i].square = i == 0;
            pics[i].floating = false;
            pics[i].photo = true;
        }
        GlassDialog.icons(this, a.label, pics, new boolean[]{a.ownSquare != null, a.ownBanner != null}, focus, i -> {
            boolean wide = i % 2 == 1;
            if (i < 2) {
                iconsFor = a;
                iconsFocus = i;
                startActivityForResult(new Intent(this, BgPickerActivity.class).putExtra("icon", a.pkg).putExtra("wide", wide), 1);
            } else {
                AppIcons.reset(this, a.pkg, wide);
                reload.run();
                icons(a, i - 2);
            }
        }).show();
    }

    private static android.graphics.drawable.Drawable copy(android.graphics.drawable.Drawable d) {
        return d == null || d.getConstantState() == null ? d : d.getConstantState().newDrawable().mutate();
    }

    private void toggleMenuHidden(AppRepo.AppItem a) {
        Set<String> hidden = prefs.menuHidden();
        String focus = a.pkg;
        if (hidden.remove(a.pkg)) {
            centerNext = true;
        } else {
            List<AppRepo.AppItem> visible = AppRepo.favFirst(all, prefs);
            for (int q = visible.size() - 1; q >= 0; q--) if (hidden.contains(visible.get(q).pkg)) visible.remove(q);
            for (int i = 0; i < visible.size(); i++) if (visible.get(i).pkg.equals(a.pkg)) {
                focus = i + 1 < visible.size() ? visible.get(i + 1).pkg : i > 0 ? visible.get(i - 1).pkg : "@hidden";
                break;
            }
            hidden.add(a.pkg);
        }
        prefs.setMenuHidden(hidden);
        populate(focus);
    }
}
