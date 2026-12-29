package com.simpletvlauncher;

import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.SoundEffectConstants;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Открытая папка: название (выбирается стрелкой вверх, OK — переименовать) и плитки приложений той же формы, что на главном экране.
 * Удержание OK на плитке — меню (в том числе «Переместить» внутри папки). «Домой» закрывает папку (см. MainActivity.homePressed).
 */
public class FolderActivity extends ScreenActivity {
    private static FolderActivity open;
    static boolean isOpen() { return open != null; }
    private Backdrop bdRef;

    /** Фон под папкой сменился (автосмена видео, пока папка открыта): подложка панели берёт новые цвета. */
    static void wallpaperChanged(Context c) {
        FolderActivity f = open;
        if (f == null || f.bdRef == null || !(c instanceof android.app.Activity)) return;
        f.bdRef.retake((android.app.Activity) c);
        GlassDialog.repaint(f.getWindow().getDecorView());
    }
    /** Снимок главного экрана, сделанный перед открытием папки (окно папки прозрачное, своего содержимого под панелью у него нет). */
    static Backdrop shot;

    /** «Домой»: открытая папка закрывается, рабочий стол остаётся один. */
    static void closeOpen() {
        FolderActivity f = open;
        open = null;
        if (f != null && !f.isFinishing()) f.finish();
    }

    private static final int MOVE_ACCENT = 0xFFFFC53D;

    private Prefs prefs;
    private float s, mx, gap, tw, th, nameH, rowPitch;
    private int W, H, cols, panelW, panelL;
    private View panel;
    private int maxPanelH;
    private boolean sq;
    private String id, name = "";
    private FrameLayout grid;
    private ScrollView scroll;
    private GlassView title;
    private TextView hint;
    private BgView bgView;
    private LiquidGlass glass;
    private int langV = L.version;
    private List<AppRepo.AppItem> all;
    private final List<AppRepo.AppItem> apps = new ArrayList<>();
    private final List<Tile> tiles = new ArrayList<>();
    private boolean moving, ready;
    private Tile carried;
    private int swallow;
    private boolean longDone;

