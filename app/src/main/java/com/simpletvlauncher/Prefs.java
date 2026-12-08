package com.simpletvlauncher;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Все настройки лаунчера в одном месте. */
public class Prefs {
    public static final String[] THEME_NAMES = {"Пурпур", "Океан", "Изумруд", "Графит", "Закат", "Индиго", "Бордо", "Бирюза", "Чёрный"};
    public static final int[] THEME_COLORS = {0xFF9B2F7D, 0xFF2F6FB0, 0xFF2E9B6B, 0xFF6B6B6B, 0xFFC4572F, 0xFF4F46C8, 0xFF9C2A3A, 0xFF1F9AA8, 0xFF282828};

    private final SharedPreferences sp;
    private final Context ctx;

    public Prefs(Context c) {
        ctx = c.getApplicationContext();
        sp = ctx.getSharedPreferences("glasstv", Context.MODE_PRIVATE);
        initAnim();
        // Инверсия на светлых обоях один раз переводится в «Авто» у всех, и у тех, кто выбирал другое; дальше действует выбор
        // пользователя. В копии прежней версии пометки нет, поэтому после восстановления из неё тоже будет «Авто».
        if (!sp.contains("lightAuto")) sp.edit().putBoolean("lightAuto", true).remove("lightMode").apply();
        // Кнопка источника сигнала теперь по умолчанию зависит от наличия HDMI-входов. Тем, кто обновился с прошлой версии
        // и ничего не меняло, кнопка остаётся видимой, как и была.
        if (!sp.contains("srcInit")) {
            SharedPreferences.Editor e = sp.edit().putBoolean("srcInit", true);
            try {
                android.content.pm.PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
                if (pi.lastUpdateTime - pi.firstInstallTime > 60000L && !sp.contains("srcHide")) e.putBoolean("srcHide", false);
            } catch (Throwable ignored) {}
            e.apply();
        }
        if (sp.contains("ambBlur")) sp.edit().remove("ambPat").remove("ambPat2").remove("ambPat3").remove("ambSpeed").remove("ambBlur").apply();    // настройки удалённого режима «Эмбиент»
        syncUnits();
        UI.fs = FONT_K[fontSize()];
        UI.contrast = readableText();
        if (liquid() && glow()) setGlow(false);     // оба могли остаться включёнными в настройках прежней сборки
        UI.anim = anim();
        UI.tvos = UI.anim == ANIM_TVOS;
        UI.bounce = bounce();
    }

    public SharedPreferences raw() { return sp; }

    /**
     * Анимации по умолчанию — простые, и на новой установке, и у тех, кто настройку сам не менял. Выбор пользователя виден
     * по записи «liquid»: её делает любое переключение (в прежних версиях это был единственный переключатель). Тогда остаётся
     * то, что выбрано: tvOS, простые или без анимаций. Проверяется один раз; в копии прежней версии пометки «animDef2» нет,
     * поэтому после восстановления из неё проверка повторится.
     */
    private void initAnim() {
        if (sp.contains("animDef2")) return;
        SharedPreferences.Editor e = sp.edit().putBoolean("animDef2", true);
        if (!sp.contains("liquid")) e.putInt("anim", ANIM_SIMPLE);
        else if (!sp.contains("anim")) e.putInt("anim", sp.getBoolean("liquid", false) ? ANIM_TVOS : ANIM_NONE);
        e.apply();
    }

    // ---- единицы измерения погоды ----
    /** 0 авто (по региону системы), 1 метрические, 2 США, 3 Великобритания. */
    public int unitsPref() { return Math.max(0, Math.min(3, sp.getInt("units", 0))); }
    public void setUnitsPref(int v) { sp.edit().putInt("units", v).apply(); syncUnits(); }
    /** Переносит выбор в Weather.units (0 метрические, 1 США, 2 Великобритания). */
    private void syncUnits() {
        int u = unitsPref();
        if (u == 0) {
            String cc = java.util.Locale.getDefault().getCountry();
            u = "US".equals(cc) || "LR".equals(cc) || "MM".equals(cc) ? 2 : "GB".equals(cc) ? 3 : 1;
        }
        Weather.units = u - 1;
    }

