package com.simpletvlauncher;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInstaller;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Обновление с GitHub: всегда берётся последний выпуск (Latest). Подпись при установке поверх проверяет сам Android.
 * Сеть спрашивается по нажатию «Проверить наличие обновлений», а при включённой настройке «Проверять обновления автоматически»
 * (по умолчанию выключена) ещё и сама: при запуске лаунчера, после перезагрузки и выхода из сна, а дальше раз в 6 часов,
 * что бы ни было на экране. Службы нет: срок держит будильник без пробуждения ({@link UpdateReceiver}), спящую приставку он не будит.
 * Найденный выпуск (номера, ссылка, описание; не сам APK) лежит в отдельном файле настроек «update», в резервную копию он не входит.
 * Из описания выпуска показывается один раздел на языке интерфейса: «What's New», «Что нового» или «Що нового».
 */
final class Update {
    private Update() {}

    private static final String LATEST = "https://api.github.com/repos/dns-25/Simple-TV-Launcher/releases/latest";
    private static final String STATUS = "com.simpletvlauncher.UPDATE_STATUS";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static boolean busy, listening;
    private static final String NO_GITHUB = "GitHub недоступен, попробуйте VPN";
    private static final String[] HEADS = {"what's new", "что нового", "що нового"};

    static void check(Activity a) {
        if (busy) return;
        busy = true;
        toast(a, "Проверяю наличие обновлений…");
        new Thread(() -> {
            final Release r = fetch();
            MAIN.post(() -> {
                busy = false;
                if (r != null) store(a, r);
                if (a.isFinishing() || a.isDestroyed()) return;
                show(a, r);
            });
        }).start();
    }

    /** Последний выпуск на GitHub. */
    private static final class Release {
        String version, apk, body = "";
        int build;
    }

    /** Сетевой запрос (не на главном потоке); null — GitHub недоступен. */
    private static Release fetch() {
        try {
            Release r = new Release();
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            try (InputStream in = open(LATEST).getInputStream()) { copy(in, body); }
            JSONObject release = new JSONObject(body.toString("UTF-8"));
            r.version = release.getString("tag_name").replaceAll("^[^0-9]+", "");
            if (!release.isNull("body")) r.body = release.getString("body");
            JSONArray assets = release.getJSONArray("assets");
            for (int i = 0; i < assets.length(); i++) {
                JSONObject file = assets.getJSONObject(i);
                if (file.getString("name").endsWith(".apk")) {
                    r.apk = file.getString("browser_download_url");
                    // номер сборки стоит в имени файла после версии: SimpleTVLauncher_2.2_build85.apk
                    java.util.regex.Matcher bm = java.util.regex.Pattern.compile("build(\\d+)", java.util.regex.Pattern.CASE_INSENSITIVE).matcher(file.getString("name"));
                    r.build = bm.find() ? Integer.parseInt(bm.group(1)) : 0;
                }
            }
            return r;
        } catch (Exception e) {
            return null;
        }
    }

