package com.erp.backend.tes;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.erp.backend.settings.CompanySettings;

class TesRulesTest {

    private static final CompanySettings.Agreement LAW = CompanySettings.defaultAgreement();

    private static TesRules.Entry entry(String date, String start, String end, String hours) {
        return new TesRules.Entry(LocalDate.parse(date), start == null ? null : LocalTime.parse(start), end == null ? null : LocalTime.parse(end), new BigDecimal(hours));
    }

    @Test
    void dailyOvertimeFirstTwoHoursThenTheRest() {
        var ten = TesRules.days(LAW, List.of(entry("2026-12-14", "07:00", "17:00", "10"))).get(0);
        assertThat(ten.normal()).isEqualByComparingTo("8");
        assertThat(ten.ot1()).isEqualByComparingTo("2");
        assertThat(ten.ot2()).isEqualByComparingTo("0");
        // Two entries on one day add up: 7 + 5 = 12 h -> 8 + 2 + 2.
        var twelve = TesRules.days(LAW, List.of(entry("2026-12-15", null, null, "7"), entry("2026-12-15", null, null, "5"))).get(0);
        assertThat(twelve.ot1()).isEqualByComparingTo("2");
        assertThat(twelve.ot2()).isEqualByComparingTo("2");
    }

    @Test
    void normalHoursOverTheWeekAreWeeklyOvertimeAndSaturdayIsMarked() {
        List<TesRules.Entry> week = new ArrayList<>();
        for (int day = 14; day <= 18; day++) week.add(entry("2026-12-" + day, null, null, "8"));
        week.add(entry("2026-12-19", null, null, "6"));
        var days = TesRules.days(LAW, week);
        var saturday = days.get(5);
        assertThat(saturday.weeklyOt()).isEqualByComparingTo("6");
        assertThat(saturday.normal()).isEqualByComparingTo("0");
        assertThat(saturday.saturday()).isEqualByComparingTo("6");
        assertThat(TesRules.total(days).weeklyOt()).isEqualByComparingTo("6");
        // A new week starts again from zero.
        var monday = TesRules.days(LAW, List.of(entry("2026-12-18", null, null, "8"), entry("2026-12-21", null, null, "8"))).get(1);
        assertThat(monday.weeklyOt()).isEqualByComparingTo("0");
    }

    @Test
    void eveningAndNightHoursFromTheClock() {
        var late = TesRules.days(LAW, List.of(entry("2026-12-14", "14:00", "20:00", "6"))).get(0);
        assertThat(late.evening()).isEqualByComparingTo("2");
        assertThat(late.night()).isEqualByComparingTo("0");
        var overnight = TesRules.days(LAW, List.of(entry("2026-12-14", "20:00", "02:00", "6"))).get(0);
        assertThat(overnight.evening()).isEqualByComparingTo("2");
        assertThat(overnight.night()).isEqualByComparingTo("4");
        var early = TesRules.days(LAW, List.of(entry("2026-12-14", "05:00", "13:00", "8"))).get(0);
        assertThat(early.night()).isEqualByComparingTo("1");
        // Without clock times there is nothing to place in the windows.
        assertThat(TesRules.days(LAW, List.of(entry("2026-12-14", null, null, "8"))).get(0).night()).isEqualByComparingTo("0");
    }

    @Test
    void sundaysAndChurchHolidaysButNotEves() {
        assertThat(TesRules.days(LAW, List.of(entry("2026-12-20", null, null, "4"))).get(0).sunday()).isEqualByComparingTo("4");
        assertThat(TesRules.days(LAW, List.of(entry("2026-12-25", null, null, "4"))).get(0).sunday()).isEqualByComparingTo("4");
        assertThat(TesRules.days(LAW, List.of(entry("2026-12-24", null, null, "4"))).get(0).sunday()).isEqualByComparingTo("0");
        assertThat(TesRules.isChurchHoliday(LocalDate.of(2027, 3, 26))).isTrue();  // Good Friday 2027
        assertThat(TesRules.isChurchHoliday(LocalDate.of(2027, 3, 29))).isTrue();  // Easter Monday
        assertThat(TesRules.isChurchHoliday(LocalDate.of(2027, 6, 26))).isTrue();  // Juhannuspäivä
        assertThat(TesRules.isChurchHoliday(LocalDate.of(2026, 10, 31))).isTrue(); // Pyhäinpäivä
        assertThat(TesRules.isChurchHoliday(LocalDate.of(2026, 12, 6))).isTrue();
        // Juhannuspäivä on a Saturday is holiday work, not Saturday work.
        var midsummer = TesRules.days(LAW, List.of(entry("2027-06-26", null, null, "5"))).get(0);
        assertThat(midsummer.saturday()).isEqualByComparingTo("0");
        assertThat(midsummer.sunday()).isEqualByComparingTo("5");
    }

