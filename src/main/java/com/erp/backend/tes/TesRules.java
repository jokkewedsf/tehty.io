package com.erp.backend.tes;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.MonthDay;
import java.time.YearMonth;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import com.erp.backend.settings.CompanySettings.Agreement;

/**
 * The collective agreement rules (TES) as arithmetic, without the database: pay supplements per day
 * from approved hours, and annual holiday accrual under the Annual Holidays Act. The values come from
 * the company's settings (Asetukset > Työehtosopimus).
 */
public final class TesRules {

    private TesRules() {
    }

    /** One time entry: the day, optional start and end (for evening and night hours) and the hours. */
    public record Entry(LocalDate date, LocalTime start, LocalTime end, BigDecimal hours) {
    }

    /**
     * One day's hours split by the rules: normal hours, daily overtime (first hours and the rest),
     * weekly overtime (normal hours over the weekly hours), and the hours that earn evening, night,
     * Saturday and Sunday/holiday supplements.
     */
    public record Day(LocalDate date, BigDecimal hours, BigDecimal normal, BigDecimal ot1, BigDecimal ot2, BigDecimal weeklyOt,
                      BigDecimal evening, BigDecimal night, BigDecimal saturday, BigDecimal sunday) {
    }

    private static final BigDecimal SIXTY = BigDecimal.valueOf(60);

    /** Days in date order, each split by the rules. Weekly overtime runs from Monday within the days given. */
    public static List<Day> days(Agreement a, Collection<Entry> entries) {
        Map<LocalDate, List<Entry>> byDate = new TreeMap<>();
        for (Entry e : entries) {
            if (e.hours() == null || e.hours().signum() <= 0) continue;
            byDate.computeIfAbsent(e.date(), (d) -> new ArrayList<>()).add(e);
        }
        List<Day> out = new ArrayList<>();
        LocalDate week = null;
        BigDecimal weekNormal = BigDecimal.ZERO;
        for (var item : byDate.entrySet()) {
            LocalDate date = item.getKey();
            LocalDate monday = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            if (!monday.equals(week)) {
                week = monday;
                weekNormal = BigDecimal.ZERO;
            }
            BigDecimal hours = BigDecimal.ZERO;
            BigDecimal evening = BigDecimal.ZERO;
            BigDecimal night = BigDecimal.ZERO;
            for (Entry e : item.getValue()) {
                hours = hours.add(e.hours());
                if (e.start() != null && e.end() != null) {
                    // Hours in a window, at most the entry's own hours (breaks are not placed on the clock).
                    evening = evening.add(min(e.hours(), inWindow(e.start(), e.end(), a.eveningStart(), a.eveningEnd())));
                    night = night.add(min(e.hours(), inWindow(e.start(), e.end(), a.nightStart(), a.nightEnd())));
                }
            }
            BigDecimal normal = min(hours, a.dailyHours());
            BigDecimal over = hours.subtract(normal);
            BigDecimal ot1 = min(over, a.overtimeFirstHours());
            BigDecimal ot2 = over.subtract(ot1);
            BigDecimal room = a.weeklyHours().subtract(weekNormal).max(BigDecimal.ZERO);
            BigDecimal weeklyOt = normal.subtract(min(normal, room));
            normal = normal.subtract(weeklyOt);
            weekNormal = weekNormal.add(normal);
            boolean holiday = date.getDayOfWeek() == DayOfWeek.SUNDAY || isChurchHoliday(date);
            out.add(new Day(date, scale(hours), scale(normal), scale(ot1), scale(ot2), scale(weeklyOt), scale(min(evening, hours)), scale(min(night, hours)),
                scale(!holiday && date.getDayOfWeek() == DayOfWeek.SATURDAY ? hours : BigDecimal.ZERO), scale(holiday ? hours : BigDecimal.ZERO)));
        }
        return out;
    }