    private static String installedName(Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; } catch (Exception e) { return ""; }
    }

    private static long installedCode(Context c) {
        try {
            android.content.pm.PackageInfo pi = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            return Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
        } catch (Exception e) { return 0; }
    }

    /** Та же версия, но в выпуске сборка новее: это исправление ошибок, что бы ни было написано в описании выпуска. */
    private static boolean fix(Context c, Release r) {
        String installed = installedName(c);
        return !newer(r.version, installed) && !newer(installed, r.version) && r.build > installedCode(c);
    }

    /** Есть ли в выпуске то, что можно поставить поверх установленного. */
    private static boolean fresh(Context c, Release r) {
        return r != null && r.apk != null && (newer(r.version, installedName(c)) || fix(c, r));
    }

    private static void show(Activity a, Release r) {
        if (r == null) { toast(a, NO_GITHUB); return; }
        String installed = installedName(a);
        boolean fix = fix(a, r);
        if (!fix && !newer(r.version, installed)) { toast(a, "Установлена последняя версия"); return; }
        final String apk = r.apk;
        if (apk == null) { toast(a, "Не удалось скачать обновление"); return; }
        String title = L.t("Доступна версия ") + r.version + (fix ? " (" + L.t("сборка ") + r.build + ")" : "");
        String news = fix ? L.t("Исправление ошибок текущей версии") : notes(r.body, L.code);
        String[] buttons = {L.t("Скачать и установить"), L.t("Отмена")};
        GlassDialog.OnPick pick = i -> {
            if (i == 0) download(a.getApplicationContext(), apk);
        };
        if (news.isEmpty()) GlassDialog.menu(a, title, buttons, pick).show();
        else GlassDialog.notes(a, title, news, buttons, pick).show();
    }

    // ---- автоматическая проверка ----
    private static final long EVERY = 6 * 60 * 60 * 1000L, RETRY = 15 * 60 * 1000L;
    private static long failedAt, checkedAt;     // только в памяти (часы с загрузки, вместе со сном): после перезапуска лаунчера проверка идёт сразу
    static final String ALARM = "com.simpletvlauncher.UPDATE_ALARM";
    private static final java.util.List<Runnable> waiting = new java.util.ArrayList<>();       // кто ждёт конца сетевой проверки (только главный поток)
    private static Runnable retry;

    /** Следующая проверка через delay. Будильник без пробуждения: во сне он не срабатывает, а дожидается, пока устройство проснётся само. */
    private static void schedule(Context c, long delay) {
        try {
            android.app.AlarmManager am = (android.app.AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            PendingIntent pi = PendingIntent.getBroadcast(c, 1, new Intent(c, UpdateReceiver.class).setAction(ALARM),
                    PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));
            // окно в 10 минут: без него система вправе отложить будильник на 6 часов ещё на 4,5
            am.setWindow(android.app.AlarmManager.ELAPSED_REALTIME, android.os.SystemClock.elapsedRealtime() + delay, 10 * 60 * 1000L, pi);
        } catch (Throwable ignored) {}      // прошивка не даёт поставить будильник: проверка останется при запуске и на рабочем столе
    }

    /**
     * Проверка по событию (запуск, перезагрузка, выход из сна) или по будильнику: при выключенной настройке ничего не делает.
     * Сразу после сна и загрузки сети часто ещё нет — тогда до двух минут ждём её.
     */
    static void soon(Context c, boolean event) {
        final Context app = c.getApplicationContext();
        if (!new Prefs(app).autoUpdate()) return;
        if (event) checkedAt = failedAt = 0;
        if (retry != null) MAIN.removeCallbacks(retry);
        attempt(app, 8);
    }

    private static void attempt(Context app, int left) {
        retry = null;
        if (online(app)) auto(app, () -> {});
        else if (left > 0) MAIN.postDelayed(retry = () -> attempt(app, left - 1), 15000);
        else schedule(app, RETRY);
    }

    /** Выполнить r, когда текущая проверка закончится (или сразу, если она не идёт). */
    static void whenIdle(Runnable r) {
        if (busy) waiting.add(r); else r.run();
    }

    private static boolean online(Context c) {
        android.net.ConnectivityManager cm = (android.net.ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
        android.net.NetworkInfo net = cm == null ? null : cm.getActiveNetworkInfo();
        return net != null && net.isConnected();
    }

    private static android.content.SharedPreferences store(Context c) { return c.getSharedPreferences("update", Context.MODE_PRIVATE); }

    private static void store(Context c, Release r) {
        store(c).edit().putString("version", r.version).putString("apk", r.apk)
                .putString("body", r.body).putInt("build", r.build).apply();
    }

    private static Release stored(Context c) {
        android.content.SharedPreferences sp = store(c);
        Release r = new Release();
        r.version = sp.getString("version", null);
        if (r.version == null) return null;
        r.apk = sp.getString("apk", null);
        r.body = sp.getString("body", "");
        r.build = sp.getInt("build", 0);
        return r;
    }

    /** Уже найденное обновление ещё не установлено и уведомление о нём не скрыто: на главном экране есть что показать. Сеть не трогается. */
    static boolean available(Context c) {
        Release r = stored(c);
        return fresh(c, r) && !key(r).equals(store(c).getString("hidden", ""));
    }

    private static String key(Release r) { return r.version + ":" + r.build; }

    /** Окно по нажатию на плашку: что нового и три кнопки. Скрывается только этот выпуск — о следующем плашка появится снова. */
    static void showNotice(Activity a, final Runnable onHidden) {
        final Release r = stored(a);
        if (!fresh(a, r)) return;
        String title = L.t("Доступна версия ") + r.version + (fix(a, r) ? " (" + L.t("сборка ") + r.build + ")" : "");
        String news = fix(a, r) ? L.t("Исправление ошибок текущей версии") : notes(r.body, L.code);
        String[] buttons = {L.t("Установить"), L.t("Скрыть это уведомление"), L.t("Закрыть")};
        GlassDialog.OnPick pick = i -> {
            if (i == 0) download(a.getApplicationContext(), r.apk);
            else if (i == 1) {
                store(a).edit().putString("hidden", key(r)).apply();
                onHidden.run();
            }
        };
        if (news.isEmpty()) GlassDialog.menu(a, title, buttons, pick).show();
        else GlassDialog.notes(a, title, news, buttons, pick).show();
    }

    /** Тихая проверка по расписанию: без тостов и окон, found вызывается, когда ответ получен. Вызывается только при включённой настройке. */
    static void auto(Context c, Runnable found) {
        long now = android.os.SystemClock.elapsedRealtime();
        if (busy || (checkedAt > 0 && now - checkedAt < EVERY) || (failedAt > 0 && now - failedAt < RETRY)) return;
        // сразу после включения приставки сети часто ещё нет: это не неудачная попытка, спросим на следующей минуте
        if (!online(c)) return;
        busy = true;
        final Context app = c.getApplicationContext();
        new Thread(() -> {
            final Release r = fetch();
            MAIN.post(() -> {
                busy = false;
                if (r == null) failedAt = android.os.SystemClock.elapsedRealtime();
                else {
                    checkedAt = android.os.SystemClock.elapsedRealtime();
                    failedAt = 0;
                    store(app, r);
                    found.run();
                }
                schedule(app, r == null ? RETRY : EVERY);
                for (Runnable w : waiting) w.run();
                waiting.clear();
            });
        }).start();
    }

    /** Раздел «Что нового» на языке code; если его нет — английский; нет и такого — пусто. */
    static String notes(String body, String code) {
        String own = section(body, HEADS["ru".equals(code) ? 1 : "uk".equals(code) ? 2 : 0]);
        return own.isEmpty() ? section(body, HEADS[0]) : own;
    }

    /**
     * Строки под заголовком head без разметки. Раздел кончается чертой, заголовком другого языка или заголовком
     * того же или более крупного уровня (подзаголовки помельче остаются внутри).
     */
    private static String section(String body, String head) {
        StringBuilder out = new StringBuilder();
        int level = -1;                 // -1 — раздел ещё не начался
        for (String line : body.split("\r?\n")) {
            String t = line.trim();
            int marks = 0;
            while (marks < t.length() && t.charAt(marks) == '#') marks++;
            String name = title(t);
            if (level < 0) {
                // заголовком считается строка с # или жирная, начинающаяся с нужных слов, либо ровно эти слова
                if (name.equals(head) || (name.startsWith(head) && (marks > 0 || t.startsWith("**")))) level = marks;
                continue;
            }
            if (t.matches("(-{3,}|\\*{3,}|_{3,})") || (marks > 0 && (level == 0 || marks <= level))) break;
            boolean other = false;
            for (String h : HEADS) other |= name.equals(h) || (name.startsWith(h) && (marks > 0 || t.startsWith("**")));
            if (other) break;
            String s = plain(line);
            if (!s.isEmpty()) out.append(s).append('\n');
            else if (out.length() > 1 && out.charAt(out.length() - 2) != '\n') out.append('\n');
        }
        return out.toString().trim();
    }

    /** Строка заголовка без значков разметки, эмодзи в начале и двоеточия в конце, строчными буквами. */
    private static String title(String t) {
        return t.replace('\u2019', '\'').replaceAll("^[^\\p{L}]+", "").replaceAll("[\\s*_:#]+$", "").toLowerCase(java.util.Locale.ROOT);
    }

    /** Разметка Markdown в обычный текст: пункты списка с точками, без жирного, ссылок, картинок и HTML. */
    private static String plain(String line) {
        return line.replaceAll("<!--.*?-->|</?[a-zA-Z][^>]*>|!\\[[^\\]]*\\]\\([^)]*\\)", "")
                .replaceAll("\\[([^\\]]*)\\]\\([^)]*\\)", "$1")
                .replaceAll("^(\\s*)[-*+]\\s+", "$1• ")
                .replaceAll("^\\s*(#+|>)\\s*", "")
                .replaceAll("\\*\\*|__|`", "")
                .replaceAll("(?<![\\p{L}\\p{N}*])\\*(?=\\S)([^*]+)(?<=\\S)\\*(?![\\p{L}\\p{N}*])", "$1")
                .replaceAll("\\s+$", "");
    }

    static boolean newer(String latest, String installed) {
        String[] x = latest.split("[^0-9]+"), y = installed.split("[^0-9]+");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int m = number(x, i), n = number(y, i);
            if (m != n) return m > n;
        }
        return false;
    }

    private static int number(String[] parts, int i) {
        try { return Integer.parseInt(parts[i]); } catch (RuntimeException e) { return 0; }
    }

    /** Файл пишется прямо в установочный сеанс: своих копий в памяти не остаётся. */
    private static void download(Context c, String url) {
        if (busy) return;
        busy = true;
        toast(c, "Скачивание…");
        new Thread(() -> {
            PackageInstaller installer = c.getPackageManager().getPackageInstaller();
            int id = -1;
            boolean network = false;        // ошибка пришла от GitHub, а не от установщика
            try {
                PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
                params.setAppPackageName(c.getPackageName());
                id = installer.createSession(params);
                try (PackageInstaller.Session session = installer.openSession(id)) {
                    network = true;
                    InputStream from = open(url).getInputStream();
                    network = false;
                    try (InputStream in = from; OutputStream out = session.openWrite("apk", 0, -1)) {
                        byte[] b = new byte[32 * 1024];
                        for (;;) {
                            network = true;
                            int n = in.read(b);
                            network = false;
                            if (n < 0) break;
                            out.write(b, 0, n);
                        }
                        session.fsync(out);
                    }
                    listen(c);
                    int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
                    session.commit(PendingIntent.getBroadcast(c, id, new Intent(STATUS).setPackage(c.getPackageName()), flags).getIntentSender());
                }
            } catch (Exception e) {
                try { if (id >= 0) installer.abandonSession(id); } catch (RuntimeException ignored) {}
                final String why = network ? NO_GITHUB : "Не удалось скачать обновление";
                MAIN.post(() -> toast(c, why));
            }
            MAIN.post(() -> busy = false);
        }).start();
    }

    /** Ответ установщика: он просит подтверждения у пользователя или сообщает, что установить не вышло. */
    private static synchronized void listen(Context c) {
        if (listening) return;
        BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent i) {
                int status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
                if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                    Intent confirm = i.getParcelableExtra(Intent.EXTRA_INTENT);
                    if (confirm != null) UI.start(c, confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } else if (status != PackageInstaller.STATUS_SUCCESS && status != PackageInstaller.STATUS_FAILURE_ABORTED) {
                    toast(c, "Не удалось установить обновление");
                }
            }
        };
        if (Build.VERSION.SDK_INT >= 33) c.registerReceiver(receiver, new IntentFilter(STATUS), Context.RECEIVER_NOT_EXPORTED);
        else c.registerReceiver(receiver, new IntentFilter(STATUS));
        listening = true;
    }

    private static HttpURLConnection open(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(20000);
        c.setRequestProperty("User-Agent", "SimpleTVLauncher");
        if (c.getResponseCode() != 200) throw new Exception("HTTP " + c.getResponseCode());
        return c;
    }

    private static void copy(InputStream in, OutputStream out) throws Exception {
        byte[] b = new byte[32 * 1024];
        for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n);
    }

    // фразы тостов короткие: системный тост узкий и длинное переносит на вторую строку
    private static void toast(Context c, String text) { Toast.makeText(c, L.t(text), Toast.LENGTH_LONG).show(); }
}
