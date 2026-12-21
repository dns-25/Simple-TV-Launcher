package com.simpletvlauncher;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/** Snapshot of the activity under a dialog, blurred on two levels (panel: soft, buttons: stronger). */
final class Backdrop {
    private Backdrop() {}
    volatile Bitmap soft, hard;
    View decor;
    int dw, dh;
    private int cx, cw;           // размытая часть экрана: только середина по ширине, где бывают окна (так и быстрее считать)
    private static final float CROP_L = 0.15f, CROP_W = 0.70f;
    /** Идёт снимок окна: фон-видео рисует вместо себя свой кадр (TextureView в снимок не попадает). */
    static boolean capturing;
    private static final Paint BP = new Paint(Paint.FILTER_BITMAP_FLAG);
    private static final Path PATH = new Path();
    private static final RectF R = new RectF();
    private static final int[] A = new int[2], B = new int[2];

    // Подложка меню из самого фона (кадр видео, картинка или сплошной цвет): маленькая картинка считается мгновенно и один раз
    // на фон, а не снимком окна (живое видео в него не попадает, а плитки приложений только грязнят цвет).
    private static final int STILL_DOWN = 16;
    private static Bitmap stillSoft, stillHard;
    private static String stillKey = "";

    static String stillKey(int w, int h, int dimAlpha, int sat, Bitmap frame) {
        return w + "x" + h + ":" + dimAlpha + ":" + sat + ":" + System.identityHashCode(frame);
    }