    /** The sum of the days. */
    public static Day total(List<Day> days) {
        BigDecimal[] sum = new BigDecimal[9];
        java.util.Arrays.fill(sum, BigDecimal.ZERO);
        for (Day d : days) {
            BigDecimal[] v = {d.hours(), d.normal(), d.ot1(), d.ot2(), d.weeklyOt(), d.evening(), d.night(), d.saturday(), d.sunday()};
            for (int i = 0; i < v.length; i++) sum[i] = sum[i].add(v[i]);
        }
        return new Day(null, sum[0], sum[1], sum[2], sum[3], sum[4], sum[5], sum[6], sum[7], sum[8]);
    }

    /** Hours of the clock interval start–end (end before start: past midnight) inside the window from–to (may also pass midnight). */
    static BigDecimal inWindow(LocalTime start, LocalTime end, String from, String to) {
        int s = minutes(start);
        int e = minutes(end);
        if (e <= s) e += 1440;
        int ws = minutes(LocalTime.parse(from));
        int we = minutes(LocalTime.parse(to));
        if (we <= ws) we += 1440;
        int inside = 0;
        // The window on the day before, the same day and the next day covers every interval up to 24 h.
        for (int shift = -1440; shift <= 1440; shift += 1440) {
            inside += Math.max(0, Math.min(e, we + shift) - Math.max(s, ws + shift));
        }
        return BigDecimal.valueOf(inside).divide(SIXTY, 2, RoundingMode.HALF_UP);
    }

    // ---- annual holidays ----

    /** One month of the holiday credit year: days worked (or equal to work), hours, and whether it is a full month. */
    public record HolidayMonth(YearMonth month, int days, BigDecimal hours, boolean full) {
    }

    /** Holiday accrual over a holiday credit year (1.4.–31.3.) up to a date. */
    public record Accrual(LocalDate yearStart, LocalDate yearEnd, List<HolidayMonth> months, int fullMonths, BigDecimal perMonth, int earnedDays) {
    }

    /** The holiday credit year (lomanmääräytymisvuosi) that contains the date: 1 April to 31 March. */
    public static LocalDate creditYearStart(LocalDate date) {
        LocalDate april = LocalDate.of(date.getYear(), 4, 1);
        return date.isBefore(april) ? april.minusYears(1) : april;
    }

    /**
     * The days of holiday earned in the credit year starting {@code yearStart}, counting months up to
     * {@code asOf}. A month is full with 14 days of work (or of absence the law treats as work); a
     * month with fewer days counts when it has 35 hours. Each full month earns the agreement's days
     * per month, the longer rate once employment has lasted a year by 31 March; a fraction of a day
     * rounds up to a whole day.
     */
    public static Accrual accrual(Agreement a, LocalDate yearStart, LocalDate asOf, Map<LocalDate, BigDecimal> worked, Set<LocalDate> equated,
                                  BigDecimal dailyHours, LocalDate employmentStart) {
        LocalDate yearEnd = yearStart.plusYears(1).minusDays(1);
        LocalDate last = asOf.isBefore(yearEnd) ? asOf : yearEnd;
        boolean longService = employmentStart != null && !employmentStart.isAfter(yearEnd.minusYears(1));
        BigDecimal perMonth = longService ? a.holidayDaysLong() : a.holidayDays();
        List<HolidayMonth> months = new ArrayList<>();
        int full = 0;
        for (YearMonth m = YearMonth.from(yearStart); !m.atDay(1).isAfter(last); m = m.plusMonths(1)) {
            if (employmentStart != null && m.atEndOfMonth().isBefore(employmentStart)) continue;
            int days = 0;
            BigDecimal hours = BigDecimal.ZERO;
            for (LocalDate d = m.atDay(1); !d.isAfter(m.atEndOfMonth()) && !d.isAfter(last); d = d.plusDays(1)) {
                BigDecimal h = worked.getOrDefault(d, BigDecimal.ZERO);
                if (h.signum() > 0) {
                    days++;
                    hours = hours.add(h);
                } else if (equated.contains(d)) {
                    days++;
                    hours = hours.add(dailyHours);
                }
            }
            boolean isFull = days >= 14 || hours.compareTo(BigDecimal.valueOf(35)) >= 0;
            if (isFull) full++;
            months.add(new HolidayMonth(m, days, scale(hours), isFull));
        }
        int earned = perMonth.multiply(BigDecimal.valueOf(full)).setScale(0, RoundingMode.CEILING).intValue();
        return new Accrual(yearStart, yearEnd, months, full, perMonth, earned);
    }

