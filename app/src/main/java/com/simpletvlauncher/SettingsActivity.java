package com.simpletvlauncher;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

/** Настройки лаунчера: внешний вид, фон, сетка, поиск, погода, приложения. */
public class SettingsActivity extends ScreenActivity {
    private Prefs prefs;
    private float s;
    private LinearLayout col;
    private final List<Runnable> refreshers = new ArrayList<>();
    private GlassView modeRow;
    private SnapList scroll;       // видны только целые строки
    private boolean weatherFocus;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = new Prefs(this);
        L.init(this);
        s = UI.scale(this);
        int W = getResources().getDisplayMetrics().widthPixels;
        weatherFocus = getIntent().getBooleanExtra("weather", false);

        FrameLayout root = new FrameLayout(this);
        bgView = new BgView(this, prefs.bgColor());
        root.addView(bgView, new FrameLayout.LayoutParams(-1, -1));
        TextView title = titleTv = UI.text(this, L.t("Настройки лаунчера"), 58 * s, 0xFFFFFFFF, GlassView.MED);
        FrameLayout.LayoutParams tl = new FrameLayout.LayoutParams(Math.round(W - 192 * s), Math.round(80 * s));
        tl.leftMargin = Math.round(119 * s);     // по надписи выбранной кнопки (список с 96 + поле строки 12 + отступ 25 − увеличение 14)
        tl.topMargin = Math.round(50 * s);
        root.addView(title, tl);

        col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setClipChildren(false);
        scroll = new SnapList(this, col);
        scroll.wholeRows();
        root.setClipChildren(false);
        // высота — по самому окну: если оно ниже экрана (системные полосы), нижняя строка всё равно видна целиком
        FrameLayout.LayoutParams svl = new FrameLayout.LayoutParams(Math.round(W - 192 * s), -1);
        svl.leftMargin = Math.round(96 * s);
        svl.topMargin = Math.round(142 * s);
        svl.bottomMargin = Math.round(20 * s);
        root.addView(scroll, svl);
        setContentView(root);
        liquid = LiquidGlass.watch(getWindow());
        rootView = root;
        saverTest = new Saver(this, root, new Saver.Host() {
            @Override public void starting() { liquid.hold(true); }
            @Override public void covered() {}
            @Override public void restore() { liquid.hold(false); }
            @Override public boolean blocked() { return false; }
            @Override public void closeMenus() {}
            @Override public void hold() {}
        }, true);