    static synchronized void ensureStill(Bitmap frame, int w, int h, int dimAlpha, int sat) {
        String key = stillKey(w, h, dimAlpha, sat, frame);
        if (key.equals(stillKey) && stillSoft != null) return;
        try {
            Bitmap b = Bitmap.createBitmap(Math.max(8, w / STILL_DOWN), Math.max(8, h / STILL_DOWN), Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            c.drawColor(0xFF07050B);
            float sc = Math.max(b.getWidth() / (float) frame.getWidth(), b.getHeight() / (float) frame.getHeight());
            android.graphics.Matrix m = new android.graphics.Matrix();
            m.setScale(sc, sc);
            m.postTranslate((b.getWidth() - frame.getWidth() * sc) / 2f, (b.getHeight() - frame.getHeight() * sc) / 2f);
            Paint sp = new Paint(BP);
            if (sat < 100) {
                android.graphics.ColorMatrix cm = new android.graphics.ColorMatrix();
                cm.setSaturation(sat / 100f);
                sp.setColorFilter(new android.graphics.ColorMatrixColorFilter(cm));
            }
            c.drawBitmap(frame, m, sp);
            if (dimAlpha > 0) c.drawColor(dimAlpha << 24);
            stillSoft = smooth(blur(b, 1));
            stillHard = smooth(blur(b, 2));
            stillKey = key;
        } catch (Throwable ignored) { stillSoft = null; stillHard = null; stillKey = ""; }
    }

    /** Размытый кадр самого фона (без плиток) под скруглённой панелью в окне поверх рабочего стола; false — кадра ещё нет. */
    static synchronized boolean drawStill(View v, Canvas c, float w, float h, float radius, int alpha, int screenW, int screenH) {
        if (stillSoft == null) return false;
        v.getLocationOnScreen(A);
        R.set(0, 0, w, h);
        PATH.reset();
        PATH.addRoundRect(R, radius, radius, Path.Direction.CW);
        int sc = c.save();
        c.clipPath(PATH);
        c.translate(-A[0], -A[1]);
        BP.setAlpha(alpha);
        c.drawBitmap(stillSoft, null, new RectF(0, 0, screenW, screenH), BP);
        BP.setAlpha(255);
        c.restoreToCount(sc);
        return true;
    }

    static synchronized boolean hasStill(String key) { return key.equals(stillKey) && stillSoft != null; }

    /** Подложка взята из готового кадра видео: тёмной вуали под стеклом нужно меньше, иначе меню выглядят непрозрачными. */
    private boolean fromStill;
    private int layer;               // сколько окон лежит под этим (0 — под ним только рабочий стол и обои)
    private boolean mainScreen;       // снимок сделан на главном экране (меню плиток и папки); в настройках и «Все приложения» подложка непрозрачная

    int shade() { return fromStill ? (mainScreen ? 0x42000000 : 0x32000000) : 0x73000000; }       // на главном экране над видеофоном вуаль гуще (0x42 вместо 0x32)

    static Backdrop capture(Activity a) {
        Backdrop b = new Backdrop();
        b.captureFrom(a);
        return b;
    }

    /** Обои сменились, пока окно открыто: тот же объект получает новый снимок, ссылки из кнопок остаются. */
    void retake(Activity a) { captureFrom(a); }

    private void captureFrom(Activity a) {
        soft = null; hard = null; decor = null; fromStill = false; mainScreen = a instanceof MainActivity || a instanceof FolderActivity;
        try {
            View d = a.getWindow().getDecorView();
            int w = d.getWidth(), h = d.getHeight();
            if (w <= 0 || h <= 0) return;
            boolean folder = a instanceof FolderActivity;       // меню внутри папки: фон тот же, что у рабочего стола под ней
            BgView bg = Frost.bg != null && (Frost.bg.getContext() == a || folder) ? Frost.bg : null;
            cx = Math.round(w * CROP_L); cw = Math.round(w * CROP_W);
            Bitmap b = Bitmap.createBitmap(Math.max(8, cw / CAP_DOWN), Math.max(8, h / CAP_DOWN), Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            c.scale(b.getWidth() / (float) cw, b.getHeight() / (float) h);
            c.translate(-cx, 0);
            capturing = true;
            try { d.draw(c); } finally { capturing = false; }
            int lv = Math.min(3, GlassDialog.layersUnder(a) + (a instanceof FolderActivity ? 1 : 0));
            layer = lv;
            Bitmap s = smooth(blur(b, 2 + 2 * lv), 300), hd = smooth(blur(b, 4 + 3 * lv), 300);     // сквозь стекло угадываются плитки, но без резких краёв
            if (bg != null && bg.stillReady()) {        // цвет самого фона (кадр видео / картинка / сплошной цвет) поверх снимка
                int ta = 135;
                tint(s, stillSoft, CROP_L, CROP_W, ta);
                tint(hd, stillHard, CROP_L, CROP_W, ta);
                fromStill = true;
            }
            soft = desaturate(s);
            hard = desaturate(hd);
            decor = d; dw = w; dh = h;
        } catch (Throwable t) { soft = null; hard = null; decor = null; }
    }

    private static final int CAP_DOWN = 8;
    private static final Paint TP = new Paint(Paint.FILTER_BITMAP_FLAG);

    private static void tint(Bitmap dst, Bitmap color, float fromX, float part, int alpha) {
        if (color == null) return;
        TP.setAlpha(alpha);
        android.graphics.Rect src = new android.graphics.Rect(Math.round(color.getWidth() * fromX), 0, Math.round(color.getWidth() * (fromX + part)), color.getHeight());
        new Canvas(dst).drawBitmap(color, src, new RectF(0, 0, dst.getWidth(), dst.getHeight()), TP);
    }

    /** Меню чуть спокойнее самого фона по цвету (насыщенность как у фона). */
    private static Bitmap desaturate(Bitmap src) {
        return src;         // насыщенность 1,0 ничего не меняла, а копия картинки с фильтром лишний раз грузила главный поток при открытии окна
    }
    boolean has() { return soft != null && decor != null; }

    void draw(View v, Canvas c, float w, float h, float radius, boolean strong) {
        Bitmap bm = strong ? hard : soft;
        if (bm == null || decor == null) return;
        View parent = (View) v.getParent();
        parent.getLocationOnScreen(A);
        A[0] += v.getLeft() + Math.round(v.getTranslationX()) - parent.getScrollX();
        A[1] += v.getTop() + Math.round(v.getTranslationY()) - parent.getScrollY();
        decor.getLocationOnScreen(B);
        R.set(0, 0, w, h);
        PATH.reset();
        PATH.addRoundRect(R, radius, radius, Path.Direction.CW);
        int sc = c.save();
        c.clipPath(PATH);
        c.translate(B[0] - A[0], B[1] - A[1]);
        if (!strong && fromStill && mainScreen) BP.setAlpha(242);        // на главном экране панель 95%, кнопки непрозрачные
        c.drawBitmap(bm, null, new RectF(cx, 0, cx + cw, dh), BP);
        BP.setAlpha(255);
        c.restoreToCount(sc);
    }

    /**
     * Маленькая размытая картинка при растяжении на весь экран даёт видимые «пиксели». Поэтому её один раз увеличивают вдвое-вчетверо
     * с фильтрацией (до ~500 точек по ширине) и сглаживают ещё одним проходом: края блоков исчезают, а само размытие остаётся лёгким.
     */
    static Bitmap smooth(Bitmap src) { return smooth(src, 400); }

    static Bitmap smooth(Bitmap src, int minW) {
        Bitmap b = src;
        for (int k = 0; k < 2 && b.getWidth() < minW; k++) b = Bitmap.createScaledBitmap(b, b.getWidth() * 2, b.getHeight() * 2, true);
        if (b == src) return b;
        int w = b.getWidth(), h = b.getHeight();
        int[] px = new int[w * h];
        b.getPixels(px, 0, w, 0, 0, w, h);
        line(px, w, h, 2, true);
        line(px, w, h, 2, false);
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        out.setPixels(px, 0, w, 0, 0, w, h);
        return out;
    }

    static Bitmap blur(Bitmap src, int r) {
        int w = src.getWidth(), h = src.getHeight();
        int[] px = new int[w * h];
        src.getPixels(px, 0, w, 0, 0, w, h);
        for (int pass = 0; pass < 3; pass++) { line(px, w, h, r, true); line(px, w, h, r, false); }
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        out.setPixels(px, 0, w, 0, 0, w, h);
        return out;
    }

    private static void line(int[] px, int w, int h, int r, boolean horiz) {
        int n = horiz ? w : h, m = horiz ? h : w;
        int[] buf = new int[n];
        int win = 2 * r + 1;
        for (int j = 0; j < m; j++) {
            int sr = 0, sg = 0, sb = 0;
            for (int k = -r; k <= r; k++) {
                int p = px[idx(Math.max(0, Math.min(n - 1, k)), j, w, horiz)];
                sr += (p >> 16) & 255; sg += (p >> 8) & 255; sb += p & 255;
            }
            for (int i = 0; i < n; i++) {
                buf[i] = 0xFF000000 | ((sr / win) << 16) | ((sg / win) << 8) | (sb / win);
                int add = px[idx(Math.min(n - 1, i + r + 1), j, w, horiz)];
                int rem = px[idx(Math.max(0, i - r), j, w, horiz)];
                sr += ((add >> 16) & 255) - ((rem >> 16) & 255);
                sg += ((add >> 8) & 255) - ((rem >> 8) & 255);
                sb += (add & 255) - (rem & 255);
            }
            for (int i = 0; i < n; i++) px[idx(i, j, w, horiz)] = buf[i];
        }
    }

    private static int idx(int i, int j, int w, boolean horiz) { return horiz ? j * w + i : i * w + j; }
}
