package com.simpletvlauncher;

import android.app.Application;

/** Определяет язык интерфейса до создания любого экрана. */
public class App extends Application {
    @Override public void onCreate() {
        super.onCreate();
        if (android.os.Build.VERSION.SDK_INT < 24) Certs.install();       // на Android 6 нет новых корневых сертификатов, а ими подписаны серверы погоды
        L.init(this);
    }
}
