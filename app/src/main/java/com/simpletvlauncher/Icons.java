package com.simpletvlauncher;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

/** Все иконки рисуются кодом — никаких внешних ресурсов. */
public final class Icons {
    public static final int GEAR = 1, WIFI = 2, ETH = 3, GRID = 5, LIST = 6, TUNE = 7,
            ETH_NOINET = 30, WIFI_OFF = 8, REFRESH = 10, IMAGE = 14, INPUT = 15, VPN = 16, SEARCH = 17, LOCK = 18,
            SRC_HDMI = 20, SRC_DP = 21, SRC_AV = 22, SRC_SVIDEO = 23, SRC_COMPONENT = 24,
            SRC_VGA = 25, SRC_DVI = 26, SRC_SCART = 27, SRC_TUNER = 28, EYE = 31, BLUETOOTH = 32, BLUETOOTH_CONNECTED = 33,
            BT_HEADPHONES = 34, BT_SPEAKER = 35, BT_GAMEPAD = 36, BT_REMOTE = 37,
            BT_KEYBOARD = 38, BT_MOUSE = 39, STAR = 40, RAM = 41;

    private Icons() {}

    private static final android.util.SparseArray<float[]> EDGES = new android.util.SparseArray<>();
    /** Visible ink, without the contrast halo; measured once per icon, independent of neighbours. */
    static float[] edges(int type) {
        float[] e = EDGES.get(type);
        if (e != null) return e;
        android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(192, 192, android.graphics.Bitmap.Config.ARGB_8888);
        shape(new Canvas(b), type, 96, 96, 64, new Paint(Paint.ANTI_ALIAS_FLAG), 0xFFFFFFFF);
        int[] pixels = new int[192 * 192]; b.getPixels(pixels, 0, 192, 0, 0, 192, 192);
        int lo = 192, hi = 0;
        for (int i = 0; i < pixels.length; i++) if ((pixels[i] >>> 24) >= 128) {
            lo = Math.min(lo, i % 192); hi = Math.max(hi, i % 192 + 1);
        }
        b.recycle();
        e = new float[]{(lo - 96) / 64f, (hi - 96) / 64f};
        EDGES.put(type, e); return e;
    }

    static android.graphics.Bitmap ethBmp, srcBmp, refreshBmp, vpnBmp, gearBmp, ramBmp;
    private static float vpnShift = Float.NaN, ethShift = Float.NaN; // центр видимого рисунка без прозрачных полей

    private static float shiftOf(android.graphics.Bitmap b) {
        int w = b.getWidth(), h = b.getHeight(), lo = w, hi = -1;
        int[] row = new int[w];
        for (int y = 0; y < h; y++) {
            b.getPixels(row, 0, w, 0, y, w, 1);
            for (int x = 0; x < w; x++) if ((row[x] >>> 24) > 40) { if (x < lo) lo = x; if (x > hi) hi = x; }
        }
        return hi < lo ? 0f : ((lo + hi + 1) / 2f - w / 2f) / w;
    }

    /**
     * Картинки значков живут в памяти дольше, чем держится плотность экрана: она меняется на ходу (другое разрешение вывода,
     * «размер элементов» в настройках), а процесс лаунчера остаётся. Картинка с прежней плотностью, нарисованная в новую,
     * растягивается от своего левого верхнего угла — так обводка разъезжалась со значком. Без плотности ничего не растягивается.
     */
    private static android.graphics.Bitmap exact(android.graphics.Bitmap b) {
        b.setDensity(android.graphics.Bitmap.DENSITY_NONE);
        return b;
    }

