package com.barstock;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

import com.barstock.service.BusinessCalendar;
import org.junit.jupiter.api.Test;

class BusinessCalendarTests {
    private static BusinessCalendar at(String instant) {
        return new BusinessCalendar(Clock.fixed(Instant.parse(instant), ZoneOffset.UTC));
    }

    @Test
    void summerMidnightInDublinStartsTheNextBusinessDayOnSundayEveningUtc() {
        assertEquals(LocalDate.parse("2026-07-12"), at("2026-07-12T22:59:59Z").today());
        var monday = at("2026-07-12T23:00:00Z");
        assertEquals(LocalDate.parse("2026-07-13"), monday.today());
        assertEquals(LocalDate.parse("2026-07-13"), monday.weekStart(monday.today()));
    }

    @Test
    void winterMidnightAndWeeksAcrossYearsUseTheBusinessCalendar() {
        assertEquals(LocalDate.parse("2026-12-31"), at("2026-12-31T23:59:59Z").today());
        var january = at("2027-01-01T00:00:00Z");
        assertEquals(LocalDate.parse("2027-01-01"), january.today());
        assertEquals(LocalDate.parse("2026-12-28"), january.weekStart(LocalDate.parse("2027-01-03")));
        assertEquals(LocalDate.parse("2027-01-04"), january.weekStart(LocalDate.parse("2027-01-04")));
    }
}
