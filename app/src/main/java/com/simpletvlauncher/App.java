package com.simpletvlauncher;

import android.app.Application;

/** Определяет язык интерфейса до создания любого экрана. */
public class App extends Application {
    @Override public void onCreate() {
        super.onCreate();
        if (android.os.Build.VERSION.SDK_INT < 24) Certs.install();       // на Android 6 нет новых корневых сертификатов, а ими подписаны серверы погоды
        L.init(this);
        // автоматическая проверка обновлений (если включена): при запуске лаунчера и при каждом выходе устройства из сна
        Update.soon(this, true);
        registerReceiver(new android.content.BroadcastReceiver() {
            @Override public void onReceive(android.content.Context c, android.content.Intent i) { Update.soon(c, true); }
        }, new android.content.IntentFilter(android.content.Intent.ACTION_SCREEN_ON));
    }
}
