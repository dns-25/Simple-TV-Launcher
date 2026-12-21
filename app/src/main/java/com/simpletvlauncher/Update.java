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
 * Сам лаунчер ничего не проверяет: сеть спрашивается только по нажатию «Проверить наличие обновлений».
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
            String version = null, url = null, text = "";
            int build = 0;
            try {
                ByteArrayOutputStream body = new ByteArrayOutputStream();
                try (InputStream in = open(LATEST).getInputStream()) { copy(in, body); }
                JSONObject release = new JSONObject(body.toString("UTF-8"));
                version = release.getString("tag_name").replaceAll("^[^0-9]+", "");
                if (!release.isNull("body")) text = release.getString("body");
                JSONArray assets = release.getJSONArray("assets");
                for (int i = 0; i < assets.length(); i++) {
                    JSONObject file = assets.getJSONObject(i);
                    if (file.getString("name").endsWith(".apk")) {
                        url = file.getString("browser_download_url");
                        // номер сборки стоит в имени файла после версии: SimpleTVLauncher_2.2_build85.apk
                        java.util.regex.Matcher bm = java.util.regex.Pattern.compile("build(\\d+)", java.util.regex.Pattern.CASE_INSENSITIVE).matcher(file.getString("name"));
                        build = bm.find() ? Integer.parseInt(bm.group(1)) : 0;
                    }
                }
            } catch (Exception ignored) {}
            final String latest = version, apk = url, body = text;
            final int latestBuild = build;
            MAIN.post(() -> {
                busy = false;
                if (a.isFinishing() || a.isDestroyed()) return;
                String installed = "";
                long code = 0;
                try {
                    android.content.pm.PackageInfo pi = a.getPackageManager().getPackageInfo(a.getPackageName(), 0);
                    installed = pi.versionName;
                    code = Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
                } catch (Exception ignored) {}
                // та же версия, но в выпуске сборка новее: это исправление ошибок, что бы ни было написано в описании выпуска
                boolean fix = latest != null && !newer(latest, installed) && !newer(installed, latest) && latestBuild > code;
                if (fix && apk != null) {
                    String[] buttons = {L.t("Скачать и установить"), L.t("Отмена")};
                    GlassDialog.notes(a, L.t("Доступна версия ") + latest + " (" + L.t("сборка ") + latestBuild + ")", L.t("Исправление ошибок текущей версии"), buttons, i -> {
                        if (i == 0) download(a.getApplicationContext(), apk);
                    }).show();
                    return;
                }
                if (latest == null) toast(a, NO_GITHUB);
                else if (!newer(latest, installed)) toast(a, "Установлена последняя версия");
                else if (apk == null) toast(a, "Не удалось скачать обновление");
                else {
                    String title = L.t("Доступна версия ") + latest, news = notes(body, L.code);
                    String[] buttons = {L.t("Скачать и установить"), L.t("Отмена")};
                    GlassDialog.OnPick pick = i -> {
                        if (i == 0) download(a.getApplicationContext(), apk);
                    };
                    if (news.isEmpty()) GlassDialog.menu(a, title, buttons, pick).show();
                    else GlassDialog.notes(a, title, news, buttons, pick).show();
                }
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
