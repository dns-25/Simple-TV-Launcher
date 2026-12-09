package com.simpletvlauncher;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

/**
 * Невидимая «кнопка» для других программ (TvQuickActions, Tasker и т. п.): включить заставку лаунчера сразу, не дожидаясь таймера.
 * Сама ничего не рисует и не работает в фоне: открывает рабочий стол с просьбой показать заставку и тут же закрывается.
 * Заставка показывается только там, где её разрешено показывать и по таймеру (файл заставки задан); «Домой» или любая клавиша её убирают.
 */
public final class SaverNowActivity extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        try {
            startActivity(new Intent(this, MainActivity.class).putExtra(MainActivity.EXTRA_SAVER_NOW, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP));
        } catch (RuntimeException ignored) {}
        finish();
        overridePendingTransition(0, 0);
    }
}
