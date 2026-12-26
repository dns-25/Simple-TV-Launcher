package com.simpletvlauncher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewOutlineProvider;

/**
 * Базовая «стеклянная» плитка: полупрозрачная заливка, блик сверху, тонкая светлая кромка.
 * От неё наследуются плитки приложений, кнопки, строки списков и карточки погоды.
 */
public class GlassView extends View {
    public interface Painter { void paint(Canvas c, GlassView v); }

    public static final Typeface LIGHT = Typeface.create("sans-serif-light", Typeface.NORMAL);
    public static final Typeface REG = Typeface.create("sans-serif", Typeface.NORMAL);
    public static final Typeface MED = Typeface.create("sans-serif-medium", Typeface.NORMAL);

    private final boolean fineHaze;   // в настройках дымка тонкая (см. UI.fineScreen)
    boolean weatherLine;              // следующий текст — вторая строка погоды: дымка тонкая, как у даты, но светлее
    boolean centerDots;               // все разделители карточки копии — по центру строчных букв
    boolean instantFocus;             // Bluetooth: выбранная строка появляется сразу, без анимации
    public float radius = 20;
    public int icon;                 // Icons.*
    public String label, value, title;
    public Drawable appIcon;         // для строк списка
    public boolean left;             // строка списка: текст слева, значение справа
    float labelK = 0.36f;            // высота шрифта названия в строке списка, доля высоты строки
    float baseK = 0.39f;             // где лежит базовая линия названия: середина строки плюс эта доля высоты шрифта
    public boolean floating;         // фокус рисует плавающая подсветка, не сама плитка
    public boolean frosted;          // frosted glass with backdrop blur (home screen)
    public boolean blurBack;          // dialog row: blurred backdrop snapshot
    Backdrop backdrop;                // снимок принадлежит окну, а не всему приложению
    public int tint;                 // строка настроек: заливка другим цветом (0 — нет)
    public boolean warn;            // строка настроек: жёлтый «!» перед названием
    public int eye;                 // строка списка приложений: 1 — глаз (показано, 100%), 2 — тот же глаз вполсилы (скрыто)
    public boolean lock;            // строка списка приложений: замок (приложение под PIN-кодом)
    public boolean plain;           // без собственного стекла (кнопка внутри капсулы)
    public float focusScale = 1.08f;
    public Painter painter;
    public int iconColor = 0xFFFFFFFF;
    float iconShift;

    protected final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    protected final Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Shader fillShader, sheenShader, diagShader, topBandShader, botShader;
    private final RectF rf = new RectF();

    // Material-стиль (все экраны, кроме главного): сплошные поверхности, обводка при фокусе
    public boolean solidFocus;       // главный экран: в фокусе — сплошная белая таблетка с тёмным содержимым
    public boolean material;
    public int swatch;               // цветной кружок слева (выбор цвета)
    public boolean photo;            // миниатюра картинки: выделение как у плиток рабочего стола — белая кромка и тёмная внутри

