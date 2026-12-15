package com.simpletvlauncher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.net.Uri;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/** Свои значки приложений: уменьшенные копии выбранных картинок в памяти лаунчера, отдельно квадрат 1:1 и баннер 16:9. */
final class AppIcons {
    private AppIcons() {}

    static final String[] TYPES = {"image/png", "image/jpeg", "image/webp"};
    static volatile int version;        // растёт при любой замене: рабочий стол по нему перечитывает список

    static File file(Context c, String pkg, boolean wide) {
        return new File(c.getFilesDir(), (wide ? "ic_b_" : "ic_s_") + pkg + ".png");
    }

    /** Имя файла значка; по нему же проверяются записи резервной копии (без путей). */
    static boolean isName(String n) { return n.matches("ic_[sb]_[\\w.]+\\.png"); }

    static Bitmap load(Context c, String pkg, boolean wide) {
        File f = file(c, pkg, wide);
        if (!f.exists()) return null;
        Bitmap b = BitmapFactory.decodeFile(f.getPath());
        if (b != null) b.setDensity(Bitmap.DENSITY_NONE);
        return b;
    }

    /**
     * Картинка обрезается по центру до нужных пропорций и уменьшается. Вызывать в фоне.
     * Сохраняется в WebP (в несколько раз меньше PNG, прозрачность остаётся). Имя файла по-прежнему «.png»: формат читается по
     * содержимому, а прежние значки и резервные копии продолжают работать без переименования.
     */
    @SuppressWarnings("deprecation")       // CompressFormat.WEBP есть на всех поддерживаемых версиях, замена появилась только в Android 11
    static boolean set(Context c, String pkg, boolean wide, Uri uri) {
        File dst = file(c, pkg, wide), tmp = new File(c.getFilesDir(), "ic.tmp");
        int tw = wide ? 480 : 384, th = wide ? 270 : 384;
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            try (InputStream in = c.getContentResolver().openInputStream(uri)) { BitmapFactory.decodeStream(in, null, o); }
            if (!java.util.Arrays.asList(TYPES).contains(o.outMimeType)) return false;
            int sample = 1;
            while (o.outWidth / (sample * 2) >= tw && o.outHeight / (sample * 2) >= th) sample *= 2;
            o = new BitmapFactory.Options();
            o.inSampleSize = sample;
            Bitmap src;
            try (InputStream in = c.getContentResolver().openInputStream(uri)) { src = BitmapFactory.decodeStream(in, null, o); }
            if (src == null) return false;
            float sc = Math.max(tw / (float) src.getWidth(), th / (float) src.getHeight());
            float k = Math.min(1f, 1f / sc);        // маленькую картинку не растягиваем: хватит нужных пропорций
            int w = Math.max(1, Math.round(tw * k)), h = Math.max(1, Math.round(th * k));
            Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            float dw = src.getWidth() * sc * k, dh = src.getHeight() * sc * k;
            new Canvas(out).drawBitmap(src, null, new RectF((w - dw) / 2, (h - dh) / 2, (w + dw) / 2, (h + dh) / 2), new Paint(Paint.FILTER_BITMAP_FLAG));
            try (FileOutputStream f = new FileOutputStream(tmp)) { out.compress(Bitmap.CompressFormat.WEBP, 90, f); }
            dst.delete();
            boolean ok = tmp.renameTo(dst);
            version++;
            return ok;
        } catch (Throwable t) {
            tmp.delete();
            return false;
        }
    }

    static void reset(Context c, String pkg, boolean wide) {
        file(c, pkg, wide).delete();
        version++;
    }

    /** Все файлы значков (вместе с недописанными копиями «.new»). */
    static File[] all(Context c) {
        File[] r = c.getFilesDir().listFiles((d, n) -> n.startsWith("ic_"));
        return r == null ? new File[0] : r;
    }
}
