package com.simpletvlauncher;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Bundle;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** Отдельный экран погоды в том же стеклянном стиле. Данные — Gismeteo API v3. */
public class WeatherActivity extends ScreenActivity {
    private Prefs prefs;
    private float s;
    private FrameLayout root, content;
    private TextView titleTv, subTv;
    private GlassView btnRefresh, btnSettings, detail;
    private Weather.Pt selected;
    private Weather.Data data;
    private boolean loading;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = new Prefs(this);
        s = UI.scale(this);

        root = new FrameLayout(this);
        root.addView(bgView = new BgView(this, prefs.bgColor()), new FrameLayout.LayoutParams(-1, -1));
        content = new FrameLayout(this);
        root.addView(content, new FrameLayout.LayoutParams(-1, -1));

        titleTv = UI.text(this, L.t("Погода"), 62 * s, 0xFFFFFFFF, GlassView.MED);
        put(root, titleTv, 96, 40, 1000, 84);
        subTv = UI.text(this, "", 26 * s, 0xA6FFFFFF, GlassView.REG);
        put(root, subTv, 96, 124, 1100, 40);

        btnSettings = button(L.t("Настройки"), Icons.TUNE);
        btnSettings.setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class).putExtra("weather", true)));
        put(root, btnSettings, (1920 - 96 - 330), 48, 330, 80);
        btnRefresh = button(L.t("Обновить"), Icons.REFRESH);
        btnRefresh.setOnClickListener(v -> load());
        put(root, btnRefresh, (1920 - 96 - 330 - 20 - 330), 48, 330, 80);
        setContentView(root);
        LiquidGlass.watch(getWindow());
    }

    private int langV = L.version;
    private BgView bgView;

    @Override protected void onResume() {
        super.onResume();
        if (L.version != langV) { recreate(); return; }      // язык сменили, пока экран был закрыт
        boolean kid = MainActivity.kidLocked(prefs);       // режим для бабушек: кнопки «Настройки» нет, «Обновить» занимает её место
        btnSettings.setVisibility(kid ? View.GONE : View.VISIBLE);
        FrameLayout.LayoutParams rl = (FrameLayout.LayoutParams) btnRefresh.getLayoutParams();
        rl.leftMargin = Math.round((1920 - 96 - 330 - (kid ? 0 : 20 + 330)) * s);
        btnRefresh.setLayoutParams(rl);
        bgView.syncLook();
        data = Weather.load(prefs);
        if (!prefs.hasLocation()) {
            showMessage(L.t("Не выбран город"),
                    L.t("Откройте настройки лаунчера → «Погода»: выберите источник и город."));
            (kid ? btnRefresh : btnSettings).requestFocus();
            return;
        }
        if (data != null) show(data);
        else showMessage(L.t("Загрузка…"), L.t("Запрашиваю прогноз: ") + prefs.providerName());
        if (data == null || System.currentTimeMillis() - data.fetched > 10 * 60 * 1000L) load();
    }

    private GlassView button(String label, int icon) {
        GlassView g = new GlassView(this);
        g.left = true;
        g.label = label;
        g.icon = icon;
        g.radius = 40 * s;
        g.focusScale = 1.05f;
        return g;
    }

    private void put(FrameLayout parent, View v, float x, float y, float w, float hh) {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Math.round(w * s), Math.round(hh * s));
        lp.leftMargin = Math.round(x * s);
        lp.topMargin = Math.round(y * s);
        parent.addView(v, lp);
    }

    private GlassView panel(float radius) {
        GlassView g = new GlassView(this);
        g.setFocusable(false);
        g.setClickable(false);
        g.radius = radius * s;
        return g;
    }

    // ---------------------------------------------------------------- загрузка
    private void load() {
        if (loading) return;
        loading = true;
        subTv.setText(L.t("Обновление…"));
        Weather.refresh(this, new Weather.Callback<Weather.Data>() {
            @Override public void ok(Weather.Data d) {
                loading = false;
                data = d;
                show(d);
            }
            @Override public void fail(String m) {
                loading = false;
                if (data == null) showMessage(L.t("Не удалось получить погоду"), m);
                else {
                    subTv.setText(L.t("Ошибка обновления: ") + m);
                }
            }
        });
    }

    private void showMessage(String head, final String text) {
        content.removeAllViews();
        titleTv.setText(L.t("Погода"));
        GlassView p = panel(36);
        p.painter = (c, v) -> {
            float hh = v.getHeight(), w = v.getWidth();
            Icons.weather(c, "d_c2", hh * 0.2f + 20, hh * 0.5f, hh * 0.18f, v.tp);
            v.text(c, head, hh * 0.55f, hh * 0.45f, hh * 0.16f, 0xFFFFFFFF, 2, Paint.Align.LEFT, w - hh * 0.7f);
            drawWrapped(c, v, text, hh * 0.55f, hh * 0.62f, w - hh * 0.8f, hh * 0.09f);
        };
        put(content, p, 96, 330, 1728, 360);
    }

    private void drawWrapped(Canvas c, GlassView v, String text, float x, float y, float maxW, float size) {
        v.tp.setTextSize(size * UI.fs);
        v.tp.setTypeface(GlassView.REG);
        String[] words = text.split(" ");
        StringBuilder line = new StringBuilder();
        float yy = y;
        for (String w : words) {
            String t = line.length() == 0 ? w : line + " " + w;
            if (v.tp.measureText(t) > maxW && line.length() > 0) {
                v.text(c, line.toString(), x, yy, size, 0xB8FFFFFF, 1, Paint.Align.LEFT, 0);
                yy += size * 1.4f;
                line = new StringBuilder(w);
            } else {
                line = new StringBuilder(t);
            }
        }
        if (line.length() > 0) v.text(c, line.toString(), x, yy, size, 0xB8FFFFFF, 1, Paint.Align.LEFT, 0);
    }

    // ---------------------------------------------------------------- экран с данными
    private final List<View> dayViews = new ArrayList<>();      // карточки дней по порядку слева направо

    /** «Циклическая прокрутка списков»: вправо с последнего дня — на первый, влево с первого — на последний. */
    @Override public boolean dispatchKeyEvent(android.view.KeyEvent e) {
        int k = e.getKeyCode();
        if (e.getAction() == android.view.KeyEvent.ACTION_DOWN && dayViews.size() > 1
                && (k == android.view.KeyEvent.KEYCODE_DPAD_LEFT || k == android.view.KeyEvent.KEYCODE_DPAD_RIGHT) && prefs.cycleLists()) {
            View f = getCurrentFocus();
            boolean right = k == android.view.KeyEvent.KEYCODE_DPAD_RIGHT;
            if (f != null && dayViews.indexOf(f) == (right ? dayViews.size() - 1 : 0)) {
                dayViews.get(right ? 0 : dayViews.size() - 1).requestFocus();
                f.playSoundEffect(right ? android.view.SoundEffectConstants.NAVIGATION_RIGHT : android.view.SoundEffectConstants.NAVIGATION_LEFT);
                return true;
            }
        }
        return super.dispatchKeyEvent(e);
    }

    private void show(final Weather.Data d) {
        content.removeAllViews();
        dayViews.clear();
        titleTv.setText(d.city == null || d.city.isEmpty() ? L.t("Погода") : d.city);
        String source = prefs.providerName();
        if (prefs.wProvider() == 3) source += " · open-meteo.com (CC BY 4.0)";
        subTv.setText(L.t("Обновлено в ") + new java.text.SimpleDateFormat(prefs.clock12() ? "h:mm a" : "HH:mm", prefs.clock12() ? java.util.Locale.US : java.util.Locale.getDefault()).format(new java.util.Date(d.fetched))
                + "  ·  " + source);

        final Weather.Pt cur = d.cur;
        // --- текущая погода
        GlassView curP = panel(36);
        curP.painter = (c, v) -> {
            float hh = v.getHeight(), w = v.getWidth();
            String now0 = Weather.temp(cur.t);
            v.tp.setTypeface(GlassView.MED);
            v.tp.setTextSize(hh * 0.4f * UI.fs);
            android.graphics.Rect digits = new android.graphics.Rect();
            v.tp.getTextBounds(now0, 0, now0.length(), digits);
            // поля сверху и снизу равны боковому; значок и цифры стоят посередине между подписью и описанием
            float mid = hh * 0.42f, base = mid - digits.exactCenterY();
            android.graphics.RectF ib = new android.graphics.RectF();
            Icons.weatherBounds(cur.icon, ib);
            // строки стоят на тех же уровнях, что в соседней карточке; значок по высоте не больше цифр, чтобы не задеть подпись и описание
            v.text(c, L.t("Сейчас"), hh * 0.1f, hh * HEAD_Y, hh * 0.115f, 0xFFFFFFFF, 2, Paint.Align.LEFT, w * 0.6f);
            float r = Math.min(hh * 0.27f, Math.min(hh * 0.46f / ib.width(), digits.height() * 1.04f / ib.height()));
            float left = hh * 0.1f;
            Icons.weather(c, cur.icon, left - ib.left * r, mid - ib.centerY() * r, r, v.tp);
            v.text(c, now0, hh * 0.65f, base, hh * 0.4f, 0xFFFFFFFF, 2, Paint.Align.LEFT, 0);
            v.text(c, cur.desc, hh * 0.1f, hh * 0.725f, hh * 0.1f, 0xF2FFFFFF, 1, Paint.Align.LEFT, w - hh * 0.2f);
            String feel = cur.feel == null ? "" : L.t("Ощущается как") + " " + Weather.temp(cur.feel);
            v.text(c, feel, hh * 0.1f, hh * LAST_Y, hh * 0.085f, 0xA6FFFFFF, 1, Paint.Align.LEFT, w - hh * 0.2f);
        };
        put(content, curP, 96, 190, 760, 300);

        // --- подробности выбранного дня
        detail = panel(36);
        selected = cur;
        detail.painter = (c, v) -> paintDetail(c, v, selected, d);
        put(content, detail, 880, 190, 944, 300);

        // --- ближайшие часы
        TextView hl = UI.text(this, L.t("Ближайшие часы"), 30 * s, 0xCCFFFFFF, GlassView.MED);
        final float lh = 40 + 40 * (UI.fs - 1f), lg = 8;       // высота подписи и зазор между подписью и карточками — одинаковые у обоих рядов
        final float hy = 506 + lh + lg, dly = hy + 176 + 20, dy = dly + lh + lg;
        put(content, hl, 96, 506, 800, lh);
        List<Weather.Pt> hours = new ArrayList<>();
        long now = System.currentTimeMillis() / 1000;
        for (Weather.Pt p : d.h3) if (p.unix >= now - 5400 && hours.size() < 8) hours.add(p);
        int hn = Math.max(1, hours.size());
        float hw = (1728 - (hn - 1) * 16) / (float) hn;
        for (int i = 0; i < hours.size(); i++) {
            final Weather.Pt p = hours.get(i);
            GlassView g = panel(26);
            g.painter = (c, v) -> {
                float hh = v.getHeight(), w = v.getWidth();
                v.text(c, Weather.local(p, prefs.clock12() ? "h:mm a" : "HH:mm"), w / 2f, hh * 0.2f, hh * 0.13f, 0xB8FFFFFF, 1, Paint.Align.CENTER, 0);
                android.graphics.RectF ib = new android.graphics.RectF();
                Icons.weatherBounds(p.icon, ib);
                float r = Math.min(hh * 0.27f, hh * 0.42f / ib.height());
                Icons.weather(c, p.icon, w / 2f - ib.centerX() * r, hh * 0.48f - ib.centerY() * r, r, v.tp);
                v.text(c, Weather.temp(p.t), w / 2f, hh * 0.89f, hh * 0.19f, 0xFFFFFFFF, 2, Paint.Align.CENTER, 0);
            };
            put(content, g, 96 + i * (hw + 16), hy, hw, 176);
        }

        // --- по дням
        TextView dl = UI.text(this, L.t("Прогноз по дням"), 30 * s, 0xCCFFFFFF, GlassView.MED);
        put(content, dl, 96, dly, 800, lh);
        List<Weather.Pt> days = new ArrayList<>();
        for (Weather.Pt p : d.h24) if (p.unix >= now - 86400 && days.size() < 10) days.add(p);
        View firstDay = null;
        if (days.isEmpty()) {
            TextView none = UI.text(this, L.t("Дневной прогноз недоступен для этого источника или точки"), 28 * s, 0x99FFFFFF, GlassView.REG);
            put(content, none, 96, 810, 1500, 50);
        }
        int dn = Math.max(1, days.size());
        float dw = (1728 - (dn - 1) * 16) / (float) dn;
        final String todayKey = Weather.local(cur, "yyyyMMdd");
        for (int i = 0; i < days.size(); i++) {
            final Weather.Pt p = days.get(i);
            final boolean today = Weather.local(p, "yyyyMMdd").equals(todayKey);
            GlassView g = new GlassView(this);
            g.radius = 26 * s;
            g.focusScale = 1.06f;
            g.painter = (c, v) -> {
                float hh = v.getHeight(), w = v.getWidth();
                String wd = today ? L.t("Сегодня") : cap(Weather.local(p, "EEE"));
                v.text(c, wd, w / 2f, hh * 0.15f, hh * 0.115f, 0xFFFFFFFF, 2, Paint.Align.CENTER, w * 0.94f);
                v.text(c, Weather.local(p, "d MMM"), w / 2f, hh * 0.27f, hh * 0.085f, 0x99FFFFFF, 1, Paint.Align.CENTER, w * 0.94f);
                Icons.weather(c, p.icon, w / 2f, hh * 0.45f, hh * 0.15f, v.tp);
                Double hi = p.tMax != null ? p.tMax : p.t, lo = p.tMin;
                v.text(c, Weather.temp(hi), w / 2f, hh * 0.77f, hh * 0.15f, 0xFFFFFFFF, 2, Paint.Align.CENTER, w * 0.94f);
                v.text(c, Weather.temp(lo), w / 2f, hh * 0.9f, hh * 0.105f, 0x99FFFFFF, 1, Paint.Align.CENTER, w * 0.94f);
            };
            g.setOnFocusChangeListener((v, has) -> {
                if (has) { selected = p; detail.invalidate(); }
            });
            put(content, g, 96 + i * (dw + 16), dy, dw, 232);
            dayViews.add(g);
            if (firstDay == null) firstDay = g;
        }
        if (firstDay != null) firstDay.requestFocus(); else btnRefresh.requestFocus();
    }

    private void paintDetail(Canvas c, GlassView v, Weather.Pt p, Weather.Data d) {
        float hh = v.getHeight(), w = v.getWidth();
        boolean isCur = p == d.cur;
        Double feel = p.feel, hum = p.hum, press = p.press, prec = p.prec;
        if (!isCur) {
            String day = Weather.local(p, "yyyyMMdd");
            double feelSum = 0, humSum = 0, pressSum = 0, precSum = 0;
            int feelCount = 0, humCount = 0, pressCount = 0, precCount = 0;
            for (Weather.Pt hour : d.h3) {
                if (!day.equals(Weather.local(hour, "yyyyMMdd"))) continue;
                if (hour.feel != null) { feelSum += hour.feel; feelCount++; }
                if (hour.hum != null) { humSum += hour.hum; humCount++; }
                if (hour.press != null) { pressSum += hour.press; pressCount++; }
                if (hour.prec != null) { precSum += hour.prec; precCount++; }
            }
            if (feel == null && feelCount > 0) feel = feelSum / feelCount;
            if (hum == null && humCount > 0) hum = humSum / humCount;
            if (press == null && pressCount > 0) press = pressSum / pressCount;
            if (prec == null && precCount > 0) prec = precSum;
        }
        String head = isCur ? L.t("Сейчас") : cap(Weather.local(p, L.en() ? "EEEE, MMMM d" : "EEEE, d MMMM"));
        float edge = w - hh * 0.1f, y0 = hh * HEAD_Y, left = edge;
        if (isCur) {
            left -= right(c, v, Weather.temp(p.t), edge, y0, 0.115f, 0xFFFFFFFF, 2);
        } else {                // справа налево: «От −14°C   До −20°C»
            left -= right(c, v, Weather.temp(p.tMin), left, y0, 0.115f, 0xFFFFFFFF, 2) + hh * 0.03f;
            left -= right(c, v, L.t("До"), left, y0, 0.08f, 0xB8FFFFFF, 1) + hh * 0.08f;
            left -= right(c, v, Weather.temp(p.tMax != null ? p.tMax : p.t), left, y0, 0.115f, 0xFFFFFFFF, 2) + hh * 0.03f;
            left -= right(c, v, L.t("От"), left, y0, 0.08f, 0xB8FFFFFF, 1);
        }
        v.text(c, head, hh * 0.1f, y0, hh * 0.115f, 0xFFFFFFFF, 2, Paint.Align.LEFT, left - hh * 0.18f);
        v.text(c, p.desc, hh * 0.1f, hh * 0.345f, hh * 0.085f, 0xB8FFFFFF, 1, Paint.Align.LEFT, w - hh * 0.2f);

        String[][] items = {
                {L.t("Ощущается как"), Weather.temp(feel)},
                {L.t("Скорость ветра"), Weather.windSpeedText(p)},
                {L.t(new Prefs(this).fontSize() >= 2 ? "Направление" : "Направление ветра"), Weather.windDirText(p)},
                {L.t("Влажность"), hum == null ? "–" : Math.round(hum) + " %"},
                {L.t("Давление"), Weather.pressText(press)},
                {L.t("Осадки"), prec == null || prec < 0.05 ? L.t("нет") : Weather.precText(prec)},
        };
        // правый блок сдвинут вправо, а значения левого — отодвинуты от него: длинное «Северо-Восточный» не упирается в подписи
        float col1X = hh * 0.1f + (w - hh * 0.2f) / 2f + hh * 0.2f;
        for (int i = 0; i < items.length; i++) {
            int col = i / 3, row = i % 3;
            float x = col == 0 ? hh * 0.1f : col1X, y = hh * (LAST_Y - (2 - row) * 0.15f);
            float right = col == 0 ? col1X - hh * 0.14f : w - hh * 0.1f;
            v.text(c, items[i][0], x, y, hh * 0.075f, 0x99FFFFFF, 1, Paint.Align.LEFT, 0);
            v.text(c, items[i][1], right, y, hh * 0.085f, 0xFFFFFFFF, 1, Paint.Align.RIGHT, 0);
        }
    }

    /** Высота заголовков больших карточек и их нижней строки, в долях высоты карточки. */
    private static final float HEAD_Y = 0.185f, LAST_Y = 0.875f;

    /** Надпись, прижатая правым краем к x; возвращает её ширину. */
    private static float right(Canvas c, GlassView v, String t, float x, float y, float size, int color, int style) {
        v.text(c, t, x, y, v.getHeight() * size, color, style, Paint.Align.RIGHT, 0);
        return v.tp.measureText(t);
    }

    private static String cap(String s) {
        return s == null || s.isEmpty() ? "" : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
