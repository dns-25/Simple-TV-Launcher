package com.simpletvlauncher;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.media.tv.TvContract;
import android.media.tv.TvInputManager;
import android.media.tv.TvView;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Свой экран входа: запасной способ для телевизоров, где ни один вызов системы не переключает на HDMI. Картинку входа
 * показывает системный TvView прямо внутри лаунчера. «Назад» и «Домой» возвращают на рабочий стол, остальные кнопки
 * уходят в источник (HDMI-CEC).
 */
public class HdmiActivity extends Activity {
    private static final String EXTRA_ID = "input";
    private TvView tv;
    private TextView note;
    private String inputId;

    static boolean show(Context c, String id, int flags) {
        try {
            c.startActivity(new Intent(c, HdmiActivity.class).putExtra(EXTRA_ID, id).addFlags(flags));
            return true;
        } catch (Throwable ignored) { return false; }
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        try {
            FrameLayout root = new FrameLayout(this);
            root.setBackgroundColor(0xFF000000);
            tv = new TvView(this);
            tv.setFocusable(true);
            root.addView(tv, new FrameLayout.LayoutParams(-1, -1));
            note = new TextView(this);
            note.setText(L.t("Нет сигнала"));
            note.setTextColor(0xCCFFFFFF);
            note.setTextSize(24);
            note.setVisibility(View.GONE);
            root.addView(note, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
            setContentView(root);
            tv.requestFocus();
            tv.setCallback(new TvView.TvInputCallback() {
                @Override public void onConnectionFailed(String id) { fail(); }
                @Override public void onDisconnected(String id) { fail(); }
                @Override public void onVideoAvailable(String id) { note.setVisibility(View.GONE); }
                @Override public void onVideoUnavailable(String id, int reason) {
                    boolean wait = reason == TvInputManager.VIDEO_UNAVAILABLE_REASON_TUNING
                            || reason == TvInputManager.VIDEO_UNAVAILABLE_REASON_BUFFERING;
                    note.setVisibility(wait ? View.GONE : View.VISIBLE);
                }
            });
            inputId = getIntent().getStringExtra(EXTRA_ID);
        } catch (Throwable e) { fail(); }
    }

    private void fail() {
        if (isFinishing()) return;
        Toast.makeText(this, L.t("Не удалось переключить источник"), Toast.LENGTH_SHORT).show();
        finish();
    }

    /** Другой вход выбран, пока экран уже открыт. */
    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        inputId = i.getStringExtra(EXTRA_ID);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (tv == null || inputId == null) return;
        try {
            Uri uri = TvContract.buildChannelUriForPassthroughInput(inputId);
            tv.tune(inputId, uri);
        } catch (Throwable e) { fail(); }
    }

    @Override
    protected void onStop() {
        // аппаратный вход освобождается сразу: его может занять системное приложение
        try { if (tv != null) tv.reset(); } catch (Throwable ignored) {}
        super.onStop();
        finish();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            if (e.getAction() == KeyEvent.ACTION_UP) finish();
            return true;
        }
        return super.dispatchKeyEvent(e);
    }
}