    public static final String[] BG_MODES = {"Градиент", "Изображение", "Видеофайл", "Сплошной цвет"};
    public static final int BG_SOLID = 3;
    /** 0 градиент, 1 картинка, 2 видео, 3 сплошной цвет. Настройки старых версий переносятся в новую нумерацию. */
    public int bgMode() {
        if (sp.contains("bgMode2")) return Math.max(0, Math.min(BG_SOLID, sp.getInt("bgMode2", 0)));
        int old = sp.getInt("bgMode", 0);
        return old == 2 ? 1 : old == 3 ? 2 : 0;
    }
    public void setBgMode(int v) { sp.edit().putInt("bgMode2", v).apply(); }
    /** Кнопка «Домой» ведёт в этот лаунчер (через службу спецвозможностей; по умолчанию да). */
    public boolean homeKey() { return sp.getBoolean("homeKey", true); }
    public void setHomeKey(boolean v) { sp.edit().putBoolean("homeKey", v).apply(); }
    /** Открывать лаунчер при включении ТВ (по умолчанию да). */
    public boolean bootHome() { return sp.getBoolean("bootHome", true); }
    public void setBootHome(boolean v) { sp.edit().putBoolean("bootHome", v).apply(); }
    /** Приложение, которое запускается при включении устройства (пакет; пусто — не запускать). */
    public String autoApp() { return sp.getString("autoApp", ""); }
    public void setAutoApp(String v) {
        sp.edit().putString("autoApp", v).apply();
        if (v.isEmpty()) setWakeApp(false);         // строка скрыта без приложения — не оставляем настройку включённой незаметно
        else setAutoInput("", "");                  // при включении открывается что-то одно: приложение или вход
    }
    /** Вход (HDMI, AV…), на который телевизор переключается при включении (пусто — не переключаться), и его название для настроек. */
    public String autoInput() { return sp.getString("autoInput", ""); }
    public String autoInputName() { return sp.getString("autoInputName", ""); }
    public void setAutoInput(String id, String name) {
        android.content.SharedPreferences.Editor e = sp.edit().putString("autoInput", id).putString("autoInputName", name);
        if (id.isEmpty()) e.putBoolean("wakeInput", false);
        else e.putString("autoApp", "").putBoolean("wakeApp", false);
        e.apply();
    }
    /** Через сколько секунд после загрузки переключиться на вход ещё раз (0 — не повторять, по умолчанию). */
    public int inputRepeat() { int s = sp.getInt("inputRepeat", 0); return s <= 0 ? 0 : Math.max(10, Math.min(s, 20)); }
    public void setInputRepeat(int sec) { sp.edit().putInt("inputRepeat", sec).apply(); }
    /** Через сколько секунд после загрузки ещё раз вывести главный экран лаунчера (0 — не повторять, по умолчанию). */
    public int homeRepeat() { return sp.getInt("homeRepeat", 0); }
    public void setHomeRepeat(int sec) { sp.edit().putInt("homeRepeat", sec).apply(); }
    /** Переключаться на этот вход и после выхода устройства из сна (по умолчанию нет). */
    public boolean wakeInput() { return sp.getBoolean("wakeInput", false); }
    public void setWakeInput(boolean v) { sp.edit().putBoolean("wakeInput", v).apply(); }
    public boolean showTitle() { return sp.getBoolean("showTitle", true); }
    public void setShowTitle(boolean v) { sp.edit().putBoolean("showTitle", v).apply(); }
    public boolean showHdrs() { return sp.getBoolean("showHdrs", true); }
    public void setShowHdrs(boolean v) { sp.edit().putBoolean("showHdrs", v).apply(); }
    /** «Контрастные надписи» (см. UI.contrast). */
    public boolean readableText() { return sp.getBoolean("readableText", false); }
    public void setReadableText(boolean v) { sp.edit().putBoolean("readableText", v).apply(); UI.contrast = v; }
    /** Возврат на главный экран лаунчера при выходе из сна (по умолчанию нет). */
    public boolean wakeHome() { return sp.getBoolean("wakeHome", false); }
    public void setWakeHome(boolean v) { sp.edit().putBoolean("wakeHome", v).apply(); }
    /** Открывать приложение автозапуска и после выхода устройства из сна (по умолчанию нет). */
    public boolean wakeApp() { return sp.getBoolean("wakeApp", false); }
    public void setWakeApp(boolean v) { sp.edit().putBoolean("wakeApp", v).apply(); }
    /** 12-часовой формат времени. Пока пользователь не выбрал сам — включён с английским языком приложения и выключен с русским. */
    public boolean clock12() { return sp.contains("clock12") ? sp.getBoolean("clock12", false) : L.en(); }
    public void setClock12(boolean v) { sp.edit().putBoolean("clock12", v).apply(); }
    /** На какой загрузке устройства автозапуск уже отработал (повторный старт лаунчера на той же загрузке его не повторяет). */
    public String autoBootDone() { return sp.getString("autoBootDone", ""); }
    public void setAutoBootDone(String v) { sp.edit().putString("autoBootDone", v).apply(); }
    public int cols() { return Math.max(4, Math.min(maxCols(), sp.getInt("cols", 7))); }
    /** Квадратные значки уже баннеров, поэтому их в ряду помещается больше. */
    public int maxCols() { return tileShape() == 1 ? 15 : 12; }
    public void setCols(int v) { sp.edit().putInt("cols", v).apply(); }

