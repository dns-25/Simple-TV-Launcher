package com.simpletvlauncher;

import android.content.Context;

import java.util.ArrayList;
import java.util.List;

/** Входы телевизора (HDMI, AV и другие разъёмы) с названиями и значками: общий список для кнопки источника и настроек. */
final class Inputs {
    private Inputs() {}

    static final class Entry {
        final String id, label;
        final String port;      // что запоминать для автопереключения: у входа CEC-устройства это сам порт, он не пропадает, когда устройство выключено
        final int kind;         // значок: Icons.SRC_*

        Entry(String id, String port, String label, int kind) { this.id = id; this.port = port; this.label = label; this.kind = kind; }
    }

    private static final String FAKE = "xiaomi:";

    /**
     * Список для меню источников. Если Xiaomi не отдаёт входы приложениям, показываем HDMI 1–4: их плеер внешних источников
     * принимает и без списка (как приложения «HDMI 1…3»).
     */
    static List<Entry> listForMenu(Context c) {
        List<Entry> res = list(c);
        if (res.isEmpty() && xiaomi()) {
            for (int n = 1; n <= 4; n++) res.add(new Entry(FAKE + n, FAKE + n, "HDMI " + n, Icons.SRC_HDMI));
        }
        return res;
    }

    /** Вызывать с главного или фонового потока; пустой список, если входов нет (приставка). */
    static List<Entry> list(Context c) {
        List<Entry> res = new ArrayList<>();
        final java.util.Map<String, String> inputLabel = new java.util.HashMap<>();
        final java.util.Map<String, Integer> inputOrder = new java.util.HashMap<>();
        final List<android.media.tv.TvInputInfo> found = new ArrayList<>();
        try {
            android.media.tv.TvInputManager tm = (android.media.tv.TvInputManager) c.getSystemService(Context.TV_INPUT_SERVICE);
            if (tm != null) {
                // HDMI-порт с подключённым CEC-устройством система показывает дважды: сам порт и отдельный вход самого устройства
                // (его родитель — этот порт). Оба ведут на одно и то же, поэтому порт, у которого есть такой дочерний вход, пропускаем.
                List<android.media.tv.TvInputInfo> all = tm.getTvInputList();
                java.util.Set<String> parents = new java.util.HashSet<>();
                for (android.media.tv.TvInputInfo i : all) {
                    if (i.isPassthroughInput() && i.getParentId() != null) parents.add(i.getParentId());
                }
                java.util.Map<String, String> labelById = new java.util.HashMap<>();
                for (android.media.tv.TvInputInfo i : all) labelById.put(i.getId(), rawLabel(c, i));
                for (android.media.tv.TvInputInfo i : all) {
                    if (!i.isPassthroughInput() || parents.contains(i.getId())) continue;
                    String lb = rawLabel(c, i);
                    // у входа подключённого устройства название бывает пустым или «null» — тогда берём название порта (HDMI 1…)
                    if (lb.isEmpty() && i.getParentId() != null) lb = labelById.get(i.getParentId()) == null ? "" : labelById.get(i.getParentId());
                    if (lb.isEmpty()) continue;
                    int kind = sourceIcon(i, lb);
                    boolean hdmi = kind == Icons.SRC_HDMI;
                    boolean av = kind == Icons.SRC_AV || kind == Icons.SRC_SVIDEO || kind == Icons.SRC_COMPONENT
                            || kind == Icons.SRC_VGA || kind == Icons.SRC_DVI || kind == Icons.SRC_SCART;
                    if (!hdmi && !av) continue;            // только HDMI и AV: без антенны, USB и прочих служебных входов
                    try { if (android.os.Build.VERSION.SDK_INT >= 24 && i.isHidden(c)) continue; } catch (Throwable ignored) {}        // скрытые в настройках ТВ входы
                    if (av) {                                // разъёмы AV, которых у телевизора по факту нет, система тоже перечисляет
                        try { if (tm.getInputState(i.getId()) == android.media.tv.TvInputManager.INPUT_STATE_DISCONNECTED) continue; } catch (Throwable ignored) {}
                    }
                    found.add(i);
                    // номер порта: из названия порта (у входа устройства — из названия его родителя), иначе из идентификатора (…/HW5)
                    String base = i.getParentId() != null && labelById.get(i.getParentId()) != null && !labelById.get(i.getParentId()).isEmpty()
                            ? labelById.get(i.getParentId()) : lb;
                    int num = hdmi ? hdmiNumber(i, lb, labelById.get(i.getParentId())) : portNumber(base, i.getId());
                    if (hdmi && num != 1000) lb = "HDMI " + num;        // названия, заданные в самом ТВ («Xbox», «Приставка»…), не используем
                    inputLabel.put(i.getId(), lb);
                    inputOrder.put(i.getId(), num);
                }
                // HDMI по возрастанию номера порта, под ними AV (тоже по порядку)
                java.util.Collections.sort(found, (a, b) -> {
                    int ka = sourceIcon(a, inputLabel.get(a.getId())) == Icons.SRC_HDMI ? 0 : 1;
                    int kb = sourceIcon(b, inputLabel.get(b.getId())) == Icons.SRC_HDMI ? 0 : 1;
                    if (ka != kb) return ka - kb;
                    int na = inputOrder.get(a.getId()), nb = inputOrder.get(b.getId());
                    return na != nb ? Integer.compare(na, nb) : inputLabel.get(a.getId()).compareToIgnoreCase(inputLabel.get(b.getId()));
                });
                java.util.Set<String> ids = new java.util.HashSet<>();
                for (android.media.tv.TvInputInfo i : all) ids.add(i.getId());
                for (android.media.tv.TvInputInfo i : found) {
                    String lb = inputLabel.get(i.getId()), parent = i.getParentId();
                    res.add(new Entry(i.getId(), parent != null && ids.contains(parent) ? parent : i.getId(), lb, sourceIcon(i, lb)));
                }
            }
        } catch (Throwable ignored) {}
        return res;
    }

