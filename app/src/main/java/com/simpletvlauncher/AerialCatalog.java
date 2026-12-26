package com.simpletvlauncher;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * Онлайн-видеофоны «Aerial»: Apple, Robin Fourcade, Jetson Creative. Ссылки взяты из открытых манифестов проекта
 * Aerial Views (https://github.com/theothernt/AerialViews); код проекта не копировался. Ролики принадлежат их авторам
 * и качаются с их серверов, в APK их нет (список ссылок лежит в assets/aerial.tsv:
 * источник, название, сцена, время суток, ссылка Full HD). Выбирается только источник: ролики сменяют друг друга по окончании файла,
 * следующий скачивается заранее (см. Playlist). Список читается только при скачивании; в памяти ничего не держится.
 */
final class AerialCatalog {
    private AerialCatalog() {}

    static final String[] SRC = {"apple", "fourcade", "jetson"};
    static final String[] NAMES = {"Apple", "Robin Fourcade", "Jetson Creative"};
    static final String PREFIX = "aerial:";
    private static final long MAX_BYTES = 2000L << 20;
    /** Серверам видео лаунчер называет себя открыто: владелец сервера видит, кто качает, и где об этом написать. */
    private static final String AGENT = "SimpleTVLauncher (Android TV; +https://github.com/dns-25/Simple-TV-Launcher)";

    static final class Item {
        int src;
        String name, scene, time, url;
    }

    /** Все видео; src >= 0 — только этого источника. */
    static List<Item> load(Context c, int src) {
        List<Item> out = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getAssets().open("aerial.tsv"), "UTF-8"))) {
            String ln;
            while ((ln = r.readLine()) != null) {
                String[] p = ln.split("\t");
                if (p.length < 5) continue;
                Item it = new Item();
                it.src = -1;
                for (int i = 0; i < SRC.length; i++) if (SRC[i].equals(p[0])) it.src = i;
                if (it.src < 0 || (src >= 0 && it.src != src)) continue;
                it.name = p[1];
                it.scene = p[2];
                it.time = p[3];
                it.url = p[4];
                out.add(it);
            }
        } catch (Throwable ignored) {}
        return out;
    }

    /** Значение источника автосмены: «aerial:N» (N — номер источника, -1 — все). */
    static boolean is(String prov) { return prov != null && prov.startsWith(PREFIX); }

    static int srcOf(String prov) {
        String v = prov.substring(PREFIX.length());
        for (int i = 0; i < SRC.length; i++) if (SRC[i].equals(v)) return i;
        try {       // прежний вид «aerial:N» (до сборки 111): 1 — Amazon, которого нет, значит «все источники»; «amazon» из 2.3 — тоже
            int n = Integer.parseInt(v);
            return n == 1 ? -1 : n > 1 ? n - 1 : n;
        } catch (Throwable t) { return -1; }
    }

    static String label(String prov) {
        int s = srcOf(prov);
        String t = L.t("Онлайн: ") + (s >= 0 && s < NAMES.length ? NAMES[s] : L.t("все источники"));
        return track && pct >= 0 ? pct + "% \u00b7 " + t : t;       // пока скачивается выбранное видео — процент слева от названия
    }

    /** Ход загрузки первого видео после выбора источника: показывается на кнопке выбора (см. SettingsActivity). */
    static volatile boolean track;
    static volatile int pct = -1;
    static volatile Runnable listener;

    // Отмена: смена источника обрывает все идущие загрузки (и выбор источника, и «следующее» видео), чтобы новая не ждала старую.
    private static final java.util.concurrent.atomic.AtomicInteger GEN = new java.util.concurrent.atomic.AtomicInteger();
    private static final java.util.Set<HttpURLConnection> LIVE = new HashSet<>();
    static boolean pending;                 // выбор источника ещё не завершён: прежние настройки для отката запомнены ниже
    static int origBefore, origShown;

    static int gen() { return GEN.get(); }

    /** Обрывает все загрузки; возвращает номер нового поколения, по которому поток понимает, что его заменили. */
    static int cancel() {
        int g = GEN.incrementAndGet();
        synchronized (LIVE) { for (HttpURLConnection c : LIVE) try { c.disconnect(); } catch (Throwable ignored) {} }
        return g;
    }

    static void begin() { track = true; pct = 0; ping(); }
    static void end() { track = false; pct = -1; ping(); }
    private static void ping() { Runnable r = listener; if (r != null) r.run(); }

    // Сертификат сервера Apple выдан «Apple Server Authentication CA», а корень Apple в системе Android отсутствует:
    // без этого загрузка с sylvan.apple.com всегда обрывается ошибкой доверия. Принимается только цепочка, подписанная этим промежуточным центром.
    private static final String APPLE_CA =
            "MIID+DCCAuCgAwIBAgIII2l0BK3LgxQwDQYJKoZIhvcNAQELBQAwYjELMAkGA1UEBhMCVVMxEzAR" +
            "BgNVBAoTCkFwcGxlIEluYy4xJjAkBgNVBAsTHUFwcGxlIENlcnRpZmljYXRpb24gQXV0aG9yaXR5" +
            "MRYwFAYDVQQDEw1BcHBsZSBSb290IENBMB4XDTE0MDMwODAxNTMwNFoXDTI5MDMwODAxNTMwNFow" +
            "bTEnMCUGA1UEAwweQXBwbGUgU2VydmVyIEF1dGhlbnRpY2F0aW9uIENBMSAwHgYDVQQLDBdDZXJ0" +
            "aWZpY2F0aW9uIEF1dGhvcml0eTETMBEGA1UECgwKQXBwbGUgSW5jLjELMAkGA1UEBhMCVVMwggEi" +
            "MA0GCSqGSIb3DQEBAQUAA4IBDwAwggEKAoIBAQC5Jhawy4ercRWSjt+qPuGA11O6pGDMfIVy9zB8" +
            "CU9XDUr/4V7JS1ATAmSxvTk10dcEUcEY+iL6rt+YGNa/Tk1DEPoliJ/TQIV25SKBtlRFc5qL45xI" +
            "GoZ6w1Hi2pX4pH3bMN5sDsTF9WyY56b6VyAdGXN6Ds1jD7cniC7hmmiCuEBsYxYkZivnsuJUfeeI" +
            "OaIbgT4C0znYl3dKMgzWCgqzBJvxcm9jqBUebDfoD9tTkNYpXLxqV5tGeAo+JOqaP6HYP/Xbbqhs" +
            "grXdmTjsklaUpsVzJtGuCLLGUueOdkuJuFQPbuDZQtsqZYdGFLuWuFe7UeaEE/cNobaJrHzRIXSr" +
            "AgMBAAGjgaYwgaMwHQYDVR0OBBYEFCzFbVLdMe+M7AiB7d/cykMARQHQMA8GA1UdEwEB/wQFMAMB" +
            "Af8wHwYDVR0jBBgwFoAUK9BpR5R2Cf70a40uQKb3R01/CF4wLgYDVR0fBCcwJTAjoCGgH4YdaHR0" +
            "cDovL2NybC5hcHBsZS5jb20vcm9vdC5jcmwwDgYDVR0PAQH/BAQDAgEGMBAGCiqGSIb3Y2QGAgwE" +
            "AgUAMA0GCSqGSIb3DQEBCwUAA4IBAQAj8QZ+UEGBol7TcKRJka/YzGeMoSV9xJqTOS/YafsbQVtE" +
            "19lryzslCRry9OPHnOiwW/Df3SIlERWTuUle2gxmel7Xb/Bj1GWMxHpUfVZPZZr92sSyyLC4oct9" +
            "4EeoQBW4FhntW2GO36rQzdI6wH46nyJO39/0ThrNk//Q8EVVZDM+1OXaaKATinYwJ9S/+B529vnD" +
            "AO+xg+pTbVw1xw0HAbr4Ybn+xZprQ2GBA+u6X3Cd6G+UJEvczpKoLqI1PONJ4BZ3otxruY0YQrk2" +
            "lkMyxst2mTU22FbGmF3Db6V+lcLVegoCIGZ4kvJnpCMN6Am9zCExEKC9vrXdTN1GA5mZ";
    private static javax.net.ssl.SSLSocketFactory appleSf;

    private static synchronized javax.net.ssl.SSLSocketFactory appleFactory() throws Exception {
        if (appleSf != null) return appleSf;
        final java.security.cert.X509Certificate ca = (java.security.cert.X509Certificate) java.security.cert.CertificateFactory.getInstance("X.509")
                .generateCertificate(new java.io.ByteArrayInputStream(android.util.Base64.decode(APPLE_CA, android.util.Base64.DEFAULT)));
        javax.net.ssl.X509TrustManager tm = new javax.net.ssl.X509TrustManager() {
            @Override public void checkClientTrusted(java.security.cert.X509Certificate[] c, String a) throws java.security.cert.CertificateException {
                throw new java.security.cert.CertificateException("client");
            }
            @Override public void checkServerTrusted(java.security.cert.X509Certificate[] c, String a) throws java.security.cert.CertificateException {
                if (c == null || c.length == 0) throw new java.security.cert.CertificateException("empty chain");
                java.security.cert.X509Certificate leaf = c[0];
                leaf.checkValidity();
                if (!leaf.getIssuerX500Principal().equals(ca.getSubjectX500Principal())) throw new java.security.cert.CertificateException("issuer");
                try { leaf.verify(ca.getPublicKey()); } catch (Exception e) { throw new java.security.cert.CertificateException(e); }
            }
            @Override public java.security.cert.X509Certificate[] getAcceptedIssuers() { return new java.security.cert.X509Certificate[0]; }
        };
        javax.net.ssl.SSLContext ctx = javax.net.ssl.SSLContext.getInstance("TLS");
        ctx.init(null, new javax.net.ssl.TrustManager[]{tm}, null);
        appleSf = ctx.getSocketFactory();
        return appleSf;
    }

    private static final long[] badUntil = new long[SRC.length];       // источник недавно не отвечал (например, закрыт для региона): какое-то время его не трогаем
    private static final long BAD_MS = 30 * 60 * 1000L;

    /** Следующее видео по запросу (кнопка «Следующее видео»): уже скачанное заранее — сразу, иначе скачивается. Вызывать в фоне. */
    static boolean rotate(Context ctx, Prefs pr) {
        Context c = ctx.getApplicationContext();
        Playlist pl = new Playlist(c, pr.saverScope());
        if (pl.ready() && pl.install()) return true;
        return fetchInto(c, pr, pr.saverScope() ? Bg.saverFile(c, true) : Bg.videoFile(c));
    }

    /** Случайное видео из источника, ещё не показанное в этом круге, скачивается в dst. Вызывать в фоне. */
    private static boolean fetchInto(Context c, Prefs pr, File dst) {
        List<Item> all = load(c, srcOf(pr.wpProvider()));
        if (all.isEmpty()) return false;
        Set<String> seen = new HashSet<>();
        for (String x : pr.wpSeen().split(",")) if (!x.isEmpty()) seen.add(x);
        List<Item> cand = new ArrayList<>();
        for (Item i : all) if (!seen.contains(Integer.toString(i.url.hashCode()))) cand.add(i);
        if (cand.isEmpty()) { seen.clear(); cand.addAll(all); }       // круг пройден
        long now = System.currentTimeMillis();
        List<Item> good = new ArrayList<>();
        for (Item i : cand) if (badUntil[i.src] < now) good.add(i);
        if (!good.isEmpty()) cand = good;
        Random rnd = new Random();
        final int my = GEN.get();
        for (int tries = 0; tries < 4 && !cand.isEmpty(); tries++) {      // не скачалось — пробуем другое, но недолго
            Item it = cand.remove(rnd.nextInt(cand.size()));
            seen.add(Integer.toString(it.url.hashCode()));
            if (download(it.url, dst, null)) {
                badUntil[it.src] = 0;
                StringBuilder b = new StringBuilder();
                for (String x : seen) { if (b.length() > 0) b.append(','); b.append(x); }
                pr.setWpSeen(b.toString());
                return true;
            }
            if (GEN.get() != my) return false;          // загрузку отменили (источник сменили): источник не виноват
            badUntil[it.src] = System.currentTimeMillis() + BAD_MS;
            for (java.util.Iterator<Item> k = cand.iterator(); k.hasNext(); ) if (k.next().src == it.src) k.remove();     // тот же источник сразу не пробуем
        }
        return false;
    }

    /** Файл «следующего» видео рядом с текущим; появляется только целиком скачанным. */
    static File nextOf(File f) { return new File(f.getPath() + ".next"); }

    /** Заранее скачанное видео не нужно (источник сменили, видео выбрано вручную, автосмену выключили). */
    static void dropNext(Context c, boolean saver) {
        File n = nextOf(saver ? Bg.saverFile(c.getApplicationContext(), true) : Bg.videoFile(c.getApplicationContext()));
        n.delete();
        new File(n.getPath() + ".dl").delete();
    }

    private static final java.util.concurrent.atomic.AtomicBoolean[] BUSY = {new java.util.concurrent.atomic.AtomicBoolean(), new java.util.concurrent.atomic.AtomicBoolean()};

    /**
     * Онлайн-видеофон: ролики идут один за другим. Пока играет текущий, следующий скачивается заранее; когда текущий закончился,
     * он подменяет собой файл фона (VideoBg сам просит об этом в конце файла). Пока следующий не скачан, текущий крутится по кругу.
     */
    static final class Playlist {
        private final Context app;
        private final boolean saver;

        Playlist(Context c, boolean saver) { app = c.getApplicationContext(); this.saver = saver; }

        private File cur() { return saver ? Bg.saverFile(app, true) : Bg.videoFile(app); }

        boolean ready() { return nextOf(cur()).length() > 0; }

        /** Через сколько менять ролик, не дожидаясь его конца, мкс; 0 — только по окончании. */
        long cutUs() {
            Prefs p = new Prefs(app);
            if (saver) p = p.forSaver();
            return p.wpProvider().isEmpty() ? 0 : p.videoCut() * 1000000L;      // видео из папки меняется только по окончании
        }

        /** Следующее видео становится текущим. */
        boolean install() {
            File c = cur(), n = nextOf(c);
            if (n.length() <= 0) return false;
            c.delete();
            return n.renameTo(c);
        }

        /** Если следующего ещё нет и оно не скачивается — начинает скачивать в фоне. */
        void prefetch() {
            final java.util.concurrent.atomic.AtomicBoolean busy = BUSY[saver ? 1 : 0];
            if (ready() || !busy.compareAndSet(false, true)) return;
            Thread t = new Thread(() -> {
                try {
                    Prefs p = new Prefs(app);
                    if (saver) p = p.forSaver();
                    if (is(p.wpProvider())) fetchInto(app, p, nextOf(cur()));
                    else if (p.videoEnds()) Bg.wpNext(app, p, nextOf(cur()));       // следующее видео из папки копируется заранее
                } catch (Throwable ignored) {
                } finally {
                    busy.set(false);
                }
            }, "AerialNext");
            t.setPriority(Thread.MIN_PRIORITY);
            t.start();
        }
    }
    interface Progress { void percent(int p); }

    private static final long RESERVE = 64L << 20;          // столько свободной памяти должно остаться после загрузки
    private static volatile String why = "";

    /** Причина последней неудачной загрузки (на языке интерфейса) или пустая строка. */
    static String failText() {
        String w = why;
        return w.isEmpty() ? L.t("Не удалось скачать видео. Проверьте интернет") : w;
    }

    /**
     * Скачивает видео во временный файл рядом с целевым и подменяет им целевой: пока идёт загрузка, прежний фон остаётся
     * (если места не хватает на двоих — прежний удаляется заранее). Оборванную загрузку продолжает с того же места. Вызывать в фоне.
     */
    static boolean download(String url, File dst, Progress pg) {
        if (track) { pct = 0; ping(); }
        try { return download0(url, dst, pg); }
        finally { if (track) { pct = -1; ping(); } }
    }

    private static boolean download0(String url, File dst, Progress pg) {
        final int my = GEN.get();
        why = "";
        File tmp = new File(dst.getPath() + ".dl");
        tmp.delete();
        long total = 0, len = -1;
        int last = -1;
        boolean done = false;
        String err = "";
        for (int attempt = 0; attempt < 6 && !done; attempt++) {
            HttpURLConnection h = null;
            try {
                if (attempt > 0) Thread.sleep(1500);
                if (GEN.get() != my) { tmp.delete(); return false; }
                h = (HttpURLConnection) new URL(url).openConnection();
                synchronized (LIVE) { LIVE.add(h); }
                if (h instanceof javax.net.ssl.HttpsURLConnection && h.getURL().getHost().endsWith(".apple.com"))
                    ((javax.net.ssl.HttpsURLConnection) h).setSSLSocketFactory(appleFactory());
                h.setConnectTimeout(20000);
                h.setReadTimeout(30000);
                h.setRequestProperty("User-Agent", AGENT);
                if (total > 0) h.setRequestProperty("Range", "bytes=" + total + "-");
                int code = h.getResponseCode();
                if (code / 100 != 2) { why = L.t("Сервер не отдал видео, код ответа:") + " " + code; return false; }
                boolean resume = total > 0 && code == 206;
                if (!resume) {
                    total = 0;                                    // сервер отдаёт файл сначала
                    len = h.getContentLengthLong();
                    if (len > MAX_BYTES) { why = L.t("Файл слишком большой для загрузки"); tmp.delete(); return false; }
                    File dir = dst.getParentFile();
                    if (len > 0 && dir != null) {
                        long free = dir.getUsableSpace(), need = len + RESERVE;
                        if (free < need) {
                            if (free + dst.length() >= need) dst.delete();      // прежний фон освобождает место
                            else { why = L.t("Недостаточно места в памяти, нужно ещё МБ:") + " " + ((need - free - dst.length()) / (1 << 20) + 1); tmp.delete(); return false; }
                        }
                    }
                }
                try (InputStream in = h.getInputStream(); FileOutputStream out = new FileOutputStream(tmp, resume)) {
                    byte[] buf = new byte[1 << 16];
                    int n;
                    while ((n = in.read(buf)) != -1) {
                        if (GEN.get() != my) { tmp.delete(); return false; }
                        out.write(buf, 0, n);
                        total += n;
                        if (total > MAX_BYTES) { why = L.t("Файл слишком большой для загрузки"); tmp.delete(); return false; }
                        if ((pg != null || track) && len > 0) {
                            int p = (int) (total * 100 / len);
                            if (p != last) { last = p; if (pg != null) pg.percent(p); if (track) { pct = p; ping(); } }
                        }
                    }
                }
                if (len > 0 && total < len) { err = "EOF"; continue; }       // сервер закрыл соединение раньше времени
                done = true;
            } catch (InterruptedException ie) {
                tmp.delete();
                return false;
            } catch (Throwable t) {
                if (GEN.get() != my) { tmp.delete(); return false; }       // оборвали отменой, это не ошибка соединения
                err = t.getClass().getSimpleName();                      // для сбоя соединения: SSLHandshakeException, UnknownHostException, SocketTimeoutException…
            } finally {
                if (h != null) { synchronized (LIVE) { LIVE.remove(h); } h.disconnect(); }
            }
        }
        if (!done) { tmp.delete(); why = L.t("Ошибка соединения:") + " " + err; return false; }
        if (total < (256 << 10)) { tmp.delete(); why = L.t("Скачанный файл не похож на видео"); return false; }
        dst.delete();
        if (tmp.renameTo(dst)) return true;
        tmp.delete();
        return false;
    }
}