    /** Holiday days taken: weekdays Monday to Saturday that are not public holidays (vuosiloma counts in arkipäivät). */
    public static int holidayDaysTaken(LocalDate from, LocalDate to) {
        int days = 0;
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            if (d.getDayOfWeek() != DayOfWeek.SUNDAY && !isChurchHoliday(d) && !isEve(d)) days++;
        }
        return days;
    }

    // ---- Finnish holidays ----

    /** Days paid like Sunday work: church holidays, May Day and Independence Day. */
    public static boolean isChurchHoliday(LocalDate d) {
        MonthDay md = MonthDay.from(d);
        if (Set.of(MonthDay.of(1, 1), MonthDay.of(1, 6), MonthDay.of(5, 1), MonthDay.of(12, 6), MonthDay.of(12, 25), MonthDay.of(12, 26)).contains(md)) return true;
        LocalDate easter = easter(d.getYear());
        if (d.equals(easter.minusDays(2)) || d.equals(easter) || d.equals(easter.plusDays(1)) || d.equals(easter.plusDays(39)) || d.equals(easter.plusDays(49))) return true;
        // Juhannuspäivä: the Saturday 20–26 June; pyhäinpäivä: the Saturday 31 October – 6 November.
        if (d.getDayOfWeek() == DayOfWeek.SATURDAY) {
            if (d.getMonthValue() == 6 && d.getDayOfMonth() >= 20 && d.getDayOfMonth() <= 26) return true;
            if ((d.getMonthValue() == 10 && d.getDayOfMonth() == 31) || (d.getMonthValue() == 11 && d.getDayOfMonth() <= 6)) return true;
        }
        return false;
    }

    /** Christmas Eve, Midsummer Eve and Easter Saturday: not counted as days of annual holiday (arkipäivä). */
    static boolean isEve(LocalDate d) {
        return MonthDay.from(d).equals(MonthDay.of(12, 24)) || d.equals(easter(d.getYear()).minusDays(1))
            || (d.getDayOfWeek() == DayOfWeek.FRIDAY && d.getMonthValue() == 6 && d.getDayOfMonth() >= 19 && d.getDayOfMonth() <= 25);
    }

    /** Easter Sunday (anonymous Gregorian algorithm). */
    static LocalDate easter(int year) {
        int a = year % 19;
        int b = year / 100;
        int c = year % 100;
        int d = b / 4;
        int e = b % 4;
        int f = (b + 8) / 25;
        int g = (b - f + 1) / 3;
        int h = (19 * a + b - d - g + 15) % 30;
        int i = c / 4;
        int k = c % 4;
        int l = (32 + 2 * e + 2 * i - h - k) % 7;
        int m = (a + 11 * h + 22 * l) / 451;
        int month = (h + l - 7 * m + 114) / 31;
        int day = ((h + l - 7 * m + 114) % 31) + 1;
        return LocalDate.of(year, month, day);
    }

    private static int minutes(LocalTime t) {
        return t.getHour() * 60 + t.getMinute();
    }

    private static BigDecimal min(BigDecimal a, BigDecimal b) {
        return a.compareTo(b) <= 0 ? a : b;
    }

    private static BigDecimal scale(BigDecimal v) {
        return v.setScale(2, RoundingMode.HALF_UP);
    }
}
