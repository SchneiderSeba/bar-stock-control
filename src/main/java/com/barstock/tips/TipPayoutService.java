package com.barstock.tips;

import com.barstock.model.ShiftEntry;
import com.barstock.model.TipDay;
import com.barstock.model.TipEmployee;
import com.barstock.model.TipHours;
import com.barstock.model.TipPeriod;
import com.barstock.repository.ShiftEntryRepository;
import com.barstock.repository.TipDayRepository;
import com.barstock.repository.TipEmployeeRepository;
import com.barstock.repository.TipHoursRepository;
import com.barstock.repository.TipPeriodRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class TipPayoutService {
    private static final BigDecimal ZERO = new BigDecimal("0.00");
    private static final String LEGACY_VERSION = "legacy-notes-v1";
    private static final String PRECISE_VERSION = "precise-notes-v2";
    private final TipEmployeeRepository employees;
    private final TipPeriodRepository periods;
    private final TipDayRepository days;
    private final TipHoursRepository hours;
    private final ShiftEntryRepository actualShifts;
    private final ObjectMapper json;
    private final TipPeriodCreationGuard creationGuard;

    public TipPayoutService(TipEmployeeRepository employees, TipPeriodRepository periods, TipDayRepository days,
                            TipHoursRepository hours, ShiftEntryRepository actualShifts, ObjectMapper json,
                            TipPeriodCreationGuard creationGuard) {
        this.employees = employees;
        this.periods = periods;
        this.days = days;
        this.hours = hours;
        this.actualShifts = actualShifts;
        this.json = json;
        this.creationGuard = creationGuard;
    }

    public record DayView(LocalDate day, BigDecimal cash) {}
    public record HoursView(LocalDate day, Long employeeId, BigDecimal hours) {}
    public record Payout(Long employeeId, String name, TipEmployee.Team team, BigDecimal week1Hours, BigDecimal week2Hours,
                         BigDecimal week1Exact, BigDecimal week2Exact, BigDecimal week1Cash, BigDecimal week2Cash) {}
    public record Week(BigDecimal cash, BigDecimal floorPool, BigDecimal kitchenPool, BigDecimal rounded, BigDecimal remainder) {}
    public record PeriodSummary(Long id, LocalDate startDate, TipPeriod.Status status) {}
    public record PeriodView(Long id, LocalDate startDate, TipPeriod.Status status, List<DayView> days, List<HoursView> hours,
                             Week week1, Week week2, List<Payout> payouts, List<String> errors,
                             String calculationVersion, boolean reconstructed) {}

    /** Immutable amounts and employee information, independent of status transitions. */
    private record Calculation(Week week1, Week week2, List<Payout> payouts, List<String> errors,
                               String calculationVersion, boolean reconstructed) {}
    private record PeriodInputs(List<TipDay> days, List<TipHours> hours) {}

    @Transactional(readOnly = true)
    public List<PeriodView> list() {
        return periods.findAllByOrderByStartDateDesc().stream().map(this::read).toList();
    }

    @Transactional(readOnly = true)
    public List<PeriodSummary> summaries() {
        return periods.findHeaders().stream()
                .map(p -> new PeriodSummary(p.getId(), p.getStartDate(), p.getStatus()))
                .toList();
    }

    @Transactional(readOnly = true)
    public PeriodView detail(Long id) {
        return read(periods.findById(id).orElseThrow(() -> missing("Período")));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PeriodView create(LocalDate startDate) {
        if (startDate.getDayOfWeek() != DayOfWeek.MONDAY) throw bad("El período debe comenzar un lunes");
        creationGuard.acquire();
        // Another 14-day period overlaps exactly when its start lies in this inclusive range.
        if (periods.existsByStartDateBetween(startDate.minusDays(13), startDate.plusDays(13)))
            throw bad("El período se superpone con otro");
        TipPeriod period = new TipPeriod();
        period.setStartDate(startDate);
        return read(periods.save(period));
    }

    @Transactional
    public PeriodView setDay(Long id, LocalDate day, BigDecimal cash) {
        TipPeriod period = draft(id);
        checkDay(period, day);
        TipDay value = days.findByPeriodIdAndDay(id, day).orElseGet(TipDay::new);
        value.setPeriod(period);
        value.setDay(day);
        value.setCash(cash.setScale(2, RoundingMode.UNNECESSARY));
        days.save(value);
        return read(period);
    }

    @Transactional
    public PeriodView setHours(Long id, LocalDate day, Long employeeId, BigDecimal value) {
        TipPeriod period = draft(id);
        checkDay(period, day);
        TipEmployee employee = employees.findById(employeeId).orElseThrow(() -> missing("Empleado"));
        TipHours entry = hours.findByPeriodIdAndEmployeeIdAndDay(id, employeeId, day).orElseGet(TipHours::new);
        entry.setPeriod(period);
        entry.setDay(day);
        entry.setEmployee(employee);
        entry.setHours(value.setScale(2, RoundingMode.UNNECESSARY));
        hours.save(entry);
        return read(period);
    }

    @Transactional
    public PeriodView importShifts(Long id) {
        TipPeriod period = draft(id);
        for (ShiftEntry entry : actualShifts.findByDayBetweenOrderByDayAscEmployeeNameAsc(period.getStartDate(), end(period))) {
            if (entry.getHours().signum() == 0
                    || hours.findByPeriodIdAndEmployeeIdAndDay(id, entry.getEmployee().getId(), entry.getDay()).isPresent()) continue;
            TipHours value = new TipHours();
            value.setPeriod(period);
            value.setEmployee(entry.getEmployee());
            value.setDay(entry.getDay());
            value.setHours(entry.getHours());
            hours.save(value);
        }
        return read(period);
    }

    @Transactional
    public PeriodView confirm(Long id) {
        TipPeriod period = draft(id);
        // Same locks as employee edits; acquire in stable order if periods have staff in common.
        for (Long employeeId : hours.findEmployeeIdsForClosing(id)) {
            employees.findLockedById(employeeId).orElseThrow(() -> missing("Empleado"));
        }
        PeriodInputs inputs = inputs(period);
        Calculation calculation = calculate(period, inputs, false);
        if (!calculation.errors().isEmpty()) throw bad(String.join("; ", calculation.errors()));
        period.setPayoutSnapshot(encode(calculation));
        period.setStatus(TipPeriod.Status.CONFIRMED);
        return view(period, inputs, calculation);
    }

    @Transactional
    public PeriodView pay(Long id) {
        TipPeriod period = locked(id);
        if (period.getStatus() != TipPeriod.Status.CONFIRMED) throw bad("Confirma el reparto antes de marcarlo como pagado");
        PeriodInputs inputs = inputs(period);
        Calculation calculation = result(period, inputs);
        // Preserve the historical view, but do not newly record a payment with an invalid reconstructed amount.
        if (calculation.reconstructed() && (!calculation.errors().isEmpty()
                || !reconciles(calculation.week1(), calculation.payouts(), Payout::week1Cash)
                || !reconciles(calculation.week2(), calculation.payouts(), Payout::week2Cash))) {
            throw bad("El reparto histórico no cuadra con la caja. Revisá el comprobante antes de marcarlo como pagado");
        }
        if (period.getPayoutSnapshot() == null) period.setPayoutSnapshot(encode(calculation));
        period.setStatus(TipPeriod.Status.PAID);
        return view(period, inputs, calculation);
    }

    private TipPeriod locked(Long id) {
        return periods.findLockedById(id).orElseThrow(() -> missing("Período"));
    }

    private TipPeriod draft(Long id) {
        TipPeriod period = locked(id);
        if (period.getStatus() != TipPeriod.Status.DRAFT) throw bad("El período confirmado no se puede editar");
        return period;
    }

    private PeriodView read(TipPeriod period) {
        PeriodInputs inputs = inputs(period);
        return view(period, inputs, result(period, inputs));
    }

    private PeriodInputs inputs(TipPeriod period) {
        return new PeriodInputs(days.findByPeriodId(period.getId()), hours.findByPeriodId(period.getId()));
    }

    private Calculation result(TipPeriod period, PeriodInputs inputs) {
        if (period.getPayoutSnapshot() == null) {
            return calculate(period, inputs, period.getStatus() != TipPeriod.Status.DRAFT);
        }
        try {
            return json.readValue(period.getPayoutSnapshot(), Calculation.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("No se pudo leer el reparto confirmado " + period.getId(), e);
        }
    }

    private String encode(Calculation calculation) {
        try {
            return json.writeValueAsString(calculation);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("No se pudo registrar el reparto confirmado", e);
        }
    }

    private static PeriodView view(TipPeriod period, PeriodInputs inputs, Calculation calculation) {
        return new PeriodView(period.getId(), period.getStartDate(), period.getStatus(),
                inputs.days().stream().map(d -> new DayView(d.getDay(), d.getCash())).toList(),
                inputs.hours().stream().map(h -> new HoursView(h.getDay(), h.getEmployee().getId(), h.getHours())).toList(),
                calculation.week1(), calculation.week2(), calculation.payouts(), calculation.errors(),
                calculation.calculationVersion(), calculation.reconstructed());
    }

    private static Calculation calculate(TipPeriod period, PeriodInputs inputs, boolean legacy) {
        Map<Long, TipEmployee> people = new TreeMap<>();
        inputs.hours().forEach(h -> people.put(h.getEmployee().getId(), h.getEmployee()));
        LocalDate start = period.getStartDate();
        var week1 = calculateWeek(inputs, people, start, legacy);
        var week2 = calculateWeek(inputs, people, start.plusWeeks(1), legacy);
        Map<Long, WeeklyTipAllocation.Share> first = index(week1);
        Map<Long, WeeklyTipAllocation.Share> second = index(week2);
        List<Payout> payouts = people.values().stream().map(person -> payout(person, first, second)).toList();
        List<String> errors = new ArrayList<>();
        week1.errors().forEach(error -> errors.add("Semana 1: " + error));
        week2.errors().forEach(error -> errors.add("Semana 2: " + error));
        return new Calculation(week(week1), week(week2), payouts, List.copyOf(errors),
                legacy ? LEGACY_VERSION : PRECISE_VERSION, legacy);
    }

    private static WeeklyTipAllocation.Result calculateWeek(PeriodInputs inputs, Map<Long, TipEmployee> people,
                                                             LocalDate start, boolean legacy) {
        LocalDate endExclusive = start.plusWeeks(1);
        BigDecimal cash = inputs.days().stream().filter(d -> within(d.getDay(), start, endExclusive))
                .map(TipDay::getCash).reduce(ZERO, BigDecimal::add);
        Map<Long, BigDecimal> staffHours = new TreeMap<>();
        inputs.hours().stream().filter(h -> within(h.getDay(), start, endExclusive))
                .forEach(h -> staffHours.merge(h.getEmployee().getId(), h.getHours(), BigDecimal::add));
        List<WeeklyTipAllocation.Participant> participants = staffHours.entrySet().stream()
                .map(e -> new WeeklyTipAllocation.Participant(e.getKey(), people.get(e.getKey()).getTeam(), e.getValue()))
                .toList();
        return legacy ? WeeklyTipAllocation.reconstructLegacy(cash, participants) : WeeklyTipAllocation.calculate(cash, participants);
    }

    private static Map<Long, WeeklyTipAllocation.Share> index(WeeklyTipAllocation.Result result) {
        return result.shares().stream().collect(Collectors.toMap(WeeklyTipAllocation.Share::employeeId, Function.identity()));
    }

    private static Payout payout(TipEmployee person, Map<Long, WeeklyTipAllocation.Share> first,
                                 Map<Long, WeeklyTipAllocation.Share> second) {
        Long id = person.getId();
        var empty = new WeeklyTipAllocation.Share(id, ZERO, ZERO, ZERO);
        var a = first.getOrDefault(id, empty);
        var b = second.getOrDefault(id, empty);
        return new Payout(id, person.getName(), person.getTeam(), a.hours(), b.hours(), a.exact(), b.exact(), a.paid(), b.paid());
    }

    private static boolean reconciles(Week week, List<Payout> payouts, Function<Payout, BigDecimal> payment) {
        return WeeklyTipAllocation.reconciles(week.cash(), week.rounded(), week.remainder(),
                payouts.stream().map(payment).toList());
    }

    private static Week week(WeeklyTipAllocation.Result result) {
        return new Week(result.cash(), result.floorPool(), result.kitchenPool(), result.paid(), result.remainder());
    }

    private static boolean within(LocalDate value, LocalDate start, LocalDate endExclusive) {
        return !value.isBefore(start) && value.isBefore(endExclusive);
    }

    private static LocalDate end(TipPeriod period) {
        return period.getStartDate().plusDays(13);
    }

    private static void checkDay(TipPeriod period, LocalDate day) {
        if (day.isBefore(period.getStartDate()) || day.isAfter(end(period))) throw bad("La fecha debe pertenecer al período");
    }

    private static ResponseStatusException bad(String reason) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, reason);
    }

    private static ResponseStatusException missing(String what) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, what + " inexistente");
    }
}
