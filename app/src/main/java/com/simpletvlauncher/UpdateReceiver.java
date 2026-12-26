package com.simpletvlauncher;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;

/** Перезагрузка устройства и будильник автоматической проверки обновлений. Без включённой настройки ничего не делает. */
public class UpdateReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        String action = i.getAction();
        boolean boot = Intent.ACTION_BOOT_COMPLETED.equals(action);
        if (!boot && !Update.ALARM.equals(action)) return;
        Update.soon(c, boot);
        final PendingResult pending = goAsync();        // не даём системе убить процесс, пока идёт запрос
        final boolean[] done = {false};
        final Runnable finish = () -> { if (!done[0]) { done[0] = true; pending.finish(); } };
        Update.whenIdle(finish);
        new Handler(Looper.getMainLooper()).postDelayed(finish, 9000);
    }
}