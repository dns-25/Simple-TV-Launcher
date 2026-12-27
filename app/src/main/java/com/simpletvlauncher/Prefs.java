package com.simpletvlauncher;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Все настройки лаунчера в одном месте. */
public class Prefs {

    private final SharedPreferences sp;
    private final Context ctx;
    private String wp = "";        // начало ключей автосмены: пусто — фон рабочего стола, «sv_» — заставка

    public Prefs(Context c) {
        ctx = c.getApplicationContext();
        sp = ctx.getSharedPreferences("glasstv", Context.MODE_PRIVATE);
        initBg();           // первым: пока настройки пусты, видно, что это новая установка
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

    /** Те же настройки, но «автосмена обоев» относится к картинке заставки: свои папка или тема, интервал и очередь. */
    Prefs forSaver() {
        Prefs p = new Prefs(ctx);
        p.wp = "sv_";
        return p;
    }
    boolean saverScope() { return !wp.isEmpty(); }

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

    public static final String[] BG_MODES = {"", "Изображение", "Видео", "Сплошной цвет"};
    public static final int BG_SOLID = 3;
    /** 1 картинка, 2 видео, 3 сплошной цвет. Номер 0 был у градиентов, которых больше нет. */
    public int bgMode() {
        int m = storedBgMode();
        return m == 1 || m == 2 ? m : BG_SOLID;
    }
    private int storedBgMode() {
        if (sp.contains("bgMode2")) return sp.getInt("bgMode2", 0);
        int old = sp.getInt("bgMode", 0);
        return old == 2 ? 1 : old == 3 ? 2 : 0;
    }
    /**
     * Настройки прежней версии (или её копии): градиент заменяется сплошным цветом того же названия, выбранный раньше
     * сплошной цвет остаётся. На новой установке ничего не пишется — действует «Океан».
     */
    private void initBg() {
        if (sp.contains("bg3")) return;
        boolean update = !sp.getAll().isEmpty();
        SharedPreferences.Editor e = sp.edit().putBoolean("bg3", true);
        if (!update) e.putBoolean("hideCity", true);      // новая установка: город в виджете погоды скрыт; у прежних всё как было
        if (update) {
            // у прежних версий по умолчанию было «Сверху», а приложения из «Всех приложений» открывались через меню
            if (!sp.contains("gridPin")) e.putInt("gridPin", 0);
            if (!sp.contains("oneTap")) e.putBoolean("oneTap", false);
            int mode = storedBgMode(), theme = Math.max(0, Math.min(8, sp.getInt("theme", 3)));
            if (mode == BG_SOLID) {
                int old = sp.getInt("solidClr", 0);
                if (!sp.contains("solid2")) e.putInt("solid2", old == 0 ? 0 : old == 1 ? 4 : old - 1);
            } else if (mode == 0 || !sp.contains("solid2")) e.putInt("solid2", (theme + 1) % 9);
            e.putInt("bgMode2", mode == 0 ? BG_SOLID : mode).remove("theme").remove("solidClr");
        }
        e.apply();
    }
    /** Видео (фон и заставка) выводится прямо на экран, см. VideoBg. */
    public boolean videoDirect() { return sp.getBoolean("videoDirect", false); }
    public void setVideoDirect(boolean v) { sp.edit().putBoolean("videoDirect", v).apply(); }

    public void setBgMode(int v) { sp.edit().putInt("bgMode2", v).remove("bgHold").apply(); }
    /**
     * Тип «Видео» уже выбран, а сам файл ещё нет: на экране остаётся прежний фон, пока человек не выберет видео.
     * bgMode() — что выбрано в настройках, bgShown() — что рисуется.
     */
    public void holdBg(int shown) { sp.edit().putInt("bgHold", shown).apply(); }
    public int bgShown() {
        int m = bgMode(), held = sp.getInt("bgHold", 0);
        return m == 2 && held != 0 ? held : m;
    }
    public boolean bgHeld() { return bgShown() != bgMode(); }
    /** Кнопка «Домой» ведёт в этот лаунчер (через службу спецвозможностей; по умолчанию да). */
    public boolean homeKey() { return sp.getBoolean("homeKey", true); }
    public void setHomeKey(boolean v) { sp.edit().putBoolean("homeKey", v).apply(); }
    /** Открывать лаунчер при включении ТВ (по умолчанию да). */
    /** Свой обработчик клавиш громкости: на прошивках, где при перехвате клавиш громкость меняется сразу на 2 шага (TCL). */
    public boolean volFix() { return sp.getBoolean("volFix", false); }
    public void setVolFix(boolean v) { sp.edit().putBoolean("volFix", v).apply(); }
    /** Альтернативная конфигурация службы: без перехвата клавиш (громкость как в системе), «Домой» ловится по появлению стокового лаунчера. */
    public boolean volAlt() { return sp.getBoolean("volAlt", false); }
    public void setVolAlt(boolean v) { sp.edit().putBoolean("volAlt", v).apply(); }
    /** Фикс удержания кнопок громкости: при нажатии громкости перехват клавиш службой спецвозможностей на несколько секунд снимается. */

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
    /** Название приложения под плиткой на главном экране. */
    public boolean showNames() { return sp.getBoolean("showNames", false); }
    public void setShowNames(boolean v) { sp.edit().putBoolean("showNames", v).apply(); }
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
    public int maxCols() { return tileShape() != SHAPE_BANNER ? 15 : 12; }
    public void setCols(int v) { sp.edit().putInt("cols", v).apply(); }
    /** Сколько плиток видно в окне «бесконечной ленты»; 0 — авто (по размеру плиток). Отдельно от сетки, чтобы у включивших ленту раньше ничего не поменялось. */
    public int stripCols() { int v = sp.getInt("stripCols", 0); return v <= 0 ? 0 : Math.max(3, Math.min(maxCols(), v)); }
    public void setStripCols(int v) { sp.edit().putInt("stripCols", v).apply(); }
    /** Приложение, вынесенное отдельной кнопкой (звёздочкой) в верхнюю капсулу; пусто — кнопки нет. */
    public String starPkg() { return sp.getString("starPkg", ""); }
    public void setStarPkg(String pkg) { sp.edit().putString("starPkg", pkg).apply(); }

    /** Приложение очистки ОЗУ для кнопки с ракетой; пусто — кнопки нет. */
    public String ramPkg() { return sp.getString("ramPkg", ""); }
    public void setRamPkg(String pkg) {
        boolean show = pkg.isEmpty() ? showRamBtn() : true;      // выбрали приложение — ракета нужна; «Не задано» переключатель не меняет
        sp.edit().putString("ramPkg", pkg).putBoolean("showRam", show).apply();
    }
    /** Ракета в капсуле; по умолчанию скрыта (у тех, кто уже выбрал приложение, остаётся). */
    public boolean showRamBtn() { return sp.getBoolean("showRam", !ramPkg().isEmpty()); }
    public void setShowRamBtn(boolean v) { sp.edit().putBoolean("showRam", v).apply(); }

    // ---- сетка приложений ----
    /** Размер плиток: 0 авто (по числу в ряду), 1…6 — очень маленькие, маленькие, небольшие, средние, крупные, огромные. */
    public static final String[] TILE_NAMES = {"Авто", "Очень маленькие", "Маленькие", "Небольшие", "Обычные", "Крупные"};
    public static final float[] TILE_W = {0, 128, 160, 200, 260, 340};      // ширина плитки в условных пикселях (экран 1920 на 1080)
    public int tileSize() {
        int v = sp.contains("tileSize2") ? sp.getInt("tileSize2", 0) : tileSizeFromOld(sp.getInt("tileSize", 0));
        return Math.max(0, Math.min(TILE_NAMES.length - 1, v));
    }
    public void setTileSize(int v) { sp.edit().putInt("tileSize2", v).apply(); }
    /** До появления «очень маленьких» номера размеров были на единицу меньше (кроме «авто»). */
    static int tileSizeFromOld(int old) { return old <= 0 ? 0 : old + 1; }
    /** Положение сетки по вертикали: 0 сверху, 1 по центру, 2 снизу. */
    public static final String[] PIN_NAMES = {"Сверху", "По центру", "Снизу"};
    public int gridPin() { return Math.max(0, Math.min(2, sp.getInt("gridPin", 1))); }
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
   /** «Бесконечная лента»: приложения в один ряд с горизонтальной прокруткой внутри неподвижной матовой панели. */
    public boolean strip() { return sp.getBoolean("strip", false); }
    public void setStrip(boolean v) { sp.edit().putBoolean("strip", v).apply(); }

    public boolean cycle() { return sp.getBoolean("cycle", false); }
    public void setCycle(boolean v) { sp.edit().putBoolean("cycle", v).apply(); }
    /** В контекстном меню приложения напротив названия пишется его версия. */
    public boolean showAppVersion() { return sp.getBoolean("showAppVersion", false); }
    public void setShowAppVersion(boolean v) { sp.edit().putBoolean("showAppVersion", v).apply(); }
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
    /** В меню «Все приложения» приложения показываются сеткой квадратных значков, а не списком. */
    public boolean menuGrid() { return sp.getBoolean("menuGrid", false); }
    public void setMenuGrid(boolean v) { sp.edit().putBoolean("menuGrid", v).apply(); }
    public boolean oneTap() { return sp.getBoolean("oneTap", true); }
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

    /** Размер часов и даты на главном экране. */
    public static final String[] CLOCK_NAMES = {"Мелкий", "Обычный", "Крупный"};
    private static final float[] CLOCK_K = {0.86f, 1f, 1.15f};
    /** Раньше было два размера («обычный» 0 и «крупный» 1, ключ clockSize); теперь четыре в ключе clockSize2, старое значение переносится. */
    public int clockSize() {
        int v = sp.contains("clockSize3") ? sp.getInt("clockSize3", 1) : sp.contains("clockSize2") ? sp.getInt("clockSize2", 2) - 1 : sp.getInt("clockSize", 0) + 1;
        return Math.max(0, Math.min(CLOCK_K.length - 1, v));
    }
    public void setClockSize(int v) { sp.edit().putInt("clockSize3", v).apply(); }
    public float clockK() { return CLOCK_K[clockSize()]; }

    /** Размер виджета погоды и капсулы с кнопками на главном экране. */
    public static final String[] TOP_NAMES = {"Обычный", "Крупный"};
    public int topSize() { return Math.max(0, Math.min(1, sp.getInt("topSize", 0))); }
    public void setTopSize(int v) { sp.edit().putInt("topSize", v).apply(); }
    public float topK() { return topSize() == 1 ? 1.18f : 1f; }

    /** Размер названия приложения на главном экране: от «очень мелкого» (0) до «очень крупного» (4). Складывается с общим размером шрифта (умножается на него). */
    public static final String[] TITLE_NAMES = {"Очень мелкий", "Меньше", "Обычный", "Крупнее", "Очень крупный"};
    private static final float[] TITLE_K = {0.72f, 0.86f, 1f, 1.15f, 1.3f};
    public int titleSize() { return Math.max(0, Math.min(4, sp.getInt("titleSz", 2))); }
    public void setTitleSize(int v) { sp.edit().putInt("titleSz", v).apply(); }
    public float titleK() { return TITLE_K[titleSize()]; }

    /** Форма плиток на главном экране: баннеры 16:9, квадратные значки со скруглёнными углами или круглые (те же значки, обрезанные по кругу). */
    public static final int SHAPE_BANNER = 0, SHAPE_SQUARE = 1, SHAPE_ROUND = 2;
    public static final String[] SHAPE_NAMES = {"Баннеры", "Квадратные", "Круглые"};
    public static final float[] SQUARE_W = {0, 96, 120, 145, 175, 215};      // сторона квадратной плитки для размеров из TILE_NAMES, в условных пикселях
    public int tileShape() { int v = sp.getInt("tileShape", 0); return v == SHAPE_SQUARE || v == SHAPE_ROUND ? v : SHAPE_BANNER; }
    public void setTileShape(int v) { sp.edit().putInt("tileShape", v).apply(); }

    // ---- готовые макеты главного экрана ----
    public static final String[] LAYOUT_NAMES = {"Баннеры, расположение по центру, три кнопки настроек снизу",
            "Квадратные значки, расположение снизу, настройки в верхней капсуле"};
    /** Форма, размер, в ряду, положение сетки, выравнивание, положение подписей, кнопки в капсуле. */
    private static final int[][] LAYOUTS = {{0, 0, 7, 1, 0, 0, 0}, {1, 2, 15, 2, 1, 1, 1}};

    /** Номер макета, которому настройки соответствуют сейчас, или -1. */
    public int layout() {
        int[] now = {tileShape(), tileSize(), cols(), gridPin(), gridAlign(), labelPos(), panelTop() ? 1 : 0};
        for (int i = 0; i < LAYOUTS.length; i++)
            if (java.util.Arrays.equals(now, LAYOUTS[i]) && showHdrs() && !noPanel()) return i;
        return -1;
    }
    public void applyLayout(int i) {
        int[] v = LAYOUTS[i];
        sp.edit().putInt("tileShape", v[0]).putInt("tileSize2", v[1]).putInt("cols", v[2]).putInt("gridPin", v[3])
                .putInt("gridAlign", v[4]).putInt("labelPos", v[5]).putBoolean("panelTop", v[6] == 1)
                .putBoolean("showHdrs", true).putBoolean("noPanel", false).apply();
        setShowAppsBtn(true);
        // квадратные значки: лента и название выбранного над ней; первый макет — обычная сетка без ленты и без названия над ней
        boolean sqLayout = i == 1;
        sp.edit().putBoolean("strip", sqLayout).putBoolean("showTitle", sqLayout).apply();
        if (sqLayout) setShowNames(false);          // название под плиткой заменяет название над сеткой, вдвоём они не нужны
    }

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
    /** Без стеклянной подложки под значками в капсуле и под погодой. */
    /** Кнопка источника сигнала всегда открывает меню лаунчера, не пытаясь вызвать системное окно (на прошивках, где то не открывается). */
    public boolean srcOwnMenu() { return sp.getBoolean("srcOwnMenu", false); }
    public void setSrcOwnMenu(boolean v) { sp.edit().putBoolean("srcOwnMenu", v).apply(); }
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
    // заставка: 1 — изображение, 2 — видео; интервалы в секундах, 0 — выключено
    public int saverType() { return sp.getInt("svType", 1) == 2 ? 2 : 1; }
    public void setSaverType(int v) { sp.edit().putInt("svType", v).apply(); }
    // включение отдельно от времени: выключенное время сохраняется. Кто уже задавал время раньше, остаётся с включённым
    public boolean saverOn() { return sp.getBoolean("svEnabled", sp.getLong("svSec", 0) > 0); }
    public long saverTime() { long v = sp.getLong("svSec", 0); return v > 0 ? v : 300; }
    public void setSaverOn(boolean v) { sp.edit().putLong("svSec", saverTime()).putBoolean("svEnabled", v).apply(); }
    /** Через сколько включать заставку; 0 — не включать. */
    public long saverSec() { return saverOn() ? saverTime() : 0; }
    public void setSaverSec(long v) {
        if (v > 0) sp.edit().putLong("svSec", v).putBoolean("svEnabled", true).apply();
        else setSaverOn(false);
    }
    public boolean offOn() { return sp.getBoolean("offEnabled", sp.getLong("offSec", 0) > 0); }
    public long offTime() { long v = sp.getLong("offSec", 0); return v > 0 ? v : 900; }
    public void setOffOn(boolean v) { sp.edit().putLong("offSec", offTime()).putBoolean("offEnabled", v).apply(); }
    public long offSec() { return offOn() ? offTime() : 0; }
    public void setOffSec(long v) {
        if (v > 0) sp.edit().putLong("offSec", v).putBoolean("offEnabled", true).apply();
        else setOffOn(false);
    }
    /** Предупреждение про системную заставку уже показывалось. */

    /** Среди обоев не показываются картинки меньше Full HD — обычно это значки. */
    public boolean hiResOnly() { return sp.getBoolean("hiResOnly", true); }
    public void setHiResOnly(boolean v) { sp.edit().putBoolean("hiResOnly", v).apply(); }

    // вид заставки: что на ней написано и где (затемнение 30 % постоянное)
    /** «svClock», «svDate», «svWeather»: по умолчанию показывается всё. */
    public boolean svOn(String key) { return sp.getBoolean(key, true); }
    public void setSvOn(String key, boolean v) { sp.edit().putBoolean(key, v).apply(); }
    public static final String[] SV_POS_NAMES = {"По центру", "Сверху", "Снизу", "Слева сверху", "Справа сверху", "Слева снизу", "Справа снизу", "Слева", "Справа"};
    public boolean svShuffle() { return sp.getBoolean("svShuffle", false); }
    public void setSvShuffle(boolean v) { sp.edit().putBoolean("svShuffle", v).apply(); }
    public static final String[] SV_SIZE_NAMES = {"Маленький", "Обычный", "Крупный", "Очень крупный"};
    public int svSize() { return Math.max(0, Math.min(SV_SIZE_NAMES.length - 1, sp.getInt("svSize2", 1))); }
    public void setSvSize(int v) { sp.edit().putInt("svSize2", v).apply(); }
    public int svPos() { return Math.max(0, Math.min(SV_POS_NAMES.length - 1, sp.getInt("svPos", 0))); }
    public void setSvPos(int v) { sp.edit().putInt("svPos", v).apply(); }

    public static final long WP_MIN_SEC = 5;
    /** Интервал смены обоев, секунды; по умолчанию сутки. */
    public long wpSec() { return Math.max(videoType() ? VIDEO_MIN_SEC : WP_MIN_SEC, saverScope() ? sp.getLong(wp + "wpSec", 300) : sp.contains("wpSec") ? sp.getLong("wpSec", 86400) : WP_SEC[wpPreset()]); }
    public void setWpSec(long v) {
        SharedPreferences.Editor e = sp.edit().putLong(wp + "wpSec", Math.max(videoType() ? VIDEO_MIN_SEC : WP_MIN_SEC, v));
        if (videoType()) e.remove(wp + "wpVEnd");       // задан интервал — «по завершению видео» выключается
        e.apply();
    }
    /** Видео перед сменой копируется целиком и плавно проявляется, поэтому чаще раза в 10 секунд оно не меняется. */
    public static final long VIDEO_MIN_SEC = 10;
    public long wpIntervalMs() { return wpSec() * 1000L; }
    /** Источник видеофона рабочего стола забывается вместе с файлом (заставки не касается). «videoSrc» — запись сборок 147–148. */
    void forgetVideo() { sp.edit().remove("wpVProv").remove("wpVBucket").remove("wpVName").remove("wpVSeen").remove("wpVCur").remove("videoSrc").apply(); }
    /** Видеофон из копии не восстанавливается: сплошной цвет и виньетка по умолчанию. */
    void dropToSolid() {
        sp.edit().remove("bgHold").remove("solid2").remove("vigSolid").commit();
        setBgMode(BG_SOLID);
    }
    /** Онлайн-видео: через сколько секунд менять ролик, не дожидаясь конца; 0 — по окончании. */
    public int videoCut() { return sp.getInt(wp + "wpVCut", 0); }
    public void setVideoCut(int sec) { sp.edit().putInt(wp + "wpVCut", sec).apply(); }
    /** Папка с обоями для автосмены: идентификатор папки в MediaStore и её название; пусто — автосмена выключена. */
    // У видеофонов своя папка и свой список показанных: тип фона (картинка или видео) выбирает, с какими записями работают эти методы
    boolean videoType() { return (saverScope() ? saverType() : bgMode()) == 2; }
    private String wk() { return wp + (videoType() ? "wpV" : "wp"); }
    public String wpBucket() { return sp.getString(wk() + "Bucket", ""); }
    public String wpName() { return sp.getString(wk() + "Name", ""); }
    /** Онлайн-видеофон: «aerial:N», N — источник видео (-1 — все); только для видео. */
    public String wpProvider() { return videoType() ? sp.getString(wk() + "Prov", "") : ""; }
    public void setWpProvider(String comp) {
        sp.edit().putString(wk() + "Prov", comp).remove(wk() + "Bucket").remove(wk() + "Name").remove(wk() + "Seen").remove(wk() + "Cur").apply();
    }
    /** Выключает только онлайн-видеофон (выбрано видео с устройства). */
    public void clearWpProvider() { sp.edit().remove(wk() + "Prov").remove(wk() + "Seen").apply(); }
    public void setWpFolder(String bucket, String name) {
        SharedPreferences.Editor e = sp.edit().putString(wk() + "Bucket", bucket).putString(wk() + "Name", name).remove(wk() + "Prov").remove(wk() + "Seen").remove(wk() + "Cur");
        if (!videoType()) e.remove(wp + "wpOnline");
        e.apply();
    }
    /** Выключает автосмену, из какого бы источника она ни шла (для видео — только автосмену видео). */
    public void clearWpFolder() {
        SharedPreferences.Editor e = sp.edit().remove(wk() + "Bucket").remove(wk() + "Name").remove(wk() + "Prov").remove(wk() + "Seen").remove(wk() + "Cur");
        if (!videoType()) e.remove(wp + "wpOnline");
        e.apply();
    }
    /** Тема онлайн-автосмены (номер в Wallhaven.THEMES); -1 — обои берутся не из интернета (у видео онлайна нет). */
    public int wpOnline() { if (videoType()) return -1; int v = sp.getInt(wp + "wpOnline", -1); return v >= 0 && v < Wallhaven.THEMES.length ? v : -1; }
    public void setWpOnline(int theme) {
        sp.edit().putInt(wp + "wpOnline", theme).remove(wp + "wpBucket").remove(wp + "wpName").remove(wp + "wpSeen").remove(wp + "wpCur").apply();
    }
    /** Сколько обоев, скачанных автосменой, хранить (0 — без ограничения). Скачанные вручную не считаются и не удаляются. */
    public static final int[] WH_LIMITS = {20, 50, 100, 0};
    public static final String[] WH_LIMIT_NAMES = {"20", "50", "100", "Без ограничения"};
    public int whLimit() { return Math.max(0, Math.min(WH_LIMITS.length - 1, sp.getInt("whLimit", 1))); }
    public void setWhLimit(int v) { sp.edit().putInt("whLimit", v).apply(); }
    /** Какие картинки папки уже были обоями в текущем круге (id через запятую) и какая стоит сейчас. */
    public String wpSeen() { return sp.getString(wk() + "Seen", ""); }
    public void setWpSeen(String v) { sp.edit().putString(wk() + "Seen", v).apply(); }
    public long wpCur() { return sp.getLong(wk() + "Cur", -1); }
    public void setWpCur(long v) { sp.edit().putLong(wk() + "Cur", v).apply(); }
    public long wpLast() { return sp.getLong(wp + "wpLast", 0); }
    public void setWpLast(long v) { sp.edit().putLong(wp + "wpLast", v).apply(); }
    /** Автосмена идёт по таймеру: онлайн-видеофон не в счёт, его ролики сменяют друг друга по окончании файла. */
    public boolean wpTimed() { return wpActive() && wpProvider().isEmpty() && !videoEnds(); }
    /** Видео из папки меняется по окончании ролика, а не по интервалу. */
    public boolean videoEnds() { return videoType() && wpProvider().isEmpty() && !wpBucket().isEmpty() && sp.getBoolean(wp + "wpVEnd", false); }
    public void setVideoEnds() { sp.edit().putBoolean(wp + "wpVEnd", true).apply(); }
    /** Ролики идут один за другим (онлайн-каталог или папка с переходом по окончании): VideoBg в конце файла берёт следующий. */
    public boolean videoQueue() { return !wpProvider().isEmpty() || videoEnds(); }
    /** Автосмена работает: выбрана папка (для картинки ещё и онлайн-тема), и тип фона — изображение или видео. */
    public boolean wpActive() {
        int type = saverScope() ? saverType() : bgMode();
        return (type == 1 || type == 2) && (!wpBucket().isEmpty() || wpOnline() >= 0 || !wpProvider().isEmpty());
    }

    /** Имя файла из интернета, который сейчас стоит обоями. */
    String whCur() { return sp.getString(wp + "whCur", ""); }
    void setWhCur(String v) { sp.edit().putString(wp + "whCur", v).apply(); }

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
    /** Часы на главном экране (по умолчанию есть). Без них нет и даты, а капсула значков стоит на их месте. */
    public boolean showClock() { return sp.getBoolean("showClock", true); }
    public void setShowClock(boolean v) { sp.edit().putBoolean("showClock", v).apply(); }
    public boolean dateShown() { return showClock() && showDate(); }
    /** Проверять обновления самому (по умолчанию нет). */
    public boolean autoUpdate() { return sp.getBoolean("autoUpdate", false); }
    public void setAutoUpdate(boolean v) { sp.edit().putBoolean("autoUpdate", v).apply(); }
    public void setShowDate(boolean v) { sp.edit().putBoolean("date", v).apply(); }

    /** Цвета фона и их яркие пары — для плашек плиток без баннера. */
    public static final String[] SOLID_NAMES = {"Чёрный", "Пурпур", "Океан", "Изумруд", "Графит", "Закат", "Индиго", "Бордо", "Бирюза"};
    public static final int[] SOLID_COLORS = {0xFF000000, 0xFF701A5A, 0xFF12508C, 0xFF0F7048, 0xFF80808A, 0xFF93380F, 0xFF352C9C, 0xFF7A1428, 0xFF08707C};
    private static final int[] TILE_COLORS = {0xFF282828, 0xFF9B2F7D, 0xFF2F6FB0, 0xFF2E9B6B, 0xFF6B6B6B, 0xFFC4572F, 0xFF4F46C8, 0xFF9C2A3A, 0xFF1F9AA8};
    public int solid() { return Math.max(0, Math.min(SOLID_COLORS.length - 1, sp.getInt("solid2", 2))); }
    public void setSolid(int v) { sp.edit().putInt("solid2", v).apply(); }
    public int bgColor() { return SOLID_COLORS[solid()]; }
    public int tileColor() { return TILE_COLORS[solid()]; }

    /** Виньетка, 0..100 %: своя для сплошного цвета (по умолчанию 70 %) и для картинки с видео (по умолчанию нет). */
    public int vignette(boolean solid) { return Math.max(0, Math.min(100, sp.getInt(solid ? "vigSolid" : "vigPic", solid ? 70 : 0))); }
    public void setVignette(boolean solid, int v) { sp.edit().putInt(solid ? "vigSolid" : "vigPic", v).apply(); }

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

    /** Порядок приложений в разделе «Скрытые приложения»; кого здесь нет, стоят после них по алфавиту. */
    public List<String> menuHiddenOrder() { return split(sp.getString("menuHiddenOrder", "")); }
    public void setMenuHiddenOrder(List<String> l) { sp.edit().putString("menuHiddenOrder", join(l)).apply(); }

    public List<String> order() { return split(sp.getString("order", "")); }
    public void setOrder(List<String> l) { sp.edit().putString("order", join(l)).apply(); }

    List<String> buttonOrder(boolean top) { return split(sp.getString(top ? "topOrder" : "panelOrder", "")); }
    void setButtonOrder(boolean top, List<String> order) { sp.edit().putString(top ? "topOrder" : "panelOrder", join(order)).apply(); }

    // ---- провайдер погоды ----
    public static final String[] W_NAMES = {"MET Norway", "7Timer!", "DWD (Brightsky)"};
    /** 0 MET Norway (по умолчанию), 1 7Timer!, 2 DWD через Brightsky. */
    public int wProvider() { return Math.max(0, Math.min(2, sp.getInt("wProv3", 0))); }
    public void setWProvider(int v) { sp.edit().putInt("wProv3", v).apply(); clearWeather(); }
    public String providerName() { return W_NAMES[wProvider()]; }

    /** Не показывать город в виджете на главном экране. */
    public boolean hideCity() { return sp.getBoolean("hideCity", false); }
    public void setHideCity(boolean v) { sp.edit().putBoolean("hideCity", v).apply(); }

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
    /** Затемнение картинки/видео на фоне, 0..100 %, по умолчанию 30 %. */
    public int bgDim() { return Math.max(0, Math.min(100, sp.getInt("bgDim", 30))); }
    public void setBgDim(int v) { sp.edit().putInt("bgDim", v).apply(); }

    /** Насыщенность картинки/видео на фоне, 0..100 %, по умолчанию 100 % (без изменений). */
    public int bgSat() { return Math.max(0, Math.min(100, sp.getInt("bgSat", 100))); }
    public void setBgSat(int v) { sp.edit().putInt("bgSat", v).apply(); }

    public int bgBlur() { return sp.getInt("bgBlur", 0); }
    public void setBgBlur(int v) { sp.edit().putInt("bgBlur", v).apply(); }

    // ---- язык: "auto" (по системе), "ru", "en" ----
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
    public static final String[] SECURE_KEYS = {"pinHash", "pinSalt", "lockedApps", "kidMode", "pinType", "pinFails", "pinLockUntil"};

    /** Три неверных кода подряд закрывают ввод на 5 минут. Возвращает 0, если ввод открыт, иначе сколько миллисекунд осталось. */
    public long pinLeft() { return Math.max(0L, sp.getLong("pinLockUntil", 0L) - System.currentTimeMillis()); }
    /** Учитывает попытку; true — после неё ввод закрыт. */
    public boolean pinFail() {
        int n = sp.getInt("pinFails", 0) + 1;
        if (n >= 3) { sp.edit().putInt("pinFails", 0).putLong("pinLockUntil", System.currentTimeMillis() + 5 * 60 * 1000L).apply(); return true; }
        sp.edit().putInt("pinFails", n).apply();
        return false;
    }
    public void pinOk() { sp.edit().putInt("pinFails", 0).apply(); }

    /** Тип PIN-кода: 0 цифры, 1 нажатия стрелок и OK на пульте. */
    public int pinType() { return sp.getInt("pinType", 0) == 1 ? 1 : 0; }
    public void setPinType(int v) { sp.edit().putInt("pinType", v).apply(); }
    /** Не показывать вводимый код (кроме момента, когда код задаётся в настройках). */
    public boolean pinHidden() { return sp.getBoolean("pinHidden", false); }
    public void setPinHidden(boolean v) { sp.edit().putBoolean("pinHidden", v).apply(); }
    public boolean hasPin() { return !sp.getString("pinHash", "").isEmpty(); }
    public void setPin(String pin) {
        String salt = Long.toHexString(new java.security.SecureRandom().nextLong());
        sp.edit().putString("pinSalt", salt).putString("pinHash", hashPin(salt, pin)).apply();
    }
    public boolean checkPin(String pin) {
        return hasPin() && sp.getString("pinHash", "").equals(hashPin(sp.getString("pinSalt", ""), pin));
    }
    /** Удаляет PIN-код вместе со всеми защитами приложений. */
    public void clearPin() { sp.edit().remove("pinHash").remove("pinSalt").remove("lockedApps").putBoolean("pinHidden", false).apply(); }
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
