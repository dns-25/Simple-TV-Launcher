package com.simpletvlauncher;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;

/** QR-код «Поддержать автора»: 33×33 клетки и 4 клетки поля вокруг, в центре значок сервиса. Рисуется кодом — так меньше, чем картинкой. */
final class DonateQr extends Drawable {
    /** Строки матрицы, младший бит — левая клетка. */
    private static final long[] ROWS = {
            0x1FCAC0A7FL, 0x105837941L, 0x17485475DL, 0x175246E5DL, 0x175E44A5DL, 0x10486B841L,
            0x1FD55557FL, 0x10A9000L, 0xC0B6D86EL, 0x1EC9BE611L, 0x1BCF41FEBL, 0x129EB5B3BL,
            0x1B9F187EFL, 0xAAB27C0EL, 0xC381170L, 0x4EE026B2L, 0x76E026D5L, 0x1B490328EL,
            0x5A302642L, 0x192D5ED35L, 0x63C795C3L, 0x127F075BBL, 0x1CCDE1548L, 0x10295231AL,
            0x3F4C1BFDL, 0xB129CF00L, 0x15AEE07FL, 0x171953141L, 0x15FC5EE5DL, 0x1A8C9DD5DL,
            0x4D72B55DL, 0x13D979F41L, 0x76BA367FL
    };
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

    @Override public void draw(Canvas c) {
        c.save();
        c.translate(getBounds().left, getBounds().top);
        c.scale(getBounds().width() / 41f, getBounds().height() / 41f);
        p.setColor(0xFFFFFFFF);
        c.drawRect(0, 0, 41, 41, p);
        p.setColor(0xFF000000);
        p.setAntiAlias(false);
        for (int y = 0; y < ROWS.length; y++)
            for (int x = 0; x < ROWS.length; x++)
                if ((ROWS[y] >> x & 1) != 0) c.drawRect(x + 4, y + 4, x + 5, y + 5, p);
        p.setAntiAlias(true);
        p.setColor(0xFFFFFFFF);
        c.drawRect(17.33f, 17.37f, 23.63f, 23.57f, p);
        p.setColor(0xFF000000);
        c.drawCircle(20.42f, 20.44f, 3.04f, p);
        Path mark = new Path();
        mark.moveTo(18.5f, 20.91f);
        mark.lineTo(19.73f, 19.73f);
        mark.cubicTo(19.98f, 19.48f, 20.2f, 19.38f, 20.46f, 19.38f);
        mark.cubicTo(20.7f, 19.38f, 20.9f, 19.49f, 21.06f, 19.62f);
        mark.lineTo(19.15f, 21.41f);
        mark.cubicTo(18.95f, 21.62f, 18.68f, 21.68f, 18.49f, 21.5f);
        mark.cubicTo(18.31f, 21.34f, 18.32f, 21.09f, 18.5f, 20.91f);
        mark.close();
        mark.moveTo(19.86f, 21.24f);
        mark.lineTo(21.71f, 19.4f);
        mark.cubicTo(21.92f, 19.2f, 22.22f, 19.19f, 22.4f, 19.39f);
        mark.cubicTo(22.58f, 19.56f, 22.55f, 19.84f, 22.36f, 20.01f);
        mark.lineTo(21.2f, 21.14f);
        mark.cubicTo(20.98f, 21.38f, 20.78f, 21.51f, 20.5f, 21.51f);
        mark.cubicTo(20.25f, 21.51f, 20.02f, 21.4f, 19.86f, 21.24f);
        mark.close();
        p.setColor(0xFFFFFFFF);
        c.drawPath(mark, p);
        c.restore();
    }

    @Override public void setAlpha(int alpha) {}
    @Override public void setColorFilter(ColorFilter filter) {}
    @Override public int getOpacity() { return PixelFormat.OPAQUE; }
}