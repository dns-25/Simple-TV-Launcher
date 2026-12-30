package com.simpletvlauncher;

import android.app.Dialog;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Стеклянные диалоги: меню действий и ввод текста. */
public class GlassDialog extends Dialog {
    public interface OnPick { void pick(int index); }
    public interface OnText { void text(String s); }

    private GlassDialog(Context c) {
        super(c, R.style.GlassDialog);
        Window w = getWindow();
        if (w != null && UI.anim == Prefs.ANIM_NONE) w.setWindowAnimations(0);     // без анимаций окно не выезжает и не гаснет
    }

    // Bluetooth живёт в том же Surface, что рабочий стол: без смены окон и OEM exit-перехода.
    private ViewGroup inlineHost;
    private View inlineView, previousFocus, initialFocus;
    private ViewGroup blockedView;
    private int focusMode;
    private android.content.DialogInterface.OnDismissListener inlineDismiss;
    private Backdrop backdrop;
    private Context owner;
    private View panelView;
    private boolean unseen;     // идёт новый снимок экрана: само окно и окна над ним в него не попадают

    /** Открытые окна в порядке появления. */
    private static final java.util.ArrayList<GlassDialog> OPEN = new java.util.ArrayList<>();
    static long closedAt;                       // когда закрылось последнее окно (uptime): смену обоев после него ждём не меньше секунды
    static boolean anyOpen() { return !OPEN.isEmpty(); }

    /** Закрыть все окна этого экрана, верхние первыми: перед заставкой, иначе меню осталось бы поверх неё. */
    static void closeAll(Context a) {
        java.util.ArrayList<GlassDialog> mine = new java.util.ArrayList<>(OPEN);
        for (int i = mine.size() - 1; i >= 0; i--) if (mine.get(i).owner == a) mine.get(i).dismiss();
    }

    /** Сколько окон уже лежит под новым на этом экране: чем больше слоёв, тем сильнее размытие того, что видно сквозь стекло. */
    static int layersUnder(Context a) {
        int n = 0;
        for (GlassDialog d : OPEN) if (d.owner == a && !d.unseen) n++;
        return n;
    }

    /** Фон экрана сменился: открытые поверх него окна сразу берут новые цвета. */
    static void wallpaperChanged(Context c) {
        if (!(c instanceof android.app.Activity)) return;
        java.util.ArrayList<GlassDialog> mine = new java.util.ArrayList<>();
        for (GlassDialog d : OPEN) if (d.owner == c || d.owner instanceof FolderActivity) mine.add(d);       // окна поверх папки тоже: под ней идёт тот же рабочий стол
        for (int i = 0; i < mine.size(); i++) {     // снизу вверх: верхнему окну в снимке нужно уже обновлённое нижнее
            GlassDialog d = mine.get(i);
            if (d.backdrop != null) {
                for (int j = i; j < mine.size(); j++) mine.get(j).unseen = true;
                d.backdrop.retake(d.owner instanceof android.app.Activity ? (android.app.Activity) d.owner : (android.app.Activity) c);
                for (int j = i; j < mine.size(); j++) mine.get(j).unseen = false;
            }
            repaint(d.panelView);
        }
        FolderActivity.wallpaperChanged(c);
    }

