package com.simpletvlauncher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.view.Surface;
import android.view.TextureView;

import java.io.File;
import java.nio.ByteBuffer;

/**
 * Беззвучное видео на фоне (mp4), обрезка по центру. Зацикливание — декодер не пересоздаётся: в конце файла он
 * сбрасывается (flush), экстрактор перематывается на начало, а метки времени продолжают расти.
 * При уходе из лаунчера видео ставится на паузу (декодер остаётся), поэтому возврат мгновенный.
 * Но на слабых устройствах система может забрать декодер у скрытого лаунчера (например, для YouTube) — тогда он создаётся заново.
 */
public class VideoBg extends TextureView implements TextureView.SurfaceTextureListener {
    private static final long[] RETRY_MS = {150, 700, 1500, 3000, 6000};    // паузы между попытками: чужой декодер освобождается не сразу

    private File file;
    private int vw, vh;
    private boolean wantPlay, paused;
    private Worker worker;
    private int fails;      // сколько раз подряд декодер сорвался, так ничего толком и не показав

    private final Runnable retry = new Runnable() {
        @Override public void run() { if (wantPlay && !paused && worker == null && isAvailable()) startWorker(); }
    };

    public VideoBg(Context c) {
        super(c);
        setSurfaceTextureListener(this);
        setFocusable(false);
    }

    public void setSource(File f) {
        if (file != null && f != null && file.equals(f) && file.lastModified() == lastMod) return;
        boolean was = worker != null;
        killWorker();
        file = f;
        lastMod = f == null ? 0 : f.lastModified();
        vw = vh = 0;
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
        android.view.ViewGroup parent = getParent() instanceof android.view.ViewGroup ? (android.view.ViewGroup) getParent() : null;
        Bitmap snap = null;
        if (UI.anim != Prefs.ANIM_NONE && parent != null && worker != null && !paused && isShown() && isAvailable() && getWidth() > 0 && getHeight() > 0) {
            try { snap = getBitmap(getWidth() / 2, getHeight() / 2); } catch (Throwable ignored) {}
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
        wantPlay = true;
        paused = false;
        fails = 0;
        removeCallbacks(retry);
        if (worker != null && worker.isAlive()) worker.paused = false;     // если декодер забрали во время паузы, поток это заметит и сообщит
        else if (isAvailable()) startWorker();
    }

    /** Кадр с идущего видео в уменьшенном размере или null, если видео сейчас не показывается. */
    public Bitmap still(int w, int h) {
        Worker wk = worker;
        if (wk == null || wk.paused || !isAvailable()) return null;
        return getBitmap(w, h);
    }

    /** Пауза без освобождения декодера. */
    public void pause() {
        paused = true;
        removeCallbacks(retry);
        if (worker != null) worker.paused = true;
    }

    public void stop() {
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
        if (!wantPlay || paused || fails >= RETRY_MS.length) return;       // на паузе запустим при возврате; нечитаемый файл не мучаем
        removeCallbacks(retry);
        postDelayed(retry, RETRY_MS[fails++]);
    }

    private void startWorker() {
        killWorker();
        SurfaceTexture st = getSurfaceTexture();
        if (file == null || !file.exists() || st == null) return;
        worker = new Worker(file, new Surface(st));
        worker.start();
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
        Matrix m = new Matrix();
        m.setScale(Math.max(1f, ra / va), Math.max(1f, va / ra), w / 2f, h / 2f);
        setTransform(m);
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        fit();
    }

    @Override public void onSurfaceTextureAvailable(SurfaceTexture st, int w, int h) { if (wantPlay) startWorker(); }
    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int h) { fit(); }
    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture st) { killWorker(); return true; }
    @Override public void onSurfaceTextureUpdated(SurfaceTexture st) {
        Runnable r = firstFrame;
        firstFrame = null;
        if (r != null) r.run();
    }

    Runnable firstFrame;        // один раз, когда на экране появился первый кадр

    private final class Worker extends Thread {
        volatile boolean running = true, paused;
        volatile int frames;        // сколько кадров показано
        private final File f;
        private final Surface surface;

        Worker(File f, Surface s) { super("VideoBg"); this.f = f; this.surface = s; setPriority(Thread.NORM_PRIORITY + 1); }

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
                final int w = fmt.getInteger(MediaFormat.KEY_WIDTH), h = fmt.getInteger(MediaFormat.KEY_HEIGHT);
                int rot = fmt.containsKey("rotation-degrees") ? fmt.getInteger("rotation-degrees") : 0;
                final boolean sw = rot == 90 || rot == 270;
                post(new Runnable() { @Override public void run() { vw = sw ? h : w; vh = sw ? w : h; fit(); } });

                codec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME));
                codec.configure(fmt, surface, null, 0);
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

                while (running) {
                    if (paused) {
                        wasPaused = true;
                        try { Thread.sleep(40); } catch (InterruptedException e) { if (!running) break; }
                        continue;
                    }
                    if (wasPaused) { baseNs = -1; wasPaused = false; lastOut = System.nanoTime(); }

                    // вход: до конца файла, затем метка конца потока
                    int in = ended ? -1 : codec.dequeueInputBuffer(0);
                    if (in >= 0) {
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
                    if (out >= 0) {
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
                        lastOut = System.nanoTime();
                    }

                    // Конец прохода: декодер сбрасывается и начинает файл как новый. Раньше его только перематывали без сброса,
                    // и на части телевизоров через несколько кругов картинка заедала на первых кадрах или рассыпалась.
                    // На экране всё это время остаётся последний кадр.
                    if (loop) {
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
                try { surface.release(); } catch (Throwable ignored) {}
                if (running) post(new Runnable() { @Override public void run() { workerDied(Worker.this); } });
            }
        }
    }
}
