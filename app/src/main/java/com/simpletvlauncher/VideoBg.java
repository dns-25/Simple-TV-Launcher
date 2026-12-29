package com.simpletvlauncher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.widget.ImageView;
import android.view.View;
import android.view.ViewGroup;
import android.view.Gravity;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.TextureView;
import android.widget.FrameLayout;

import java.io.File;
import java.nio.ByteBuffer;

/**
 * Беззвучное видео на фоне (mp4), обрезка по центру. Зацикливание — декодер не пересоздаётся: в конце файла он
 * сбрасывается (flush), экстрактор перематывается на начало, а метки времени продолжают расти.
 * При уходе из лаунчера видео ставится на паузу (декодер остаётся), поэтому возврат мгновенный.
 * Но на слабых устройствах система может забрать декодер у скрытого лаунчера (например, для YouTube) — тогда он создаётся заново.
 *
 * Два способа вывода. Обычный — TextureView: кадры проходят через отрисовку лаунчера (насыщенность, растворение при смене).
 * «Прямой вывод» (настройка) — SurfaceView: кадры уходят на экран мимо лаунчера. Нужен телевизорам, на которых обычный
 * вывод застывает или рассыпается.
 */
public class VideoBg extends FrameLayout implements TextureView.SurfaceTextureListener, SurfaceHolder.Callback {
    private static final long[] RETRY_MS = {150, 700, 1500, 3000, 6000};    // паузы между попытками: чужой декодер освобождается не сразу

    /** Прямой вывод: на части телевизоров кадр декодера доходит до экрана на полсекунды позже уведомления —
     *  неподвижный первый кадр держится поверх это время, иначе между ним и видео мелькает чёрный экран. */
    static final long DIRECT_LAG_MS = 800;

    private File file;
    private int vw, vh;
    private boolean wantPlay, paused;
    private Worker worker;
    private long resumeUs = -1;     // с какого места продолжить ролик после заставки; -1 — с начала
    private File resumeFile;
    private long holdUntil;         // до этого времени (uptimeMillis) следующий онлайн-ролик не подставляется
    private int fails;      // сколько раз подряд декодер сорвался, так ничего толком и не показав
    private volatile AerialCatalog.Playlist list;      // онлайн-видеофон: в конце файла вместо повтора включается следующий ролик

    private final Runnable retry = new Runnable() {
        @Override public void run() { if (wantPlay && !paused && worker == null && ready()) startWorker(); }
    };

    private TextureView texture;        // обычный вывод; при прямом — null
    private SurfaceView surface;        // прямой вывод; при обычном — null
    private boolean surfaceReady;
    private ImageView cover;            // прямой вывод: первый кадр ролика, пока декодер запускается (иначе чёрный экран)
    private android.graphics.Paint look;    // насыщенность (только обычный вывод)

    public VideoBg(Context c) {
        super(c);
        setFocusable(false);
        output();
    }

    /** Онлайн-видеофон (null — обычный файл, который крутится по кругу). */
    void setPlaylist(AerialCatalog.Playlist p) { list = p; }

    /** Прямой вывод: эта поверхность лежит поверх других (заставка над видеофоном), но всё так же под окном. До показа на экране. */
    void overlay() { if (surface != null) surface.setZOrderMediaOverlay(true); }

    /** Видео уходит на экран напрямую. */
    boolean direct() { return surface != null; }