    static void repaint(View v) {
        v.invalidate();
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) repaint(g.getChildAt(i));
        }
    }

    private void bindBackdrop(View v) {
        if (v instanceof GlassView) { ((GlassView) v).backdrop = backdrop; v.invalidate(); }
        else if (v instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) v;
            for (int i = 0; i < group.getChildCount(); i++) bindBackdrop(group.getChildAt(i));
        }
    }

    /** Окно лежит слоем поверх самого экрана (см. showIn), своего системного окна у него нет. */
    boolean inline() { return inlineView != null; }

    /** Бледная подпись в строке заголовка, у правого края: например версия приложения. */
    void setTitleNote(String note) {
        if (note == null || note.isEmpty()) return;
        float s = UI.scale(getContext());
        LinearLayout panel = (LinearLayout) titleView.getParent();
        int at = panel.indexOfChild(titleView);
        ViewGroup.LayoutParams old = titleView.getLayoutParams();
        panel.removeViewAt(at);
        LinearLayout line = new LinearLayout(getContext());
        line.addView(titleView, new LinearLayout.LayoutParams(0, -1, 1f));
        TextView n = UI.text(getContext(), note, 28 * s, 0x99FFFFFF, GlassView.REG);
        n.setGravity(Gravity.CENTER_VERTICAL);
        n.setPadding(Math.round(24 * s), 0, titleView.getPaddingLeft(), 0);
        line.addView(n, new LinearLayout.LayoutParams(-2, -1));
        panel.addView(line, at, old);
    }

    /** То же, что showIn, с затемнением экрана под окном, как у обычного окна. */
    void showDimmed(android.app.Activity activity) {
        showIn(activity);
        inlineView.setBackgroundColor(0x4D000000);
    }

    void showIn(android.app.Activity activity) {
        inlineHost = (ViewGroup) activity.findViewById(android.R.id.content);
        previousFocus = activity.getCurrentFocus();
        // Пока верхний слой открыт, нижние слои вообще не участвуют в поиске фокуса.
        // Иначе removeView на мгновение выбирает VPN/плитку до восстановления previousFocus.
        // Стек LIFO: более глубокие слои уже заблокированы своими верхними соседями.
        blockedView = (ViewGroup) inlineHost.getChildAt(inlineHost.getChildCount() - 1);
        focusMode = blockedView.getDescendantFocusability();
        blockedView.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        ViewGroup content = (ViewGroup) getWindow().getDecorView().findViewById(android.R.id.content);
        View panel = content.getChildAt(0);
        ViewGroup.LayoutParams size = panel.getLayoutParams();
        content.removeView(panel);
        android.widget.FrameLayout overlay = new android.widget.FrameLayout(activity) {
            @Override protected void dispatchDraw(android.graphics.Canvas cv) {
                if (!unseen) super.dispatchDraw(cv);
            }
            @Override public boolean dispatchGenericMotionEvent(android.view.MotionEvent e) {
        return Hover.handle(getWindow(), e) || super.dispatchGenericMotionEvent(e);
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
                // Back централизован в MainActivity: оба маршрута закрывают только верхний слой.
                if (carryKey(e)) return true;
                if (ListCycle.key(list, e, listHasText)) return true;
                int key = e.getKeyCode();
                if (initialFocus instanceof EditText && initialFocus.hasFocus()
                        && (key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT)) return super.dispatchKeyEvent(e);
                if (key >= KeyEvent.KEYCODE_DPAD_UP && key <= KeyEvent.KEYCODE_DPAD_RIGHT) {
                    if (e.getAction() == KeyEvent.ACTION_DOWN) {
                        int dir = new int[]{View.FOCUS_UP, View.FOCUS_DOWN, View.FOCUS_LEFT, View.FOCUS_RIGHT}[key-KeyEvent.KEYCODE_DPAD_UP];
                        View next = android.view.FocusFinder.getInstance().findNextFocus(this, findFocus(), dir);
                        if (next != null) next.requestFocus();
                    }
                    return true;
                }
                return super.dispatchKeyEvent(e);
            }
        };
        final android.app.Activity owner = activity;
        overlay.setOnTouchListener((v, ev) -> MouseNav.outside(ev, overlay.getChildCount() > 0 ? overlay.getChildAt(0) : null, owner::dispatchKeyEvent));
        overlay.setClickable(true);
        overlay.setFocusable(true);
        overlay.setFocusableInTouchMode(true);
        overlay.addView(panel, new android.widget.FrameLayout.LayoutParams(size.width, size.height, Gravity.CENTER));
        inlineView = overlay;
        inlineHost.addView(overlay, new ViewGroup.LayoutParams(-1, -1));
        if (list != null) for (int i = 0; i < list.getChildCount(); i++)
            if (list.getChildAt(i) instanceof GlassView) {
                ((GlassView) list.getChildAt(i)).instantFocus = true;
                list.getChildAt(i).setFocusableInTouchMode(true);
            }
        overlay.requestFocus();
        if (initialFocus != null) initialFocus.requestFocus();
        else if (list != null && list.getChildCount() != 0) list.getChildAt(listHasText ? 1 : 0).requestFocus();
        overlay.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            public boolean onPreDraw() {
                overlay.getViewTreeObserver().removeOnPreDrawListener(this);
                if (list != null) for (int i = 0; i < list.getChildCount(); i++)
                    if (list.getChildAt(i) instanceof GlassView) {
                        GlassView row = (GlassView) list.getChildAt(i);
                        row.applyFocusScale(); row.instantFocus = false;
                    }
                return true;
            }
        });
    }

    @Override public void setOnDismissListener(android.content.DialogInterface.OnDismissListener listener) {
        inlineDismiss = listener;
        super.setOnDismissListener(listener);
    }
    @Override public boolean isShowing() { return inlineView != null || super.isShowing(); }
    @Override public void dismiss() {
        if (inlineView == null) { super.dismiss(); return; }
        // поле ввода живёт в окне самого экрана, а не в своём окне диалога, поэтому клавиатура сама не закрывается
        try {
            android.view.inputmethod.InputMethodManager imm = (android.view.inputmethod.InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(inlineView.getWindowToken(), 0);
        } catch (RuntimeException ignored) {}
        LiquidGlass.release(inlineHost);
        inlineHost.removeView(inlineView);
        inlineView = null;
        blockedView.setDescendantFocusability(focusMode);
        if (previousFocus != null && previousFocus.isAttachedToWindow()) previousFocus.requestFocus();
        if (inlineDismiss != null) inlineDismiss.onDismiss(this);
    }

    /** Список пунктов или кнопок окна (для циклической прокрутки); у ввода текста и PIN-кода его нет. */
    private LinearLayout list;
    private boolean listHasText;
    private TextView menuMessage, titleView;

    /** Отступ надписи от края кнопки высотой 80 (см. GlassView): с ним же начинаются заголовок и пояснения. */
    private static final int INSET = 24;

    /** Где начинается надпись в выбранной кнопке: с анимациями она растёт на 14 и сдвигается влево на столько же. */
    private static int textStart(float s) { return Math.round((UI.anim != Prefs.ANIM_NONE ? INSET - 14 : INSET) * s); }

    /** Заголовок начинается на одной линии с надписью выбранной кнопки; side — поле под её увеличение. */
    private void alignTitle(int side) { titleView.setPadding(side + textStart(UI.scale(getContext())), 0, side, 0); }

    /** Заголовок правее на extra: когда выбранная кнопка начинается узким значком (пульт), он ровняется по самому рисунку. */
    void nudgeTitle(int extra) {
        titleView.setPadding(titleView.getPaddingLeft() + Math.round(extra * UI.scale(getContext())), 0, titleView.getPaddingRight(), 0);
    }

    /** Цвет сервисного текста (после setMenuMessage). */
    void tintMessage(int color) { if (menuMessage != null) menuMessage.setTextColor(color); }

    /** Каждая фраза сноски — в одну строку: шрифт всей сноски подбирается так, чтобы самая длинная встала от края до края кнопок (на любом языке). */
    void fitMessageLines() {
        final TextView t = menuMessage;
        if (t == null) return;
        final float k = UI.scale(getContext());
        int edge = 0;                                   // своих полей не нужно: у блока окна они уже есть
        t.setPadding(edge, t.getPaddingTop(), edge, t.getPaddingBottom());
        t.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                int room = t.getWidth() - t.getPaddingLeft() - t.getPaddingRight();
                if (room <= 0) return true;
                t.getViewTreeObserver().removeOnPreDrawListener(this);
                float widest = 0;
                for (String line : t.getText().toString().split("\n")) widest = Math.max(widest, t.getPaint().measureText(line));
                if (widest <= 0) return true;
                float size = Math.min(t.getTextSize() * room * 0.99f / widest, 27 * k * 1.2f);      // коротким строкам — не крупнее пунктов списка
                if (Math.abs(size - t.getTextSize()) < 0.5f) return true;
                t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, size);
                return false;       // кадр с прежним размером не показываем
            }
        });
    }

    /** Сервисный текст над списком или под ним: без рамки, нажатий и фокуса пульта. */
    void setMenuMessage(String text, boolean below) {
        if (menuMessage == null) {
            float s = UI.scale(getContext());
            menuMessage = UI.text(getContext(), "", 27 * s, 0xBBFFFFFF, GlassView.REG);
            menuMessage.setSingleLine(false);
            menuMessage.setMaxLines(2);
            menuMessage.setFocusable(false);
            menuMessage.setClickable(false);
            LinearLayout holder = (LinearLayout) list.getParent().getParent();
            holder.setOrientation(LinearLayout.VERTICAL);
            holder.addView(menuMessage, 0, new LinearLayout.LayoutParams(-1, -2));
        }
        LinearLayout holder = (LinearLayout) menuMessage.getParent();
        if ((holder.indexOfChild(menuMessage) > 0) != below) {
            holder.removeView(menuMessage);
            holder.addView(menuMessage, below ? holder.getChildCount() : 0);
        }
        // под списком: от кнопки до надписи столько же, сколько от надписи до края окна (10 + 30 = 8 + 32)
        float k = UI.scale(getContext());
        int side = Math.round((UI.anim != Prefs.ANIM_NONE ? 16 : 0) * k) + textStart(k);
        menuMessage.setPadding(side, Math.round((below ? 30 : 8) * k), side, Math.round((below ? 8 : 18) * k));
        menuMessage.setGravity(below ? Gravity.CENTER_HORIZONTAL : Gravity.LEFT);
        if (!android.text.TextUtils.equals(menuMessage.getText(), text)) menuMessage.setText(text);
        int visibility = text == null || text.isEmpty() ? View.GONE : View.VISIBLE;
        if (menuMessage.getVisibility() != visibility) menuMessage.setVisibility(visibility);
    }

    /** Жёлтая сноска под списком (предупреждение об ограничении настройки). */
    void setMenuWarning(String text) {
        setMenuMessage(text, true);
        menuMessage.setTextColor(0xFFFFC53D);
        menuMessage.setMaxLines(3);
        menuMessage.setGravity(Gravity.LEFT);
    }

    private View busy;

    /** Идёт поиск: под списком по центру бегут пять точек. */
    void setMenuBusy(boolean on) {
        if (busy == null) {
            if (!on) return;
            busy = new Dots(getContext());
            ((LinearLayout) list.getParent().getParent()).setOrientation(LinearLayout.VERTICAL);
            // та же высота и те же отступы, что у надписи под списком: точки стоят на уровне «Устройства не найдены»
            float k = UI.scale(getContext());
            TextView probe = UI.text(getContext(), "0", 27 * k, 0, GlassView.REG);
            probe.setPadding(0, Math.round(30 * k), 0, Math.round(8 * k));
            probe.measure(0, 0);
            busy.setPadding(0, probe.getPaddingTop(), 0, probe.getPaddingBottom());
            ((LinearLayout) list.getParent().getParent()).addView(busy, new LinearLayout.LayoutParams(-1, probe.getMeasuredHeight()));
        }
        int visibility = on ? View.VISIBLE : View.GONE;
        if (busy.getVisibility() != visibility) busy.setVisibility(visibility);
    }

    /** Пять точек, по которым слева направо идёт волна; перерисовывается только эта полоска. */
    private static final class Dots extends View {
        private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);

        Dots(Context c) { super(c); }

        @Override protected void onDraw(android.graphics.Canvas c) {
            float s = UI.scale(getContext()), t = android.os.SystemClock.uptimeMillis() % 900 / 900f;
            for (int i = 0; i < 5; i++) {
                float d = Math.abs(t * 7 - 1 - i);             // расстояние гребня волны от точки
                float k = Math.max(0, 1 - d / 1.6f);
                p.setColor(0xFFFFFFFF);
                p.setAlpha(Math.round(80 + 175 * k));
                c.drawCircle(getWidth() / 2f + (i - 2) * 34 * s, (getHeight() + getPaddingTop() - getPaddingBottom()) / 2f, (6 + 4 * k) * s, p);
            }
            postInvalidateOnAnimation();
        }
    }

    /** Обновляем живой список Bluetooth без закрытия окна и потери фокуса. */
    void updateMenuIcons(String[] items, String[] values, int[] icons, String[] keys, OnPick cb) {
        float s = UI.scale(getContext());
        int selected = list.indexOfChild(list.findFocus());
        Object key = selected < 0 ? null : list.getChildAt(selected).getTag();
        int wanted = selected;
        for (int i = 0; i < items.length; i++) {
            final int index = i;
            GlassView r;
            if (i < list.getChildCount()) r = (GlassView) list.getChildAt(i);
            else {
                r = row(getContext(), items[i], s);
                r.backdrop = backdrop;
                if (inlineHost != null) r.setFocusableInTouchMode(true);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.round(80 * s));
                lp.bottomMargin = Math.round(10 * s);
                list.addView(r, lp);
            }
            if (!android.text.TextUtils.equals(r.label, items[i]) || r.icon != icons[i]) {
                r.label = items[i]; r.icon = icons[i]; r.invalidate();
            }
            String value = values == null ? null : values[i];
            if (!android.text.TextUtils.equals(r.value, value)) { r.value = value; r.invalidate(); }
            r.centerDots = true;
            r.setTag(keys == null ? null : keys[i]);
            if (key != null && keys != null && key.equals(keys[i])) wanted = i;
            r.setOnClickListener(v -> cb.pick(index));
            if (longPick != null) r.setOnLongClickListener(v -> { longPick.pick(index); return true; });
        }
        while (list.getChildCount() > items.length) list.removeViewAt(list.getChildCount() - 1);
        View sv = (View) list.getParent();
        ViewGroup.LayoutParams lp = sv.getLayoutParams();
        int pitch = Math.round(90 * s);
        int height = Math.min(items.length * pitch + list.getPaddingTop(), 8 * pitch - Math.round(2 * s) + 2);
        if (lp.height != height) { lp.height = height; sv.setLayoutParams(lp); }
        if (wanted >= 0 && items.length > 0) {
            View target = list.getChildAt(Math.min(wanted, items.length - 1));
            if (!target.hasFocus()) target.requestFocus();
        }
    }

    /** Длинный текст над кнопками в ряд (см. notes): его прокручивают «вверх» и «вниз». */
    private ScrollView reading;
    private boolean stacked;        // кнопки под текстом стоят столбиком: длинный текст сам получает выбор и листается, под ним — кнопки

    /** Удержание OK на строке живого списка (то же, что у плиток рабочего стола). */
    OnPick longPick;

    /** Когда в последний раз нажимали клавишу: пока человек листает список, его не перерисовывают. */
    static volatile long keyAt;

    // ---- перемещение строк живого списка: как в «Избранном» — строку несут стрелками, она в жёлтой рамке
    interface Mover {
        boolean movable(Object tag);                    // можно ли двигать строку с таким ключом и менять её местами с соседом
        void moved(java.util.List<String> order);                 // новый порядок ключей подвижных строк
    }
    Mover mover;
    Runnable onCarryEnd;                // строку положили на место (OK или «Назад»)
    private GlassView carrying;
    private int swallowKey;
    private final java.util.HashMap<View, android.animation.Animator> sliding = new java.util.HashMap<>();

    boolean carrying() { return carrying != null; }

    void startCarry(Object key) {
        for (int k = 0; k < list.getChildCount(); k++) {
            View v = list.getChildAt(k);
            if (v instanceof GlassView && key.equals(v.getTag())) {
                carrying = (GlassView) v;
                carrying.carry = true;
                carrying.invalidate();
                carrying.requestFocus();
                return;
            }
        }
    }

    void endCarry() {
        if (carrying == null) return;
        carrying.carry = false;
        carrying.invalidate();
        carrying = null;
    }

    private void carryStep(int d) {
        int i = list.indexOfChild(carrying), j = i + d;
        final View other = j >= 0 && j < list.getChildCount() ? list.getChildAt(j) : null;
        if (other == null || mover == null || !mover.movable(other.getTag())) return;
        final View mv = carrying;
        final float t1 = mv.getTop(), t2 = other.getTop();
        list.removeViewAt(j);
        list.addView(other, i);         // сосед встаёт на прежнее место несомого, а тот сдвигается на его место
        java.util.List<String> order = new java.util.ArrayList<>();
        for (int k = 0; k < list.getChildCount(); k++) {
            Object t = list.getChildAt(k).getTag();
            if (t instanceof String && mover.movable(t)) order.add((String) t);
        }
        mover.moved(order);
        // Сдвиг ставится сразу, до раскладки: строки одной высоты, поэтому после неё каждая окажется на месте соседа, а сдвиг вернёт её
        // на глаз туда, где она была (с учётом ещё не закончившегося прежнего сдвига). Если отложить его до отрисовки, стеклянная
        // пластина tvOS успевает увидеть строку на новом месте без сдвига и запускает свой перелёт поверх анимации строки.
        final float seenMv = t1 + mv.getTranslationY(), seenOther = t2 + other.getTranslationY();
        if (UI.anim != Prefs.ANIM_NONE) {       // при выключенных анимациях строки меняются местами сразу
            glideRow(mv, seenMv - t2, true);
            glideRow(other, seenOther - t1, false);
        }
        list.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                list.getViewTreeObserver().removeOnPreDrawListener(this);
                // размытый фон внутри строки зависит от её места на экране: без перерисовки он остался бы от прежнего места
                mv.invalidate();
                other.invalidate();
                return true;
            }
        });
    }

    private void glideRow(final View v, float dy, boolean carried) {
        android.animation.Animator old = sliding.remove(v);
        if (old != null) old.cancel();
        v.setTranslationY(dy);
        if (dy == 0) return;
        android.animation.ObjectAnimator a = android.animation.ObjectAnimator.ofFloat(v, View.TRANSLATION_Y, dy, 0f);
        a.setDuration(220);
        a.setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f));
        if (carried) v.setTranslationZ(1f);
        a.addUpdateListener(x -> v.invalidate());       // фон строки следует за ней на каждом кадре
        a.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator x) { v.setTranslationZ(0f); v.invalidate(); }
        });
        sliding.put(v, a);
        a.start();
    }

    /** Клавиши во время переноса строки (и учёт времени нажатия). true — клавиша обработана. Окно может лежать поверх экрана без своего окна, тогда клавиши идут сюда из его слоя. */
    boolean carryKey(KeyEvent e) {
        int key = e.getKeyCode();
        keyAt = android.os.SystemClock.uptimeMillis();
        if (swallowKey != 0 && key == swallowKey) {        // отпускание клавиши, которой закончили перемещение: ни щелчка по строке, ни «Назад»
            if (e.getAction() == KeyEvent.ACTION_UP) swallowKey = 0;
            return true;
        }
        if (carrying != null) {
            if (e.getAction() == KeyEvent.ACTION_DOWN) {
                if (key == KeyEvent.KEYCODE_DPAD_UP) carryStep(-1);
                else if (key == KeyEvent.KEYCODE_DPAD_DOWN) carryStep(1);
                else if (key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER
                        || key == KeyEvent.KEYCODE_NUMPAD_ENTER || key == KeyEvent.KEYCODE_BACK) {
                    if (e.getRepeatCount() == 0) { swallowKey = key; endCarry(); if (onCarryEnd != null) onCarryEnd.run(); }
                }
            }
            return true;        // пока строку несут, остальные клавиши ничего не делают
        }
        return false;
    }

    @Override public boolean dispatchTouchEvent(android.view.MotionEvent e) {
        if (MouseNav.right(e, this::dispatchKeyEvent)) return true;      // правая кнопка мыши — «Назад»
        View content = getWindow() == null ? null : getWindow().getDecorView().findViewById(android.R.id.content);
        if (inlineView == null && content instanceof ViewGroup && ((ViewGroup) content).getChildCount() > 0
                && MouseNav.outside(e, ((ViewGroup) content).getChildAt(0), this::dispatchKeyEvent)) return true;      // щелчок мимо окна закрывает его
        return super.dispatchTouchEvent(e);
    }

    /** Окно-диалог (не накладка поверх экрана) получает события мыши само, экран под ним их не видит: наведение выбирает пункт, колесо листает. */
    @Override public boolean dispatchGenericMotionEvent(android.view.MotionEvent e) {
        return MouseNav.wheel(e, this::dispatchKeyEvent, false, getWindow()) || Hover.handle(getWindow(), e) || super.dispatchGenericMotionEvent(e);
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        if (carryKey(e)) return true;
        int key = e.getKeyCode();
        if (reading != null && (key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN) && (!stacked || reading.isFocused())) {
            if (e.getAction() == KeyEvent.ACTION_DOWN) {
                int way = key == KeyEvent.KEYCODE_DPAD_UP ? -1 : 1;
                if (reading.canScrollVertically(way)) {
                    int dy = Math.round(way * 160 * UI.scale(getContext()));
                    if (UI.anim == Prefs.ANIM_NONE) reading.scrollBy(0, dy); else reading.smoothScrollBy(0, dy);
                }
                // из конца текста — на первую кнопку, но только новым нажатием: удержанная стрелка останавливается в конце
                else if (stacked && way > 0 && e.getRepeatCount() == 0) initialFocus.requestFocus();
            }
            return true;
        }
        if (stacked && reading.isFocused() && (key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT)) return true;
        if (stacked && key == KeyEvent.KEYCODE_DPAD_UP && initialFocus.isFocused() && reading.isFocusable()) {
            if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) reading.requestFocus();
            return true;
        }
        return ListCycle.key(list, e, listHasText) || super.dispatchKeyEvent(e);
    }

    /**
     * Текст любой длины и кнопки под ним столбиком, чтобы подписи не обрезались. Окно растёт вместе с текстом, пока помещается на экране; дальше текст
     * прокручивается, а кнопки остаются на месте. Затухающий край показывает, что есть продолжение.
     * Непоместившийся текст открывается выбранным (в рамке): вверх и вниз листают, из конца «вниз» ведёт на первую кнопку. Помещается весь — сразу выбрана кнопка.
     */
    static GlassDialog notes(Context c, String title, String text, String[] buttons, final OnPick cb) {
        final float s = UI.scale(c);
        int room = UI.anim != Prefs.ANIM_NONE ? Math.round(16 * s) : 0;
        TextView tv = UI.text(c, text, 27 * s, 0xDDFFFFFF, GlassView.REG);
        tv.setSingleLine(false);
        tv.setMaxLines(Integer.MAX_VALUE);
        tv.setEllipsize(null);
        tv.setLineSpacing(0, 1.15f);
        tv.setPadding(room + textStart(s), 0, room + textStart(s), 0);
        final int max = Math.round((buttons.length > 2 ? 440 : 530) * s);       // чем меньше кнопок, тем выше рамка с текстом
        ScrollView sv = new ScrollView(c) {
            @Override protected void onMeasure(int width, int height) {
                super.onMeasure(width, MeasureSpec.makeMeasureSpec(max, MeasureSpec.AT_MOST));
            }
        };
        sv.setVerticalScrollBarEnabled(false);
        sv.setVerticalFadingEdgeEnabled(true);
        sv.setFadingEdgeLength(Math.round(60 * s));
        sv.setFocusable(false);
        sv.addView(tv);
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);      // обрезка детей не отключается: иначе текст выезжает под кнопки
        col.addView(sv, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout line = new LinearLayout(c);
        line.setOrientation(LinearLayout.VERTICAL);
        line.setClipChildren(false);
        line.setClipToPadding(false);
        line.setPadding(room, room / 2, room, room / 2);
        final GlassDialog[] ref = new GlassDialog[1];
        for (int i = 0; i < buttons.length; i++) {
            final int idx = i;
            GlassView r = row(c, buttons[i], s);
            r.setOnClickListener(v -> { ref[0].dismiss(); cb.pick(idx); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.round(80 * s));
            if (i > 0) lp.topMargin = Math.round(10 * s);
            line.addView(r, lp);
        }
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, -2);
        bl.topMargin = Math.round(18 * s);
        col.addView(line, bl);
        ref[0] = base(c, title, col, s, 900);      // той же ширины, что окно доступа к спецвозможностям
        ref[0].reading = sv;
        ref[0].stacked = true;
        ref[0].alignTitle(room);
        View first = line.getChildAt(0);
        ref[0].initialFocus = first;
        tv.setPadding(tv.getPaddingLeft(), Math.round(12 * s), tv.getPaddingRight(), Math.round(12 * s));
        android.graphics.drawable.GradientDrawable frame = new android.graphics.drawable.GradientDrawable();
        frame.setCornerRadius(24 * s);
        frame.setColor(0x1AFFFFFF);
        frame.setStroke(Math.max(1, Math.round(3 * s)), 0xCCFFFFFF);
        android.graphics.drawable.StateListDrawable states = new android.graphics.drawable.StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, new android.graphics.drawable.InsetDrawable(frame, room, 0, room, 0));
        sv.setBackground(states);       // InsetDrawable задаёт отступы фона, у прокрутки они не нужны
        sv.setPadding(0, 0, 0, 0);
        if (android.os.Build.VERSION.SDK_INT >= 26) sv.setDefaultFocusHighlightEnabled(false);
        ref[0].setOnShowListener(d -> {
            first.requestFocus();
            // помещается ли текст, известно только после разметки окна
            sv.post(() -> {
                if (!sv.canScrollVertically(1)) return;
                sv.setFocusable(true);
                sv.requestFocus();
            });
        });
        return ref[0];
    }

    private static GlassDialog base(Context c, String title, View body, float s, int widthRef) {
        final GlassDialog d = new GlassDialog(c);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.backdrop = c instanceof android.app.Activity ? Backdrop.capture((android.app.Activity) c) : null;
        d.bindBackdrop(body);
        final float cr = 40 * s;
        final android.graphics.Paint tp = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        final android.graphics.RectF rr = new android.graphics.RectF();
        LinearLayout panel = new LinearLayout(c) {
            @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
                super.onLayout(changed, l, t, r, b);
                if (changed) { d.bindBackdrop(body); invalidate(); }
            }
            // окно сдвинули (клавиатура), а подложка рисуется по месту на экране: перерисовываем, чтобы она не ехала вместе с окном
            private final int[] at = new int[2];
            private int lastX, lastY;
            private final android.view.ViewTreeObserver.OnPreDrawListener moved = () -> {
                getLocationOnScreen(at);
                if (at[0] != lastX || at[1] != lastY) { lastX = at[0]; lastY = at[1]; repaint(this); }
                return true;
            };
            @Override protected void onAttachedToWindow() {
                super.onAttachedToWindow();
                OPEN.add(d);
                getViewTreeObserver().addOnPreDrawListener(moved);
            }
            @Override protected void onDetachedFromWindow() {
                getViewTreeObserver().removeOnPreDrawListener(moved);
                OPEN.remove(d);
                closedAt = android.os.SystemClock.uptimeMillis();
                super.onDetachedFromWindow();
            }
            @Override protected void onDraw(android.graphics.Canvas cv) {
                float w = getWidth(), h = getHeight();
                rr.set(0, 0, w, h);
                tp.setStyle(android.graphics.Paint.Style.FILL);
                if (d.backdrop != null && d.backdrop.has()) {
                    d.backdrop.draw(this, cv, w, h, cr, false);
                    tp.setColor(d.backdrop.shade());
                } else tp.setColor(0xE61A1A1E);
                cv.drawRoundRect(rr, cr, cr, tp);
                if (UI.shade) {                  // светлые обои: стекло темнее, чтобы белый текст окна читался
                    tp.setColor(UI.SHADE_PANEL);
                    cv.drawRoundRect(rr, cr, cr, tp);
                }
                tp.setColor(0x12FFFFFF);
                cv.drawRoundRect(rr, cr, cr, tp);
                tp.setStyle(android.graphics.Paint.Style.STROKE);
                tp.setStrokeWidth(Math.max(2f, 2 * (cr / 40f)));
                tp.setColor(UI.shade ? UI.SHADE_FRAME : 0x44FFFFFF);
                rr.inset(tp.getStrokeWidth() / 2, tp.getStrokeWidth() / 2);
                cv.drawRoundRect(rr, cr, cr, tp);
            }
        };
        panel.setWillNotDraw(false);
        panel.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(32 * s);
        panel.setPadding(pad, pad, pad, pad);
        TextView t = UI.text(c, title, 36 * s, 0xFFFFFFFF, GlassView.MED);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.round(64 * s));
        tl.bottomMargin = Math.round(14 * s);
        panel.addView(t, tl);
        panel.addView(body);
        d.titleView = t;
        d.alignTitle(0);
        d.owner = c;
        d.panelView = panel;
        // длинный заголовок вместе с отступом не обрезается: окно шире (отступ 24 и поля по бокам)
        widthRef = Math.max(widthRef, Math.min(1500, (int) Math.ceil(t.getPaint().measureText(title) / s) + INSET + 40));
        // размытая подложка (Backdrop) покрывает средние 70% ширины экрана: окно шире получало по бокам неразмытые полосы
        widthRef = Math.min(widthRef, 1272);
        d.setContentView(panel, new ViewGroup.LayoutParams(Math.round(widthRef * s) + 2 * pad, ViewGroup.LayoutParams.WRAP_CONTENT));
        Window w = d.getWindow();
        if (w != null) {
            w.setLayout(Math.round(widthRef * s) + 2 * pad, WindowManager.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.CENTER);
            w.setDimAmount(0.30f);
            LiquidGlass.watch(w, true);
        }
        return d;
    }

    private static GlassView row(Context c, String text, float s) {
        GlassView g = new GlassView(c);
        g.left = true;
        g.label = text;
        g.material = true;
        g.blurBack = true;
        g.radius = 16 * s;
        return g;
    }

    public static GlassDialog menu(Context c, String title, String[] items, final OnPick cb) {
        return menu(c, title, items, null, 0, cb);
    }

    /** Меню, где при открытии выбран пункт defIdx (например «Отмена» в подтверждении). */
    public static GlassDialog menu(Context c, String title, String[] items, int defIdx, final OnPick cb) {
        return menu(c, title, items, null, defIdx, cb);
    }

    /** Меню со значками слева (типы Icons.*), например источники сигнала. */
    public static GlassDialog menuIcons(Context c, String title, String[] items, int[] icons, final OnPick cb) {
        return build(c, title, items, null, icons, 0, false, cb);
    }

    /** То же, но с фокусом на выбранном сейчас пункте. */
    public static GlassDialog menuIcons(Context c, String title, String[] items, int[] icons, int defIdx, final OnPick cb) {
        return build(c, title, items, null, icons, defIdx, false, cb);
    }

    /** Меню с цветными кружками слева (выбор цвета). */
    public static GlassDialog menu(Context c, String title, String[] items, int[] swatches, final int defIdx, final OnPick cb) {
        return build(c, title, items, swatches, null, defIdx, false, cb);
    }

    /** Все пункты сразу, без прокрутки: строки чуть ниже обычных, чтобы одиннадцать пунктов вошли на экран. */
    static GlassDialog menuAll(Context c, String title, String[] items, final OnPick cb) {
        return build(c, title, items, null, null, 0, true, cb);
    }

    private static GlassDialog build(Context c, String title, String[] items, int[] swatches, int[] icons, final int defIdx, boolean all, final OnPick cb) {
        final float s = UI.scale(c);
        final LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        final GlassDialog[] ref = new GlassDialog[1];
        for (int i = 0; i < items.length; i++) {
            final int idx = i;
            GlassView r = row(c, items[i], s);
            if (all) r.labelK = 0.40f;
            if (swatches != null) r.swatch = swatches[i];
            if (icons != null) r.icon = icons[i];
            r.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    ref[0].dismiss();
                    cb.pick(idx);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.round((all ? 70 : 80) * s));
            lp.bottomMargin = Math.round((all ? 8 : 10) * s);
            col.addView(r, lp);
        }
        int room = UI.anim != Prefs.ANIM_NONE ? Math.round(16 * s) : 0;     // меньше нельзя: увеличенная кнопка растёт на 14 с каждой стороны
        col.setPadding(room, room / 2, room, 0); col.setClipToPadding(false);
        // как в настройках: видны только целые строки, а пока в списке есть что дальше, за выбранной видно несколько следующих
        SnapList sv = new SnapList(c, col);
        int pitch = Math.round((all ? 70 : 80) * s) + Math.round((all ? 8 : 10) * s);
        int need = items.length * pitch + room / 2;
        // выбор цвета — окно во всю высоту списка (9 цветов помещаются на экране), остальные списки — до 8 строк.
        // К восьми строкам добавлен отступ над первой (у SnapList он есть и без отступа колонки) и 2 пикселя на округление
        int maxH = all ? need + Math.round(8 * s) + 2 : swatches != null ? need : 8 * pitch - Math.round(10 * s) + Math.round(8 * s) + 2;
        LinearLayout holder = new LinearLayout(c);
        holder.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, all ? maxH : Math.min(maxH, need)));
        int wide = title.length() * 21;
        for (String item : items) wide = Math.max(wide, item.length() * 18);
        ref[0] = base(c, title, holder, s, Math.max(760, Math.min(1500, wide)));     // длинный заголовок или пункт — шире окно
        ref[0].list = col;
        ref[0].alignTitle(room);
        if (all) {      // поля окна по бокам уже; ширина окна уменьшается на столько же, кнопки остаются прежней длины
            View panel = (View) ref[0].titleView.getParent();
            int less = Math.round(16 * s);
            panel.setPadding(panel.getPaddingLeft() - less, panel.getPaddingTop(), panel.getPaddingRight() - less, panel.getPaddingBottom() - Math.round(12 * s));
            ViewGroup.LayoutParams pl = panel.getLayoutParams();
            pl.width -= 2 * less;
            ref[0].getWindow().setLayout(pl.width, WindowManager.LayoutParams.WRAP_CONTENT);
        }
        ref[0].initialFocus = col.getChildAt(Math.max(0, Math.min(defIdx, col.getChildCount() - 1)));
        // фокус сразу стоит на нужном пункте, а не «нигде», пока не нажмёшь вниз
        ref[0].setOnShowListener(new android.content.DialogInterface.OnShowListener() {
            @Override public void onShow(android.content.DialogInterface d) {
                View v = ref[0].initialFocus;
                if (v != null) v.requestFocus();
            }
        });
        return ref[0];
    }
    /** Окно своих значков: две картинки, под каждой «Сброс». Выбор: 0, 1 — картинка, 2, 3 — сброс под ней. */
    static GlassDialog icons(Context c, String title, GlassView[] pics, boolean[] own, int focus, final OnPick cb) {
        final float s = UI.scale(c);
        LinearLayout line = new LinearLayout(c);
        line.setClipChildren(false);
        line.setGravity(Gravity.CENTER_HORIZONTAL);
        final GlassDialog[] ref = new GlassDialog[1];
        for (int i = 0; i < 2; i++) {
            final int idx = i;
            int w = Math.round((i == 0 ? 240 : 427) * s), h = Math.round(240 * s);
            LinearLayout col = new LinearLayout(c);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setClipChildren(false);
            TextView cap = UI.text(c, L.t(i == 0 ? "Квадратная 1:1" : "Баннер 16:9"), 27 * s, 0xBBFFFFFF, GlassView.REG);
            cap.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(w, Math.round(50 * s));
            cp.bottomMargin = Math.round(26 * s);
            col.addView(cap, cp);
            pics[i].radius = i == 0 ? h * 0.23f : 22 * s;
            pics[i].focusScale = 1.06f;
            pics[i].setId(View.generateViewId());
            pics[i].setOnClickListener(v -> { ref[0].dismiss(); cb.pick(idx); });
            col.addView(pics[i], new LinearLayout.LayoutParams(w, h));
            GlassView reset = row(c, L.t("Сброс"), s);
            reset.setOnClickListener(v -> { ref[0].dismiss(); cb.pick(idx + 2); });
            if (!own[i]) {
                reset.setEnabled(false);
                reset.setFocusable(false);
                reset.setAlpha(0.35f);
            }
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(w, Math.round(80 * s));
            rp.topMargin = Math.round(30 * s);
            col.addView(reset, rp);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, -2);
            lp.leftMargin = lp.rightMargin = Math.round(24 * s);
            lp.bottomMargin = Math.round(12 * s);
            line.addView(col, lp);
        }
        ref[0] = base(c, title, line, s, 763);       // ровно две картинки с полями по 24
        ref[0].alignTitle(Math.round(24 * s));
        ref[0].initialFocus = pics[focus];
        ref[0].setOnShowListener(d -> pics[focus].requestFocus());
        return ref[0];
    }

    /** Выбор места на экране: прямоугольник-«телевизор», в нём девять мест. Номера — как в Prefs.SV_POS_NAMES. */
    static GlassDialog positions(Context c, String title, int cur, final OnPick cb) {
        final float s = UI.scale(c);
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setClipChildren(false);
        LinearLayout screen = new LinearLayout(c);
        screen.setOrientation(LinearLayout.VERTICAL);
        screen.setClipChildren(false);
        GradientDrawable frame = new GradientDrawable();
        frame.setColor(0x33000000);
        frame.setStroke(Math.max(2, Math.round(3 * s)), 0x99FFFFFF);
        frame.setCornerRadius(24 * s);
        screen.setBackground(frame);
        int pad = Math.round(14 * s);
        screen.setPadding(pad, pad, pad, pad);
        final TextView name = UI.text(c, "", 28 * s, 0xE6FFFFFF, GlassView.REG);
        name.setGravity(Gravity.CENTER);
        final GlassDialog[] ref = new GlassDialog[1];
        final View[] first = new View[1];
        int[][] grid = {{3, 1, 4}, {7, 0, 8}, {5, 2, 6}};
        for (int r = 0; r < 3; r++) {
            LinearLayout line = new LinearLayout(c);
            line.setClipChildren(false);
            for (int k = 0; k < 3; k++) {
                final int pos = grid[r][k];
                KeyCell cell = new KeyCell(c, pos == cur ? "12:00 ✓" : "12:00", false);
                cell.setAlpha(1f);
                cell.setOnClickListener(v -> { ref[0].dismiss(); cb.pick(pos); });
                cell.setOnFocusChangeListener((v, has) -> { if (has) name.setText(L.t(Prefs.SV_POS_NAMES[pos])); });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Math.round(210 * s), Math.round(104 * s));
                // крайние места прижаты к краям «экрана», средние — посередине
                lp.setMargins(Math.round((k == 0 ? 6 : 46) * s), Math.round((r == 0 ? 6 : 28) * s), Math.round(k == 2 ? 6 * s : 0), Math.round((r == 2 ? 6 : 0) * s));
                line.addView(cell, lp);
                if (pos == cur) first[0] = cell;
            }
            screen.addView(line, new LinearLayout.LayoutParams(-2, -2));
        }
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-2, -2);
        sl.gravity = Gravity.CENTER_HORIZONTAL;
        col.addView(screen, sl);
        // над названием места столько же, сколько под ним до края окна (поле окна 32)
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(-1, -2);
        nl.topMargin = Math.round(32 * s);
        col.addView(name, nl);
        ref[0] = base(c, title, col, s, 762);       // по ширине «экрана»: заголовок на одной линии с его краем
        ref[0].initialFocus = first[0];
        ref[0].setOnShowListener(d -> first[0].requestFocus());
        return ref[0];
    }

    /** Диалог с пояснением (текст) и кнопками под ним. */
    public static GlassDialog info(Context c, String title, String text, String[] buttons, final OnPick cb) {
        return info(c, title, text, buttons, 0, cb);
    }

    /** То же, но при открытии выбрана кнопка def. */
    static GlassDialog info(Context c, String title, String text, String[] buttons, final int def, final OnPick cb) {
        final float s = UI.scale(c);
        final LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView tv = UI.text(c, text, 27 * s, 0xDDFFFFFF, GlassView.REG);
        tv.setSingleLine(false);
        tv.setMaxLines(30);
        tv.setEllipsize(null);
        tv.setLineSpacing(0, 1.15f);
        tv.setPadding(textStart(s), 0, textStart(s), 0);      // под заголовком, вровень с ним
        col.addView(tv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        final GlassDialog[] ref = new GlassDialog[1];
        for (int i = 0; i < buttons.length; i++) {
            final int idx = i;
            GlassView r = row(c, buttons[i], s);
            r.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { ref[0].dismiss(); cb.pick(idx); }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.round(80 * s));
            lp.topMargin = Math.round(i == 0 ? 22 * s : 10 * s);
            col.addView(r, lp);
        }
        if (UI.anim != Prefs.ANIM_NONE) { col.setPadding(Math.round(16 * s), 0, Math.round(16 * s), 0); col.setClipToPadding(false); }
        ScrollView sv = new ScrollView(c);
        sv.setVerticalScrollBarEnabled(false);
        sv.setClipChildren(false);
        sv.addView(col);
        // после прокрутки кнопки перерисовываются: их фон зависит от места на экране (см. SnapList)
        sv.setOnScrollChangeListener((v, x, y, ox, oy) -> { for (int k = 0; k < col.getChildCount(); k++) col.getChildAt(k).invalidate(); });
        ref[0] = base(c, title, sv, s, 900);
        ref[0].list = col;
        ref[0].listHasText = true;
        ref[0].alignTitle(col.getPaddingLeft());
        ref[0].initialFocus = col.getChildAt(1 + def);
        ref[0].setOnShowListener(d -> {
            View v = ref[0].initialFocus;
            if (v != null) v.requestFocus();
        });
        return ref[0];
    }

    /** Крутящийся кружок под текстом окна info: идёт долгая работа. Перерисовывается только он сам и только пока виден. */
    GlassDialog busy() {
        final float s = UI.scale(getContext());
        View spin = new View(getContext()) {
            private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            private final android.graphics.RectF ring = new android.graphics.RectF();
            @Override protected void onDraw(android.graphics.Canvas c) {
                float w = 7 * s, r = getHeight() / 2f - w, cx = getWidth() / 2f, cy = getHeight() / 2f;
                ring.set(cx - r, cy - r, cx + r, cy + r);
                p.setStyle(android.graphics.Paint.Style.STROKE);
                p.setStrokeWidth(w);
                p.setStrokeCap(android.graphics.Paint.Cap.ROUND);
                p.setColor(0x33FFFFFF);
                c.drawOval(ring, p);
                p.setColor(0xFFFFFFFF);
                c.drawArc(ring, (android.os.SystemClock.uptimeMillis() % 1000) * 0.36f, 100, false, p);
                postInvalidateOnAnimation();
            }
        };
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.round(90 * s));
        lp.topMargin = Math.round(22 * s);
        list.addView(spin, 1, lp);      // между текстом и кнопками
        return this;
    }

    /** Пояснение с картинкой слева и кнопкой под текстом. */
    static GlassDialog picture(Context c, String title, String text, android.graphics.drawable.Drawable picture, String button) {
        final float s = UI.scale(c);
        LinearLayout line = new LinearLayout(c);
        line.setGravity(Gravity.CENTER_VERTICAL);
        android.widget.ImageView image = new android.widget.ImageView(c);
        image.setImageDrawable(picture);
        line.addView(image, new LinearLayout.LayoutParams(Math.round(460 * s), Math.round(460 * s)));
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView tv = UI.text(c, text, 27 * s, 0xDDFFFFFF, GlassView.REG);
        tv.setSingleLine(false);
        tv.setMaxLines(30);
        tv.setEllipsize(null);
        tv.setLineSpacing(0, 1.15f);
        col.addView(tv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        GlassView close = row(c, button, s);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.round(80 * s));
        lp.topMargin = Math.round(22 * s);
        col.addView(close, lp);
        LinearLayout.LayoutParams side = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        side.leftMargin = Math.round(32 * s);
        if (UI.anim != Prefs.ANIM_NONE) {       // место под увеличенную кнопку в фокусе
            col.setPadding(Math.round(16 * s), 0, Math.round(16 * s), 0);
            col.setClipToPadding(false);
        }
        line.addView(col, side);
        GlassDialog d = base(c, title, line, s, 1272);
        // заголовок вровень с левым краем картинки: без отступа и без собственного поля первой буквы
        d.titleView.setPadding(0, 0, 0, 0);
        android.graphics.Rect first = new android.graphics.Rect();
        if (!title.isEmpty()) d.titleView.getPaint().getTextBounds(title, 0, 1, first);
        d.titleView.setTranslationX(-first.left);
        close.setOnClickListener(v -> d.dismiss());
        d.initialFocus = close;
        d.setOnShowListener(x -> close.requestFocus());
        return d;
    }

    public static GlassDialog input(Context c, String title, String hint, String initial, final OnText cb) {
        final float s = UI.scale(c);
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        final EditText et = new EditText(c);
        et.setSingleLine(true);
        UI.crisp(et.getPaint());
        et.setHint(hint);
        et.setText(initial == null ? "" : initial);
        et.setSelection(et.getText().length());
        et.setTextSize(TypedValue.COMPLEX_UNIT_PX, 34 * s);
        et.setTextColor(0xFFFFFFFF);
        et.setHintTextColor(0x66FFFFFF);
        if (UI.contrast) {
            boolean fh = UI.fineScreen(c);
            et.setShadowLayer((fh ? UI.HAZE_FINE_RADIUS : UI.HAZE_RADIUS) * s, 0, 0, fh ? UI.HAZE_FINE : UI.HAZE);
        }
        et.setInputType(InputType.TYPE_CLASS_TEXT);
        et.setImeOptions(EditorInfo.IME_ACTION_DONE);
        GradientDrawable eb = new GradientDrawable();
        eb.setColor(0xFF2B2930);
        eb.setStroke(Math.max(2, Math.round(2 * s)), 0xFF938F99);
        eb.setCornerRadius(16 * s);
        et.setBackground(eb);
        int ep = Math.round(24 * s);
        et.setPadding(ep, ep / 2, ep, ep / 2);
        col.addView(et, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.round(88 * s)));

        final GlassDialog[] ref = new GlassDialog[1];
        GlassView ok = row(c, L.t("Готово"), s);
        ok.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { ref[0].dismiss(); cb.text(et.getText().toString()); }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.round(80 * s));
        lp.topMargin = Math.round(14 * s);
        col.addView(ok, lp);
        // место под увеличенную кнопку в фокусе: иначе соседний контейнер срезает её по краям и овал выглядит прямоугольником
        int room = UI.anim != Prefs.ANIM_NONE ? Math.round(16 * s) : 0;
        col.setPadding(room, room / 2, room, room / 2);
        col.setClipToPadding(false);
        col.setClipChildren(false);
        et.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView v, int actionId, KeyEvent e) {
                if (actionId == EditorInfo.IME_ACTION_DONE) { ref[0].dismiss(); cb.text(et.getText().toString()); return true; }
                return false;
            }
        });
        ref[0] = base(c, title, col, s, 900);
        ref[0].initialFocus = et;
        ref[0].getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN);
        return ref[0];
    }

    public interface OnSeconds { void set(long sec); }

    /** Выбор интервала барабаном (см. IntervalPicker): OK на столбце переводит выделение на «Готово», «Назад» отменяет. Ноль выключает автосмену. */
    public static GlassDialog interval(Context c, String title, long seconds, final long minSec, final boolean online, final int locked, final OnSeconds cb) {
        final float s = UI.scale(c);
        final GlassDialog[] ref = new GlassDialog[1];
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setClipChildren(false);

        final IntervalPicker.Wheel[] wheels = new IntervalPicker.Wheel[IntervalPicker.UNIT_SEC.length];
        final int[] start = IntervalPicker.split(seconds);
        LinearLayout line = new LinearLayout(c);
        line.setClipChildren(false);
        final TextView total = UI.text(c, "", 30 * s, 0xF2FFFFFF, GlassView.MED);
        total.setGravity(Gravity.CENTER);
        final Runnable showTotal = () -> {
            int[] v = new int[wheels.length];
            for (int i = 0; i < v.length; i++) v[i] = wheels[i].val;
            long sec = IntervalPicker.join(v);
            total.setText(L.t("Интервал: ") + (sec == 0 ? L.t("выкл") : IntervalPicker.format(sec)));
            total.setTextColor(sec > 0 && (sec < minSec || (online && sec < 300)) ? 0xFFFFC53D : 0xF2FFFFFF);
        };
        final Runnable save = () -> {
            int[] v = new int[wheels.length];
            for (int i = 0; i < v.length; i++) v[i] = wheels[i].val;
            long sec = IntervalPicker.join(v);
            if (sec > 0 && sec < minSec) {
                android.widget.Toast.makeText(c, L.t("Минимальный интервал:") + " " + IntervalPicker.format(minSec), android.widget.Toast.LENGTH_SHORT).show();
                return;
            }
            ref[0].dismiss();
            cb.set(sec);
        };
        for (int i = 0; i < wheels.length; i++) {
            wheels[i] = new IntervalPicker.Wheel(c, L.t(IntervalPicker.HEADS[i]), IntervalPicker.MAX[i], start[i]);
            wheels[i].setId(View.generateViewId());
            wheels[i].changed = showTotal;
            if (i < locked) {           // недоступный столбец: виден, но серый и не выбирается
                wheels[i].setEnabled(false);
                wheels[i].setFocusable(false);
                wheels[i].setAlpha(0.35f);
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Math.round(310 * s), 1f);
            lp.setMargins(Math.round(7 * s), Math.round(8 * s), Math.round(7 * s), Math.round(8 * s));
            line.addView(wheels[i], lp);
        }
        col.addView(line, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        showTotal.run();
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.round(52 * s));
        tl.topMargin = Math.round(8 * s);
        col.addView(total, tl);
        String[] notes = {L.t("▲▼ — значение, ◄► — столбец, OK — «Готово», «Назад» — отмена"),
                L.t("Для онлайн-обоев с Wallhaven не рекомендуется интервал меньше 5 минут,\nчтобы не превысить лимит обращений по API.")};
        for (int i = 0; i < (locked > 0 || !online ? 1 : notes.length); i++) {      // предупреждение про Wallhaven — только для онлайн-обоев
            TextView n = UI.text(c, notes[i], 25 * s, i == 0 ? 0x99FFFFFF : 0xDDFFD27A, GlassView.REG);
            n.setSingleLine(false);
            n.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = Math.round(8 * s);
            col.addView(n, lp);
        }

        // кнопки для касания; с пульта до них доходят вправо от последнего столбца
        LinearLayout buttons = new LinearLayout(c);
        buttons.setClipChildren(false);
        final GlassView ok = row(c, L.t("Готово"), s), off = row(c, L.t("Отключить"), s), cancel = row(c, L.t("Отмена"), s);
        off.setOnClickListener(v -> { ref[0].dismiss(); cb.set(0); });
        ok.setId(View.generateViewId());
        cancel.setId(View.generateViewId());
        ok.setOnClickListener(v -> save.run());
        for (IntervalPicker.Wheel w : wheels) w.setOnClickListener(v -> ok.requestFocus());
        cancel.setOnClickListener(v -> ref[0].dismiss());
        for (GlassView b : new GlassView[]{ok, off, cancel}) {
            b.focusScale = 1.03f;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Math.round(80 * s), 1f);
            lp.setMargins(Math.round(7 * s), 0, Math.round(7 * s), 0);
            buttons.addView(b, lp);
        }
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bl.topMargin = Math.round(20 * s);
        col.addView(buttons, bl);
        wheels[wheels.length - 1].setNextFocusRightId(ok.getId());
        ok.setNextFocusLeftId(wheels[wheels.length - 1].getId());
        ok.setNextFocusUpId(wheels[locked].getId());
        if (locked > 0) wheels[locked].setNextFocusLeftId(wheels[locked].getId());      // левее только заблокированные колонки
        off.setNextFocusUpId(wheels[locked].getId());
        cancel.setNextFocusUpId(wheels[wheels.length - 1].getId());

        ref[0] = base(c, title, col, s, 1180);
        ref[0].alignTitle(Math.round(7 * s));        // поле у столбцов и кнопок
        ref[0].setOnShowListener(d -> {
            // выделение — на самом крупном заполненном столбце
            int first = locked;
            while (first < wheels.length - 1 && wheels[first].val == 0) first++;
            wheels[first].requestFocus();
        });
        return ref[0];
    }

    /** Проверка введённого PIN-кода: null — верно, иначе текст ошибки (диалог остаётся открытым). */
    public interface PinCheck { String check(String code); }

    private static class KeyCell extends GlassView {
        final boolean big;
        boolean quiet;        // «не отображать ввод»: выбранной кнопки не видно
        @Override public boolean isFocused() { return !quiet && super.isFocused(); }
        void quiet(boolean q) { quiet = q; hideFocus = q; }
        KeyCell(Context c, String t, boolean big) {
            super(c);
            label = t;
            this.big = big;
            material = true;
            blurBack = true;
            radius = 16 * UI.scale(c);
            focusScale = 1.05f;
        }
        @Override protected void drawContent(android.graphics.Canvas cv) {
            int w = getWidth(), h = getHeight();
            text(cv, label, w / 2f, h * (big ? 0.68f : 0.62f), h * (big ? 0.46f : 0.27f), isFocused() && !UI.tvos ? 0xFF1B1B22 : 0xF2FFFFFF,
                    big ? 1 : 2, android.graphics.Paint.Align.CENTER, w * 0.92f);
        }
    }

    /** PIN-код вводится нажатиями на крестовину пульта (стрелки и OK): символы L, R, U, D, C. Длина — ARROW_LEN. */
    static final int ARROW_LEN = 6;

    /** Ответ проверки кода: ввод закрыт (три ошибки). Окно показывает надпись в две строки и гасит все кнопки. */
    static final String LOCKED = "\u2063locked";
    static String lockedText(long left) {
        long sec = (left + 999) / 1000;
        return L.t("Слишком много попыток,") + "\n" + L.t("повторите через ") + String.format(java.util.Locale.US, "%02d:%02d", sec / 60, sec % 60);
    }

    /** Надпись о закрытом вводе с обратным отсчётом; когда время вышло, unlock возвращает окно к вводу кода. */
    private static void lockMsg(final TextView msg, float s, final Runnable unlock) {
        final Prefs prefs = new Prefs(msg.getContext());
        msg.setSingleLine(false);
        msg.setMaxLines(2);
        msg.setText(lockedText(prefs.pinLeft()));
        // задержка до смены секунды; после закрытия окна отсчёт останавливается сам
        msg.postDelayed(new Runnable() {
            @Override public void run() {
                if (!msg.isAttachedToWindow()) return;
                long left = prefs.pinLeft();
                if (left <= 0) { unlock.run(); return; }
                msg.setText(lockedText(left));
                msg.postDelayed(this, (left - 1) % 1000 + 1);
            }
        }, (prefs.pinLeft() + 999) % 1000 + 1);
        msg.setTextColor(0xFFFF9A8A);
        msg.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 25 * s);
        ViewGroup.LayoutParams lp = msg.getLayoutParams();
        lp.height = Math.round(76 * s);
        msg.setLayoutParams(lp);
    }

    private static void unlockMsg(TextView msg, float s, String hint) {
        msg.setMaxLines(1);
        msg.setSingleLine(true);
        msg.setText(hint);
        msg.setTextColor(0xDDFFFFFF);
        msg.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 27 * s);
        ViewGroup.LayoutParams lp = msg.getLayoutParams();
        lp.height = Math.round(44 * s);
        msg.setLayoutParams(lp);
    }

    public static GlassDialog pin(final Context c, String title, String hint, final PinCheck check, final Runnable ok) {
        return pin(c, title, hint, check, ok, new Prefs(c).pinType(), false);
    }

    /** type: 0 цифры, 1 стрелки; setup — задаётся новый код (ввод тогда виден всегда, даже при включённом «не отображать ввод»). */
    public static GlassDialog pin(final Context c, String title, String hint, final PinCheck check, final Runnable ok, int type, boolean setup) {
        boolean hidden = !setup && new Prefs(c).pinHidden();
        boolean pre = !setup && new Prefs(c).pinLeft() > 0;      // ввод закрыт ещё с прошлых попыток
        return type == 1 ? pinArrows(c, title, hint, check, ok, hidden, pre) : pinDigits(c, title, hint, check, ok, hidden, pre);
    }

    private static GlassDialog pinArrows(final Context c, String title, final String hint, final PinCheck check, final Runnable ok, final boolean hidden, final boolean preLocked) {
        final float s = UI.scale(c);
        final StringBuilder code = new StringBuilder();
        final boolean[] bad = {false};
        final boolean[] locked = {preLocked};
        final int[] lit = {-1};        // какая стрелка подсвечена (0 влево, 1 вправо, 2 вверх, 3 вниз, 4 центр); в скрытом режиме не используется
        final GlassDialog[] ref = new GlassDialog[1];
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        final TextView msg = UI.text(c, hint, 27 * s, 0xDDFFFFFF, GlassView.REG);
        msg.setGravity(Gravity.CENTER);
        col.addView(msg, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.round(44 * s)));
        final android.graphics.Paint dp = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        final View dots = new View(c) {
            @Override protected void onDraw(android.graphics.Canvas cv) {
                float r = 11 * s, step = 44 * s, x0 = getWidth() / 2f - (ARROW_LEN - 1) / 2f * step, y = getHeight() / 2f;
                for (int i = 0; i < ARROW_LEN; i++) {
                    boolean full = i < code.length();
                    dp.setStyle(full ? android.graphics.Paint.Style.FILL : android.graphics.Paint.Style.STROKE);
                    dp.setStrokeWidth(Math.max(2f, 2.5f * s));
                    dp.setColor(bad[0] ? 0xFFFF7A6B : 0xFFFFFFFF);
                    cv.drawCircle(x0 + i * step, y, r, dp);
                }
            }
        };
        col.addView(dots, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.round(48 * s)));
        final float[] off = {0f};
        final View pad = new View(c) {
            @Override protected void onDraw(android.graphics.Canvas cv) {
                float cx = getWidth() / 2f, cy = getHeight() / 2f, R = Math.min(getWidth(), getHeight()) / 2f - 4 * s;
                dp.setStyle(android.graphics.Paint.Style.FILL);
                dp.setColor(0x26FFFFFF);
                cv.drawCircle(cx, cy, R, dp);
                dp.setStyle(android.graphics.Paint.Style.STROKE);
                dp.setStrokeWidth(Math.max(2f, 2f * s));
                dp.setColor(0x80FFFFFF);
                cv.drawCircle(cx, cy, R, dp);
                float d = R * 0.66f, a = R * 0.17f;
                android.graphics.Path p = new android.graphics.Path();
                for (int k = 0; k < 4; k++) {
                    float dx = k == 0 ? -1 : k == 1 ? 1 : 0, dy = k == 2 ? -1 : k == 3 ? 1 : 0;
                    float px = cx + dx * d, py = cy + dy * d;
                    p.reset();
                    p.moveTo(px + dx * a, py + dy * a);
                    p.lineTo(px - dx * a + dy * a, py - dy * a + dx * a);
                    p.lineTo(px - dx * a - dy * a, py - dy * a - dx * a);
                    p.close();
                    dp.setStyle(android.graphics.Paint.Style.FILL);
                    dp.setColor(lit[0] == k ? 0xFFFFFFFF : 0x99FFFFFF);
                    cv.drawPath(p, dp);
                }
                dp.setStyle(android.graphics.Paint.Style.FILL);
                dp.setColor(lit[0] == 4 ? 0xFFFFFFFF : 0x40FFFFFF);
                cv.drawCircle(cx + off[0], cy, R * 0.30f, dp);
                dp.setStyle(android.graphics.Paint.Style.STROKE);
                dp.setColor(0xB3FFFFFF);
                cv.drawCircle(cx + off[0], cy, R * 0.30f, dp);
            }
        };
        col.addView(pad, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.round(250 * s)));
        final Runnable unlit = new Runnable() { @Override public void run() { lit[0] = -1; pad.invalidate(); } };
        ref[0] = base(c, title, col, s, 540);
        final Runnable unlockArrows = new Runnable() {
            @Override public void run() {
                locked[0] = false;
                unlockMsg(msg, s, hint);
                pad.setAlpha(1f);
                dots.setAlpha(1f);
            }
        };
        if (preLocked) { lockMsg(msg, s, unlockArrows); pad.setAlpha(0.3f); dots.setAlpha(0.3f); }
        ref[0].setOnKeyListener(new android.content.DialogInterface.OnKeyListener() {
            @Override public boolean onKey(android.content.DialogInterface d, int kc, KeyEvent e) {
                int k = kc == KeyEvent.KEYCODE_DPAD_LEFT ? 0 : kc == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : kc == KeyEvent.KEYCODE_DPAD_UP ? 2
                        : kc == KeyEvent.KEYCODE_DPAD_DOWN ? 3 : (kc == KeyEvent.KEYCODE_DPAD_CENTER || kc == KeyEvent.KEYCODE_ENTER || kc == KeyEvent.KEYCODE_NUMPAD_ENTER) ? 4 : -1;
                if (k < 0) return false;
                if (e.getAction() != KeyEvent.ACTION_DOWN || e.getRepeatCount() != 0) return true;
                if (locked[0]) return true;
                if (bad[0]) { bad[0] = false; msg.setText(hint); msg.setTextColor(0xDDFFFFFF); }
                if (code.length() < ARROW_LEN) code.append("LRUDC".charAt(k));
                if (!hidden) {
                    lit[0] = k;
                    pad.removeCallbacks(unlit);
                    pad.postDelayed(unlit, 160);
                    pad.invalidate();
                }
                dots.invalidate();
                if (code.length() < ARROW_LEN) return true;
                String err = check.check(code.toString());
                if (err == null) {
                    ref[0].dismiss();
                    if (ok != null) ok.run();
                } else if (LOCKED.equals(err)) {
                    code.setLength(0);
                    locked[0] = true;
                    lockMsg(msg, s, unlockArrows);
                    pad.setAlpha(0.3f);
                    dots.setAlpha(0.3f);
                    dots.invalidate();
                } else {
                    code.setLength(0);
                    bad[0] = true;
                    msg.setText(err);
                    msg.setTextColor(0xFFFF9A8A);
                    dots.invalidate();
                }
                return true;
            }
        });
        return ref[0];
    }

    private static GlassDialog pinDigits(final Context c, String title, String hint, final PinCheck check, final Runnable ok, final boolean hidden, final boolean preLocked) {
        final float s = UI.scale(c);
        final StringBuilder code = new StringBuilder();
        final boolean[] bad = {false};
        final String hintText = hint;
        final boolean[] locked = {preLocked};
        final View[] cellsRef = new View[12];
        final GlassDialog[] ref = new GlassDialog[1];

        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        final TextView msg = UI.text(c, hint, 27 * s, 0xDDFFFFFF, GlassView.REG);
        msg.setGravity(Gravity.CENTER);
        col.addView(msg, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.round(44 * s)));

        final android.graphics.Paint dp = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        final View dots = new View(c) {
            @Override protected void onDraw(android.graphics.Canvas cv) {
                float r = 13 * s, step = 58 * s, x0 = getWidth() / 2f - 1.5f * step, y = getHeight() / 2f;
                float sw = Math.max(2f, 2.5f * s), e = Math.max(1f, s);
                for (int i = 0; i < 4; i++) {
                    boolean full = i < code.length();
                    // обводка точки: снаружи, а у пустого кружка — ещё и изнутри
                    dp.setStyle(android.graphics.Paint.Style.STROKE);
                    dp.setStrokeWidth(e);
                    dp.setColor(UI.ICON_EDGE);
                    cv.drawCircle(x0 + i * step, y, r + (full ? 0 : sw / 2) + e / 2, dp);
                    if (!full) cv.drawCircle(x0 + i * step, y, r - sw / 2 - e / 2, dp);
                    dp.setStyle(full ? android.graphics.Paint.Style.FILL : android.graphics.Paint.Style.STROKE);
                    dp.setStrokeWidth(sw);
                    dp.setColor(bad[0] ? 0xFFFF7A6B : 0xFFFFFFFF);
                    cv.drawCircle(x0 + i * step, y, r, dp);
                }
            }
        };
        col.addView(dots, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.round(64 * s)));
        final int[] pending = {-1};
        final Runnable erase = new Runnable() {
            @Override public void run() {
                if (code.length() > 0) code.deleteCharAt(code.length() - 1);
                bad[0] = false;
                msg.setText(hintText);
                msg.setTextColor(0xDDFFFFFF);
                dots.invalidate();
            }
        };
        final Runnable unlockDigits = new Runnable() {
            @Override public void run() {
                locked[0] = false;
                unlockMsg(msg, s, hintText);
                dots.setAlpha(1f);
                for (View v : cellsRef) if (v != null) { v.setAlpha(1f); v.setEnabled(true); v.setFocusable(true); v.setClickable(true); }
                if (cellsRef[4] != null) cellsRef[4].requestFocus();
            }
        };
        final Runnable lockDigits = new Runnable() {
            @Override public void run() {
                locked[0] = true;
                lockMsg(msg, s, unlockDigits);
                dots.setAlpha(0.3f);
                dots.invalidate();
                for (View v : cellsRef) if (v != null) { v.setAlpha(0.3f); v.setEnabled(false); v.setFocusable(false); v.setClickable(false); }
                View cur = ref[0].getCurrentFocus();
                if (cur != null) cur.clearFocus();
            }
        };
        final Runnable digit = new Runnable() {
            @Override public void run() {
                if (locked[0]) return;
                if (bad[0]) { bad[0] = false; msg.setText(hintText); msg.setTextColor(0xDDFFFFFF); }
                if (code.length() < 4) code.append(pending[0]);
                dots.invalidate();
                if (code.length() < 4) return;
                String err = check.check(code.toString());
                if (err == null) {
                    ref[0].dismiss();
                    if (ok != null) ok.run();
                } else if (LOCKED.equals(err)) {
                    code.setLength(0);
                    lockDigits.run();
                } else {
                    code.setLength(0);
                    bad[0] = true;
                    msg.setText(err);
                    msg.setTextColor(0xFFFF9A8A);
                    dots.invalidate();
                }
            }
        };

        final String[][] rows = {{"1", "2", "3"}, {"4", "5", "6"}, {"7", "8", "9"}, {L.t("Стереть"), "0", L.t("Отмена")}};
        final View[] cells = new View[12];
        for (int r = 0; r < 4; r++) {
            LinearLayout row = new LinearLayout(c);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int k = 0; k < 3; k++) {
                final String t = rows[r][k];
                final boolean isDigit = t.length() == 1;
                KeyCell cell = new KeyCell(c, isDigit ? t : L.t(t), isDigit);
                cell.quiet(hidden);
                cell.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        if (isDigit) { pending[0] = t.charAt(0) - '0'; digit.run(); }
                        else if (t.equals(rows[3][0])) erase.run();
                        else ref[0].dismiss();
                    }
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Math.round(84 * s), 1f);
                lp.setMargins(Math.round(5 * s), Math.round(5 * s), Math.round(5 * s), Math.round(5 * s));
                row.addView(cell, lp);
                cells[r * 3 + k] = cell;
                cellsRef[r * 3 + k] = cell;
            }
            col.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        ref[0] = base(c, title, col, s, 540);
        ref[0].alignTitle(Math.round(5 * s));        // поле у кнопок с цифрами
        ref[0].setOnShowListener(new android.content.DialogInterface.OnShowListener() {
            @Override public void onShow(android.content.DialogInterface d) { if (!locked[0]) cells[4].requestFocus(); }
        });
        if (preLocked) lockDigits.run();        // до показа окна: иначе первый кадр выходит с живой панелью
        // цифры и «Стереть» с пульта
        ref[0].setOnKeyListener(new android.content.DialogInterface.OnKeyListener() {
            @Override public boolean onKey(android.content.DialogInterface d, int kc, KeyEvent e) {
                if (locked[0] && kc != KeyEvent.KEYCODE_BACK) return true;
                if (e.getAction() != KeyEvent.ACTION_DOWN || e.getRepeatCount() != 0) return false;
                int n = -1;
                if (kc >= KeyEvent.KEYCODE_0 && kc <= KeyEvent.KEYCODE_9) n = kc - KeyEvent.KEYCODE_0;
                else if (kc >= KeyEvent.KEYCODE_NUMPAD_0 && kc <= KeyEvent.KEYCODE_NUMPAD_9) n = kc - KeyEvent.KEYCODE_NUMPAD_0;
                if (n >= 0) { pending[0] = n; digit.run(); return true; }
                if (kc == KeyEvent.KEYCODE_DEL || kc == KeyEvent.KEYCODE_FORWARD_DEL) { erase.run(); return true; }
                return false;
            }
        });
        return ref[0];
    }
}
