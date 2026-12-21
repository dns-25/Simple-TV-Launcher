package com.simpletvlauncher;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

/**
 * Необязательная служба для телевизоров, где системная кнопка «Домой» всегда ведёт в стандартный лаунчер (Xiaomi, Philips и др.),
 * даже если по умолчанию выбран другой. Включается вручную в «Специальных возможностях»:
 *  - перехватывает клавишу Home и открывает Simple TV Launcher;
 *  - после включения ТВ (система сама поднимает службу при загрузке) один раз открывает лаунчер, чтобы не оставаться на HDMI/ТВ-входе.
 *
 * Перехват клавиш (фильтр) включается только когда он нужен: пока включён «Домой» в настройках или в первые секунды после загрузки.
 * Иначе каждое нажатие пульта проходило бы через эту службу, и на некоторых телевизорах кнопки начинали «залипать».
 */
public class HomeKeyService extends AccessibilityService {
    private static final long BOOT_WINDOW_MS = 4 * 60 * 1000L;      // «свежая» загрузка: служба поднялась не позже, чем через 4 минуты после старта системы
    private static final long POLL_MS = 500;            // как часто проверяем, что сверху лаунчер
    private static final long MAX_MS = 30000;           // предохранитель

    private static HomeKeyService self;

    /** Выключить экран (сон устройства) — служба умеет это с Android 9. */
    static void lock() {
        if (self != null && android.os.Build.VERSION.SDK_INT >= 28) self.performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN);
    }

    private final Handler h = new Handler(Looper.getMainLooper());
    private String fg = "", fgCls;
    private boolean bootRun, polling;
    private boolean volSuspended;       // перехват клавиш временно снят ради удержания кнопки громкости
    private final Runnable resume = () -> { volSuspended = false; updateKeyFilter(); };
    private boolean homeDone;       // текущее нажатие «Домой» уже отработано, пока клавиша опускалась
    private long pollStart;
    private SharedPreferences.OnSharedPreferenceChangeListener prefL;
    private BroadcastReceiver wakeRx;

    private void setPolling(boolean v) {
        if (polling == v) return;
        polling = v;
        updateKeyFilter();
    }

    /** Фильтр клавиш нужен только для перехвата «Домой» и для короткого окна сразу после загрузки. */
    private void updateKeyFilter() {
        try {
            AccessibilityServiceInfo info = getServiceInfo();
            if (info == null) return;
            boolean need = !volSuspended && !new Prefs(this).volAlt() && (polling || new Prefs(this).homeKey());
            int flags = need ? (info.flags | AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS)
                    : (info.flags & ~AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS);
            if (flags == info.flags) return;
            info.flags = flags;
            setServiceInfo(info);
        } catch (Throwable ignored) {}
    }

    private final Runnable poll = new Runnable() {
        @Override public void run() {
            if (!polling) return;
            if (SystemClock.elapsedRealtime() - pollStart > MAX_MS) { setPolling(false); return; }
            String auto = new Prefs(HomeKeyService.this).autoApp();
            // лаунчер на экране — задача выполнена; то же, если уже открылось приложение автозапуска (иначе лаунчер перехватил бы экран у него)
            // после переключения на вход сверху окно телевизора с неизвестным заранее пакетом — его тоже не перекрываем
            if (Wake.inputOpened() || getPackageName().equals(fg) || (!auto.isEmpty() && auto.equals(fg))) { setPolling(false); return; }
            openHome();
            h.postDelayed(this, POLL_MS);
        }
    };

    private java.util.Set<String> stockHomes = new java.util.HashSet<>();
    private long stockAt;
    private long altHomeAt;

    /** Пакеты чужих лаунчеров (кроме нашего): список обновляем раз в минуту. */
    private boolean isStockHome(String p) {
        long now = SystemClock.elapsedRealtime();
        if (now - stockAt > 60000 || stockHomes.isEmpty()) {
            stockAt = now;
            java.util.Set<String> s = new java.util.HashSet<>();
            try {
                for (android.content.pm.ResolveInfo ri : getPackageManager().queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0))
                    if (ri.activityInfo != null && !getPackageName().equals(ri.activityInfo.packageName)) { s.add(ri.activityInfo.packageName); s.add(ri.activityInfo.packageName + "/" + ri.activityInfo.name); }
            } catch (Throwable ignored) {}
            stockHomes = s;
        }
        return stockHomes.contains(p);
    }

    /** Окно именно стокового рабочего стола: у настроек и других приложений тоже бывает «домашняя» заглушка (FallbackHome), но сами их окна рабочим столом не считаются. */
    private boolean isStockHomeWindow(String p, String cls) {
        if (!isStockHome(p)) return false;
        if (stockHomes.contains(p + "/" + cls)) return true;
        // окно сообщило не класс активности, а общий класс вида android.widget.*: тогда судим по пакету, кроме настроек
        boolean generic = cls == null || cls.isEmpty() || cls.startsWith("android.") || cls.startsWith("androidx.");
        return generic && !p.contains("settings");
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent e) {
        if (e.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && e.getPackageName() != null) {
            String p = e.getPackageName().toString();
            if (!p.startsWith("com.android.systemui")) { fg = p; fgCls = e.getClassName() == null ? null : e.getClassName().toString(); }
            // альтернативная конфигурация: клавиши не перехватываются, а когда на экране появляется стоковый лаунчер — открываем свой
            Prefs pr = new Prefs(this);
            // «Фикс кнопок громкости» (как у Projectivy): когда на экране окно телевизионного приложения, где громкость жмут чаще всего, фильтр клавиш снимается заранее
            if (pr.volHold() && !pr.volFix() && !pr.volAlt() && !volSuspended && e.getClassName() != null && isTvWindow(p, e.getClassName().toString())) suspendKeys(pr.volHoldSec() * 1000L);
            if ((pr.volAlt() || volSuspended) && pr.homeKey() && isStockHomeWindow(p, e.getClassName() == null ? null : e.getClassName().toString())) {
                long now = SystemClock.elapsedRealtime();
                if (now - altHomeAt > 250) { altHomeAt = now; openHome(); recheckHome(2); }
            }
        }
    }

    // пакеты и окна ТВ-входов у разных прошивок; список взят из того, что делает Projectivy при «Исправлении кнопок громкости»
    private static final String[] TV_WINDOWS = {"tvplayer.tv", "tv.inputplayer", "tvinput", "tvcenter", "starlivetv", ".droidtv.playtv", ".smartdevice.livetv",
            ".realtek.tv", ".sony.dtv.tvlin", "com.tcl.tv", "org.droidtv.zapster", "com.heytap.tv.livetv", "com.mitv.livetv", "skyworth.skyworthlivetv", "youtube.tv", ".android.tv"};

    private static boolean isTvWindow(String pkg, String cls) {
        if (pkg.equals("com.simpletvlauncher")) return false;
        String s = (pkg + "/" + cls).toLowerCase(java.util.Locale.ROOT);
        for (String k : TV_WINDOWS) if (s.contains(k)) return true;
        return false;
    }

    /** Снять фильтр клавиш на ms миллисекунд: за это время удержание громкости работает как в системе, потом фильтр возвращается. */
    private void suspendKeys(final long ms) {
        h.post(() -> {
            h.removeCallbacks(resume);
            if (!volSuspended) { volSuspended = true; updateKeyFilter(); }
            h.postDelayed(resume, ms);
        });
    }

    @Override public void onInterrupt() {}

    @Override protected void onServiceConnected() {
        super.onServiceConnected();
        self = this;
        try {
            Prefs prefs = new Prefs(this);
            updateKeyFilter();
            // переключили «Домой» в настройках лаунчера — фильтр клавиш включается или выключается сразу
            prefL = (sp, key) -> { if ("homeKey".equals(key) || "volAlt".equals(key)) updateKeyFilter(); };
            prefs.raw().registerOnSharedPreferenceChangeListener(prefL);
            // пробуждение устройства: служба живёт и пока другое приложение на экране, поэтому может открыть приложение автозапуска и тогда
            if (wakeRx == null) {
                wakeRx = new BroadcastReceiver() {
                    @Override public void onReceive(Context c, Intent i) { Wake.wake(HomeKeyService.this); }
                };
                registerReceiver(wakeRx, new IntentFilter(Intent.ACTION_SCREEN_ON));
            }
            if (!prefs.bootHome() || bootRun) return;
            if (SystemClock.elapsedRealtime() > BOOT_WINDOW_MS) return;
            int boot = -1;
            try { boot = Settings.Global.getInt(getContentResolver(), "boot_count", -1); } catch (Throwable ignored) {}
            if (boot != -1 && prefs.raw().getInt("homeBootDone", -2) == boot) return;      // на этой загрузке уже открывали
            prefs.raw().edit().putInt("homeBootDone", boot).apply();
            bootRun = true;
            pollStart = SystemClock.elapsedRealtime();
            setPolling(true);
            h.post(poll);
        } catch (Throwable ignored) {}
    }

    @Override public boolean onUnbind(Intent i) {
        self = null;
        h.removeCallbacksAndMessages(null);
        try { if (prefL != null) new Prefs(this).raw().unregisterOnSharedPreferenceChangeListener(prefL); } catch (Throwable ignored) {}
        try { if (wakeRx != null) unregisterReceiver(wakeRx); } catch (Throwable ignored) {}
        wakeRx = null;
        return super.onUnbind(i);
    }

    /** Быстрые повторные нажатия «Домой»: если после запуска на экране всё ещё стоковый лаунчер, открываем свой снова (до n раз). */
    private void recheckHome(final int left) {
        if (left <= 0) return;
        h.postDelayed(() -> {
            Prefs pr = new Prefs(HomeKeyService.this);
            if ((pr.volAlt() || volSuspended) && pr.homeKey() && fg != null && isStockHomeWindow(fg, fgCls)) {
                altHomeAt = SystemClock.elapsedRealtime();
                openHome();
                recheckHome(left - 1);
            }
        }, 450);
    }

    private void openHome() {
        try {
            Wake.startAsHome(this, Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        } catch (Throwable ignored) {}
    }

    @Override protected boolean onKeyEvent(KeyEvent e) {
        Wake.cancelRepeat();        // пользователь взял пульт — повторно вход не переключаем
        Wake.cancelHomeReturn();    // и лаунчер поверх открытого не выводим
        int key = e.getKeyCode();
        // На некоторых прошивках (TCL, Android 11) клавиша громкости, пройдя через фильтр спецвозможностей, обрабатывается дважды.
        // По желанию пользователя громкость меняем сами, ровно на один шаг за событие, а системе клавишу не отдаём.
        if (key == KeyEvent.KEYCODE_VOLUME_UP || key == KeyEvent.KEYCODE_VOLUME_DOWN) {
            Prefs vp = new Prefs(this);
            if (!vp.volFix() && vp.volHold()) {
                // пока клавиши идут через фильтр спецвозможностей, удержание громкости не повторяется: снимаем фильтр на заданное время,
                // а саму нажатую клавишу отдаём системе как есть. Через post, чтобы ответ на это нажатие ушёл раньше смены настроек службы.
                // как у Projectivy: нажатие отдаём системе как есть (громкость на ТВ часто идёт не через AudioManager, а через саму прошивку или HDMI-CEC),
                // а фильтр клавиш снимаем на заданное время
                suspendKeys(vp.volHoldSec() * 1000L);
                return false;
            }
        }
        if ((key == KeyEvent.KEYCODE_VOLUME_UP || key == KeyEvent.KEYCODE_VOLUME_DOWN) && new Prefs(this).volFix()) {
            if (e.getAction() == KeyEvent.ACTION_DOWN) {
                try {
                    android.media.AudioManager am = (android.media.AudioManager) getSystemService(Context.AUDIO_SERVICE);
                    am.adjustSuggestedStreamVolume(key == KeyEvent.KEYCODE_VOLUME_UP ? android.media.AudioManager.ADJUST_RAISE : android.media.AudioManager.ADJUST_LOWER,
                            android.media.AudioManager.USE_DEFAULT_STREAM_TYPE, android.media.AudioManager.FLAG_SHOW_UI);
                } catch (Throwable ignored) { return false; }
            }
            return true;
        }
        if (key != KeyEvent.KEYCODE_HOME) { if (polling) setPolling(false); return false; }      // пользователь сам взялся за пульт — не мешаем
        if (!new Prefs(this).homeKey()) return false;         // перехват «Домой» выключен в настройках
        // рабочий стол уже на экране — выбор переносится сразу при нажатии, без запуска через систему (он запаздывает)
        if (e.getAction() == KeyEvent.ACTION_DOWN) {
            if (e.getRepeatCount() == 0) homeDone = MainActivity.homeIfShown();
        } else if (e.getAction() == KeyEvent.ACTION_UP) {
            if (!homeDone) openHome();
            homeDone = false;
        }
        return true;        // нажатие поглощаем, чтобы система не открыла свой лаунчер
    }
}
