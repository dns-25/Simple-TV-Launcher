package com.simpletvlauncher;

import android.content.Context;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Язык интерфейса. Исходные тексты в коде — русские; для английского, украинского и вьетнамского каждая фраза ищется в общей таблице assets/translations.json.
 * Новая фраза: пишем по-русски, оборачиваем в L.t("…") и добавляем строку [русский, английский, украинский, вьетнамский] в translations.json.
 * Язык выбирается автоматически по системе (русский, украинский, вьетнамский; остальные — английский) или вручную в настройках.
 */
public final class L {
    private L() {}
    private static Context app;
    static void fill(Map<String,String> m, int language) {
        try (java.io.BufferedReader reader = new java.io.BufferedReader(new java.io.InputStreamReader(app.getAssets().open("translations.json"), java.nio.charset.StandardCharsets.UTF_8))) {
            org.json.JSONArray rows = new org.json.JSONArray(reader.readLine());
            for (int i=0; i<rows.length(); i++) { org.json.JSONArray row=rows.getJSONArray(i); m.put(row.getString(0),row.getString(language)); }
        } catch (java.io.IOException | org.json.JSONException e) {
            android.util.Log.e("SimpleTVLauncher", "Unable to load translations", e);
        }
    }

    /** Текущий язык: "ru", "en", "uk" или "vi". */
    public static volatile String code = "ru";
    /** Растёт при каждой смене языка: экраны, построенные раньше, по нему понимают, что пора перестроиться. */
    public static volatile int version = 0;

    private static final Map<String, String> EN = new HashMap<>(), UK = new HashMap<>(), VI = new HashMap<>();
    private static boolean loadedEn, loadedUk, loadedVi;

    /** Определяет язык по настройке лаунчера и системе. */
    public static void init(Context c) {
        app = c.getApplicationContext();
        String pref = new Prefs(c).lang();
        String nc;
        if ("ru".equals(pref) || "en".equals(pref) || "uk".equals(pref) || "vi".equals(pref)) nc = pref;
        else {
            String sys = Locale.getDefault().getLanguage();
            nc = "ru".equalsIgnoreCase(sys) ? "ru" : "uk".equalsIgnoreCase(sys) ? "uk" : "vi".equalsIgnoreCase(sys) ? "vi" : "en";
        }
        if (!nc.equals(code)) { code = nc; version++; }
    }

    public static boolean en() { return "en".equals(code); }

    public static boolean uk() { return "uk".equals(code); }

    public static boolean vi() { return "vi".equals(code); }

    public static Locale locale() { return en() ? Locale.ENGLISH : new Locale(code); }

    /** Перевод фразы (на русском возвращает её же). Нет перевода — тоже исходный текст. */
    public static String t(String ru) {
        if (ru == null) return null;
        Map<String, String> m;
        if (en()) {
            if (!loadedEn) { LDict.fill(EN); loadedEn = true; }
            m = EN;
        } else if (uk()) {
            if (!loadedUk) { LDictUk.fill(UK); loadedUk = true; }
            m = UK;
        } else if (vi()) {
            if (!loadedVi) { LDictVi.fill(VI); loadedVi = true; }
            m = VI;
        } else return ru;
        String r = m.get(ru);
        return r == null ? ru : r;
    }

    /** Название в кавычках: «…» по-русски и по-украински, “…” по-английски. */
    public static String q(String s) { return en() ? "“" + s + "”" : "«" + s + "»"; }

    /** Описание погоды из кэша (оно сохранено по-русски): переводится при показе. */
    public static String desc(String ru) {
        if (ru == null || "ru".equals(code)) return ru;
        String direct = t(ru);
        if (!direct.equals(ru)) return direct;
        boolean u = uk();
        boolean v = vi();
        String s = ru;
        String suffix = "";
        if (s.endsWith(" с грозой")) { suffix = v ? " kèm dông" : u ? " з грозою" : " with thunderstorm"; s = s.substring(0, s.length() - " с грозой".length()); }
        String prefix = "";
        if (s.startsWith("Небольшой ")) { prefix = v ? "Nhẹ " : u ? "Невеликий " : "Light "; s = s.substring("Небольшой ".length()); }
        else if (s.startsWith("Сильный ")) { prefix = v ? "Mạnh " : u ? "Сильний " : "Heavy "; s = s.substring("Сильный ".length()); }
        String base;
        switch (s.toLowerCase(new Locale("ru"))) {
            case "дождь со снегом": base = v ? "mưa tuyết" : u ? "дощ зі снігом" : "sleet"; break;
            case "снег": base = v ? "tuyết" : u ? "сніг" : "snow"; break;
            case "дождь": base = v ? "mưa" : u ? "дощ" : "rain"; break;
            default: return ru;
        }
        String r = prefix.isEmpty() ? Character.toUpperCase(base.charAt(0)) + base.substring(1) : prefix + base;
        return r + suffix;
    }
}
