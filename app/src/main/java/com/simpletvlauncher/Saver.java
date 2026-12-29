package com.simpletvlauncher;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Заставка поверх экрана и выключение телевизора после простоя. Время считается от последнего нажатия и только
 * пока на экране сам рабочий стол: поверх других приложений ничего не включается. Из настроек она же показывается для проверки.
 */
final class Saver {
    private static final int FADE_IN = 900, FADE_OUT = 450, DIM_MS = 1500;
    /** Сколько ждать первый кадр видео: затем фон освобождает декодер, а ещё позже заставка показывается как есть. */
    private static final int FREE_DECODER_MS = 2500, GIVE_UP_MS = 7000;

    private final Activity a;
    private final FrameLayout root;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Prefs p, wp;
    FrameLayout view;       // не null — заставка запущена (готовится или уже на экране)
    FrameLayout covering;   // не null — она закрыла экран целиком, под ней ничего не рисуется
    private VideoBg video;
    private ImageView veil; // прямой вывод: первый кадр ролика над видео, пока оно запускается
    private ImageView image;
    private Face face;
    private boolean appeared;
    private boolean faded;  // прямой вывод: кадр-завеса проявился полностью
    private long shownAt;   // прямой вывод: когда видео заставки показало первый кадр; 0 — ещё нет
    private int swallow;    // клавиша, убравшая заставку: её отпускание тоже никуда не идёт
    private final Runnable show = this::show;
    private final Runnable off = this::powerOff;
    private View dim;       // чёрная завеса, которой заставка гаснет перед выключением ТВ
    private final Runnable rotate = this::rotate;
    private final Runnable appear = this::appear;
    private final Runnable freeDecoder;

    /** Экран под заставкой; у проверки из настроек всё это пустое, а таймеры не заводятся. */
    interface Host {
        void starting();        // заставка начала проявляться
        void covered();         // экран закрыт полностью: фоновое видео больше не нужно
        void restore();         // заставка уходит
        boolean blocked();      // сейчас показывать нельзя
        void closeMenus();      // заставка вот-вот появится: открытые меню и окна закрываются
        void hold();            // заставке нужен декодер: фоновое видео замирает на кадре
    }

    private final Host host;
    private final boolean preview;

    Saver(Activity a, FrameLayout root, Host host, boolean preview) {
        this.a = a;
        this.root = root;
        this.host = host;
        this.preview = preview;
        freeDecoder = host::covered;
        p = new Prefs(a);
        wp = p.forSaver();
    }

    static boolean hasFile(Context c, Prefs p) { return Bg.saverFile(c, p.saverType() == 2).exists(); }