    // ---- сетка приложений ----
    /** Размер плиток: 0 авто (по числу в ряду), 1…6 — очень маленькие, маленькие, небольшие, средние, крупные, огромные. */
    public static final String[] TILE_NAMES = {"Авто", "Очень маленькие", "Маленькие", "Небольшие", "Средние", "Крупные", "Огромные"};
    public static final float[] TILE_W = {0, 128, 160, 200, 260, 340, 450};      // ширина плитки в условных пикселях (экран 1920 на 1080)
    public int tileSize() {
        int v = sp.contains("tileSize2") ? sp.getInt("tileSize2", 0) : tileSizeFromOld(sp.getInt("tileSize", 0));
        return Math.max(0, Math.min(TILE_NAMES.length - 1, v));
    }
    public void setTileSize(int v) { sp.edit().putInt("tileSize2", v).apply(); }
    /** До появления «очень маленьких» номера размеров были на единицу меньше (кроме «авто»). */
    static int tileSizeFromOld(int old) { return old <= 0 ? 0 : old + 1; }
    /** Положение сетки по вертикали: 0 сверху, 1 по центру, 2 снизу. */
    public static final String[] PIN_NAMES = {"Сверху", "По центру", "Снизу"};
    public int gridPin() { return Math.max(0, Math.min(2, sp.getInt("gridPin", 0))); }
    public void setGridPin(int v) { sp.edit().putInt("gridPin", v).apply(); }
    /** Выравнивание плиток в ряду: 0 по ширине экрана, 1 по центру. На положение надписей не влияет. */
    public static final String[] ALIGN_NAMES = {"По ширине", "По центру"};
    public int gridAlign() { return Math.max(0, Math.min(1, sp.getInt("gridAlign", 0) == 1 ? 1 : 0)); }
    public void setGridAlign(int v) {
        // положение надписей ещё не сохранено отдельно: фиксируем то, что сейчас на экране, чтобы смена выравнивания его не сдвинула
        int labels = labelPos();
        sp.edit().putInt("gridAlign", v).putInt("labelPos", labels).apply();
    }
    /** Название приложения и подписи категорий: 0 слева, 1 по центру, 2 справа. */
    public static final String[] LABEL_NAMES = {"Слева", "По центру", "Справа"};
    // без сохранённого значения (настройки и копии прежних версий) надписи стоят так, как стояли там: по выравниванию плиток
    public int labelPos() { return sp.contains("labelPos") ? Math.max(0, Math.min(2, sp.getInt("labelPos", 0))) : gridAlign(); }
    public void setLabelPos(int v) { sp.edit().putInt("labelPos", v).apply(); }
    /** Размытие под стеклянными элементами главного экрана: 0 лёгкое, 1 среднее (по умолчанию), 2 сильное. */
    public static final String[] GLASS_NAMES = {"Лёгкий", "Средний", "Сильный"};
    // в настройках и копиях хранится прежняя нумерация (0 — средний, 1 — сильный), «лёгкий» добавлен как 2
    private static final int[] GLASS_STORED = {2, 0, 1};
    public int glass() { int v = sp.getInt("glassFx", 0); return v == 2 ? 0 : v == 1 ? 2 : 1; }
    public void setGlass(int v) { sp.edit().putInt("glassFx", GLASS_STORED[v]).apply(); }
    /** Переход по кругу внутри ряда: с последней плитки вправо — на первую, с первой влево — на последнюю. */
    public boolean cycle() { return sp.getBoolean("cycle", false); }
    public void setCycle(boolean v) { sp.edit().putBoolean("cycle", v).apply(); }
    /** Вертикальные списки (настройки, «Все приложения», меню) прокручиваются по кругу. */
    public boolean cycleLists() { return sp.getBoolean("cycleLists", false); }
    public void setCycleLists(boolean v) { sp.edit().putBoolean("cycleLists", v).apply(); }
    /** Анимации выделения: 0 нет, 1 простые (выбранное плавно растёт), 2 в стиле tvOS («жидкое стекло»). */
    public static final int ANIM_NONE = 0, ANIM_SIMPLE = 1, ANIM_TVOS = 2;
    public static final String[] ANIM_NAMES = {"Нет", "Простые анимации", "Анимации tvOS"};
    // в прежних версиях был только переключатель «liquid»: пока новая настройка не сохранена, режим берётся из него
    public int anim() {
        if (sp.contains("anim")) return Math.max(ANIM_NONE, Math.min(ANIM_TVOS, sp.getInt("anim", ANIM_NONE)));
        return sp.getBoolean("liquid", false) ? ANIM_TVOS : ANIM_NONE;
    }
    /** Свечение плитки с анимациями tvOS несовместимо: включение одного выключает другое. */
    public void setAnim(int v) {
        SharedPreferences.Editor e = sp.edit().putInt("anim", v).putBoolean("liquid", v == ANIM_TVOS);
        if (v == ANIM_TVOS) e.putBoolean("glow", false);
        e.apply();
        UI.anim = v;
        UI.tvos = v == ANIM_TVOS;
    }
    /** Анимации в стиле tvOS («жидкое стекло» за выделением на всех экранах). */
    public boolean liquid() { return anim() == ANIM_TVOS; }