        // из виджета погоды настройки открываются сразу в разделе «Погода», иначе — на списке разделов
        page = getIntent().getIntExtra("page", weatherFocus ? P_WEATHER : 0);
        build();
        if (col.getChildCount() > 0) col.getChildAt(0).requestFocus();
    }

    private static final int P_HOME = 1, P_APPS = 2, P_BG = 3, P_SAVER = 4, P_WEATHER = 5, P_SAFE = 6, P_BACKUP = 7, P_SYS = 8, P_COUNT = 8;
    private int page;                      // 0 — список разделов, иначе номер раздела
    private TextView titleTv;
    private final List<GlassView> menuRows = new ArrayList<>();

    private String pageName(int p) {
        switch (p) {
            case P_HOME: return L.t("Главный экран");
            case P_APPS: return L.t("Приложения и сторонние интеграции");
            case P_BG: return L.t("Дизайн");
            case P_SAVER: return L.t("Заставка");
            case P_WEATHER: return L.t("Погода");
            case P_SAFE: return L.t("Защита");
            case P_BACKUP: return L.t("Резервное копирование");
            case P_SYS: return L.t("Системные настройки");
            default: return L.t("Настройки лаунчера");
        }
    }

    /** Настройки разбиты на разделы: сначала список разделов, внутри — их строки. Список строк собирается заново при смене раздела и режима фона. */
    private void build() {
        col.removeAllViews();
        refreshers.clear();
        menuRows.clear();
        titleTv.setText(pageName(page));
        switch (page) {
            case P_HOME: buildHome(); break;
            case P_APPS: buildApps(); break;
            case P_BG: buildBg(); break;
            case P_SAVER: buildSaver(); break;
            case P_WEATHER: buildWeather(); break;
            case P_SAFE: buildSafe(); break;
            case P_BACKUP: buildBackup(); break;
            case P_SYS: buildSys(); break;
            default:
                for (int i = 1; i <= P_COUNT; i++) {
                    final int p = i;
                    menuRows.add(row(pageName(i), () -> "", () -> openPage(p)));
                }
                row(L.t("Поддержать автора"), () -> "", this::showDonate);
        }
        refresh();
    }

    private void openPage(int p) {
        page = p;
        scroll.reset();
        build();
        if (col.getChildCount() > 0) col.getChildAt(0).requestFocus();
    }

    @Override public boolean dispatchKeyEvent(android.view.KeyEvent e) {
        if (saverTest != null && saverTest.view != null && saverTest.key(e)) return true;
        if (saverTest != null && e.getAction() == android.view.KeyEvent.ACTION_UP && saverTest.key(e)) return true;
        return ListCycle.key(col, e, false) || super.dispatchKeyEvent(e);
    }

    private Saver saverTest;

    @Override protected void onPause() {
        super.onPause();
        AerialCatalog.listener = null;
        if (saverTest != null) saverTest.stop();
    }

    @Override public void onBackPressed() {
        if (page == 0) { super.onBackPressed(); return; }
        int p = page;
        page = 0;
        scroll.reset();
        build();
        if (p <= menuRows.size()) menuRows.get(p - 1).requestFocus();      // фокус возвращается на только что закрытый раздел
    }

    // Высота строки одна во всех разделах. 82 подобрано под нынешние списки: на экран входит 10 строк без разделителей
    // или 9 строк с тремя разделителями, и пустота внизу всегда меньше строки
    private static final int ROW_H = 82, ROW_GAP = 10;

    /** Тонкая разделительная линия между группами строк: до кнопок сверху и снизу поровну. */
    private void divider() {
        android.view.View v = new android.view.View(this);
        v.setBackgroundColor(0x66A0A0A8);        // как в списке «Все приложения»
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.max(2, Math.round(3 * s)));
        lp.topMargin = Math.round(8 * s);
        lp.bottomMargin = Math.round(18 * s);
        lp.leftMargin = Math.round(28 * s);
        lp.rightMargin = Math.round(28 * s);
        col.addView(v, lp);
    }

    private void askLayout() {
        GlassDialog.menu(this, L.t("Выбрать из готовых макетов"), Prefs.tr(Prefs.LAYOUT_NAMES), Math.max(0, prefs.layout()), i -> {
            prefs.applyLayout(i);
            build();
            col.getChildAt(0).requestFocus();
        }).show();
    }

    private void buildHome() {
        row(L.t("Выбрать из готовых макетов"), () -> "", this::askLayout);
        divider();
        shapeRow = row(L.t("Форма плиток"), () -> L.t(Prefs.SHAPE_NAMES[prefs.tileShape()]), this::askShape);
        tileRow = row(L.t("Размер плиток"), () -> L.t(Prefs.TILE_NAMES[prefs.tileSize()]), this::askTile);
        stripRow = row(L.t("Бесконечная лента (один ряд с прокруткой по горизонтали)"), () -> prefs.strip() ? L.t("Вкл") : L.t("Выкл"), () -> {
            prefs.setStrip(!prefs.strip());
            build();            // у ленты число плиток в окне задаётся своей строкой (с вариантом «Авто»)
            stripRow.requestFocus();
        });
        if (!prefs.strip()) slider(L.t("Приложений в ряду"), 4, prefs.maxCols(), 1, prefs::cols, prefs::setCols, "");
        else stripColsRow = row(L.t("Приложений в ряду"), () -> prefs.stripCols() == 0 ? L.t("Авто") : String.valueOf(prefs.stripCols()), this::askStripCols);
        row(L.t("Положение сетки приложений"), () -> L.t(Prefs.PIN_NAMES[prefs.gridPin()]), () -> askOpt(L.t("Положение сетки приложений"), Prefs.PIN_NAMES, prefs.gridPin(), prefs::setGridPin));
        row(L.t("Выравнивание плиток"), () -> L.t(Prefs.ALIGN_NAMES[prefs.gridAlign()]), () -> askOpt(L.t("Выравнивание плиток"), Prefs.ALIGN_NAMES, prefs.gridAlign(), prefs::setGridAlign));
        toggle(L.t("Скрыть подложку приложений"), prefs::noPanel, prefs::setNoPanel);
        toggle(L.t("Циклический переход по ряду"), prefs::cycle, prefs::setCycle);
        divider();
        clockRow = row(L.t("Отображать часы"), () -> prefs.showClock() ? L.t("Вкл") : L.t("Выкл"), () -> {
            prefs.setShowClock(!prefs.showClock());
            build();            // без часов строк про дату и размер нет
            clockRow.requestFocus();
        });
        if (prefs.showClock()) {
            row(L.t("Размер часов и даты"), () -> L.t(Prefs.CLOCK_NAMES[prefs.clockSize()]), () -> askOpt(L.t("Размер часов и даты"), Prefs.CLOCK_NAMES, prefs.clockSize(), prefs::setClockSize));
            toggle(L.t("Показывать дату и день недели"), prefs::showDate, prefs::setShowDate);
        }
        toggle(L.t("Отображать название выбранного приложения"), prefs::showTitle, prefs::setShowTitle);
        namesRow = row(L.t("Название приложения под плиткой"), () -> prefs.showNames() ? L.t("Вкл") : L.t("Выкл"), () -> {
            boolean on = !prefs.showNames();
            prefs.setShowNames(on);
            if (on) prefs.setShowTitle(false);          // название под плиткой заменяет название над сеткой
            build();
            if (namesRow != null) namesRow.requestFocus();
        });
        row(L.t("Размер названия приложения"), () -> L.t(Prefs.TITLE_NAMES[prefs.titleSize()]), () -> askOpt(L.t("Размер названия приложения"), Prefs.TITLE_NAMES, prefs.titleSize(), prefs::setTitleSize));
        if (!prefs.panelTop()) toggle(L.t("Отображать подписи категорий"), prefs::showHdrs, prefs::setShowHdrs);      // с кнопками в капсуле категория одна, подписи скрыты сами
        row(L.t("Положение названия и подписей"), () -> L.t(Prefs.LABEL_NAMES[prefs.labelPos()]), () -> askOpt(L.t("Положение названия и подписей"), Prefs.LABEL_NAMES, prefs.labelPos(), prefs::setLabelPos));
        divider();
        row(L.t("Размер верхних кнопок и виджета погоды"), () -> L.t(Prefs.TOP_NAMES[prefs.topSize()]), () -> askOpt(L.t("Размер верхних кнопок и виджета погоды"), Prefs.TOP_NAMES, prefs.topSize(), prefs::setTopSize));
        toggle(L.t("Кнопка поиска"), prefs::showSearchBtn, prefs::setShowSearchBtn);
        toggle(L.t("Кнопка выбора источника сигнала"), prefs::showSourceBtn, prefs::setShowSourceBtn);
        toggle(L.t("Значок VPN"), prefs::showVpnBtn, prefs::setShowVpnBtn);
        toggle(L.t("Значок Bluetooth"), prefs::showBluetoothBtn, prefs::setShowBluetoothBtn);
        toggle(L.t("Значок сети"), prefs::showNetBtn, prefs::setShowNetBtn);
        toggle(L.t("Шестерня системных настроек"), prefs::showGearBtn, prefs::setShowGearBtn);
        row(L.t("Своё приложение (кнопка со звёздочкой)"), this::starLabel, this::askStar);
        row(L.t("Значок очистки ОЗУ (ракета)"), () -> L.t(prefs.showRamBtn() ? "Вкл" : "Выкл"), () -> {
            prefs.setShowRamBtn(!prefs.showRamBtn());
            if (prefs.showRamBtn() && prefs.ramPkg().isEmpty()) askRam();      // сразу предлагаем, чем чистить
        });
        row(L.t("Восстановить порядок значков в капсуле"), () -> "", () -> {
            prefs.setButtonOrder(true, new ArrayList<>());
            toast(L.t("Готово"));
        });
        divider();
        topRow = row(L.t("Кнопки настроек в капсуле вместо нижней панели"), () -> prefs.panelTop() ? L.t("Вкл") : L.t("Выкл"), () -> {
            prefs.setPanelTop(!prefs.panelTop());
            build();            // строка про кнопку «Все приложения» есть только с кнопками в капсуле
            topRow.requestFocus();
        });
        if (prefs.panelTop()) {
            toggle(L.t("Кнопка «Все приложения»"), prefs::showAppsBtn, prefs::setShowAppsBtn);
        }
    }

    private void buildApps() {
        row(L.t("Клиент для VPN"), () -> vpnLabel(), this::askVpn);
        row(L.t("Приложение для поиска"), () -> searchLabel(), this::askSearch);
        row(L.t("Провайдер очистки ОЗУ"), this::ramLabel, this::askRam);
        divider();
        menuTypeRow = row(L.t("Тип отображения меню «Все приложения»"), () -> L.t(prefs.menuGrid() ? "Сетка" : "Список"), () ->
                GlassDialog.menu(this, L.t("Тип отображения меню «Все приложения»"), Prefs.tr(new String[]{"Список", "Сетка"}), prefs.menuGrid() ? 1 : 0, v -> {
                    prefs.setMenuGrid(v == 1);
                    refresh();
                    if (menuTypeRow != null) menuTypeRow.requestFocus();
                }).show());
        divider();
        row(L.t("Скрыть сразу несколько приложений с главного экрана"), () -> prefs.hidden().size() + L.t(" скрыто"), () -> startActivity(new Intent(this, ManageActivity.class).putExtra("hide", true)));
        row(L.t("Вернуть все скрытые приложения на главный экран"), () -> prefs.hidden().size() + L.t(" скрыто"), this::askShowAll);
        row(L.t("Поднять сразу несколько приложений вверх списка (в меню «Все приложения»)"), () -> prefs.favs().size() + L.t(" поднято"), () -> startActivity(new Intent(this, ManageActivity.class).putExtra("fav", true)));
        toggle(L.t("Открывать приложения сразу вместо отображения контекстного меню (в меню «Все приложения»)"), prefs::oneTap, prefs::setOneTap);
        divider();
        toggle(L.t("Показывать версию приложения напротив названия (в контекстном меню)"), prefs::showAppVersion, prefs::setShowAppVersion);
    }

    private GlassView tileRow, shapeRow, topRow, stripRow, stripColsRow, menuTypeRow, namesRow, intervalRow;

    private void askShape() {
        GlassDialog.menu(this, L.t("Форма плиток"), Prefs.tr(Prefs.SHAPE_NAMES), prefs.tileShape(), i -> {
            prefs.setTileShape(i);
            build();            // у квадратных значков другой предел ползунка «Приложений в ряду»
            if (shapeRow != null) shapeRow.requestFocus();
        }).show();
    }

    private void askTile() {
        GlassDialog.menu(this, L.t("Размер плиток"), Prefs.tr(Prefs.TILE_NAMES), prefs.tileSize(), i -> {
            prefs.setTileSize(i);
            build();
            if (tileRow != null) tileRow.requestFocus();
        }).show();
    }

    private interface IntOpt { void set(int v); }

    private void askOpt(String title, String[] names, int cur, final IntOpt st) {
        GlassDialog.menu(this, title, Prefs.tr(names), cur, i -> { st.set(i); refresh(); }).show();
    }

    private void askGlass() {
        GlassDialog g = GlassDialog.menu(this, L.t("Эффект стекла на главном экране"), Prefs.tr(Prefs.GLASS_NAMES), prefs.glass(), i -> { prefs.setGlass(i); refresh(); });
        g.setMenuWarning(L.t("На видеофонах размытие не поддерживается"));
        g.show();
    }

    private void askFont() {
        GlassDialog.menu(this, L.t("Размер шрифта"), Prefs.tr(Prefs.FONT_NAMES), prefs.fontSize(), i -> {
            prefs.setFontSize(i);
            getIntent().putExtra("page", page);         // после пересоздания открывается тот же раздел
            recreate();
        }).show();
    }
    /** Вид выделения мог смениться: на самой нажатой строке разница видна сразу. */
    private void redrawFocus() {
        android.view.View f = getCurrentFocus();
        if (f instanceof GlassView) { ((GlassView) f).applyFocusScale(); f.invalidate(); }
    }

    private void buildBg() {
        int mode = prefs.bgMode();
        animRow = row(L.t("Анимации"), () -> L.t(Prefs.ANIM_NAMES[prefs.anim()]), this::askAnim);
        if (prefs.anim() == Prefs.ANIM_TVOS)
            row(L.t("Анимация отскока"), () -> L.t(Prefs.BOUNCE_NAMES[prefs.bounce()]), () ->
                    askOpt(L.t("Анимация отскока"), Prefs.BOUNCE_NAMES, prefs.bounce(), prefs::setBounce));
        // свечение и анимации tvOS взаимоисключающие (см. Prefs): включение свечения выключает их, и строки под «Анимациями» меняются
        if (prefs.anim() != Prefs.ANIM_TVOS)
        glowRow = row(L.t("Свечение выбранной плитки (несовместимо с анимациями tvOS)"), () -> prefs.glow() ? L.t("Вкл") : L.t("Выкл"), () -> {
            int was = prefs.anim();
            prefs.setGlow(!prefs.glow());
            if (prefs.anim() == was) { redrawFocus(); return; }
            build();
            glowRow.requestFocus();
        });
        row(L.t("Эффект стекла на главном экране"), () -> L.t(Prefs.GLASS_NAMES[prefs.glass()]), this::askGlass);
        toggle(L.t("Контрастные надписи"), prefs::readableText, v -> { prefs.setReadableText(v); bgView.syncLook(); });
        row(L.t("Инверсия цветов на светлых обоях"), () -> L.t(Prefs.LIGHT_NAMES[prefs.lightMode()]), () ->
                GlassDialog.menu(this, L.t("Инверсия цветов на светлых обоях"), Prefs.tr(Prefs.LIGHT_NAMES), prefs.lightMode(), i -> {
                    prefs.setLightMode(i);
                    bgView.syncLook();
                    refresh();
                }).show());
        divider();
        modeRow = row(L.t("Тип заднего фона"), () -> L.t(Prefs.BG_MODES[prefs.bgMode()]), this::askMode);
        if (mode == Prefs.BG_SOLID) {
            row(L.t("Цвет фона"), () -> L.t(Prefs.SOLID_NAMES[prefs.solid()]), this::askSolid);
            vignetteSlider(true);
        } else if (mode == 1) {
            row(L.t("Выбрать изображение"), () -> Bg.has(this) ? L.t("задано") : L.t("не задано"), this::askImageSource);
            wpRows();
            divider();
            slider(L.t("Затемнение"), 0, 100, 10, prefs::bgDim, prefs::setBgDim, " %");
            vignetteSlider(false);
            slider(L.t("Насыщенность"), 0, 100, 10, prefs::bgSat, prefs::setBgSat, " %");
            slider(L.t("Размытие"), 0, 100, 10, prefs::bgBlur, prefs::setBgBlur, " %");
        } else {
            videoRow = row(L.t("Выбрать видео"), () -> !prefs.wpProvider().isEmpty() ? AerialCatalog.label(prefs.wpProvider()) : Bg.hasVideo(this) && !prefs.bgHeld() ? L.t("задано") : L.t("не задано"), () ->
                    askVideoSource(false));
            directRow();
            wpRows();
            divider();
            slider(L.t("Затемнение"), 0, 100, 10, prefs::bgDim, prefs::setBgDim, " %");
            vignetteSlider(false);
            if (!prefs.videoDirect())       // при прямом выводе видео не перекрашивается
                slider(L.t("Насыщенность"), 0, 100, 10, prefs::bgSat, prefs::setBgSat, " %");
        }
    }

    private GlassView directView;

    private void directRow() {
        directView = row(L.t("Использовать прямой вывод видео (если ломается фон)"), () -> L.t(prefs.videoDirect() ? "Вкл" : "Выкл"), () -> {
            prefs.setVideoDirect(!prefs.videoDirect());
            bgView.syncLook();
            build();
            directView.requestFocus();
        });
    }

    private GlassView saverRow, saverOnRow, offOnRow, saverTimeRow, offTimeRow;

    private void buildSaver() {
        saverOnRow = row(L.t("Включить заставку"), () -> L.t(prefs.saverOn() ? "Вкл" : "Выкл"), () -> {
            prefs.setSaverOn(!prefs.saverOn());
            build();            // остальные строки есть только при включённой заставке
            saverOnRow.requestFocus();
            if (prefs.saverOn()) {         // при каждом включении, не только при первом
                GlassDialog.info(this, L.t("Системная заставка"), L.t("Чтобы заставки не конфликтовали друг с другом, отключите системную заставку в настройках устройства."),
                        new String[]{L.t("Понятно")}, i -> {}).show();
            }
        });
        if (prefs.saverOn())
            saverTimeRow = row(L.t("Время до заставки"), () -> IntervalPicker.format(prefs.saverTime()), () ->
                    GlassDialog.interval(this, L.t("Время до заставки"), prefs.saverTime(), Prefs.WP_MIN_SEC, false, 3, sec -> {
                        prefs.setSaverSec(sec);
                        build();            // «Отключить» убирает и саму строку
                        (sec > 0 ? saverTimeRow : saverOnRow).requestFocus();
                    }).show());
        if (!prefs.saverOn()) {
            offRows();
            return;
        }
        row(L.t("Проверить заставку"), () -> "", () -> {
            if (!Saver.hasFile(this, prefs)) toast(L.t("Сначала выберите изображение или видео для заставки"));
            else saverTest.show();
        });
        divider();
        String[][] shown = {{"svClock", "Часы"}, {"svDate", "Дата и день недели"}, {"svWeather", "Погода"}};
        for (String[] item : shown) toggle(L.t(item[1]), () -> prefs.svOn(item[0]), v -> prefs.setSvOn(item[0], v));
        divider();
        row(L.t("Размер часов, даты и погоды"), () -> L.t(Prefs.SV_SIZE_NAMES[prefs.svSize()]), () ->
                askOpt(L.t("Размер часов, даты и погоды"), Prefs.SV_SIZE_NAMES, prefs.svSize(), prefs::setSvSize));
        row(L.t("Расположение на экране"), () -> L.t(prefs.svShuffle() ? "Чередуется" : Prefs.SV_POS_NAMES[prefs.svPos()]), () ->
                GlassDialog.positions(this, L.t("Расположение на экране"), prefs.svPos(), i -> {
                    prefs.setSvPos(i);
                    prefs.setSvShuffle(false);      // выбрано определённое место
                    refresh();
                }).show());
        toggle(L.t("Чередовать расположение каждую минуту"), prefs::svShuffle, prefs::setSvShuffle);
        divider();
        final boolean video = prefs.saverType() == 2;
        saverRow = row(L.t("Тип заставки"), () -> L.t(Prefs.BG_MODES[prefs.saverType()]), () -> {
            String[] names = {L.t(Prefs.BG_MODES[1]), L.t(Prefs.BG_MODES[2])};
            GlassDialog.menu(this, L.t("Тип заставки"), names, prefs.saverType() - 1, i -> {
                prefs.setSaverType(i + 1);
                build();
                saverRow.requestFocus();
            }).show();
        });
        videoRow = row(video ? L.t("Выбрать видео") : L.t("Выбрать изображение"),
                () -> video && !prefs.forSaver().wpProvider().isEmpty() ? AerialCatalog.label(prefs.forSaver().wpProvider())
                        : Bg.saverFile(this, video).exists() ? L.t("задано") : L.t("не задано"), () -> {
            Intent pick = new Intent(this, BgPickerActivity.class).putExtra("saver", true).putExtra("video", video);
            if (video) askVideoSource(true);
            else GlassDialog.menu(this, L.t("Выбрать изображение"), sources(), i ->
                    startActivity(i == 0 ? pick : new Intent(this, WallhavenActivity.class).putExtra("saver", true))).show();
        });
        if (video && prefs.bgMode() != 2) directRow();      // фон не видео: настройка нужна заставке
        wpRows();
        divider();
        offRows();
    }

    /** Выключение телевизора — всегда в самом низу раздела. */
    private void offRows() {
        final boolean canOff = android.os.Build.VERSION.SDK_INT >= 28;
        offOnRow = row(L.t("Выключать ТВ через заданный интервал"), () -> canOff ? L.t(prefs.offOn() ? "Вкл" : "Выкл") : L.t("нужен Android 9 или новее"), () -> {
            if (!canOff) return;
            prefs.setOffOn(!prefs.offOn());
            build();
            offOnRow.requestFocus();
            if (prefs.offOn() && !HomeFix.isOn(this)) HomeFix.showHelp(this, this::refresh);
        });
        warn(offOnRow, () -> canOff && prefs.offOn());
        if (canOff && prefs.offOn())
            offTimeRow = row(L.t("Время до выключения ТВ"), () -> IntervalPicker.format(prefs.offTime()), () ->
                    GlassDialog.interval(this, L.t("Время до выключения ТВ"), prefs.offTime(), Prefs.WP_MIN_SEC, false, 3, sec -> {
                        prefs.setOffSec(sec);
                        build();
                        (sec > 0 ? offTimeRow : offOnRow).requestFocus();
                    }).show());
    }

    /** Строки автосмены обоев — одни и те же в «Дизайне» и в «Заставке». */
    private void wpRows() {
        final Prefs w = wp();
        final boolean video = w.videoType();
        final boolean cat = video && !w.wpProvider().isEmpty();       // онлайн-каталог видео сам меняет ролики: отдельная «автосмена» не нужна
        wpRow = cat ? null : row(L.t(video ? "Автосмена видео" : "Автосмена обоев"), this::wpLabel, this::askWpSource);
        wpShown = wpState();
        if (cat) videoCutRow(w);
        if (!w.wpActive()) return;
        if (!cat)      // у онлайн-видео своя строка (videoCutRow)
            intervalRow = row(L.t(video ? "Интервал смены видео" : "Интервал смены обоев"), () -> w.videoEnds() ? L.t("По завершению видео") : IntervalPicker.format(w.wpSec()),
                    video ? this::askVideoInterval : this::askWpInterval);
        final boolean desktop = page != P_SAVER;     // листать и откладывать картинки заставки незачем
        if (desktop) row(L.t(video ? "Следующее видео" : "Следующее изображение"), () -> "", this::nextWallpaper);
        if (w.wpOnline() >= 0) {
            if (desktop) row(L.t("Оставить текущие обои"), () -> "", this::keepWallpaper);
            row(L.t("Хранить обоев от автосмены"), () -> L.t(Prefs.WH_LIMIT_NAMES[prefs.whLimit()]), () ->
                    askOpt(L.t("Хранить обоев от автосмены"), Prefs.WH_LIMIT_NAMES, prefs.whLimit(), prefs::setWhLimit));
        }
    }

    private static final int[] CUT_SEC = {0, 60, 120, 180, 240, 300};
    private static final String[] CUT_NAMES = {"По завершению видео", "1 минута", "2 минуты", "3 минуты", "4 минуты", "5 минут"};

    private GlassView cutRow;

    private void videoCutRow(final Prefs w) {
        cutRow = row(L.t("Интервал автосмены видео"), () -> L.t(CUT_NAMES[cutIndex(w)]), () -> {
            String[] names = new String[CUT_NAMES.length];
            for (int i = 0; i < names.length; i++) names[i] = L.t(CUT_NAMES[i]);
            GlassDialog d = GlassDialog.menu(this, L.t("Интервал автосмены видео"), names, cutIndex(w), i -> {
                w.setVideoCut(CUT_SEC[i]);
                refresh();
            });
            d.setMenuMessage(L.t("Если видео закончится раньше выбранного интервала, оно всё равно сменится.") + "\n"
                    + L.t("Если следующее видео не успеет загрузиться, текущее будет запущено заново."), true);
            d.tintMessage(0xFFFFD54F);
            d.fitMessageLines();
            d.show();
        });
    }

    private static int cutIndex(Prefs w) {
        for (int i = 1; i < CUT_SEC.length; i++) if (CUT_SEC[i] == w.videoCut()) return i;
        return 0;
    }
    /** Чьей автосменой управляют строки открытого раздела. */
    private Prefs wp() { return page == P_SAVER ? prefs.forSaver() : prefs; }

    private void vignetteSlider(boolean solid) {
        slider(L.t("Виньетка"), 0, 100, 10, () -> prefs.vignette(solid), v -> prefs.setVignette(solid, v), " %");
    }

    private void buildWeather() {
        toggle(L.t("Виджет погоды на главном экране"), prefs::showWeather, prefs::setShowWeather);
        row(L.t("Источник погоды"), () -> prefs.providerName(), this::askProvider);
        row(L.t("Единицы измерения"), () -> unitsLabel(), this::askUnits);
        row(L.t("Город"), () -> prefs.hasLocation() ? prefs.city() : L.t("не выбран"), this::askCity);
        toggle(L.t("Скрыть город из виджета (его место займёт текущая погода)"), prefs::hideCity, prefs::setHideCity);
        row(L.t("Обновить погоду сейчас"), () -> "", this::refreshWeather);
        row(L.t("Сбросить данные погоды"), () -> "", () -> { prefs.clearWeather(); toast(L.t("Кэш погоды очищен")); });
    }

    private void buildSafe() {
        row(L.t("Родительский контроль"), () -> prefs.hasPin() ? L.t("PIN-код задан") + " · " + L.t(prefs.pinType() == 1 ? "стрелки пульта" : "цифры") : L.t("не задан"), this::askParental);
        toggle(L.t("Не отображать ввод PIN-кода"), prefs::pinHidden, v -> { prefs.setPinHidden(v); if (v) showPinHiddenInfo(); });
        toggle(L.t("Режим для бабушек"), prefs::kid, v -> { prefs.setKid(v); if (v) showKidInfo(); });
    }

    private void buildBackup() {
        row(L.t("Создать резервную копию"), () -> L.t("в «Загрузки»"), this::doBackup);
        row(L.t("Восстановить из копии"), () -> "", this::askRestore);
        row(L.t("Сбросить настройки лаунчера"), () -> "", this::askFactoryReset);
    }

    private GlassView volFixRow;

    private void showVolAltInfo() {
        GlassDialog.info(this, L.t("Альтернативная конфигурация"), L.t("Служба спецвозможностей перестаёт перехватывать нажатия кнопок пульта, поэтому громкость, в том числе удержание, работает как в системе. Кнопка «Домой» тогда ловится иначе: когда на экране появляется стоковый лаунчер, сразу открывается Simple TV Launcher. Из-за этого возможна короткая вспышка стокового лаунчера. Перезапуск службы не нужен."),
                new String[]{L.t("Понятно")}, i -> {}).show();
    }

    private void buildSys() {
        row(L.t("Язык приложения"), this::langLabel, this::askLang);
        row(L.t("Формат времени"), () -> prefs.clock12() ? L.t("12 часов") : L.t("24 часа"), () -> prefs.setClock12(!prefs.clock12()));
        row(L.t("Размер шрифта"), () -> L.t(Prefs.FONT_NAMES[prefs.fontSize()]), this::askFont);
        toggle(L.t("Циклическая прокрутка списков"), prefs::cycleLists, prefs::setCycleLists);
        divider();
        row(L.t("Сменить лаунчер по умолчанию"), () -> "", () -> { prepareVeil(); awaitHome = true; if (rootView != null) rootView.postDelayed(() -> awaitHome = false, 6000); UI.action(this, Settings.ACTION_HOME_SETTINGS); });
        row(L.t("Принудительно назначить Simple TV Launcher главным (через ADB или Root)"), () -> "", this::showForceHome);
        divider();
        // оба пункта включены по умолчанию, но без доступа к спецвозможностям не работают — пока он нужен, но не получен, рядом с «Вкл» жёлтый «!»
        warn(row(L.t("Кнопка домой ведёт в Simple TV Launcher (нужны спецвозможности)"), () -> prefs.homeKey() ? L.t("Вкл") : L.t("Выкл"), () -> prefs.setHomeKey(!prefs.homeKey())), prefs::homeKey);
        toggle(L.t("Альтернативная конфигурация спецвозможностей (без перехвата клавиш)"), prefs::volAlt, v -> { prefs.setVolAlt(v); if (v) showVolAltInfo(); });
        volFixRow = row(L.t("Исправить двойной шаг громкости (если громкость меняется на 2 деления за нажатие)"), () -> prefs.volFix() ? L.t("Вкл") : L.t("Выкл"), () -> {
            prefs.setVolFix(!prefs.volFix());
            build();
            if (volFixRow != null) volFixRow.requestFocus();
        });
        bootRow = row(L.t("Автозапуск лаунчера при включении устройства (нужны спецвозможности)"), () -> prefs.bootHome() ? L.t("Вкл") : L.t("Выкл"), () -> {
            prefs.setBootHome(!prefs.bootHome());
            build();            // строка про возврат лаунчера есть только при включённом автозапуске
            if (bootRow != null) bootRow.requestFocus();
        });
        warn(bootRow, prefs::bootHome);
        // только телевизору (есть входы) и только когда при включении остаётся сам лаунчер, а не приложение или вход
        if (prefs.bootHome() && prefs.autoApp().isEmpty() && prefs.autoInput().isEmpty() && !Inputs.list(this).isEmpty())
            row(L.t("Вернуть лаунчер после перезагрузки (если другое устройство забирает экран)"), () -> repeatName(prefs.homeRepeat()), this::askHomeRepeat);
        toggle(L.t("Возвращаться на главный экран лаунчера при выходе из сна"), prefs::wakeHome, v -> { prefs.setWakeHome(v); if (v) { prefs.setWakeApp(false); prefs.setWakeInput(false); } });
        final GlassView access = row(L.t("Доступ к спецвозможностям"), () -> HomeFix.isOn(this) ? L.t("Получен") : L.t("Отсутствует"), () -> HomeFix.showHelp(this, this::refresh));
        refreshers.add(() -> { access.tint = HomeFix.needed(this) ? 0x70FFB020 : 0; access.invalidate(); });     // подсвечена, пока доступ нужен, но не получен
        divider();
        autoRow = row(L.t("Запускать выбранное приложение при включении устройства"), this::autoLabel, this::askAutoApp);
        if (!prefs.autoApp().isEmpty())
            toggle(L.t("Запускать выбранное приложение при выходе из сна"), prefs::wakeApp, v -> { prefs.setWakeApp(v); if (v) { prefs.setWakeHome(false); prefs.setWakeInput(false); } });
        // строки про вход нужны только телевизору: у приставки входных портов нет
        if (!prefs.autoInput().isEmpty() || !Inputs.list(this).isEmpty()) {
            divider();
            inputRow = row(L.t("Переключаться на HDMI-вход при включении устройства"), () -> prefs.autoInput().isEmpty() ? L.t("не выбран") : prefs.autoInputName(), this::askAutoInput);
            if (!prefs.autoInput().isEmpty()) {
                row(L.t("Повторить переключение после перезагрузки (если другое устройство забирает экран)"), () -> repeatName(prefs.inputRepeat()), this::askInputRepeat);
                toggle(L.t("Переключаться на выбранный вход при выходе из сна"), prefs::wakeInput, v -> { prefs.setWakeInput(v); if (v) { prefs.setWakeHome(false); prefs.setWakeApp(false); } });
            }
        }
        divider();
        row(L.t("О приложении"), () -> L.t("версия ") + versionName(), this::showAbout);
        updateRow = row(L.t("Проверить наличие обновлений"), () -> "", () -> Update.check(this));
        toggle(L.t("Проверять обновления автоматически"), prefs::autoUpdate, prefs::setAutoUpdate);
    }

    private void showDonate() {
        GlassDialog.picture(this, L.t("Поддержать автора приложения"), L.t("Simple TV Launcher — полностью бесплатное приложение. Весь его функционал доступен сразу и без каких-либо платежей. Поддержка автора не даст вам никаких дополнительных плюшек, а лишь позволит выразить свою благодарность.")
                + "\n\n" + L.t("Если вас это устраивает, можете отсканировать QR-код с телефона и пожертвовать на дальнейшее развитие приложения любую сумму от 50 руб. Поддерживается оплата по СБП и через реквизиты банковской карты. Заранее спасибо!"),
                new DonateQr(), L.t("Закрыть")).show();
    }

    private GlassView autoRow, inputRow, bootRow, clockRow, updateRow;

    /** Вход, на который телевизор переключится при включении: те же названия и значки, что в меню источника сигнала. */
    private void askAutoInput() {
        final List<Inputs.Entry> inputs = Inputs.list(this);
        if (inputs.isEmpty() && prefs.autoInput().isEmpty()) { toast(L.t("Источники сигнала не найдены")); return; }
        String[] names = new String[inputs.size() + 1];
        int[] kinds = new int[names.length];
        names[0] = L.t("Не использовать");
        kinds[0] = Icons.INPUT;
        int cur = 0;
        for (int i = 0; i < inputs.size(); i++) {
            names[i + 1] = inputs.get(i).label;
            kinds[i + 1] = inputs.get(i).kind;
            if (cur == 0 && inputs.get(i).port.equals(prefs.autoInput())) cur = i + 1;
        }
        GlassDialog.menuIcons(this, L.t("Переключаться на HDMI-вход при включении устройства"), names, kinds, cur, i -> {
            if (i == 0) prefs.setAutoInput("", "");
            else prefs.setAutoInput(inputs.get(i - 1).port, inputs.get(i - 1).label);
            build();            // строка про выход из сна есть только при выбранном входе
            if (inputRow != null) inputRow.requestFocus();
        }).show();
    }

    private static final int[] REPEAT_SEC = {0, 10, 15, 20};
    private static final String[] REPEAT_NAMES = {"Выкл", "через 10 секунд", "через 15 секунд", "через 20 секунд"};

    private static String repeatName(int sec) {
        for (int i = 0; i < REPEAT_SEC.length; i++) if (REPEAT_SEC[i] == sec) return L.t(REPEAT_NAMES[i]);
        return L.t(REPEAT_NAMES[0]);
    }

    private void askInputRepeat() {
        int cur = 0;
        for (int i = 0; i < REPEAT_SEC.length; i++) if (REPEAT_SEC[i] == prefs.inputRepeat()) cur = i;
        askOpt(L.t("Повторить переключение после перезагрузки"), REPEAT_NAMES, cur, i -> prefs.setInputRepeat(REPEAT_SEC[i]));
    }

    private void askHomeRepeat() {
        int cur = 0;
        for (int i = 0; i < REPEAT_SEC.length; i++) if (REPEAT_SEC[i] == prefs.homeRepeat()) cur = i;
        askOpt(L.t("Вернуть лаунчер после перезагрузки"), REPEAT_NAMES, cur, i -> prefs.setHomeRepeat(REPEAT_SEC[i]));
    }

    interface Getter { boolean get(); }
    interface Setter { void set(boolean v); }
    interface Text { String get(); }

    private void toggle(String label, final Getter g, final Setter st) {
        row(label, () -> g.get() ? L.t("Вкл") : L.t("Выкл"), () -> st.set(!g.get()));
    }

    private GlassView row(String label, final Text value, final Runnable action) {
        final GlassView r = new GlassView(this);
        r.left = true;
        r.centerDots = true;        // точка-разделитель — по центру строчных букв
        r.label = label;
        r.radius = 42 * s;
        r.setOnClickListener(v -> { action.run(); refresh(); });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.round(ROW_H * s));
        lp.bottomMargin = Math.round(ROW_GAP * s);
        lp.leftMargin = Math.round(12 * s);
        lp.rightMargin = Math.round(12 * s);
        col.addView(r, lp);
        refreshers.add(() -> { r.value = value.get(); r.invalidate(); });
        return r;
    }

    /** Жёлтый «!» в кружке слева, пока нет доступа к спецвозможностям. */
    private void warn(final GlassView r, final Getter on) {
        refreshers.add(() -> { r.warn = on.get() && !HomeFix.isOn(this); r.invalidate(); });
    }

    interface IntGet { int get(); }
    interface IntSet { void set(int v); }

    /** Строка-ползунок: ◄ ► меняют значение, применяется сразу. */
    private class Slider extends GlassView {
        final int min, max, step;
        final IntGet g;
        final IntSet st;
        final String unit;

        Slider(String label, int min, int max, int step, IntGet g, IntSet st, String unit) {
            super(SettingsActivity.this);
            this.min = min; this.max = max; this.step = step; this.g = g; this.st = st; this.unit = unit;
            this.label = label;
            left = true;
            value = g.get() + unit;
        }


        @Override public boolean onKeyDown(int k, android.view.KeyEvent e) {
            if (k == android.view.KeyEvent.KEYCODE_DPAD_LEFT || k == android.view.KeyEvent.KEYCODE_DPAD_RIGHT) {
                int v = Math.max(min, Math.min(max, g.get() + (k == android.view.KeyEvent.KEYCODE_DPAD_RIGHT ? step : -step)));
                if (v != g.get()) { st.set(v); value = v + unit; invalidate(); bgView.syncLook(); }      // затемнение и насыщенность видны на самих настройках сразу
                return true;
            }
            return super.onKeyDown(k, e);
        }

        @Override protected void drawContent(android.graphics.Canvas c) {
            super.drawContent(c);
            float w = getWidth(), h = getHeight(), pad = h * 0.3f;
            float x0 = w * 0.46f, x1 = w - pad - h * 1.9f, y = h / 2f;
            boolean dk = isFocused() && !UI.tvos;
            float f = (g.get() - min) / (float) (max - min);
            p.setShader(null);
            p.setStyle(android.graphics.Paint.Style.STROKE);
            p.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            p.setStrokeWidth(h * 0.09f);
            p.setColor(dk ? 0x33000000 : 0x40FFFFFF);
            c.drawLine(x0, y, x1, y, p);
            p.setColor(dk ? 0xFF1B1B22 : 0xFFFFFFFF);
            c.drawLine(x0, y, x0 + (x1 - x0) * f, y, p);
            p.setStyle(android.graphics.Paint.Style.FILL);
            c.drawCircle(x0 + (x1 - x0) * f, y, h * 0.16f, p);
        }
    }

    private void slider(String label, int min, int max, int step, IntGet g, IntSet st, String unit) {
        final Slider r = new Slider(label, min, max, step, g, st, unit);
        r.radius = 42 * s;
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.round(ROW_H * s));
        lp.bottomMargin = Math.round(ROW_GAP * s);
        lp.leftMargin = Math.round(12 * s);
        lp.rightMargin = Math.round(12 * s);
        col.addView(r, lp);
        refreshers.add(() -> { r.value = g.get() + unit; r.invalidate(); });
    }

    private void refresh() {
        for (Runnable r : refreshers) r.run();
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        if (code == 72) doBackup();
        if (code == 73) {
            if (res.length > 0 && res[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) enableOnline(pendingTheme);
            else toast(L.t("Без доступа к памяти обои не сохранить"));
        }
    }

    private void doBackup() {
        // на Android 6–9 для записи в «Загрузки» нужно разрешение
        if (android.os.Build.VERSION.SDK_INT >= 23 && android.os.Build.VERSION.SDK_INT <= 28
                && checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.WRITE_EXTERNAL_STORAGE}, 72);
            return;
        }
        if (backingUp) return;
        backingUp = true;
        toast(L.t("Сохранение…"));
        // копия с видеофоном весит сотни мегабайт: пишется в фоне и потоком, а не целиком в памяти на главном потоке
        final android.content.Context app = getApplicationContext();
        Weather.IO.execute(() -> {
            String msg;
            try { msg = L.t("Сохранено: ") + Backup.save(app); }
            catch (Throwable e) { msg = L.t("Не удалось сохранить: ") + (e instanceof OutOfMemoryError ? L.t("не хватило памяти") : e.getMessage()); }
            final String m = msg;
            runOnUiThread(() -> { backingUp = false; if (!isDestroyed()) toast(m); });
        });
    }

    private boolean backingUp;

    private void askRestore() { startActivity(new Intent(this, BackupPickerActivity.class)); }

    /** Сброс стирает и PIN-код с защитой приложений, поэтому, если он задан, после подтверждения спрашивается и он. */
    private void askFactoryReset() {
        GlassDialog.menu(this, L.t("Сбросить настройки лаунчера до заводских?"), new String[]{L.t("ОК"), L.t("Отмена")}, 1, i -> {
            if (i != 0) return;
            if (prefs.hasPin()) Parental.askPin(this, prefs, L.t("Сброс настроек"), L.t("Введите текущий PIN-код"), this::factoryReset).show();
            else factoryReset();
        }).show();
    }

    private void factoryReset() {
        Backup.factoryReset(this);
        toast(L.t("Настройки сброшены"));
        // задача пересоздаётся целиком: главный экран собирается заново, уже с начальными настройками
        Wake.startAsHome(this, Intent.FLAG_ACTIVITY_CLEAR_TASK);
        finish();
    }

    private void toast(String m) { Toast.makeText(this, m, Toast.LENGTH_SHORT).show(); }

    private FrameLayout rootView;
    private android.widget.ImageView veil;
    private LiquidGlass liquid;

    private long versionCode() {
        try {
            android.content.pm.PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            return android.os.Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
        } catch (Throwable e) { return 0; }
    }

    private String versionName() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Throwable e) { return ""; }
    }

    /** Системное окно выбора лаунчера прозрачное и ложится поверх настроек: под ним размываем и затемняем экран, чтобы текст не сливался. */
    private android.graphics.Bitmap veilBmp;

    /** Готовим размытую копию заранее (в момент нажатия), а на экран выводим позже — когда системное окно действительно появилось. */
    private void prepareVeil() {
        veilBmp = null;
        try {
            android.view.View d = getWindow().getDecorView();
            int w = d.getWidth(), h = d.getHeight();
            if (w <= 0 || h <= 0) return;
            android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(Math.max(8, w / 8), Math.max(8, h / 8), android.graphics.Bitmap.Config.ARGB_8888);
            android.graphics.Canvas c = new android.graphics.Canvas(b);
            c.scale(b.getWidth() / (float) w, b.getHeight() / (float) h);
            d.draw(c);
            android.graphics.Bitmap bl = Backdrop.blur(b, 3);
            new android.graphics.Canvas(bl).drawColor(0x99000000);
            veilBmp = bl;
        } catch (Throwable ignored) {}
    }

    private void showVeil() {
        if (veilBmp == null || rootView == null) return;
        hideVeil();
        veil = new android.widget.ImageView(this);
        veil.setScaleType(android.widget.ImageView.ScaleType.FIT_XY);
        veil.setImageBitmap(veilBmp);
        rootView.addView(veil, new FrameLayout.LayoutParams(-1, -1));
    }

    /** Окно настроек потеряло фокус — значит, системное окно выбора лаунчера уже на экране: размываем фон под ним. */
    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (!hasFocus && awaitHome) { awaitHome = false; showVeil(); liquid.hold(true); veiled = true; }      // стекло tvOS лежит поверх окна и повисло бы на пустом экране
    }

    private boolean awaitHome;      // нажали «Сменить лаунчер по умолчанию», ждём, пока системное окно реально откроется

    private boolean veiled;

    private void hideVeil() {
        if (veil != null && rootView != null) rootView.removeView(veil);
        veil = null;
        if (veiled) { veiled = false; liquid.hold(false); }
    }

    @Override void beforeRescale() { getIntent().putExtra("page", page); }

    @Override protected void onResume() {
        super.onResume();
        awaitHome = false;
        hideVeil();
        bgView.refresh(prefs.bgColor());     // например, после выбора другой картинки или видео
        bgView.syncLook();
        AerialCatalog.listener = () -> runOnUiThread(() -> { if (!isDestroyed() && !refreshers.isEmpty()) refresh(); });
        // включили, выключили или сменили источник автосмены — набор строк под ней другой
        if ((page == P_BG && prefs.bgMode() != Prefs.BG_SOLID || page == P_SAVER && prefs.saverOn()) && wpState() != wpShown) {
            build();
            if (wpRow != null) wpRow.requestFocus();
        }
        if (!refreshers.isEmpty()) refresh();
    }

    /** 0 автосмены нет, 1 из папки, 2 из интернета. */
    private int wpState() {
        Prefs w = wp();
        return !w.wpActive() ? 0 : w.wpOnline() >= 0 ? 2 : w.videoType() && !w.wpProvider().isEmpty() ? 3 : 1;
    }

    private int wpShown;
    private GlassView wpRow, videoRow;

    private String starLabel() {
        String p = prefs.starPkg();
        if (p.isEmpty()) return L.t("не задано");
        try { return AppRepo.name(this, p); }
        catch (Throwable t) { return L.t("не установлено"); }
    }

    private void askStar() {
        Weather.IO.execute(() -> {
            final List<AppRepo.AppItem> all = AppRepo.loadAll(this);
            runOnUiThread(() -> { if (!isFinishing()) starMenu(this, prefs, all, this::refresh).show(); });
        });
    }

    /** Выбор приложения для кнопки со звёздочкой в капсуле; «Не задано» убирает кнопку. */
    static GlassDialog starMenu(android.app.Activity a, Prefs prefs, List<AppRepo.AppItem> all, Runnable done) {
        List<AppRepo.AppItem> apps = new ArrayList<>();
        for (AppRepo.AppItem x : all) if (!x.isFolder()) apps.add(x);
        String[] names = new String[apps.size() + 1];
        names[0] = L.t("Не задано");
        int cur = 0;
        for (int i = 0; i < apps.size(); i++) {
            names[i + 1] = apps.get(i).label;
            if (apps.get(i).pkg.equals(prefs.starPkg())) cur = i + 1;
        }
        return GlassDialog.menu(a, L.t("Своё приложение"), names, cur, i -> {
            prefs.setStarPkg(i == 0 ? "" : apps.get(i - 1).pkg);
            done.run();
        });
    }

    private String ramLabel() {
        String p = prefs.ramPkg();
        if (p.isEmpty()) return L.t("не задано");
        if (AdbClean.ID.equals(p)) return L.t("Встроенная очистка (через ADB)");
        AppRepo.AppItem screen = RamApps.screen(this, p);
        if (screen != null) return screen.label;
        try { return AppRepo.name(this, p); }
        catch (Throwable t) { return L.t("не установлено"); }
    }

    private void askRam() {
        Weather.IO.execute(() -> {
            final List<AppRepo.AppItem> all = AppRepo.loadAll(this);
            runOnUiThread(() -> {
                if (isFinishing()) return;
                GlassDialog d = ramMenu(this, prefs, all, this::refresh);
                if (d != null) d.show();
            });
        });
    }

    /** Только приложения для очистки ОЗУ (см. RamApps); «Не задано» убирает кнопку. Если выбирать не из чего — подсказка вместо окна. */
    static GlassDialog ramMenu(android.app.Activity a, Prefs prefs, List<AppRepo.AppItem> all, Runnable done) {
        List<AppRepo.AppItem> apps = RamApps.providers(a, all);
        if (apps.isEmpty() && prefs.ramPkg().isEmpty()) {
            android.widget.Toast.makeText(a, L.t("Приложения для очистки ОЗУ не найдены — установите приложение"), android.widget.Toast.LENGTH_LONG).show();
            return null;
        }
        String[] names = new String[apps.size() + 1];
        names[0] = L.t("Не задано");
        int cur = 0;
        for (int i = 0; i < apps.size(); i++) {
            names[i + 1] = apps.get(i).label;
            if (apps.get(i).pkg.equals(prefs.ramPkg())) cur = i + 1;
        }
        return GlassDialog.menu(a, L.t("Провайдер очистки ОЗУ"), names, cur, i -> {
            prefs.setRamPkg(i == 0 ? "" : apps.get(i - 1).pkg);
            done.run();
        });
    }

    private void askStripCols() {
        int max = prefs.maxCols();
        String[] names = new String[max - 1];          // «Авто», 3…max
        names[0] = L.t("Авто");
        for (int n = 3; n <= max; n++) names[n - 2] = String.valueOf(n);
        int cur = prefs.stripCols() == 0 ? 0 : prefs.stripCols() - 2;
        GlassDialog.menu(this, L.t("Приложений в ряду"), names, cur, i -> {
            prefs.setStripCols(i == 0 ? 0 : i + 2);
            refresh();
        }).show();
    }

    private String vpnLabel() {
        String p = prefs.vpnPkg();
        if (p.isEmpty()) return L.t("не задано");
        try { return AppRepo.name(this, p); }
        catch (Throwable t) { return L.t("не установлен"); }
    }

    private String autoLabel() {
        String p = prefs.autoApp();
        if (p.isEmpty()) return L.t("не выбрано");
        try { return AppRepo.name(this, p); }
        catch (Throwable t) { return L.t("не установлено"); }
    }

    /** Приложение, которое откроется при включении устройства (не при каждом запуске лаунчера). */
    private void askAutoApp() {
        Weather.IO.execute(() -> {
            final List<AppRepo.AppItem> apps = new ArrayList<>();
            for (AppRepo.AppItem a : AppRepo.loadAll(this)) if (!a.pkg.equals(getPackageName())) apps.add(a);
            runOnUiThread(() -> {
                String[] names = new String[apps.size() + 1];
                names[0] = L.t("Не использовать");
                int cur = 0;
                for (int i = 0; i < apps.size(); i++) {
                    names[i + 1] = apps.get(i).label;
                    if (apps.get(i).pkg.equals(prefs.autoApp())) cur = i + 1;
                }
                GlassDialog.menu(this, L.t("Запускать выбранное приложение при включении устройства"), names, cur, i -> {
                    prefs.setAutoApp(i == 0 ? "" : apps.get(i - 1).pkg);
                    build();            // строка про выход из сна есть только при выбранном приложении (а выбор приложения сбрасывает вход)
                    if (autoRow != null) autoRow.requestFocus();
                }).show();
            });
        });
    }

    private static final String SET_HOME = "cmd package set-home-activity com.simpletvlauncher/.MainActivity";

    /** Инструкция по принудительному назначению лаунчера главным: ADB с компьютера или, при наличии root, прямо на ТВ. */
    private void showForceHome() {
        String text = L.t("Если в настройках устройства нельзя выбрать лаунчер по умолчанию, его можно назначить принудительно.")
                + "\n\n" + L.t("ADB (включите отладку по ADB, устройство и компьютер в одной сети):")
                + "\nadb shell " + SET_HOME
                + "\n\n" + L.t("Если на устройстве есть root, это можно сделать без компьютера кнопкой ниже.")
                + "\n\n" + L.t("Этот способ не панацея. Если кнопка «Домой» всё равно открывает стоковый лаунчер, нужны спецвозможности (пункт «Доступ к спецвозможностям») или отключение стокового лаунчера.");
        GlassDialog.info(this, L.t("Назначить лаунчером по умолчанию"), text,
                new String[]{L.t("Назначить через Root"), L.t("Закрыть")}, i -> { if (i == 0) setHomeViaRoot(); }).show();
    }

    private void setHomeViaRoot() {
        Weather.IO.execute(() -> {
            boolean ok = false;
            try {
                // команда передаётся на вход оболочки su: «su -c …» понимают Magisk и SuperSU, но не штатный su многих прошивок
                final Process p = new ProcessBuilder("su").redirectErrorStream(true).start();
                // менеджер root может ждать ответа пользователя; если его нет, не зависаем навсегда
                new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(p::destroy, 30000);
                try (java.io.OutputStream in = p.getOutputStream()) {
                    in.write((SET_HOME + "\nexit $?\n").getBytes("UTF-8"));
                }
                StringBuilder out = new StringBuilder();
                try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(p.getInputStream(), "UTF-8"))) {
                    for (String line; (line = r.readLine()) != null; ) out.append(line).append('\n');
                }
                // часть прошивок сообщает об отказе только текстом, а код возврата оставляет нулевым
                ok = p.waitFor() == 0 && out.indexOf("Error") < 0 && out.indexOf("Exception") < 0;
            } catch (Throwable ignored) {}
            final boolean res = ok;
            runOnUiThread(() -> toast(res ? L.t("Готово: Simple TV Launcher назначен главным") : L.t("Не удалось: root недоступен или команда отклонена")));
        });
    }

    private void askVpn() {
        Weather.IO.execute(() -> {
            final List<AppRepo.AppItem> all = AppRepo.loadAll(this);
            final List<AppRepo.AppItem> cl = VpnControl.clients(this, all);
            runOnUiThread(() -> {
                if (cl.isEmpty()) { toast(L.t("VPN-клиенты не найдены — установите приложение")); return; }
                String[] names = new String[cl.size() + 1];
                names[0] = L.t("Не задано");
                int cur = 0;
                for (int i = 0; i < cl.size(); i++) {
                    names[i + 1] = cl.get(i).label;
                    if (cl.get(i).pkg.equals(prefs.vpnPkg())) cur = i + 1;
                }
                GlassDialog.menu(this, L.t("Клиент для VPN"), names, cur, i -> {
                    prefs.setVpnPkg(i == 0 ? "" : cl.get(i - 1).pkg);
                    refresh();
                }).show();
            });
        });
    }



    private BgView bgView;

    private void askMode() {
        final int[] order = {Prefs.BG_SOLID, 1, 2};
        String[] names = new String[order.length];
        int cur = 0;
        for (int k = 0; k < order.length; k++) {
            names[k] = L.t(Prefs.BG_MODES[order[k]]);
            if (order[k] == prefs.bgMode()) cur = k;
        }
        GlassDialog.menu(this, L.t("Тип заднего фона"), names, cur, k -> {
            final int i = order[k];
            final int shown = prefs.bgShown(), was = prefs.bgMode();
            prefs.setBgMode(i);
            prefs.setWpLast(System.currentTimeMillis());      // сменили тип фона: интервал автосмены отсчитывается заново
            if (i != 2 || was != 2) SoftVideo.forget(this);     // и при переходе на видео: прежний источник не всплывает, в строке «не задано»
            else if (shown != 2) prefs.holdBg(shown);    // на экране ничего не меняется, пока не выбран видеофайл
            bgView.setAccent(prefs.bgColor());
            bgView.syncLook();
            build();
            modeRow.requestFocus();
        }).show();
    }

    // ------------------------------------------------------------ откуда брать обои
    private String wpLabel() {
        Prefs w = wp();
        int theme = w.wpOnline();
        if (theme >= 0) return L.t("Онлайн: ") + L.t(Wallhaven.THEMES[theme][0]);
        if (!w.wpProvider().isEmpty()) return AerialCatalog.label(w.wpProvider());
        return w.wpBucket().isEmpty() ? L.t("Выкл") : w.wpName();
    }

    /** Видеофон: файл с этого устройства или онлайн-видеофоны Aerial. */
    private void askVideoSource(final boolean saver) {
        String[] items = {L.t("Выбрать с этого устройства (mp4)"), L.t("Выбрать из онлайн-каталога")};
        GlassDialog.menu(this, L.t("Выбрать видео"), items, i -> {
            if (i == 0) startActivity(new Intent(this, BgPickerActivity.class).putExtra("video", true).putExtra("saver", saver));
            else askAerial(saver);
        }).show();
    }

    /** Онлайн-видеофоны: выбирается только источник. Ролики сменяют друг друга по окончании файла, следующий скачивается заранее. */
    private void askAerial(final boolean saver) {
        final int n = AerialCatalog.NAMES.length;
        String[] items = new String[n + 1];
        items[0] = L.t("Все источники");
        System.arraycopy(AerialCatalog.NAMES, 0, items, 1, n);
        String cur = (saver ? prefs.forSaver() : prefs).wpProvider();
        int at = !AerialCatalog.is(cur) ? 0 : AerialCatalog.srcOf(cur) + 1;
        GlassDialog.menu(this, L.t("Онлайн-видео (Aerial)"), items, at, i -> enableAerial(i - 1, saver)).show();
    }

    private void enableAerial(final int sr, final boolean saver) {
        // выбор другого источника отменяет идущую загрузку (в том числе зависшую) и начинает новую
        final int my = AerialCatalog.cancel();
        wpBusy = true;
        toast(L.t("Скачивание…"));
        final Prefs w = saver ? prefs.forSaver() : prefs;
        if (!AerialCatalog.pending) { AerialCatalog.origBefore = saver ? prefs.saverType() : prefs.bgMode(); AerialCatalog.origShown = prefs.bgShown(); }
        AerialCatalog.pending = true;
        final int before = AerialCatalog.origBefore, shown = AerialCatalog.origShown;
        final android.content.Context app = getApplicationContext();
        Weather.IO.execute(() -> {
            if (AerialCatalog.gen() != my) return;          // уже выбрали другой источник
            if (saver) prefs.setSaverType(2); else prefs.setBgMode(2);
            AerialCatalog.dropNext(app, saver);
            w.setWpProvider(AerialCatalog.PREFIX + (sr >= 0 ? AerialCatalog.SRC[sr] : "-1"));
            runOnUiThread(() -> { if (!isDestroyed()) rebuildWp(); });       // источник указан: строка «Автосмена» пропадает сразу, не дожидаясь загрузки
            boolean ok = false;
            AerialCatalog.begin();          // на кнопке выбора источника идут проценты загрузки
            try { ok = Bg.wpNext(app, w); } catch (Throwable ignored) {}
            if (AerialCatalog.gen() != my) return;          // выбор заменён новым: откат, сообщение и перерисовку делает он
            AerialCatalog.end();
            AerialCatalog.pending = false;
            if (!ok) {          // настройка включается, только если первое видео действительно скачалось
                w.clearWpFolder();
                if (saver) prefs.setSaverType(before); else prefs.setBgMode(before);
                if (!saver && shown != before) prefs.holdBg(shown);
            }
            final boolean res = ok;
            runOnUiThread(() -> {
                wpBusy = false;
                toast(res ? L.t("Онлайн-видео включены") : AerialCatalog.failText());
                if (isDestroyed()) return;
                if (res && !saver) SoftVideo.request(this, f -> { if (!isDestroyed()) { bgView.refresh(prefs.bgColor()); rebuildWp(); } });
                else rebuildWp();
            });
        });
    }
    private String[] sources() {
        return new String[]{L.t("Выбрать из локальной папки"), L.t("Выбрать из онлайн-каталога")};
    }

    private void askImageSource() {
        GlassDialog.menu(this, L.t("Выбрать изображение"), sources(), i ->
                startActivity(new Intent(this, i == 0 ? BgPickerActivity.class : WallhavenActivity.class))).show();
    }

    private void askWpSource() {
        final Prefs w = wp();
        final boolean video = w.videoType();
        String[] items = sources();
        if (video) items = new String[]{items[0], L.t("Выбрать из онлайн-каталога")};       // видео: своя папка или онлайн-видеофоны
        if (!w.wpBucket().isEmpty() || w.wpOnline() >= 0 || !w.wpProvider().isEmpty()) {
            items = java.util.Arrays.copyOf(items, 3);
            items[2] = L.t("Выключить автосмену");
        }
        int cur = video ? (w.wpProvider().isEmpty() ? 0 : 1) : (w.wpOnline() >= 0 ? 1 : 0);           // откуда обои меняются сейчас
        GlassDialog.menu(this, L.t(video ? "Автосмена видео" : "Автосмена обоев"), items, cur, i -> {
            if (i == 0) startActivity(new Intent(this, BgPickerActivity.class).putExtra("folders", true).putExtra("saver", page == P_SAVER).putExtra("video", video));
            else if (i == 1) {
                if (video) askAerial(page == P_SAVER); else askWpTheme();
            }
            else disableWp();
        }).show();
    }
    private void disableWp() {
        boolean video = wp().videoType();
        wp().clearWpFolder();
        if (video) AerialCatalog.dropNext(getApplicationContext(), page == P_SAVER);
        toast(L.t(video ? "Автосмена видео выключена" : "Автосмена обоев выключена"));
        rebuildWp();
    }

    private int pendingTheme;
    private boolean wpBusy;

    /** Для онлайн-автосмены сетка не нужна: выбирается только тема, обои берутся из неё случайно. */
    private void askWpTheme() {
        String[] names = new String[Wallhaven.THEMES.length];
        for (int i = 0; i < names.length; i++) names[i] = L.t(Wallhaven.THEMES[i][0]);
        GlassDialog.menu(this, L.t("Случайные обои из темы"), names, Math.max(0, wp().wpOnline()), this::enableOnline).show();
    }

    private void enableOnline(final int theme) {
        if (android.os.Build.VERSION.SDK_INT >= 23 && android.os.Build.VERSION.SDK_INT <= 28
                && checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            pendingTheme = theme;
            requestPermissions(new String[]{android.Manifest.permission.WRITE_EXTERNAL_STORAGE}, 73);
            return;
        }
        if (wpBusy) return;
        wpBusy = true;
        toast(L.t("Скачивание…"));
        final Prefs w = wp();
        Weather.IO.execute(() -> {
            // настройка включается, только если первые обои действительно скачались; иначе всё остаётся как было
            final boolean ok = Wallhaven.fetchAndApply(this, w, theme);
            if (ok) {
                w.setWpOnline(theme);
                if (w.saverScope()) prefs.setSaverType(1); else prefs.setBgMode(1);
                w.setWpLast(System.currentTimeMillis());
            }
            runOnUiThread(() -> {
                wpBusy = false;
                toast(ok ? L.t("Автосмена обоев включена") : L.t("Не удалось скачать обои. Проверьте интернет"));
                if (!ok || isDestroyed()) return;
                if (!w.saverScope()) SoftVideo.forget(this);
                bgView.refresh(prefs.bgColor());
                rebuildWp();
            });
        });
    }

    /** Набор строк под «Автосменой» зависит от источника, поэтому раздел собирается заново. */
    private void rebuildWp() {
        if (page != P_BG && page != P_SAVER) return;
        build();
        if (wpRow != null) wpRow.requestFocus(); else if (videoRow != null) videoRow.requestFocus();
    }

    private void keepWallpaper() {
        String cur = wp().whCur();
        toast(Wallhaven.keep(prefs, cur) ? L.t("Эти обои не будут удаляться") : L.t("Эти обои и так не удаляются"));
    }

    /** Ручная смена обоев: следующая картинка, отсчёт интервала начинается заново. */
    private void nextWallpaper() {
        final Prefs w = wp();
        if (!w.wpActive()) { toast(L.t("Сначала включите автосмену")); return; }
        if (wpBusy) return;
        wpBusy = true;
        if (w.wpOnline() >= 0 || !w.wpProvider().isEmpty()) toast(L.t("Скачивание…"));
        Weather.IO.execute(() -> {
            final boolean ok = Bg.wpNext(this, w);
            runOnUiThread(() -> {
                wpBusy = false;
                if (ok && !w.saverScope()) prefs.setBgMode(prefs.bgMode());     // видео выбрано кнопкой «следующее»: показываем его
                toast(ok ? L.t(w.videoType() ? "Видео сменено" : "Обои сменены") : L.t(w.videoType() ? "Не удалось сменить видео" : "Не удалось сменить обои"));
                if (ok) bgView.refresh(prefs.bgColor());
            });
        });
    }

    /** У видео из папки кроме интервала есть смена по окончании ролика. */
    private void askVideoInterval() {
        final Prefs w = wp();
        GlassDialog.menu(this, L.t("Интервал смены видео"), new String[]{L.t("По завершению видео"), L.t("Задать интервал…")}, w.videoEnds() ? 0 : 1, i -> {
            if (i == 1) { askWpInterval(); return; }
            w.setVideoEnds();
            AerialCatalog.dropNext(getApplicationContext(), page == P_SAVER);
            refresh();
        }).show();
    }

    private void askWpInterval() {
        final Prefs w = wp();
        GlassDialog.interval(this, L.t(w.videoType() ? "Интервал смены видео" : "Интервал смены обоев"), w.wpSec(), w.videoType() ? Prefs.VIDEO_MIN_SEC : Prefs.WP_MIN_SEC, w.wpOnline() >= 0, 0, sec -> {
            if (sec == 0) {         // нулевой интервал — автосмена выключается, прежний интервал остаётся на следующий раз
                disableWp();
                return;
            }
            w.setWpSec(sec);
            if (w.videoType()) AerialCatalog.dropNext(getApplicationContext(), page == P_SAVER);
            w.setWpLast(System.currentTimeMillis());        // новый интервал отсчитывается с этого момента
            refresh();
        }).show();
    }

    private GlassView animRow, glowRow;

    private void askAnim() {
        GlassDialog.menu(this, L.t("Анимации"), Prefs.tr(Prefs.ANIM_NAMES), prefs.anim(), i -> {
            prefs.setAnim(i);
            build();            // у анимаций tvOS есть своя строка про отскок
            animRow.requestFocus();
        }).show();
    }

    private void askSolid() {
        GlassDialog.menu(this, L.t("Цвет фона"), Prefs.tr(Prefs.SOLID_NAMES), Prefs.SOLID_COLORS, prefs.solid(), i -> {
            prefs.setSolid(i);
            bgView.setAccent(prefs.bgColor());
            bgView.syncLook();
            refresh();
        }).show();
    }
    // ------------------------------------------------------------ язык
    private String langLabel() {
        String l = prefs.lang();
        if ("ru".equals(l)) return "Русский";
        if ("en".equals(l)) return "English";
        if ("uk".equals(l)) return "Українська";
        return L.t("Авто") + " (" + (L.en() ? "English" : L.uk() ? "Українська" : "Русский") + ")";
    }

    private void askLang() {
        String[] names = {L.t("Авто (по системе)"), "Русский", "English", "Українська"};
        final String[] codes = {"auto", "ru", "en", "uk"};
        int cur = Math.max(0, java.util.Arrays.asList(codes).indexOf(prefs.lang()));
        GlassDialog.menu(this, L.t("Язык приложения"), names, cur, i -> {
            prefs.setLang(codes[i]);
            L.init(this);
            getIntent().putExtra("page", page);         // после пересоздания открывается тот же раздел
            recreate();         // экран заново строится на выбранном языке
        }).show();
    }

    // ------------------------------------------------------------ поиск
    private String searchLabel() {
        String k = prefs.searchApp();
        if (k.isEmpty()) return L.t("не задано");
        String pkg = k.contains("|") ? k.substring(0, k.indexOf('|')) : k;
        try { return AppRepo.name(this, pkg); }
        catch (Throwable t) { return L.t("не установлено"); }
    }

    private void askSearch() {
        final List<SearchHelper.Provider> ps = SearchHelper.find(this);
        if (ps.isEmpty()) { toast(L.t("Приложения для поиска не найдены. Установите приложение с поиском")); return; }
        String[] names = new String[ps.size() + 1];
        names[0] = L.t("Не задано");
        System.arraycopy(SearchHelper.names(ps), 0, names, 1, ps.size());
        int cur = ps.indexOf(SearchHelper.chosen(prefs, ps)) + 1;      // ничего не выбрано — «Не задано»: выбор спросят при нажатии
        GlassDialog.menu(this, L.t("Приложение для поиска"), names, cur, i -> {
            prefs.setSearchApp(i == 0 ? "" : ps.get(i - 1).key());
            refresh();
        }).show();
    }

    // ------------------------------------------------------------ защита
    private void askParental() {
        final boolean has = prefs.hasPin();
        String text = L.t("Защитите приложения PIN-кодом, и запустить их без кода будет нельзя. Защита включается в меню «Все приложения»: ")
                + L.t("выберите приложение и нажмите «Защитить PIN-кодом». PIN-код состоит из 4 цифр или из 6 нажатий стрелок пульта: тип выбирается при задании кода.");
        if (has) text += "\n\n" + L.t("Приложений под защитой: ") + prefs.locked().size();
        String[] btns = has ? new String[]{L.t("Изменить PIN-код"), L.t("Удалить PIN-код"), L.t("Закрыть")}
                : new String[]{L.t("Задать PIN-код"), L.t("Закрыть")};
        GlassDialog.info(this, L.t("Родительский контроль"), text, btns, i -> {
            if (!has) {
                if (i == 0) Parental.createPin(this, prefs, this::refresh).show();      // сначала спросит тип кода
                return;
            }
            if (i == 0) {
                Parental.askPin(this, prefs, L.t("Изменить PIN-код"), L.t("Введите текущий PIN-код"),
                        () -> Parental.createPin(this, prefs, this::refresh).show()).show();      // после текущего кода — выбор типа и новый код
            } else if (i == 1) {
                Parental.askPin(this, prefs, L.t("Удалить PIN-код"), L.t("Введите текущий PIN-код"), () ->
                        GlassDialog.menu(this, L.t("Удалить PIN-код и снять защиту со всех приложений?"), new String[]{L.t("ОК"), L.t("Отмена")}, 1, k -> {
                            if (k != 0) return;
                            prefs.clearPin();
                            build();
                            if (col.getChildCount() > 0) col.getChildAt(0).requestFocus();
                        }).show()).show();
            }
        }).show();
    }

    private void showPinHiddenInfo() {
        String text = prefs.pinType() == 1
                ? L.t("Вводимые стрелки не показываются: при каждом нажатии лишь вздрагивает центральная кнопка джойстика. Всего нужно 6 нажатий (стрелки и OK). Неверный код сообщит об ошибке. Задавая код в настройках, вы будете видеть ввод.")
                : L.t("Выбранная кнопка на цифровой клавиатуре не подсвечивается, заполняются только кружки. При каждом вводе фокус стоит на цифре 5: от неё считайте положение остальных цифр на экране. Цифры можно набирать и кнопками пульта. Задавая код в настройках, вы будете видеть выбранную кнопку.");
        GlassDialog.info(this, L.t("Не отображать ввод PIN-кода"), text, new String[]{L.t("Понятно")}, i -> {}).show();
    }

    private void showKidInfo() {
        GlassDialog.info(this, L.t("Режим для бабушек"),
                L.t("Меню «Все приложения», системные настройки, настройки лаунчера, сеть и меню приложений теперь не открываются: ")
                        + L.t("при нажатии появляется подсказка. Чтобы временно открыть их, нажмите на пульте три раза влево, затем три раза вправо. ")
                        + L.t("Выключить режим можно в настройках лаунчера, в разделе «Защита»."),
                new String[]{L.t("ОК")}, i -> {}).show();
    }

    // ------------------------------------------------------------ о приложении
    static final String GITHUB = "https://github.com/dns-25/Simple-TV-Launcher";
    static final String FORUM = "https://4pda.to/forum/index.php?showtopic=1129772";

    private void showAbout() {
        StringBuilder sb = new StringBuilder();
        sb.append(L.t("Версия: ")).append(versionName());
        sb.append("\n").append(L.t("Сборка: ")).append(versionCode());
        sb.append("\n").append(L.t("Автор: ")).append("dns-25");
        if (!GITHUB.isEmpty()) sb.append("\nGitHub: ").append(GITHUB);
        sb.append("\n4PDA: ").append(FORUM);
        sb.append("\n\n").append(L.t("Онлайн-видео: ссылки из проекта Aerial Views (github.com/theothernt/AerialViews). Ролики принадлежат их авторам: Apple, Robin Fourcade, Jetson Creative."));
        sb.append("\n").append(L.t("Обои из онлайн-каталога: Wallhaven (wallhaven.cc). Изображения принадлежат их авторам."));
        // ссылки только текстом: с телевизора их всё равно никто не откроет
        GlassDialog.info(this, "Simple TV Launcher", sb.toString(), new String[]{L.t("Закрыть")}, i -> {}).show();
    }

    private String[] unitNames() {
        return new String[]{L.t("Авто (по региону)"), L.t("Метрические: °C, м/с, мм рт. ст."), L.t("США: °F, mph, inHg"), L.t("Великобритания: °C, mph, hPa")};
    }

    private String unitsLabel() {
        int u = prefs.unitsPref();
        if (u == 0) return L.t("Авто") + " (" + new String[]{"°C", "°F", "°C"}[Weather.units] + ")";
        return new String[]{"", L.t("Метрические"), L.t("США"), L.t("Великобритания")}[u];
    }

    private void askUnits() {
        GlassDialog.menu(this, L.t("Единицы измерения"), unitNames(), prefs.unitsPref(), i -> {
            prefs.setUnitsPref(i);
            refresh();
        }).show();
    }

    private void askProvider() {
        String[] names = new String[Prefs.W_NAMES.length];
        for (int i = 0; i < names.length; i++) names[i] = Prefs.W_NAMES[i];
        GlassDialog.menu(this, L.t("Источник погоды"), names, prefs.wProvider(), i -> {
            prefs.setWProvider(i);
            build();
            if (prefs.hasLocation()) refreshWeather();
        }).show();
    }

    private void askShowAll() {
        GlassDialog.menu(this, L.t("Вернуть все скрытые приложения на главный экран?"), new String[]{L.t("ОК"), L.t("Отмена")}, 1, i -> {
            if (i != 0) return;
            prefs.setHidden(new HashSet<String>());
            toast(L.t("Все приложения снова на рабочем столе"));
            refresh();
        }).show();
    }
    private void askCity() {
        GlassDialog.input(this, L.t("Найти город"), L.t("Например: Казань"), prefs.city(), q -> {
            final String query = q.trim();
            if (query.isEmpty()) return;
            toast(L.t("Ищу…"));
            Weather.searchCity(query, new Weather.Callback<List<Weather.Place>>() {
                @Override public void ok(final List<Weather.Place> res) {
                    if (res.isEmpty()) { toast(L.t("Ничего не найдено")); return; }
                    String[] names = new String[res.size()];
                    int cur = -1;
                    for (int i = 0; i < names.length; i++) {
                        Weather.Place p = res.get(i);
                        names[i] = p.title();
                        // нынешний город, если он есть среди найденных
                        if (cur < 0 && Math.abs(p.lat - prefs.lat()) < 0.001 && Math.abs(p.lon - prefs.lon()) < 0.001) cur = i;
                    }
                    GlassDialog.menu(SettingsActivity.this, L.t("Выберите город"), names, Math.max(0, cur), i -> {
                        Weather.Place p = res.get(i);
                        prefs.setLocation(p.name, p.lat, p.lon);
                        prefs.clearWeather();
                        refresh();
                        refreshWeather();
                    }).show();
                }
                @Override public void fail(String m) { toast(m); }
            });
        }).show();
    }

    private void refreshWeather() {
        Weather.refresh(this, new Weather.Callback<Weather.Data>() {
            @Override public void ok(Weather.Data d) { toast(L.t("Погода обновлена: ") + Weather.temp(d.cur.t) + " " + d.city); }
            @Override public void fail(String m) { toast(m); }
        });
    }
}
