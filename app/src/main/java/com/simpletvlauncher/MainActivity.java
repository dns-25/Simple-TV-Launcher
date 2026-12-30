package com.simpletvlauncher;

import android.app.Activity;
import android.app.Dialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ScrollView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Главный экран: единственное место со «стеклянным» оформлением. */
public class MainActivity extends Activity {
    static final int SET_COUNT = 3;

    private Prefs prefs;
    private float s;
    private int rw, rh;
    private float clockTextW, botGap;
    private boolean recreating;
    private int W, H;
    private float mx, gap;
    private float pitch, rowPitch, tw, th, vy;
    private int cols;
    private boolean stripClip;                  // лента длиннее окна: плитки за краями панели обрезаются, у краёв стрелки
    private float stripL, stripR, stripA0, stripA1;
    /** Место под плиткой для названия приложения (если включено). */
    private float nameH() { return prefs.showNames() ? (16 + 28 * prefs.titleK()) * s : 0f; }
    private float bandT(int q) { return gridTop() + q * rowPitch - th * 0.3f; }
    private float bandB(int q) { return gridTop() + q * rowPitch + th * 1.3f + nameH(); }
    private float stripFl, stripFr, stripTw;     // где маска полностью прозрачна/непрозрачна; ширина плитки
    private final float[] stripSpan = new float[3];       // окно ленты в координатах content: по нему обрезается стекло фокуса tvOS
    private final android.graphics.Paint stripMask = new android.graphics.Paint();
    private final android.graphics.Path stripShape = new android.graphics.Path();
    { stripMask.setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN)); }     // окно подсветки и область самих плиток ленты
    private int[] laneS = {0}, laneN = {0}, laneF = {0};     // по лентам (лента одна): с какой плитки начинается, сколько плиток, номер первой плитки в окне
    private int activeLane;                     // в какой ленте выбор: стрелки у краёв стоят по ней
    private StripArrow arrowL, arrowR;
    private final List<StripArrow> arrLs = new ArrayList<>(), arrRs = new ArrayList<>();      // стрелки по лентам; первые — arrowL и arrowR
    private android.graphics.Paint[] laneMask = new android.graphics.Paint[0];                  // у каждой ленты своя маска краёв
    private float[] laneSoft = new float[0];
    private int layerLane;
    private int contentH;

    private FrameLayout root, content;
    private ScrollView sv;
    private BgView bg;
    private VideoBg video;
    private Saver saver;
    static final String EXTRA_SAVER_NOW = "saver_now";      // см. SaverNowActivity: показать заставку сразу
    private boolean saverNow;
    private HighlightView hlTop, hlGrid, hlTopR, hlGridR;     // под плитками (таблетка, тень) и поверх (кольцо)
    private LiquidGlass liquid;                 // стекло анимаций tvOS
    private boolean liquidOn;
    private HighlightView[] hls() { return new HighlightView[]{hlTop, hlGrid, hlTopR, hlGridR}; }
    private GlassView weatherPill, capsule, btnVpn, btnNet, btnGear, btnSource, btnSearch, btnApps, btnLauncher, btnBluetooth, btnStar, btnRam;
    private BluetoothStatus bluetooth;
    private int langV;                  // версия языка, с которой построен экран
    private float fsBuilt;              // размер шрифта, с которым построен экран
    private float tkBuilt;              // размер названия приложения, с которым построен экран
    private int shapeBuilt;       // форма плиток, с которой построен экран
    private float topK = 1f;            // размер верхних кнопок и виджета погоды, с которым построен экран
    private long lastHome = -10000, earlyHome = -10000;
    private static MainActivity onScreen;     // рабочий стол, который сейчас на экране (между onResume и onPause)
    private static MainActivity self;         // рабочий стол, пока он существует (в том числе под открытой папкой)

    /** Папку переименовали, пока она открыта: плитки строятся заново, и подпись на рабочем столе меняется сразу. */
    static void folderRenamed() {
        MainActivity m = self;
        if (m == null || m.isDestroyed() || m.all == null || m.all.isEmpty()) return;
        m.applyApps();
    }
    private static final long UNLOCK_MS = 3 * 60 * 1000L;
    private static long unlockUntil;    // общее для всего приложения время, а не число входов: после жеста всё открыто ровно 3 минуты          // «режим для бабушек»: до этого момента меню временно разблокировано
    private final long[] seqT = new long[6];
    private final int[] seqK = new int[6];
    private android.widget.Toast kidToast;
    private FrostPanel frost;

    /** ScrollView, у которого верхний край прокрутки плавно уходит в прозрачность (маска DST_OUT). */
    static class FadeScroll extends ScrollView {
        private final Paint fp = new Paint();
        private final int fade;
        /** Сколько сверху занято названием приложения: прокрученные плитки туда не заезжают. */
        int cut;
        FadeScroll(Context c, int fade) {
            super(c);
            this.fade = fade;
            fp.setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_OUT));
            fp.setShader(new android.graphics.LinearGradient(0, 0, 0, fade, 0xFF000000, 0x00000000, android.graphics.Shader.TileMode.CLAMP));
        }
        @Override protected int computeScrollDeltaToGetChildRectOnScreen(android.graphics.Rect r) { return 0; }   // прокруткой при фокусе управляет лаунчер (ensureVisible), с отступами
        /** Фокус двигает только лаунчер (FocusFinder + ensureVisible): собственные «прыжки» ScrollView съедали нижний отступ. */
        @Override public boolean arrowScroll(int direction) { return false; }
        @Override protected void dispatchDraw(Canvas c) {
            int sy = getScrollY();
            if (sy <= 0) { super.dispatchDraw(c); return; }
            int w = getWidth(), hh = getHeight();
            int off = Math.min(Math.max(0, cut), sy);      // растёт вместе с прокруткой, без скачка в начале
            // основная часть рисуется как обычно, без верхней полосы
            c.save();
            c.clipRect(0, sy + off + fade, w, sy + hh);
            super.dispatchDraw(c);
            c.restore();
            // плавное затухание сверху: отдельный небольшой слой только под саму полосу (дешевле, чем слой на весь список)
            int sc = c.saveLayer(0, sy + off, w, sy + off + fade, null);
            c.clipRect(0, sy + off, w, sy + off + fade);
            super.dispatchDraw(c);
            c.save();
            c.translate(0, sy + off);
            fp.setAlpha(Math.round(255 * Math.min(1f, sy / (float) fade)));
            c.drawRect(0, 0, w, fade, fp);
            c.restore();
            c.restoreToCount(sc);
        }
    }

    /** Стрелка у края матовой панели «бесконечной ленты»: за этим краем есть ещё приложения. */
    static class StripArrow extends View {
        private final boolean right;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path path = new android.graphics.Path();
        StripArrow(Context c, boolean right) {
            super(c);
            this.right = right;
            setFocusable(false);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
        }
        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), hh = getHeight(), x0 = right ? w * 0.28f : w * 0.72f, x1 = right ? w * 0.72f : w * 0.28f;
            path.reset();
            path.moveTo(x0, hh / 2f - w * 0.44f);
            path.lineTo(x1, hh / 2f);
            path.lineTo(x0, hh / 2f + w * 0.44f);
            p.setStrokeWidth(w * 0.22f + 3f);
            p.setColor(0x55000000);
            c.drawPath(path, p);
            p.setStrokeWidth(w * 0.22f);
            p.setColor(0xF0FFFFFF);
            c.drawPath(path, p);
        }
    }

    /** Матовая панель за сеткой приложений (как «dock» в tvOS). */
    static class FrostPanel extends View {
        float radius = 40;
        FrostPanel(Context c) { super(c); setFocusable(false); }
        @Override protected void onDraw(Canvas c) {
            Frost.draw(this, c, getWidth(), getHeight(), radius);
        }
    }
    private final GlassView[] setTiles = new GlassView[SET_COUNT];
    private OutlineText clock, dateTv, shelfTitle, appsHdr, setHdr;

    private List<AppRepo.AppItem> all = new ArrayList<>(), visible = new ArrayList<>();
    private final List<AppTile> tiles = new ArrayList<>();
    private final Map<View, RectF> slots = new HashMap<>();
    private final Handler h = new Handler(Looper.getMainLooper());

    private boolean moving;
    private int pendingFocus = -1;
    private String deletePkg;           // приложение, для которого открыт системный диалог удаления
    private int deleteIdx;              // его место в сетке: после удаления выбор переходит на соседнее приложение
    private long deleteAt;
    private AppTile movingTile;
    private GlassView movingButton;
    private List<GlassView> movingButtons;
    private boolean movingTop;
    private int moveExitKey;
    private boolean vpn, eth, wifi;
    private boolean noInet;                 // сеть подключена, но интернета нет (показываем перечёркнутый значок)
    private long badSince;                  // с какого момента система считает интернет недоступным (0 — доступен)
    private Weather.Data wd;
    private String sig = "";
    private Dialog dialog;
    private ConnectivityManager.NetworkCallback netCb;
    private boolean resumed;

    // ------------------------------------------------------------ плитка приложения
    static class AppTile extends GlassView {
        final AppRepo.AppItem item;
        final int fallback;
        boolean square;             // квадратный значок вместо баннера
        boolean round;              // круглая плитка (тот же квадратный значок, обрезанный по кругу)
        int lane;                   // номер ленты (категории)
        int iconH;                  // если задано, картинка занимает только верхние iconH пикселей (под ней — подпись, как в «Все приложения» сеткой)

        AppTile(Context c, AppRepo.AppItem it, int fallback) {
            super(c);
            item = it;
            this.fallback = fallback;
            floating = true;
        }

        /** Плитка увеличивается как в tvOS, без ограничения для крупных; при перемещении — крупнее обычного. */
        @Override float liquidScale() { return Math.max(focusScale, LiquidGlass.SCALE); }

        @Override boolean appTile() { return true; }

        NameTag tag;                    // название под плиткой: отдельный вид (плитка не рисует за своими границами), едет и гаснет вместе с ней

        @Override public void setTranslationX(float v) { super.setTranslationX(v); if (tag != null) tag.setTranslationX(v); }
        @Override public void setTranslationY(float v) { super.setTranslationY(v); if (tag != null) tag.setTranslationY(v); }
        @Override public void setAlpha(float v) { super.setAlpha(v); if (tag != null) tag.setAlpha(v); }

        @Override protected void drawContent(Canvas c) {
            int w = getWidth(), hh = iconH > 0 ? iconH : getHeight();
            if (item.kids != null) { drawFolder(c, w, hh); return; }
            drawItem(c, item, w, hh);
        }

        /** Папка: тёмная подложка и сетка 2×2 из первых четырёх приложений, плитки той же формы, что и снаружи. */
        private void drawFolder(Canvas c, int w, int hh) {
            p.setStyle(Paint.Style.FILL);
            p.setShader(null);
            squareDst.set(0, 0, w, hh);
            if (Backdrop.capturing) {        // снимок под меню уменьшен в разы и размыт: значки внутри папки на нём всё равно не различить, а рисовать их дорого
                p.setColor(0x33FFFFFF);
                c.drawRect(squareDst, p);
                return;
            }
            Frost.draw(this, c, w, hh, radius);         // подложка — лёгкое матовое стекло: фон просвечивает с небольшим размытием
            float m = Math.min(w, hh) * (round ? 0.17f : 0.08f), g = Math.min(w, hh) * 0.048f;      // в круге значки дальше от края
            float cw = (w - 2 * m - g) / 2f, ch = (hh - 2 * m - g) / 2f, rr = Math.min(cw, ch) * (round ? 0.5f : 0.16f);
            int n = Math.min(4, item.kids.size());
            for (int i = n; i < 4; i++) {       // свободные места — едва заметные пустые ячейки
                float x = m + (i % 2) * (cw + g), y = m + (i / 2) * (ch + g);
                p.setColor(0x14FFFFFF);
                squareDst.set(x, y, x + cw, y + ch);
                c.drawRoundRect(squareDst, rr, rr, p);
            }
            for (int i = 0; i < n; i++) {
                float x = m + (i % 2) * (cw + g), y = m + (i / 2) * (ch + g);
                c.save();
                squareClip.rewind();
                squareDst.set(x, y, x + cw, y + ch);
                squareClip.addRoundRect(squareDst, rr, rr, android.graphics.Path.Direction.CW);
                c.clipPath(squareClip);
                c.translate(x, y);
                drawItem(c, item.kids.get(i), Math.round(cw), Math.round(ch));
                c.restore();
            }
        }

        private final android.graphics.Path squareClip = new android.graphics.Path();

        private void drawItem(Canvas c, AppRepo.AppItem item, int w, int hh) {
            android.graphics.Bitmap own = square ? item.ownSquare : item.ownBanner;
            if (own != null) {
                float sc = Math.max(w / (float) own.getWidth(), hh / (float) own.getHeight());
                float dw = own.getWidth() * sc, dh = own.getHeight() * sc;
                p.setStyle(Paint.Style.FILL);
                p.setShader(null);
                p.setColor(0xFF000000);
                p.setFilterBitmap(true);
                squareDst.set((w - dw) / 2, (hh - dh) / 2, (w + dw) / 2, (hh + dh) / 2);
                c.drawBitmap(own, null, squareDst, p);
                return;
            }
            if (square && item.icon != null) {
                drawSquare(c, item, w);
                return;
            }
            if (item.banner != null) {
                cover(c, item.banner, w, hh);
                return;
            }
            if (item.icon != null) drawIconCard(c, item, w, hh);
        }

        /** Квадратная плитка: картинка готовится один раз под размер плитки (см. SquareIcon). */
        private void drawSquare(Canvas c, AppRepo.AppItem item, int side) {
            int n = Math.max(96, Math.min(384, side));
            if (item.square == null || item.square.getWidth() < n) {      // картинка крупнее нужной годится: папка и стол делят её и не переделывают друг за другом
                try { item.square = SquareIcon.render(item.icon, n); } catch (Throwable t) { return; }
            }
            p.setStyle(Paint.Style.FILL);
            p.setShader(null);
            p.setColor(0xFF000000);
            p.setFilterBitmap(true);
            squareDst.set(0, 0, side, side);
            c.drawBitmap(item.square, null, squareDst, p);
        }

        private final RectF squareDst = new RectF();

        /** Мобильная иконка без баннера: фон иконки растягивается на всю карточку, значок — по центру. */
        private void drawIconCard(Canvas c, AppRepo.AppItem item, int w, int hh) {
            android.graphics.drawable.Drawable ic = item.icon;
            if (item.color == 0) item.color = ColorUtil.dominant(ic, fallback);
            p.setStyle(Paint.Style.FILL);
            p.setShader(null);
            if (android.os.Build.VERSION.SDK_INT >= 26 && ic instanceof android.graphics.drawable.AdaptiveIconDrawable) {
                android.graphics.drawable.AdaptiveIconDrawable ad = (android.graphics.drawable.AdaptiveIconDrawable) ic;
                android.graphics.drawable.Drawable back = ad.getBackground(), fore = ad.getForeground();
                int side = Math.max(w, hh);
                if (back != null) {
                    back.setBounds((w - side) / 2, (hh - side) / 2, (w + side) / 2, (hh + side) / 2);
                    back.draw(c);
                } else {
                    p.setColor(item.color | 0xFF000000);
                    c.drawRect(0, 0, w, hh, p);
                }
                if (fore != null) {
                    int fs = (int) (hh * 1.25f);
                    fore.setBounds((w - fs) / 2, (hh - fs) / 2 - (int) (hh * 0.04f), (w + fs) / 2, (hh + fs) / 2 - (int) (hh * 0.04f));
                    fore.draw(c);
                }
            } else {
                p.setColor(0xFF000000);     // кисть общая с рамкой/бликами: без этого градиент рисовался с их прозрачностью и плитка «выцветала» после первого фокуса
                p.setShader(new android.graphics.LinearGradient(0, 0, 0, hh, ColorUtil.darker(item.color, 1f), ColorUtil.darker(item.color, 0.55f), android.graphics.Shader.TileMode.CLAMP));
                c.drawRect(0, 0, w, hh, p);
                p.setShader(null);
                int sz = (int) (hh * 0.7f);
                ic.setBounds((w - sz) / 2, (hh - sz) / 2 - (int) (hh * 0.04f), (w + sz) / 2, (hh + sz) / 2 - (int) (hh * 0.04f));
                ic.draw(c);
            }
        }

        private void cover(Canvas c, android.graphics.drawable.Drawable d, int w, int hh) {
            int iw = d.getIntrinsicWidth(), ih = d.getIntrinsicHeight();
            if (iw <= 0 || ih <= 0) { iw = w; ih = hh; }
            float sc = Math.max(w / (float) iw, hh / (float) ih);
            c.save();
            c.translate((w - iw * sc) / 2f, (hh - ih * sc) / 2f);
            c.scale(sc, sc);
            d.setBounds(0, 0, iw, ih);
            d.draw(c);
            c.restore();
        }
    }

    /** Название приложения под плиткой. */
    static final class NameTag extends View {
        private final android.graphics.Paint np = new android.graphics.Paint(Paint.ANTI_ALIAS_FLAG);
        private final String full;
        private final float s0, tileH, k;
        private String shown;           // с многоточием по ширине: считается один раз, а не на каждом кадре движения
        private int shownW = -1;
        NameTag(Context c, String label, float s0, float tileH, float k) {
            super(c);
            full = label == null ? "" : label;
            this.s0 = s0;
            this.tileH = tileH;
            this.k = k;
            np.setTypeface(GlassView.REG);
            np.setTextAlign(Paint.Align.CENTER);
            np.setTextSize(27 * s0 * UI.fs * k);
            np.setColor(0xF2FFFFFF);
            setFocusable(false);
        }
        /** Полупрозрачность без отдельного слоя на каждую подпись: иначе движение ленты тормозит. */
        @Override public boolean hasOverlappingRendering() { return false; }
        @Override protected void onDraw(Canvas c) {
            int w = getWidth();
            if (shownW != w) {
                shownW = w;
                shown = android.text.TextUtils.ellipsize(full, new android.text.TextPaint(np), w, android.text.TextUtils.TruncateAt.END).toString();
            }
            float top = Math.min(tileH * 0.075f + 8 * s0, 16 * s0);
            c.drawText(shown, w / 2f, top + np.getTextSize() * 0.8f, np);
        }
    }

    // ------------------------------------------------------------ жизненный цикл
    /** Открыли по значку (из другого лаунчера или из настроек системы), а не как домашний экран. */
    private static boolean openedByIcon(Intent i) {
        return i != null && Intent.ACTION_MAIN.equals(i.getAction()) && !i.hasCategory(Intent.CATEGORY_HOME)
                && (i.hasCategory(Intent.CATEGORY_LEANBACK_LAUNCHER) || i.hasCategory(Intent.CATEGORY_LAUNCHER));
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        self = this;
        // На Android 9 и ниже такой запуск возвращается в этот же (singleTask) экран, пока интерфейса ещё нет, поэтому там открываемся как есть
        if (android.os.Build.VERSION.SDK_INT >= 29 && b == null && openedByIcon(getIntent())) {
            // такая задача осталась бы в «недавних»: сразу открываемся заново как домашний экран, а эту закрываем, ничего не строя
            try {
                Wake.startAsHome(this, 0);
                finish();
                overridePendingTransition(0, 0);
                return;
            } catch (Throwable ignored) {}
        }
        prefs = new Prefs(this);
        // видеофон не на экране (настройки сброшены, выбран другой тип), а файл или источник остались: убираем, чтобы не всплыли
        if (prefs.bgShown() != 2 && !AerialCatalog.pending) SoftVideo.forget(this);
        saverNow = getIntent().getBooleanExtra(EXTRA_SAVER_NOW, false);
        L.init(this);
        langV = L.version;
        fsBuilt = UI.fs;
        tkBuilt = prefs.titleK();
        shapeBuilt = prefs.tileShape();
        ck = prefs.clockK();
        topK = prefs.topK();
        Icons.init(this);
        android.util.DisplayMetrics m = getResources().getDisplayMetrics();
        W = m.widthPixels;
        H = m.heightPixels;
        screenChanged();        // запоминаем реальный размер экрана
        s = UI.scale(this);
        mx = 96 * s;
        gap = 24 * s;
        geom();             // верх списка (vy) и отступ до нижних кнопок зависят от того, показаны ли название и подписи категорий

        // пока список приложений не прочитан, макет ещё не соответствует настройкам (виден лишний нижний ряд, фокус не там):
        // рисуется только фон, весь интерфейс появляется разом, уже готовым
        root = new FrameLayout(this) {
            @Override protected boolean drawChild(android.graphics.Canvas c, View child, long time) {
                if (saver.covering != null) return child == saver.covering && super.drawChild(c, child, time);      // под заставкой ничего не рисуется
                return (ready || child == video || child == bg) && super.drawChild(c, child, time);
            }
        };
        video = new VideoBg(this);
        video.setVisibility(View.GONE);
        root.addView(video, new FrameLayout.LayoutParams(-1, -1));
        bg = new BgView(this, prefs.bgColor());
        bg.setLive(video);
        video.onInstalled = () -> bg.reloadBackdrop();       // автосмена видео: подложка меню и папок берёт цвета нового ролика сразу
        video.onDead = () -> { video.stop(); video.setVisibility(View.GONE); bg.setMode(Prefs.BG_SOLID); };      // ролик не читается: вместо чёрного экрана сплошной цвет
        Frost.bg = bg;
        root.addView(bg, new FrameLayout.LayoutParams(-1, -1));
        saver = new Saver(this, root, new Saver.Host() {
            @Override public void starting() { liquid.hold(true); saverSeen = true; }      // стеклянная пластина лежит поверх окна и перекрыла бы заставку
            @Override public void covered() {
                // поверхность прямого вывода не прячется: на ней остаётся последний кадр, и после заставки ролик идёт с того же места.
                // Видео заставки лежит выше неё (VideoBg.overlay)
                MainActivity.this.video.suspend();
            }
            @Override public void restore() {
                liquid.hold(false);
                if (saverSeen) {        // сразу после заставки фон не меняется, даже если срок вышел или следующий ролик уже скачан
                    saverSeen = false;
                    wpCalmUntil = android.os.SystemClock.uptimeMillis() + AFTER_SAVER_MS;
                    MainActivity.this.video.holdChange(AFTER_SAVER_MS);
                }
                applyBackground();
            }
            @Override public boolean blocked() { return saverBlocked(); }
            @Override public void closeMenus() { GlassDialog.closeAll(MainActivity.this); }
            @Override public void hold() { MainActivity.this.video.pause(); }
        }, false);
        hlTop = new HighlightView(this);
        hlGrid = new HighlightView(this);
        hlTopR = new HighlightView(this);
        hlGridR = new HighlightView(this);
        hlTopR.over = true;
        hlGridR.over = true;
        root.addView(hlTop, new FrameLayout.LayoutParams(-1, -1));      // рамка фокуса лежит под кнопками

        content = new FrameLayout(this) {
            @Override protected boolean drawChild(android.graphics.Canvas c, View child, long time) {
                // плитки ленты и их подсветка не выходят за матовую панель; плитка у края к тому же быстро гаснет (см. stripFade), так что срез не виден
                // подсветка hlGrid общая с нижними кнопками: в слой ленты она попадает, только когда фокус на плитке
                if (stripClip && (child instanceof AppTile || child instanceof NameTag || ((child == hlGrid || child == hlGridR) && getCurrentFocus() instanceof AppTile))) {
                    // вся лента рисуется в ОДИН слой, и на краях панели он растворяется градиентом (слой на каждую плитку был бы слишком тяжёл)
                    int ln = child instanceof AppTile ? ((AppTile) child).lane : child instanceof NameTag ? 0 : activeLane;
                    if (stripLayer >= 0 && layerLane != ln) closeStripLayer(c);       // у каждой ленты свой слой и своя маска краёв
                    if (stripLayer < 0) {
                        stripLayer = c.save();
                        c.clipPath(stripShape);         // углы панели скруглены: плитка не должна выступать за них
                        layerLane = ln;
                        c.saveLayer(stripL, bandT(ln), stripR, bandB(ln), null);
                    }
                    return super.drawChild(c, child, time);
                }
                closeStripLayer(c);
                return super.drawChild(c, child, time);
            }
            private int stripLayer = -1;
            private void closeStripLayer(android.graphics.Canvas c) {
                if (stripLayer < 0) return;
                if (layerLane < laneMask.length) c.drawRect(stripL, bandT(layerLane), stripR, bandB(layerLane), laneMask[layerLane]);
                c.restoreToCount(stripLayer);
                stripLayer = -1;
            }
            @Override protected void dispatchDraw(android.graphics.Canvas c) {
                super.dispatchDraw(c);
                closeStripLayer(c);
            }
        };
        content.setClipChildren(false);
        // прозрачность плиток ленты пересчитывается перед каждым кадром: конец анимации переезда мог бы оставить плитку полупрозрачной
        content.getViewTreeObserver().addOnPreDrawListener(() -> { if (stripClip) fadeStrip(); return true; });
        frost = new FrostPanel(this);
        frost.setVisibility(View.INVISIBLE);       // до размещения плиток панель была бы крошечным «пузырьком» у левого края
        content.addView(frost, new FrameLayout.LayoutParams(10, 10));
        content.addView(hlGrid, new FrameLayout.LayoutParams(-1, -1));
        content.addView(hlGridR, new FrameLayout.LayoutParams(-1, -1));
        arrowL = new StripArrow(this, false);
        arrowR = new StripArrow(this, true);
        arrowL.setVisibility(View.GONE);
        arrowR.setVisibility(View.GONE);
        content.addView(arrowL, new FrameLayout.LayoutParams(10, 10));
        content.addView(arrowR, new FrameLayout.LayoutParams(10, 10));
        arrLs.add(arrowL);
        arrRs.add(arrowR);
        sv = new FadeScroll(this, Math.round(56 * s));    // при прокрутке верх списка плавно гаснет, а не обрезается по линии
        sv.setVerticalScrollBarEnabled(false);
        sv.setClipChildren(false);
        sv.setClipToPadding(false);
        sv.setFocusable(false);
        sv.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        sv.addView(content, new ViewGroup.LayoutParams(-1, H));
        sv.setOnScrollChangeListener((v, x, y, ox, oy) -> { invalidateFrost(); fadeNotice(); });

        computeGrid();
        buildTop();
        buildTexts();
        buildPanel();
        place(sv, 0, vy, W, H - vy);
        root.addView(hlTopR, new FrameLayout.LayoutParams(-1, -1));      // кольцо верхних кнопок — поверх них
        setContentView(root);
        root.getViewTreeObserver().addOnPreDrawListener(() -> {
            // Focus can survive a hidden overlay without another onFocusChange callback.
            View focus = getCurrentFocus();
            if (ready && hasWindowFocus() && !UI.tvos && focus instanceof GlassView
                    && (focus.getParent() == root || focus.getParent() == content)) {
                boolean grid = focus.getParent() == content;
                HighlightView wanted = ((GlassView) focus).solidFocus ? (grid ? hlGrid : hlTop) : (grid ? hlGridR : hlTopR);
                if (wanted.getVisibility() != View.VISIBLE || framed != focus) moveHighlight(focus);
            }
            // Нажали мышью или пальцем: система снимает выделение со всех кнопок, а рамка и белая таблетка оставались на месте —
            // кнопка выглядела белой с белым текстом или «залипшей» нажатой. Без выделения подсветки быть не должно.
            if (focus == null) for (HighlightView hv : hls()) if (hv.getVisibility() == View.VISIBLE) hv.hide();
            return true;
        });
        liquid = LiquidGlass.watch(getWindow());
        liquid.hold(true);
        // реальная высота окна может быть меньше экрана (системные панели): прокрутка должна доходить до конца
        root.addOnLayoutChangeListener((v, l, t, r, bt, ol, ot, or, ob) -> {
            if (!recreating && (r - l != or - ol || bt - t != ob - ot) && ol != or && screenChanged()) { recreating = true; recreate(); return; }
            if (bt - t != laidH && !tiles.isEmpty()) root.post(this::layoutContent);      // высота окна стала другой — отступы считаются заново
            int want = Math.round((bt - t) - vy - pinOff);
            ViewGroup.LayoutParams lp = sv.getLayoutParams();
            if (want > 0 && lp.height != want) { lp.height = want; sv.setLayoutParams(lp); }
        });

        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_PACKAGE_ADDED);
        f.addAction(Intent.ACTION_PACKAGE_REMOVED);
        f.addAction(Intent.ACTION_PACKAGE_REPLACED);
        f.addAction(Intent.ACTION_PACKAGE_CHANGED);
        f.addDataScheme("package");
        registerReceiver(pkgReceiver, f);
        registerReceiver(screenOnRx, new IntentFilter(Intent.ACTION_SCREEN_ON));
        try {       // рабочий стол не должен падать из-за прошивки, которая не даёт подписаться: без этого «Домой» работает по-старому
            IntentFilter home = new IntentFilter(Intent.ACTION_CLOSE_SYSTEM_DIALOGS);
            if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(homeKeyRx, home, Context.RECEIVER_NOT_EXPORTED);
            else registerReceiver(homeKeyRx, home);
        } catch (Throwable ignored) {}

        applyPrefs();
        loadApps();
        h.postDelayed(reveal, 8000);        // страховка: если список прочитать не удалось, экран не останется пустым
        if (b == null) maybeAutostartApp();
    }

    private boolean ready;          // интерфейс собран по настройкам и может быть показан

    private final Runnable reveal = new Runnable() {
        @Override public void run() {
            if (ready) return;
            ready = true;
            liquid.hold(false);
            root.invalidate();
            View f = getCurrentFocus();
            if (!(f instanceof GlassView)) return;
            for (HighlightView hv : hls()) hv.hide();       // рамка сразу встаёт на место, а не «едет» от прежней кнопки
            liquid.reset();
            moveHighlight(f);
            ensureVisible(f);
        }
    };

    /**
     * Запускает выбранное в настройках приложение (или переключает на выбранный вход), когда устройство только что включили.
     * Срабатывает один раз за загрузку: если лаунчер потом выгрузился из памяти и стартовал заново, повторно ничего не открывается.
     */
    private void maybeAutostartApp() {
        final String pkg = prefs.autoApp(), input = prefs.autoInput();
        final boolean homeBack = pkg.isEmpty() && input.isEmpty() && prefs.bootHome() && prefs.homeRepeat() > 0;
        if (pkg.isEmpty() && input.isEmpty() && !homeBack) return;
        long up = android.os.SystemClock.elapsedRealtime();
        if (up > 5 * 60 * 1000L) return;            // включили давно — это уже не старт устройства
        int boots = -1;
        try { boots = Settings.Global.getInt(getContentResolver(), "boot_count", -1); } catch (Throwable ignored) {}
        String id = boots != -1 ? "b" + boots : "t" + (System.currentTimeMillis() - up) / 60000L;     // номер загрузки, а если его нет — время старта системы
        if (id.equals(prefs.autoBootDone())) return;
        prefs.setAutoBootDone(id);                  // отмечаем до запуска, чтобы сбой приложения не вызвал повтор
        if (homeBack) Wake.returnHomeAtBoot(this);
        else if (!input.isEmpty()) h.postDelayed(() -> Wake.openInputAtBoot(this, input), 1500);     // службе входов при загрузке нужно чуть больше времени
        else h.postDelayed(() -> Wake.openAuto(this, pkg), 800);
    }

    // ---- выход из сна: возврат на главный экран, по желанию — приложение автозапуска ----
    private final BroadcastReceiver screenOnRx = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { Wake.wake(c); }
    };

    // Система сообщает о нажатии «Домой» раньше, чем присылает рабочему столу его Intent: на части ТВ тот запаздывает на секунду
    private final BroadcastReceiver homeKeyRx = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (onScreen == MainActivity.this && "homekey".equals(i.getStringExtra("reason"))) homeAtOnce();
        }
    };

    static boolean focused() { MainActivity m = onScreen; return m != null && m.hasWindowFocus(); }

    /** «Домой», пока рабочий стол уже на экране: отрабатывается на месте, так же быстро, как «Назад». false — стола на экране нет. */
    static boolean homeIfShown() {
        MainActivity m = onScreen;
        if (m == null) return false;
        m.homeAtOnce();
        return true;
    }

    // После «Домой» человек повёл выбор стрелками: запоздавшее повторное «Домой» (служба и система шлют его с разницей до пары секунд)
    // не должно возвращать выбор обратно на плитку приложения
    private long homeAt = -10000;
    private boolean movedSinceHome;

    private boolean lateHomeEcho(long now) { return movedSinceHome && now - homeAt < 2500; }

    private void homeAtOnce() {
        long now = android.os.SystemClock.elapsedRealtime();
        if (lateHomeEcho(now)) return;
        // о том же нажатии уже сообщили (служба и система) или Intent успел раньше
        if (now - earlyHome < 300 || now - lastHome < 1000) return;
        earlyHome = now;
        homePressed();
    }

    @Override protected void onStop() {
        super.onStop();
        folderUp = false;
        if (video != null) video.pause();       // поверх папки открыли приложение: видео больше не нужно
        earlyHome = -10000;     // стол ушёл с экрана: следующий Intent «Домой» — уже новое нажатие
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        if (self == this) self = null;
        if (bluetooth != null) bluetooth.stop();
        if (bluetooth != null) bluetooth.closePanel();
        try { unregisterReceiver(homeKeyRx); } catch (Throwable ignored) {}
        try { unregisterReceiver(pkgReceiver); } catch (Throwable ignored) {}
        try { unregisterReceiver(screenOnRx); } catch (Throwable ignored) {}
    }

    @Override public void onConfigurationChanged(android.content.res.Configuration cfg) {
        super.onConfigurationChanged(cfg);
        L.init(this);           // язык системы сменился, а в лаунчере выбрано «Авто»
        if (!resumed && !systemLocale().equals(namesLocale)) staleNames = true;
        if (L.version != langV || screenChanged()) recreate();
    }

    /** Разрешение экрана (или плотность) изменилось, пока лаунчер жив: масштаб считается один раз при создании, поэтому экран строится заново. */
    private boolean screenChanged() {
        android.util.DisplayMetrics m = getResources().getDisplayMetrics();
        android.util.DisplayMetrics r = new android.util.DisplayMetrics();
        try { getWindowManager().getDefaultDisplay().getRealMetrics(r); } catch (Throwable t) { r = m; }
        if (rw == 0) { rw = r.widthPixels; rh = r.heightPixels; }
        return m.widthPixels != W || m.heightPixels != H || r.widthPixels != rw || r.heightPixels != rh;
    }

    @Override protected void onResume() {
        super.onResume();
        Wake.cancelRepeat();     // вернулись в лаунчер: повторное переключение на вход уже не нужно
        L.init(this);
        if (L.version != langV || screenChanged() || fsBuilt != UI.fs || tkBuilt != prefs.titleK() || shapeBuilt != prefs.tileShape() || ck != prefs.clockK() || topK != prefs.topK()) { recreate(); return; }      // сменили язык, размер шрифта, форму плиток или разрешение — экран строится заново
        resumed = true;
        resumeAt = android.os.SystemClock.uptimeMillis();
        wakeArrows();
        if (wpPending) {            // новая картинка ждала, пока была открыта папка или другое окно: показываем через секунду, плавно
            bg.holdImage = true;
            h.removeCallbacks(wpShow);
            h.postDelayed(wpShow, 1000);
        }
        folderUp = false;
        onScreen = this;
        // приёмник заряда Bluetooth живёт только при включённом значке Bluetooth (и выданном разрешении); у тех, кто значок скрыл, его нет
        BluetoothBattery.sync(this, prefs.showBluetoothBtn()
                && (android.os.Build.VERSION.SDK_INT < 31 || checkSelfPermission("android.permission.BLUETOOTH_CONNECT") == android.content.pm.PackageManager.PERMISSION_GRANTED));
        if (saver != null && hasWindowFocus()) saver.arm();
        h.removeCallbacks(forgetReturn);        // стол снова на экране: запомненное приложение скоро забывается
        if (returnPkg != null) h.postDelayed(forgetReturn, FORGET_MS);
        Frost.bg = bg;      // другие экраны подменяют его своим фоном
        if (!sigOf().equals(sig)) {
            applyPrefs();
            if (!all.isEmpty()) applyApps();
        }
        // приложению задали своё имя во «Всех приложениях» или сменили язык системы. Пока лаунчер был не на экране, система
        // могла отдать названия ещё на прежнем языке, поэтому после возврата они читаются заново
        if (namesBuilt != null && (staleNames || !namesBuilt.equals(prefs.appNamesRaw()) || iconsBuilt != AppIcons.version || !systemLocale().equals(namesLocale))) loadApps();
        // Системное подтверждение сопряжения/разрешения закрылось над нашим меню.
        // Фон и сетка уже готовы: не перезагружаем их и не сбрасываем подсветку.
        if (bluetooth != null && bluetooth.panelShown()) {
            if (prefs.bgShown() == 2) video.play();
            h.removeCallbacks(tick); h.post(tick);
            bluetooth.resumePanel(); updateBluetooth();
            startNetPoll(); registerNet(); scheduleWallpaper();
            return;
        }
        applyBackground();
        bg.syncLook();
        h.removeCallbacks(tick);        // onPause останавливает часы, а onStart после короткой паузы не вызывается — запускаем их здесь
        h.post(tick);
        layoutTop();
        updateNotice();
        // всё тяжёлое (сеть, разбор погоды) — уже после первого кадра, чтобы рабочий стол появлялся мгновенно
        h.removeCallbacks(lateResume);
        h.postDelayed(lateResume, 80);
        // после возврата из другого экрана подсветка могла остаться на старом месте — ставим её заново без анимации
        h.post(() -> {
            invalidateFrost();
            View f = getCurrentFocus();
            if (!(f instanceof GlassView)) return;
            for (HighlightView hv : hls()) hv.hide();
            liquid.reset();
            moveHighlight(f);
            ensureVisible(f);
        });
    }

    // ---- автосмена обоев ----
    // Ничего не крутится в фоне: пока рабочий стол на экране, ставится ОДИН отложенный вызов на остаток интервала,
    // а при уходе с экрана он снимается. Если срок вышел, пока лаунчер был закрыт, обои меняются при возврате на рабочий стол.
    private final Runnable wpTick = new Runnable() {
        @Override public void run() { rotateWallpaper(); }
    };

    private void scheduleWallpaper() {
        h.removeCallbacks(wpTick);
        if (!resumed || !prefs.wpTimed() || prefs.bgHeld()) return;   // ждём выбора видео: фон не трогаем; онлайн-видео меняются по окончании ролика, а не по таймеру
        long every = prefs.wpIntervalMs();
        long left = prefs.wpLast() + every - System.currentTimeMillis();
        if (left <= 0 || left > every) rotateWallpaper();     // срок вышел (или часы переведены назад)
        else h.postDelayed(wpTick, left);
    }

    private boolean wpBusy;
    private static final long AFTER_SAVER_MS = 60000;
    private boolean saverSeen;
    private long wpCalmUntil;

    private void rotateWallpaper() {
        if (wpBusy || !resumed) return;
        // обои меняются только пока лаунчер на экране и в фокусе (не закрыт меню или другим окном); иначе чуть позже проверяем снова
        if (!hasWindowFocus() || wpHold()) {
            h.removeCallbacks(wpTick);
            h.postDelayed(wpTick, 3000);
            return;
        }
        wpBusy = true;
        Weather.IO.execute(() -> {
            final boolean changed = Bg.wpNext(this, prefs);
            runOnUiThread(() -> {
                wpBusy = false;
                if (changed) wpShow.run();
                scheduleWallpaper();
            });
        });
    }

    private boolean bluetoothOpen() { return bluetooth != null && bluetooth.panelShown(); }

    private long resumeAt;
    private boolean wpPending;          // обои уже сменились в файле, но на экране ещё прежние

    /** Менять обои на экране нельзя: открыто меню, папка или Bluetooth, либо они закрылись меньше секунды назад. */
    private boolean wpHold() {
        if (saver.view != null || android.os.SystemClock.uptimeMillis() < wpCalmUntil) return true;       // под заставкой и сразу после неё
        if (!resumed || folderUp || FolderActivity.isOpen() || GlassDialog.anyOpen() || (dialog != null && dialog.isShowing()) || bluetoothOpen()) return true;
        long quiet = Math.max(GlassDialog.closedAt, resumeAt);
        return android.os.SystemClock.uptimeMillis() - quiet < 1000;
    }

    /** Новая картинка проявляется плавно поверх прежней; если Bluetooth-меню открыли, пока она готовилась, — после него. */
    private final Runnable wpShow = new Runnable() {
        @Override public void run() {
            h.removeCallbacks(this);
            if (wpHold()) {            // не трогаем обои, пока открыто окно; плавную смену покажем после него
                wpPending = true;
                bg.holdImage = true;
                if (resumed) h.postDelayed(this, 500);       // без экрана никто не опрашивает: onResume запустит заново
                return;
            }
            wpPending = false;
            bg.holdImage = false;
            bg.fadeNext();
            applyBackground();
        }
    };

    private final Runnable lateResume = new Runnable() {
        @Override public void run() {
            scheduleWallpaper();
            if (bluetooth != null) bluetooth.resumePanel();
            updateBluetooth();
            updateNet();
            startNetPoll();
            registerNet();
            Weather.IO.execute(() -> {
                final Weather.Data d = Weather.load(prefs);
                runOnUiThread(() -> {
                    if (d != null || wd == null) wd = d;
                    weatherPill.invalidate();
                    fitWeather();
                    maybeRefreshWeather();
                });
            });
        }
    };

    @Override protected void onPause() {
        super.onPause();
        resumed = false;        // до уборки заставки: иначе она запустила бы фоновое видео
        final boolean keepVideo = folderUp;
        saver.stop();
        if (movingButton != null) endMove();
        cancelOk();
        if (bluetooth != null) bluetooth.stop();
        resumed = false;
        if (onScreen == this) onScreen = null;
        if (!keepVideo) video.pause();
        h.removeCallbacks(netPoll);
        h.removeCallbacks(lateResume);
        h.removeCallbacks(wpTick);
        h.removeCallbacks(tick);
        h.removeCallbacks(forgetReturn);
        unregisterNet();
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (i.getBooleanExtra(EXTRA_SAVER_NOW, false)) {      // просьба показать заставку (SaverNowActivity), а не нажатие «Домой»
            saverNow = true;
            if (root != null && saver != null && resumed && hasWindowFocus()) { saverNow = false; saver.show(); }
            return;         // иначе заставка покажется, как только рабочий стол окажется на экране (onWindowFocusChanged)
        }
        // перезапуск «как домашний экран» (см. onCreate) прошивка вернула в этот же, уже закрываемый экран: открываем новый напрямую
        if (root == null) {
            startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
            return;
        }
        // одно нажатие Home на некоторых ТВ приходит дважды (от службы и от системы) — повтор в течение 2 секунд не обрабатываем,
        // иначе выбор плитки, сделанный сразу после Home, сбрасывался бы обратно на первую
        long now = android.os.SystemClock.elapsedRealtime();
        // это нажатие уже отработано на месте (см. homeAtOnce): Intent только догоняет его
        if (now - earlyHome < 2000) return;
        if (now - lastHome < 1000) return;
        if (lateHomeEcho(now)) return;
        lastHome = now;
        homePressed();
    }

    private void homePressed() {
        if (saver.hide(true)) { saver.arm(); return; }      // «Домой» только убирает заставку
        homeAt = android.os.SystemClock.elapsedRealtime();
        movedSinceHome = false;
        // нажатие Home: закрыть всё лишнее и вернуться на плитку приложения, из которого вышли; на самом столе — к первой
        if (bluetooth != null) bluetooth.closePanel();
        FolderActivity.closeOpen();      // «Домой» закрывает открытую папку
        if (dialog != null && dialog.isShowing()) dialog.dismiss();
        if (moving) endMove();
        AppTile back = null;
        for (AppTile t : tiles) if (t.item.pkg.equals(returnPkg)) back = t;
        if (back == null) goFirst();      // открывали не с плитки (в том числе из «Всех приложений») или плитки уже нет
        else {
            selectTile(back);
            ensureVisible(back);
        }
    }

    // приложение, открытое плиткой с рабочего стола: пока лаунчер скрыт, оно помнится, чтобы «Домой» вернул выбор на ту же плитку.
    // Из «Всех приложений» (другой экран) запуск сюда не записывается.
    private String returnPkg;
    private final Runnable forgetReturn = () -> returnPkg = null;
    private static final long FORGET_MS = 1500;      // столько после возврата ждём запоздавшее «Домой» (на части ТВ оно приходит дважды)

    /** Выбор и прокрутка возвращаются к первой плитке (Home и Back). */
    private void goFirst() {
        sv.scrollTo(0, 0);
        selectTile(tiles.isEmpty() ? null : tiles.get(0));
    }

    private void selectTile(AppTile tile) {
        for (AppTile t : tiles) { t.animate().cancel(); t.setScaleX(1f); t.setScaleY(1f); }
        for (HighlightView hv : hls()) hv.hide();
        if (tile == null) return;
        tile.requestFocus();
        // если плитка уже была в фокусе, requestFocus ничего не делает — возвращаем ей масштаб выбранной
        // (раньше она «поджималась» до обычного размера)
        if (tile.isFocused()) tile.applyFocusScale();
        moveHighlight(tile);
    }

    @Override public void onBackPressed() {
        if (bluetooth != null && bluetooth.back()) return;
        if (moving) { endMove(); return; }
        goFirst();      // лаунчер не закрывается кнопкой «Назад»: она возвращает выбор на первую плитку, как «Домой»
    }

    private final BroadcastReceiver pkgReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            h.removeCallbacks(reloadRun);
            h.postDelayed(reloadRun, 800);
        }
    };
    private final Runnable reloadRun = new Runnable() { @Override public void run() { loadApps(); } };

    // ------------------------------------------------------------ геометрия сетки
    /** Матовые панели берут кусок фона по своему положению на экране; после прокрутки их надо перерисовать, иначе остаётся полоса от прежнего места. */
    private void invalidateFrost() {
        for (int i = 0; i < content.getChildCount(); i++) {
            View c = content.getChildAt(i);
            if (c instanceof FrostPanel || (c instanceof GlassView && ((GlassView) c).frosted)) c.invalidate();
        }
    }

    private float gridOff;      // сдвиг группы плиток от левого поля: ряд уже области, интервал ограничен, группа стоит по центру

    private void computeGrid() {
        int ts = prefs.tileSize();
        boolean sq = shapeBuilt != Prefs.SHAPE_BANNER;
        int inStrip = prefs.stripCols();                      // заданное число плиток в окне ленты (0 — авто)
        if (ts == 0 && prefs.strip() && inStrip == 0) ts = sq ? 2 : 4;       // в бесконечной ленте «авто»: у баннеров — «Обычные», у квадратов — «Маленькие»
        float ratio = sq ? 1f : 9f / 16f;      // высота плитки к ширине: квадрат или баннер Android TV 16:9
        gridOff = 0;
        float availW = W - 2 * mx;
        float below = prefs.panelTop() ? pad + END_PAD * s : pad + botGap + 104 * s + BOTTOM_PAD * s;
        if (ts == 0) {
            cols = prefs.strip() ? inStrip : prefs.cols();
            gap = (cols >= 10 ? 12 : cols == 9 ? 15 : cols == 8 ? 19 : 24) * s;     // на плотной сетке интервал меньше
            // плитки прижаты к левому краю; при 100 % ряд занимает ширину до правой линии часов
            tw = (availW - (cols - 1) * gap) / cols;
            // интервал не меньше 12 % ширины плитки: увеличенная выбранная плитка не налезает на соседние
            if (cols > 1 && gap < 0.12f * tw) { tw = availW / (cols + 0.12f * (cols - 1)); gap = 0.12f * tw; }
            float largest = (sq ? Prefs.SQUARE_W : Prefs.TILE_W)[Prefs.TILE_NAMES.length - 1] * s;
            if (tw > largest) tw = largest;      // «авто» не крупнее размера «Крупные»: огромные плитки убраны, да и двигаются они тяжелее
            th = tw * ratio;
            // два ряда вместе с нижней частью обязаны помещаться без прокрутки на любом экране: при нехватке высоты плитки уменьшаются,
            // а свободная ширина уходит в интервал между ними
            // при самой крупной сетке (4 плитки в ряду) с нижней панелью «Настройки» без прокрутки помещается один ряд, с панелью наверху — два
            int fit = prefs.strip() ? Math.min(lanes(), 2) : (cols == 4 && !prefs.panelTop()) ? 1 : 2;
            float maxTh = (H - vy - gridTop() - below - (fit - 1) * gap - fit * nameH()) / fit;
            if (maxTh > 0 && th > maxTh) { th = maxTh; tw = th / ratio; }
            if (sq) spreadGroup(availW);
            else pitch = cols > 1 ? (availW - tw) / (cols - 1) : tw + gap;
        } else {
            // заданный размер: плитка фиксирована, в ряд помещается столько, сколько влезет; остаток ширины распределяет выравнивание
            tw = (sq ? Prefs.SQUARE_W : Prefs.TILE_W)[ts] * s;
            gap = Math.max(20 * s, 0.12f * tw);       // выбранная плитка растёт и не должна налезать на соседние
            int want = !prefs.strip() ? prefs.cols() : inStrip > 0 ? inStrip : 999;       // в ленте без заданного числа мелкие плитки занимают всю ширину
            int fit = Math.max(1, (int) ((availW + gap) / (tw + gap)));
            cols = Math.min(fit, want);      // число плиток в ряду можно ограничить и при заданном размере
            // выбранному числу не хватает чуть-чуть: интервал уменьшается (не меньше, чем на самой плотной сетке «авто»), размер плиток не меняется
            float tight = Math.max(12 * s, 0.12f * tw);
            int dense = Math.min((int) ((availW + tight) / (tw + tight)), want);
            if (dense > fit && dense > 1) {
                cols = dense;
                gap = (availW - dense * tw) / (dense - 1);
            }
            th = tw * ratio;
            float maxTh = H - vy - gridTop() - below - nameH();       // хотя бы один ряд должен помещаться без прокрутки
            if (maxTh > 0 && th > maxTh) { th = maxTh; tw = th / ratio; }
            spreadGroup(availW);
        }
        rowPitch = th + gap + nameH();
    }

    /** Место под заголовок ленты между рядами: только при категориях. */

    /**
     * Плитки заданного размера и квадратные значки: по левому краю растягиваются на всю ширину (отступы слева и справа равны),
     * по центру стоят группой с обычным интервалом. Интервал не больше 0,6 ширины плитки.
     */
    private void spreadGroup(float availW) {
        pitch = prefs.gridAlign() == 1 || cols < 2 ? tw + gap : Math.min((availW - tw) / (cols - 1), tw * 1.6f);
        if (prefs.gridAlign() == 0 && cols > 1) gridOff = Math.max(0, (availW - ((cols - 1) * pitch + tw)) / 2f);
    }

    private static final float BOTTOM_PAD = 46f;     // отступ под «Настройками» — такой же, как над верхними кнопками, в условных пикселях
    private float ck = 1f;                           // множитель размера часов и даты, с которым построен экран
    /** Нижний край верхних кнопок и виджета погоды, в условных пикселях. */
    private float barEnd() { return 88 + 42 * topK; }      // верхние кнопки растут от своей середины: она на одной линии с часами
    /** Насколько крупные часы с датой спускаются ниже обычных. */
    private float clockDrop() { return prefs.showClock() ? 78 * (ck - 1f) : 0; }
    private static final float END_PAD = 40f;        // отступ под матовой панелью, когда нижней панели «Настройки» нет
    private static final float CAPS_HALF = 0.36f;    // половина высоты заглавных букв в долях размера шрифта
    private float topGap, setLabelH;                 // видимый просвет под верхними кнопками и высота подписи над нижними

    private float gridTop() { return 100 * s; }
    /** Положение плитки в ряду: неполный (и при заданном размере любой) ряд сдвигается по выравниванию — влево, по центру или вправо. */
    private boolean stripOn() { return prefs.strip(); }
    /** Подписи категорий нужны, только пока категорий две: с кнопками в капсуле остаётся одна. */
    private boolean hdrsOn() { return prefs.showHdrs() && !prefs.panelTop(); }

    // ------------------------------------------------------------ ленты (лента одна; категорий на рабочем столе нет)
    private int laneOf(int i) { return 0; }
    private int lanes() { return laneN.length; }

    private void computeLanes() {
        laneS = new int[1];
        laneN = new int[1];
        laneN[0] = visible.size();
        if (laneF.length != 1) laneF = java.util.Arrays.copyOf(laneF, 1);
        laneF[0] = Math.max(0, Math.min(laneF[0], Math.max(0, laneN[0] - cols)));
        activeLane = 0;
    }

    private int maxLane() { return laneN[0]; }

    private float slotX(int i) {
        if (stripOn()) {        // одна строка: первой в окне стоит плитка stripFirst, остальные уходят за края панели
            int n = Math.min(cols, Math.max(1, maxLane())), q = laneOf(i);
            float free = Math.max(0, (W - 2 * mx) - ((n - 1) * pitch + tw)), al = prefs.gridAlign();
            return mx + gridOff + (i - laneS[q] - laneF[q]) * pitch + free * al / 2f;
        }
        int rs = i / cols * cols, n = Math.min(cols, Math.max(1, visible.size() - rs));
        float free = Math.max(0, (W - 2 * mx) - ((n - 1) * pitch + tw)), al = prefs.gridAlign();
        return mx + gridOff + (i - rs) * pitch + free * al / 2f;
    }
    private float slotY(int i) { return stripOn() ? gridTop() + laneOf(i) * rowPitch : gridTop() + (i / cols) * rowPitch; }

    private void placeTiles() {
        for (int k = 0; k < tiles.size(); k++) moveTo(tiles.get(k), slotX(k), slotY(k));
        fadeStrip();
    }

    /**
     * Плитка ленты за краем окна не обрезается (у обрезанной видны острые углы), а гаснет: чем дальше от окна, тем прозрачнее.
     * Вызывается и на каждом кадре переезда, поэтому прозрачность задаётся самой плитке, а не при отрисовке родителя.
     */

    private void stripFade(View v) {
        float a = 1f;
        if (stripClip) {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) v.getLayoutParams();
            float x0 = lp.leftMargin + v.getTranslationX(), x1 = x0 + lp.width;
            // плитка, которой в окне ещё нет, невидима; въезжающая проявляется на первых 40% своей ширины, а край растворяет маска слоя
            float vis = Math.max(0f, Math.min(x1, stripA1) - Math.max(x0, stripA0)) / lp.width;
            a = Math.max(0f, Math.min(1f, (vis - 0.3f) / 0.5f));       // кусочек плитки у края вообще не виден
        } else if (v.getClipBounds() != null) {
            v.setClipBounds(null);
        }
        if (v.getAlpha() != a) v.setAlpha(a);
        // рамка фокуса и подложка гаснут вместе с плиткой, иначе у края виден «пустой» контур со срезом
        if (v.hasFocus()) {
            if (hlGrid.getAlpha() != a) hlGrid.setAlpha(a);
            if (hlGridR.getAlpha() != a) hlGridR.setAlpha(a);
        }
    }

    /**
     * Маска краёв ленты. В покое узкая (крайние плитки не тускнеют), а пока лента едет, затухание захватывает около половины
     * крайней плитки, и срезанный край плитки не виден. soft: 0 в покое, 1 при движении.
     */
    private static final int MASK_STEPS = 7;
    private final int[] maskCol = new int[MASK_STEPS * 2];
    private final float[] maskPos = new float[MASK_STEPS * 2];

    private void applyStripMask(int q, float soft) {
        // пока лента едет, затухание заходит почти на целую плитку вглубь и идёт плавной кривой (smoothstep), а не прямой линией: резкого края нет
        float w = stripR - stripL, k = soft * 1.25f * stripTw;
        float l1 = Math.min(stripFl + k, stripL + w * 0.47f), r1 = Math.max(stripFr - k, stripR - w * 0.47f);
        for (int i = 0; i < MASK_STEPS; i++) {
            float t = i / (float) (MASK_STEPS - 1), a = t * t * (3f - 2f * t);
            int al = Math.round(a * 255f) << 24;
            maskCol[i] = al;                                    // слева: от прозрачного к плотному
            maskPos[i] = (stripL + (l1 - stripL) * t - stripL) / w;
            maskCol[MASK_STEPS * 2 - 1 - i] = al;               // справа зеркально
            maskPos[MASK_STEPS * 2 - 1 - i] = (stripR - (stripR - r1) * t - stripL) / w;
        }
        laneMask[q].setShader(new android.graphics.LinearGradient(stripL, 0, stripR, 0, maskCol, maskPos, android.graphics.Shader.TileMode.CLAMP));
        laneSoft[q] = soft;
    }

    private void ensureMasks() {
        int L = lanes();
        if (laneMask.length == L) return;
        laneMask = new android.graphics.Paint[L];
        laneSoft = new float[L];
        for (int q = 0; q < L; q++) {
            laneMask[q] = new android.graphics.Paint();
            laneMask[q].setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN));
            laneSoft[q] = -1f;
        }
    }

    private void fadeStrip() {
        if (stripClip && stripTw > 0) {
            ensureMasks();
            // край ленты гаснет только когда едут все её плитки сразу (прокрутка окна); при перестановке две соседние едут, остальные стоят: min = 0, моргания нет
            boolean changed = false;
            for (int q = 0; q < lanes(); q++) {
                int a0 = laneS[q], a1 = Math.min(tiles.size(), a0 + laneN[q]);
                float m = a1 <= a0 ? 0f : Float.MAX_VALUE;
                for (int i = a0; i < a1; i++) m = Math.min(m, Math.abs(tiles.get(i).getTranslationX()));
                float soft = Math.min(1f, m / (stripTw * 0.3f));       // затухание включается сразу, как только лента тронулась
                if (Math.abs(soft - laneSoft[q]) > 0.03f || (soft == 0f && laneSoft[q] != 0f)) { applyStripMask(q, soft); changed = true; }
            }
            if (changed) content.invalidate();
            stripSpan[2] = Math.max(0f, laneSoft[Math.min(activeLane, laneSoft.length - 1)]) * 0.2f * stripTw;       // стекло фокуса гаснет чуть раньше границы, и тоже только пока лента едет
        }
        for (AppTile t : tiles) { stripFade(t); t.clipSpan = stripClip ? stripSpan : null; }
        if (!(getCurrentFocus() instanceof AppTile) && hlGrid.getAlpha() != 1f) { hlGrid.setAlpha(1f); hlGridR.setAlpha(1f); }
    }

    /** Видимая плитка той же ленты, ближайшая по горизонтали к кнопке, с которой уходит выбор. */
    private View stripEntry(View from, AppTile found) {
        int q = laneOf(tiles.indexOf(found)), first = laneS[q] + laneF[q], end = Math.min(first + cols, laneS[q] + laneN[q]);
        int[] p = new int[2];
        from.getLocationOnScreen(p);
        float cx = p[0] + from.getWidth() / 2f, best = Float.MAX_VALUE;
        View res = found;
        for (int i = first; i < Math.min(end, tiles.size()); i++) {
            View t = tiles.get(i);
            t.getLocationOnScreen(p);
            float d = Math.abs(p[0] + t.getWidth() / 2f - cx);
            if (d < best) { best = d; res = t; }
        }
        return res;
    }

    /** Сдвигает окно ленты так, чтобы плитка с этим номером была видна целиком. */
    private void stripReveal(int idx) {
        if (!stripOn() || idx < 0 || tiles.isEmpty()) return;
        int q = laneOf(idx), li = idx - laneS[q];
        activeLane = q;
        int f = laneF[q];
        if (li < f) f = li; else if (li >= f + cols) f = li - cols + 1;
        f = Math.max(0, Math.min(f, Math.max(0, laneN[q] - cols)));
        if (f == laneF[q]) { updateArrows(); return; }
        laneF[q] = f;
        slide(tiles, this::placeTiles);
        updateArrows();
        View fv = getCurrentFocus();
        if (fv instanceof AppTile) moveHighlight(fv);
        invalidateFrost();
    }

    private void updateArrows() {
        if (arrowL == null) return;
        for (int q = 0; q < arrLs.size(); q++) {
            boolean has = stripClip && q < lanes();
            arrLs.get(q).setVisibility(has && laneF[q] > 0 ? View.VISIBLE : View.GONE);
            arrRs.get(q).setVisibility(has && laneF[q] + cols < laneN[q] ? View.VISIBLE : View.GONE);
        }
        wakeArrows();
    }

    private static final long ARROWS_SHOWN_MS = 2500;
    private final Runnable fadeArrows = () -> {
        for (List<StripArrow> side : java.util.Arrays.asList(arrLs, arrRs))
            for (StripArrow a : side) a.animate().alpha(0f).setDuration(UI.anim == Prefs.ANIM_NONE ? 0 : 500);
    };

    /** Боковые стрелки видны после прокрутки или перестройки ряда и гаснут, если ряд пару секунд не трогали. */
    private void wakeArrows() {
        for (List<StripArrow> side : java.util.Arrays.asList(arrLs, arrRs))
            for (StripArrow a : side) { a.animate().cancel(); a.setAlpha(1f); }
        h.removeCallbacks(fadeArrows);
        h.postDelayed(fadeArrows, ARROWS_SHOWN_MS);
    }

    /** Скругление подложки приложений: у круглых плиток угол панели идёт вокруг крайней плитки с тем же отступом. */
    private float panelRadius(float w, float hh) {
        if (shapeBuilt != Prefs.SHAPE_ROUND || pad <= 0) return 44 * s;
        return Math.max(44 * s, Math.min(pad + Math.min(tw, th) / 2f, Math.min(w, hh) / 2f));
    }

    private float arrPx, arrPw;

    /** У каждой ленты свои стрелки: снаружи её матовой панели, на небольшом отдалении от неё (но не ближе к краю экрана, чем середина поля). */
    private void placeArrows() {
        if (!stripClip || arrowL == null) return;
        int L = lanes();
        while (arrLs.size() < L) {
            StripArrow l = new StripArrow(this, false), r = new StripArrow(this, true);
            l.setVisibility(View.GONE);
            r.setVisibility(View.GONE);
            content.addView(l, new FrameLayout.LayoutParams(10, 10));
            content.addView(r, new FrameLayout.LayoutParams(10, 10));
            arrLs.add(l);
            arrRs.add(r);
        }
        for (int q = 0; q < arrLs.size(); q++) {
            if (q >= L) { arrLs.get(q).setVisibility(View.GONE); arrRs.get(q).setVisibility(View.GONE); continue; }
            float cy = gridTop() + q * rowPitch + th / 2f;
            float away = (pad > 0 ? 24 : 36) * s, right = arrPx + arrPw;       // без подложки дальше: увеличенная плитка выступает за край ряда
            placeArrow(arrLs.get(q), Math.max(arrPx / 2f, arrPx - away), cy, 20 * s, 50 * s);
            placeArrow(arrRs.get(q), Math.min(right + (W - right) / 2f, right + away), cy, 20 * s, 50 * s);
        }
        updateArrows();
    }

    private void placeArrow(View a, float cx, float cy, float w, float hh) {
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) a.getLayoutParams();
        lp.width = Math.round(w);
        lp.height = Math.round(hh);
        lp.leftMargin = Math.round(cx - w / 2f);
        lp.topMargin = Math.round(cy - hh / 2f);
        a.setLayoutParams(lp);
        a.bringToFront();
    }

    // ------------------------------------------------------------ построение интерфейса
    private <T extends View> T place(T v, float x, float y, float w, float hh) {
        return placeIn(root, hlTop, v, x, y, w, hh);
    }

    private <T extends View> T placeIn(ViewGroup parent, View hl, T v, float x, float y, float w, float hh) {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Math.round(w), Math.round(hh));
        // позиция задаётся отступами, а не translation: FocusFinder translation не учитывает
        lp.leftMargin = Math.round(x);
        lp.topMargin = Math.round(y);
        parent.addView(v, lp);
        slots.put(v, new RectF(x, y, x + w, y + hh));
        return v;
    }

    private <T extends View> T placeC(T v, float x, float y, float w, float hh) {
        return placeIn(content, hlGrid, v, x, y, w, hh);
    }

    private void moveTo(View v, float x, float y) {
        if (v instanceof AppTile && ((AppTile) v).tag != null) moveTo(((AppTile) v).tag, x, y + th);
        RectF r = slots.get(v);
        float w = r == null ? v.getWidth() : r.width(), hh = r == null ? v.getHeight() : r.height();
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) v.getLayoutParams();
        slots.put(v, new RectF(x, y, x + w, y + hh));
        int nx = Math.round(x), ny = Math.round(y);
        if (lp.leftMargin == nx && lp.topMargin == ny) return;      // на месте: повторная раскладка не нужна
        lp.leftMargin = nx;
        lp.topMargin = ny;
        v.setLayoutParams(lp);
    }

    /** С любыми анимациями переставленные элементы не прыгают на новые места, а переезжают туда. */
    private void slide(List<? extends View> views, Runnable place) {
        if (UI.anim == Prefs.ANIM_NONE) { place.run(); return; }
        float[] from = new float[views.size() * 2];
        for (int i = 0; i < views.size(); i++) {
            View v = views.get(i);
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) v.getLayoutParams();
            from[2 * i] = lp.leftMargin + v.getTranslationX();
            from[2 * i + 1] = lp.topMargin + v.getTranslationY();
        }
        place.run();
        for (int i = 0; i < views.size(); i++) {
            View v = views.get(i);
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) v.getLayoutParams();
            float dx = from[2 * i] - lp.leftMargin, dy = from[2 * i + 1] - lp.topMargin;
            android.animation.Animator old = sliding.remove(v);
            if (old != null) old.cancel();
            v.setTranslationX(dx);
            v.setTranslationY(dy);
            if (v instanceof AppTile) stripFade(v);
            if (dx == 0 && dy == 0) continue;
            // свой аниматор: v.animate() занят увеличением в фокусе, и его отмена остановила бы переезд
            android.animation.ObjectAnimator a = android.animation.ObjectAnimator.ofPropertyValuesHolder(v,
                    android.animation.PropertyValuesHolder.ofFloat(View.TRANSLATION_X, dx, 0f),
                    android.animation.PropertyValuesHolder.ofFloat(View.TRANSLATION_Y, dy, 0f));
            if (v instanceof AppTile) a.addUpdateListener(an -> stripFade(v));
            boolean quick = stripClip && v instanceof AppTile;       // плитки ленты переезжают быстрее: новая не должна долго торчать недоехавшей
            a.setDuration(quick ? 150 : 240);
            a.setInterpolator(new android.view.animation.DecelerateInterpolator(quick ? 1.2f : 1.6f));
            // тот, кого несут, проезжает поверх соседей, а не под ними
            if (v == movingButton || v == movingTile) v.setTranslationZ(2f);
            a.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator x) {
                    // выбранная кнопка капсулы остаётся над белым кругом (см. liftPill)
                    v.setTranslationZ(v.isFocused() && v.getParent() == root && hlTop.getTranslationZ() > 0 ? 2f : 0f);
                }
            });
            sliding.put(v, a);
            a.start();
        }
    }
    private final java.util.HashMap<View, android.animation.Animator> sliding = new java.util.HashMap<>();

    /** Простые анимации: рамка или белая подложка переносимого едет вместе с ним, а не ждёт на новом месте. */
    private void glide(View carried) {
        if (UI.anim != Prefs.ANIM_SIMPLE) return;
        float dx = carried.getTranslationX(), dy = carried.getTranslationY();
        if (dx == 0 && dy == 0) return;
        for (HighlightView hl : hls()) {
            if (hl.getVisibility() != View.VISIBLE) continue;
            android.animation.Animator old = sliding.remove(hl);
            if (old != null) old.cancel();
            float x = hl.getTranslationX(), y = hl.getTranslationY();
            android.animation.ObjectAnimator a = android.animation.ObjectAnimator.ofPropertyValuesHolder(hl,
                    android.animation.PropertyValuesHolder.ofFloat(View.TRANSLATION_X, x + dx, x),
                    android.animation.PropertyValuesHolder.ofFloat(View.TRANSLATION_Y, y + dy, y));
            a.setDuration(240);
            a.setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f));
            sliding.put(hl, a);
            a.start();
        }
    }

    private final View.OnFocusChangeListener focusL = new View.OnFocusChangeListener() {
        @Override public void onFocusChange(View v, boolean has) { if (has) onFocused(v); }
    };

    private GlassView glass(float radius, int icon, String label) {
        GlassView g = new GlassView(this);
        g.radius = radius;
        g.icon = icon;
        g.label = label;
        g.floating = true;
        g.solidFocus = true;
        g.setOnFocusChangeListener(focusL);
        return g;
    }

    private void buildTop() {
        float ph = 84 * topK * s, topY = 88 * s - ph / 2;

        // часы справа (24-часовой формат)
        clock = UI.style(new OutlineText(this), "00:00", 96 * s * ck, 0xFFFFFFFF, GlassView.LIGHT, false);
        clock.setLetterSpacing(-0.02f);
        clock.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        float cw = clock.getPaint().measureText("88:88") * 1.04f + 8 * s;
        place(clock, W - mx - cw, (88 - 57 * ck) * s, cw, 104 * s * ck);

        dateTv = UI.style(new OutlineText(this), "", 23 * s * ck, 0xA6FFFFFF, GlassView.REG, true);
        dateTv.fine();
        dateTv.setLetterSpacing(0.12f);
        dateTv.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        place(dateTv, W - mx - 900 * s, (88 + 52 * ck) * s, 900 * s, 36 * s * ck);

        // капсула с кнопками слева от часов
        capsule = new GlassView(this);
        capsule.setFocusable(false);
        capsule.setClickable(false);
        capsule.frosted = true;
        capsule.radius = ph / 2;
        place(capsule, 0, topY, 100 * s, ph);
        root.removeView(hlTop);     // white focus pill must lie ABOVE the frosted capsule, but under the buttons
        root.addView(hlTop, new FrameLayout.LayoutParams(-1, -1));

        btnSearch = glass(ph / 2, Icons.SEARCH, null);
        btnSource = glass(ph / 2, Icons.INPUT, null);
        btnVpn = glass(ph / 2, Icons.VPN, null);
        btnNet = glass(ph / 2, Icons.WIFI, null);
        btnVpn.title = L.t("VPN выключен");
        btnNet.title = L.t("Нет подключения");
        bluetooth = new BluetoothStatus(this, this::updateBluetooth);
        btnBluetooth = glass(ph / 2, Icons.BLUETOOTH, null);
        btnBluetooth.title = L.t("Bluetooth-устройства");
        btnBluetooth.setOnClickListener(v -> { if (!kidBlocked()) bluetooth.click(); });
        btnGear = glass(ph / 2, Icons.GEAR, null);
        btnApps = glass(ph / 2, Icons.GRID, null);
        btnLauncher = glass(ph / 2, Icons.TUNE, null);
        btnStar = glass(ph / 2, Icons.STAR, null);          // своё приложение пользователя (появляется, когда оно выбрано)
        btnStar.title = L.t("Своё приложение");
        btnStar.setOnClickListener(v -> openStar());
        btnRam = glass(ph / 2, Icons.RAM, null);            // приложение очистки ОЗУ, выбранное пользователем
        btnRam.title = L.t("Очистка ОЗУ");
        btnRam.setOnClickListener(v -> openRam());
        for (GlassView g : new GlassView[]{btnSearch, btnSource, btnVpn, btnNet, btnBluetooth, btnApps, btnGear, btnLauncher, btnStar, btnRam}) { g.plain = true; place(g, 0, topY, ph, ph); }
        // кнопки нижней панели «Настройки», когда она перенесена наверх (см. «Кнопки настроек вверху» в настройках)
        btnApps.title = L.t("Все приложения");
        btnApps.setOnClickListener(v -> onPanelTile(0));
        btnLauncher.title = L.t("Настройки лаунчера");
        btnLauncher.setOnClickListener(v -> onPanelTile(2));
        btnSearch.title = L.t("Поиск");
        btnSearch.setOnClickListener(v -> onSearchClick(false));
        btnSource.title = L.t("Источник сигнала");
        btnSource.setOnClickListener(v -> pickSource());
        btnVpn.setOnClickListener(v -> onVpnClick());
        btnGear.title = L.t("Настройки системы");
        btnNet.setOnClickListener(v -> { if (!kidBlocked()) UI.action(this, Settings.ACTION_WIFI_SETTINGS); });
        btnGear.setOnClickListener(v -> { if (!kidBlocked()) SystemSettings.open(this); });
        btnVpn.iconColor = 0x66FFFFFF;
        String[] flags = {"showSearch", "srcHide", "showVpn", "showBluetooth", "showNet", "showAppsBtn", null, "showGear", "starPkg", "showRam"};
        GlassView[] defaults = buttonDefaults(true);
        for (int i = 0; i < defaults.length; i++) {
            GlassView g = defaults[i];
            g.setTag(flags[i]);
            g.setOnLongClickListener(v -> { buttonMenu(g); return true; });
        }

        layoutTop();

        // погода слева
        weatherPill = glass(ph / 2, 0, null);
        weatherPill.title = L.t("Погода");
        weatherPill.frosted = true;
        weatherPill.focusScale = 1f;        // виджет погоды при наведении не увеличивается — только обводка
        weatherPill.solidFocus = false;     // цветные значки погоды плохо видны на белом: фокус — кольцо
        place(weatherPill, mx, topY, ph, ph);       // настоящую ширину задаёт fitWeather()
        weatherPill.painter = this::paintWeatherPill;
        weatherPill.setOnClickListener(v -> {
            if (!prefs.hasLocation()) { if (!kidBlocked()) startActivity(new Intent(this, SettingsActivity.class).putExtra("weather", true)); }
            else startActivity(new Intent(this, WeatherActivity.class));
        });
        weatherPill.setOnLongClickListener(v -> { refreshWeather(true); return true; });
        fitWeather();

        // ненавязчивое напоминание под датой (только в версии с фиксом «Домой»): служба спецвозможностей не включена или слетела
        final String msg = L.t("Дайте доступ к спецвозможностям для корректной работы приложения");
        float nh = 44 * s;
        android.graphics.Paint mp = new android.graphics.Paint();
        mp.setTextSize(nh * 0.46f * UI.fs);
        mp.setTypeface(GlassView.REG);      // тем же шрифтом, каким текст рисуется в рамке
        float nw = Math.min(W - 2 * mx, mp.measureText(msg) + nh * 0.9f);
        notice = glass(nh / 2, 0, null);
        notice.title = L.t("Нужны спецвозможности");
        notice.frosted = true;
        notice.focusScale = 1f;
        notice.solidFocus = false;
        place(notice, W - mx - nw, (barEnd() + 52) * s, nw, nh);
        noticeW = nw;
        placeNotice();
        notice.painter = (c, v) -> v.text(c, msg, v.getWidth() / 2f, v.getHeight() * 0.66f, v.getHeight() * 0.46f, 0xE6FFFFFF, 1, Paint.Align.CENTER, v.getWidth() - v.getHeight() * 0.3f);
        notice.setOnClickListener(v -> { if (!kidBlocked()) HomeFix.showHelp(this, this::updateNotice); });

        // такая же плашка о найденном обновлении (только при включённой автоматической проверке)
        final String fresh = L.t("Доступна новая версия лаунчера");
        float uw = Math.min(W - 2 * mx, mp.measureText(fresh) + nh * 0.9f);
        updateNote = glass(nh / 2, 0, null);
        updateNote.title = fresh;
        updateNote.frosted = true;
        updateNote.focusScale = 1f;
        updateNote.solidFocus = false;
        place(updateNote, W - mx - uw, (barEnd() + 52) * s, uw, nh);
        updateNoteW = uw;
        updateNote.painter = (c, v) -> v.text(c, fresh, v.getWidth() / 2f, v.getHeight() * 0.66f, v.getHeight() * 0.46f, 0xE6FFFFFF, 1, Paint.Align.CENTER, v.getWidth() - v.getHeight() * 0.3f);
        updateNote.setOnClickListener(v -> { if (!kidBlocked()) Update.showNotice(this, this::updateNotice); });
        show(updateNote, false);
        updateNotice();
    }

    private GlassView updateNote;
    private float updateNoteW;
    private final Runnable noticeRefresh = () -> { if (!isDestroyed()) updateNotice(); };

    /** Сколько места по высоте занимают показанные плашки (одна под другой), в условных пикселях. */
    private float noticeStack() {
        int n = (noticeShown(notice) ? 1 : 0) + (noticeShown(updateNote) ? 1 : 0);
        return n == 0 ? 0 : n * NOTICE_H + (n - 1) * NOTICE_GAP;
    }

    private static boolean noticeShown(View v) { return v != null && v.getVisibility() == View.VISIBLE; }

    private GlassView notice, topLast;       // topLast — крайняя правая кнопка капсулы
    private float noticeW, frostTop;

    private static final float NOTICE_H = 44f, NOTICE_GAP = 8f;   // высота плашки и наименьший просвет до того, что под ней

    /**
     * У плашки два места: справа сразу под датой (без даты — под временем) и слева сразу под виджетом погоды.
     * Основное — правое. Если туда достаёт название, подпись категории или сами плитки, плашка встаёт слева.
     */
    private void placeNotice() {
        if (notice == null || updateNote == null) return;
        boolean first = noticeShown(notice), second = noticeShown(updateNote);
        float wide = Math.max(first ? noticeW : 0, second ? updateNoteW : 0);
        float y = rightNoticeY(), x = W - mx - wide;
        boolean left = wide > 0 && noticeBlocked(x, x + wide, y + noticeStack() * s);
        if (left) {
            // под погодой обе плашки стоят в одну строку: стопкой вторая наезжала на плитки (сетка сверху без названия и подписей),
            // а при мелких часах матовая панель начинается выше обычного — тогда строка поднимается
            y = Math.max((barEnd() + 4) * s, Math.min((barEnd() + 12) * s, frostTop + pinOff - (NOTICE_H + 4) * s));
            moveTo(notice, mx, y);
            moveTo(updateNote, first ? mx + noticeW + NOTICE_GAP * s : mx, y);
        } else {
            moveTo(notice, W - mx - noticeW, y);
            if (first) y += (NOTICE_H + NOTICE_GAP) * s;
            moveTo(updateNote, W - mx - updateNoteW, y);
        }
        fadeNotice();
    }

    private float rightNoticeY() {
        // нижний край букв даты: середина её строки плюс половина заглавной буквы
        if (!prefs.showClock()) return (barEnd() + 12) * s;
        return prefs.showDate() ? (88 + 70 * ck + CAPS_HALF * 23 * ck * UI.fs + 10) * s : (barEnd() + 12 + 36 * (ck - 1f)) * s;
    }

    /** Достаёт ли что-нибудь из блока приложений до плашки, занимающей x0..x1 и заканчивающейся на высоте bottom. */
    private boolean noticeBlocked(float x0, float x1, float bottom) {
        float lim = bottom + NOTICE_GAP * s, air = 24 * s;
        float f = titleF();
        if (prefs.showTitle() && shelfTitle != null) {
            float capsTop = (197 + 56 * (f - 1f) + 45 * Math.max(1f, prefs.titleK()) - CAPS_HALF * 68 * f) * s + pinOff;
            if (capsTop < lim) {
                // берётся самое длинное название на экране: иначе плашка прыгала бы при каждом переходе между плитками
                float longest = 0;
                for (AppTile t : tiles) longest = Math.max(longest, shelfTitle.getPaint().measureText(t.item.label));
                float box = W - 2 * mx, bx = panelW > 0 ? labelX(panelX + pad, panelW - 2 * pad) : mx;
                float left = Math.max(mx, bx + (box - longest) * prefs.labelPos() / 2f);
                left = Math.max(mx, Math.min(left, W - mx - longest));
                if (left < x1 + air && left + longest > x0 - air) return true;
            }
        }
        if (hdrsOn() && appsHdr != null && frostTop + pinOff - (30 + CAPS_HALF * 21 * UI.fs) * s < lim) {
            float tw0 = appsHdr.getPaint().measureText(appsHdr.getText().toString());
            float bw = panelW > 0 ? panelW - 2 * pad : W - 2 * mx;
            float left = (panelW > 0 ? panelX + pad : mx) + (bw - tw0) * prefs.labelPos() / 2f;
            if (left < x1 + air && left + tw0 > x0 - air) return true;
        }
        if (frostTop + pinOff < lim) {
            float l = panelW > 0 ? panelX : mx, r = panelW > 0 ? panelX + panelW : W - mx;
            if (l < x1 && r > x0) return true;
        }
        return false;
    }

    /** При прокрутке плитки уезжают вверх; пока они могут оказаться под плашкой (или идёт перестановка), её не видно. */
    private void fadeNotice() {
        if (notice == null || updateNote == null || sv == null) return;
        for (GlassView g : new GlassView[]{notice, updateNote}) {
            boolean under = sv.getScrollY() > 0 && vy + pinOff < g.getLayoutParams().height + slots.get(g).top;
            g.setAlpha(under || moving ? 0f : 1f);
        }
    }

    /** Плашки под датой: служба спецвозможностей (фикс «Домой», автозапуск) не включена; найдено обновление лаунчера. */
    private void updateNotice() {
        if (notice == null || updateNote == null) return;
        boolean on = HomeFix.needed(this);
        boolean fresh = prefs.autoUpdate() && Update.available(this);
        if (((!on && notice.hasFocus()) || (!fresh && updateNote.hasFocus())) && !tiles.isEmpty()) tiles.get(0).requestFocus();
        boolean changed = on != noticeShown(notice) || fresh != noticeShown(updateNote);
        show(notice, on);
        show(updateNote, fresh);
        placeNotice();
        if (changed && contentH > 0) layoutContent();       // от плашек зависит, насколько высоко можно поднять блок
    }

    private static void show(View v, boolean on) {
        v.setVisibility(on ? View.VISIBLE : View.GONE);
        v.setFocusable(on);
    }

    private static final float CLOCK_AP = 0.34f;      // размер «AM/PM» относительно цифр часов

    private static final float CLOCK_GAP = 28;       // просвет между капсулой и первой цифрой часов

    /** Сколько места занимают цифры часов, считая от их правого края до видимого начала первой. */
    private float clockInk() {
        CharSequence t = clock.getText();
        android.graphics.Rect first = new android.graphics.Rect();
        if (t.length() > 0) clock.getPaint().getTextBounds(t.toString(), 0, 1, first);
        return android.text.Layout.getDesiredWidth(t, clock.getPaint()) - first.left;
    }

    /** Ширина часов: в 12-часовом формате добавляется место под мелкое «AM/PM»; правый край остаётся на месте. */
    private float clockWidth(boolean c12) {
        android.graphics.Paint pt = clock.getPaint();
        float w = pt.measureText("88:88") * 1.04f + 8 * s;
        if (c12) w += pt.measureText(" PM") * CLOCK_AP * 1.1f;
        return w;
    }

    /**
     * Просвет между соседними значками капсулы (wa, wb — ширины их рисунков). У звёздочки он меньше: между её лучами и так много пустого
     * места. Круг выбора рисуется поверх соседей (liftPill), поэтому просветы подобраны только на глаз: звёздочка и ключ VPN рядом с
     * Bluetooth, а также лупа рядом с ключом стоят чуть ближе остальных.
     */
    private float capsuleGap(GlassView a, GlassView b, float wa, float wb) {
        float s = this.s * topK;        // крупные кнопки — крупнее и просветы
        if (a == btnStar && b == btnBluetooth || a == btnBluetooth && b == btnStar) return 27 * s;
        if (a == btnStar || b == btnStar) return Math.max(23 * s, 45 * s - Math.min(wa, wb) / 2);
        if (a == btnVpn && b == btnBluetooth || a == btnBluetooth && b == btnVpn) return 27 * s;
        if (a == btnSearch && b == btnVpn || a == btnVpn && b == btnSearch) return 26 * s;
        if (a == btnVpn && b == btnRam) return 31 * s;      // ключ слева от ракеты: корпус ракеты смотрит на него, просвет чуть больше
        if (a == btnRam && b == btnVpn) return 26 * s;      // ракета наискось: рядом с ключом вокруг неё и так просторно
        if (a == btnRam && b == btnBluetooth) return 27 * s;
        return 33 * s;
    }

    private void layoutTop() {
        float ph = 84 * topK * s, topY = 88 * s - ph / 2;
        float cw0 = clockWidth(prefs.clock12()), cx0 = W - mx - cw0;
        boolean clockOn = prefs.showClock();
        clock.setVisibility(clockOn ? View.VISIBLE : View.GONE);
        FrameLayout.LayoutParams cl = (FrameLayout.LayoutParams) clock.getLayoutParams();
        if (cl.width != Math.round(cw0)) {
            cl.width = Math.round(cw0);
            cl.leftMargin = Math.round(cx0);
            clock.setLayoutParams(cl);
            slots.put(clock, new RectF(cx0, (88 - 57 * ck) * s, cx0 + cw0, (88 + 47 * ck) * s));
        }
        // часы прижаты вправо, поэтому капсула идёт за самими цифрами («11:11» уже, чем «00:00»), а не за запасом под самую широкую запись
        clockTextW = clockInk();
        float clockLeft = cx0 + cw0 - clockTextW;
        List<GlassView> bs = new ArrayList<>();
        boolean src = showSource();
        boolean srch = prefs.showSearchBtn();
        show(btnSearch, srch);
        btnSource.setVisibility(src ? View.VISIBLE : View.GONE);
        btnSource.setFocusable(src);
        boolean pt = prefs.panelTop();
        boolean sv2 = prefs.showVpnBtn(), sn = prefs.showNetBtn(), sg = prefs.showGearBtn();
        show(btnVpn, sv2); show(btnNet, sn); show(btnGear, sg);
        boolean pa = pt && prefs.showAppsBtn();
        show(btnApps, pa); show(btnLauncher, pt);
        show(btnBluetooth, prefs.showBluetoothBtn());
        AppRepo.AppItem star = starItem();
        btnStar.title = star != null ? star.label : L.t("Своё приложение");
        show(btnStar, !prefs.starPkg().isEmpty() && (star != null || all.isEmpty()));      // пока список приложений не загружен, кнопка уже на месте
        AppRepo.AppItem ram = ramItem();
        btnRam.title = ram != null ? ram.label : L.t("Очистка ОЗУ");
        show(btnRam, prefs.showRamBtn());
        for (GlassView g : buttons(true)) if (g.getVisibility() == View.VISIBLE) bs.add(g);
        topLast = bs.isEmpty() ? null : bs.get(bs.size() - 1);
        capsule.setVisibility(bs.isEmpty() ? View.GONE : View.VISIBLE);
        float[] widths = new float[bs.size()];
        float cw = ph;
        for (int i = 0; i < bs.size(); i++) {
            GlassView g = bs.get(i); float[] edge = Icons.edges(g.icon);
            widths[i] = (edge[1] - edge[0]) * ph * 0.3f;
            float shift = -(edge[0] + edge[1]) * ph * 0.15f;
            if (g.iconShift != shift) { g.iconShift = shift; g.invalidate(); }
            if (i > 0) cw += (widths[i - 1] + widths[i]) / 2 + capsuleGap(bs.get(i - 1), g, widths[i - 1], widths[i]);
        }
        // без часов капсула встаёт на их место: её правый край там же, где был правый край цифр
        float x0 = clockOn ? clockLeft - CLOCK_GAP * s - cw : W - mx - cw;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) capsule.getLayoutParams();
        lp.width = Math.round(cw);
        lp.leftMargin = Math.round(x0);
        lp.topMargin = Math.round(topY);
        capsule.setLayoutParams(lp);
        slots.put(capsule, new RectF(x0, topY, x0 + cw, topY + ph));
        float x = x0;
        for (int i = 0; i < bs.size(); i++) {
            if (i > 0) x += (widths[i - 1] + widths[i]) / 2 + capsuleGap(bs.get(i - 1), bs.get(i), widths[i - 1], widths[i]);
            moveTo(bs.get(i), x, topY);
        }
        fitWeather();       // капсула могла сдвинуться — от неё зависит предел ширины виджета погоды
        View focus = getCurrentFocus();
        if (focus instanceof GlassView && focus.getParent() == root) moveHighlight(focus);
    }

    private void buildTexts() {
        shelfTitle = UI.style(new OutlineText(this), "", 68 * s, 0xFFFFFFFF, GlassView.LIGHT, true);
        shelfTitle.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 68 * s * titleF());      // общий размер шрифта и размер названия перемножаются
        shelfTitle.setLetterSpacing(-0.02f);
        place(shelfTitle, mx, 197 * s, W - 2 * mx, 90 * s * Math.max(1f, prefs.titleK()));

        appsHdr = UI.style(new OutlineText(this), L.t("ПРИЛОЖЕНИЯ"), 21 * s, 0x99FFFFFF, GlassView.MED, true);
        appsHdr.fine();
        appsHdr.setLetterSpacing(0.2f);
        placeC(appsHdr, mx, gridTop() - pad - 48 * s, W - 2 * mx, 36 * s);
        setHdr = UI.style(new OutlineText(this), L.t("НАСТРОЙКИ"), 21 * s, 0x99FFFFFF, GlassView.MED, true);
        setHdr.fine();
        setHdr.setLetterSpacing(0.2f);
        placeC(setHdr, mx, 500 * s, W - 2 * mx, 36 * s);
    }

    private void buildPanel() {
        String[] labels = {L.t("Все приложения"), L.t("Система"), L.t("Лаунчер")};
        String[] titles = {L.t("Все приложения"), L.t("Настройки системы"), L.t("Настройки лаунчера")};
        int[] icons = {Icons.GRID, Icons.GEAR, Icons.TUNE};
        for (int i = 0; i < SET_COUNT; i++) {
            final int idx = i;
            GlassView g = glass(22 * s, icons[i], labels[i]);
            g.title = titles[i];
            g.frosted = true;
            placeC(g, mx + i * (324 * s), 550 * s, 300 * s, 104 * s);
            g.setOnClickListener(v -> onPanelTile(idx));
            setTiles[i] = g;
            g.setOnLongClickListener(v -> { startButtonMove(g); return true; });
        }
    }

    /**
     * «Режим для бабушек»: пока он включён и не разблокирован, меню приложений, системные настройки и настройки лаунчера
     * не открываются, а нажатие показывает подсказку. Возвращает true, если действие нужно отменить.
     */
    /** Режим для бабушек включён и сейчас не разблокирован (для других экранов, например погоды). */
    static boolean kidLocked(Prefs p) { return p.kid() && System.currentTimeMillis() >= unlockUntil; }

    private boolean kidBlocked() {
        if (!prefs.kid() || System.currentTimeMillis() < unlockUntil) return false;
        if (kidToast != null) kidToast.cancel();
        kidToast = android.widget.Toast.makeText(this, L.t("←←← →→→ для разблокировки"), android.widget.Toast.LENGTH_SHORT);
        kidToast.show();
        return true;
    }

    /** Следим за кнопками: «влево ×3, вправо ×3» подряд (в пределах 8 секунд) временно разблокирует меню на 3 минуты. */
    private void trackUnlockKeys(KeyEvent e) {
        if (!prefs.kid() || e.getAction() != KeyEvent.ACTION_DOWN || e.getRepeatCount() != 0) return;
        long now = System.currentTimeMillis();
        if (now < unlockUntil) return;       // уже разблокировано — время не продлевается
        int kc = e.getKeyCode();
        if (kc != KeyEvent.KEYCODE_DPAD_LEFT && kc != KeyEvent.KEYCODE_DPAD_RIGHT) { java.util.Arrays.fill(seqK, 0); return; }
        System.arraycopy(seqK, 1, seqK, 0, 5);
        System.arraycopy(seqT, 1, seqT, 0, 5);
        seqK[5] = kc;
        seqT[5] = now;
        int kl = KeyEvent.KEYCODE_DPAD_LEFT, kr = KeyEvent.KEYCODE_DPAD_RIGHT;
        if (seqK[0] == kl && seqK[1] == kl && seqK[2] == kl && seqK[3] == kr && seqK[4] == kr && seqK[5] == kr && now - seqT[0] <= 8000) {
            java.util.Arrays.fill(seqK, 0);
            unlockUntil = now + UNLOCK_MS;
            android.widget.Toast.makeText(this, L.t("Меню разблокировано на 3 минуты"), android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    private AppRepo.AppItem starItem() { return appByPkg(prefs.starPkg()); }

    /** Что открывает ракета: экран очистки выбранного приложения, если он есть, иначе само приложение. */
    private AppRepo.AppItem ramItem() {
        AppRepo.AppItem s = RamApps.screen(this, prefs.ramPkg());
        return s != null ? s : appByPkg(prefs.ramPkg());
    }

    private boolean cleaning;

    /** Приписка к паре «было → стало» свободного места. Если его стало меньше (система успела что-то поднять заново), так и пишем. */
    private static String change(long before, long after) {
        return " (" + L.t(after >= before ? "очищено" : "меньше на") + " " + Math.abs(after - before) + " " + L.t("МБ") + ")";
    }

    private void cleanRam() {
        if (cleaning || kidBlocked()) return;
        cleaning = true;
        String text = L.t("Остановка фоновых процессов и очистка кэша…");
        if (!new java.io.File(getFilesDir(), "adbkey").exists())
            text += "\n\n" + L.t("Если появится запрос «Разрешить отладку?», отметьте «Всегда разрешать» и нажмите «ОК».");
        final GlassDialog wait = GlassDialog.info(this, L.t("Очистка памяти"), text, new String[]{L.t("Скрыть")}, i -> {}).busy();
        showOver(wait, null);
        final android.content.Context app = getApplicationContext();
        new Thread(() -> {
            AdbClean.Result done = null;
            try { done = AdbClean.run(app); } catch (Exception e) { android.util.Log.w("AdbClean", e); }
            final AdbClean.Result r = done;
            h.post(() -> {
                cleaning = false;
                if (isFinishing() || isDestroyed()) return;
                long freed = r == null ? 0 : Math.max(0, r.ramAfter - r.ramBefore);
                if (!wait.isShowing()) {        // окно убрали кнопкой «Скрыть» или «Назад» — второе не открываем, хватит краткого тоста
                    android.widget.Toast.makeText(app, r == null ? L.t("Не удалось очистить память")
                            : L.t("Закрыто процессов") + ": " + r.count + ", " + L.t("очищено памяти") + ": " + freed + " " + L.t("МБ"),
                            android.widget.Toast.LENGTH_LONG).show();
                    return;
                }
                wait.dismiss();
                String msg = r == null
                        ? L.t("Включите отладку по сети (ADB, порт 5555) в настройках разработчика и разрешите отладку в появившемся окне.")
                        : L.t("Закрыто процессов") + ": " + r.count
                        + "\n" + L.t("Свободно ОЗУ") + ": " + r.ramBefore + " → " + r.ramAfter + " " + L.t("МБ") + change(r.ramBefore, r.ramAfter)
                        + "\n" + L.t("Свободно на диске") + ": " + r.diskBefore + " → " + r.diskAfter + " " + L.t("МБ") + change(r.diskBefore, r.diskAfter);
                if (dialog != null && dialog.isShowing()) dialog.dismiss();
                showOver(GlassDialog.info(this, L.t(r == null ? "Не удалось очистить память" : "Очистка выполнена"), msg, new String[]{"OK"}, i -> {}), null);
            });
        }, "adb-clean").start();
    }

    private void openRam() {
        if (AdbClean.ID.equals(prefs.ramPkg())) { cleanRam(); return; }
        AppRepo.AppItem a = ramItem();
        if (a != null) { launch(a); return; }
        if (kidBlocked()) return;
        GlassDialog d = SettingsActivity.ramMenu(this, prefs, all, () -> { layoutTop(); sig = sigOf(); });      // приложение не выбрано или удалено
        if (d != null) showOver(d, null);
    }

    private AppRepo.AppItem appByPkg(String p) {
        if (!p.isEmpty()) for (AppRepo.AppItem a : all) if (a.pkg.equals(p)) return a;
        return null;
    }

    private void openStar() {
        AppRepo.AppItem a = starItem();
        if (a != null) launch(a);
    }

    private void onPanelTile(int i) {
        if (kidBlocked()) return;
        switch (i) {
            case 0: startActivity(new Intent(this, ManageActivity.class)); break;
            case 1: SystemSettings.open(this); break;
            case 2: startActivity(new Intent(this, SettingsActivity.class)); break;
        }
    }

    /** Нижняя панель следует за сеткой: чем больше рядов, тем ниже она уезжает. */
    private void layoutContent() {
        laidH = root.getHeight();
        float winH = laidH > 0 ? laidH : H;      // окно бывает ниже экрана (системные панели): просветы считаются по нему
        int n = visible.size();
        int rows = stripOn() ? lanes() : Math.max(1, (n + cols - 1) / cols);
        float gridEnd = gridTop() + (rows - 1) * rowPitch + th + nameH();
        // матовая панель за сеткой: отступ от плиток до края со всех сторон одинаковый
        float px = mx - pad, py = gridTop() - pad, pw = W - 2 * mx + 2 * pad, ph = gridEnd + pad - py;
        final float ph0 = ph;
        final boolean ctr = prefs.gridAlign() == 1;
        if ((ctr || gridOff > 0.5f || pad == 0) && n > 0) {   // панель не шире самого длинного ряда: пустого стекла по бокам нет, а без подложки надписи ровняются по плиткам
            pw = (Math.min(cols, n) - 1) * pitch + tw + 2 * pad;
            px = ctr ? (W - pw) / 2f : mx + gridOff - pad;
        }
        panelX = px;
        panelW = pw;
        // «бесконечная лента»: окно из cols плиток внутри панели; остальное обрезается по её внутренним краям, а у краёв стоят стрелки
        stripClip = stripOn() && maxLane() > cols;
        if (!stripClip) { java.util.Arrays.fill(laneF, 0); hlGrid.setAlpha(1f); hlGridR.setAlpha(1f); }
        if (stripClip) {
            float ext = pad > 0 ? Math.max(4 * s, Math.min(pad - 12 * s, gap * 0.8f)) : Math.min(gap * 0.8f, tw * 0.05f + 2 * s);
            stripA0 = px + pad;
            stripA1 = px + pw - pad;
            // без подложки по бокам ряда нет запаса, а рамка выбранной плитки выступает за неё: расширяем область показа (плитки за окном ряда по-прежнему невидимы: их прозрачность считается по stripA0/stripA1)
            float ov = pad > 0 ? 0f : 26 * s, ex = pad > 0 ? ext : Math.max(ext, 20 * s);
            stripL = px + s - ov;
            stripR = px + pw - s + ov;
            float fl = Math.max(stripL + 1, stripA0 - ex), fr = Math.min(stripR - 1, stripA1 + ex);
            // слой ленты перерисовывается на каждом кадре прокрутки, поэтому он не выше, чем нужно плитке с увеличением и рамкой
            stripSpan[0] = stripL;
            stripSpan[1] = stripR;

            stripShape.rewind();
            float rr = panelRadius(pw, ph0);
            for (int q = 0; q < lanes(); q++) {
                float qy = py + q * rowPitch;
                if (prefs.noPanel() || pad <= 0) {
                    // без подложки скруглять нечего: рамка у края ряда не должна срезаться углами несуществующей панели
                    stripShape.addRect(stripL, qy - th, stripR, qy + ph0 + th, android.graphics.Path.Direction.CW);
                } else {
                    stripShape.addRoundRect(px, qy, px + pw, qy + ph0, rr, rr, android.graphics.Path.Direction.CW);
                    stripShape.addRect(px + rr, qy - th * 0.45f, px + pw - rr, qy + ph0 + th * 0.45f, android.graphics.Path.Direction.CW);     // по вертикали, вдали от углов, ничего не режется
                }
            }
            stripFl = fl;
            stripFr = fr;
            stripTw = tw;
            laneMask = new android.graphics.Paint[0];
            ensureMasks();
            for (int q = 0; q < lanes(); q++) applyStripMask(q, 0f);
            // стрелка стоит ровно посередине между краем панели и первой (последней) плиткой
            arrPx = px;
            arrPw = pw;
            placeArrows();
        }
        updateArrows();
        fadeStrip();
        FrameLayout.LayoutParams fl = (FrameLayout.LayoutParams) frost.getLayoutParams();
        fl.leftMargin = Math.round(px);
        fl.topMargin = Math.round(py);
        fl.width = Math.round(pw);
        fl.height = Math.round(ph0);
        // подложка большая и рисуется в несколько проходов с обрезкой по контуру: в готовом слое на каждом кадре движения это одна картинка.
        // Очень высокую (много рядов) в слой не берём — не всякая видеокарта осилит такую текстуру
        frost.setLayerType(fl.height <= 2 * H ? View.LAYER_TYPE_HARDWARE : View.LAYER_TYPE_NONE, null);
        frost.radius = panelRadius(pw, ph0);
        frost.setLayoutParams(fl);
        frost.setVisibility(prefs.noPanel() ? View.INVISIBLE : View.VISIBLE);
        boolean pt = prefs.panelTop();
        int mode = prefs.gridPin();
        float panelEnd = gridEnd + pad, panelH = 104 * s;
        setHdr.setVisibility(pt || !hdrsOn() ? View.GONE : View.VISIBLE);
        for (GlassView g : setTiles) show(g, !pt);
        // сетка стоит по центру (по настройке или потому, что «по ширине» уже не растягивается) — кнопки тоже по центру:
        // они бывают шире такой сетки, и от левого края первой плитки торчали бы вправо
        boolean midGroup = ctr || (gridOff > 0.5f && n >= cols);
        final float bw = 300 * s, bp = 324 * s, blockW = 2 * bp + bw;
        buttonsX = midGroup ? (W - blockW) / 2f : mx + gridOff;
        // appsH — видимая высота блока приложений: от названия до низа матовой панели
        float appsH = frostTop - barEnd() * s - topGap + ph;
        if (pt) {
            // нижней панели нет: ни заголовка, ни кнопок, ни отступа под ними — ниже матовой панели остаётся лишь небольшой край
            contentH = Math.round(panelEnd + END_PAD * s);
            float even = (winH - barEnd() * s - appsH) / 2f;     // «по центру»: над блоком и под ним поровну
            pinWant = mode == 0 ? 0 : Math.max(0, mode == 1 ? even - topGap : winH - vy - contentH);
        } else {
            // Симметрия — между самими блоками: просвет «верхние кнопки → приложения» равен просвету «приложения → настройки».
            // Отступ от нижних кнопок до края экрана не фиксирован: всё лишнее место уходит вниз.
            float rest = winH - barEnd() * s - appsH - setLabelH - panelH;      // на три просвета: два между блоками и нижний
            float below = botGap;       // не помещается — обычный отступ и прокрутка
            pinWant = 0;
            if (rest >= 2 * topGap + BOTTOM_PAD * s) {
                if (mode == 1) {        // «по центру»: все три просвета равны, но нижний не отбирает место у двух верхних
                    float g = Math.max(topGap, rest / 3f);
                    pinWant = g - topGap;
                    below = g + setLabelH;
                }
            } else {
                // обычные просветы не помещаются: оба сжимаются поровну, а блок приложений чуть поднимается
                float even = (rest - BOTTOM_PAD * s) / 2f;
                // без названия панель не должна наезжать на дату под часами
                float min = Math.max(30 * s, (52 + clockDrop()) * s - (frostTop - barEnd() * s - topGap));
                if (prefs.labelPos() == 2 && prefs.showClock()) min = Math.max(min, (52 + clockDrop()) * s);      // справа под датой стоят и надписи — выше неё не поднимаются
                // под плашкой спецвозможностей (в левом, самом высоком её месте) всегда остаётся просвет
                if (noticeStack() > 0) min = Math.max(min, (12 + noticeStack() + NOTICE_GAP) * s);
                if (even >= min) {
                    below = even + setLabelH;
                    pinWant = even - topGap;
                }
            }
            float panelY = panelEnd + below, hdrY = panelY - 46 * s;
            List<GlassView> ordered = buttons(false);
            moveTo(setHdr, labelX(buttonsX, blockW), hdrY);
            for (int i = 0; i < SET_COUNT; i++) moveTo(ordered.get(i), buttonsX + i * bp, panelY);
            for (int i = 0; i < SET_COUNT; i++) {
                GlassView g = ordered.get(i);
                RectF sl = slots.get(g);
                FrameLayout.LayoutParams bl = (FrameLayout.LayoutParams) g.getLayoutParams();
                int wi = Math.round(bw);
                if (sl != null && Math.abs(sl.width() - bw) > 0.5f) { slots.put(g, new RectF(sl.left, sl.top, sl.left + bw, sl.bottom)); }
                if (bl.width != wi) { bl.width = wi; g.setLayoutParams(bl); }
                moveTo(g, buttonsX + i * bp, panelY);
            }
            contentH = (int) (panelY + panelH + BOTTOM_PAD * s);
            if (mode == 2 && winH - vy - contentH > 0) pinWant = winH - vy - contentH;       // «снизу»: весь блок прижат к низу
        }
        moveTo(appsHdr, labelX(panelX + pad, panelW - 2 * pad), py - 48 * s);
        // ScrollView меряет содержимое без учёта заданной высоты (по самому нижнему элементу), поэтому нижний отступ задаём минимальной высотой
        applyPin();
        content.setMinimumHeight(contentH);
        ViewGroup.LayoutParams lp = content.getLayoutParams();
        lp.height = Math.max(contentH, Math.round(winH - vy - pinOff));
        content.setLayoutParams(lp);
        content.requestLayout();
    }

    private void show(Dialog d) {
        dialog = d;
        d.show();
    }

    // ------------------------------------------------------------ настройки / данные
    private String sigOf() {
        return prefs.hidden().toString() + prefs.order() + Folders.raw(prefs) + prefs.solid() + prefs.hideCity() + prefs.showDate() + prefs.showClock()
                + prefs.cols() + prefs.strip() + prefs.bgShown() + prefs.showSourceBtn() + prefs.showSearchBtn() + prefs.showVpnBtn() + prefs.showNetBtn() + prefs.showBluetoothBtn() + prefs.showGearBtn() + prefs.showWeather() + prefs.panelTop()
                + prefs.showTitle() + prefs.showHdrs() + prefs.clock12() + prefs.tileSize() + prefs.gridPin() + prefs.gridAlign() + prefs.glow() + prefs.readableText() + prefs.labelPos() + prefs.noPanel() + prefs.showNames() + prefs.titleSize() + prefs.anim() + prefs.lightMode() + prefs.showAppsBtn() + prefs.starPkg() + prefs.ramPkg() + prefs.showRamBtn() + prefs.stripCols() + prefs.buttonOrder(true) + prefs.buttonOrder(false);
    }

    /**
     * Вертикальная раскладка зависит от того, показаны ли название приложения и подписи категорий: скрытое место не остаётся пустым.
     * Без названия и подписей отступ от виджета погоды до матовой панели равен отступу от неё до нижних кнопок.
     */
    private void geom() {
        boolean ti = prefs.showTitle(), hd = hdrsOn();
        float f = titleF(), top;
        if (!ti) top = 194 + (hd ? 48 : clockDrop());
        else if (hd) top = 335 + (f > 1f ? 115 : 80) * (f - 1f);      // при крупном шрифте под названием больше места до подписи категории
        else {
            // подписей нет: панель начинается сразу под названием (низ выносных элементов букв плюс небольшой зазор)
            float titleTop = 197 + 56 * (f - 1f), box = 90 * Math.max(1f, prefs.titleK());
            top = titleTop + box / 2f + 0.586f * 68 * f + 12;
        }
        // отступ от плиток до края матовой панели; без подложки его нет, и краями блока становятся сами плитки
        pad = prefs.noPanel() ? 0 : (shapeBuilt != Prefs.SHAPE_BANNER ? 22 : 30) * s;
        vy = top * s - (gridTop() - pad);         // top — верх матовой панели от верха экрана, в условных пикселях
        frostTop = top * s;
        placeNotice();
        // видимый верх блока приложений: буквы названия, без него — подписи «Приложения», без подписей — сама панель
        float seen = ti ? 197 + 56 * (f - 1f) + 45 * Math.max(1f, prefs.titleK()) - CAPS_HALF * 68 * f
                : hd ? top - 30 - CAPS_HALF * 21 * UI.fs : top;
        topGap = (seen - barEnd()) * s;                  // видимый просвет под верхними кнопками
        setLabelH = (hd ? 28 + CAPS_HALF * 21 * UI.fs : 0) * s;     // от верха букв «Настройки» до нижних кнопок
        botGap = topGap + setLabelH;                        // под панелью виден такой же просвет, как под верхними кнопками
        applyPin();
    }

    /** Множитель размера названия приложения на главном экране: общий размер шрифта умножается на выбранное «меньше / стандарт / крупнее». */
    private float titleF() { return UI.fs * prefs.titleK(); }

    private float pinOff;       // на сколько сетка опущена вниз (положение «по центру» и «снизу»)
    private float pinWant;      // то же, посчитанное при последней раскладке плиток
    private int laidH;          // высота окна, по которой она посчитана
    private float pad, panelX, panelW, buttonsX;       // отступ внутри матовой панели, её место и левый край нижних кнопок

    /**
     * Сетку можно прижать к центру или низу экрана: весь блок (название, матовая панель, нижние кнопки) опускается на свободное место.
     * Если блок не помещается (много рядов), он стоит на своём обычном месте и прокручивается.
     */
    private void applyPin() {
        pinOff = contentH <= 0 ? 0 : pinWant;
        if (sv != null) {
            ViewGroup.LayoutParams lp = sv.getLayoutParams();
            lp.height = Math.round((root.getHeight() > 0 ? root.getHeight() : H) - vy - pinOff);
            moveTo(sv, 0, vy + pinOff);
        }
        if (sv instanceof FadeScroll) {
            float titleBottom = (197 + 56 * (titleF() - 1f) + 45 * Math.max(1f, prefs.titleK()) + 0.586f * 68 * titleF()) * s + pinOff;
            ((FadeScroll) sv).cut = prefs.showTitle() ? Math.max(0, Math.round(titleBottom - vy - pinOff)) : 0;
        }
        placeTitle();
        placeNotice();
    }

    /** Название выбранного приложения. Узкий блок (одна-две плитки) не должен уводить длинное название за край экрана. */
    private void placeTitle() {
        if (shelfTitle == null) return;
        float box = W - 2 * mx, x = panelW > 0 ? labelX(panelX + pad, panelW - 2 * pad) : mx;
        float text = shelfTitle.getPaint().measureText(shelfTitle.getText().toString());
        if (text < box) {
            float left = x + (box - text) * prefs.labelPos() / 2f;
            x += Math.max(0, mx - left) - Math.max(0, left + text - (W - mx));
        }
        // при крупном шрифте название чуть ниже, подальше от плашки
        moveTo(shelfTitle, x, 197 * s + 56 * (titleF() - 1f) * s + pinOff);
    }

    /**
     * Левый край надписи шириной во весь экран без полей. «Слева» — по левому краю блока (первой плитки или первой кнопки),
     * «по центру» — середина надписи над серединой блока, «справа» — по правому краю блока.
     * Блок сужается и расширяется вместе с числом плиток в ряду.
     */
    private float labelX(float blockLeft, float blockWidth) {
        int at = prefs.labelPos();      // 0 слева, 1 по центру, 2 справа: доля свободного места слева от надписи — 0, половина, всё
        return blockLeft + (blockWidth - (W - 2 * mx)) * at / 2f;
    }
    /** Название выбранного приложения и подписи категорий — по настройкам. */
    private void applyLabels() {
        shelfTitle.setVisibility(prefs.showTitle() ? View.VISIBLE : View.INVISIBLE);
        boolean hd = hdrsOn();
        int at = prefs.labelPos();
        int gr = at == 1 ? Gravity.CENTER : (at == 2 ? Gravity.RIGHT : Gravity.LEFT) | Gravity.CENTER_VERTICAL;
        shelfTitle.setGravity(gr);
        appsHdr.setGravity(gr);
        setHdr.setGravity(gr);
        appsHdr.setVisibility(hd ? View.VISIBLE : View.INVISIBLE);
        setHdr.setVisibility(hd ? View.VISIBLE : View.GONE);
    }

    private void applyPrefs() {
        sig = sigOf();
        hlGridR.glow = prefs.glow();
        setLiquidOn(prefs.liquid());
        geom();
        computeGrid();
        dateTv.setVisibility(prefs.dateShown() ? View.VISIBLE : View.GONE);
        show(weatherPill, prefs.showWeather());
        updateClock();
        layoutTop();
        fitWeather();
        applyLabels();
    }

    private void setLiquidOn(boolean on) {
        if (on == liquidOn) return;
        liquidOn = on;
        liquid.reset();
        rescale(root);
    }

    /** Режим выделения сменился: у всех кнопок и плиток заново ставится размер и перерисовывается фокус. */
    private void rescale(View v) {
        if (v instanceof GlassView) {
            v.animate().cancel();
            v.setScaleX(1f);
            v.setScaleY(1f);
            ((GlassView) v).applyFocusScale();
            v.invalidate();
        } else if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) rescale(g.getChildAt(i));
        }
    }

    /** Режим фона: 1 картинка, 2 видео, 3 сплошной цвет. Без файла — сплошной цвет. */
    private void applyBackground() {
        if (saver.covering != null) return;      // под заставкой фоновое видео не запускается
        int mode = prefs.bgShown();
        if (mode == 1 && !Bg.has(this)) mode = Prefs.BG_SOLID;
        if (mode == 2 && !Bg.hasVideo(this)) { mode = Prefs.BG_SOLID; fetchVideo(); }
        bg.setMode(mode);
        bg.setAccent(prefs.bgColor());
        if (mode == 2) {
            video.setVisibility(View.VISIBLE);
            video.setPlaylist(prefs.videoQueue() ? new AerialCatalog.Playlist(this, false) : null);
            video.swapTo(Bg.videoFile(this));       // при автосмене прежнее видео плавно растворяется в новое
            if (resumed) video.play();
        } else {
            video.stop();
            video.setVisibility(View.GONE);
        }
    }

    private static long videoFetchedAt;

    /** Видеофон с автосменой остался без файла (восстановили копию): ролик достаётся в фоне, пока виден сплошной цвет. */
    private void fetchVideo() {
        long now = android.os.SystemClock.elapsedRealtime();
        if (!prefs.wpActive() || AerialCatalog.pending || (videoFetchedAt != 0 && now - videoFetchedAt < 10 * 60 * 1000L)) return;
        videoFetchedAt = now;
        final android.content.Context app = getApplicationContext();
        Thread t = new Thread(() -> {
            boolean got = false;
            try { got = Bg.wpNext(app, new Prefs(app)); } catch (Throwable ignored) {}
            if (got) runOnUiThread(() -> { if (!isDestroyed()) applyBackground(); });
        }, "VideoRestore");
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    /** Открыта панель Bluetooth или идёт перестановка — заставка подождёт. */
    boolean saverBlocked() { return moving || (bluetooth != null && bluetooth.panelShown()); }

    private String namesBuilt;      // пользовательские имена, с которыми загружен список приложений

    private String namesLocale;
    private static boolean staleNames;
    private static String systemLocale() { return android.content.res.Resources.getSystem().getConfiguration().locale.toString(); }

    private int appsLoad, iconsBuilt;
    /** Уже загруженный список приложений (со значками и готовыми картинками плиток) или null, если он устарел. Папка берёт его,
     *  а не читает всё заново: чтение всех значков при каждом входе давало подлагивание видеофона. */
    static List<AppRepo.AppItem> knownApps() {
        MainActivity m = self;
        if (m == null || m.all.isEmpty() || staleNames || m.iconsBuilt != AppIcons.version || !m.prefs.appNamesRaw().equals(m.namesBuilt)) return null;
        return m.all;
    }

    private void loadApps() {
        final int generation = ++appsLoad;
        namesBuilt = prefs.appNamesRaw();
        iconsBuilt = AppIcons.version;
        namesLocale = systemLocale();
        if (resumed) staleNames = false;
        Weather.IO.execute(() -> {
            final List<AppRepo.AppItem> l = AppRepo.loadAll(this);
            runOnUiThread(() -> {
                if (generation != appsLoad) return;
                all = l;
                if (!prefs.starPkg().isEmpty() || !prefs.ramPkg().isEmpty()) layoutTop();        // название кнопки со звёздочкой и сама она зависят от списка
                if (deletePkg != null) {
                    boolean gone = System.currentTimeMillis() - deleteAt < 120000;
                    for (AppRepo.AppItem x : l) if (x.pkg.equals(deletePkg)) gone = false;
                    if (gone) pendingFocus = deleteIdx;     // как при скрытии: на место удалённого встало правое соседнее, у крайнего правого — левое
                    deletePkg = null;
                }
                Folders.forgetDeleted(MainActivity.this, prefs);
                applyApps();
                if (!ready) h.postDelayed(reveal, 60);      // после того как плитки разложатся по местам
            });
        });
    }

    private void applyApps() {
        visible = AppRepo.visible(all, prefs);
        // порядок запоминается с первого показа: иначе только что установленное приложение встаёт по алфавиту в середину, а не последним
        if (prefs.order().isEmpty() && !visible.isEmpty()) AppRepo.saveOrder(prefs, visible);
        computeLanes();
        computeGrid();
        computeLanes();       // число плиток в окне зависит от размера плиток
        rebuildTiles();
        layoutContent();
        sig = sigOf();
        // нижние кнопки при смене числа рядов съезжают вниз/вверх, а подсветка — отдельный вид и остаётся на прежнем месте:
        // если фокус на одной из них (не на плитке приложения), ведём подсветку за ней
        View cf = getCurrentFocus();
        if (cf != null && !(cf instanceof AppTile) && cf instanceof GlassView && cf.getParent() == content) moveHighlight(cf);
        if (pendingFocus >= 0 && !tiles.isEmpty()) {
            int fi = Math.min(pendingFocus, tiles.size() - 1);
            pendingFocus = -1;
            tiles.get(fi).requestFocus();
        } else if (getCurrentFocus() == null || !getCurrentFocus().isFocused() || (!userMoved && !tiles.isEmpty())) {
            if (!tiles.isEmpty()) tiles.get(0).requestFocus(); else weatherPill.requestFocus();
        }
    }

    private void rebuildTiles() {
        boolean hadFocus = getCurrentFocus() instanceof AppTile;
        String focusedPkg = hadFocus ? ((AppTile) getCurrentFocus()).item.pkg : null;
        int oldIdx = hadFocus ? tiles.indexOf(getCurrentFocus()) : -1;
        for (AppTile t : tiles) { content.removeView(t); slots.remove(t); if (t.tag != null) { content.removeView(t.tag); slots.remove(t.tag); } }
        tiles.clear();
        AppTile toFocus = null;
        for (int q = 0; q < laneF.length; q++) laneF[q] = stripOn() ? Math.max(0, Math.min(laneF[q], Math.max(0, laneN[q] - cols))) : 0;
        boolean sq = shapeBuilt != Prefs.SHAPE_BANNER, round = shapeBuilt == Prefs.SHAPE_ROUND;
        float rad = round ? Math.min(tw, th) / 2f : sq ? th * 0.23f : 22 * s;
        for (int i = 0; i < visible.size(); i++) {
            final AppRepo.AppItem it = visible.get(i);
            final AppTile t = new AppTile(this, it, prefs.tileColor());
            t.radius = rad;
            t.square = sq;
            t.round = round;
            t.lane = laneOf(i);
            t.setOnFocusChangeListener(focusL);
            t.setOnClickListener(v -> launch(it));
            t.setOnLongClickListener(v -> { appMenu(t); return true; });
            placeC(t, slotX(i), slotY(i), tw, th);
            if (prefs.showNames()) t.tag = placeC(new NameTag(this, it.label, s, th, prefs.titleK()), slotX(i), slotY(i) + th, tw, nameH());
            tiles.add(t);
            if (it.pkg.equals(focusedPkg)) toFocus = t;
        }
        hlGridR.bringToFront();       // кольцо должно лежать поверх только что добавленных плиток
        for (int qa = 0; qa < arrLs.size(); qa++) { arrLs.get(qa).bringToFront(); arrRs.get(qa).bringToFront(); }
        if (toFocus != null) toFocus.requestFocus();
        else if (hadFocus && oldIdx >= 0 && pendingFocus < 0) pendingFocus = oldIdx;      // приложение убрали (в т.ч. через ADB): выбор — на соседнее справа, а не на верхнюю капсулу
    }

    private void launch(final AppRepo.AppItem it) {
        if (it.isFolder()) { openFolder(it); return; }
        Dialog d = Parental.guard(this, prefs, it.pkg, it.label, () -> doLaunch(it));      // приложение под PIN-кодом — сначала спросим код
        if (d != null) show(d);
    }

    private boolean folderUp;

    private void openFolder(AppRepo.AppItem it) {
        returnPkg = null;
        earlyHome = -10000;
        folderUp = true;        // фон-видео продолжает идти под открытой папкой
        FolderActivity.shot = Backdrop.capture(this);       // тот же снимок и то же размытие, что у контекстных меню
        UI.start(this, new Intent(this, FolderActivity.class).putExtra("id", it.pkg.substring(Folders.TOKEN.length())));
    }

    private void doLaunch(AppRepo.AppItem it) {
        returnPkg = it.pkg;
        earlyHome = -10000;
        try {
            Intent i = new Intent(Intent.ACTION_MAIN).setComponent(it.component())
                    .addCategory(Intent.CATEGORY_LAUNCHER).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            startActivity(i);
        } catch (Throwable t) {
            Intent i = getPackageManager().getLeanbackLaunchIntentForPackage(it.pkg);
            if (i == null) i = getPackageManager().getLaunchIntentForPackage(it.pkg);
            if (i != null) UI.start(this, i); else UI.start(this, new Intent());
        }
    }

    private void appMenu(final AppTile t) {
        if (kidBlocked()) return;
        if (t.item.isFolder()) { folderMenu(t); return; }
        String[] items = new String[]{L.t("Открыть"), L.t("Переместить"), L.t("Добавить в папку"), L.t("Скрыть"), L.t("Удалить"), L.t("О приложении")};
        showOver(GlassDialog.menu(this, t.item.label, items, pick -> {
            int i = pick;
            switch (i) {
                case 0: launch(t.item); break;
                case 1: startMove(t); break;
                case 2: addToFolder(t); break;
                case 3: {
                    java.util.Set<String> hs = prefs.hidden();
                    hs.add(t.item.pkg);
                    prefs.setHidden(hs);
                    pendingFocus = Math.max(0, tiles.indexOf(t));      // выбор переходит на соседнее приложение (то, что встало на место скрытого)
                    applyApps();
                    break;
                }
                case 4:
                    deletePkg = t.item.pkg;
                    deleteIdx = Math.max(0, tiles.indexOf(t));
                    deleteAt = System.currentTimeMillis();
                    UI.start(this, new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + t.item.pkg)));
                    break;
                case 5:
                    returnPkg = t.item.pkg;         // «Домой» из окна «О приложении» возвращает на эту же плитку, а не на первую
                    earlyHome = -10000;
                    UI.start(this, new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + t.item.pkg)));
                    break;
            }
        }), prefs.showAppVersion() ? versionOf(t.item.pkg) : null);
    }

    // ------------------------------------------------------------ папки
    /** «Добавить в папку»: папок ещё нет — сразу спрашиваем название новой; есть — выбор папки или новая. */
    private void addToFolder(final AppTile t) {
        final String pkg = t.item.pkg;
        final List<Folders.F> fl = Folders.load(prefs);
        if (fl.isEmpty()) { newFolder(t); return; }
        String[] names = new String[fl.size() + 1];
        for (int i = 0; i < fl.size(); i++) names[i] = fl.get(i).name;
        names[fl.size()] = L.t("Новая папка…");
        showOver(GlassDialog.menu(this, L.t("Добавить в папку"), names, pick -> {
            if (pick >= fl.size()) { newFolder(t); return; }
            Folders.add(prefs, fl.get(pick).id, pkg);
            foldersChanged(Folders.TOKEN + fl.get(pick).id, tiles.indexOf(t));
        }), null);
    }

    private void newFolder(final AppTile t) {
        final String pkg = t.item.pkg;
        GlassDialog d = GlassDialog.input(this, L.t("Название папки"), L.t("Название папки"), "", text -> {
            Folders.F f = Folders.create(prefs, text, pkg);
            foldersChanged(f.token(), tiles.indexOf(t));
        });
        show(d);
    }

    private void folderMenu(final AppTile t) {
        final String id = t.item.pkg.substring(Folders.TOKEN.length());
        String[] items = new String[]{L.t("Открыть"), L.t("Переместить"), L.t("Переименовать"), L.t("Расформировать папку")};
        showOver(GlassDialog.menu(this, t.item.label, items, pick -> {
            switch (pick) {
                case 0: launch(t.item); break;
                case 1: startMove(t); break;
                case 2: show(GlassDialog.input(this, L.t("Название папки"), L.t("Название папки"), t.item.label, text -> {
                    Folders.rename(prefs, id, text);
                    foldersChanged(t.item.pkg, tiles.indexOf(t));
                })); break;
                case 3:
                    Folders.dissolve(prefs, id);
                    foldersChanged(null, tiles.indexOf(t));
                    break;
            }
        }), null);
    }

    /** Папки изменились: плитки строятся заново, выбор — на папку (если её уже нет, на то же место). */
    private void foldersChanged(String token, int idx) {
        pendingFocus = Math.max(0, idx);
        applyApps();
        if (token != null) for (int i = 0; i < tiles.size(); i++) if (tiles.get(i).item.pkg.equals(token)) { tiles.get(i).requestFocus(); break; }
    }

    private String versionOf(String pkg) {
        try {
            String v = getPackageManager().getPackageInfo(pkg, 0).versionName;
            return v == null ? null : v.length() > 24 ? v.substring(0, 23) + "…" : v;
        } catch (Exception e) { return null; }
    }

    /**
     * Меню плитки и значка рисуется в окне самого рабочего стола, а не отдельным системным окном:
     * на части телевизоров (Artel, Android 9) отдельное окно не появлялось, и экран выглядел зависшим.
     */
    private GlassView lookView;
    private void clearLook() {
        if (lookView != null) { lookView.lookFocused = false; lookView.invalidate(); lookView = null; }
    }

    private void showOver(GlassDialog d, String note) {
        d.setTitleNote(note);
        clearLook();
        View fv = getCurrentFocus();
        if (fv instanceof GlassView) { lookView = (GlassView) fv; lookView.lookFocused = true; lookView.invalidate(); }
        d.setOnDismissListener(x -> { clearLook(); freezeUnder(false); });
        dialog = d;
        freezeUnder(true);
        d.showDimmed(this);
    }

    /**
     * Меню плитки нарисовано в окне самого стола: без этого на каждый шаг выделения (а с видеофоном — и на каждый кадр)
     * заново рисовалось бы всё под ним. Пока меню открыто, плитки и фон держатся готовыми слоями; видео под ними играет.
     */
    private void freezeUnder(boolean on) {
        int type = on ? View.LAYER_TYPE_HARDWARE : View.LAYER_TYPE_NONE;
        bg.setLayerType(type, null);
        sv.setLayerType(type, null);
    }
    // ------------------------------------------------------------ перемещение приложений
    private static final int MOVE_ACCENT = 0xFFFFC53D;

    private GlassView[] buttonDefaults(boolean top) {
        return top ? new GlassView[]{btnSearch, btnSource, btnVpn, btnBluetooth, btnNet, btnApps, btnLauncher, btnGear, btnStar, btnRam} : setTiles;
    }

    private List<GlassView> buttons(boolean top) {
        if (movingButtons != null && movingTop == top) return new ArrayList<>(movingButtons);
        GlassView[] defaults = buttonDefaults(top);
        List<GlassView> ordered = new ArrayList<>();
        for (String id : prefs.buttonOrder(top)) try {
            int i = Integer.parseInt(id);
            if (i >= 0 && i < defaults.length && !ordered.contains(defaults[i])) ordered.add(defaults[i]);
        } catch (NumberFormatException ignored) {}
        if (top && !ordered.contains(btnStar)) ordered.add(0, btnStar);      // пока звёздочку не переставляли, она крайняя слева: шестерня остаётся с краю
        if (top && !ordered.contains(btnRam)) ordered.add(ordered.indexOf(btnStar) + 1, btnRam);
        for (GlassView g : defaults) if (!ordered.contains(g)) ordered.add(g);
        return ordered;
    }

    private boolean barButton(View v) { return v != null && (buttons(true).contains(v) || buttons(false).contains(v)); }

    private void buttonMenu(GlassView g) {
        if (kidBlocked()) return;
        boolean provider = g == btnVpn || g == btnSearch || g == btnSource || g == btnStar || g == btnRam;
        String[] items = g == btnLauncher ? new String[]{L.t("Переместить")} : provider && !(g == btnSource && ownSourceOnly()) ? new String[]{L.t("Переместить"), L.t("Скрыть"),
                g == btnSource ? L.t(prefs.srcOwnMenu() ? "Использовать системное меню источников" : "Использовать встроенное меню лаунчера")
                : L.t(g == btnVpn ? "Сменить VPN-клиент" : g == btnStar ? "Сменить приложение" : g == btnRam ? "Сменить провайдера очистки ОЗУ" : "Сменить провайдера поиска")}
                : new String[]{L.t("Переместить"), L.t("Скрыть")};
        showOver(GlassDialog.menu(this, g.title, items, i -> {
            if (i == 0) startButtonMove(g);
            else if (i == 1) hideButton(g);
            else if (g == btnSource) prefs.setSrcOwnMenu(!prefs.srcOwnMenu());
            else if (g == btnVpn) pickVpnClient(false);
            else if (g == btnStar) showOver(SettingsActivity.starMenu(this, prefs, all, () -> { layoutTop(); sig = sigOf(); }), null);
            else if (g == btnRam) { GlassDialog rd = SettingsActivity.ramMenu(this, prefs, all, () -> { layoutTop(); sig = sigOf(); }); if (rd != null) showOver(rd, null); }
            else onSearchClick(true);
        }), null);
    }

    private void hideButton(GlassView g) {
        if (g == btnLauncher) return;
        List<GlassView> row = buttons(true); for (int q = row.size() - 1; q >= 0; q--) if (row.get(q).getVisibility() != View.VISIBLE) row.remove(q);
        int at = row.indexOf(g);
        if (g == btnStar) prefs.setStarPkg("");
        else prefs.raw().edit().putBoolean((String) g.getTag(), g == btnSource).apply();
        layoutTop();
        row.remove(g);
        View next = !row.isEmpty() ? row.get(Math.max(0, Math.min(at, row.size() - 1)))
                : weatherPill.isShown() ? weatherPill : !tiles.isEmpty() ? tiles.get(0) : null;
        if (next != null) { next.requestFocus(); onFocused(next); }
        sig = sigOf();
    }

    private void startButtonMove(GlassView g) {
        if (moving || kidBlocked()) return;
        cancelOk();
        movingTop = g.getParent() == root;
        movingButtons = buttons(movingTop);
        movingButton = g; moving = true;
        g.setSelected(true); g.solidFocus = false; g.invalidate();
        hlTopR.tint = hlGridR.tint = 0xFFFFD27A;
        liquid.setAccent(MOVE_ACCENT);
        fadeNotice(); moveHighlight(g);
        setShelf(L.t("Перемещение: ") + g.title);
    }

    private void startMove(AppTile t) {
        moving = true;
        fadeNotice();
        movingTile = t;
        t.requestFocus();
        t.focusScale = 1.14f;
        instantScale(t);
        hlGrid.tint = 0xFFFFD27A; hlGridR.tint = 0xFFFFD27A;
        liquid.setAccent(MOVE_ACCENT);
        moveHighlight(t);
        shelfTitle.setText(L.t("Перемещение: ") + t.item.label);
        placeTitle();
    }

    private void instantScale(AppTile t) {
        boolean was = t.instantFocus;
        t.instantFocus = true;
        t.applyFocusScale();
        t.instantFocus = was;
    }

    private void endMove() {
        moving = false;
        cancelOk();
        fadeNotice();
        if (movingButton != null) {
            List<String> ids = new ArrayList<>();
            GlassView[] defaults = buttonDefaults(movingTop);
            for (GlassView g : movingButtons) for (int i = 0; i < defaults.length; i++)
                if (defaults[i] == g) ids.add(Integer.toString(i));
            prefs.setButtonOrder(movingTop, ids);
            movingButton.setSelected(false); movingButton.solidFocus = true; movingButton.invalidate();
            movingButton = null; movingButtons = null;
        }
        if (movingTile != null) {
            movingTile.focusScale = 1.08f;
            instantScale(movingTile);       // рамка встаёт сразу в новый размер, и плитка тоже: иначе плитка ещё 0,1 с «доезжает», а рамка уже стоит
        }
        for (HighlightView hv : hls()) { hv.tint = 0xFFFFFFFF; hv.settle(); }
        liquid.setAccent(0);
        if (movingTile != null) AppRepo.saveOrder(prefs, visible);
        sig = sigOf();
        movingTile = null;
        View f = getCurrentFocus();
        if (f != null) onFocused(f);
    }

    private boolean userMoved, longFired, swallowUp, okDown;
    private static boolean kcNotBack(KeyEvent e) { return e.getKeyCode() != KeyEvent.KEYCODE_BACK; }
    private Runnable longRun;

    private void cancelOk() {
        okDown = false;
        longFired = false;
        if (longRun != null) h.removeCallbacks(longRun);
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (!hasFocus) cancelOk();
        if (saver == null) return;
        if (hasFocus && resumed) {
            saver.arm();
            if (saverNow) { saverNow = false; saver.show(); }
        } else saver.stop();
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (bluetooth == null) return;
        if (code == 85) updateBluetooth();
        if (code == 85) bluetooth.openPanel();
        if (code == 86) bluetooth.searchResult();
    }

    @Override public boolean dispatchTouchEvent(android.view.MotionEvent e) {
        if (saver != null && e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) {
            boolean was = saver.hide(true);
            saver.arm();
            if (was) return true;
        }
        if (MouseNav.right(e, this::dispatchKeyEvent)) return true;        // правая кнопка мыши — «Назад»
        return super.dispatchTouchEvent(e);
    }

    /** Наведение мыши выбирает плитку или кнопку под курсором; пока плитку переносят или нет списка приложений — нет. */
    @Override public boolean dispatchGenericMotionEvent(android.view.MotionEvent e) {
        if (e.getActionMasked() == android.view.MotionEvent.ACTION_SCROLL && e.isFromSource(android.view.InputDevice.SOURCE_MOUSE) && wheel(e)) return true;
        if (!moving && ready && (saver == null || saver.covering == null) && Hover.handle(getWindow(), e)) return true;
        return super.dispatchGenericMotionEvent(e);
    }

    /** Колесо мыши над сеткой: в ленте — вправо/влево (вниз — вправо), в обычном режиме — вертикальная прокрутка. */
    private boolean wheel(android.view.MotionEvent e) {
        if (dialog != null && !moving && ready) return MouseNav.wheel(e, this::dispatchKeyEvent, false, getWindow());        // над сеткой открыто окно: колесо листает его пункты
        if (moving || !ready || dialog != null || (saver != null && saver.covering != null) || (bluetooth != null && bluetooth.panelShown())) return false;
        float v = e.getAxisValue(android.view.MotionEvent.AXIS_VSCROLL);
        if (v == 0) return true;
        int[] at = new int[2];
        View area = stripClip && frost != null && frost.getWidth() > 0 ? frost : sv;
        if (area == null) return false;
        area.getLocationInWindow(at);
        float x = e.getX(), y = e.getY();
        if (x < at[0] || y < at[1] || x > at[0] + area.getWidth() || y > at[1] + area.getHeight()) return false;
        if (stripClip) {
            if (!(getCurrentFocus() instanceof AppTile)) { if (!tiles.isEmpty()) tiles.get(0).requestFocus(); return true; }
            return MouseNav.wheel(e, this::dispatchKeyEvent, true);
        }
        if (sv == null || !(sv.canScrollVertically(1) || sv.canScrollVertically(-1))) return false;
        sv.smoothScrollBy(0, Math.round(-v * 160 * UI.scale(this)));
        return true;
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        if (MouseNav.dup(e)) return true;
        if (saver != null && saver.key(e)) { Wake.cancelHomeReturn(); return true; }
        if (bluetooth != null && bluetooth.panelShown()) {
            if (e.getKeyCode() == KeyEvent.KEYCODE_BACK) {
                if (e.getAction() == KeyEvent.ACTION_UP) bluetooth.back();
                return true;
            }
            return super.dispatchKeyEvent(e);
        }
        if (dialog instanceof GlassDialog && ((GlassDialog) dialog).inline() && e.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            if (e.getAction() == KeyEvent.ACTION_UP) dialog.dismiss();
            return true;
        }
        Wake.cancelHomeReturn();     // взяли пульт — сами решают, что на экране. Любое событие: первое нажатие после загрузки может прийти только отпусканием
        int code = e.getKeyCode();      // пока экран пуст, стрелки и ОК ни на что не действуют
        if (code == KeyEvent.KEYCODE_ALL_APPS) {        // кнопка «Все приложения» пульта, если прошивка отдаёт её самому приложению
            if (e.getAction() == KeyEvent.ACTION_UP) onPanelTile(0);
            return true;
        }
        if (e.getAction() == KeyEvent.ACTION_UP && code == moveExitKey) { moveExitKey = 0; swallowUp = false; cancelOk(); return true; }
        if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) moveExitKey = 0;
        if (!ready && (code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN || code == KeyEvent.KEYCODE_DPAD_LEFT
                || code == KeyEvent.KEYCODE_DPAD_RIGHT || code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER)) return true;
        if (e.getAction() == KeyEvent.ACTION_DOWN) userMoved = true;
        int dk = e.getKeyCode();
        if (e.getAction() == KeyEvent.ACTION_DOWN && dk >= KeyEvent.KEYCODE_DPAD_UP && dk <= KeyEvent.KEYCODE_DPAD_RIGHT) movedSinceHome = true;
        // выбор повели стрелками — следующее «Домой» снова вернёт на первую плитку
        if (resumed && e.getAction() == KeyEvent.ACTION_DOWN && dk >= KeyEvent.KEYCODE_DPAD_UP && dk <= KeyEvent.KEYCODE_DPAD_RIGHT) returnPkg = null;
        trackUnlockKeys(e);
        // Свой разбор «короткое / долгое нажатие ОК» на плитках: не зависит от того, как пульт шлёт повтор клавиши
        View fv = getCurrentFocus();
        int kc = e.getKeyCode();
        if (!moving && e.getAction() == KeyEvent.ACTION_DOWN
                && (kc == KeyEvent.KEYCODE_DPAD_LEFT || kc == KeyEvent.KEYCODE_DPAD_RIGHT) && (barButton(fv) || fv == weatherPill)) {
            List<GlassView> row = buttons(fv.getParent() == root);
            for (int q = row.size() - 1; q >= 0; q--) if (row.get(q).getVisibility() != View.VISIBLE) row.remove(q);
            int i = row.indexOf(fv), next = i + (kc == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1);
            if (next >= 0 && next < row.size()) row.get(next).requestFocus();
            else if (i == 0 && fv.getParent() == root && next < 0 && weatherPill.isShown()) weatherPill.requestFocus();
            return true;
        }
        // из верхнего ряда в сторону «в никуда» выбор не уходит: на список приложений — только кнопкой «Вниз»
        if (!moving && ((fv == topLast && kc == KeyEvent.KEYCODE_DPAD_RIGHT) || (fv == weatherPill && kc == KeyEvent.KEYCODE_DPAD_LEFT))) return true;
        // «бесконечная лента»: извне (кнопки сверху и снизу, плашки) выбор входит только в видимую плитку, а не в спрятанную за краем окна
        if (!moving && stripOn() && fv != null && !(fv instanceof AppTile) && e.getAction() == KeyEvent.ACTION_DOWN
                && kc >= KeyEvent.KEYCODE_DPAD_UP && kc <= KeyEvent.KEYCODE_DPAD_RIGHT) {
            View next = android.view.FocusFinder.getInstance().findNextFocus(root, fv, kc == KeyEvent.KEYCODE_DPAD_UP ? View.FOCUS_UP
                    : kc == KeyEvent.KEYCODE_DPAD_DOWN ? View.FOCUS_DOWN : kc == KeyEvent.KEYCODE_DPAD_LEFT ? View.FOCUS_LEFT : View.FOCUS_RIGHT);
            if (next instanceof AppTile) { stripEntry(fv, (AppTile) next).requestFocus(); return true; }
        }
        // «бесконечная лента»: влево и вправо по всей ленте, окно с плитками за выбором двигается само (см. onFocused)
        if (!moving && stripOn() && fv instanceof AppTile && e.getAction() == KeyEvent.ACTION_DOWN
                && (kc == KeyEvent.KEYCODE_DPAD_LEFT || kc == KeyEvent.KEYCODE_DPAD_RIGHT)) {
            int i = tiles.indexOf(fv), lq = laneOf(i), ls = laneS[lq], cnt = laneN[lq], to = i + (kc == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1);
            if (to < ls || to >= ls + cnt) to = prefs.cycle() ? (to < ls ? ls + cnt - 1 : ls) : i;
            if (to != i) tiles.get(to).requestFocus();
            return true;
        }
        // переход через край ряда (по вертикали выбор ходит как обычно): включено «Циклический переход» — по кругу внутри ряда,
        // выключено — на соседний ряд (вправо с последней плитки на первую плитку следующего ряда, влево — на последнюю предыдущего)
        if (!moving && fv instanceof AppTile && e.getAction() == KeyEvent.ACTION_DOWN
                && (kc == KeyEvent.KEYCODE_DPAD_LEFT || kc == KeyEvent.KEYCODE_DPAD_RIGHT)) {
            int i = tiles.indexOf(fv), rs = i / cols * cols, re = Math.min(rs + cols, tiles.size()) - 1, to = -1;
            boolean cyc = prefs.cycle();
            if (kc == KeyEvent.KEYCODE_DPAD_RIGHT && i == re) { if (cyc) to = rs; else if (re + 1 < tiles.size()) to = re + 1; else return true; }       // без цикла — на первую плитку следующего ряда, с самой последней остаёмся
            else if (kc == KeyEvent.KEYCODE_DPAD_LEFT && i == rs) to = cyc ? re : (rs > 0 ? rs - 1 : -1);
            if (to >= 0 && to != i) { tiles.get(to).requestFocus(); return true; }
            if (to < 0 && !cyc && (kc == KeyEvent.KEYCODE_DPAD_LEFT && i == 0)) return true;      // с первой плитки влево — остаёмся на ней
        }
        if (!moving && (fv instanceof AppTile || barButton(fv))) {
            final GlassView ft = (GlassView) fv;
            if (kc == KeyEvent.KEYCODE_MENU && ft instanceof AppTile) {
                if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) appMenu((AppTile) ft);
                return true;
            }
            if (kc == KeyEvent.KEYCODE_DPAD_CENTER || kc == KeyEvent.KEYCODE_ENTER || kc == KeyEvent.KEYCODE_NUMPAD_ENTER) {
                if (e.getAction() == KeyEvent.ACTION_DOWN) {
                    if (e.getRepeatCount() == 0) {
                        okDown = true;
                        longFired = false;
                        if (longRun != null) h.removeCallbacks(longRun);
                        longRun = () -> { if (ft.hasFocus()) { longFired = true; ft.performLongClick(); } };
                        h.postDelayed(longRun, 450);
                    } else if (okDown && !longFired) {            // повтор только своего нажатия
                        if (longRun != null) h.removeCallbacks(longRun);
                        longFired = true;
                        ft.performLongClick();
                    }
                } else if (e.getAction() == KeyEvent.ACTION_UP) {
                    if (longRun != null) h.removeCallbacks(longRun);
                    if (okDown && !longFired && !swallowUp && !e.isCanceled()) ft.performClick();
                    okDown = false;   // отпускание после заставки без нажатия в лаунчере — не запуск
                    longFired = false;
                    swallowUp = false;
                }
                return true;
            }
        }
        if (moving) {
            if (movingButton != null) {
                if (e.getAction() == KeyEvent.ACTION_DOWN) {
                    if (kc == KeyEvent.KEYCODE_DPAD_CENTER || kc == KeyEvent.KEYCODE_ENTER || kc == KeyEvent.KEYCODE_NUMPAD_ENTER || kc == KeyEvent.KEYCODE_BACK) {
                        if (e.getRepeatCount() == 0) { moveExitKey = kc; endMove(); }
                    } else if (kc == KeyEvent.KEYCODE_DPAD_LEFT || kc == KeyEvent.KEYCODE_DPAD_RIGHT) {
                        int i = movingButtons.indexOf(movingButton), step = kc == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1, to = i + step;
                        while (to >= 0 && to < movingButtons.size() && movingButtons.get(to).getVisibility() != View.VISIBLE) to += step;
                        if (to >= 0 && to < movingButtons.size()) {
                            View other = movingButtons.get(to);
                            movingButtons.set(i, movingButtons.get(to)); movingButtons.set(to, movingButton);
                            slide(java.util.Arrays.asList(movingButton, other), movingTop ? this::layoutTop : this::layoutContent);
                            moveHighlight(movingButton); glide(movingButton); ensureVisible(movingButton);
                        }
                    }
                }
                return true;
            }
            if (e.getAction() == KeyEvent.ACTION_DOWN) {
                int i = tiles.indexOf(movingTile), ni = i;
                switch (e.getKeyCode()) {
                    case KeyEvent.KEYCODE_DPAD_LEFT: ni = i - 1; if (ni < laneS[laneOf(i)]) ni = i; break;
                    case KeyEvent.KEYCODE_DPAD_RIGHT: ni = i + 1; if (ni >= laneS[laneOf(i)] + laneN[laneOf(i)]) ni = i; break;
                    case KeyEvent.KEYCODE_DPAD_UP: ni = stripOn() ? i : i - cols; break;
                    case KeyEvent.KEYCODE_DPAD_DOWN: ni = stripOn() ? i : i + cols; break;
                    case KeyEvent.KEYCODE_DPAD_CENTER:
                    case KeyEvent.KEYCODE_ENTER:
                    case KeyEvent.KEYCODE_BACK:
                        if (e.getRepeatCount() == 0) { moveExitKey = kc; endMove(); swallowUp = kcNotBack(e); }
                        return true;
                    default: return super.dispatchKeyEvent(e);
                }
                if (ni >= 0 && ni < tiles.size() && ni != i) {
                    visible.add(ni, visible.remove(i));
                    tiles.add(ni, tiles.remove(i));
                    slide(tiles, this::placeTiles);
                    moveHighlight(movingTile);
                    glide(movingTile);
                    ensureVisible(movingTile);
                }
            }
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    // ------------------------------------------------------------ фокус и подсветка
    private void moveHighlight(final View v) {
        RectF r = slots.get(v);
        if (r == null) return;
        // недоигравший переезд рамки (glide) иначе после остановки перетащит её на старое место
        for (HighlightView hv : hls()) { android.animation.Animator old = sliding.remove(hv); if (old != null) old.cancel(); }
        if (!v.isLaidOut()) {        // при запуске фокус ставится раньше, чем плитки размещены: подсветку покажем, когда будет готово
            for (HighlightView hv : hls()) hv.hide();
            v.post(() -> { if (v.hasFocus() && v.isLaidOut()) moveHighlight(v); });
            return;
        }
        // рамка строится по реальному (целому) положению плитки: слоты дробные, а сама плитка округляется отдельно по краям и размеру,
        // из-за чего рамка по высоте/ширине расходилась с плиткой на пиксель
        if (v.getLayoutParams() instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) v.getLayoutParams();
            if (lp.width > 0 && lp.height > 0) r = new RectF(lp.leftMargin, lp.topMargin, lp.leftMargin + lp.width, lp.topMargin + lp.height);
        }
        if (UI.tvos) {      // вместо рамок и белой таблетки за выделением летает стекло (LiquidGlass)
            for (HighlightView hv : hls()) hv.hide();
            return;
        }
        if (v instanceof GlassView) r.offset(((GlassView) v).focusOffset(), 0);
        boolean inGrid = v.getParent() == content;
        boolean pill = v instanceof GlassView && ((GlassView) v).solidFocus;
        // таблетка (кнопки, панель) лежит под самой кнопкой, а кольцо плитки — поверх неё, чтобы закрыть сглаженный край плитки
        HighlightView hl = pill ? (inGrid ? hlGrid : hlTop) : (inGrid ? hlGridR : hlTopR);
        liftPill(v);
        for (HighlightView hv : hls()) if (hv != hl) hv.hide();
        hl.solid = pill;
        float sc = v instanceof GlassView ? ((GlassView) v).focusScale : 1.08f;
        // рамка точно по краю увеличенной плитки, в целых пикселях: раньше +0.5*s с округлением вверх делало низ/право на пиксель больше
        int dx = Math.round(r.width() * (sc - 1f) / 2f), dy = Math.round(r.height() * (sc - 1f) / 2f);
        RectF t = new RectF(r.left - dx, r.top - dy, r.right + dx, r.bottom + dy);
        float rad = v instanceof GlassView ? ((GlassView) v).radius : 20 * s;
        hl.moveTo(t, Math.min(rad * (t.height() / r.height()), t.height() / 2f));
        // растёт только при переходе выделения: повторная расстановка рамки на том же месте её не «дёргает»
        if (UI.anim == Prefs.ANIM_SIMPLE && v != framed && sc > 1f) hl.pop(1f / sc);
        else if (UI.anim != Prefs.ANIM_SIMPLE || v != framed) hl.settle();
        framed = v;
    }
    private View framed;        // на чём стояла рамка в прошлый раз

    /**
     * Белый круг выбранной кнопки капсулы лежит поверх соседних значков, а не под ними: круг поднимается над всеми кнопками,
     * а выбранная — ещё выше круга. Меняется только порядок рисования (Z), порядок для пульта тот же.
     */
    private void liftPill(View v) {
        boolean up = v instanceof GlassView && ((GlassView) v).plain && v.getParent() == root;
        hlTop.setTranslationZ(up ? 1f : 0f);
        for (GlassView g : buttons(true)) if (g != null) g.setTranslationZ(up && g == v ? 2f : 0f);
    }

    /** Подкручивает прокрутку так, чтобы плитка с подсветкой целиком была видна. */
    private void ensureVisible(View v) {
        if (v instanceof AppTile) stripReveal(tiles.indexOf(v));
        RectF r = slots.get(v);
        if (r == null || v.getParent() != content) return;
        float pad = BOTTOM_PAD * s;
        int vh = Math.round(H - vy - pinOff), top = sv.getScrollY();
        if (root.getHeight() > 0) vh = Math.min(vh, Math.round(root.getHeight() - vy - pinOff));   // реально видимая область
        if (sv.getHeight() > 0) vh = Math.min(vh, sv.getHeight());
        int ch = Math.max(contentH, vh);
        int target = top;
        // сверху выбранной плитке нужно выйти из-под полосы, которую занимает название приложения
        float topPad = Math.max(pad, (sv instanceof FadeScroll ? ((FadeScroll) sv).cut : 0) + 28 * s);
        if (r.top - topPad < top) target = Math.round(r.top - topPad);
        else if (r.bottom + pad > top + vh) target = Math.round(r.bottom + pad - vh);
        if (r.top < 160 * s) target = 0;
        target = Math.max(0, Math.min(target, Math.max(0, ch - vh)));
        if (target != top) sv.scrollTo(0, target);
    }

    private void onFocused(View v) {
        if (v instanceof AppTile) stripReveal(tiles.indexOf(v));
        if (v instanceof GlassView) moveHighlight(v);
        ensureVisible(v);
        if (moving) return;
        if (v instanceof AppTile) {
            setShelf(((AppTile) v).item.label);
        } else if (v == btnNet) {
            setShelf(netTitle());
        } else if (v instanceof GlassView && ((GlassView) v).title != null) {
            setShelf(((GlassView) v).title);
        }
    }

    void hideHomeHighlight() { for (HighlightView hv : hls()) hv.hide(); }

    private void setShelf(String title) {
        if (!title.contentEquals(shelfTitle.getText())) {
            shelfTitle.setText(title);
            placeTitle();
        }
    }

    // ------------------------------------------------------------ часы и статус сети
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            updateClock();
            // пока стол на экране, раз в минуту сверяется только время последней проверки; в сеть — после запуска и дальше раз в 6 часов
            if (prefs.autoUpdate()) { updateNotice(); Update.auto(MainActivity.this, noticeRefresh); }      // выпуск могла найти и проверка в фоне
            long now = System.currentTimeMillis();
            h.postDelayed(this, 60000 - now % 60000 + 30);
        }
    };

    private void updateClock() {
        Date d = new Date();
        if (prefs.clock12()) {
            // 12-часовой формат: «7:05», а «AM/PM» — мелким шрифтом справа (ширину часов см. в layoutTop)
            String t = new SimpleDateFormat("h:mm", Locale.getDefault()).format(d);
            String ap = new SimpleDateFormat("a", Locale.US).format(d).toUpperCase(Locale.US);
            android.text.SpannableString sp = new android.text.SpannableString(t + " " + ap);
            sp.setSpan(new android.text.style.RelativeSizeSpan(CLOCK_AP), t.length(), sp.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            clock.setText(sp);
        } else {
            clock.setText(new SimpleDateFormat("HH:mm", Locale.getDefault()).format(d));
        }
        // начало записи сдвигается несколько раз в сутки (другая первая цифра, 9→10): тогда капсула пересаживается к часам
        if (capsule != null && prefs.showClock() && Math.abs(clockInk() - clockTextW) > 2) layoutTop();
        String ds = new SimpleDateFormat(L.en() ? "EEEE, MMMM d" : "EEEE, d MMMM", L.locale()).format(d);
        dateTv.setText(ds.toUpperCase(L.locale()));
    }

    private int fastPolls;

    /** После возврата на рабочий стол первые ~40 с проверяем сеть каждые 1,5 с (VPN поднимается не сразу), потом реже. */
    private void startNetPoll() {
        fastPolls = 27;
        h.removeCallbacks(netPoll);
        h.postDelayed(netPoll, 800);
    }

    private final Runnable netPoll = new Runnable() {
        @Override public void run() {
            updateBluetooth();
            updateNet();
            h.postDelayed(this, fastPolls-- > 0 ? 1500 : 4000);
        }
    };

    private void updateBluetooth() {
        if (bluetooth == null || !prefs.showBluetoothBtn()) return;
        applyBluetoothIcon(bluetooth.connected());
    }

    private void applyBluetoothIcon(boolean connected) {
        int icon = connected ? Icons.BLUETOOTH_CONNECTED : Icons.BLUETOOTH;
        if (btnBluetooth.icon != icon) { btnBluetooth.icon = icon; btnBluetooth.invalidate(); layoutTop(); }
    }

    /** Запасной признак VPN: поднятый туннельный интерфейс (tun/ppp/wg/tap). */
    private static boolean tunnelUp() {
        try {
            java.util.Enumeration<java.net.NetworkInterface> e = java.net.NetworkInterface.getNetworkInterfaces();
            while (e != null && e.hasMoreElements()) {
                java.net.NetworkInterface i = e.nextElement();
                String n = i.getName();
                if (i.isUp() && (n.startsWith("tun") || n.startsWith("ppp") || n.startsWith("wg") || n.startsWith("tap"))) return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private void registerNet() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            netCb = new ConnectivityManager.NetworkCallback() {
                @Override public void onAvailable(Network n) { h.post(() -> updateNet()); }
                @Override public void onLost(Network n) { h.post(() -> updateNet()); }
                @Override public void onCapabilitiesChanged(Network n, NetworkCapabilities c) { h.post(() -> updateNet()); }
            };
            cm.registerNetworkCallback(new NetworkRequest.Builder()
                    .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN).build(), netCb);
        } catch (Throwable ignored) {
            netCb = null;
        }
    }

    private void unregisterNet() {
        try {
            if (netCb != null) ((ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE)).unregisterNetworkCallback(netCb);
        } catch (Throwable ignored) {}
        netCb = null;
    }

    private String netTitle() {
        if (noInet) return vpn ? L.t("Нет доступа в интернет (проверьте VPN)") : L.t("Подключено, но нет доступа в интернет");
        return eth ? L.t("Проводное интернет-подключение") : wifi ? L.t("Беспроводное интернет-подключение") : L.t("Нет подключения");
    }

    private void updateNet() {
        if (!prefs.showNetBtn() && !prefs.showVpnBtn()) return;       // обе кнопки скрыты — сеть не опрашиваем
        boolean nv = false, ne = false, nw = false;
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            for (Network n : cm.getAllNetworks()) {
                NetworkCapabilities c = cm.getNetworkCapabilities(n);
                if (c == null) continue;
                if (c.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) nv = true;
                else if (c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                    if (c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) ne = true;
                    else if (c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) nw = true;
                }
            }
        } catch (Throwable ignored) {}
        if (!nv && tunnelUp()) nv = true;
        // активная сеть (при включённом VPN — это сам VPN) не прошла проверку доступа в интернет
        boolean bad = false;
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            Network an = cm.getActiveNetwork();
            NetworkCapabilities ac = an == null ? null : cm.getNetworkCapabilities(an);
            bad = (ne || nw || nv) && ac != null && !ac.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
        } catch (Throwable ignored) {}
        long now = android.os.SystemClock.elapsedRealtime();
        if (!bad) badSince = 0;
        else if (badSince == 0) badSince = now;
        // сразу после подключения система ещё проверяет сеть — ждём несколько секунд, чтобы значок не мигал
        boolean nn = bad && now - badSince >= 5000;
        if (bad && !nn) h.postDelayed(this::updateNet, 5200 - (now - badSince));
        boolean changed = nv != vpn || ne != eth || nw != wifi || nn != noInet;
        vpn = nv; eth = ne; wifi = nw; noInet = nn;
        if (!changed && btnNet.icon != 0 && slots.get(capsule).width() > 0 && btnNet.title != null) return;
        btnVpn.iconColor = vpn ? 0xFFFFFFFF : 0x66FFFFFF;
        btnVpn.title = vpn ? L.t("VPN включён") : L.t("VPN выключен");
        btnVpn.invalidate();
        btnVpn.postInvalidateOnAnimation();
        if (btnVpn.getParent() instanceof View) ((View) btnVpn.getParent()).invalidate();
        btnNet.icon = eth ? (noInet ? Icons.ETH_NOINET : Icons.ETH) : wifi ? (noInet ? Icons.WIFI_OFF : Icons.WIFI) : Icons.WIFI_OFF;
        btnNet.title = netTitle();
        btnNet.invalidate();
        layoutTop();
        View f = getCurrentFocus();
        if (f == btnNet || f == btnVpn) onFocused(f);      // подпись внизу обновляется сразу, не дожидаясь, пока уйдёшь и вернёшься
    }

    // ------------------------------------------------------------ поиск
    /** Поиск в выбранном приложении; выбор запоминается (повторно — долгое нажатие на лупу или настройки лаунчера). */
    private void onSearchClick(boolean forcePick) {
        final List<SearchHelper.Provider> ps = SearchHelper.find(this);
        if (ps.isEmpty()) {
            android.widget.Toast.makeText(this, L.t("Приложения для поиска не найдены. Установите приложение с поиском"), android.widget.Toast.LENGTH_LONG).show();
            return;
        }
        SearchHelper.Provider ch = forcePick ? null : SearchHelper.chosen(prefs, ps);
        if (ch != null) { SearchHelper.launch(this, ch); return; }
        show(GlassDialog.menu(this, L.t("Приложение для поиска"), SearchHelper.names(ps), ps.indexOf(SearchHelper.chosen(prefs, ps)), i -> {
            prefs.setSearchApp(ps.get(i).key());
            if (!forcePick) SearchHelper.launch(this, ps.get(i));
        }));
    }

    // ------------------------------------------------------------ VPN и источники сигнала
    private void onVpnClick() {
        String pkg = prefs.vpnPkg();
        boolean installed = false;
        if (!pkg.isEmpty()) {
            try { getPackageManager().getPackageInfo(pkg, 0); installed = true; } catch (Throwable ignored) {}
        }
        if (!installed) { pickVpnClient(true); return; }
        VpnControl.toggle(this, pkg, !vpn);
        startNetPoll();
    }

    /** Выбор клиента VPN прямо с главного экрана (долгое нажатие на ключ) — то же, что в настройках лаунчера. */
    private void pickVpnClient(boolean connect) {
        final List<AppRepo.AppItem> cl = VpnControl.clients(this, all);
        if (cl.isEmpty()) {
            android.widget.Toast.makeText(this, L.t("VPN-клиенты не найдены. Установите приложение и выберите его в настройках лаунчера"), android.widget.Toast.LENGTH_LONG).show();
            return;
        }
        String[] names = new String[cl.size()];
        int cur = 0;
        for (int i = 0; i < names.length; i++) {
            names[i] = cl.get(i).label;
            if (cl.get(i).pkg.equals(prefs.vpnPkg())) cur = i;
        }
        show(GlassDialog.menu(this, L.t("Клиент для VPN"), names, cur, i -> {
            prefs.setVpnPkg(cl.get(i).pkg);
            if (connect) VpnControl.toggle(this, cl.get(i).pkg, !vpn);
        }));
    }

    private boolean showSource() {
        return prefs.showSourceBtn();
    }

    /**
     * Системные панели выбора источника разных прошивок (компонент или действие). Перебираем по очереди и берём первую,
     * которая запустилась: у одного телевизора есть панель MediaTek, у другого Xiaomi, у третьего стандартная Google.
     */
    private static final String[][] SYSTEM_SOURCE_PANELS = {
            // действие + компонент (Xiaomi, панель из приложения Live TV: работает и при отключённом стоковом лаунчере)
            {"act+cmp", "com.android.tv.action.VIEW_INPUTS", "com.mitv.livetv", "com.mitv.livetv.input.SelectInputActivity"},
            // HyperOS (Xiaomi, китайская прошивка): отдельной панели источников нет, список входов живёт во вкладке «умной панели»,
            // которую система запускает долгим нажатием «Меню» командой SHOW_PANEL (по логам с ТВ finch); открывается сразу на вкладке источников
            {"svc", "com.xiaomi.mitv.smartpanel.action.SHOW_PANEL", "com.xiaomi.mitv.smartpanel"},
            {"xiaomi"},             // окно Xiaomi по широковещательной команде
            {"act", "com.android.tv.action.VIEW_INPUTS"},
            {"com.mediatek.wwtv.tvcenter", "com.mediatek.wwtv.tvcenter.nav.inputpanel.InputsPanelActivity"},
            {"act", "com.xiaomi.mitv.settings.INPUTSOURCE_POPUP"},
            {"act", "com.mitv.tvhome.atv.app.tv.INPUTSOURCE_POPUP"},
            {"com.formovie.fmmediaselect", "com.formovie.fmmediaselect.MainActivity"},
            {"com.google.android.tvlauncher", "com.google.android.tvlauncher.inputs.InputsPanelActivity"},
    };

    private boolean sendXiaomiSourcePopup() {
        try {
            getPackageManager().getPackageInfo("com.xiaomi.mitv.settings", 0);
            Intent popup = new Intent("com.xiaomi.mitv.settings.INPUTSOURCE_POPUP");
            // без получателя команда уходит в пустоту, а прежний код считал её удачной и своё меню не показывал
            if (getPackageManager().queryBroadcastReceivers(popup, 0).isEmpty()) return false;
            sendBroadcast(popup);
            return true;
        } catch (Throwable ignored) { return false; }
    }

    private boolean openSystemSourcePanel() {
        if (Inputs.hyperOs() && sendXiaomiSourcePopup()) return true;      // на HyperOS прежние способы выдают ошибку
        for (String[] p : SYSTEM_SOURCE_PANELS) {
            try {
                Intent i;
                if ("xiaomi".equals(p[0])) {
                    if (sendXiaomiSourcePopup()) return true;
                    continue;
                }
                if ("svc".equals(p[0])) {
                    Intent svc = new Intent(p[1]).setPackage(p[2]);
                    if (getPackageManager().queryIntentServices(svc, 0).isEmpty()) continue;
                    if (startService(svc) == null) continue;        // закрыта для сторонних приложений или не запустилась
                    return true;
                }
                if ("act+cmp".equals(p[0])) i = new Intent(p[1]).setClassName(p[2], p[3]);
                else if ("act".equals(p[0])) i = new Intent(p[1]);
                else i = new Intent().setClassName(p[0], p[1]);
                startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return true;
            } catch (Throwable ignored) {
                // такой панели в прошивке нет или она закрыта для сторонних приложений — пробуем следующую
            }
        }
        return false;
    }

    private boolean ownSourceOnly() { return Inputs.fireOs(this) || Inputs.yandex(this); }

    private void pickSource() {
        // сначала системное окно источников; своё меню лаунчера показываем, только если система его не открыла
        // на Fire OS и Яндекс ТВ системные окна не переключают входы из сторонних лаунчеров — там всегда своё меню
        if (!prefs.srcOwnMenu() && !ownSourceOnly() && openSystemSourcePanel()) return;
        final List<Inputs.Entry> inputs = Inputs.listForMenu(this);
        if (inputs.isEmpty()) {
            android.widget.Toast.makeText(this, L.t("Источники сигнала не найдены"), android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        String[] names = new String[inputs.size()];
        int[] kinds = new int[names.length];
        for (int i = 0; i < names.length; i++) {
            names[i] = inputs.get(i).label;
            kinds[i] = inputs.get(i).kind;
        }
        show(GlassDialog.menuIcons(this, L.t("Источник сигнала"), names, kinds, i -> {
            if (!Inputs.open(this, inputs.get(i).id, 0))
                android.widget.Toast.makeText(this, L.t("Не удалось переключить источник"), android.widget.Toast.LENGTH_SHORT).show();
        }));
    }

    // ------------------------------------------------------------ погода
    void maybeRefreshWeather() {
        if (!prefs.hasLocation() || (!prefs.showWeather() && !prefs.svOn("svWeather"))) return;       // погода нигде не показывается — в сеть не ходим
        if (wd == null || System.currentTimeMillis() - wd.fetched > 30 * 60 * 1000L) refreshWeather(false);
    }

    private void refreshWeather(final boolean toast) {
        Weather.refresh(this, new Weather.Callback<Weather.Data>() {
            @Override public void ok(Weather.Data d) {
                wd = d;
                weatherPill.invalidate();
                fitWeather();
                if (toast) android.widget.Toast.makeText(MainActivity.this, L.t("Погода обновлена"), android.widget.Toast.LENGTH_SHORT).show();
            }
            @Override public void fail(String m) {
                if (toast) android.widget.Toast.makeText(MainActivity.this, m, android.widget.Toast.LENGTH_LONG).show();
            }
        });
    }

    /** Две строки виджета. Город скрыт — на его месте состояние погоды, и точка-разделитель в верхней строке не нужна. */
    private String[] weatherLines(Weather.Pt p) {
        String status = p.desc == null ? "" : p.desc;
        // со скрытым городом это единственная строка с числом под крупной температурой — с единицами; иначе они не нужны
        String feel = p.feel == null ? "" : L.t("Ощущается как") + " " + (prefs.hideCity() ? Weather.temp(p.feel) : Weather.tempNumber(p.feel));
        String both = feel.isEmpty() ? status : status.isEmpty() ? feel : feel + " · " + status;
        if (!prefs.hideCity()) return new String[]{both, wd.city == null ? "" : wd.city};
        return feel.isEmpty() ? new String[]{status, ""} : new String[]{feel, status};
    }

    // Ширина виджета погоды по содержимому, крупнее значок и температура, текст по центру видимых букв.
    // Идея и расчёты — abekert, Pull Request «Fit the weather widget to its content».
    private static final float WEATHER_TEMP_SIZE = 0.67f;
    private static final float WEATHER_TEXT_SIZE = 0.28f;
    private static final float WEATHER_RIGHT_PADDING = 0.50f; // ещё около10px при1920x1080, независимо от шрифта
    private static final float WEATHER_TIGHT_PADDING = 0.30f;      // в тесноте тексту отдаётся и часть правого поля
    private static final float WEATHER_MIN_K = 0.70f;              // до какой доли уменьшаются значок и температура, прежде чем мельчает текст
    private static final float WEATHER_MIN_WIDTH = 6.95f;
    private static final float WEATHER_EXTRA = 0.10f;              // запас вправо сверх содержимого
    private final android.graphics.Rect weatherTextBounds = new android.graphics.Rect();

    /** Виджет растёт вправо по содержимому до капсулы (или часов), сохраняя между ними просвет. */
    private void fitWeather() {
        if (weatherPill == null || capsule == null) return;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) weatherPill.getLayoutParams();
        float height = lp.height;
        Paint paint = weatherPill.tp;
        float content;
        if (!prefs.hasLocation()) {
            content = height * 1.1f + Math.max(
                    measureWeatherText(paint, L.t("Погода"), height * 0.37f, GlassView.MED),
                    measureWeatherText(paint, L.t("Выберите город в настройках"), height * 0.26f, GlassView.REG));
        } else if (wd == null || wd.cur == null) {
            content = height * 0.5f + measureWeatherText(paint, L.t("Погода…"), height * 0.34f, GlassView.REG);
        } else {
            Weather.Pt p = wd.cur;
            float temp = measureWeatherText(paint, Weather.temp(p.t), height * WEATHER_TEMP_SIZE, GlassView.MED);
            String[] lines = weatherLines(p);
            float condition = measureWeatherText(paint, lines[0], height * WEATHER_TEXT_SIZE, GlassView.REG);
            float detail = measureWeatherText(paint, lines[1], height * WEATHER_TEXT_SIZE, GlassView.REG);
            content = height * 1.35f + temp + Math.max(condition, detail);
        }
        boolean bar = capsule.getVisibility() == View.VISIBLE;
        // без капсулы и часов справа свободно до самого поля экрана
        float edge = bar || prefs.showClock() ? slots.get(bar ? capsule : clock).left : W - mx;
        float available = edge - lp.leftMargin - 24 * s;
        int limit = Math.max(1, (int) available);
        // по содержимому плюс WEATHER_EXTRA вправо; меньше WEATHER_MIN_WIDTH (высот обычной таблетки) не бывает, чтобы не выглядеть огрызком.
        // Минимум от размера верхних кнопок не растёт: на «Крупном» виджет иначе занимал лишнее место
        float fit = content + Math.max(height * WEATHER_RIGHT_PADDING, content * WEATHER_EXTRA);
        int width = Math.min(limit, (int) Math.ceil(Math.max(height / topK * WEATHER_MIN_WIDTH, fit)));
        if (lp.width == width) return;
        lp.width = width;
        weatherPill.setLayoutParams(lp);
        RectF slot = slots.get(weatherPill);
        slot.right = slot.left + width;
        weatherPill.invalidate();
        if (weatherPill.isFocused()) moveHighlight(weatherPill);
    }

    private static float measureWeatherText(Paint paint, String text, float size, android.graphics.Typeface typeface) {
        paint.setTypeface(typeface);
        paint.setTextSize(size * UI.fs);
        return paint.measureText(text);
    }

    /** Две строки текста одним блоком: по центру высоты ставятся видимые края букв. */
    private void twoLines(Canvas c, GlassView v, float x, String a, float sa, int ca, String b, float sb, int cb, float mw) {
        float hh = v.getHeight(), f = UI.fs;
        float gap = 0.58f * (sa + sb) * hh * f;
        v.tp.setTypeface(GlassView.REG);
        float top = Float.POSITIVE_INFINITY, bottom = Float.NEGATIVE_INFINITY;
        if (!a.isEmpty()) {
            v.tp.setTextSize(hh * sa * f);
            v.tp.getTextBounds(a, 0, a.length(), weatherTextBounds);
            top = weatherTextBounds.top;
            bottom = weatherTextBounds.bottom;
        }
        if (!b.isEmpty()) {
            v.tp.setTextSize(hh * sb * f);
            v.tp.getTextBounds(b, 0, b.length(), weatherTextBounds);
            top = Math.min(top, gap + weatherTextBounds.top);
            bottom = Math.max(bottom, gap + weatherTextBounds.bottom);
        }
        float baseline = top <= bottom ? (hh - top - bottom) / 2f : hh / 2f;
        v.centerDots = true;
        v.text(c, a, x, baseline, hh * sa, ca, 1, Paint.Align.LEFT, mw);
        v.weatherLine = true;
        v.text(c, b, x, baseline + gap + 1f, hh * sb, cb, 1, Paint.Align.LEFT, mw);
        v.weatherLine = false;
        v.centerDots = false;
    }

    private void paintWeatherPill(Canvas c, GlassView v) {
        float hh = v.getHeight(), w = v.getWidth();
        boolean dark = v.isFocused() && v.solid();            // белая таблетка в фокусе — тёмный текст
        int main = dark ? 0xFF1B1B22 : 0xFFFFFFFF, sub = dark ? 0xFF55555F : 0xA6FFFFFF;
        if (!prefs.hasLocation()) {
            Icons.weather(c, "d_c1", hh * 0.58f, hh / 2f, hh * 0.3f, v.tp);
            twoLines(c, v, hh * 1.1f, L.t("Погода"), 0.37f, main, L.t("Выберите город в настройках"), 0.26f, sub, w - hh * 1.3f);
            return;
        }
        if (wd == null || wd.cur == null) {
            v.text(c, L.t("Погода…"), hh * 0.5f, hh * 0.64f, hh * 0.34f, dark ? main : 0xCCFFFFFF, 1, Paint.Align.LEFT, w);
            return;
        }
        Weather.Pt p = wd.cur;
        String t = Weather.temp(p.t);
        String[] lines = weatherLines(p);
        float tempW = measureWeatherText(v.tp, t, hh * WEATHER_TEMP_SIZE, GlassView.MED);
        float textWidth = Math.max(measureWeatherText(v.tp, lines[0], hh * WEATHER_TEXT_SIZE, GlassView.REG),
                measureWeatherText(v.tp, lines[1], hh * WEATHER_TEXT_SIZE, GlassView.REG));
        // справа много кнопок: сначала уменьшаются значок и температура, и только потом — шрифт двух строк
        float k = 1f, rightPad = WEATHER_RIGHT_PADDING;
        if (hh * (1.35f + rightPad) + tempW + textWidth > w) {
            rightPad = WEATHER_TIGHT_PADDING;
            k = Math.max(WEATHER_MIN_K, Math.min(1f, (w - hh * (0.46f + rightPad) - textWidth) / (hh * 0.89f + tempW)));
        }
        Icons.weather(c, p.icon, hh * (0.21f + 0.37f * k), hh * 0.475f, hh * 0.37f * k, v.tp);
        float x = hh * (0.21f + 0.89f * k);
        float tempSize = hh * WEATHER_TEMP_SIZE * k;
        v.tp.setTypeface(GlassView.MED);
        v.tp.setTextSize(tempSize * UI.fs);
        v.tp.getTextBounds(t, 0, t.length(), weatherTextBounds);
        v.text(c, t, x, hh / 2f - weatherTextBounds.exactCenterY(), tempSize, main, 2, Paint.Align.LEFT, 0);
        float x2 = x + v.tp.measureText(t) + hh * 0.25f, mw = w - x2 - hh * rightPad;
        if (mw <= 0) return;
        float textSize = WEATHER_TEXT_SIZE * Math.min(1f, Math.max(0.1f, mw - 1f) / Math.max(1f, textWidth));
        twoLines(c, v, x2, lines[0], textSize,
                dark ? main : 0xF2FFFFFF, lines[1], textSize, sub, mw);
    }
}