    /** Отскок в анимациях tvOS: 0 без отскока, 1 слабый (по умолчанию), 2 сильный (как в версии 1.7). */
    public static final String[] BOUNCE_NAMES = {"Без отскока", "Слабый", "Сильный"};
    public int bounce() { return Math.max(0, Math.min(2, sp.getInt("bounce", 1))); }
    public void setBounce(int v) { sp.edit().putInt("bounce", v).apply(); UI.bounce = v; }

    /** Режим для светлых обоев (см. LightWall): сам по яркости обоев, всегда или никогда. */
    public static final int LIGHT_AUTO = 0, LIGHT_ON = 1, LIGHT_OFF = 2;
    public static final String[] LIGHT_NAMES = {"Авто", "Вкл", "Выкл"};
    public int lightMode() { return Math.max(LIGHT_AUTO, Math.min(LIGHT_OFF, sp.getInt("lightMode", LIGHT_AUTO))); }
    public void setLightMode(int v) { sp.edit().putInt("lightMode", v).apply(); }
    /** Яркость нынешних обоев там, где стоят элементы, 0…255. */
    public int wallLuma() { return sp.getInt("wallLuma", 0); }
    public void setWallLuma(int v) { sp.edit().putInt("wallLuma", v).apply(); }

    /** Меню «Все приложения»: нажатие сразу открывает приложение, меню действий — по удержанию. */
    public boolean oneTap() { return sp.getBoolean("oneTap", false); }
    public void setOneTap(boolean v) { sp.edit().putBoolean("oneTap", v).apply(); }

    /** Кнопка «Все приложения» в верхней капсуле (когда кнопки настроек перенесены туда). */
    public boolean showAppsBtn() { return sp.getBoolean("showAppsBtn", true); }
    public void setShowAppsBtn(boolean v) { sp.edit().putBoolean("showAppsBtn", v).apply(); }
    /** Переливающееся свечение вокруг выбранной плитки вместо обычной белой обводки. */
    public boolean glow() { return sp.getBoolean("glow", false); }
    public void setGlow(boolean v) {
        if (v && anim() == ANIM_TVOS) setAnim(ANIM_NONE);
        sp.edit().putBoolean("glow", v).apply();
    }

    /** Размер шрифта: 0 мелкий, 1 обычный (как раньше), 2 крупный. */
    public static final String[] FONT_NAMES = {"Мелкий", "Обычный", "Крупный"};
    private static final float[] FONT_K = {0.88f, 1f, 1.12f};
    public int fontSize() { return Math.max(0, Math.min(2, sp.getInt("font", 1))); }
    public void setFontSize(int v) { sp.edit().putInt("font", v).apply(); UI.fs = FONT_K[v]; }

    /** Размер названия приложения на главном экране: от «очень мелкого» (0) до «очень крупного» (4). Складывается с общим размером шрифта (умножается на него). */
    public static final String[] TITLE_NAMES = {"Очень мелкий", "Меньше", "Стандарт", "Крупнее", "Очень крупный"};
    private static final float[] TITLE_K = {0.72f, 0.86f, 1f, 1.15f, 1.3f};
    public int titleSize() { return Math.max(0, Math.min(4, sp.getInt("titleSz", 2))); }
    public void setTitleSize(int v) { sp.edit().putInt("titleSz", v).apply(); }
    public float titleK() { return TITLE_K[titleSize()]; }