    /**
     * Экраны входов разных прошивок, которым запрос на переключение нужно адресовать прямо: пакет и класс.
     * Список вызовов взят из того, чем пользуются другие лаунчеры на этих телевизорах.
     */
    private static final String[][] INPUT_SCREENS = {
            {"com.fengmi.tvinput", "com.fengmi.tvinput.MainActivity"},
            {"com.mediatek.wwtv.tvcenter", "com.mediatek.wwtv.tvcenter.nav.TurnkeyUiMainActivity"},
            {"com.mitv.livetv", "com.mitv.livetv.nav.TurnkeyUiMainActivity"},
            {"com.mediatek.wwtv.tvcenter", "com.mitv.livetv.nav.TurnkeyUiMainActivity"},
            {"com.android.tv", "com.android.tv.MainActivity"},
            {"com.google.android.tv", "com.google.android.tv.MainActivity"},
    };

    static boolean xiaomi() { return "xiaomi".equalsIgnoreCase(android.os.Build.MANUFACTURER) || hyperOs(); }

    /** Телевизор на Fire OS (Toshiba, Insignia, TCL… с Fire TV). */
    static boolean fireOs(Context c) {
        try { if (c.getPackageManager().hasSystemFeature("amazon.hardware.fire_tv")) return true; } catch (Throwable ignored) {}
        return "amazon".equalsIgnoreCase(android.os.Build.MANUFACTURER);
    }

    /** Яндекс ТВ (YaOS): входы там показывает «ТВ» Яндекса. */
    static boolean yandex(Context c) {
        for (String p : new String[]{YANDEX_LIVE, "com.yandex.tv.home"}) {
            try { c.getPackageManager().getPackageInfo(p, 0); return true; } catch (Throwable ignored) {}
        }
        return false;
    }

    private static final String YANDEX_LIVE = "com.yandex.tv.live";

    static boolean hyperOs() {
        try {
            Object v = Class.forName("android.os.SystemProperties").getMethod("get", String.class).invoke(null, "ro.mi.os.version.name");
            return v != null && !((String) v).isEmpty();
        } catch (Throwable ignored) { return false; }
    }

