package com.barstock.tips;

import com.barstock.model.TipEmployee.Team;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class WeeklyTipAllocationTests {
    @Test
    void displayRoundingCannotOverpayTheTill() {
        var staff = List.of(p(1, Team.FLOOR, "5"), p(2, Team.FLOOR, "6"), p(3, Team.FLOOR, "6"),
                p(4, Team.KITCHEN, "8"));
        var result = WeeklyTipAllocation.calculate(bd("99.99"), staff);

        assertMoney("95", result.paid());
        assertMoney("4.99", result.remainder());
        assertMoney("25", result.shares().get(0).exact());  // Display only; not a €25 note basis.
        assertMoney("25", result.shares().get(0).paid());
        assertMoney("30", result.shares().get(1).paid());
        assertMoney("25", result.shares().get(2).paid());   // Equal remainders/hours, lower ID wins.
        assertMoney("15", result.shares().get(3).paid());
        assertTrue(result.errors().isEmpty());

        var reconstructed = WeeklyTipAllocation.reconstructLegacy(bd("99.99"), staff);
        assertMoney("100", reconstructed.paid());
        assertMoney("-0.01", reconstructed.remainder());
    }

    @Test
    void zeroAndCashBelowOneNoteStayInTheTill() {
        var staff = List.of(p(1, Team.FLOOR, "1"), p(2, Team.KITCHEN, "1"), p(3, Team.MANAGER, "18"));
        var zero = WeeklyTipAllocation.calculate(bd("0"), List.of());
        assertTrue(zero.errors().isEmpty());
        assertMoney("0", zero.remainder());
        var belowNote = WeeklyTipAllocation.calculate(bd("4.99"), staff);
        assertTrue(belowNote.errors().isEmpty());
        assertMoney("0", belowNote.paid());
        assertMoney("4.99", belowNote.remainder());

        var oneNote = WeeklyTipAllocation.calculate(bd("5"), staff);
        assertTrue(oneNote.errors().isEmpty());
        assertMoney("5", oneNote.paid());
        assertMoney("0", oneNote.remainder());
        assertMoney("0", oneNote.shares().get(2).paid());
    }

    @Test
    void rejectsPositivePoolsWithoutEligibleHours() {
        var result = WeeklyTipAllocation.calculate(bd("5"), List.of(p(1, Team.MANAGER, "10"), p(2, Team.KITCHEN, "0")));
        assertEquals(List.of("faltan horas de sala", "faltan horas de cocina"), result.errors());
        assertMoney("0", result.paid());
    }

    private static BigDecimal bd(String value) { return new BigDecimal(value); }

    private static WeeklyTipAllocation.Participant p(long id, Team team, String hours) {
        return new WeeklyTipAllocation.Participant(id, team, bd(hours));
    }

    private static void assertMoney(String expected, BigDecimal actual) {
        assertEquals(0, bd(expected).compareTo(actual), () -> "Expected " + expected + ", got " + actual);
    }
}