    /** Форма плиток на главном экране: 0 баннеры 16:9, 1 квадратные значки со скруглёнными углами. */
    public static final String[] SHAPE_NAMES = {"Баннеры", "Квадратные значки"};
    public static final float[] SQUARE_W = {0, 96, 120, 145, 175, 215, 260};      // сторона квадратной плитки для размеров из TILE_NAMES, в условных пикселях
    public int tileShape() { return sp.getInt("tileShape", 0) == 1 ? 1 : 0; }
    public void setTileShape(int v) { sp.edit().putInt("tileShape", v).apply(); }

    /** Имена, которые пользователь задал приложениям сам: пакет → имя (хранятся одной строкой JSON и попадают в резервную копию). */
    public String appNamesRaw() { return sp.getString("appNames", ""); }
    public java.util.Map<String, String> appNames() {
        java.util.Map<String, String> res = new java.util.HashMap<>();
        try {
            org.json.JSONObject o = new org.json.JSONObject(appNamesRaw());
            for (java.util.Iterator<String> it = o.keys(); it.hasNext(); ) {
                String k = it.next();
                res.put(k, o.getString(k));
            }
        } catch (org.json.JSONException ignored) {}       // имён ещё не задавали
        return res;
    }
    /** Пустое имя возвращает приложению его собственное. */
    public void setAppName(String pkg, String name) {
        java.util.Map<String, String> m = appNames();
        if (name.isEmpty()) m.remove(pkg); else m.put(pkg, name);
        sp.edit().putString("appNames", new org.json.JSONObject(m).toString()).apply();
    }

    /** Избранные приложения («Все приложения» показывает их первыми): пакеты в порядке пользователя. */
    public List<String> favs() {
        List<String> l = split(sp.getString("favs", ""));
        l.removeAll(menuHidden());
        return l;
    }
    public void setFavs(List<String> l) {
        List<String> visible = new ArrayList<>(l);
        visible.removeAll(menuHidden());
        sp.edit().putString("favs", join(visible)).apply();
    }

    public String vpnPkg() { return sp.getString("vpnPkg", ""); }
    public void setVpnPkg(String v) { sp.edit().putString("vpnPkg", v).apply(); }
    /**
     * Кнопка выбора источника сигнала. Пока пользователь не выбрал сам, она видна только там, где есть HDMI-входы
     * (на телевизорах); на приставках, у которых портов нет, скрыта.
     */
    public boolean showSourceBtn() {
        if (sp.contains("srcHide")) return !sp.getBoolean("srcHide", false);
        return hasHdmiInput(ctx);
    }
    public void setShowSourceBtn(boolean v) { sp.edit().putBoolean("srcHide", !v).apply(); }

    private static long hdmiAt;
    private static boolean hdmiVal;

    /** Есть ли у устройства HDMI-вход (телевизор). Результат запоминается; «нет» перепроверяется раз в минуту — вход мог ещё не успеть появиться при загрузке. */
    static boolean hasHdmiInput(Context c) {
        long now = android.os.SystemClock.elapsedRealtime();
        if (hdmiAt != 0 && (hdmiVal || now - hdmiAt < 60000L)) return hdmiVal;
        boolean r = false;
        try {
            android.media.tv.TvInputManager m = (android.media.tv.TvInputManager) c.getSystemService(Context.TV_INPUT_SERVICE);
            if (m != null) for (android.media.tv.TvInputInfo i : m.getTvInputList()) {
                if (i.getType() == android.media.tv.TvInputInfo.TYPE_HDMI) { r = true; break; }
            }
        } catch (Throwable ignored) {}
        hdmiAt = now;
        hdmiVal = r;
        return r;
    }

    /** Без стеклянной подложки и рамки под плитками приложений: надписи и просветы тогда считаются по самим плиткам. */
    public boolean noPanel() { return sp.getBoolean("noPanel", false); }
    public void setNoPanel(boolean v) { sp.edit().putBoolean("noPanel", v).apply(); }
    /** Кнопки «Все приложения» и «Лаунчер» стоят вверху, нижней панели «Настройки» нет. */
    public boolean panelTop() { return sp.getBoolean("panelTop", false); }
    public void setPanelTop(boolean v) { sp.edit().putBoolean("panelTop", v).apply(); }