    /** Вид под выбранный в настройках способ вывода; если настройку переключили, он заменяется. */
    private void output() {
        boolean direct = new Prefs(getContext()).videoDirect();
        if (direct ? surface != null : texture != null) return;
        killWorker();
        dropGhost();
        TextureView oldTexture = texture;
        SurfaceView oldSurface = surface;
        texture = null;
        surface = null;
        surfaceReady = false;
        cover = null;
        if (oldSurface != null) oldSurface.getHolder().removeCallback(this);
        if (oldTexture != null) oldTexture.setSurfaceTextureListener(null);
        removeAllViews();
        View child;
        if (direct) {
            surface = new SurfaceView(getContext());
            surface.getHolder().addCallback(this);
            child = surface;
        } else {
            texture = new TextureView(getContext());
            texture.setSurfaceTextureListener(this);
            child = texture;
            applyLook();
        }
        child.setFocusable(false);
        addView(child, new LayoutParams(-1, -1, Gravity.CENTER));
        if (direct) {
            cover = new ImageView(getContext());
            cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
            cover.setFocusable(false);
            addView(cover, new LayoutParams(-1, -1));
            loadCover();
        }
        fit();
    }

    private static final java.util.HashMap<String, Bitmap> posters = new java.util.HashMap<>();

    private static String posterKey(File f) { return f.getAbsolutePath() + ":" + f.lastModified() + ":" + f.length(); }