    /** Ступень размера плиток в папке: на одну меньше, чем выставлена для рабочего стола (меньше самой мелкой не бывает). */
    private int folderStep() {
        int ts = prefs.tileSize();
        if (ts == 0) {
            if (prefs.strip() && prefs.stripCols() == 0) ts = sq ? 2 : 4;      // как считает рабочий стол в «авто» с лентой
            else {      // ступень, ближайшая к ширине плитки при выбранном числе в ряду
                int n = Math.max(1, prefs.strip() ? prefs.stripCols() : prefs.cols());
                float w = (W / s - 192f - (n - 1) * 24f) / n;
                float[] tab = sq ? Prefs.SQUARE_W : Prefs.TILE_W;
                ts = 1;
                for (int i = 2; i < tab.length; i++) if (Math.abs(tab[i] - w) < Math.abs(tab[ts] - w)) ts = i;
            }
        }
        return Math.max(1, ts - 1);
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        // Android 8.0 (API 26) падает, если у прозрачного окна задана ориентация, в том числе в манифесте: папка тогда не открывалась, а лаунчер перезапускался
        if (android.os.Build.VERSION.SDK_INT != 26) setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
        prefs = new Prefs(this);
        id = getIntent().getStringExtra("id");
        if (id == null || MainActivity.kidLocked(prefs)) { finish(); return; }
        s = UI.scale(this);
        W = getResources().getDisplayMetrics().widthPixels;
        sq = prefs.tileShape() != Prefs.SHAPE_BANNER;
        H = getResources().getDisplayMetrics().heightPixels;
        cols = sq ? 4 : 3;
        mx = 30 * s;
        gap = 20 * s;
        tw = (sq ? Prefs.SQUARE_W : Prefs.TILE_W)[folderStep()] * s;       // плитки на ступень мельче, чем на рабочем столе
        panelW = Math.round(2 * mx + cols * tw + (cols - 1) * gap);
        panelL = (W - panelW) / 2;
        maxPanelH = Math.round(H - 100 * s);
        th = sq ? tw : tw * 9f / 16f;
        nameH = (16 + 28 * prefs.titleK()) * s;
        rowPitch = th + nameH + gap * 0.8f;

        FrameLayout root = new FrameLayout(this);
        root.setClipChildren(false);
        // окно прозрачное: главный экран виден за ним и слегка затемнён, а сама папка — стеклянная панель посередине, как контекстное меню
        root.setAlpha(0f);          // до первой раскладки окно невидимо: иначе мелькает панель не на месте
        root.setBackgroundColor(0x4D000000);        // как у контекстных меню: то же затемнение, размыта только сама панель
        root.setOnClickListener(v -> finish());
        root.setFocusable(false);       // «нажимаемые» виды сами становятся выбираемыми: тогда наведение мыши на пустое место отнимало выбор у плитки
        final Backdrop bd = shot;
        shot = null;
        bdRef = bd;
        final float cr = 36 * s;
        final Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        final RectF rr = new RectF();
        panel = new View(this) {
            @Override protected void onDraw(Canvas cv) {
                float w = getWidth(), h = getHeight();
                rr.set(0, 0, w, h);
                tp.setStyle(Paint.Style.FILL);
                if (bd != null && bd.has()) {       // то же самое размытое стекло из снимка главного экрана, что и у контекстных меню
                    bd.draw(this, cv, w, h, cr, false);
                    tp.setColor(bd.shade());
                } else tp.setColor(0xB01A1A1E);
                cv.drawRoundRect(rr, cr, cr, tp);
                if (UI.shade) { tp.setColor(UI.SHADE_PANEL); cv.drawRoundRect(rr, cr, cr, tp); }
                tp.setColor(0x12FFFFFF);
                cv.drawRoundRect(rr, cr, cr, tp);
                tp.setStyle(Paint.Style.STROKE);
                tp.setStrokeWidth(Math.max(2f, 2 * (cr / 40f)));
                tp.setColor(UI.shade ? UI.SHADE_FRAME : 0x44FFFFFF);
                rr.inset(tp.getStrokeWidth() / 2, tp.getStrokeWidth() / 2);
                cv.drawRoundRect(rr, cr, cr, tp);
            }
        };
        panel.setWillNotDraw(false);
        panel.setClickable(true);
        panel.setFocusable(false);
        root.addView(panel, new FrameLayout.LayoutParams(panelW, maxPanelH));

        title = new GlassView(this);
        title.left = true;
        title.backdrop = bd;          // заголовок папки рисуется тем же размытым стеклом, что кнопки контекстного меню
        title.radius = 22 * s;
        title.focusScale = 1.02f;
        title.labelK = 0.5f;          // название папки крупнее подписей под плитками
        title.baseK = 0.36f;          // у крупной надписи общая посадка на 0,39 ложилась на пиксель ниже середины строки
        title.setOnClickListener(v -> rename());
        FrameLayout.LayoutParams tl = new FrameLayout.LayoutParams(Math.round(panelW - 2 * mx), Math.round(72 * s));
        tl.leftMargin = panelL + Math.round(mx);
        root.addView(title, tl);

        hint = UI.text(this, "", 26 * s, 0xA6FFFFFF, GlassView.REG);

        scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipChildren(false);
        scroll.setClipToPadding(false);
        int pd = Math.round(40 * s);
        scroll.setPadding(0, Math.round(24 * s), 0, pd);
        grid = new FrameLayout(this);
        grid.setClipChildren(false);
        scroll.addView(grid, new FrameLayout.LayoutParams(-1, -2));
        FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(panelW, maxPanelH - Math.round(110 * s));
        sl.leftMargin = panelL;
        root.addView(scroll, sl);
        setContentView(root);
        glass = LiquidGlass.watch(getWindow());
        glass.hold(true);       // пока список грузится, выбран только заголовок: стекло появлялось на нём и перелетало на плитку
        open = this;
        android.content.IntentFilter pf = new android.content.IntentFilter(Intent.ACTION_PACKAGE_REMOVED);
        pf.addDataScheme("package");
        registerReceiver(removed, pf);
        listening = true;
        updateHint();
    }

    @Override protected void onResume() {
        super.onResume();
        open = this;
        if (L.version != langV) { recreate(); return; }
        if (bgView != null) bgView.syncLook();
        reload();
    }