    // ---- автосмена обоев ----
    /** Интервалы из прежних версий, секунды: по ним переводится сохранённый тогда номер в списке. */
    public static final long[] WP_SEC = {300, 1800, 3600, 10800, 21600, 43200, 86400, 172800, 604800, 1209600, 2592000};
    private int wpPreset() {
        // «wpInt4» — номер в нынешнем списке. В «wpInt3» первым был интервал 30 минут (сдвиг на один вперёд), в ещё более старом
        // «wpInt2» — 10 секунд: его номера совпадают с нынешними, а сами 10 секунд превращаются в 5 минут. По умолчанию — 24 часа.
        int v = sp.contains("wpInt4") ? sp.getInt("wpInt4", 6) : sp.contains("wpInt3") ? sp.getInt("wpInt3", 5) + 1 : sp.getInt("wpInt2", 6);
        return Math.max(0, Math.min(WP_SEC.length - 1, v));
    }
    /** Короче этого интервал не ставится: картинке нужно время прочитаться и плавно появиться. */
    public static final long WP_MIN_SEC = 5;
    /** Интервал смены обоев, секунды; по умолчанию сутки. */
    public long wpSec() { return Math.max(WP_MIN_SEC, sp.contains("wpSec") ? sp.getLong("wpSec", 86400) : WP_SEC[wpPreset()]); }
    public void setWpSec(long v) { sp.edit().putLong("wpSec", Math.max(WP_MIN_SEC, v)).apply(); }
    public long wpIntervalMs() { return wpSec() * 1000L; }
    /** Папка с обоями для автосмены: идентификатор папки в MediaStore и её название; пусто — автосмена выключена. */
    public String wpBucket() { return sp.getString("wpBucket", ""); }
    public String wpName() { return sp.getString("wpName", ""); }
    public void setWpFolder(String bucket, String name) {
        sp.edit().putString("wpBucket", bucket).putString("wpName", name).remove("wpSeen").remove("wpCur").remove("wpOnline").apply();
    }
    /** Выключает автосмену, из какого бы источника она ни шла. */
    public void clearWpFolder() { sp.edit().remove("wpBucket").remove("wpName").remove("wpSeen").remove("wpCur").remove("wpOnline").apply(); }
    /** Тема онлайн-автосмены (номер в Wallhaven.THEMES); -1 — обои берутся не из интернета. */
    public int wpOnline() { int v = sp.getInt("wpOnline", -1); return v >= 0 && v < Wallhaven.THEMES.length ? v : -1; }
    public void setWpOnline(int theme) {
        sp.edit().putInt("wpOnline", theme).remove("wpBucket").remove("wpName").remove("wpSeen").remove("wpCur").apply();
    }
    /** Сколько обоев, скачанных автосменой, хранить (0 — без ограничения). Скачанные вручную не считаются и не удаляются. */
    public static final int[] WH_LIMITS = {20, 50, 100, 0};
    public static final String[] WH_LIMIT_NAMES = {"20", "50", "100", "Без ограничения"};
    public int whLimit() { return Math.max(0, Math.min(WH_LIMITS.length - 1, sp.getInt("whLimit", 1))); }
    public void setWhLimit(int v) { sp.edit().putInt("whLimit", v).apply(); }
    /** Какие картинки папки уже были обоями в текущем круге (id через запятую) и какая стоит сейчас. */
    public String wpSeen() { return sp.getString("wpSeen", ""); }
    public void setWpSeen(String v) { sp.edit().putString("wpSeen", v).apply(); }
    public long wpCur() { return sp.getLong("wpCur", -1); }
    public void setWpCur(long v) { sp.edit().putLong("wpCur", v).apply(); }
    public long wpLast() { return sp.getLong("wpLast", 0); }
    public void setWpLast(long v) { sp.edit().putLong("wpLast", v).apply(); }
    /** Автосмена работает: выбрана папка или онлайн-тема и тип фона «Изображение». */
    public boolean wpActive() { return (!wpBucket().isEmpty() || wpOnline() >= 0) && bgMode() == 1; }

    public boolean showVpnBtn() { return sp.getBoolean("showVpn", true); }
    public void setShowVpnBtn(boolean v) { sp.edit().putBoolean("showVpn", v).apply(); }
    public boolean showNetBtn() { return sp.getBoolean("showNet", true); }
    public boolean showBluetoothBtn() { return sp.getBoolean("showBluetooth", true); }
    public void setShowBluetoothBtn(boolean v) { sp.edit().putBoolean("showBluetooth", v).apply(); }
    public void setShowNetBtn(boolean v) { sp.edit().putBoolean("showNet", v).apply(); }
    public boolean showGearBtn() { return sp.getBoolean("showGear", true); }
    public void setShowGearBtn(boolean v) { sp.edit().putBoolean("showGear", v).apply(); }
    public boolean showWeather() { return sp.getBoolean("showWeather", true); }
    public void setShowWeather(boolean v) { sp.edit().putBoolean("showWeather", v).apply(); }
    public boolean showDate() { return sp.getBoolean("date", true); }
    public void setShowDate(boolean v) { sp.edit().putBoolean("date", v).apply(); }