    /** Отсчёт заново. */
    void arm() {
        if (preview) return;
        cancel();
        long sv = hasFile(a, p) ? p.saverSec() : 0, end = p.offSec();
        if (view == null && sv > 0) h.postDelayed(show, sv * 1000);
        if (end > 0) h.postDelayed(off, end * 1000);
        // иначе системный сон или системная заставка опередят наши
        if (sv > 0 || end > 0) a.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else a.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private void cancel() {
        h.removeCallbacks(show);
        h.removeCallbacks(off);
        undim();
    }

    private void undim() {
        View d = dim;
        dim = null;
        if (d == null) return;
        d.animate().cancel();
        if (d.getParent() instanceof ViewGroup) ((ViewGroup) d.getParent()).removeView(d);
    }

    /** Заставка плавно гаснет до чёрного, и только потом экран выключается: резкое выключение пугало. */
    private void powerOff() {
        final FrameLayout v = view;
        if (v == null || !appeared || dim != null) { HomeKeyService.lock(); return; }
        final View d = new View(a);
        d.setBackgroundColor(0xFF000000);
        d.setAlpha(0f);
        v.addView(d, new FrameLayout.LayoutParams(-1, -1));
        dim = d;
        if (video != null) video.pause();
        d.animate().alpha(1f).setDuration(DIM_MS).withEndAction(() -> {
            if (dim != d) return;           // нажали клавишу: выключение отменено
            HomeKeyService.lock();
            h.postDelayed(() -> { if (dim == d) undim(); }, 800);   // к пробуждению заставка снова обычная
        });
    }

    /** Экран ушёл или закрыт окном. */
    void stop() {
        cancel();
        hide(false);
    }

    /** Сначала всё готовится невидимым, и только с картинкой или первым кадром видео заставка плавно проявляется. */
    void show() {
        boolean isVideo = p.saverType() == 2;
        File f = Bg.saverFile(a, isVideo);
        if (view != null || !f.exists()) return;
        if (host.blocked()) { h.postDelayed(show, 5000); return; }
        host.closeMenus();
        appeared = false;
        faded = false;
        shownAt = 0;
        view = new FrameLayout(a);
        view.setBackgroundColor(0xFF000000);
        final boolean direct = isVideo && p.videoDirect();
        view.setAlpha(direct ? 0f : 0.004f);          // при нуле видео не отрисовывается и первый кадр не приходит
        if (direct) {
            // прямой вывод не умеет проявляться вместе со всей заставкой: плавно проявляется первый кадр ролика,
            // а под ним тем временем уже запускается видео
            view.addView(veil = new ImageView(a));
            veil.setScaleType(ImageView.ScaleType.CENTER_CROP);
        } else if (isVideo) {
            host.hold();
            video = new VideoBg(a);
            video.setPlaylist(wp.videoQueue() ? new AerialCatalog.Playlist(a, true) : null);
            video.firstFrame = () -> h.post(appear);
            view.addView(video);
            video.setSource(f);
            video.play();
            h.postDelayed(freeDecoder, FREE_DECODER_MS);
            h.postDelayed(appear, GIVE_UP_MS);
        } else {
            image = new ImageView(a);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            view.addView(image);
            load();
        }
        View shade = new View(a);               // постоянное затемнение 30 %: с ним белые надписи читаются на любой картинке
        shade.setBackgroundColor(0x4D000000);
        view.addView(shade, new FrameLayout.LayoutParams(-1, -1));
        view.addView(face = new Face(a, p), new FrameLayout.LayoutParams(-1, -1));
        root.addView(view, new FrameLayout.LayoutParams(-1, -1));
        if (direct) {
            startDirect(f);
            final FrameLayout v = view;
            new Thread(() -> {
                final Bitmap first = VideoBg.poster(f);
                h.post(() -> {
                    if (view != v) return;
                    veil.setImageBitmap(first);
                    v.animate().alpha(1f).setDuration(first == null ? FADE_OUT : FADE_IN).withEndAction(() -> {
                        if (view != v) return;
                        covering = v;
                        faded = true;
                        if (video != null) video.setTranslationX(0);       // под непрозрачной завесой
                        root.invalidate();
                        if (shownAt > 0) appear();
                    });
                });
            }).start();
        }
    }

    /**
     * Видео прямого вывода запускается сразу, под кадром-завесой: пока та проявляется, оно успевает дойти до экрана,
     * и неподвижная картинка не висит лишнюю секунду.
     */
    private void startDirect(File f) {
        host.covered();             // сначала освобождается декодер фона
        video = new VideoBg(a);
        video.overlay();
        video.setPlaylist(wp.videoQueue() ? new AerialCatalog.Playlist(a, true) : null);
        video.firstFrame = () -> h.post(() -> {
            shownAt = android.os.SystemClock.uptimeMillis();
            if (faded) appear();
        });
        video.setTranslationX(root.getWidth());      // пока завеса не проявилась, поверхность за краем: она видна сквозь любую прозрачность
        view.addView(video, 0);
        video.setSource(f);
        video.play();
        h.postDelayed(appear, GIVE_UP_MS);
    }

    private void appear() {
        final FrameLayout v = view;
        if (v == null || appeared) return;
        appeared = true;
        h.removeCallbacks(appear);
        h.removeCallbacks(freeDecoder);
        host.starting();
        if (veil != null) {                 // прямой вывод: растворяется только завеса
            long ran = shownAt == 0 ? 0 : android.os.SystemClock.uptimeMillis() - shownAt;     // сколько видео уже идёт под завесой
            veil.animate().alpha(0f).setStartDelay(Math.max(0, VideoBg.DIRECT_LAG_MS - ran)).setDuration(200);
        } else v.animate().alpha(1f).setDuration(FADE_IN).withEndAction(() -> {
            if (view != v) return;
            covering = v;
            host.covered();
            root.invalidate();
        });
        face.begin();           // минута до смены места отсчитывается с появления заставки
        // картинка, с которой заставка открылась, стоит полный интервал: смена сразу после появления выглядела мельканием
        if ((image != null || video != null) && wp.wpTimed()) h.postDelayed(rotate, wp.wpIntervalMs());
    }

    /** Картинка читается в фоне. Первая проявляет всю заставку, следующие сменяют друг друга плавно. */
    private void load() {
        final ImageView to = image;
        final File f = Bg.saverFile(a, false);
        new Thread(() -> {
            Bitmap b = null;
            try { b = Bg.build(f, 0); } catch (Throwable ignored) {}
            final Bitmap res = b;
            h.post(() -> {
                if (to != image) return;
                if (res != null) {
                    boolean next = to.getDrawable() != null;
                    to.setImageBitmap(res);
                    if (next) {
                        to.setAlpha(0.2f);
                        to.animate().alpha(1f).setDuration(FADE_IN);
                    }
                }
                appear();
            });
        }).start();
    }

    /** Срок смены вышел, пока заставка уходит: новая картинка готовится сейчас, и в следующий раз она уже на месте. */
    private void prepareNext() {
        if (!wp.wpTimed()) return;
        long every = wp.wpIntervalMs(), left = wp.wpLast() + every - System.currentTimeMillis();
        if (left > 0 && left <= every) return;
        final android.content.Context app = a.getApplicationContext();
        Weather.IO.execute(() -> Bg.wpNext(app, wp));
    }

    // ---- автосмена картинки заставки: свои папка или тема и интервал ----
    private void schedule() {
        h.removeCallbacks(rotate);
        if ((image == null && video == null) || !wp.wpTimed()) return;
        long every = wp.wpIntervalMs(), left = wp.wpLast() + every - System.currentTimeMillis();
        h.postDelayed(rotate, left <= 0 || left > every ? 0 : left);
    }

    private void rotate() {
        final ImageView at = image;
        final VideoBg vat = video;
        Weather.IO.execute(() -> {
            final boolean changed = Bg.wpNext(a, wp);
            h.post(() -> {
                if (at != image || vat != video) return;        // заставку уже убрали
                if (changed && video != null) {          // новый файл подхватывается на ходу: ролик начинается заново
                    video.swapTo(Bg.saverFile(a, true));
                    video.play();
                } else if (changed) load();
                schedule();
            });
        });
    }

    /** true — заставка была видна и убрана. */
    boolean hide(boolean fade) {
        if (view == null) return false;
        h.removeCallbacks(rotate);
        h.removeCallbacks(appear);
        h.removeCallbacks(freeDecoder);
        undim();
        final FrameLayout old = view;
        final VideoBg v = video;
        boolean was = appeared;
        if (was && (image != null || v != null)) prepareNext();
        view = null;
        covering = null;
        video = null;
        image = null;
        face = null;
        final boolean direct = veil != null;
        veil = null;
        old.animate().cancel();
        Runnable drop = () -> {
            if (v != null) v.stop();
            root.removeView(old);
        };
        if (fade && was && !direct) {      // поверхность прямого вывода не растворяется вместе с видом
            if (v != null) v.pause();           // кадр остаётся на месте, пока растворяется
            old.animate().alpha(0f).setDuration(FADE_OUT).withEndAction(drop);
        } else drop.run();
        root.invalidate();
        host.restore();
        return was;
    }

    /** true — нажатие потрачено на то, чтобы убрать заставку. */
    boolean key(KeyEvent e) {
        int k = e.getKeyCode();
        if (e.getAction() == KeyEvent.ACTION_DOWN) {
            boolean was = hide(true);
            if (was) swallow = k;
            arm();
            return was || (swallow == k && e.getRepeatCount() > 0);
        }
        if (swallow != k) return false;
        swallow = 0;
        return true;
    }

    /** Часы, дата и погода; под буквами и значком — лёгкая тёмная дымка, чтобы они читались на светлой картинке. */
    private static final class Face extends View {
        private static final float[] SIZES = {0.65f, 0.8f, 1f, 1.2f};
        private static final int FADE = 700, SHUFFLE_MS = 60000;
        private final Prefs p;
        private final float s;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Rect box = new Rect();
        /** Плотность дымки: один проход вполсилы от прежних двух. */
        private static final int HAZE = 0x90000000;
        private Bitmap iconHaze;                    // размытый силуэт значка погоды
        private final int[] hazeAt = new int[2];
        private String hazeOf;
        private Weather.Data weather;
        private int pos;
        private final Runnable tick = new Runnable() {
            @Override public void run() {
                if (p.svOn("svWeather")) {
                    if (getContext() instanceof MainActivity) ((MainActivity) getContext()).maybeRefreshWeather();
                    Weather.IO.execute(() -> {
                        final Weather.Data d = Weather.load(p);
                        post(() -> { weather = d; invalidate(); });
                    });
                }
                invalidate();
                postDelayed(this, 60000 - System.currentTimeMillis() % 60000 + 30);
            }
        };
        private final Runnable shuffle = new Runnable() {
            @Override public void run() {
                move();
                postDelayed(this, SHUFFLE_MS);
            }
        };

        Face(Context c, Prefs p) {
            super(c);
            this.p = p;
            s = UI.scale(c);
            pos = p.svShuffle() ? (int) (Math.random() * Prefs.SV_POS_NAMES.length) : p.svPos();
        }

        void begin() {
            if (p.svShuffle()) postDelayed(shuffle, SHUFFLE_MS);
        }

        /** Блок гаснет и тут же проявляется на другом случайном месте: ход обоих затуханий выбран так, чтобы пустоты между ними не было. */
        private void move() {
            animate().alpha(0f).setDuration(FADE).setInterpolator(new android.view.animation.AccelerateInterpolator()).withEndAction(() -> {
                int n = Prefs.SV_POS_NAMES.length;
                pos = (pos + 1 + (int) (Math.random() * (n - 1))) % n;
                invalidate();
                animate().alpha(1f).setDuration(FADE).setInterpolator(new android.view.animation.DecelerateInterpolator());
            });
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            tick.run();
        }

        @Override protected void onDetachedFromWindow() {
            removeCallbacks(tick);
            removeCallbacks(shuffle);
            animate().cancel();
            super.onDetachedFromWindow();
        }

        private float width(String text, float size, Typeface face) {
            paint.setTypeface(face);
            paint.setTextSize(size);
            return paint.measureText(text);
        }

        /** Высота прописной буквы или цифры над базовой линией. */
        private float cap(String sample, float size, Typeface face) {
            paint.setTypeface(face);
            paint.setTextSize(size);
            paint.getTextBounds(sample, 0, sample.length(), box);
            return -box.top;
        }

        @Override protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            Date now = new Date();
            String time = p.svOn("svClock") ? new SimpleDateFormat(p.clock12() ? "h:mm" : "HH:mm", Locale.getDefault()).format(now) : "";
            String date = p.svOn("svDate") ? new SimpleDateFormat(L.en() ? "EEEE, MMMM d" : "EEEE, d MMMM", L.locale()).format(now).toUpperCase(L.locale()) : "";
            Weather.Pt pt = p.svOn("svWeather") && p.hasLocation() && weather != null ? weather.cur : null;
            String temp = pt == null ? "" : Weather.temp(pt.t);

            float k = SIZES[p.svSize()], f = UI.fs * k;
            float ts = 170 * s * k, ds = 32 * s * f, tt = 62 * s * f, icon = 96 * s * f, gap = 38 * s * k, side = 22 * s * k;
            // высоты по самим буквам и значку; погода стоит к дате ближе, чем дата к часам: значок и температура и так отделяют её
            float timeH = time.isEmpty() ? 0 : cap("0", ts, GlassView.LIGHT);
            float dateH = date.isEmpty() ? 0 : cap("H", ds, GlassView.MED);
            float weatherH = pt == null ? 0 : icon * 0.7f;
            int parts = (timeH > 0 ? 1 : 0) + (dateH > 0 ? 1 : 0) + (weatherH > 0 ? 1 : 0);
            if (parts == 0) return;
            float weatherGap = dateH > 0 ? 24 * s * k : gap;
            float bh = timeH + dateH + weatherH + (parts - 1) * gap - (weatherH > 0 && parts > 1 ? gap - weatherGap : 0);
            float tempW = pt == null ? 0 : width(temp, tt, GlassView.MED);
            float weatherW = pt == null ? 0 : icon + side + tempW;
            float bw = Math.max(Math.max(width(time, ts, GlassView.LIGHT), width(date, ds, GlassView.MED)), weatherW);

            // 0 центр, 1 сверху, 2 снизу, 3…6 — углы (слева сверху, справа сверху, слева снизу, справа снизу), 7 слева, 8 справа
            int col = pos < 3 ? 1 : pos == 3 || pos == 5 || pos == 7 ? 0 : 2;
            int row = pos == 0 || pos >= 7 ? 1 : pos == 1 || pos == 3 || pos == 4 ? 0 : 2;
            float x = col == 0 ? 96 * s : col == 2 ? w - 96 * s - bw : (w - bw) / 2f;
            float y = row == 0 ? 80 * s : row == 2 ? h - 80 * s - bh : (h - bh) / 2f;

            float at = y;
            if (timeH > 0) {
                float tw = width(time, ts, GlassView.LIGHT);
                text(c, time, x + (bw - tw) * col / 2f, at + timeH, 0xFFFFFFFF);
                at += timeH + gap;
            }
            if (dateH > 0) {
                float dw = width(date, ds, GlassView.MED);
                text(c, date, x + (bw - dw) * col / 2f, at + dateH, 0xE6FFFFFF);
                at += dateH + weatherGap;
            }
            if (pt != null) {
                float left = x + (bw - weatherW) * col / 2f, cy = at + weatherH / 2;
                float tempH = cap("0", tt, GlassView.MED);
                // значок сплошной, тень от него видна слабее, чем от тонких букв, поэтому она шире, чем у температуры
                iconHaze(c, pt.icon, left + icon / 2, cy, icon / 2, Math.max(UI.HAZE_RADIUS * s, icon * 0.1f));
                Icons.weather(c, pt.icon, left + icon / 2, cy, icon / 2, paint);
                paint.setShader(null);
                width(temp, tt, GlassView.MED);
                text(c, temp, left + icon + side, cy + tempH / 2, 0xFFFFFFFF);
            }
        }

        /** Такая же дымка под значком: его силуэт, размытый и закрашенный чёрным. Готовится один раз на значок и размер. */
        private void iconHaze(Canvas c, String code, float cx, float cy, float r, float blur) {
            int n = Math.round(r * 3.2f);       // с запасом вокруг значка
            String key = code + ":" + n;
            if (!key.equals(hazeOf)) {
                Bitmap shape = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888);
                shape.setDensity(Bitmap.DENSITY_NONE);
                Icons.weather(new Canvas(shape), code, n / 2f, n / 2f, r, new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG));
                Paint soft = new Paint();
                soft.setMaskFilter(new android.graphics.BlurMaskFilter(blur, android.graphics.BlurMaskFilter.Blur.NORMAL));
                iconHaze = shape.extractAlpha(soft, hazeAt);
                iconHaze.setDensity(Bitmap.DENSITY_NONE);
                shape.recycle();
                hazeOf = key;
            }
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(null);
            paint.setColor(HAZE);
            c.drawBitmap(iconHaze, Math.round(cx - n / 2f) + hazeAt[0], Math.round(cy - n / 2f) + hazeAt[1], paint);
            paint.setColor(0xFFFFFFFF);
        }

        /** Сначала только дымка (буквы почти прозрачны, плотность тени задана своим цветом), потом сами буквы поверх неё. */
        private void text(Canvas c, String str, float x, float y, int color) {
            UI.crisp(paint);        // иначе на «Т», «л», «п» полупрозрачные части букв складываются в наплывы
            // у крупных часов (тонкое начертание) дымка чуть уже относительно кегля, чем у даты и температуры
            float k = paint.getTypeface() == GlassView.LIGHT ? 0.07f : 0.09f;
            paint.setShadowLayer(Math.max(UI.HAZE_RADIUS * s, paint.getTextSize() * k), 0, 0, HAZE);
            paint.setColor(0x01FFFFFF);
            c.drawText(str, x, y, paint);
            paint.clearShadowLayer();
            paint.setColor(color);
            c.drawText(str, x, y, paint);
        }
    }
}