    public GlassView(Context c) {
        super(c);
        material = !(c instanceof MainActivity);
        fineHaze = UI.fineScreen(c);
        setFocusable(true);
        setClickable(true);
        setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), radius);
                if (plain) o.setAlpha(0f);      // значок капсулы поднимается над белым кругом по Z (liftPill) и не должен давать тень
            }
        });
        setClipToOutline(true);
    }

    /** Строка без собственного рисунка в Material-режиме: фокус = сплошная светлая таблетка с тёмным текстом. */
    private boolean pill() { return material && painter == null && !plain && !UI.tvos && !carry; }

    /** Строку списка несут при перемещении: вместо белой таблетки — жёлтая обводка. */
    boolean carry;
    boolean hideFocus;                // выбранного вида не видно совсем (ввод PIN-кода без показа)
    boolean lookFocused;              // меню открыто поверх этой кнопки: фокус ушёл в меню, а подложка под кнопкой осталась, значок должен остаться тёмным
    float[] clipSpan;                 // окно ленты (координаты родителя): стекло фокуса tvOS за него не выходит

    /** Сплошная белая таблетка в фокусе; с анимациями tvOS вместо неё стекло. */
    boolean solid() { return solidFocus && !UI.tvos; }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        applyFocusScale();
        if (material && left && painter == null) radius = h / 2f;
        fillShader = new LinearGradient(0, 0, 0, h, 0x40FFFFFF, 0x12FFFFFF, Shader.TileMode.CLAMP);
        sheenShader = new LinearGradient(0, 0, 0, h * 0.55f, 0x2EFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP);
        // блики выбранной плитки создаются один раз, а не на каждой перерисовке
        diagShader = new LinearGradient(0, 0, w * 0.7f, h * 0.95f, 0x20FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP);
        topBandShader = new LinearGradient(0, 0, 0, h * 0.22f, 0x16FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP);
        botShader = new LinearGradient(0, h * 0.6f, 0, h, 0x00000000, 0x14000000, Shader.TileMode.CLAMP);
        invalidateOutline();
    }

    @Override protected void onFocusChanged(boolean gained, int direction, Rect prev) {
        super.onFocusChanged(gained, direction, prev);
        applyFocusScale();
        invalidate();
    }

    /** Масштаб подбирается так, чтобы увеличенная плитка занимала ЦЕЛОЕ число пикселей с каждой стороны: иначе её край попадает на дробный пиксель. */
    public static float snap(int size, float sc) {
        if (size <= 0 || sc == 1f) return sc;
        int ex = Math.round(size * (sc - 1f) / 2f);
        return (size + 2 * ex) / (float) size;
    }

    private static final float GROW = 14f;     // с анимациями широкий элемент растёт не больше чем на столько с каждой стороны
    static final int SIMPLE_MS = 110;          // простые анимации: за столько растёт выбранное
    private boolean springing;

    /** Увеличение выбранного элемента с анимациями tvOS; под этот размер подгоняется и стекло. */
    float liquidScale() {
        return capped(floating ? Math.max(focusScale, LiquidGlass.SCALE) : focusScale);
    }

    private float capped(float want) {
        int side = Math.max(getWidth(), getHeight());
        if (focusScale <= 1f || side <= 0) return 1f;
        return Math.min(want, 1f + 2 * GROW * UI.scale(getContext()) / side);
    }

    public void applyFocusScale() {
        if (instantFocus) {
            animate().cancel(); springing = false;
            float t = !isFocused() ? 1f : UI.tvos ? liquidScale() : UI.anim == Prefs.ANIM_SIMPLE ? capped(focusScale) : 1f;
            setScaleX(snap(getWidth(), t)); setScaleY(snap(getHeight(), t)); return;
        }
        boolean on = isFocused();
        if (springing) { animate().cancel(); springing = false; }
        if (UI.tvos) {
            float t = on ? liquidScale() : 1f, sx = snap(getWidth(), t), sy = snap(getHeight(), t);
            if (getScaleX() == sx && getScaleY() == sy) return;
            // выбранный элемент «перелетает» свой размер и возвращается, отпущенный уменьшается плавно
            springing = true;
            animate().scaleX(sx).scaleY(sy).setDuration(on ? LiquidGlass.TILE_IN : LiquidGlass.TILE_OUT)
                    .setInterpolator(new android.view.animation.OvershootInterpolator(on ? LiquidGlass.overshoot() : 0f))
                    .withLayer().start();
            return;
        }
        if (UI.anim == Prefs.ANIM_SIMPLE) {
            // на рабочем столе выбранное растёт как обычно; на остальных экранах широкие строки — не больше чем на GROW
            float t = !on ? 1f : material ? capped(focusScale) : focusScale;
            float sx = snap(getWidth(), t), sy = snap(getHeight(), t);
            if (getScaleX() == sx && getScaleY() == sy) return;
            if (!isLaidOut()) { setScaleX(sx); setScaleY(sy); return; }
            // выбранный элемент плавно растёт, а потерявший выделение так же плавно уменьшается;
            // без отдельного слоя: с ним увеличенный элемент на время движения выглядит размытым
            springing = true;
            animate().scaleX(sx).scaleY(sy).setDuration(SIMPLE_MS)
                    .setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator())
                    .start();
            return;
        }
        float t = on && !material ? focusScale : 1f;
        setScaleX(snap(getWidth(), t));
        setScaleY(snap(getHeight(), t));
    }

    protected void drawBg(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (material && blurBack && backdrop != null && backdrop.has() && !(pill() && isFocused())) {
            backdrop.draw(this, c, w, h, radius, true);
            p.setStyle(Paint.Style.FILL);
            p.setShader(null);
            p.setColor(backdrop.shade());
            c.drawRect(0, 0, w, h, p);
            if (UI.shade) {                  // светлые обои: кнопки окна темнее, как и само окно
                p.setColor(UI.SHADE_PANEL);
                c.drawRect(0, 0, w, h, p);
            }
            p.setColor(isFocused() ? 0x40FFFFFF : 0x1CFFFFFF);
            c.drawRect(0, 0, w, h, p);
            return;
        }
        if (material) {
            p.setStyle(Paint.Style.FILL);
            p.setShader(null);
            // матовая таблетка; в фокусе — сплошная светлая (для строк), у карточек с рисунком — подсветка + белая рамка
            if (isFocused()) p.setColor(pill() ? 0xFFF2F2F7 : UI.shade ? UI.SHADE_FOCUS : 0x40FFFFFF);
            else p.setColor(UI.shade ? UI.SHADE_FILL : 0x22FFFFFF);
            c.drawRect(0, 0, w, h, p);
            return;
        }
        if (solid() && isFocused()) return;      // белую таблетку рисует HighlightView под плиткой
        if (frosted) {
            Frost.draw(this, c, w, h, radius);
            if (!floating && isFocused()) { p.setStyle(Paint.Style.FILL); p.setShader(null); p.setColor(0x38FFFFFF); c.drawRect(0, 0, w, h, p); }
            return;
        }
        p.setStyle(Paint.Style.FILL);
        if (UI.shade) {
            p.setShader(null);
            p.setColor(UI.SHADE_FILL);
            c.drawRect(0, 0, w, h, p);
        } else {
            p.setShader(fillShader);
            c.drawRect(0, 0, w, h, p);
            p.setShader(sheenShader);
            c.drawRect(0, 0, w, h * 0.55f, p);
            p.setShader(null);
        }
        if (!floating && isFocused()) {
            p.setColor(0x38FFFFFF);
            c.drawRect(0, 0, w, h, p);
        }
    }

    /** Плитка приложения (см. MainActivity.AppTile): у неё своя кромка. */
    boolean appTile() { return false; }

    protected void drawChrome(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (photo && isFocused()) {       // и со стеклом tvOS: на белой картинке без тёмной полосы выделения не видно
            float sw = Math.max(4f, h / 42f), gap = Math.max(3f, h / 56f);
            p.setShader(null);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(sw);
            p.setColor(0xFFFFFFFF);
            rf.set(sw / 2, sw / 2, w - sw / 2, h - sw / 2);
            c.drawRoundRect(rf, Math.max(0, radius - sw / 2), Math.max(0, radius - sw / 2), p);
            p.setStrokeWidth(gap);
            p.setColor(0xF2101018);
            float in = sw + gap / 2;
            rf.set(in, in, w - in, h - in);
            c.drawRoundRect(rf, Math.max(0, radius - in), Math.max(0, radius - in), p);
            return;
        }
        if (material) {
            if (carry) {
                float sw = Math.max(4f, h / 20f);
                p.setShader(null);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(sw);
                p.setColor(0xFFFFC53D);
                rf.set(sw / 2, sw / 2, w - sw / 2, h - sw / 2);
                c.drawRoundRect(rf, Math.max(0, radius - sw / 2), Math.max(0, radius - sw / 2), p);
                return;
            }
            if (UI.tvos && isFocused()) return;      // кромку даёт стекло
            if (!pill() || !isFocused()) {
                boolean f = isFocused();
                float sw = f ? Math.max(3f, h / 28f) : Math.max(1.5f, h / 56f);
                p.setShader(null);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(sw);
                p.setColor(f ? 0xFFFFFFFF : UI.shade ? UI.SHADE_EDGE : 0x44FFFFFF);
                rf.set(sw / 2, sw / 2, w - sw / 2, h - sw / 2);
                c.drawRoundRect(rf, Math.max(0, radius - sw / 2), Math.max(0, radius - sw / 2), p);
            }
            return;
        }
        p.setShader(null);
        if (solid() && isFocused()) return;
        if (floating && isFocused() && !UI.tvos) {
            // блик: диагональный «зеркальный» отсвет по верхней части плитки
            p.setStyle(Paint.Style.FILL);
            // сильнее «стекло» у выбранной плитки: диагональный блик, светлая верхняя кромка и лёгкое затемнение снизу
            p.setShader(diagShader);
            c.drawRect(0, 0, w, h, p);
            p.setShader(topBandShader);
            c.drawRect(0, 0, w, h * 0.22f, p);
            p.setShader(botShader);
            c.drawRect(0, h * 0.6f, w, h, p);
            p.setShader(null);
        }
        if (appTile()) {            // плитка приложения во всех режимах: чёрная кромка в 1 пиксель, 25 %
            float e = Math.max(1f, UI.scale(getContext()));
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(e);
            p.setColor(UI.ICON_EDGE);
            rf.set(e / 2, e / 2, w - e / 2, h - e / 2);
            c.drawRoundRect(rf, Math.max(0, radius - e / 2), Math.max(0, radius - e / 2), p);
            return;
        }
        boolean f = !floating && !UI.tvos && isFocused();
        if (frosted && !f) return;                  // кромку стекла рисует Frost
        p.setStyle(Paint.Style.STROKE);
        float sw = Math.max(1.2f, h / 100f) * (f ? 1.8f : 1f);
        p.setStrokeWidth(sw);
        p.setColor(f ? 0xDDFFFFFF : UI.shade ? UI.SHADE_EDGE : 0x26FFFFFF);
        rf.set(sw / 2, sw / 2, w - sw / 2, h - sw / 2);
        c.drawRoundRect(rf, Math.max(0, radius - sw / 2), Math.max(0, radius - sw / 2), p);
    }

    @Override protected void onDraw(Canvas c) {
        if (!plain) drawBg(c);
        if (tint != 0) {        // подсветка строки другим цветом («сюда надо нажать»)
            p.setStyle(Paint.Style.FILL);
            p.setShader(null);
            p.setColor(tint);
            rf.set(0, 0, getWidth(), getHeight());
            c.drawRoundRect(rf, radius, radius, p);
        }
        drawContent(c);
        if (!plain) drawChrome(c);
    }

    protected void drawContent(Canvas c) {
        if (painter != null) { painter.paint(c, this); return; }
        // в фокусе таблетка белая, а содержимое тёмное
        boolean dk = (isFocused() || lookFocused) && (material ? pill() : !UI.tvos && (solidFocus || plain));
        int w = getWidth(), h = getHeight();
        int ic = isSelected() ? 0xFFFFC53D : dk ? ColorUtil.alpha(0xFF1B1B22, android.graphics.Color.alpha(iconColor) >= 0xF0 ? 255 : 120) : iconColor;
        if (left) {
            float pad = h * 0.3f, x = pad;
            if (swatch != 0) {
                p.setStyle(Paint.Style.FILL);
                p.setShader(null);
                p.setColor(swatch);
                c.drawCircle(x + h * 0.26f, h / 2f, h * 0.26f, p);
                float e = Math.max(1f, UI.scale(getContext()));     // обводка снаружи кружка
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(e);
                p.setColor(UI.SWATCH_EDGE);
                c.drawCircle(x + h * 0.26f, h / 2f, h * 0.26f + e / 2, p);
                p.setStyle(Paint.Style.FILL);
                x += h * 0.52f + pad * 0.7f;
            } else if (appIcon != null) {
                int s = (int) (h * 0.62f);
                appIcon.setBounds((int) x, (h - s) / 2, (int) x + s, (h - s) / 2 + s);
                appIcon.draw(c);
                x += s + pad * 0.7f;
            } else if (icon != 0) {
                Icons.draw(c, icon, x + h * 0.26f, h / 2f, h * 0.26f, p, ic);
                x += h * 0.52f + pad * 0.7f;
            }
            float vw = 0;
            if (eye != 0) {         // большой глаз справа: показано — полностью, скрыто — 10 %
                float er = h * 0.3f;
                int ec = dk ? 0xFF55555F : 0xFFFFFFFF;
                Icons.draw(c, Icons.EYE, w - pad - er * 1.4f, h / 2f, er, p, ColorUtil.alpha(ec, eye == 1 ? 255 : 26));
                vw = er * 2.8f + pad;
            }
            if (value != null) {
                tp.setTypeface(REG);
                tp.setTextSize(h * 0.30f * UI.fs);
                vw = tp.measureText(value) + pad;
                text(c, value, w - pad, h * 0.64f, h * 0.30f, dk ? 0xFF55555F : 0xA0FFFFFF, 1, Paint.Align.RIGHT, 0);
            }
            if (lock) {         // замок — слева от значения («Показано»)
                float r = h * 0.2f;
                float cx2 = w - vw - pad * 0.55f - r;
                Icons.draw(c, Icons.LOCK, cx2, h / 2f, r * 1.05f, p, dk ? 0xFF8A5A00 : 0xFFFFC53D);
                vw += 2 * r + pad * 0.55f;
            }
            if (warn) {         // жёлтый восклицательный знак в кружке — слева от значения («Вкл»)
                float r = h * 0.2f;
                float cx2 = w - vw - pad * 0.55f - r;
                p.setStyle(Paint.Style.FILL);
                p.setShader(null);
                UI.edge(p, UI.scale(getContext()));
                c.drawCircle(cx2, h / 2f, r, p);
                p.setStyle(Paint.Style.FILL);
                p.setColor(0xFFFFC53D);
                c.drawCircle(cx2, h / 2f, r, p);
                text(c, "!", cx2, h / 2f + r * 0.62f, r * 1.55f, 0xFF3A2A00, 2, Paint.Align.CENTER, 0);
                vw += 2 * r + pad * 0.55f;
            }
            text(c, label, x, h * (0.5f + labelK * baseK), h * labelK, dk ? 0xFF1B1B22 : 0xF2FFFFFF, 2, Paint.Align.LEFT, w - x - vw - pad);
            return;
        }
        if (icon != 0) {
            float r = (label != null ? h * 0.22f : h * 0.3f);
            float cy = label != null ? h * 0.37f : h / 2f;
            // Оптический центр этих двух рисунков в верхней капсуле левее геометрического.
            float dx = focusOffset();
            if (floating && icon == Icons.SEARCH) dx -= h / 42f; // рукоятка смещает видимый центр лупы вправо
            if (floating && (icon == Icons.BLUETOOTH || icon == Icons.BLUETOOTH_CONNECTED)) dx -= h / 84f;
            if (plain) dx = iconShift;
            Icons.draw(c, icon, w / 2f + dx, cy, r, p, ic);
        }
        if (label != null) {
            text(c, label, w / 2f, h * 0.84f, h * 0.22f, dk ? 0xFF1B1B22 : 0xE6FFFFFF, 1, Paint.Align.CENTER, w * 0.94f);
        }
    }

    float focusOffset() { return !plain && floating && (icon == Icons.INPUT || icon == Icons.SEARCH) ? getHeight() / 21f : 0; }

    /** style: 0 light, 1 regular, 2 medium. maxW<=0 — без обрезки. */
    public void text(Canvas c, String s, float x, float y, float size, int color, int style, Paint.Align al, float maxW) {
        if (s == null) return;
        UI.crisp(tp);
        tp.setShader(null);
        // стекло для светлых обоев неплотное: полупрозрачные подписи на нём делаются ярче, иначе сливаются с фоном
        if (UI.shade && UI.light(color)) color = ColorUtil.alpha(color, 255 - (255 - (color >>> 24)) * 2 / 5);
        tp.setTextSize(size * UI.fs);
        tp.setColor(color);
        tp.setTypeface(style == 0 ? LIGHT : style == 1 ? REG : MED);
        tp.setTextAlign(al);
        if (maxW > 0 && tp.measureText(s) > maxW) {
            int n = s.length();
            while (n > 1 && tp.measureText(s, 0, n) + tp.measureText("…") > maxW) n--;
            s = s.substring(0, n) + "…";
        }
        boolean fine = fineHaze || weatherLine;
        boolean haze = UI.contrast && UI.light(color);
        if (haze) {
            tp.setShadowLayer((fine ? UI.HAZE_FINE_RADIUS : UI.HAZE_RADIUS) * UI.scale(getContext()), 0, 0, weatherLine ? UI.HAZE_WEATHER : fine ? UI.HAZE_FINE : UI.HAZE);
        }
        if (haze && fine) {
            // Тонкая дымка кладётся в несколько проходов, поэтому сначала только она (сами буквы почти прозрачны: тень берёт
            // плотность из своего цвета), а буквы — один раз поверх. Иначе тень второго прохода ложится на уже нарисованные
            // буквы и выгрызает их края.
            tp.setColor(ColorUtil.alpha(color, 1));
            for (int i = 0; i < UI.HAZE_FINE_PASSES; i++) line(c, s, x, y);
            // у крошечной точки между городом и «ощущается как» размытая тень намного бледнее, чем у букв: ей нужны лишние проходы
            if (weatherLine) for (int i = UI.HAZE_FINE_PASSES; i < UI.HAZE_DOT_PASSES; i++) dot(c, s, x, y);
            tp.clearShadowLayer();
            tp.setColor(ColorUtil.alpha(color, UI.FINE_ALPHA));
        }
        line(c, s, x, y);
        if (haze) tp.clearShadowLayer();
    }

    private final android.graphics.Path outline = new android.graphics.Path();
    private final android.graphics.RectF glyph = new android.graphics.RectF();

    /** Середина буквы по высоте относительно базовой линии — по её контуру, без округления до целых пикселей. */
    private float centerY(String s, int i) {
        tp.getTextPath(s, i, i + 1, 0, 0, outline);
        outline.computeBounds(glyph, true);
        return glyph.centerY();
    }

    /** Строка целиком. Во второй строке погоды точка-разделитель рисуется отдельно (см. dot). */
    private void line(Canvas c, String s, float x, float y) {
        if (centerDots) {
            // куски строки кладутся друг за другом от левого края; у выровненного вправо текста («Подключено · 100 %») левый край — это правый минус ширина
            Paint.Align align = tp.getTextAlign();
            if (align == Paint.Align.RIGHT) { x -= tp.measureText(s); tp.setTextAlign(Paint.Align.LEFT); }
            int start = 0;
            for (int i = 0; i < s.length(); i++) if (s.charAt(i) == DOT) {
                c.drawText(s, start, i, x + tp.measureText(s, 0, start), y, tp);
                c.drawText(s, i, i + 1, x + tp.measureText(s, 0, i), y + centerY("х", 0) - centerY(s, i), tp);
                start = i + 1;
            }
            c.drawText(s, start, s.length(), x + tp.measureText(s, 0, start), y, tp);
            tp.setTextAlign(align);
            return;
        }
        int d = weatherLine ? s.indexOf(DOT) : -1;
        if (d < 0) {
            c.drawText(s, x, y, tp);
            return;
        }
        c.drawText(s, 0, d, x, y, tp);
        dot(c, s, x, y);
        c.drawText(s, d + 1, s.length(), x + tp.measureText(s, 0, d + 1), y, tp);
    }

    /** Точка-разделитель по середине высоты строчных букв: у самого шрифта она стоит выше и смотрится задранной. Только для выравнивания по левому краю. */
    private void dot(Canvas c, String s, float x, float y) {
        int d = s.indexOf(DOT);
        if (d < 0) return;
        float middle = centerY("х", 0);
        c.drawText(s, d, d + 1, x + tp.measureText(s, 0, d), y + middle - centerY(s, d), tp);
    }

    private static final char DOT = '\u00b7';
}
