package com.simpletvlauncher;

import android.content.Context;
import android.graphics.Typeface;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.TextView;

public final class UI {
    private UI() {}

    /** Масштаб относительно эталонного экрана 1920x1080. */
    public static float scale(Context c) {
        DisplayMetrics m = c.getResources().getDisplayMetrics();
        return Math.min(m.widthPixels / 1920f, m.heightPixels / 1080f);
    }

    public static void start(Context c, android.content.Intent i) {
        try {
            c.startActivity(i);
        } catch (Throwable t) {
            android.widget.Toast.makeText(c, L.t("Недоступно на этой приставке"), android.widget.Toast.LENGTH_SHORT).show();
        }
    }

        public static void action(Context c, String action) {
        start(c, new android.content.Intent(action).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    /** Множитель размера шрифта из настроек (1 — как было). */
    public static float fs = 1f;

    /** Настройка «Контрастные надписи»: тёмная дымка вокруг текста на всех экранах. Значение держит в актуальном виде Prefs. */
    static boolean contrast;

    /** Настройка «Анимации» (Prefs.ANIM_*), tvos — выбраны анимации tvOS, bounce — их отскок. Значения держит в актуальном виде Prefs. */
    static boolean tvos;
    static int anim, bounce = 1;

    /** Режим для светлых обоев: тёмное стекло с чёрной кромкой и дымка под надписями без подложки (решает LightWall). */
    static boolean shade;

    /** Дымка: цвет, ширина дальнего и ближнего свечения (на эталонном экране). */
    static final int HAZE = 0xF0000000;
    static final float HAZE_RADIUS = 4;
    /**
     * Дымка мелких разрежённых надписей (дата, категории на главном экране) и всех надписей в настройках: уже и прозрачнее, иначе она забивает тонкие
     * буквы. Сами буквы при этом становятся плотнее (FINE_ALPHA): сквозь полупрозрачные дымка просвечивала бы.
     */
    static final int HAZE_FINE = 0x99000000, FINE_ALPHA = 0xF2;
    /** Дымка второй строки погоды: того же размера, что тонкая, но светлее. */
    static final int HAZE_WEATHER = 0x68000000;
    static final int HAZE_FINE_PASSES = 2;
    static final int HAZE_DOT_PASSES = 5;
    static final float HAZE_FINE_RADIUS = 2f;
    /** Самая маленькая дымка: строка под заголовком меню «Все приложения». */
    static final float HAZE_TINY_RADIUS = 1.5f;

    /** Настройки лаунчера и их окна и подразделы: там у всех надписей тонкая дымка, как у даты на главном экране. */
    static boolean fineScreen(Context c) {
        while (c instanceof android.content.ContextWrapper && !(c instanceof android.app.Activity))
            c = ((android.content.ContextWrapper) c).getBaseContext();
        if (c instanceof ManageActivity) {          // без этих пометок это меню «Все приложения», а не раздел настроек
            android.content.Intent i = ((ManageActivity) c).getIntent();
            return i.getBooleanExtra("hide", false) || i.getBooleanExtra("fav", false);
        }
        return c instanceof SettingsActivity || c instanceof BackupPickerActivity || c instanceof BgPickerActivity || c instanceof WallhavenActivity;
    }

    /** Тёмное стекло режима для светлых обоев и его кромка. */
    static final int SHADE_FILL = 0x38101014, SHADE_FOCUS = 0x72101014, SHADE_EDGE = 0x42000000;
    /** Кромка окна поверх экрана в том же режиме. */
    static final int SHADE_FRAME = 0x77000000;
    /** То же затемнение для окон поверх экрана. */
    static final int SHADE_PANEL = 0x52141418;

    /** Обводка светлых значков во всех режимах: чёрная, 25 %. На тёмном её почти не видно, на светлом она отделяет буквы от фона. */
    static final int ICON_EDGE = 0x40000000;
    /** Обводка цветных кружков в выборе цвета: чёрная, 50 % — кружок не теряется на фоне того же цвета. */
    static final int SWATCH_EDGE = 0x80000000;

    /**
     * Настраивает кисть на обводку: снаружи фигуры выступает 1 пиксель (половину линии потом закрывает заливка).
     * Рисовать этой кистью до самой фигуры; прежние стиль и цвет возвращает вызывающий.
     */
    static void edge(android.graphics.Paint p, float s) {
        p.setStyle(android.graphics.Paint.Style.STROKE);
        p.setStrokeWidth(2 * Math.max(1f, s));
        p.setStrokeJoin(android.graphics.Paint.Join.ROUND);
        p.setColor(ICON_EDGE);
    }

    /**
     * Кисть любой надписи. У вариативного системного шрифта буквы собраны из наложенных друг на друга частей, и при
     * обычной заливке полупрозрачные пиксели в местах наложения складываются: на углах «л», «п», «т», «T» видны наплывы.
     * Заливка с исчезающе тонкой линией переводит отрисовку букв на растеризатор Android, который считает наложения
     * верно; толщина букв и сглаживание не меняются.
     */
    static void crisp(android.graphics.Paint p) {
        p.setStyle(android.graphics.Paint.Style.FILL_AND_STROKE);
        p.setStrokeWidth(0.05f);
    }

    static boolean light(int color) {
        return (color >>> 24) != 0 && (3 * ((color >> 16) & 255) + 6 * ((color >> 8) & 255) + (color & 255)) > 1280;
    }

    /** Текст с учётом выбранного размера шрифта. */
    public static TextView text(Context c, String t, float px, int color, Typeface tf) {
        return text(c, t, px, color, tf, true);
    }

    /** scale = false — размер не зависит от настройки (часы). */
    public static TextView text(Context c, String t, float px, int color, Typeface tf, boolean scale) {
        return style(new OutlineText(c), t, px, color, tf, scale);
    }

    static <T extends TextView> T style(T v, String t, float px, int color, Typeface tf, boolean scale) {
        v.setText(t);
        v.setTextSize(TypedValue.COMPLEX_UNIT_PX, scale ? px * fs : px);
        v.setTextColor(color);
        v.setTypeface(tf);
        v.setIncludeFontPadding(false);
        v.setSingleLine(true);
        v.setGravity(Gravity.CENTER_VERTICAL);
        return v;
    }
}
