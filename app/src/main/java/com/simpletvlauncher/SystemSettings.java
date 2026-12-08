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
        Intent[] screens = {
                new Intent("com.xiaomi.mitv.settings.SETTINGS")      // телевизоры Xiaomi с китайской прошивкой (HyperOS)
                        .setClassName("com.xiaomi.mitv.settings", "com.xiaomi.mitv.settings.entry.MainActivity"),
                new Intent(Settings.ACTION_SETTINGS),
                new Intent().setClassName("com.android.tv.settings", "com.android.tv.settings.MainSettings"),
                new Intent().setClassName("com.android.settings", "com.android.settings.Settings")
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
