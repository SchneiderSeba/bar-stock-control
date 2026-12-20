package com.barstock.tips;

import com.barstock.model.TipEmployee.Team;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class WeeklyTipAllocation {
    private static final BigDecimal ZERO = new BigDecimal("0.00");
    private static final BigDecimal NOTE = new BigDecimal("5.00");
    private static final BigDecimal KITCHEN_SHARE = new BigDecimal("0.15");

    private WeeklyTipAllocation() {}

    public record Participant(long employeeId, Team team, BigDecimal hours) {}
    public record Share(long employeeId, BigDecimal hours, BigDecimal exact, BigDecimal paid) {}
    public record Result(BigDecimal cash, BigDecimal floorPool, BigDecimal kitchenPool,
                         BigDecimal paid, BigDecimal remainder, List<Share> shares, List<String> errors) {}

    /** A rational remainder kept exact until presentation; ratios compare by cross multiplication. */
    private record Allocation(Participant person, BigDecimal exact, BigDecimal base,
                              BigDecimal remainderNumerator, BigDecimal divisor) {
        private int compareRemainder(Allocation other) {
            return remainderNumerator.multiply(other.divisor).compareTo(other.remainderNumerator.multiply(divisor));
        }
    }

    public static Result calculate(BigDecimal cash, List<Participant> participants) {
        return calculate(cash, participants, false);
    }

    /** Read compatibility for closed periods that predate stored snapshots; never used for drafts. */
    static Result reconstructLegacy(BigDecimal cash, List<Participant> participants) {
        return calculate(cash, participants, true);
    }

    private static Result calculate(BigDecimal cash, List<Participant> participants, boolean legacy) {
        BigDecimal kitchen = cash.multiply(KITCHEN_SHARE).setScale(2, RoundingMode.HALF_UP);
        BigDecimal floor = cash.subtract(kitchen);
        BigDecimal floorHours = hoursFor(Team.FLOOR, participants);
        BigDecimal kitchenHours = hoursFor(Team.KITCHEN, participants);
        List<String> errors = new ArrayList<>();
        if (floor.signum() > 0 && floorHours.signum() == 0) errors.add("faltan horas de sala");
        if (kitchen.signum() > 0 && kitchenHours.signum() == 0) errors.add("faltan horas de cocina");

        List<Allocation> allocations = participants.stream()
                .map(p -> allocate(p, p.team() == Team.KITCHEN ? kitchen : floor,
                        p.team() == Team.KITCHEN ? kitchenHours : floorHours, legacy))
                .toList();
        List<Allocation> ranked = allocations.stream()
                .filter(a -> a.person().team() != Team.MANAGER && a.person().hours().signum() > 0)
                .filter(a -> legacy || (a.person().team() == Team.FLOOR ? floor : kitchen).signum() > 0)
                .sorted(ranking())
                .toList();
        BigDecimal paid = allocations.stream().map(Allocation::base).reduce(ZERO, BigDecimal::add);
        BigDecimal budget = cash.divideToIntegralValue(NOTE).multiply(NOTE);
        var extra = new java.util.HashSet<Long>();
        for (Allocation candidate : ranked) {
            if (paid.add(NOTE).compareTo(budget) > 0) break;
            paid = paid.add(NOTE);
            extra.add(candidate.person().employeeId());
        }
        List<Share> shares = allocations.stream().map(a -> new Share(a.person().employeeId(), a.person().hours(),
                a.exact(), extra.contains(a.person().employeeId()) ? a.base().add(NOTE) : a.base())).toList();
        BigDecimal remainder = cash.subtract(paid);
        if (!legacy && errors.isEmpty() && !reconciles(cash, paid, remainder, shares.stream().map(Share::paid).toList())) {
            errors.add("el reparto no cuadra con el efectivo disponible");
        }
        return new Result(cash, floor, kitchen, paid, remainder, shares, List.copyOf(errors));
    }

    private static Allocation allocate(Participant person, BigDecimal pool, BigDecimal totalHours, boolean legacy) {
        if (person.team() == Team.MANAGER || totalHours.signum() == 0) {
            return new Allocation(person, ZERO, ZERO, ZERO, BigDecimal.ONE);
        }
        BigDecimal numerator = pool.multiply(person.hours());
        BigDecimal shown = numerator.divide(totalHours, 2, RoundingMode.HALF_UP);
        BigDecimal divisor = totalHours;
        if (legacy) {
            numerator = shown;
            divisor = BigDecimal.ONE;
        }
        BigDecimal base = numerator.divideToIntegralValue(divisor.multiply(NOTE)).multiply(NOTE);
        return new Allocation(person, shown, base, numerator.subtract(base.multiply(divisor)), divisor);
    }

    private static BigDecimal hoursFor(Team team, List<Participant> participants) {
        return participants.stream().filter(p -> p.team() == team).map(Participant::hours).reduce(ZERO, BigDecimal::add);
    }

    private static Comparator<Allocation> ranking() {
        Comparator<Allocation> remainderDescending = (a, b) -> b.compareRemainder(a);
        return remainderDescending.thenComparing((a, b) -> b.person().hours().compareTo(a.person().hours()))
                .thenComparingLong(a -> a.person().employeeId());
    }

    static boolean reconciles(BigDecimal cash, BigDecimal paid, BigDecimal remainder, List<BigDecimal> payments) {
        return payments.stream().allMatch(amount -> amount.signum() >= 0 && amount.remainder(NOTE).signum() == 0)
                && payments.stream().reduce(ZERO, BigDecimal::add).compareTo(paid) == 0
                && paid.add(remainder).compareTo(cash) == 0 && remainder.signum() >= 0 && remainder.compareTo(NOTE) < 0;
    }
}