    /**
     * Переключает телевизор на вход; false — ни один способ не запустился. На Xiaomi сначала идут их собственные вызовы:
     * обычный запрос Android там может открыть экран с ошибкой. На остальных — наоборот, сначала обычный запрос.
     * Fire OS и Яндекс ТВ обычный запрос уводят не туда (настройки антенны, фильм вместо входа), для них свои вызовы.
     * Если не запустилось ничего, вход показывается на экране самого лаунчера ({@link HdmiActivity}).
     */
    static boolean open(Context c, String id, int extraFlags) {
        final int flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK | extraFlags;
        android.net.Uri uri = null;
        try { uri = android.media.tv.TvContract.buildChannelUriForPassthroughInput(id); } catch (Throwable ignored) {}
        if (uri == null) return false;
        if (fireOs(c))      // обычный запрос здесь открывает настройки эфирного ТВ, поэтому он не пробуется вовсе
            return fireSwitch(c, id) || HdmiActivity.show(c, id, flags);
        if (yandex(c)) {    // тот же адрес входа, но со схемой live-tv: его принимает плеер источников Яндекса
            android.content.Intent live = new android.content.Intent(android.content.Intent.ACTION_VIEW,
                    uri.buildUpon().scheme("live-tv").build()).addFlags(flags);
            if (start(c, new android.content.Intent(live).setPackage(YANDEX_LIVE)) || start(c, live)) return true;
        }
        android.content.Intent plain = new android.content.Intent(android.content.Intent.ACTION_VIEW, uri).addFlags(flags);
        boolean xiaomi = xiaomi();
        if (!xiaomi && start(c, plain)) return true;
        int code = xiaomiCode(c, id);
        if (code != 0) {
            // так же, как приложения «HDMI 1…3» для Xiaomi: плееру внешних источников адрес указан прямо (компонент), с теми же флагами
            final int xf = flags | android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP | android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP
                    | android.content.Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS | android.content.Intent.FLAG_ACTIVITY_NO_HISTORY
                    | android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK;
            if (start(c, new android.content.Intent("com.xiaomi.mitv.tvplayer.EXTSRC_PLAY")
                    .setClassName("com.xiaomi.mitv.tvplayer", "com.xiaomi.mitv.tvplayer.ExternalSourceActivity").putExtra("input", code).addFlags(xf))) return true;
            if (start(c, new android.content.Intent("com.xiaomi.mitv.tvplayer.EXTSRC_PLAY").putExtra("input", code).addFlags(flags))) return true;
        }
        for (String[] s : INPUT_SCREENS)
            if (start(c, new android.content.Intent(plain).setClassName(s[0], s[1]))) return true;
        if (xiaomi && start(c, plain)) return true;
        return !id.startsWith(FAKE) && HdmiActivity.show(c, id, flags);
    }

    /**
     * Fire OS: служба Amazon переключает вход по его номеру в нумерации Amazon (не по номеру HW из идентификатора):
     * HDMI 1–4 → 2, 3, 4, 10; AV → 11, компонентный → 12, VGA → 13.
     */
    private static boolean fireSwitch(Context c, String id) {
        int code = 0;
        for (Entry e : list(c)) {
            if (!id.equals(e.id) && !id.equals(e.port)) continue;
            if (e.kind == Icons.SRC_HDMI) {
                int n = portNumber(e.label, e.port);
                code = n >= 1 && n <= 3 ? n + 1 : n == 4 ? 10 : 0;
            } else code = e.kind == Icons.SRC_AV ? 11 : e.kind == Icons.SRC_COMPONENT ? 12 : e.kind == Icons.SRC_VGA ? 13 : 0;
            break;
        }
        if (code == 0) return false;
        try {
            return c.startService(new android.content.Intent()
                    .setClassName("com.amazon.tv.inputpreference.service", "com.amazon.tv.inputpreference.service.KaminoInputSwitchService")
                    .putExtra("inputType", code)) != null;
        } catch (Throwable ignored) { return false; }
    }

    private static boolean start(Context c, android.content.Intent i) {
        try {
            c.startActivity(i);
            return true;
        } catch (Throwable ignored) { return false; }
    }

    /** Номер входа для плеера внешних источников Xiaomi: HDMI 1–4 → 23–26, AV → 2; 0 — не знаем. */
    private static int xiaomiCode(Context c, String id) {
        if (id != null && id.startsWith(FAKE)) {        // вход из запасного списка: номер порта записан в самом идентификаторе
            try { return 22 + Integer.parseInt(id.substring(FAKE.length())); } catch (Throwable ignored) { return 0; }
        }
        for (Entry e : list(c)) {
            if (!id.equals(e.id) && !id.equals(e.port)) continue;
            if (e.kind == Icons.SRC_AV) return 2;
            int n = e.kind == Icons.SRC_HDMI ? portNumber(e.label, e.port) : 0;
            return n >= 1 && n <= 4 ? 22 + n : 0;
        }
        return 0;
    }

