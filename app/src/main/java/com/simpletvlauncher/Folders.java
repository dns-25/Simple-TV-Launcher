package com.simpletvlauncher;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Папки на главном экране. Хранятся одной строкой в настройках: [{"id","name","apps":[пакеты]}].
 * На ленте папка занимает место в общем порядке под именем «@f:id» (см. AppRepo.visible).
 * Пока папок нет, строка пуста и ничего не разбирается.
 */
final class Folders {
    static final String TOKEN = "@f:";
    private static final String KEY = "folders";

    static final class F {
        String id, name;
        final List<String> apps = new ArrayList<>();
        String token() { return TOKEN + id; }
    }

    private Folders() {}

    static String raw(Prefs p) { return p.raw().getString(KEY, ""); }

    static List<F> load(Prefs p) {
        List<F> res = new ArrayList<>();
        String s = raw(p);
        if (s.isEmpty()) return res;
        try {
            JSONArray a = new JSONArray(s);
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                F f = new F();
                f.id = o.getString("id");
                f.name = o.optString("name", "");
                JSONArray l = o.optJSONArray("apps");
                if (l != null) for (int k = 0; k < l.length(); k++) {
                    String pkg = l.getString(k);
                    if (!f.apps.contains(pkg)) f.apps.add(pkg);
                }
                res.add(f);
            }
        } catch (Exception ignored) {}
        return res;
    }

    static void save(Prefs p, List<F> list) {
        try {
            JSONArray a = new JSONArray();
            for (F f : list) {
                JSONObject o = new JSONObject();
                o.put("id", f.id);
                o.put("name", f.name);
                JSONArray l = new JSONArray();
                for (String pkg : f.apps) l.put(pkg);
                o.put("apps", l);
                a.put(o);
            }
            p.raw().edit().putString(KEY, list.isEmpty() ? "" : a.toString()).apply();
        } catch (Exception ignored) {}
    }

    static F byId(List<F> list, String id) {
        for (F f : list) if (f.id.equals(id)) return f;
        return null;
    }

    static String clean(String name) {
        String n = name == null ? "" : name.replaceAll("\\s+", " ").trim();
        return n.length() > 40 ? n.substring(0, 40).trim() : n;
    }

    // ------------------------------------------------------------ порядок на ленте
    private static List<String> order(Prefs p) { return new ArrayList<>(p.order()); }

    /** Новая папка с одним приложением: встаёт на место этого приложения. */
    static F create(Prefs p, String name, String pkg) {
        List<F> list = load(p);
        F f = new F();
        f.id = Long.toString(System.currentTimeMillis(), 36);
        while (byId(list, f.id) != null) f.id += "x";
        f.name = clean(name).isEmpty() ? L.t("Папка") : clean(name);
        f.apps.add(pkg);
        list.add(f);
        save(p, list);
        List<String> o = order(p);
        int i = o.indexOf(pkg);
        if (i >= 0) o.set(i, f.token()); else o.add(f.token());
        p.setOrder(o);
        return f;
    }

    /** Приложение уходит в имеющуюся папку: с ленты оно пропадает. */
    static void add(Prefs p, String id, String pkg) {
        List<F> list = load(p);
        F f = byId(list, id);
        if (f == null) return;
        for (F x : list) x.apps.remove(pkg);
        f.apps.add(pkg);
        save(p, list);
        List<String> o = order(p);
        o.remove(pkg);
        if (!o.contains(f.token())) o.add(f.token());
        p.setOrder(o);
    }

    /** Приложение выходит из папки на ленту — следом за ней. Пустая папка исчезает. */
    static void remove(Prefs p, String id, String pkg) {
        List<F> list = load(p);
        F f = byId(list, id);
        if (f == null) return;
        f.apps.remove(pkg);
        List<String> o = order(p);
        int at = o.indexOf(f.token());
        o.remove(pkg);
        at = o.indexOf(f.token());
        o.add(at >= 0 ? at + 1 : o.size(), pkg);
        if (f.apps.isEmpty()) { list.remove(f); o.remove(f.token()); }
        save(p, list);
        p.setOrder(o);
    }

    /** Приложение, для которого из меню папки открыт системный диалог удаления. */
    static String deleting;

    /** Диалог удаления подтверждён и приложения больше нет: оно выходит из папки; опустевшая папка исчезает, её место занимает следующая плитка. */
    static void forgetDeleted(android.content.Context c, Prefs p) {
        String pkg = deleting;
        if (pkg == null) return;
        try { c.getPackageManager().getPackageInfo(pkg, 0); return; }       // ещё установлено: удаление идёт или отменено
        catch (android.content.pm.PackageManager.NameNotFoundException gone) { deleting = null; }
        List<F> list = load(p);
        List<String> o = order(p);
        o.remove(pkg);
        for (int i = list.size() - 1; i >= 0; i--) {
            F f = list.get(i);
            if (f.apps.remove(pkg) && f.apps.isEmpty()) { list.remove(i); o.remove(f.token()); }
        }
        save(p, list);
        p.setOrder(o);
    }

    /** Папку убирают: приложения встают на её место на ленте. */
    static void dissolve(Prefs p, String id) {
        List<F> list = load(p);
        F f = byId(list, id);
        if (f == null) return;
        list.remove(f);
        save(p, list);
        List<String> o = order(p);
        int at = o.indexOf(f.token());
        o.remove(f.token());
        List<String> add = new ArrayList<>();
        for (String a : f.apps) { o.remove(a); add.add(a); }
        o.addAll(at >= 0 ? Math.min(at, o.size()) : o.size(), add);
        p.setOrder(o);
    }

    static void rename(Prefs p, String id, String name) {
        List<F> list = load(p);
        F f = byId(list, id);
        if (f == null) return;
        String n = clean(name);
        if (n.isEmpty()) return;
        f.name = n;
        save(p, list);
    }

    /** Новый порядок приложений внутри папки. */
    static void reorder(Prefs p, String id, List<String> apps) {
        List<F> list = load(p);
        F f = byId(list, id);
        if (f == null) return;
        f.apps.clear();
        f.apps.addAll(apps);
        save(p, list);
    }
}
