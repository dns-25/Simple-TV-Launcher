package com.simpletvlauncher;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Поиск через выбранное приложение: вместо голосового поиска системы пользователь сам решает, где искать. */
final class SearchHelper {
    private SearchHelper() {}

    static class Provider {
        String pkg, cls, action, label;
        String key() { return pkg + "|" + action; }
    }

    /** Встроенные голосовые поиски отдельных производителей: показываются, даже если не объявляют себя по общим признакам (Ugoos). */
    private static final String[] KNOWN = {"com.uapplication.search"};

    private static final String ASSIST = "android.intent.action.ASSIST";
    private static final String VOICE_ASSIST = "android.intent.action.VOICE_ASSIST";
    private static final String GLOBAL = "android.search.action.GLOBAL_SEARCH";

    /** Действия, которыми голосовой поиск принимает запрос (в порядке предпочтения при запуске). */
    private static final String[] LAUNCH = {
            ASSIST,                 // помощник открывается с микрофоном; веб-поиск без запроса у части приложений — только строка ввода
            VOICE_ASSIST,
            "android.speech.action.WEB_SEARCH",
            "android.intent.action.WEB_SEARCH",
            GLOBAL,
    };

    /** Действия, по которым ищем кандидатов. */
    private static final String[] PROBE = {
            ASSIST, VOICE_ASSIST, GLOBAL,
            "android.intent.action.WEB_SEARCH", "android.speech.action.WEB_SEARCH",
    };

    /**
     * Только приложения с голосовым поиском общего назначения (Google, «ATV Поиск», TV Search…). Признаки, проверенные
     * по настоящим поисковым клиентам: один и тот же экран принимает ASSIST (голосовой помощник) и ещё VOICE_ASSIST
     * или GLOBAL_SEARCH, и у приложения есть доступ к микрофону. Браузеры, магазины и заглушки так не объявляются.
     */
    static List<Provider> find(Context c) {
        PackageManager pm = c.getPackageManager();
        // экран (пакет/класс) -> какие действия он принимает
        Map<String, Set<String>> acts = new LinkedHashMap<>();
        Map<String, ResolveInfo> infos = new HashMap<>();
        for (String act : PROBE) {
            List<ResolveInfo> l;
            try { l = pm.queryIntentActivities(new Intent(act).addCategory(Intent.CATEGORY_DEFAULT), 0); } catch (Throwable t) { continue; }
            if (l == null) continue;
            for (ResolveInfo ri : l) {
                if (ri.activityInfo == null || !ri.activityInfo.exported || !ri.activityInfo.enabled) continue;
                String k = ri.activityInfo.packageName + "/" + ri.activityInfo.name;
                Set<String> s = acts.get(k);
                if (s == null) { s = new HashSet<>(); acts.put(k, s); infos.put(k, ri); }
                s.add(act);
            }
        }
        List<Provider> res = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        // у приложения бывает несколько таких экранов (у Ugoos подсказки для текстового поиска и отдельно распознавание речи):
        // берётся тот, что принимает самое «голосовое» действие из LAUNCH, а не первый попавшийся
        List<Map.Entry<String, Set<String>>> screens = new ArrayList<>(acts.entrySet());
        java.util.Collections.sort(screens, (a, b) -> rank(a.getValue()) - rank(b.getValue()));
        for (Map.Entry<String, Set<String>> e : screens) {
            Set<String> s = e.getValue();
            ResolveInfo ri = infos.get(e.getKey());
            String pkg = ri.activityInfo.packageName;
            boolean system = pkg.equals("com.google.android.katniss") || pkg.equals("com.google.android.googlequicksearchbox");   // штатный поиск Android TV
            boolean known = java.util.Arrays.asList(KNOWN).contains(pkg);
            if (!system && !known && (!s.contains(ASSIST) || !(s.contains(VOICE_ASSIST) || s.contains(GLOBAL)) || !hasMic(pm, pkg))) continue;
            if (pkg.equals(c.getPackageName()) || !seen.add(pkg)) continue;
            Provider p = new Provider();
            p.pkg = pkg;
            p.cls = ri.activityInfo.name;
            p.action = ASSIST;
            for (String a : LAUNCH) if (s.contains(a)) { p.action = a; break; }
            try { p.label = AppRepo.name(c, pkg); } catch (Throwable t) { p.label = pkg; }
            res.add(p);
        }
        // известный поиск не откликнулся ни на одно из действий: запускаем его обычным значком (сначала для ТВ, затем для телефона)
        for (String kp : KNOWN) {
            if (seen.contains(kp) || kp.equals(c.getPackageName())) continue;
            Intent li = null;
            try { li = pm.getLeanbackLaunchIntentForPackage(kp); if (li == null) li = pm.getLaunchIntentForPackage(kp); } catch (Throwable ignored) {}
            if (li == null || li.getComponent() == null) continue;
            Provider p = new Provider();
            p.pkg = kp;
            p.cls = li.getComponent().getClassName();
            p.action = Intent.ACTION_MAIN;
            try { p.label = AppRepo.name(c, kp); } catch (Throwable t) { p.label = kp; }
            res.add(p);
            seen.add(kp);
        }
        java.text.Collator col = java.text.Collator.getInstance();
        java.util.Collections.sort(res, (a, b) -> col.compare(a.label, b.label));
        return res;
    }

