package com.simpletvlauncher;

import android.content.Context;

import java.util.ArrayList;
import java.util.List;

/** Входы телевизора (HDMI, AV и другие разъёмы) с названиями и значками: общий список для кнопки источника и настроек. */
final class Inputs {
    private Inputs() {}

    static final class Entry {
        final String id, label, subtitle;
        final String port;      // что запоминать для автопереключения: у входа CEC-устройства это сам порт, он не пропадает, когда устройство выключено
        final int kind;         // значок: Icons.SRC_*

        Entry(String id, String port, String label, int kind, String subtitle) { this.id = id; this.port = port; this.label = label; this.kind = kind; this.subtitle = subtitle; }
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
                    try { if (i.isHidden(c)) continue; } catch (Throwable ignored) {}        // скрытые в настройках ТВ входы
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
                    int kind = sourceIcon(i, lb);
                    String subtitle = kind == Icons.SRC_HDMI
                            ? hdmiSubtitle(c, tm, i, lb, labelById.get(i.getId()), labelById.get(parent)) : null;
                    res.add(new Entry(i.getId(), parent != null && ids.contains(parent) ? parent : i.getId(), lb, kind, subtitle));
                }
            }
        } catch (Throwable ignored) {}
        return res;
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
        if (in.getType() != android.media.tv.TvInputInfo.TYPE_HDMI) { try { cs = in.loadCustomLabel(c); } catch (Throwable ignored) {} }
        if (cs == null || cs.length() == 0) { try { cs = in.loadLabel(c); } catch (Throwable ignored) {} }
        String s = cs == null ? "" : cs.toString().trim();
        return s.equalsIgnoreCase("null") ? "" : s;
    }

    private static String hdmiSubtitle(Context c, android.media.tv.TvInputManager manager, android.media.tv.TvInputInfo input,
                                String portLabel, String reportedLabel, String parentLabel) {
        String parentId = input.getParentId();
        if (parentId != null && !reportedLabel.equalsIgnoreCase(parentLabel)
                && !reportedLabel.matches("(?i)(Playback|Recorder|Tuner|Device)_?[0-9]+")
                && !reportedLabel.isEmpty() && !reportedLabel.equalsIgnoreCase(portLabel)) {
            return reportedLabel;
        }
        String custom = customInputSubtitle(c, input, portLabel);
        if (custom != null || parentId == null) return custom;
        return customInputSubtitle(c, manager.getTvInputInfo(parentId), portLabel);
    }

    private static String customInputSubtitle(Context c, android.media.tv.TvInputInfo input, String portLabel) {
        if (input == null) return null;
        try {
            CharSequence label = input.loadCustomLabel(c);
            if (label == null) return null;
            String name = label.toString().trim();
            return name.isEmpty() || name.equalsIgnoreCase("null") || name.equalsIgnoreCase(portLabel) ? null : name;
        } catch (SecurityException e) {
            return null;
        }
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
        return Icons.INPUT;
    }
}
