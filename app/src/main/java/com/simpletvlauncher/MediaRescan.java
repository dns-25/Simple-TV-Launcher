package com.simpletvlauncher;

import android.content.Context;
import android.database.Cursor;
import android.media.MediaScannerConnection;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Принудительный пересмотр памяти системным медиасканером: на части приставок новые фото и видео не видны в MediaStore до перезагрузки.
 * Сканеру отдаются сами накопители (новые Android обходят папку целиком) и найденные обходом файлы, которых в MediaStore нет.
 */
final class MediaRescan {
    private MediaRescan() {}

    private static final int MAX_SEEN = 20000, MAX_NEW = 500, DEPTH = 6;

    /** changed вызывается (не на главном потоке), только если после пересмотра в MediaStore стало больше или меньше файлов. */
    static void run(Context c, boolean video, Runnable changed) {
        final Context app = c.getApplicationContext();
        new Thread(() -> {
            try {
                final Set<String> known = known(app, video);
                Set<File> roots = new HashSet<>();
                roots.add(Environment.getExternalStorageDirectory());
                for (File f : app.getExternalFilesDirs(null)) {        // флешки и карты памяти: корень — всё до «/Android/»
                    if (f == null) continue;
                    int at = f.getPath().indexOf("/Android/");
                    if (at > 0) roots.add(new File(f.getPath().substring(0, at)));
                }
                List<String> paths = new ArrayList<>();
                int[] seen = {0};
                for (File r : roots) {
                    paths.add(r.getPath());
                    walk(r, DEPTH, video, known, paths, seen);
                }
                final int[] left = {paths.size()};
                MediaScannerConnection.scanFile(app, paths.toArray(new String[0]), null, (path, uri) -> {
                    synchronized (left) { if (--left[0] != 0) return; }
                    if (!known(app, video).equals(known)) changed.run();
                });
            } catch (Throwable ignored) {}      // сканер прошивки недоступен — остаётся то, что уже есть в MediaStore
        }, "MediaRescan").start();
    }

    private static Set<String> known(Context c, boolean video) {
        Set<String> res = new HashSet<>();
        try (Cursor q = c.getContentResolver().query(video ? Bg.videosUri() : Bg.imagesUri(),
                new String[]{MediaStore.MediaColumns.DATA}, null, null, null)) {
            while (q != null && q.moveToNext()) if (q.getString(0) != null) res.add(q.getString(0));
        } catch (Throwable ignored) {}
        return res;
    }

    private static void walk(File dir, int depth, boolean video, Set<String> known, List<String> out, int[] seen) {
        File[] list = dir.listFiles();
        if (list == null) return;
        for (File f : list) {
            if (++seen[0] > MAX_SEEN || out.size() >= MAX_NEW) return;
            String n = f.getName().toLowerCase(Locale.ROOT);
            if (n.startsWith(".")) continue;
            if (f.isDirectory()) {
                if (depth > 0 && !n.equals("android")) walk(f, depth - 1, video, known, out, seen);
            } else if (media(n, video) && !known.contains(f.getPath())) out.add(f.getPath());
        }
    }

    private static boolean media(String n, boolean video) {
        return video ? n.matches(".*\\.(mp4|mkv|webm|mov|m4v|avi|3gp|ts)") : n.matches(".*\\.(jpg|jpeg|png|webp|heic|heif|bmp|gif)");
    }
}