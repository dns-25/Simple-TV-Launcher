package com.simpletvlauncher;

import android.content.Context;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Приложения для очистки ОЗУ: сам лаунчер память не чистит, кнопка с ракетой открывает выбранное пользователем приложение. */
final class RamApps {
    private RamApps() {}

    // «ram» — только отдельным словом: иначе в список попадают Telegram и Instagram
    private static final Pattern HINT = Pattern.compile(
            "clean|boost|(?<![a-z])ram(?![a-z])|task ?killer|app ?killer|kill ?apps|task ?manager|optimi[sz]|purge|очист|очищ|ускорит|оптимиз");
    private static final Pattern NOT = Pattern.compile("volume|sound|bass|audio|signal|wi-?fi|громк|звук");      // усилители звука и сигнала

    static List<AppRepo.AppItem> providers(Context c, List<AppRepo.AppItem> all) {
        List<AppRepo.AppItem> res = new ArrayList<>();
        for (AppRepo.AppItem a : all) {
            if (a.isFolder() || a.pkg.equals(c.getPackageName())) continue;
            String k = (a.pkg + " " + a.label + " " + a.original).toLowerCase(Locale.ROOT).replace('_', ' ');
            if (HINT.matcher(k).find() && !NOT.matcher(k).find()) res.add(a);
        }
        return res;
    }
}