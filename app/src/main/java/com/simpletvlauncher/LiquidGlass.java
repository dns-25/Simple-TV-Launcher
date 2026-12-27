package com.simpletvlauncher;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.Choreographer;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;

/**
 * «Жидкое стекло» (анимации в стиле tvOS): одна стеклянная пластина на окно, которая на пружинах перелетает
 * за выделением — по плиткам, кнопкам, строкам меню и настроек.
 *
 * Пружина своя (без AndroidX), жёсткая: без «желе» и отставания. Лицензия: assets/licenses.txt.
 *
 * Пластина лежит в наложении (overlay) окна и на разметку экранов не влияет. Перед выводом кадра она смотрит, где сейчас
 * выбранный элемент: прокрутку повторяет точно, а смену элемента или его места проходит пружиной.
 * Пока всё стоит на месте, ни одного кадра не запрашивается.
 */
final class LiquidGlass extends View implements Choreographer.FrameCallback, ViewTreeObserver.OnPreDrawListener,
        ViewTreeObserver.OnWindowFocusChangeListener {
    /** Увеличение выбранной плитки и длительности. */
    static final float SCALE = 1.10f;
    /** Перелёт размера плитки: без отскока, слабый, сильный (сильный — как в версии 1.7, слабый — вдвое меньше). */
    private static final float[] OVERSHOOT = {0f, 0.9f, 1.4f};
    static float overshoot() { return OVERSHOOT[UI.bounce]; }
    static final int TILE_IN = 120, TILE_OUT = 70;
    private static final int FADE_IN = 80, FADE_OUT = 70;
    /** Пружина: перелёт длится около одной восьмой секунды. */
    private static final float STIFFNESS = 2000f;
    private static final double[] DAMPING = {0.995, 0.76, 0.64};     // ровно 1 формула пружины не допускает
    /**
     * Самый большой отскок в единицах макета. При постоянном затухании он растёт вместе с расстоянием, и дальний перелёт
     * (например, с нижней панели на верхнюю) проскакивал слишком сильно. Короткие переходы этот предел не меняет.
     */
    private static final float[] MAX_BOUNCE = {36f, 10f, 22f};

    private static final int RIM = 0xCCFFFFFF, GLOW_ALPHA = 0x30, ACCENT_GLOW_ALPHA = 0x70, GLOW_RINGS = 12;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), shine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG), glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF(), ring = new RectF();
    private final Matrix gradientMatrix = new Matrix();
    private final Shader fillGradient = new LinearGradient(0, 0, 0, 1f, 0x3DFFFFFF, 0x12FFFFFF, Shader.TileMode.CLAMP);
    private final Shader shineGradient = new LinearGradient(0, 0, 0, 0.45f, 0x66FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP);
    private final int[] at = new int[2];
    private final ViewGroup host;
    private final float inset, unit;
    private double damping = DAMPING[1];    // затухание текущего перелёта
    private float width, height, radius;
    private float fromWidth, fromHeight, fromRadius;
    private float targetWidth, targetHeight, targetRadius;
    private float shapeProgress = 1f, shapeTime;
    private double shapeDamping;
    private int accent;                 // 0 — обычное белое стекло
    private View target;
    private int targetLeft, targetTop;
    private float cx, cy;               // где сейчас середина пластины
    private float offX, offY, velX, velY;   // насколько она ещё не долетела до выбранного элемента
    private boolean shown, running, held;
    private long last;

    /** Подключить стекло к окну экрана или диалога. Видно оно только при включённых анимациях. */
    static LiquidGlass watch(Window w) { return watch(w, false); }

    /** dialog = окно меню или диалога: там фокус сразу ставят на выбранный пункт, и стекло не должно бежать к нему с первого. */
    static LiquidGlass watch(Window w, boolean dialog) {
        ViewGroup host = (ViewGroup) w.getDecorView();
        // при recreate() Android оставляет прежнее окно: без этого пластины копились бы друг на друге и стекло «пересвечивалось»
        Object old = host.getTag(R.id.liquid_glass);
        if (old instanceof LiquidGlass) ((LiquidGlass) old).detach();
        LiquidGlass g = new LiquidGlass(host);
        g.settleOnOpen = dialog;
        host.setTag(R.id.liquid_glass, g);
        host.getOverlay().add(g);
        host.getViewTreeObserver().addOnPreDrawListener(g);
        host.getViewTreeObserver().addOnWindowFocusChangeListener(g);
        return g;
    }

    /** Снять пластину прежнего экрана с окна. */
    private void detach() {
        reset();
        host.getViewTreeObserver().removeOnPreDrawListener(this);
        host.getViewTreeObserver().removeOnWindowFocusChangeListener(this);
        host.getOverlay().remove(this);
    }

    /** Вернулись на экран (из приложения, настроек, окна): первые переносы выбора — без перелёта, его делает не пользователь. */
    @Override public void onWindowFocusChanged(boolean has) {
        if (has) settleUntil = android.os.SystemClock.uptimeMillis() + RETURN_MS;
    }

    /** Слой окна, в котором лежит элемент: сам экран или меню поверх него. */
    private View layerOf(View v) {
        View content = host.findViewById(android.R.id.content);
        while (v.getParent() instanceof View && v.getParent() != content) v = (View) v.getParent();
        return v;
    }

    private LiquidGlass(ViewGroup host) {
        super(host.getContext());
        this.host = host;
        unit = UI.scale(host.getContext());
        inset = 12 * unit;              // место под свечение вокруг пластины
        fill.setShader(fillGradient);
        shine.setShader(shineGradient);
        rim.setStyle(Paint.Style.STROKE);
        rim.setStrokeWidth(Math.max(1.5f, 3 * unit));
        rim.setColor(RIM);
        glow.setStyle(Paint.Style.STROKE);
        setFocusable(false);
        setClickable(false);
        setWillNotDraw(false);
        setAlpha(0f);
        setLayerType(LAYER_TYPE_HARDWARE, null);
    }

    @Override public boolean onPreDraw() {
        follow();
        return true;
    }

    private void follow() {
        View f = UI.tvos && !held ? host.findFocus() : null;
        if (!(f instanceof GlassView) || f.getWidth() == 0 || f.getAlpha() < 0.5f || !f.isShown()) {
            fadeOut();
            return;
        }
        GlassView g = (GlassView) f;
        if (g.hideFocus) { fadeOut(); return; }
        if (g.instantFocus) g.applyFocusScale();
        int w = g.getWidth(), h = g.getHeight();
        // Кнопки капсулы сохраняют размер кольца и при перемещении (solidFocus выключен).
        // уменьшенное кольцо — только у круглых кнопок: квадратная плитка приложения (в папке) тоже w == h, и обводка выходила меньше неё
        float scale = g.floating && (g.solidFocus || g.plain) && w == h && !(g instanceof MainActivity.AppTile)
                ? (g.plain ? 1f : 0.96f) : g.liquidScale();      // у кнопок капсулы круг в её высоту: иначе в торцах виден зазор
        g.getLocationInWindow(at);
        float x = at[0] + (w / 2f + g.focusOffset()) * g.getScaleX(), y = at[1] + h * g.getScaleY() / 2f;
        boolean snapShape = g.instantFocus || !shown;
        // экран только что открылся, и фокус сразу переставили на нужный пункт (выбранное значение, меню): стекло не бежит, а проявляется на месте
        // то же — при возврате на экран, пока окно ещё не получило фокус, и при входе в меню или выходе из него
        boolean settle = shown && g != target && !g.instantFocus && (settleOnOpen && android.os.SystemClock.uptimeMillis() - shownAt < SETTLE_MS
                || !host.hasWindowFocus() || android.os.SystemClock.uptimeMillis() < settleUntil
                || target != null && (!target.isAttachedToWindow() || layerOf(target) != layerOf(g)));
        if (settle) snapShape = true;
        if (g.instantFocus) {
            stop(); offX = offY = 0; shown = true; shownAt = android.os.SystemClock.uptimeMillis();
            animate().cancel(); setAlpha(1f);
        } else if (!shown) {            // первое появление — сразу на месте, только проявляется
            stop();
            offX = offY = 0;
            shown = true;
            shownAt = android.os.SystemClock.uptimeMillis();
            animate().cancel();
            animate().alpha(1f).setDuration(FADE_IN).start();
        } else if (settle) {
            stop(); offX = offY = 0;
            animate().cancel(); setAlpha(0f);
            animate().alpha(1f).setDuration(FADE_IN).start();
        } else if (g != target) {       // выделение перешло дальше: скорость пружины сохраняется
            // Начинаем с текущей позиции стекла, даже если новый элемент меньше или находится далеко.
            offX = cx - x;
            offY = cy - y;
            start();
        } else if ((g.getLeft() != targetLeft || g.getTop() != targetTop)    // плитку переставили
                && g.getTranslationX() == 0 && g.getTranslationY() == 0) {   // переезжающую стекло и так сопровождает
            offX -= g.getLeft() - targetLeft;
            offY -= g.getTop() - targetTop;
            start();
        }
        target = g;
        targetLeft = g.getLeft();
        targetTop = g.getTop();
        setTargetShape(w * scale, h * scale, Math.min(g.radius, Math.min(w, h) / 2f) * scale, snapShape);
        spanL = spanR = Float.NaN;
        if (g.clipSpan != null && g.getParent() instanceof View) {      // у плитки ленты стекло не выходит за окно ленты
            ((View) g.getParent()).getLocationInWindow(at);
            spanL = at[0] + g.clipSpan[0];
            spanR = at[0] + g.clipSpan[1];
            fadeIn = g.clipSpan.length > 2 ? g.clipSpan[2] : 0f;
        }
        placeOverlay(x, y);
    }

    private static final long SETTLE_MS = 600, RETURN_MS = 350;
    private long shownAt, settleUntil;
    private boolean settleOnOpen;
    private float spanL = Float.NaN, spanR = Float.NaN, edgeFade = 1f, fadeIn;

    private void setTargetShape(float w, float h, float r, boolean snap) {
        if (w == targetWidth && h == targetHeight && r == targetRadius && (!snap || shapeProgress == 1f)) return;
        targetWidth = w;
        targetHeight = h;
        targetRadius = r;
        if (snap) {
            shapeProgress = 1f;
            setShape(w, h, r);
        } else {
            // Если фокус снова ушёл, продолжаем с геометрии уже нарисованной рамки.
            fromWidth = width;
            fromHeight = height;
            fromRadius = radius;
            shapeTime = 0f;
            shapeProgress = 0f;
            start();
            shapeDamping = damping;
        }
        layoutOverlay();
    }

    private void advanceShape(float dt) {
        if (shapeProgress == 1f) return;
        shapeTime += dt;
        float remaining = spring(1f, 0f, shapeTime, shapeDamping)[0];
        shapeProgress = remaining <= 0.001f ? 1f : 1f - remaining;
        setShape(lerp(fromWidth, targetWidth, shapeProgress),
                lerp(fromHeight, targetHeight, shapeProgress),
                lerp(fromRadius, targetRadius, shapeProgress));
        if (shapeProgress == 1f) layoutOverlay();
    }

    private static float lerp(float from, float to, float progress) {
        return progress == 1f ? to : from + (to - from) * progress;
    }

    private void setShape(float w, float h, float r) {
        width = w;
        height = h;
        radius = r;
        invalidate();
    }

    private void layoutOverlay() {
        // Слой вмещает начальный и конечный контур. Меняем его размер только на границах перелёта.
        int w = (int) Math.ceil(Math.max(width, targetWidth) + 2 * inset);
        int h = (int) Math.ceil(Math.max(height, targetHeight) + 2 * inset);
        if (w != getWidth() || h != getHeight()) layout(0, 0, w, h);
    }

    private void placeOverlay(float x, float y) {
        cx = x + offX;
        cy = y + offY;
        setTranslationX(cx - getWidth() / 2f);
        setTranslationY(cy - getHeight() / 2f);
        float ef = 1f;
        if (!Float.isNaN(spanL) && width > 0) {       // у края ленты стекло растворяется вместе с плиткой, а не обрезается
            // как только стекло хоть чуть заходит за край окна ленты, оно быстро гаснет: к четверти ширины за краем его уже не видно
            float over = Math.max(0f, Math.max(cx + width / 2f - (spanR - fadeIn), (spanL + fadeIn) - (cx - width / 2f))) / (0.25f * width);
            ef = Math.max(0f, 1f - over);
            ef = ef * ef * (3f - 2f * ef);
        }
        if (Math.abs(ef - edgeFade) > 0.01f) { edgeFade = ef; invalidate(); }
        if (Float.isNaN(spanL)) { if (getClipBounds() != null) setClipBounds(null); }
        else {
            float tx = getTranslationX();
            if (clipRect == null) clipRect = new android.graphics.Rect();
            clipRect.set(Math.round(spanL - tx), -100000, Math.round(spanR - tx), 100000);
            setClipBounds(clipRect);
        }
    }

    private android.graphics.Rect clipRect;

    private void start() {
        damping = dampingFor(Math.hypot(offX, offY));
        if (running) return;
        running = true;
        last = System.nanoTime();
        Choreographer.getInstance().postFrameCallback(this);
    }

    /** Затухание, при котором отскок после перелёта на distance не превышает предела. */
    private double dampingFor(double distance) {
        double base = DAMPING[UI.bounce], maxBounce = MAX_BOUNCE[UI.bounce] * unit;
        if (distance <= maxBounce) return base;
        double ln = Math.log(distance / maxBounce);            // отскок затухающей пружины: distance · e^(−πζ/√(1−ζ²))
        return Math.max(base, ln / Math.sqrt(Math.PI * Math.PI + ln * ln));
    }

    /** Плавно убрать: выделять нечего. */
    private void fadeOut() {
        if (!shown) return;
        shown = false;
        target = null;
        stop();
        animate().cancel();
        animate().alpha(0f).setDuration(FADE_OUT).start();
    }

    /** Окно поверх экрана закрылось: его пластина исчезает вместе с ним, а не висит на месте закрытого пункта. */
    static void release(View anyInWindow) {
        if (anyInWindow == null) return;
        Object g = anyInWindow.getRootView().getTag(R.id.liquid_glass);
        if (g instanceof LiquidGlass) ((LiquidGlass) g).reset();
    }

    /** Убрать сразу: экран перестраивается, следующее появление будет без перелёта. */
    void reset() {
        shown = false;
        target = null;
        stop();
        animate().cancel();
        setAlpha(0f);
    }

    /** Пока экран не готов, стекло не показывается. */
    void hold(boolean on) {
        held = on;
        if (on) reset();
    }

    /** Цветная кромка и свечение (перемещение приложения); 0 — обычное стекло. */
    void setAccent(int color) {
        if (color == accent) return;
        accent = color;
        if (color == 0) rim.setColor(RIM);
        else rim.setColor(android.graphics.Color.argb(0xE6,
                (android.graphics.Color.red(color) + 510) / 3,
                (android.graphics.Color.green(color) + 510) / 3,
                (android.graphics.Color.blue(color) + 510) / 3));
        invalidate();
    }

    private void stop() {
        velX = velY = 0;
        if (!running) return;
        running = false;
        Choreographer.getInstance().removeFrameCallback(this);
    }

    @Override public void doFrame(long time) {
        if (!running) return;
        float dt = Math.max(0f, Math.min(0.064f, (time - last) / 1e9f));
        last = Math.max(last, time);
        float[] x = spring(offX, velX, dt, damping), y = spring(offY, velY, dt, damping);
        offX = x[0];
        velX = x[1];
        offY = y[0];
        velY = y[1];
        advanceShape(dt);
        boolean positionSettled = rest(x) && rest(y);
        if (positionSettled) {
            offX = offY = 0;
            velX = velY = 0;
        }
        if (positionSettled && shapeProgress == 1f) stop();
        else Choreographer.getInstance().postFrameCallback(this);
        if (target != null) {
            target.getLocationInWindow(at);
            float centerX = at[0] + (target.getWidth() / 2f + ((GlassView) target).focusOffset()) * target.getScaleX();
            float centerY = at[1] + target.getHeight() * target.getScaleY() / 2f;
            placeOverlay(centerX, centerY);
        }
    }

    private static boolean rest(float[] s) { return Math.abs(s[0]) < 0.75f && Math.abs(s[1]) < 90f; }

    /** Точное решение затухающей пружины (масса 1) за время dt: смещение от цели и скорость. Новая цель не обнуляет скорость. */
    private static float[] spring(float off, float vel, float dt, double zeta) {
        double w0 = Math.sqrt(STIFFNESS), g = zeta * w0, wd = w0 * Math.sqrt(1 - zeta * zeta);
        double e = Math.exp(-g * dt), cos = Math.cos(wd * dt), sin = Math.sin(wd * dt), b = (vel + g * off) / wd;
        double pos = e * (off * cos + b * sin);
        double v = e * (cos * (b * wd - g * off) - sin * (off * wd + g * b));
        return new float[]{(float) pos, (float) v};
    }

    @Override protected void onDetachedFromWindow() {
        stop();
        super.onDetachedFromWindow();
    }

    @Override protected void onDraw(Canvas c) {
        if (edgeFade < 0.99f) {
            int sv = c.saveLayerAlpha(0, 0, getWidth(), getHeight(), Math.round(255 * edgeFade));
            drawPlate(c);
            c.restoreToCount(sv);
        } else drawPlate(c);
    }

    private void drawPlate(Canvas c) {
        float left = (getWidth() - width) / 2f, top = (getHeight() - height) / 2f;
        box.set(left, top, left + width, top + height);
        float gradientTop = top - inset, gradientHeight = height + 2 * inset;
        gradientMatrix.setScale(1f, gradientHeight);
        gradientMatrix.postTranslate(0f, gradientTop);
        fillGradient.setLocalMatrix(gradientMatrix);
        shineGradient.setLocalMatrix(gradientMatrix);
        int rgb = (accent != 0 ? accent : UI.shade ? 0 : 0xFFFFFF) & 0xFFFFFF;      // на светлых обоях ореол тёмный
        int alpha = accent != 0 ? ACCENT_GLOW_ALPHA : GLOW_ALPHA;
        float step = inset / GLOW_RINGS;
        glow.setStrokeWidth(step + 0.5f);
        for (int i = 0; i < GLOW_RINGS; i++) {
            float o = step * (i + 0.5f), t = 1f - i / (float) GLOW_RINGS;
            glow.setColor((Math.round(alpha * t) << 24) | rgb);
            ring.set(box);
            ring.inset(-o, -o);
            c.drawRoundRect(ring, radius + o, radius + o, glow);
        }
        c.drawRoundRect(box, radius, radius, fill);
        c.save();
        c.clipRect(box.left, box.top, box.right, gradientTop + gradientHeight * 0.45f);
        c.drawRoundRect(box, radius, radius, shine);
        c.restore();
        c.drawRoundRect(box, radius, radius, rim);
    }
}