    /** Первый кадр файла или null; читается долго — не из главного потока (кроме уже прочитанных). */
    static Bitmap poster(File f) {
        String key = posterKey(f);
        synchronized (posters) {
            Bitmap b = posters.get(key);
            if (b != null) return b;
        }
        Bitmap b = null;
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(f.getAbsolutePath());
            b = r.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
            if (b != null && b.getWidth() > 1280)
                b = Bitmap.createScaledBitmap(b, 1280, Math.max(1, b.getHeight() * 1280 / b.getWidth()), true);
        } catch (Throwable ignored) {
        } finally {
            try { r.release(); } catch (Throwable ignored) {}
        }
        if (b != null) synchronized (posters) {
            if (posters.size() >= 2) posters.clear();      // нужны только фон и заставка
            posters.put(key, b);
        }
        return b;
    }

    private void loadCover() {
        final File f = file;
        if (cover == null || f == null) return;
        Bitmap known;
        synchronized (posters) { known = posters.get(posterKey(f)); }
        cover.setImageBitmap(known);
        if (known != null) return;
        new Thread(() -> {
            final Bitmap b = poster(f);
            post(() -> { if (cover != null && f.equals(file)) cover.setImageBitmap(b); });
        }).start();
    }

    private void showCover() {
        if (cover == null) return;
        cover.animate().cancel();
        cover.setAlpha(1f);
        cover.setVisibility(VISIBLE);
    }

    private boolean ready() { return surface != null ? surfaceReady : texture != null && texture.isAvailable(); }

    void setLook(android.graphics.Paint p) {
        look = p;
        applyLook();
    }

    private void applyLook() {
        if (texture == null) return;
        if (look == null) texture.setLayerType(LAYER_TYPE_NONE, null);
        else texture.setLayerType(LAYER_TYPE_HARDWARE, look);
    }

    public void setSource(File f) {
        dissolving = null;
        output();
        if (file != null && f != null && file.equals(f) && file.lastModified() == lastMod) return;
        boolean was = worker != null;
        killWorker();
        resumeUs = -1;                          // другой или переписанный файл: запомненное место к нему не относится
        file = f;
        lastMod = f == null ? 0 : f.lastModified();
        vw = vh = 0;
        if (cover != null) { showCover(); loadCover(); }
        if (was && wantPlay) startWorker();
    }

    private long lastMod;

    private android.widget.ImageView ghost;
    private Runnable ghostGiveUp;

    /**
     * Смена ролика без резкого скачка: последний кадр прежнего видео остаётся поверх и плавно растворяется,
     * как только новое показало первый кадр. При выключенных анимациях — сразу.
     */
    public void swapTo(File f) {
        if (file != null && f != null && file.equals(f) && file.lastModified() == lastMod) return;
        if (surface != null && cover != null && f != null && UI.anim != Prefs.ANIM_NONE && surfaceReady && worker != null && wantPlay && !paused && isShown()) {
            dissolve(f);
            return;
        }
        android.view.ViewGroup parent = getParent() instanceof android.view.ViewGroup ? (android.view.ViewGroup) getParent() : null;
        Bitmap snap = null;
        if (UI.anim != Prefs.ANIM_NONE && parent != null && worker != null && !paused && isShown() && texture != null && texture.isAvailable() && getWidth() > 0 && getHeight() > 0) {
            try { snap = texture.getBitmap(getWidth() / 2, getHeight() / 2); } catch (Throwable ignored) {}
        }
        dropGhost();
        setSource(f);
        if (snap == null) return;
        final android.widget.ImageView g = new android.widget.ImageView(getContext());
        g.setImageBitmap(snap);
        g.setScaleType(android.widget.ImageView.ScaleType.FIT_XY);
        g.setFocusable(false);
        parent.addView(g, parent.indexOfChild(this) + 1, new android.view.ViewGroup.LayoutParams(-1, -1));
        ghost = g;
        firstFrame = () -> fadeGhost(g);
        ghostGiveUp = () -> fadeGhost(g);
        postDelayed(ghostGiveUp, 4000);        // новое видео не запустилось — кадр всё равно уходит
    }

    private String dissolving;      // прямой вывод: ролик, в кадр которого сейчас растворяется прежний
    private boolean holdFirst;      // следующий декодер постоит на первом кадре, пока тот же кадр-завеса не растворится

    /**
     * Смена ролика при прямом выводе: кадр с поверхности снять нельзя, зато завеса лежит в окне поверх неё и проявляется плавно.
     * Прежнее видео растворяется в первый кадр нового, новый ролик запускается под ним и трогается, когда завеса ушла — без скачка.
     */
    private void dissolve(final File f) {
        final String key = posterKey(f);
        if (key.equals(dissolving)) return;
        dissolving = key;
        new Thread(() -> {
            final Bitmap b = poster(f);
            post(() -> {
                if (!key.equals(dissolving) || cover == null) return;
                if (b == null) { setSource(f); return; }
                cover.animate().cancel();
                cover.setImageBitmap(b);
                cover.setAlpha(0f);
                cover.setVisibility(VISIBLE);
                cover.animate().alpha(1f).setStartDelay(0).setDuration(900).withEndAction(() -> {
                    if (!key.equals(dissolving)) return;
                    holdFirst = true;
                    setSource(f);
                });
            });
        }).start();
    }

    /** Следующий ролик не скачан, и этот начинается заново: последний кадр остаётся поверх и плавно растворяется в начало, без рывка. */
    private void loopGhost() {
        android.view.ViewGroup parent = getParent() instanceof android.view.ViewGroup ? (android.view.ViewGroup) getParent() : null;
        if (UI.anim == Prefs.ANIM_NONE || parent == null || worker == null || paused || !isShown() || texture == null || !texture.isAvailable() || getWidth() <= 0 || getHeight() <= 0) return;
        Bitmap snap = null;
        try { snap = texture.getBitmap(getWidth() / 2, getHeight() / 2); } catch (Throwable ignored) {}
        if (snap == null) return;
        dropGhost();
        final android.widget.ImageView g = new android.widget.ImageView(getContext());
        g.setImageBitmap(snap);
        g.setScaleType(android.widget.ImageView.ScaleType.FIT_XY);
        g.setFocusable(false);
        parent.addView(g, parent.indexOfChild(this) + 1, new android.view.ViewGroup.LayoutParams(-1, -1));
        ghost = g;
        ghostGiveUp = () -> fadeGhost(g);
        postDelayed(ghostGiveUp, 4000);
    }

    /** Новый круг показал первый кадр: ждавший кадр растворяется. */
    private void loopFaded() {
        final android.widget.ImageView g = ghost;
        if (g != null) postDelayed(() -> fadeGhost(g), 120);
    }

    private void fadeGhost(final android.widget.ImageView g) {
        if (g != ghost) return;
        removeCallbacks(ghostGiveUp);
        g.animate().alpha(0f).setDuration(1500).withEndAction(() -> { if (g == ghost) dropGhost(); }).start();
    }

    private void dropGhost() {
        android.widget.ImageView g = ghost;
        ghost = null;
        if (ghostGiveUp != null) removeCallbacks(ghostGiveUp);
        if (g == null) return;
        g.animate().cancel();
        if (g.getParent() instanceof android.view.ViewGroup) ((android.view.ViewGroup) g.getParent()).removeView(g);
    }

    @Override protected void onDetachedFromWindow() {
        dropGhost();
        super.onDetachedFromWindow();
    }

    public void play() {
        output();
        wantPlay = true;
        paused = false;
        fails = 0;
        removeCallbacks(retry);
        if (worker != null && worker.isAlive()) worker.paused = false;     // если декодер забрали во время паузы, поток это заметит и сообщит
        else if (ready()) startWorker();
    }

    /** Кадр с идущего видео в уменьшенном размере или null, если видео сейчас не показывается. */
    public Bitmap still(int w, int h) {
        Worker wk = worker;
        if (wk == null || wk.paused || texture == null || !texture.isAvailable()) return null;
        return texture.getBitmap(w, h);
    }

    /** Пауза без освобождения декодера. */
    public void pause() {
        paused = true;
        removeCallbacks(retry);
        if (worker != null) worker.paused = true;
    }

    /**
     * Под заставкой: декодер освобождается, но запоминается место в ролике, и после заставки он продолжается с того же кадра
     * (последний кадр всё это время остаётся на экране). Если поверхность прямого вывода за это время уничтожена,
     * ролик начинается с начала с кадром-заглушкой.
     */
    void suspend() {
        Worker w = worker;
        if (w != null && w.posUs > 0) { resumeUs = w.posUs; resumeFile = file; }
        stop();
    }

    /** Пока не прошло ms, онлайн-ролик не меняется: после заставки смена фона не должна бросаться в глаза. */
    void holdChange(long ms) { holdUntil = android.os.SystemClock.uptimeMillis() + ms; }

    private boolean changeHeld() { return android.os.SystemClock.uptimeMillis() < holdUntil; }

    public void stop() {
        dissolving = null;
        if (cover != null) cover.animate().cancel();
        dropGhost();
        wantPlay = false;
        removeCallbacks(retry);
        killWorker();
    }

    /** Поток декодера закончился сам, без нашей команды: декодер отобрала система или он сломался. */
    private void workerDied(Worker w) {
        if (worker != w) return;
        worker = null;
        if (w.frames > 30) fails = 0;       // до этого видео нормально шло — считаем попытки заново
        if (!wantPlay || paused) return;       // на паузе запустим при возврате
        if (fails >= RETRY_MS.length) { if (onDead != null) onDead.run(); return; }      // нечитаемый файл не мучаем и чёрный экран не оставляем
        removeCallbacks(retry);
        postDelayed(retry, RETRY_MS[fails++]);
    }

    private void startWorker() {
        killWorker();
        if (file == null || !file.exists() || !ready()) return;
        if (surface != null) worker = new Worker(file, surface.getHolder().getSurface(), false);
        else {
            SurfaceTexture st = texture.getSurfaceTexture();
            if (st == null) return;
            worker = new Worker(file, new Surface(st), true);
        }
        if (resumeUs > 0 && file.equals(resumeFile)) worker.skipUs = resumeUs;
        resumeUs = -1;
        if (holdFirst) { holdFirst = false; worker.holdMs = DIRECT_LAG_MS + 250; }
        worker.start();
        AerialCatalog.Playlist pl = list;
        if (pl != null) pl.prefetch();          // следующий ролик скачивается, пока идёт этот
    }

    /** Ролик закончился, и следующий уже скачан: он становится текущим, прежний плавно растворяется в новый. */
    /** Автосмена подставила новый ролик (UI-поток). */
    Runnable onInstalled;
    /** Ролик так и не пошёл (UI-поток). */
    Runnable onDead;

    private void advance(Worker w) {
        if (worker != w) return;
        AerialCatalog.Playlist pl = list;
        if (pl != null && pl.install() && file != null) {
            lastMod = -1;                       // время файла могло совпасть с прежним (секундная точность) — перечитать в любом случае
            swapTo(file);
            Runnable r = onInstalled;
            if (r != null) r.run();             // рабочий стол пересчитывает подложку меню под новый ролик
            return;
        }
        worker = null;                          // подменить не вышло — прежний ролик просто начинается заново
        if (wantPlay && !paused) startWorker();
    }

    private void killWorker() {
        Worker w = worker;
        worker = null;
        if (w != null) {
            w.running = false;
            w.interrupt();
            try { w.join(500); } catch (InterruptedException ignored) {}
        }
    }

    private void fit() {
        int w = getWidth(), h = getHeight();
        if (w == 0 || h == 0 || vw == 0 || vh == 0) return;
        float va = w / (float) h, ra = vw / (float) vh;
        float sx = Math.max(1f, ra / va), sy = Math.max(1f, va / ra);
        if (texture != null) {
            Matrix m = new Matrix();
            m.setScale(sx, sy, w / 2f, h / 2f);
            texture.setTransform(m);
        } else if (surface != null) {      // обрезка по центру: сам вид больше экрана
            final SurfaceView v = surface;
            final int cw = Math.round(w * sx), ch = Math.round(h * sy);
            post(new Runnable() {
                @Override public void run() {
                    ViewGroup.LayoutParams lp = v.getLayoutParams();
                    if (lp.width == cw && lp.height == ch) return;
                    lp.width = cw;
                    lp.height = ch;
                    v.setLayoutParams(lp);
                }
            });
        }
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        fit();
    }

    @Override public void onSurfaceTextureAvailable(SurfaceTexture st, int w, int h) { if (wantPlay) startWorker(); }
    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int h) { fit(); }
    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture st) { killWorker(); return true; }
    @Override public void onSurfaceTextureUpdated(SurfaceTexture st) { shown(); }

    @Override public void surfaceCreated(SurfaceHolder holder) {
        if (surface == null || holder != surface.getHolder()) return;
        surfaceReady = true;
        if (wantPlay) startWorker();
    }

    @Override public void surfaceChanged(SurfaceHolder holder, int format, int w, int h) {}

    @Override public void surfaceDestroyed(SurfaceHolder holder) {
        if (surface == null || holder != surface.getHolder()) return;
        surfaceReady = false;
        killWorker();
        resumeUs = -1;      // последнего кадра на новой поверхности не будет — начинаем с начала, с кадром-заглушкой
        showCover();        // при следующем появлении поверхности кадр уже на месте
    }

    private void shown() {
        final ImageView c = cover;
        if (c != null && c.getVisibility() == VISIBLE)     // кадр видео доходит до экрана чуть позже уведомления
            c.animate().alpha(0f).setStartDelay(DIRECT_LAG_MS).setDuration(200).withEndAction(() -> c.setVisibility(GONE));
        Runnable r = firstFrame;
        firstFrame = null;
        if (r != null) r.run();
    }

    Runnable firstFrame;        // один раз, когда на экране появился первый кадр

    private final class Worker extends Thread {
        volatile boolean running = true, paused, handoff, loopFade;
        volatile int frames;        // сколько кадров показано
        volatile long posUs;        // место последнего показанного кадра в файле
        long skipUs;                // кадры раньше этого места декодируются, но не показываются
        long holdMs;                // сколько постоять на первом кадре (смена ролика при прямом выводе)
        private final File f;
        private final Surface target;
        private final boolean own;          // поверхность создана нами и нами же освобождается

        Worker(File f, Surface s, boolean own) { super("VideoBg"); this.f = f; this.target = s; this.own = own; setPriority(Thread.NORM_PRIORITY + 1); }

        @Override public void run() {
            MediaExtractor ex = new MediaExtractor();
            MediaCodec codec = null;
            try {
                ex.setDataSource(f.getAbsolutePath());
                int track = -1;
                MediaFormat fmt = null;
                for (int i = 0; i < ex.getTrackCount(); i++) {
                    MediaFormat tf = ex.getTrackFormat(i);
                    String mime = tf.getString(MediaFormat.KEY_MIME);
                    if (mime != null && mime.startsWith("video/")) { track = i; fmt = tf; break; }
                }
                if (track < 0) return;
                ex.selectTrack(track);
                if (skipUs > 0) ex.seekTo(skipUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
                final int w = fmt.getInteger(MediaFormat.KEY_WIDTH), h = fmt.getInteger(MediaFormat.KEY_HEIGHT);
                int rot = fmt.containsKey("rotation-degrees") ? fmt.getInteger("rotation-degrees") : 0;
                final boolean sw = rot == 90 || rot == 270;
                post(new Runnable() { @Override public void run() { vw = sw ? h : w; vh = sw ? w : h; fit(); } });

                codec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME));
                codec.configure(fmt, target, null, 0);
                codec.start();

                long frameUs = 33333;
                if (fmt.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                    try { int fr = fmt.getInteger(MediaFormat.KEY_FRAME_RATE); if (fr > 0) frameUs = 1000000L / fr; } catch (Throwable ignored) {}
                }
                MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
                long offsetUs = 0, maxPts = 0, baseNs = -1;
                boolean wasPaused = false, ended = false;
                int fed = 0;                        // сколько кадров отдано декодеру в этом проходе по файлу
                long lastOut = System.nanoTime();
                final AerialCatalog.Playlist first = list;
                final long cutUs = first == null ? 0 : first.cutUs();      // смена онлайн-ролика по интервалу
                long startUs = -1;

                while (running) {
                    if (paused) {
                        wasPaused = true;
                        try { Thread.sleep(40); } catch (InterruptedException e) { if (!running) break; }
                        continue;
                    }
                    if (wasPaused) { baseNs = -1; wasPaused = false; lastOut = System.nanoTime(); }

                    // вход: заполняются все свободные буферы, чтобы у декодера всегда был запас кадров; в конце файла - метка конца потока.
                    // По одному буферу за кадр тяжёлое видео (10-15 Мбит/с) на слабом декодере не успевало.
                    while (!ended) {
                        int in = codec.dequeueInputBuffer(0);
                        if (in < 0) break;
                        ByteBuffer buf = codec.getInputBuffer(in);
                        int size = ex.readSampleData(buf, 0);
                        if (size >= 0) {
                            long pts = ex.getSampleTime() + offsetUs;
                            codec.queueInputBuffer(in, 0, size, pts, 0);
                            if (pts > maxPts) maxPts = pts;
                            ex.advance();
                            fed++;
                        } else {
                            if (fed == 0) return;       // в файле нет ни одного кадра
                            codec.queueInputBuffer(in, 0, 0, maxPts + frameUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            ended = true;
                        }
                    }

                    // выход: показываем кадр строго по времени
                    int out = codec.dequeueOutputBuffer(info, 5000);
                    long quiet = System.nanoTime() - lastOut;
                    boolean loop = ended && quiet > 500_000_000L;       // метка конца так и не вышла
                    if (out < 0 && !ended && quiet > 4_000_000_000L) throw new IllegalStateException("декодер замолчал");   // пересоздастся
                    if (out >= 0 && (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        loop = true;
                        if (info.size == 0) { codec.releaseOutputBuffer(out, false); out = -1; }
                    }
                    if (out >= 0 && skipUs > 0 && !loop && info.presentationTimeUs - offsetUs < skipUs) {      // догоняем место остановки
                        codec.releaseOutputBuffer(out, false);
                        lastOut = System.nanoTime();
                        out = -1;
                    }
                    if (out >= 0) {
                        skipUs = 0;
                        posUs = info.presentationTimeUs - offsetUs;
                        long now = System.nanoTime();
                        if (baseNs < 0) baseNs = now - info.presentationTimeUs * 1000L;
                        long target = baseNs + info.presentationTimeUs * 1000L;
                        long lateMs = (now - target) / 1000000L;
                        if (lateMs > 120) { baseNs = now - info.presentationTimeUs * 1000L; target = now; }
                        long waitMs = (target - now) / 1000000L;
                        if (waitMs > 1) {
                            try { Thread.sleep(waitMs - 1); } catch (InterruptedException e) { if (!running) { codec.releaseOutputBuffer(out, false); break; } }
                        }
                        codec.releaseOutputBuffer(out, true);
                        frames++;
                        if (loopFade) { loopFade = false; post(new Runnable() { @Override public void run() { if (worker == Worker.this) loopFaded(); } }); }                        // у прямого вывода нет уведомления о показанном кадре
                        if (!own && frames == 1) post(new Runnable() { @Override public void run() { if (worker == Worker.this) shown(); } });
                        if (holdMs > 0 && frames == 1) {
                            try { Thread.sleep(holdMs); } catch (InterruptedException e) { if (!running) break; }
                            baseNs = -1;
                        }
                        lastOut = System.nanoTime();
                        if (cutUs > 0) {        // интервал вышел раньше конца файла; пока следующий не скачан, играем дальше
                            if (startUs < 0) startUs = info.presentationTimeUs;
                            AerialCatalog.Playlist pl = list;
                            if (pl != null && info.presentationTimeUs - startUs >= cutUs && frames % 30 == 0) {
                                if (pl.ready() && !changeHeld()) { handoff = true; break; }
                                if (frames % 1800 == 0) pl.prefetch();
                            }
                        }
                    }

                    // Конец прохода: декодер сбрасывается и начинает файл как новый. Раньше его только перематывали без сброса,
                    // и на части телевизоров через несколько кругов картинка заедала на первых кадрах или рассыпалась.
                    // На экране всё это время остаётся последний кадр.
                    if (loop) {
                        skipUs = 0;
                        AerialCatalog.Playlist pl = list;
                        if (pl != null) {
                            if (pl.ready() && !changeHeld()) { handoff = true; break; }       // следующий ролик готов — этот заканчивается
                            pl.prefetch();                                  // ещё не скачан: пока этот идёт по кругу, пробуем снова
                            if (own) {          // начало круга — через плавное растворение последнего кадра, а не рывком
                                final java.util.concurrent.CountDownLatch snap = new java.util.concurrent.CountDownLatch(1);
                                post(new Runnable() { @Override public void run() { try { loopGhost(); } finally { snap.countDown(); } } });
                                try { snap.await(300, java.util.concurrent.TimeUnit.MILLISECONDS); } catch (InterruptedException e) { if (!running) break; }
                                loopFade = true;
                            }
                        }
                        codec.flush();
                        ex.seekTo(0, MediaExtractor.SEEK_TO_CLOSEST_SYNC);
                        offsetUs = maxPts + frameUs;
                        ended = false;
                        fed = 0;
                        lastOut = System.nanoTime();
                    }
                }
            } catch (Throwable t) {
                // декодер забрала система или файл не воспроизводится — см. workerDied
            } finally {
                // по отдельности: у отобранного декодера stop() бросает ошибку, а release() всё равно нужен, иначе поверхность останется занятой
                try { if (codec != null) codec.stop(); } catch (Throwable ignored) {}
                try { if (codec != null) codec.release(); } catch (Throwable ignored) {}
                try { ex.release(); } catch (Throwable ignored) {}
                if (own) try { target.release(); } catch (Throwable ignored) {}
                if (running && handoff) post(new Runnable() { @Override public void run() { advance(Worker.this); } });
                else if (running) post(new Runnable() { @Override public void run() { workerDied(Worker.this); } });
            }
        }
    }
}