    /** Значки хранятся как векторные ресурсы (в несколько раз легче PNG); один раз рисуем их в картинку с запасом под 4K и смягчение углов (крупнее не нужно: лишние мегабайты ОЗУ), дальше всё как раньше. */
    private static android.graphics.Bitmap vector(android.content.Context c, int res, int w, int h) {
        try {
            android.graphics.drawable.Drawable d = c.getResources().getDrawable(res, null);
            android.graphics.Bitmap b = exact(android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888));
            d.setBounds(0, 0, w, h);
            d.draw(new Canvas(b));
            return b;
        } catch (Throwable t) { return null; }
    }

    // ---------- обводка: как у светлого текста, но по внешнему силуэту значка ----------
    private static float edge = 1f;                 // выступ обводки наружу, пиксели
    private static final Paint MASK = new Paint(Paint.ANTI_ALIAS_FLAG), RING = new Paint(Paint.FILTER_BITMAP_FLAG);
    private static final java.util.LinkedHashMap<String, android.graphics.Bitmap> RINGS =
            new java.util.LinkedHashMap<String, android.graphics.Bitmap>(32, 0.75f, true) {
                @Override protected boolean removeEldestEntry(java.util.Map.Entry<String, android.graphics.Bitmap> e) {
                    return size() > 64;
                }
            };

    /**
     * Кольцо вокруг значка. Значок (type, а при code != null — погодный) рисуется в картинку, силуэт раздвигается
     * на edge во все стороны, и из него вырезается сам значок: под ним тёмного нет, а внутри составных рисунков
     * (облако из кругов, шестерня) не появляется линий. Сила обводки следует прозрачности значка.
     */
    private static void outline(Canvas c, int type, String code, float cx, float cy, float r, int alpha) {
        if (alpha == 0 || r < 1) return;
        int half = (int) Math.ceil(r * 1.65f + edge) + 2, n = 2 * half + 1;
        int ix = (int) Math.floor(cx), iy = (int) Math.floor(cy);
        int qx = Math.round((cx - ix) * 4), qy = Math.round((cy - iy) * 4);     // положение внутри пикселя
        String key = type + ":" + code + ":" + Math.round(r * 4) + ":" + qx + qy;
        android.graphics.Bitmap ring;
        synchronized (RINGS) {
            ring = RINGS.get(key);
            if (ring == null) {
                android.graphics.Bitmap full = exact(android.graphics.Bitmap.createBitmap(n, n, android.graphics.Bitmap.Config.ARGB_8888));
                Canvas fc = new Canvas(full);
                if (code != null) weatherShape(fc, code, half + qx / 4f, half + qy / 4f, r, MASK);
                else shape(fc, type, half + qx / 4f, half + qy / 4f, r, MASK, 0xFFFFFFFF);
                android.graphics.Bitmap a = exact(full.extractAlpha());
                full.recycle();
                ring = exact(android.graphics.Bitmap.createBitmap(n, n, android.graphics.Bitmap.Config.ALPHA_8));
                Canvas rc = new Canvas(ring);
                Paint q = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
                q.setColor(0xFF000000);
                for (int i = 0; i < 8; i++) {
                    double an = i * Math.PI / 4;
                    rc.drawBitmap(a, (float) Math.cos(an) * edge, (float) Math.sin(an) * edge, q);
                }
                q.setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_OUT));
                rc.drawBitmap(a, 0, 0, q);
                a.recycle();
                RINGS.put(key, ring);
            }
        }
        RING.setColor(((UI.ICON_EDGE >>> 24) * alpha / 255) << 24);
        c.drawBitmap(ring, ix - half, iy - half, RING);
    }

    /** Значок интерфейса; светлый получает обводку. */
    public static void draw(Canvas c, int type, float cx, float cy, float r, Paint p, int color) {
        if (UI.light(color)) outline(c, type, null, cx, cy, r, color >>> 24);
        shape(c, type, cx, cy, r, p, color);
    }

    /** Погодная иконка по коду Gismeteo вида d_c2_r1_st / n_c1 / d, с обводкой. */
    public static void weather(Canvas c, String code, float cx, float cy, float r, Paint p) {
        if (code == null) code = "d";
        outline(c, 0, code, cx, cy, r, 255);
        weatherShape(c, code, cx, cy, r, p);
    }

    public static void init(android.content.Context c) {
        edge = Math.max(1f, UI.scale(c));
        if (refreshBmp == null) refreshBmp = vector(c, R.drawable.ic_refresh, 200, 200);
        if (gearBmp == null) gearBmp = vector(c, R.drawable.ic_gear, 192, 192);
        if (vpnBmp == null) vpnBmp = vector(c, R.drawable.ic_vpn, 320, 174);
        if (srcBmp == null) srcBmp = vector(c, R.drawable.ic_src, 160, 149);
        if (ethBmp == null) ethBmp = vector(c, R.drawable.ic_eth, 208, 176);
        if (ramBmp == null) ramBmp = vector(c, R.drawable.ic_ram, 256, 256);
    }

    // ---------- гладкая отрисовка растровых значков ----------
    private static final java.util.HashMap<String, android.graphics.Bitmap> SCALED = new java.util.HashMap<>();

    /** Уменьшение вдвое, пока не подойдёт размер: усреднение по площади, без «лесенки» от одного резкого сжатия. */
    private static android.graphics.Bitmap down(android.graphics.Bitmap src, int w, int h) {
        android.graphics.Bitmap cur = src;
        while (cur.getWidth() / 2 >= w && cur.getHeight() / 2 >= h) {
            cur = android.graphics.Bitmap.createScaledBitmap(cur, cur.getWidth() / 2, cur.getHeight() / 2, true);
        }
        if (cur.getWidth() != w || cur.getHeight() != h) cur = android.graphics.Bitmap.createScaledBitmap(cur, w, h, true);
        return cur;
    }

    /** Размытие по альфа-каналу прямоугольным окном (за краями — пусто). */
    private static void boxBlur(float[] a, int W, int H, int R) {
        float[] tmp = new float[Math.max(W, H) + 1];
        float inv = 1f / (2 * R + 1);
        for (int y = 0; y < H; y++) {
            float sum = 0;
            for (int x = 0; x <= R && x < W; x++) sum += a[y * W + x];
            for (int x = 0; x < W; x++) {
                tmp[x] = sum * inv;
                int add = x + R + 1, rem = x - R;
                if (add < W) sum += a[y * W + add];
                if (rem >= 0) sum -= a[y * W + rem];
            }
            for (int x = 0; x < W; x++) a[y * W + x] = tmp[x];
        }
        for (int x = 0; x < W; x++) {
            float sum = 0;
            for (int y = 0; y <= R && y < H; y++) sum += a[y * W + x];
            for (int y = 0; y < H; y++) {
                tmp[y] = sum * inv;
                int add = y + R + 1, rem = y - R;
                if (add < H) sum += a[add * W + x];
                if (rem >= 0) sum -= a[rem * W + x];
            }
            for (int y = 0; y < H; y++) a[y * W + x] = tmp[y];
        }
    }

    /** Скругляет острые углы значка: рисуем в 4-кратном размере, размываем, возвращаем чёткий край и сжимаем до нужного. */
    private static android.graphics.Bitmap soften(android.graphics.Bitmap src, int w, int h) {
        int S = 4, W = w * S, H = h * S;
        android.graphics.Bitmap big = down(src, W, H);
        int[] px = new int[W * H];
        big.getPixels(px, 0, W, 0, 0, W, H);
        float[] a = new float[W * H];
        for (int i = 0; i < a.length; i++) a[i] = (px[i] >>> 24) / 255f;
        boxBlur(a, W, H, Math.max(2, Math.round(W * 0.03f)));
        boxBlur(a, W, H, Math.max(2, Math.round(W * 0.02f)));
        for (int i = 0; i < a.length; i++) {
            float v = Math.max(0f, Math.min(1f, (a[i] - 0.5f) * 3.2f + 0.5f));
            px[i] = (Math.round(v * 255) << 24) | 0xFFFFFF;
        }
        android.graphics.Bitmap out = exact(android.graphics.Bitmap.createBitmap(W, H, android.graphics.Bitmap.Config.ARGB_8888));
        out.setPixels(px, 0, W, 0, 0, W, H);
        return down(out, w, h);
    }

    private static void drawBmp(Canvas c, android.graphics.Bitmap src, float cx, float cy, float w, float h, Paint p, int color, boolean soft) {
        int wi = Math.max(1, Math.round(w)), hi = Math.max(1, Math.round(h));
        String k = System.identityHashCode(src) + ":" + wi + "x" + hi + (soft ? "s" : "");
        android.graphics.Bitmap b;
        synchronized (SCALED) {
            b = SCALED.get(k);
            if (b == null) {
                b = soft ? soften(src, wi, hi) : down(src, wi, hi);
                SCALED.put(k, b);
            }
        }
        p.setStyle(Paint.Style.FILL);
        p.setFilterBitmap(true);
        p.setColorFilter(new android.graphics.PorterDuffColorFilter(color, android.graphics.PorterDuff.Mode.SRC_IN));
        c.drawBitmap(b, Math.round(cx - wi / 2f), Math.round(cy - hi / 2f), p);
        p.setColorFilter(null);
    }
    private static final RectF RF = new RectF();
    private static final Path PATH = new Path();
    private static final android.util.SparseArray<android.graphics.Bitmap> ACCESSORIES = new android.util.SparseArray<>();

    /** Вектор остаётся в коде; усреднение уменьшенного рисунка сглаживает тонкие линии и круглые кнопки. */
    private static void accessoryBitmap(Canvas c, int type, float x, float y, float r, Paint p, int color) {
        android.graphics.Bitmap b = ACCESSORIES.get(type);
        if (b == null) {
            b = exact(android.graphics.Bitmap.createBitmap(200, 200, android.graphics.Bitmap.Config.ARGB_8888));
            Paint vector = new Paint(Paint.ANTI_ALIAS_FLAG);
            vector.setColor(0xFFFFFFFF); vector.setStrokeCap(Paint.Cap.ROUND); vector.setStrokeJoin(Paint.Join.ROUND);
            accessory(new Canvas(b), type, 100, 100, 100, vector);
            ACCESSORIES.put(type, b);
        }
        drawBmp(c, b, x, y, 2*r, 2*r, p, color, false);
    }

    private static void accessory(Canvas c, int type, float x, float y, float r, Paint p) {
        c.save(); c.translate(x, y); c.scale(r * 0.85f, r * 0.85f);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(0.13f);
        switch (type) {
            case BLUETOOTH: case BLUETOOTH_CONNECTED: {
                c.scale(0.965f, 0.965f);        // высота как у Ethernet
                p.setStrokeWidth(0.19f);
                PATH.reset();
                PATH.moveTo(0, -0.93f); PATH.lineTo(0.56f, -0.46f); PATH.lineTo(-0.56f, 0.46f);
                PATH.moveTo(0, -0.93f); PATH.lineTo(0, 0.93f); PATH.lineTo(0.56f, 0.46f); PATH.lineTo(-0.56f, -0.46f);
                c.drawPath(PATH, p);
                if (type == BLUETOOTH_CONNECTED) {      // точки-ромбы по бокам
                    p.setStyle(Paint.Style.FILL);
                    PATH.reset();
                    for (int side = -1; side <= 1; side += 2) {
                        float at = side * 0.82f, d = 0.21f;
                        PATH.moveTo(at, -d); PATH.lineTo(at + d, 0); PATH.lineTo(at, d); PATH.lineTo(at - d, 0); PATH.close();
                    }
                    c.drawPath(PATH, p);
                }
                break;
            }
            case BT_HEADPHONES:
                RF.set(-0.75f,-0.85f,0.75f,0.75f); c.drawArc(RF,180,180,false,p);
                RF.set(-0.85f,-0.05f,-0.48f,0.8f); c.drawRoundRect(RF,0.15f,0.15f,p);
                RF.set(0.48f,-0.05f,0.85f,0.8f); c.drawRoundRect(RF,0.15f,0.15f,p); break;
            case BT_GAMEPAD:
                PATH.reset(); PATH.moveTo(-0.62f,-0.70f);
                PATH.cubicTo(-0.96f,-0.70f,-1.02f,-0.05f,-1.12f,0.50f);
                PATH.cubicTo(-1.20f,1.03f,-0.86f,1.04f,-0.57f,0.76f);
                PATH.lineTo(-0.38f,0.65f); PATH.lineTo(0.38f,0.65f); PATH.lineTo(0.57f,0.76f);
                PATH.cubicTo(0.86f,1.04f,1.20f,1.03f,1.12f,0.50f);
                PATH.cubicTo(1.02f,-0.05f,0.96f,-0.70f,0.62f,-0.70f);
                PATH.close(); c.drawPath(PATH,p);
                c.drawLine(-0.77f,-0.24f,-0.43f,-0.24f,p); c.drawLine(-0.60f,-0.41f,-0.60f,-0.07f,p);
                p.setStrokeWidth(0.10f);
                c.drawCircle(-0.26f,0.28f,0.11f,p); c.drawCircle(0.26f,0.28f,0.11f,p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(0.60f,-0.42f,0.075f,p); c.drawCircle(0.60f,-0.06f,0.075f,p);
                c.drawCircle(0.42f,-0.24f,0.075f,p); c.drawCircle(0.78f,-0.24f,0.075f,p);
                c.drawCircle(0,-0.24f,0.075f,p); break;      // кнопка в центре
            case BT_KEYBOARD:
                RF.set(-1,-0.6f,1,0.6f); c.drawRoundRect(RF,0.16f,0.16f,p);
                for(int i=0;i<5;i++) { c.drawPoint(-0.7f+i*0.35f,-0.25f,p); c.drawPoint(-0.7f+i*0.35f,0,p); }
                c.drawLine(-0.45f,0.3f,0.45f,0.3f,p); break;
            case BT_MOUSE:
                RF.set(-0.52f,-0.9f,0.52f,0.9f); c.drawRoundRect(RF,0.5f,0.5f,p);
                c.drawLine(0,-0.65f,0,-0.15f,p); break;
            case BT_SPEAKER:
                RF.set(-0.7f,-0.9f,0.7f,0.9f); c.drawRoundRect(RF,0.16f,0.16f,p);
                c.drawCircle(0,0.27f,0.4f,p); c.drawCircle(0,-0.5f,0.13f,p); break;
            case BT_REMOTE:
                p.setStrokeWidth(0.11f);
                RF.set(-0.47f,-1.05f,0.47f,1.05f); c.drawRoundRect(RF,0.2f,0.2f,p);
                c.drawCircle(0,0.37f,0.28f,p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(0,-0.83f,0.08f,p);
                for(int row=0;row<3;row++) for(int col=0;col<2;col++) c.drawCircle((col*2-1)*0.22f,-0.59f+row*0.25f,0.075f,p);
                c.drawCircle(0,0.37f,0.055f,p);
                for(int col=0;col<2;col++) c.drawCircle((col*2-1)*0.22f,0.83f,0.075f,p);
                break;
        }
        c.restore();
    }

    private static void shape(Canvas c, int type, float cx, float cy, float r, Paint p, int color) {
        if (type == ETH_NOINET) {
            // Ethernet с белой косой чертой (как у Wi-Fi без подключения): кабель подключён, а интернета нет
            shape(c, ETH, cx, cy, r, p, color);
            p.setShader(null);
            p.setColor(color);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeWidth(r * 0.16f);
            c.drawLine(cx - r * 0.8f, cy - r * 0.7f, cx + r * 0.8f, cy + r * 0.8f, p);
            p.setStyle(Paint.Style.FILL);
            return;
        }
        p.setShader(null);
        p.setColor(color);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        switch (type) {
            case BT_GAMEPAD: case BT_REMOTE: case BT_HEADPHONES: case BT_SPEAKER: case BT_KEYBOARD: case BT_MOUSE:
            case BLUETOOTH: case BLUETOOTH_CONNECTED:
                accessoryBitmap(c, type, cx, cy, r, p, color); break;
            case GEAR: {
                if (gearBmp != null) {
                    float h2 = r * 1.9f;
                    p.setStyle(Paint.Style.FILL);
                    p.setFilterBitmap(true);
                    p.setColorFilter(new android.graphics.PorterDuffColorFilter(color, android.graphics.PorterDuff.Mode.SRC_IN));
                    drawBmp(c, gearBmp, cx, cy, h2, h2, p, color, false);
                    p.setColorFilter(null);
                    break;
                }
                // сплошная шестерня с 6 скруглёнными зубцами и круглым отверстием
                p.setStyle(Paint.Style.FILL_AND_STROKE);
                p.setStrokeJoin(Paint.Join.ROUND);
                p.setStrokeWidth(r * 0.09f);
                Path body = new Path();
                body.addCircle(cx, cy, r * 0.63f, Path.Direction.CW);
                for (int i = 0; i < 6; i++) {
                    Path tooth = new Path();
                    RF.set(cx - r * 0.2f, cy - r * 0.95f, cx + r * 0.2f, cy - r * 0.45f);
                    tooth.addRoundRect(RF, r * 0.12f, r * 0.12f, Path.Direction.CW);
                    android.graphics.Matrix m = new android.graphics.Matrix();
                    m.setRotate(i * 60f, cx, cy);
                    tooth.transform(m);
                    body.op(tooth, Path.Op.UNION);
                }
                Path hole = new Path();
                hole.addCircle(cx, cy, r * 0.34f, Path.Direction.CW);
                body.op(hole, Path.Op.DIFFERENCE);
                c.drawPath(body, p);
                p.setStyle(Paint.Style.FILL);
                break;
            }
            case WIFI:
            case WIFI_OFF: {
                if (type == WIFI_OFF) p.setColor(ColorUtil.alpha(color, 90));
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(r * 0.17f);
                float by = cy + r * 0.55f;
                for (int i = 1; i <= 3; i++) {
                    float rr = r * 0.42f * i;
                    RF.set(cx - rr, by - rr, cx + rr, by + rr);
                    c.drawArc(RF, -135, 90, false, p);
                }
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(cx, by, r * 0.1f, p);
                if (type == WIFI_OFF) {
                    p.setColor(color);
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(r * 0.16f);
                    c.drawLine(cx - r * 0.8f, cy - r * 0.7f, cx + r * 0.8f, cy + r * 0.8f, p);
                }
                break;
            }
            case ETH: {
                // иконка пользователя (ic_eth.png) без изменений, только перекрашивается в цвет значка
                if (ethBmp != null) {
                    float h2 = r * 1.7f, w2 = h2 * ethBmp.getWidth() / ethBmp.getHeight();
                    if (Float.isNaN(ethShift)) ethShift = shiftOf(ethBmp);
                    cx -= ethShift * w2;
                    RF.set(cx - w2 / 2f, cy - h2 / 2f, cx + w2 / 2f, cy + h2 / 2f);
                    p.setStyle(Paint.Style.FILL);
                    p.setFilterBitmap(true);
                    p.setColorFilter(new android.graphics.PorterDuffColorFilter(color, android.graphics.PorterDuff.Mode.SRC_IN));
                    drawBmp(c, ethBmp, RF.centerX(), RF.centerY(), RF.width(), RF.height(), p, color, false);
                    p.setColorFilter(null);
                }
                break;
            }
            case VPN: {
                if (vpnBmp != null) {
                    float w2 = r * 2.1f, h2 = w2 * vpnBmp.getHeight() / vpnBmp.getWidth();
                    if (Float.isNaN(vpnShift)) vpnShift = shiftOf(vpnBmp);
                    cx -= vpnShift * w2;        // по центру ячейки — сам ключ, а не картинка с прозрачными полями
                    RF.set(cx - w2 / 2f, cy - h2 / 2f, cx + w2 / 2f, cy + h2 / 2f);
                    p.setStyle(Paint.Style.FILL);
                    p.setFilterBitmap(true);
                    p.setColorFilter(new android.graphics.PorterDuffColorFilter(color, android.graphics.PorterDuff.Mode.SRC_IN));
                    drawBmp(c, vpnBmp, RF.centerX(), RF.centerY(), RF.width(), RF.height(), p, color, true);
                    p.setColorFilter(null);
                    break;
                }
                // запасной вариант: три буквы «VPN»
                UI.crisp(p);
                p.setTypeface(GlassView.MED);
                p.setTextAlign(Paint.Align.CENTER);
                p.setTextSize(r * 1.05f);
                p.setLetterSpacing(0.02f);
                c.drawText("VPN", cx, cy + r * 0.33f, p);
                p.setLetterSpacing(0f);
                break;
            }
            case INPUT: {
                // иконка пользователя (ic_src.png) без изменений, только перекрашивается в цвет значка
                if (srcBmp != null) {
                    float h2 = r * 1.5f, w2 = h2 * srcBmp.getWidth() / srcBmp.getHeight();
                    RF.set(cx - w2 / 2f, cy - h2 / 2f, cx + w2 / 2f, cy + h2 / 2f);
                    p.setStyle(Paint.Style.FILL);
                    p.setFilterBitmap(true);
                    p.setColorFilter(new android.graphics.PorterDuffColorFilter(color, android.graphics.PorterDuff.Mode.SRC_IN));
                    drawBmp(c, srcBmp, RF.centerX(), RF.centerY(), RF.width(), RF.height(), p, color, false);
                    p.setColorFilter(null);
                    break;
                }
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(r * 0.16f);
                RF.set(cx - r * 0.85f, cy - r * 0.7f, cx + r * 0.85f, cy + r * 0.5f);
                c.drawRoundRect(RF, r * 0.14f, r * 0.14f, p);
                c.drawLine(cx - r * 0.3f, cy + r * 0.85f, cx + r * 0.3f, cy + r * 0.85f, p);
                c.drawLine(cx, cy + r * 0.5f, cx, cy + r * 0.85f, p);
                c.drawLine(cx - r * 0.45f, cy - r * 0.1f, cx + r * 0.3f, cy - r * 0.1f, p);
                c.drawLine(cx + r * 0.05f, cy - r * 0.38f, cx + r * 0.33f, cy - r * 0.1f, p);
                c.drawLine(cx + r * 0.05f, cy + r * 0.18f, cx + r * 0.33f, cy - r * 0.1f, p);
                break;
            }
            case SRC_HDMI: case SRC_DP: case SRC_AV: case SRC_SVIDEO: case SRC_COMPONENT:
            case SRC_VGA: case SRC_DVI: case SRC_SCART: case SRC_TUNER:
                source(c, type, cx, cy, r, p);
                break;
            case RAM: {
                // ракета (кнопка приложения очистки ОЗУ)
                if (ramBmp == null) break;
                float h2 = r * 1.74f;      // чуть меньше: с краю капсулы вокруг ракеты остаётся воздух без сдвигов
                p.setStyle(Paint.Style.FILL);
                p.setFilterBitmap(true);
                p.setColorFilter(new android.graphics.PorterDuffColorFilter(color, android.graphics.PorterDuff.Mode.SRC_IN));
                drawBmp(c, ramBmp, cx, cy, h2, h2, p, color, false);
                p.setColorFilter(null);
                break;
            }
            case STAR: {
                // звезда со скруглёнными лучами (кнопка своего приложения); координаты из рисунка 512×512, центр 256
                float k = r * 1.7f / 500f;
                c.save();
                c.translate(cx - 256 * k, cy - 260 * k);      // центр тяжести звезды ниже середины рисунка — чуть поднята
                c.scale(k, k);
                PATH.reset();
                PATH.moveTo(238, 33);
                PATH.cubicTo(245, 15, 267, 15, 274, 33);
                PATH.lineTo(334, 153); PATH.quadTo(339, 163, 351, 165);
                PATH.lineTo(486, 185); PATH.cubicTo(505, 188, 511, 205, 498, 219);
                PATH.lineTo(400, 314); PATH.quadTo(390, 323, 393, 336);
                PATH.lineTo(416, 470); PATH.cubicTo(419, 489, 404, 499, 388, 491);
                PATH.lineTo(268, 427); PATH.quadTo(256, 421, 244, 427);
                PATH.lineTo(124, 491); PATH.cubicTo(108, 499, 93, 489, 96, 470);
                PATH.lineTo(119, 336); PATH.quadTo(122, 323, 112, 314);
                PATH.lineTo(14, 219); PATH.cubicTo(1, 205, 7, 188, 26, 185);
                PATH.lineTo(161, 165); PATH.quadTo(173, 163, 178, 153);
                PATH.close();
                p.setStyle(Paint.Style.FILL);
                c.drawPath(PATH, p);
                c.restore();
                break;
            }
            case SEARCH: {
                // лупа: кольцо и ручка под 45°
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(r * 0.17f);
                float lr = r * 0.46f, lcx = cx - r * 0.13f, lcy = cy - r * 0.13f;
                c.drawCircle(lcx, lcy, lr, p);
                p.setStrokeWidth(r * 0.2f);
                float d = lr * 0.7071f;
                c.drawLine(lcx + d + r * 0.05f, lcy + d + r * 0.05f, cx + r * 0.78f, cy + r * 0.78f, p);
                break;
            }
            case LOCK: {
                // замок: дужка и корпус
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(r * 0.17f);
                RF.set(cx - r * 0.34f, cy - r * 0.86f, cx + r * 0.34f, cy - r * 0.18f);
                c.drawArc(RF, 180, 180, false, p);
                c.drawLine(cx - r * 0.34f, cy - r * 0.52f, cx - r * 0.34f, cy - r * 0.1f, p);
                c.drawLine(cx + r * 0.34f, cy - r * 0.52f, cx + r * 0.34f, cy - r * 0.1f, p);
                p.setStyle(Paint.Style.FILL);
                RF.set(cx - r * 0.62f, cy - r * 0.12f, cx + r * 0.62f, cy + r * 0.8f);
                c.drawRoundRect(RF, r * 0.16f, r * 0.16f, p);
                break;
            }
            case GRID: {
                p.setStyle(Paint.Style.FILL);
                float cell = r * 0.44f, gap = r * 0.14f, half = (3 * cell + 2 * gap) / 2f;
                for (int i = 0; i < 3; i++) {
                    for (int j = 0; j < 3; j++) {
                        float x = cx - half + i * (cell + gap), y = cy - half + j * (cell + gap);
                        RF.set(x, y, x + cell, y + cell);
                        c.drawRoundRect(RF, r * 0.08f, r * 0.08f, p);
                    }
                }
                break;
            }
            case LIST: {
                for (int i = -1; i <= 1; i++) {
                    float y = cy + i * r * 0.55f;
                    p.setStyle(Paint.Style.FILL);
                    c.drawCircle(cx - r * 0.7f, y, r * 0.11f, p);
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(r * 0.17f);
                    c.drawLine(cx - r * 0.38f, y, cx + r * 0.78f, y, p);
                }
                break;
            }
            case TUNE: {
                float[] ks = {-0.35f, 0.35f, -0.1f};
                for (int i = -1; i <= 1; i++) {
                    float y = cy + i * r * 0.55f;
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(r * 0.12f);
                    c.drawLine(cx - r * 0.8f, y, cx + r * 0.8f, y, p);
                    p.setStyle(Paint.Style.FILL);
                    c.drawCircle(cx + ks[i + 1] * r, y, r * 0.2f, p);
                }
                break;
            }
            case IMAGE: {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(r * 0.15f);
                RF.set(cx - r * 0.8f, cy - r * 0.6f, cx + r * 0.8f, cy + r * 0.6f);
                c.drawRoundRect(RF, r * 0.14f, r * 0.14f, p);
                PATH.reset();
                PATH.moveTo(cx - r * 0.7f, cy + r * 0.5f);
                PATH.lineTo(cx - r * 0.2f, cy - r * 0.05f);
                PATH.lineTo(cx + r * 0.15f, cy + r * 0.3f);
                PATH.lineTo(cx + r * 0.4f, cy + r * 0.05f);
                PATH.lineTo(cx + r * 0.7f, cy + r * 0.5f);
                c.drawPath(PATH, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(cx + r * 0.38f, cy - r * 0.25f, r * 0.1f, p);
                break;
            }
            case EYE: {
                // открытый глаз: контур-миндалина и радужка, всё линиями и кругом (ни картинок, ни памяти)
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(r * 0.17f);
                PATH.reset();
                PATH.moveTo(cx - r * 1.4f, cy);
                PATH.cubicTo(cx - r * 0.7f, cy - r * 1.0f, cx + r * 0.7f, cy - r * 1.0f, cx + r * 1.4f, cy);
                PATH.cubicTo(cx + r * 0.7f, cy + r * 1.0f, cx - r * 0.7f, cy + r * 1.0f, cx - r * 1.4f, cy);
                PATH.close();
                c.drawPath(PATH, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(cx, cy, r * 0.46f, p);
                break;
            }
            case REFRESH: {
                if (refreshBmp != null) {
                    float h2 = r * 1.9f;
                    RF.set(cx - h2 / 2f, cy - h2 / 2f, cx + h2 / 2f, cy + h2 / 2f);
                    p.setStyle(Paint.Style.FILL);
                    p.setFilterBitmap(true);
                    p.setColorFilter(new android.graphics.PorterDuffColorFilter(color, android.graphics.PorterDuff.Mode.SRC_IN));
                    drawBmp(c, refreshBmp, RF.centerX(), RF.centerY(), RF.width(), RF.height(), p, color, true);
                    p.setColorFilter(null);
                    break;
                }
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(r * 0.16f);
                RF.set(cx - r * 0.6f, cy - r * 0.6f, cx + r * 0.6f, cy + r * 0.6f);
                c.drawArc(RF, -60, 280, false, p);
                p.setStyle(Paint.Style.FILL);
                PATH.reset();
                PATH.moveTo(cx + r * 0.3f, cy - r * 0.95f);
                PATH.lineTo(cx + r * 0.85f, cy - r * 0.35f);
                PATH.lineTo(cx + r * 0.1f, cy - r * 0.25f);
                PATH.close();
                c.drawPath(PATH, p);
                break;
            }
            default:
                break;
        }
    }

    // ---------- значки типов разъёмов (источники сигнала) ----------
    private static void plug(Canvas c, float cx, float cy, float r, Paint p, float... pts) {
        PATH.reset();
        for (int i = 0; i < pts.length; i += 2) {
            float x = cx + pts[i] * r, y = cy + pts[i + 1] * r;
            if (i == 0) PATH.moveTo(x, y); else PATH.lineTo(x, y);
        }
        PATH.close();
        p.setStyle(Paint.Style.STROKE);
        c.drawPath(PATH, p);
    }

    private static void dots(Canvas c, float cx, float cy, float r, Paint p, float y, float x0, float x1, int n, float rad) {
        p.setStyle(Paint.Style.FILL);
        for (int i = 0; i < n; i++) {
            float x = n == 1 ? (x0 + x1) / 2f : x0 + (x1 - x0) * i / (n - 1);
            c.drawCircle(cx + x * r, cy + y * r, rad * r, p);
        }
    }

    private static void ring(Canvas c, float x, float y, float rad, Paint p) {
        p.setStyle(Paint.Style.STROKE);
        c.drawCircle(x, y, rad, p);
    }

    private static void source(Canvas c, int type, float cx, float cy, float r, Paint p) {
        p.setStrokeWidth(r * 0.17f);
        p.setStyle(Paint.Style.STROKE);
        switch (type) {
            case SRC_HDMI:
                plug(c, cx, cy, r, p, -1.1f, -0.5f, 1.1f, -0.5f, 1.1f, 0.1f, 0.7f, 0.55f, -0.7f, 0.55f, -1.1f, 0.1f);
                c.drawLine(cx - 0.6f * r, cy + 0.02f * r, cx + 0.6f * r, cy + 0.02f * r, p);
                break;
            case SRC_DP:
                plug(c, cx, cy, r, p, -1.1f, -0.5f, 1.1f, -0.5f, 1.1f, 0.05f, 0.6f, 0.55f, -1.1f, 0.55f);
                c.drawLine(cx - 0.6f * r, cy + 0.02f * r, cx + 0.6f * r, cy + 0.02f * r, p);
                break;
            case SRC_AV:
                ring(c, cx, cy, r * 0.72f, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(cx, cy, r * 0.24f, p);
                break;
            case SRC_SVIDEO:
                ring(c, cx, cy, r * 0.78f, p);
                dots(c, cx, cy, r, p, 0.22f, -0.36f, 0.36f, 2, 0.1f);
                dots(c, cx, cy, r, p, -0.28f, -0.2f, 0.2f, 2, 0.1f);
                break;
            case SRC_COMPONENT:
                ring(c, cx - 0.82f * r, cy, r * 0.34f, p);
                ring(c, cx, cy, r * 0.34f, p);
                ring(c, cx + 0.82f * r, cy, r * 0.34f, p);
                break;
            case SRC_VGA:
                plug(c, cx, cy, r, p, -1.1f, -0.5f, 1.1f, -0.5f, 0.8f, 0.55f, -0.8f, 0.55f);
                dots(c, cx, cy, r, p, -0.14f, -0.6f, 0.6f, 5, 0.09f);
                dots(c, cx, cy, r, p, 0.2f, -0.42f, 0.42f, 4, 0.09f);
                break;
            case SRC_DVI:
                RF.set(cx - 1.1f * r, cy - 0.5f * r, cx + 1.1f * r, cy + 0.5f * r);
                c.drawRoundRect(RF, r * 0.15f, r * 0.15f, p);
                c.drawLine(cx - 0.62f * r, cy - 0.22f * r, cx - 0.62f * r, cy + 0.22f * r, p);
                dots(c, cx, cy, r, p, -0.12f, -0.2f, 0.7f, 4, 0.09f);
                dots(c, cx, cy, r, p, 0.2f, -0.2f, 0.7f, 4, 0.09f);
                break;
            case SRC_SCART:
                RF.set(cx - 1.1f * r, cy - 0.5f * r, cx + 1.1f * r, cy + 0.5f * r);
                c.drawRoundRect(RF, r * 0.15f, r * 0.15f, p);
                c.drawLine(cx - 0.8f * r, cy, cx + 0.8f * r, cy, p);
                break;
            case SRC_TUNER: {
                float oy = cy - 0.1f * r;
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(cx, oy, r * 0.15f, p);
                p.setStyle(Paint.Style.STROKE);
                c.drawLine(cx, oy, cx, cy + 0.85f * r, p);
                c.drawLine(cx - 0.4f * r, cy + 0.85f * r, cx + 0.4f * r, cy + 0.85f * r, p);
                for (int k = 0; k < 2; k++) {
                    float rad = r * (0.45f + 0.4f * k);
                    RF.set(cx - rad, oy - rad, cx + rad, oy + rad);
                    c.drawArc(RF, -40, 80, false, p);
                    c.drawArc(RF, 140, 80, false, p);
                }
                break;
            }
            default:
                break;
        }
        p.setStyle(Paint.Style.FILL);
    }

    /**
     * Видимые границы значка погоды в долях r от его центра: у разных состояний рисунок смещён по-разному,
     * а крупный значок надо ставить ровно по краю и по середине соседнего текста.
     */
    static void weatherBounds(String code, RectF out) {
        if (code == null) code = "d";
        int cl = 0;
        boolean precip = false, storm = false;
        for (String t : code.split("_")) {
            if (t.equals("st")) storm = true;
            else if (t.startsWith("rs") && t.length() == 3) precip |= t.charAt(2) > '0';
            else if (t.startsWith("c") && t.length() == 2) cl = t.charAt(1) - '0';
            else if ((t.startsWith("r") || t.startsWith("s")) && t.length() == 2) precip |= t.charAt(1) > '0';
        }
        boolean cloud = cl > 0 || precip || storm;
        if (!cloud) {                                       // солнце с лучами или месяц
            if (code.startsWith("n")) out.set(-0.58f, -0.58f, 0.58f, 0.58f);
            else out.set(-1.0f, -1.0f, 1.0f, 1.0f);
            return;
        }
        float ox = cl < 3 ? 0.1f : 0f, oy = precip || storm ? -0.12f : 0.1f;
        float bottom = oy + (storm ? 1.24f : precip ? 0.96f : 0.48f);
        out.set(-0.66f + ox, -0.54f + oy, 0.78f + ox, bottom);
        if (cl < 3) out.union(-0.84f, -0.84f, 0.08f, 0.08f);
    }

    private static void weatherShape(Canvas c, String code, float cx, float cy, float r, Paint p) {
        boolean night = code.startsWith("n");
        int cl = 0, rain = 0, snow = 0, mix = 0;
        boolean storm = false;
        for (String t : code.split("_")) {
            if (t.equals("st")) storm = true;
            else if (t.startsWith("rs") && t.length() == 3) mix = t.charAt(2) - '0';
            else if (t.startsWith("c") && t.length() == 2) cl = t.charAt(1) - '0';
            else if (t.startsWith("r") && t.length() == 2) rain = t.charAt(1) - '0';
            else if (t.startsWith("s") && t.length() == 2) snow = t.charAt(1) - '0';
        }
        boolean precip = rain + snow + mix > 0;
        boolean hasCloud = cl > 0 || precip || storm;
        p.setShader(null);
        p.setStrokeCap(Paint.Cap.ROUND);

        if (cl < 3) {
            float sx = hasCloud ? cx - r * 0.38f : cx, sy = hasCloud ? cy - r * 0.38f : cy;
            float sr = hasCloud ? r * 0.46f : r * 0.58f;
            if (night) {
                PATH.reset();
                Path a = new Path(), b = new Path();
                a.addCircle(sx, sy, sr, Path.Direction.CW);
                b.addCircle(sx + sr * 0.55f, sy - sr * 0.3f, sr * 0.85f, Path.Direction.CW);
                PATH.op(a, b, Path.Op.DIFFERENCE);
                p.setStyle(Paint.Style.FILL);
                p.setColor(0xFF6F9CFF);
                c.drawPath(PATH, p);
            } else {
                p.setStyle(Paint.Style.FILL);
                p.setColor(0xFFFFC83D);
                c.drawCircle(sx, sy, sr, p);
                if (!hasCloud) {
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(r * 0.1f);
                    for (int i = 0; i < 8; i++) {
                        double an = i * Math.PI / 4;
                        float cs = (float) Math.cos(an), sn = (float) Math.sin(an);
                        c.drawLine(sx + cs * sr * 1.3f, sy + sn * sr * 1.3f, sx + cs * sr * 1.65f, sy + sn * sr * 1.65f, p);
                    }
                }
            }
        }
        if (hasCloud) {
            float ox = cl < 3 ? r * 0.1f : 0, oy = precip || storm ? -r * 0.12f : r * 0.1f;
            p.setStyle(Paint.Style.FILL);
            p.setColor(cl >= 3 || precip || storm ? 0xFFB7BFCC : 0xFFF2F5FA);
            float x = cx + ox, y = cy + oy;
            c.drawCircle(x - r * 0.32f, y + r * 0.12f, r * 0.34f, p);
            c.drawCircle(x + r * 0.02f, y - r * 0.08f, r * 0.46f, p);
            c.drawCircle(x + r * 0.46f, y + r * 0.16f, r * 0.32f, p);
            RF.set(x - r * 0.62f, y + r * 0.1f, x + r * 0.78f, y + r * 0.48f);
            c.drawRoundRect(RF, r * 0.19f, r * 0.19f, p);
            float py = y + r * 0.62f;
            if (rain + mix > 0) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(r * 0.09f);
                p.setColor(0xFF6EB6FF);
                for (int i = 0; i < 3; i++) {
                    float lx = x - r * 0.35f + i * r * 0.34f;
                    c.drawLine(lx, py, lx - r * 0.12f, py + r * 0.3f, p);
                }
            }
            if (snow + mix > 0) {
                p.setStyle(Paint.Style.FILL);
                p.setColor(0xFFFFFFFF);
                for (int i = 0; i < 3; i++) {
                    float lx = x - r * 0.3f + i * r * 0.32f;
                    c.drawCircle(lx, py + (i % 2) * r * 0.2f + r * 0.08f, r * 0.08f, p);
                }
            }
            if (storm) {
                p.setStyle(Paint.Style.FILL);
                p.setColor(0xFFFFD84A);
                PATH.reset();
                PATH.moveTo(x + r * 0.05f, py - r * 0.05f);
                PATH.lineTo(x - r * 0.18f, py + r * 0.28f);
                PATH.lineTo(x, py + r * 0.28f);
                PATH.lineTo(x - r * 0.1f, py + r * 0.62f);
                PATH.lineTo(x + r * 0.25f, py + r * 0.18f);
                PATH.lineTo(x + r * 0.07f, py + r * 0.18f);
                PATH.close();
                c.drawPath(PATH, p);
            }
        }
    }
}