    public int theme() { return Math.max(0, Math.min(THEME_COLORS.length - 1, sp.getInt("theme", 3))); }
    public void setTheme(int v) { sp.edit().putInt("theme", v).apply(); }
    public int themeColor() { return THEME_COLORS[theme()]; }

    /** Сплошной фон: чёрный, графит и цвета градиентов, затемнённые до их яркости (градиент в среднем вдвое темнее своего цвета). */
    public static final String[] SOLID_NAMES = {"Чёрный", "Пурпур", "Океан", "Изумруд", "Графит", "Закат", "Индиго", "Бордо", "Бирюза"};
    public static final int[] SOLID_COLORS = {0xFF000000, 0xFF461538, 0xFF15324F, 0xFF154630, 0xFF6B6B6B, 0xFF582715, 0xFF24205A, 0xFF46131A, 0xFF0E454C};
    // «solidClr» — номер в списке сборки, где вторым был серый (его заменяет графит)
    public int solid() {
        int old = sp.getInt("solidClr", 0);
        int v = sp.getInt("solid2", old == 0 ? 0 : old == 1 ? 4 : old - 1);
        return Math.max(0, Math.min(SOLID_COLORS.length - 1, v));
    }
    public void setSolid(int v) { sp.edit().putInt("solid2", v).apply(); }
    /** Цвет, из которого строится фон: сплошной или цвет градиента. */
    public int bgColor() { return bgMode() == BG_SOLID ? SOLID_COLORS[solid()] : themeColor(); }

    // ---- приложения ----
    public Set<String> hidden() {
        return new HashSet<>(split(sp.getString("hidden", "")));
    }
    public void setHidden(Set<String> s) { sp.edit().putString("hidden", join(s)).apply(); }

    public Set<String> menuHidden() { return new HashSet<>(split(sp.getString("menuHidden", ""))); }
    public void setMenuHidden(Set<String> s) {
        List<String> top = favs();
        top.removeAll(s);
        sp.edit().putString("menuHidden", join(s)).putString("favs", join(top)).apply();
    }

    public List<String> order() { return split(sp.getString("order", "")); }
    public void setOrder(List<String> l) { sp.edit().putString("order", join(l)).apply(); }

    List<String> buttonOrder(boolean top) { return split(sp.getString(top ? "topOrder" : "panelOrder", "")); }
    void setButtonOrder(boolean top, List<String> order) { sp.edit().putString(top ? "topOrder" : "panelOrder", join(order)).apply(); }

    // ---- провайдер погоды ----
    public static final String[] W_NAMES = {"MET Norway", "7Timer!", "DWD (Brightsky)", "Open-Meteo"};
    /** 0 MET Norway (по умолчанию), 1 7Timer!, 2 DWD через Brightsky, 3 Open-Meteo. */
    public int wProvider() { return Math.max(0, Math.min(W_NAMES.length - 1, sp.getInt("wProv3", 0))); }
    public void setWProvider(int v) { sp.edit().putInt("wProv3", v).apply(); clearWeather(); }
    public String providerName() { return W_NAMES[wProvider()]; }

    public String city() { return sp.getString("city", ""); }
    public double lat() { return Double.longBitsToDouble(sp.getLong("lat", Double.doubleToLongBits(Double.NaN))); }
    public double lon() { return Double.longBitsToDouble(sp.getLong("lon", Double.doubleToLongBits(Double.NaN))); }
    public boolean hasLocation() { return !Double.isNaN(lat()) && !Double.isNaN(lon()); }
    public void setLocation(String name, double lat, double lon) {
        sp.edit().putString("city", name)
                .putLong("lat", Double.doubleToLongBits(lat))
                .putLong("lon", Double.doubleToLongBits(lon)).apply();
    }

    public String weatherJson(String key) { return sp.getString("w_" + key, ""); }
    public long weatherTime() { return sp.getLong("w_time", 0); }
    public void saveWeather(String cur, String h3, String h24) {
        sp.edit().putString("w_cur", cur).putString("w_h3", h3).putString("w_h24", h24)
                .putLong("w_time", System.currentTimeMillis()).apply();
    }
    public void clearWeather() { sp.edit().remove("w_cur").remove("w_h3").remove("w_h24").remove("w_time").apply(); }

