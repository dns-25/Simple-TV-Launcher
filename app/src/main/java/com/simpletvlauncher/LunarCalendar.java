package com.simpletvlauncher;

import java.util.Calendar;
import java.util.Date;

/** Vietnamese lunar dates using the standard new-moon and solar-longitude calculation. */
final class LunarCalendar {
    private static final double TIME_ZONE = 7.0;
    private static final double PI = Math.PI;
    private static final String[] CAN_VI = {"Giáp", "Ất", "Bính", "Đinh", "Mậu", "Kỷ", "Canh", "Tân", "Nhâm", "Quý"};
    private static final String[] CHI_VI = {"Tý", "Sửu", "Dần", "Mão", "Thìn", "Tỵ", "Ngọ", "Mùi", "Thân", "Dậu", "Tuất", "Hợi"};
    private static final String[] ELEMENTS = {"Дерево", "Огонь", "Земля", "Металл", "Вода"};
    private static final String[] ZODIAC = {"Крыса", "Бык", "Тигр", "Кролик", "Дракон", "Змея", "Лошадь", "Коза", "Обезьяна", "Петух", "Собака", "Свинья"};

    private LunarCalendar() {}

    static String format(Date date) {
        Calendar solar = Calendar.getInstance();
        solar.setTime(date);
        int[] lunar = convert(solar.get(Calendar.DAY_OF_MONTH), solar.get(Calendar.MONTH) + 1, solar.get(Calendar.YEAR));
        int can = (lunar[2] + 6) % 10;
        int chi = (lunar[2] + 8) % 12;
        String yearName = L.vi()
                ? CAN_VI[can] + " " + CHI_VI[chi]
                : L.t(ELEMENTS[can / 2]) + " " + L.t(ZODIAC[chi]);
        String leap = lunar[3] == 1 ? L.t(" (доп.)") : "";
        return (lunar[0] + "/" + lunar[1] + leap + " " + L.t("Лунный календарь") + " · " + yearName).toUpperCase(L.locale());
    }

    private static int[] convert(int day, int month, int year) {
        int dayNumber = jdFromDate(day, month, year);
        int k = (int) Math.floor((dayNumber - 2415021.076998695) / 29.530588853);
        int monthStart = newMoonDay(k + 1);
        if (monthStart > dayNumber) monthStart = newMoonDay(k);

        int a11 = lunarMonth11(year);
        int b11 = a11;
        int lunarYear;
        if (a11 >= monthStart) {
            lunarYear = year;
            a11 = lunarMonth11(year - 1);
        } else {
            lunarYear = year + 1;
            b11 = lunarMonth11(year + 1);
        }

        int lunarDay = dayNumber - monthStart + 1;
        int diff = (monthStart - a11) / 29;
        int lunarLeap = 0;
        int lunarMonth = diff + 11;
        if (b11 - a11 > 365) {
            int leapMonthDiff = leapMonthOffset(a11);
            if (diff >= leapMonthDiff) {
                lunarMonth = diff + 10;
                if (diff == leapMonthDiff) lunarLeap = 1;
            }
        }
        if (lunarMonth > 12) lunarMonth -= 12;
        if (lunarMonth >= 11 && diff < 4) lunarYear--;
        return new int[]{lunarDay, lunarMonth, lunarYear, lunarLeap};
    }

    private static int jdFromDate(int day, int month, int year) {
        int a = (14 - month) / 12;
        int y = year + 4800 - a;
        int m = month + 12 * a - 3;
        int jd = day + (153 * m + 2) / 5 + 365 * y + y / 4 - y / 100 + y / 400 - 32045;
        if (jd < 2299161) jd = day + (153 * m + 2) / 5 + 365 * y + y / 4 - 32083;
        return jd;
    }

    private static int newMoonDay(int k) {
        return (int) Math.floor(newMoon(k) + 0.5 + TIME_ZONE / 24);
    }

    private static double newMoon(int k) {
        double t = k / 1236.85;
        double t2 = t * t, t3 = t2 * t;
        double dr = PI / 180;
        double jd = 2415020.75933 + 29.53058868 * k + 0.0001178 * t2 - 0.000000155 * t3;
        jd += 0.00033 * Math.sin((166.56 + 132.87 * t - 0.009173 * t2) * dr);
        double m = 359.2242 + 29.10535608 * k - 0.0000333 * t2 - 0.00000347 * t3;
        double m1 = 306.0253 + 385.81691806 * k + 0.0107306 * t2 + 0.00001236 * t3;
        double f = 21.2964 + 390.67050646 * k - 0.0016528 * t2 - 0.00000239 * t3;
        double c = (0.1734 - 0.000393 * t) * Math.sin(m * dr)
                + 0.0021 * Math.sin(2 * m * dr) - 0.4068 * Math.sin(m1 * dr)
                + 0.0161 * Math.sin(2 * m1 * dr) - 0.0004 * Math.sin(3 * m1 * dr)
                + 0.0104 * Math.sin(2 * f * dr) - 0.0051 * Math.sin((m + m1) * dr)
                - 0.0074 * Math.sin((m - m1) * dr) + 0.0004 * Math.sin((2 * f + m) * dr)
                - 0.0004 * Math.sin((2 * f - m) * dr) - 0.0006 * Math.sin((2 * f + m1) * dr)
                + 0.0010 * Math.sin((2 * f - m1) * dr) + 0.0005 * Math.sin((2 * m1 + m) * dr);
        double deltaT = t < -11
                ? 0.001 + 0.000839 * t + 0.0002261 * t2 - 0.00000845 * t3 - 0.000000081 * t2 * t2
                : -0.000278 + 0.000265 * t + 0.000262 * t2;
        return jd + c - deltaT;
    }

    private static int sunLongitudeSector(int dayNumber) {
        double t = (dayNumber - 0.5 - TIME_ZONE / 24 - 2451545.0) / 36525;
        double t2 = t * t, dr = PI / 180;
        double m = 357.52910 + 35999.05030 * t - 0.0001559 * t2 - 0.00000048 * t2 * t;
        double l0 = 280.46645 + 36000.76983 * t + 0.0003032 * t2;
        double dl = (1.914600 - 0.004817 * t - 0.000014 * t2) * Math.sin(m * dr)
                + (0.019993 - 0.000101 * t) * Math.sin(2 * m * dr)
                + 0.000290 * Math.sin(3 * m * dr);
        double longitude = (l0 + dl) * dr;
        longitude -= 2 * PI * Math.floor(longitude / (2 * PI));
        return (int) Math.floor(longitude / PI * 6);
    }

    private static int lunarMonth11(int year) {
        int off = jdFromDate(31, 12, year) - 2415021;
        int k = (int) Math.floor(off / 29.530588853);
        int nm = newMoonDay(k);
        if (sunLongitudeSector(nm) >= 9) nm = newMoonDay(k - 1);
        return nm;
    }

    private static int leapMonthOffset(int a11) {
        int k = (int) Math.floor(0.5 + (a11 - 2415021.076998695) / 29.530588853);
        int last = 0, i = 1;
        int arc = sunLongitudeSector(newMoonDay(k + i));
        do {
            last = arc;
            i++;
            arc = sunLongitudeSector(newMoonDay(k + i));
        } while (arc != last && i < 14);
        return i - 1;
    }
}
