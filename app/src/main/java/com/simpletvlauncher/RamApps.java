package com.simpletvlauncher;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Чем чистить ОЗУ по кнопке с ракетой: встроенной очисткой (AdbClean) или выбранным пользователем приложением. */
final class RamApps {
    private RamApps() {}

    // «ram» — только отдельным словом: иначе в список попадают Telegram и Instagram
    private static final Pattern HINT = Pattern.compile(
            "clean|boost|(?<![a-z])ram(?![a-z])|task ?killer|app ?killer|kill ?apps|task ?manager|optimi[sz]|purge|очист|очищ|ускорит|оптимиз");
    private static final Pattern NOT = Pattern.compile("volume|sound|bass|audio|signal|wi-?fi|громк|звук");      // усилители звука и сигнала

    // экраны очистки из прошивки приставки: значка в списке приложений у них нет, они отвечают на своё действие
    private static final String[] SCREENS = {"com.skyworthdigital.optimization.OPTIMIZATION", "com.mipt.pm.OPTIMIZATION"};

    /** Найденные экраны очистки под их собственными названиями, по одному на приложение. */
    private static List<AppRepo.AppItem> screens(Context c) {
        PackageManager pm = c.getPackageManager();
        List<AppRepo.AppItem> res = new ArrayList<>();
        for (String action : SCREENS)
            for (ResolveInfo ri : pm.queryIntentActivities(new Intent(action), 0)) {
                if (!ri.activityInfo.exported || ri.activityInfo.permission != null || find(res, ri.activityInfo.packageName) >= 0) continue;
                AppRepo.AppItem a = new AppRepo.AppItem();
                a.pkg = ri.activityInfo.packageName;
                a.cls = ri.activityInfo.name;
                a.label = a.original = ri.loadLabel(pm).toString();
                a.icon = ri.loadIcon(pm);
                res.add(a);
            }
        return res;
    }

    private static int find(List<AppRepo.AppItem> list, String pkg) {
        for (int i = 0; i < list.size(); i++) if (list.get(i).pkg.equals(pkg)) return i;
        return -1;
    }

    /** Экран очистки этого приложения или null: тогда открывается само приложение. */
    static AppRepo.AppItem screen(Context c, String pkg) {
        if (pkg.isEmpty()) return null;
        List<AppRepo.AppItem> s = screens(c);
        int i = find(s, pkg);
        return i < 0 ? null : s.get(i);
    }

    static List<AppRepo.AppItem> providers(Context c, List<AppRepo.AppItem> all) {
        List<AppRepo.AppItem> res = new ArrayList<>();
        for (AppRepo.AppItem a : all) {
            if (a.isFolder() || a.pkg.equals(c.getPackageName())) continue;
            String k = (a.pkg + " " + a.label + " " + a.original).toLowerCase(Locale.ROOT).replace('_', ' ');
            if (HINT.matcher(k).find() && !NOT.matcher(k).find()) res.add(a);
        }
        for (AppRepo.AppItem s : screens(c)) {      // у приложения есть такой экран: в списке он вместо самого приложения
            int i = find(res, s.pkg);
            if (i < 0) res.add(s); else res.set(i, s);
        }
        if (AdbClean.available()) {                  // встроенная очистка — первой в списке
            AppRepo.AppItem own = new AppRepo.AppItem();
            own.pkg = AdbClean.ID;
            own.label = own.original = L.t("Встроенная очистка (через ADB)");
            res.add(0, own);
        }
        return res;
    }
}