    private final android.content.BroadcastReceiver removed = new android.content.BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { if (Folders.deleting != null) reload(); }
    };
    private boolean listening;

    @Override protected void onDestroy() {
        if (listening) unregisterReceiver(removed);
        if (open == this) open = null;
        super.onDestroy();
    }

    private void reload() {
        final List<AppRepo.AppItem> known = all == null ? MainActivity.knownApps() : null;
        if (known != null) {        // первое открытие: список уже есть у рабочего стола. После первой раскладки, чтобы стекло выбора встало на место
            all = known;
            panel.post(() -> { if (!isDestroyed()) populate(null); });
            return;
        }
        Weather.IO.execute(() -> {
            final List<AppRepo.AppItem> l = AppRepo.loadAll(this);
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                all = l;
                populate(null);
            });
        });
    }

    private void updateHint() {
        hint.setText(OutlineText.centerDots(moving ? L.t("Стрелки — переместить · OK или «Назад» — готово")
                : L.t("Вверх — название папки · удержание OK — меню")));
    }

    private void populate(String focusPkg) {
        if (all == null) return;
        Folders.forgetDeleted(this, prefs);
        Folders.F f = Folders.byId(Folders.load(prefs), id);
        if (f == null) { finish(); return; }
        name = f.name;
        title.label = name;
        title.invalidate();
        if (focusPkg == null) {
            View cf = getCurrentFocus();
            if (cf instanceof Tile) focusPkg = ((Tile) cf).item.pkg;
        }
        java.util.Set<String> hidden = prefs.hidden();
        apps.clear();
        for (String p : f.apps) for (AppRepo.AppItem a : all) if (a.pkg.equals(p) && !hidden.contains(p)) { apps.add(a); break; }
        if (apps.isEmpty()) { finish(); return; }
        for (Tile t : tiles) { grid.removeView(t); if (t.tag != null) grid.removeView(t.tag); }
        tiles.clear();
        moving = false;
        carried = null;
        updateHint();
        float rad = prefs.tileShape() == Prefs.SHAPE_ROUND ? tw / 2f : sq ? th * 0.23f : 22 * s;
        Tile want = null;
        for (int i = 0; i < apps.size(); i++) {
            final AppRepo.AppItem it = apps.get(i);
            final Tile t = new Tile(it);
            t.radius = rad;
            t.setOnClickListener(v -> launch(it));
            t.setOnLongClickListener(v -> { menu(t); return true; });
            t.tag = new MainActivity.NameTag(this, it.label, s, th, prefs.titleK() * 0.85f);       // в папке подписи чуть мельче, но по-прежнему следуют размеру шрифта лаунчера
            grid.addView(t, new FrameLayout.LayoutParams(Math.round(tw), Math.round(th)));
            grid.addView(t.tag, new FrameLayout.LayoutParams(Math.round(tw), Math.round(nameH)));
            tiles.add(t);
            if (it.pkg.equals(focusPkg)) want = t;
        }
        layout();
        int rows = (tiles.size() + cols - 1) / cols;
        FrameLayout.LayoutParams gl = (FrameLayout.LayoutParams) grid.getLayoutParams();
        gl.height = Math.round(rows * rowPitch);
        grid.setLayoutParams(gl);
        // панель по высоте облегает содержимое, но не выше экрана
        int ph = Math.min(maxPanelH, Math.round(110 * s + gl.height + 24 * s + 40 * s + 8 * s));
        int pt = (H - ph) / 2;
        FrameLayout.LayoutParams pl = (FrameLayout.LayoutParams) panel.getLayoutParams();
        pl.height = ph; pl.leftMargin = panelL; pl.topMargin = pt; panel.setLayoutParams(pl);
        FrameLayout.LayoutParams tlp = (FrameLayout.LayoutParams) title.getLayoutParams(); tlp.topMargin = pt + Math.round(26 * s); title.setLayoutParams(tlp);
        FrameLayout.LayoutParams slp = (FrameLayout.LayoutParams) scroll.getLayoutParams(); slp.topMargin = pt + Math.round(110 * s); slp.height = ph - Math.round(110 * s) - Math.round(16 * s); scroll.setLayoutParams(slp);
        if (want == null) want = tiles.get(0);       // при открытии фокус — на первом приложении
        want.requestFocus();
        if (!ready) glass.hold(false);
        ready = true;
        if (panel.getRootView() != null) { View rv = (View) panel.getParent(); if (rv.getAlpha() < 1f) rv.setAlpha(1f); }
    }

    private void layout() {
        for (int i = 0; i < tiles.size(); i++) {
            Tile t = tiles.get(i);
            int x = Math.round(mx + (i % cols) * (tw + gap)), y = Math.round((i / cols) * rowPitch);
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) t.getLayoutParams();
            lp.leftMargin = x;
            lp.topMargin = y;
            t.setLayoutParams(lp);
            FrameLayout.LayoutParams tg = (FrameLayout.LayoutParams) t.tag.getLayoutParams();
            tg.leftMargin = x;
            tg.topMargin = Math.round(y + th);
            t.tag.setLayoutParams(tg);
        }
    }

    /** Плитки переезжают на новые места, а не прыгают. */
    private void slide() {
        float[] from = new float[tiles.size() * 2];
        for (int i = 0; i < tiles.size(); i++) {
            Tile t = tiles.get(i);
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) t.getLayoutParams();
            from[2 * i] = lp.leftMargin + t.getTranslationX();
            from[2 * i + 1] = lp.topMargin + t.getTranslationY();
        }
        layout();
        for (int i = 0; i < tiles.size(); i++) {
            Tile t = tiles.get(i);
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) t.getLayoutParams();
            float dx = from[2 * i] - lp.leftMargin, dy = from[2 * i + 1] - lp.topMargin;
            if (t.slider != null) t.slider.cancel();
            t.setTranslationX(dx);
            t.setTranslationY(dy);
            if (UI.anim == Prefs.ANIM_NONE || (dx == 0 && dy == 0)) { t.setTranslationX(0); t.setTranslationY(0); continue; }
            android.animation.ObjectAnimator a = android.animation.ObjectAnimator.ofPropertyValuesHolder(t,
                    android.animation.PropertyValuesHolder.ofFloat(View.TRANSLATION_X, dx, 0f),
                    android.animation.PropertyValuesHolder.ofFloat(View.TRANSLATION_Y, dy, 0f));
            a.setDuration(220);
            a.setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f));
            t.slider = a;
            a.start();
        }
    }

    private void ensureVisible(Tile t) {
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) t.getLayoutParams();
        int top = lp.topMargin, bottom = top + Math.round(th + nameH), vh = scroll.getHeight() - scroll.getPaddingTop() - scroll.getPaddingBottom();
        int sy = scroll.getScrollY(), m = Math.round(20 * s);
        if (top - m < sy) scroll.scrollTo(0, Math.max(0, top - m));
        else if (bottom + m > sy + vh) scroll.scrollTo(0, bottom + m - vh);
    }

    // ------------------------------------------------------------ плитка
    private final class Tile extends MainActivity.AppTile {
        android.animation.Animator slider;
        private final RectF rr = new RectF();
        private final android.graphics.Path clip = new android.graphics.Path();

        Tile(AppRepo.AppItem a) {
            super(FolderActivity.this, a, prefs.tileColor());
            square = sq;
            round = prefs.tileShape() == Prefs.SHAPE_ROUND;
            plain = true;
            floating = true;
            focusScale = 1.08f;
        }

        @Override protected void drawContent(Canvas c) {
            int w = getWidth(), h = getHeight();
            rr.set(0, 0, w, h);
            clip.rewind();
            clip.addRoundRect(rr, radius, radius, android.graphics.Path.Direction.CW);
            c.save();
            c.clipPath(clip);
            super.drawContent(c);
            c.restore();
            if ((isFocused() || this == carried) && !UI.tvos) {
                float sw = Math.max(3f, h / 40f), g = Math.max(2.5f, h / 56f);
                p.setStyle(Paint.Style.STROKE);
                p.setShader(null);
                p.setStrokeWidth(sw);
                p.setColor(this == carried ? MOVE_ACCENT : 0xFFFFFFFF);
                rr.set(sw / 2, sw / 2, w - sw / 2, h - sw / 2);
                c.drawRoundRect(rr, radius, radius, p);
                p.setStrokeWidth(g);        // тёмный зазор внутри кромки: на светлых значках она не сливается с ними
                p.setColor(0xF2101018);
                rr.set(sw + g / 2, sw + g / 2, w - sw - g / 2, h - sw - g / 2);
                c.drawRoundRect(rr, Math.max(0, radius - sw), Math.max(0, radius - sw), p);
            }
        }
    }

    // ------------------------------------------------------------ действия
    private void launch(final AppRepo.AppItem it) {
        android.app.Dialog d = Parental.guard(this, prefs, it.pkg, it.label, () -> doLaunch(it));      // приложение под PIN-кодом — сначала код
        if (d != null) d.show();
    }

    private void doLaunch(AppRepo.AppItem it) {
        try {
            Intent i = new Intent(Intent.ACTION_MAIN).setComponent(it.component())
                    .addCategory(Intent.CATEGORY_LAUNCHER).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            startActivity(i);
        } catch (Throwable t) {
            Intent i = getPackageManager().getLeanbackLaunchIntentForPackage(it.pkg);
            if (i == null) i = getPackageManager().getLaunchIntentForPackage(it.pkg);
            if (i != null) UI.start(this, i);
        }
    }

    private void rename() {
        GlassDialog.input(this, L.t("Название папки"), L.t("Название папки"), name, text -> {
            Folders.rename(prefs, id, text);
            populate(null);
            MainActivity.folderRenamed();       // подпись папки на рабочем столе меняется сразу, а не после выхода из папки
        }).show();
    }

    private void menu(final Tile t) {
        String[] items = {L.t("Открыть"), L.t("Переместить"), L.t("Убрать из папки"), L.t("Скрыть"), L.t("Удалить"), L.t("О приложении")};
        GlassDialog d = GlassDialog.menu(this, t.item.label, items, pick -> {
            switch (pick) {
                case 0: launch(t.item); break;
                case 1: startMove(t); break;
                case 2: {
                    String next = neighbour(t);
                    Folders.remove(prefs, id, t.item.pkg);
                    populate(next);
                    break;
                }
                case 3: {
                    String next = neighbour(t);
                    java.util.Set<String> hs = prefs.hidden();
                    hs.add(t.item.pkg);
                    prefs.setHidden(hs);
                    Folders.F f = Folders.byId(Folders.load(prefs), id);
                    if (f != null && f.apps.size() == 1) Folders.dissolve(prefs, id);      // в папке было только оно: папки больше нет
                    populate(next);
                    break;
                }
                case 4:
                    Folders.deleting = t.item.pkg;
                    UI.start(this, new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + t.item.pkg)));
                    break;
                case 5:
                    UI.start(this, new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + t.item.pkg)));
                    break;
            }
        });
        if (prefs.showAppVersion()) try { d.setTitleNote(getPackageManager().getPackageInfo(t.item.pkg, 0).versionName); } catch (Exception ignored) {}
        d.show();
    }

    /** Плитка, на которую переходит выбор, когда эта уходит из папки: следующая, а у последней — предыдущая. */
    private String neighbour(Tile t) {
        int i = tiles.indexOf(t), n = tiles.size();
        return n < 2 ? null : tiles.get(i + 1 < n ? i + 1 : i - 1).item.pkg;
    }

    private void startMove(Tile t) {
        moving = true;
        carried = t;
        t.requestFocus();
        t.post(() -> { if (carried == t) t.requestFocus(); });      // окно меню ещё закрывается: выбор вернётся на несомую плитку после него
        t.focusScale = 1.14f;
        t.applyFocusScale();
        t.invalidate();
        updateHint();
    }

    private void endMove() {
        if (carried != null) {
            carried.focusScale = 1.08f;
            carried.applyFocusScale();
            carried.invalidate();
        }
        moving = false;
        carried = null;
        List<String> ids = new ArrayList<>();
        for (AppRepo.AppItem a : apps) ids.add(a.pkg);
        Folders.reorder(prefs, id, ids);
        updateHint();
    }

    // ------------------------------------------------------------ клавиши
    @Override public void onBackPressed() {
        if (moving) { endMove(); return; }
        super.onBackPressed();
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        if (MouseNav.dup(e)) return true;
        int kc = e.getKeyCode();
        if (swallow != 0 && kc == swallow) {      // отпускание клавиши, которой закончили перемещение: ни щелчка, ни «Назад»
            if (e.getAction() == KeyEvent.ACTION_UP) swallow = 0;
            return true;
        }
        boolean arrow = kc == KeyEvent.KEYCODE_DPAD_LEFT || kc == KeyEvent.KEYCODE_DPAD_RIGHT || kc == KeyEvent.KEYCODE_DPAD_UP || kc == KeyEvent.KEYCODE_DPAD_DOWN;
        if (!ready) return arrow || kc == KeyEvent.KEYCODE_DPAD_CENTER || kc == KeyEvent.KEYCODE_ENTER ? true : super.dispatchKeyEvent(e);
        if (moving) {
            if (e.getAction() == KeyEvent.ACTION_DOWN) {
                if (kc == KeyEvent.KEYCODE_DPAD_CENTER || kc == KeyEvent.KEYCODE_ENTER || kc == KeyEvent.KEYCODE_NUMPAD_ENTER || kc == KeyEvent.KEYCODE_BACK) {
                    if (e.getRepeatCount() == 0) { swallow = kc; endMove(); }
                } else if (arrow) {
                    int i = tiles.indexOf(carried), ni = i;
                    if (kc == KeyEvent.KEYCODE_DPAD_LEFT) ni = i - 1;
                    else if (kc == KeyEvent.KEYCODE_DPAD_RIGHT) ni = i + 1;
                    else if (kc == KeyEvent.KEYCODE_DPAD_UP) ni = i - cols;
                    else ni = i + cols;
                    if (ni >= 0 && ni < tiles.size() && ni != i) {
                        tiles.add(ni, tiles.remove(i));
                        apps.add(ni, apps.remove(i));
                        slide();
                        ensureVisible(carried);
                    }
                }
            }
            return true;
        }
        View f = getCurrentFocus();
        // удержание OK: повтор клавиши открывает меню плитки (некоторые пульты шлют повтор раньше, чем View успевает распознать удержание)
        boolean ok = kc == KeyEvent.KEYCODE_DPAD_CENTER || kc == KeyEvent.KEYCODE_ENTER || kc == KeyEvent.KEYCODE_NUMPAD_ENTER;
        if (ok && f instanceof Tile) {
            if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) longDone = false;
            else if (e.getAction() == KeyEvent.ACTION_DOWN) {
                if (!longDone) { longDone = true; f.setPressed(false); f.performLongClick(); }
                return true;
            } else if (e.getAction() == KeyEvent.ACTION_UP && longDone) { longDone = false; f.setPressed(false); return true; }
        }
        if (arrow && e.getAction() == KeyEvent.ACTION_DOWN && (f == title || f instanceof Tile)) {
            View to = null;
            if (f == title) {
                if (kc == KeyEvent.KEYCODE_DPAD_DOWN && !tiles.isEmpty()) to = tiles.get(0);
            } else {
                int i = tiles.indexOf(f), n = tiles.size();
                if (kc == KeyEvent.KEYCODE_DPAD_LEFT) { if (i > 0) to = tiles.get(i - 1); }
                else if (kc == KeyEvent.KEYCODE_DPAD_RIGHT) { if (i + 1 < n) to = tiles.get(i + 1); }
                else if (kc == KeyEvent.KEYCODE_DPAD_UP) to = i - cols >= 0 ? tiles.get(i - cols) : title;
                else if (i + cols < n) to = tiles.get(i + cols);
                else if (i / cols < (n - 1) / cols) to = tiles.get(n - 1);        // ниже неполный ряд: на его последнюю плитку
            }
            if (to != null) {
                to.requestFocus();
                if (to instanceof Tile) ensureVisible((Tile) to); else scroll.scrollTo(0, 0);
                grid.playSoundEffect(kc == KeyEvent.KEYCODE_DPAD_UP ? SoundEffectConstants.NAVIGATION_UP
                        : kc == KeyEvent.KEYCODE_DPAD_DOWN ? SoundEffectConstants.NAVIGATION_DOWN
                        : kc == KeyEvent.KEYCODE_DPAD_LEFT ? SoundEffectConstants.NAVIGATION_LEFT : SoundEffectConstants.NAVIGATION_RIGHT);
            }
            return true;
        }
        return super.dispatchKeyEvent(e);
    }
}