    // ---- фон ----
    /** Затемнение картинки/видео на фоне, 0..80 %, по умолчанию 30 %. */
    public int bgDim() { return Math.max(0, Math.min(80, sp.getInt("bgDim", 30))); }
    public void setBgDim(int v) { sp.edit().putInt("bgDim", v).apply(); }
    /** Цвет фона самих настроек: при градиенте и сплошном цвете — выбранный, иначе графит. */
    public int settingsAccent() { return bgMode() == 0 || bgMode() == BG_SOLID ? bgColor() : THEME_COLORS[3]; }

    /** Насыщенность картинки/видео на фоне, 0..100 %, по умолчанию 100 % (без изменений). */
    public int bgSat() { return Math.max(0, Math.min(100, sp.getInt("bgSat", 100))); }
    public void setBgSat(int v) { sp.edit().putInt("bgSat", v).apply(); }

    public int bgBlur() { return sp.getInt("bgBlur", 0); }
    public void setBgBlur(int v) { sp.edit().putInt("bgBlur", v).apply(); }

    // ---- язык: "auto" (по системе), "ru", "en", "uk", "vi" ----
    public String lang() { return sp.getString("lang", "auto"); }
    public void setLang(String v) { sp.edit().putString("lang", v).apply(); }

    // ---- поиск ----
    public boolean showSearchBtn() { return sp.getBoolean("showSearch", true); }
    public void setShowSearchBtn(boolean v) { sp.edit().putBoolean("showSearch", v).apply(); }
    /** Выбранное приложение для поиска: «пакет|действие»; пусто — спросить при нажатии. */
    public String searchApp() { return sp.getString("searchApp", ""); }
    public void setSearchApp(String v) { sp.edit().putString("searchApp", v).apply(); }

    // ---- родительский контроль ----
    /** Ключи, которые не попадают в резервную копию и не меняются при восстановлении из неё. */
    public static final String[] SECURE_KEYS = {"pinHash", "pinSalt", "lockedApps", "kidMode"};

    public boolean hasPin() { return !sp.getString("pinHash", "").isEmpty(); }
    public void setPin(String pin) {
        String salt = Long.toHexString(new java.security.SecureRandom().nextLong());
        sp.edit().putString("pinSalt", salt).putString("pinHash", hashPin(salt, pin)).apply();
    }
    public boolean checkPin(String pin) {
        return hasPin() && sp.getString("pinHash", "").equals(hashPin(sp.getString("pinSalt", ""), pin));
    }
    /** Удаляет PIN-код вместе со всеми защитами приложений. */
    public void clearPin() { sp.edit().remove("pinHash").remove("pinSalt").remove("lockedApps").apply(); }
    private static String hashPin(String salt, String pin) {
        try {
            byte[] d = java.security.MessageDigest.getInstance("SHA-256").digest((salt + ":" + pin).getBytes("UTF-8"));
            StringBuilder b = new StringBuilder();
            for (byte x : d) b.append(String.format("%02x", x));
            return b.toString();
        } catch (Exception e) { return pin; }
    }
    public Set<String> locked() { return new HashSet<>(split(sp.getString("lockedApps", ""))); }
    public void setLocked(Set<String> s) { sp.edit().putString("lockedApps", join(s)).apply(); }
    public boolean isLocked(String pkg) { return hasPin() && locked().contains(pkg); }

    /** «Режим для бабушек»: меню приложений, системные настройки и настройки лаунчера не открываются. */
    public boolean kid() { return sp.getBoolean("kidMode", false); }
    public void setKid(boolean v) { sp.edit().putBoolean("kidMode", v).apply(); }

    /** Переводит массив названий на текущий язык. */
    public static String[] tr(String[] a) {
        String[] r = new String[a.length];
        for (int i = 0; i < a.length; i++) r[i] = L.t(a[i]);
        return r;
    }

    private static List<String> split(String s) {
        List<String> r = new ArrayList<>();
        if (s == null || s.isEmpty()) return r;
        for (String x : s.split("\n")) if (!x.isEmpty()) r.add(x);
        return r;
    }

    private static String join(java.util.Collection<String> c) {
        StringBuilder b = new StringBuilder();
        for (String x : c) { if (b.length() > 0) b.append('\n'); b.append(x); }
        return b.toString();
    }
}
