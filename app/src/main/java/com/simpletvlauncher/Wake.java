package com.simpletvlauncher;

import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

/** Выход устройства из сна, запуск приложения автозапуска и переключение на вход. Общая защита от двойного срабатывания (будят сразу и служба, и главный экран). */
final class Wake {
    private Wake() {}

    private static long last;       // когда приложение открывали в последний раз
    private static long lastWake;   // когда в последний раз обрабатывали пробуждение

    private static volatile boolean inputOpened;    // после запуска процесса уже переключались на вход

    /** Служба «кнопка Домой» после переключения на вход не должна возвращать лаунчер поверх него. */
    static boolean inputOpened() { return inputOpened; }

    /** Устройство только что включили: загрузку обрабатывает отдельная логика, а сон сразу после неё считать не нужно. */
    static boolean afterBoot() { return SystemClock.elapsedRealtime() < 90000L; }

    /**
     * Устройство проснулось: возвращаем главный экран лаунчера поверх любого приложения и закрываем его настройки и список приложений
     * (первая плитка в фокусе), а затем, если включено, открываем приложение автозапуска или переключаемся на выбранный вход.
     */
    static synchronized void wake(Context c) {
        long now = SystemClock.elapsedRealtime();
        if (afterBoot() || now - lastWake < 5000L) return;
        lastWake = now;
        final Context a = c.getApplicationContext();
        Prefs p = new Prefs(a);
        final String pkg = p.autoApp(), input = p.autoInput();
        if (p.wakeHome()) goHome(a);
        else if (p.wakeApp() && !pkg.isEmpty()) new Handler(Looper.getMainLooper()).postDelayed(() -> openAuto(a, pkg), 500);
        else if (p.wakeInput() && !input.isEmpty()) new Handler(Looper.getMainLooper()).postDelayed(() -> openInput(a, input), 500);
    }

    static void goHome(Context c) {
        try {
            startAsHome(c, Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        } catch (Throwable ignored) {}
    }

    /**
     * Открывает свой главный экран так же, как система открывает домашний (без указания класса, но только в своём пакете).
     * Тогда Android считает задачу домашним экраном и не показывает её в «недавних», даже если лаунчер не выбран по умолчанию.
     * Одного excludeFromRecents мало: самую последнюю задачу Android оставляет в списке и с ним.
     */
    static void startAsHome(Context c, int flags) {
        try {
            c.startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                    .setPackage(c.getPackageName()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | flags));
        } catch (Throwable e) {     // прошивка не приняла такой запуск — открываемся по-старому, напрямую
            c.startActivity(new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | flags));
        }
    }

    /** Переключает телевизор на вход по его идентификатору. Повтор в течение 20 секунд игнорируется. */
    static synchronized boolean openInput(Context c, String id) {
        if (id == null || id.isEmpty()) return false;
        long now = SystemClock.elapsedRealtime();
        if (last != 0 && now - last < 20000L) return false;
        if (!switchTo(c, id, 0)) return false;
        last = now;
        inputOpened = true;
        return true;
    }

    private static boolean switchTo(Context c, String id, int extraFlags) {
        return Inputs.open(c, id, extraFlags);
    }

    private static final Handler REPEAT = new Handler(Looper.getMainLooper());

    /**
     * Переключение после загрузки. Приставка на другом порту может проснуться позже и забрать экран по HDMI-CEC;
     * помешать этому приложение не может, поэтому по настройке через заданное время переключается на свой вход ещё раз.
     * Какой вход открыт сейчас, узнать нельзя: повтор отменяется, если пользователь вернулся в лаунчер или нажал кнопку.
     */
    static void openInputAtBoot(Context c, final String id) {
        if (!openInput(c, id)) return;
        final Context a = c.getApplicationContext();
        int sec = new Prefs(a).inputRepeat();
        cancelRepeat();
        if (sec <= 0) return;
        REPEAT.postDelayed(() -> {
            android.os.PowerManager pm = (android.os.PowerManager) a.getSystemService(Context.POWER_SERVICE);
            if (pm != null && !pm.isInteractive()) return;          // телевизор уже выключили
            // CLEAR_TOP: иначе, если экран входа уже открыт, система может только поднять его, не передав запрос заново
            if (id.equals(new Prefs(a).autoInput())) switchTo(a, id, Intent.FLAG_ACTIVITY_CLEAR_TOP);
        }, sec * 1000L);
    }

    static void cancelRepeat() { REPEAT.removeCallbacksAndMessages(null); }

    private static final Handler HOME_BACK = new Handler(Looper.getMainLooper());

    /**
     * То же для автозапуска лаунчера: через заданное время после его появления при загрузке снова выводим главный экран поверх входа,
     * на который телевизор переключила проснувшаяся приставка. Здесь лаунчер на экране с самого начала, поэтому
     * возврат отменяет только нажатие кнопки.
     */
    static void returnHomeAtBoot(Context c) {
        final Context a = c.getApplicationContext();
        int sec = new Prefs(a).homeRepeat();
        cancelHomeReturn();
        if (sec <= 0) return;
        HOME_BACK.postDelayed(() -> {
            android.os.PowerManager pm = (android.os.PowerManager) a.getSystemService(Context.POWER_SERVICE);
            if (pm != null && !pm.isInteractive()) return;          // телевизор уже выключили
            Prefs p = new Prefs(a);
            if (p.bootHome() && p.autoApp().isEmpty() && p.autoInput().isEmpty()) goHome(a);
        }, sec * 1000L);
    }

    static void cancelHomeReturn() { HOME_BACK.removeCallbacksAndMessages(null); }

    /** Открывает приложение. Повтор в течение 20 секунд игнорируется. */
    static synchronized boolean openAuto(Context c, String pkg) {
        if (pkg == null || pkg.isEmpty()) return false;
        long now = SystemClock.elapsedRealtime();
        if (last != 0 && now - last < 20000L) return false;
        try {
            Intent i = c.getPackageManager().getLeanbackLaunchIntentForPackage(pkg);
            if (i == null) i = c.getPackageManager().getLaunchIntentForPackage(pkg);
            if (i == null) return false;
            c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            last = now;
            return true;
        } catch (Throwable t) {
            return false;
        }
    }
}
