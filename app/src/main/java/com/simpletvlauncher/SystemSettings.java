package com.simpletvlauncher;

import android.content.Context;
import android.content.Intent;
import android.provider.Settings;

/**
 * Системные настройки. У части производителей стандартный вызов ведёт в никуда или выдаёт ошибку, поэтому варианты
 * перебираются по очереди: сначала фирменные (на чужих устройствах их просто нет), затем стандартные.
 */
final class SystemSettings {
    private SystemSettings() {}

    static void open(Context c) {
        // проекторы XGIMI с китайской прошивкой: настройки — не экран, а окно службы
        try {
            Intent xgimi = new Intent("com.xgimi.settings.SETTINGS")
                    .setClassName("com.android.newsettings", "com.xgimi.newsettings.SettingService")
                    .putExtra("data", "Settings://com.xgimi.misckey.main/mainPage")
                    .putExtra("packageName", "com.xgimi.misckey")
                    .putExtra("unlocked", false);
            if (c.startService(xgimi) != null) return;
        } catch (RuntimeException ignored) {}
        // Телевизоры Xiaomi с китайской прошивкой (HyperOS): стандартный вызов там не открывается, а нужны именно настройки
        // Android (com.android.tv.settings), а не фирменные Xiaomi; их экран остаётся запасным вариантом в самом конце.
        boolean xiaomi = false;
        try { c.getPackageManager().getPackageInfo("com.xiaomi.mitv.settings", 0); xiaomi = true; }
        catch (Exception ignored) {}
        Intent androidTv = new Intent().setClassName("com.android.tv.settings", "com.android.tv.settings.MainSettings");
        Intent[] screens = {
                xiaomi ? androidTv : new Intent(Settings.ACTION_SETTINGS),
                xiaomi ? new Intent(Settings.ACTION_SETTINGS) : androidTv,
                new Intent().setClassName("com.android.settings", "com.android.settings.Settings"),
                new Intent("com.xiaomi.mitv.settings.SETTINGS")
                        .setClassName("com.xiaomi.mitv.settings", "com.xiaomi.mitv.settings.entry.MainActivity")
        };
        for (Intent i : screens) {
            try {
                c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
                return;
            } catch (RuntimeException ignored) {}
        }
        UI.start(c, new Intent(Settings.ACTION_SETTINGS));     // не открылось ничего: сообщение об этом
    }
}