    private static int rank(Set<String> s) {
        for (int i = 0; i < LAUNCH.length; i++) if (s.contains(LAUNCH[i])) return i;
        return LAUNCH.length;
    }

    @SuppressWarnings("deprecation")
    private static boolean hasMic(PackageManager pm, String pkg) {
        try {
            PackageInfo pi = pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS);
            if (pi.requestedPermissions != null)
                for (String perm : pi.requestedPermissions) if ("android.permission.RECORD_AUDIO".equals(perm)) return true;
        } catch (Throwable ignored) {}
        return false;
    }

    /** Ранее выбранное приложение, если оно всё ещё умеет искать; иначе null. */
    static Provider chosen(Prefs prefs, List<Provider> all) {
        String k = prefs.searchApp();
        if (k.isEmpty()) return null;
        for (Provider p : all) if (p.key().equals(k)) return p;
        // действие могло смениться после обновления приложения — достаточно совпадения пакета
        for (Provider p : all) if (k.startsWith(p.pkg + "|")) return p;
        return null;
    }

    /**
     * Запуск поиска. Сначала то, что нашли, — по точному экрану. Если система такой запуск не приняла (экран закрыт для чужих программ,
     * у Google TV он меняется от версии к версии), пробуем те же действия без привязки к экрану, но в том же приложении, а штатному поиску Google
     * в конце даём общий запрос голосового помощника — тот же путь, каким открывает его кнопка на пульте.
     */
    static void launch(Context c, Provider p) {
        PackageManager pm = c.getPackageManager();
        java.util.List<Intent> tries = new ArrayList<>();
        tries.add(new Intent(p.action).setComponent(new ComponentName(p.pkg, p.cls)));
        for (String a : LAUNCH) tries.add(new Intent(a).setPackage(p.pkg));
        boolean google = p.pkg.equals("com.google.android.katniss") || p.pkg.equals("com.google.android.googlequicksearchbox");
        if (google && showSystemAssist(c, p.pkg)) return;
        if (google) {
            tries.add(new Intent(ASSIST));
            tries.add(new Intent(VOICE_ASSIST));
        }
        for (Intent i : tries) {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (ASSIST.equals(i.getAction())) i.putExtra("search_type", 1);      // так поиск Android TV просят сразу слушать
            try {
                if (i.getComponent() == null && i.resolveActivity(pm) == null) continue;
                c.startActivity(i);
                return;
            } catch (Throwable ignored) {
                // этот способ закрыт — пробуем следующий
            }
        }
        android.widget.Toast.makeText(c, L.t("Недоступно на этой приставке"), android.widget.Toast.LENGTH_SHORT).show();
    }

    /** Тот же вызов помощника, что и у кнопки микрофона на пульте: работает, когда помощником системы назначено это приложение. */
    private static boolean showSystemAssist(Context c, String pkg) {
        if (!(c instanceof android.app.Activity)) return false;
        try {
            String a = android.provider.Settings.Secure.getString(c.getContentResolver(), "assistant");
            if (a != null && !a.isEmpty() && !a.startsWith(pkg + "/")) return false;       // помощником выбрано другое приложение
        } catch (Throwable ignored) {}
        try { return ((android.app.Activity) c).showAssist(null); }
        catch (Throwable t) { return false; }
    }

    static String[] names(List<Provider> l) {
        String[] n = new String[l.size()];
        for (int i = 0; i < n.length; i++) n[i] = l.get(i).label;
        return n;
    }
}