    /** Номер в названии («HDMI 2» → 2); нет — число в конце идентификатора («…/HW5» → 5); иначе в конец списка. */
    private static int portNumber(String label, String id) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+)\\s*$").matcher(label == null ? "" : label.trim());
        if (m.find()) { try { return Integer.parseInt(m.group(1)); } catch (Throwable ignored) {} }
        m = java.util.regex.Pattern.compile("(\\d+)\\s*$").matcher(id == null ? "" : id);
        if (m.find()) { try { return Integer.parseInt(m.group(1)); } catch (Throwable ignored) {} }
        return 1000;
    }

    /** Номер порта HDMI без оглядки на имена, которые пользователь дал входам в ТВ: «HDMI N» в названии → номер порта из системы → число в идентификаторе. */
    private static int hdmiNumber(android.media.tv.TvInputInfo in, String own, String parent) {
        java.util.regex.Pattern pt = java.util.regex.Pattern.compile("^HDMI\\s*(\\d+)$", java.util.regex.Pattern.CASE_INSENSITIVE);
        for (String s : new String[]{own, parent}) {
            if (s == null) continue;
            java.util.regex.Matcher m = pt.matcher(s.trim());
            if (m.find()) { try { return Integer.parseInt(m.group(1)); } catch (Throwable ignored) {} }
        }
        try {
            Object info = android.media.tv.TvInputInfo.class.getMethod("getHdmiDeviceInfo").invoke(in);
            if (info != null) {
                int pid = (Integer) info.getClass().getMethod("getPortId").invoke(info);
                if (pid > 0) return pid;
            }
        } catch (Throwable ignored) {}
        return portNumber(null, in.getParentId() != null ? in.getParentId() : in.getId());
    }

    /** Название входа; пустая строка, если системе нечего показать (в том числе буквально «null»). */
    private static String rawLabel(Context c, android.media.tv.TvInputInfo in) {
        CharSequence cs = null;
        // у HDMI имя, заданное пользователем в настройках ТВ, игнорируем — нужен системный «HDMI N»
        if (in.getType() != android.media.tv.TvInputInfo.TYPE_HDMI) { try { if (android.os.Build.VERSION.SDK_INT >= 24) cs = in.loadCustomLabel(c); } catch (Throwable ignored) {} }
        if (cs == null || cs.length() == 0) { try { cs = in.loadLabel(c); } catch (Throwable ignored) {} }
        String s = cs == null ? "" : cs.toString().trim();
        return s.equalsIgnoreCase("null") ? "" : s;
    }

    /** Значок по типу разъёма; если система тип не сообщает (OTHER) — по названию. */
    private static int sourceIcon(android.media.tv.TvInputInfo in, String label) {
        switch (in.getType()) {
            case android.media.tv.TvInputInfo.TYPE_HDMI: return Icons.SRC_HDMI;
            case android.media.tv.TvInputInfo.TYPE_DISPLAY_PORT: return Icons.SRC_DP;
            case android.media.tv.TvInputInfo.TYPE_COMPOSITE: return Icons.SRC_AV;
            case android.media.tv.TvInputInfo.TYPE_SVIDEO: return Icons.SRC_SVIDEO;
            case android.media.tv.TvInputInfo.TYPE_COMPONENT: return Icons.SRC_COMPONENT;
            case android.media.tv.TvInputInfo.TYPE_VGA: return Icons.SRC_VGA;
            case android.media.tv.TvInputInfo.TYPE_DVI: return Icons.SRC_DVI;
            case android.media.tv.TvInputInfo.TYPE_SCART: return Icons.SRC_SCART;
            case android.media.tv.TvInputInfo.TYPE_TUNER: return Icons.SRC_TUNER;
            default: break;
        }
        String l = label.toLowerCase(java.util.Locale.ROOT);
        if (l.contains("hdmi")) return Icons.SRC_HDMI;
        if (l.contains("displayport") || l.matches(".*\\bdp\\b.*")) return Icons.SRC_DP;
        if (l.contains("component") || l.contains("ypbpr")) return Icons.SRC_COMPONENT;
        if (l.contains("composite") || l.contains("cvbs") || l.matches(".*\\bav\\s*\\d?\\b.*")) return Icons.SRC_AV;
        if (l.contains("vga") || l.matches(".*\\bpc\\b.*")) return Icons.SRC_VGA;
        if (l.contains("dvi")) return Icons.SRC_DVI;
        if (l.contains("scart")) return Icons.SRC_SCART;
        if (l.contains("atv") || l.contains("dtv") || l.contains("tuner") || l.contains("антенн") || l.contains("кабел") || l.contains("эфир")) return Icons.SRC_TUNER;
        // ни тип, ни название не помогли (вход подключённого устройства назван, например, «PlayStation», а тип — OTHER):
        // HDMI узнаётся по сведениям CEC или по идентификатору входа (…/HDMI400008), иначе он пропадал бы из списка
        if (in.getId().toLowerCase(java.util.Locale.ROOT).contains("hdmi")) return Icons.SRC_HDMI;
        try { if (android.media.tv.TvInputInfo.class.getMethod("getHdmiDeviceInfo").invoke(in) != null) return Icons.SRC_HDMI; } catch (Throwable ignored) {}
        return Icons.INPUT;
    }
}
