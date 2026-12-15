package com.simpletvlauncher;

import android.content.Context;
import android.graphics.Bitmap;
import android.util.DisplayMetrics;

/**
 * Светлые обои: белые надписи и стекло на них не читаются. Здесь решается, включать ли тёмное стекло и дымку под надписями
 * (UI.shade), и измеряется яркость обоев там, где стоят элементы.
 */
final class LightWall {
    private LightWall() {}

    /** Выше этой яркости (0…255, уже с учётом затемнения) белый текст теряется. */
    private static final int BRIGHT = 165;
    /** При затемнении или виньетке от этого значения режим сам не включается. */
    private static final int DIM_ENOUGH = 30;

    /** Места главного экрана на макете 1920 на 1080: погода с названием, капсула с часами, нижняя панель. */
    private static final int[][] AREAS = {{96, 60, 900, 340}, {1200, 60, 1824, 240}, {96, 830, 1050, 1030}};
    private static final int STEPS = 24;

    static void sync(Context c) {
        Prefs p = new Prefs(c);
        int m = p.lightMode();
        if (m != Prefs.LIGHT_AUTO) {
            UI.shade = m == Prefs.LIGHT_ON;
            return;
        }
        int bg = p.bgShown();
        boolean picture = (bg == 1 && Bg.has(c)) || (bg == 2 && Bg.hasVideo(c));
        // элементы стоят у краёв, а виньетка от 30 % их уже затемняет
        UI.shade = picture && p.bgDim() < DIM_ENOUGH && p.vignette(false) < DIM_ENOUGH && p.wallLuma() * (100 - p.bgDim()) / 100 > BRIGHT;
    }

    /** Картинка легла на экран (с обрезкой по центру): запоминается яркость самого светлого из мест с элементами. */
    static void measure(Context c, Bitmap b) {
        if (b == null) return;
        DisplayMetrics m = c.getResources().getDisplayMetrics();
        float w = m.widthPixels, h = m.heightPixels;
        float k = Math.max(w / b.getWidth(), h / b.getHeight());
        float left = (w - b.getWidth() * k) / 2f, top = (h - b.getHeight() * k) / 2f;
        int best = 0;
        for (int[] a : AREAS) {
            long sum = 0;
            for (int i = 0; i < STEPS; i++) {
                for (int j = 0; j < STEPS; j++) {
                    float x = (a[0] + (a[2] - a[0]) * (i + 0.5f) / STEPS) * w / 1920f;
                    float y = (a[1] + (a[3] - a[1]) * (j + 0.5f) / STEPS) * h / 1080f;
                    int px = b.getPixel(clamp((x - left) / k, b.getWidth()), clamp((y - top) / k, b.getHeight()));
                    sum += (299 * ((px >> 16) & 255) + 587 * ((px >> 8) & 255) + 114 * (px & 255)) / 1000;
                }
            }
            best = Math.max(best, (int) (sum / (STEPS * STEPS)));
        }
        Prefs p = new Prefs(c);
        if (p.wallLuma() != best) p.setWallLuma(best);
        sync(c);
    }

    private static int clamp(float v, int size) { return Math.max(0, Math.min(size - 1, (int) v)); }
}