    @Test
    void holidayMonthsByFourteenDaysOrThirtyFiveHours() {
        Map<LocalDate, BigDecimal> worked = new HashMap<>();
        // April 2026: 14 days of 4 h -> full by days.
        for (int d = 1; d <= 14; d++) worked.put(LocalDate.of(2026, 4, d), new BigDecimal("4"));
        // May 2026: 10 days of 4 h = 40 h -> full by hours.
        for (int d = 4; d <= 13; d++) worked.put(LocalDate.of(2026, 5, d), new BigDecimal("4"));
        // June 2026: 10 days of 3 h = 30 h -> not full.
        for (int d = 1; d <= 10; d++) worked.put(LocalDate.of(2026, 6, d), new BigDecimal("3"));
        // July 2026: 10 days worked and 5 days of sick leave (equal to work) -> 15 days, full.
        for (int d = 1; d <= 10; d++) worked.put(LocalDate.of(2026, 7, d), new BigDecimal("8"));
        Set<LocalDate> sick = Set.of(LocalDate.of(2026, 7, 13), LocalDate.of(2026, 7, 14), LocalDate.of(2026, 7, 15), LocalDate.of(2026, 7, 16), LocalDate.of(2026, 7, 17));
        var newcomer = TesRules.accrual(LAW, LocalDate.of(2026, 4, 1), LocalDate.of(2026, 7, 31), worked, sick, new BigDecimal("8"), LocalDate.of(2026, 4, 15));
        assertThat(newcomer.months()).extracting(TesRules.HolidayMonth::full).containsExactly(true, true, false, true);
        assertThat(newcomer.fullMonths()).isEqualTo(3);
        assertThat(newcomer.perMonth()).isEqualByComparingTo("2");
        assertThat(newcomer.earnedDays()).isEqualTo(6);
        // Employment a year old by the end of the credit year (31.3.2027): 2.5 days a month, 7.5 rounds up to 8.
        var longer = TesRules.accrual(LAW, LocalDate.of(2026, 4, 1), LocalDate.of(2026, 7, 31), worked, sick, new BigDecimal("8"), LocalDate.of(2025, 1, 10));
        assertThat(longer.perMonth()).isEqualByComparingTo("2.5");
        assertThat(longer.earnedDays()).isEqualTo(8);
        // Months before the employment began are not counted.
        var lateStart = TesRules.accrual(LAW, LocalDate.of(2026, 4, 1), LocalDate.of(2026, 7, 31), worked, sick, new BigDecimal("8"), LocalDate.of(2026, 6, 1));
        assertThat(lateStart.months()).hasSize(2);
    }

    @Test
    void holidayDaysTakenCountMondayToSaturdayButNotHolidays() {
        // 21.–27.12.2026: Mon–Wed count; Christmas Eve, Christmas Day, Boxing Day and Sunday do not.
        assertThat(TesRules.holidayDaysTaken(LocalDate.of(2026, 12, 21), LocalDate.of(2026, 12, 27))).isEqualTo(3);
        // A full week in July, Monday to Sunday: six days.
        assertThat(TesRules.holidayDaysTaken(LocalDate.of(2026, 7, 6), LocalDate.of(2026, 7, 12))).isEqualTo(6);
        assertThat(TesRules.creditYearStart(LocalDate.of(2027, 3, 31))).isEqualTo(LocalDate.of(2026, 4, 1));
        assertThat(TesRules.creditYearStart(LocalDate.of(2027, 4, 1))).isEqualTo(LocalDate.of(2027, 4, 1));
    }
}
