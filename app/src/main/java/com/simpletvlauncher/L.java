package com.simpletvlauncher;

import android.content.Context;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Translates upstream English/Ukrainian tables and preserves the fork's Vietnamese translations. */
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

    private static volatile Map<Integer, String> words;     // фразы текущего языка по ключу русской фразы
    private static String wordsCode;
    private static final Map<String, String> VI = new HashMap<>();
    private static boolean loadedVi;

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
        if (vi()) {
            if (!loadedVi) { LDictVi.fill(VI); loadedVi = true; }
            String translated = VI.get(ru);
            return translated == null ? ru : translated;
        }
        if (!(en() || uk())) return ru;
        if (!code.equals(wordsCode)) load();
        String r = words.get(ru.hashCode() & 0xFFFFFF);
        return r == null ? ru : r;
    }

    /** assets/words собирается из translations.json: число фраз, их ключи по 3 байта, затем все английские и все украинские через \0. */
    private static synchronized void load() {
        String language = code;
        Map<Integer, String> m = new HashMap<>();
        try (java.io.InputStream in = app.getAssets().open("words")) {
            byte[] b = new byte[in.available()];
            new java.io.DataInputStream(in).readFully(b);
            int n = (b[0] & 255) << 8 | (b[1] & 255), from = 2 + 3 * n;
            String[] all = new String(b, from, b.length - from, java.nio.charset.StandardCharsets.UTF_8).split("\0", -1);
            for (int i = 0, k = 2; i < n; i++, k += 3) {
                String word = all["uk".equals(language) ? n + i : i];
                if (!word.isEmpty()) m.put((b[k] & 255) << 16 | (b[k + 1] & 255) << 8 | (b[k + 2] & 255), word);   // пусто — совпадает с русским
            }
        } catch (Exception ignored) {}
        words = m;
        wordsCode = language;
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
