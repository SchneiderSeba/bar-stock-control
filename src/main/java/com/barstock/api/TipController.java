package com.barstock.api;

import com.barstock.model.TipEmployee;
import com.barstock.tips.EmployeeService;
import com.barstock.tips.TipPayoutService;
import com.barstock.tips.TipPayoutService.PeriodSummary;
import com.barstock.tips.TipPayoutService.PeriodView;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/tips")
public class TipController {
    private final EmployeeService employees;
    private final TipPayoutService payouts;

    public TipController(EmployeeService employees, TipPayoutService payouts) {
        this.employees = employees;
        this.payouts = payouts;
    }

    public record EmployeeInput(@NotBlank @Size(max = 140) String name, @NotNull TipEmployee.Team team, boolean active) {}
    public record PeriodInput(@NotNull LocalDate startDate) {}
    public record DayInput(@NotNull LocalDate day, @NotNull @DecimalMin("0") @Digits(integer = 10, fraction = 2) BigDecimal cash) {}
    public record HoursInput(@NotNull LocalDate day, @NotNull Long employeeId,
                             @NotNull @DecimalMin("0") @DecimalMax("24") @Digits(integer = 4, fraction = 2) BigDecimal hours) {}

    @GetMapping("/employees")
    public List<TipEmployee> employees() {
        return employees.list();
    }

    @PostMapping("/employees")
    @ResponseStatus(HttpStatus.CREATED)
    public TipEmployee createEmployee(@Valid @RequestBody EmployeeInput input) {
        return employees.create(input.name(), input.team(), input.active(), null).employee();
    }

    @PutMapping("/employees/{id}")
    public TipEmployee updateEmployee(@PathVariable Long id, @Valid @RequestBody EmployeeInput input) {
        return employees.update(id, input.name(), input.team(), input.active(), null);
    }

    @GetMapping("/periods")
    public List<PeriodView> periods() {
        return payouts.list();
    }

    @GetMapping("/periods/summary")
    public List<PeriodSummary> periodSummaries() {
        return payouts.summaries();
    }

    @GetMapping("/periods/{id}")
    public PeriodView period(@PathVariable Long id) {
        return payouts.detail(id);
    }

    @PostMapping("/periods")
    @ResponseStatus(HttpStatus.CREATED)
    public PeriodView createPeriod(@Valid @RequestBody PeriodInput input) {
        return payouts.create(input.startDate());
    }

    @PutMapping("/periods/{id}/days")
    public PeriodView setDay(@PathVariable Long id, @Valid @RequestBody DayInput input) {
        return payouts.setDay(id, input.day(), input.cash());
    }

    @PutMapping("/periods/{id}/hours")
    public PeriodView setHours(@PathVariable Long id, @Valid @RequestBody HoursInput input) {
        return payouts.setHours(id, input.day(), input.employeeId(), input.hours());
    }

    @PostMapping("/periods/{id}/import-shifts")
    public PeriodView importShifts(@PathVariable Long id) {
        return payouts.importShifts(id);
    }

    @PostMapping("/periods/{id}/confirm")
    public PeriodView confirm(@PathVariable Long id) {
        return payouts.confirm(id);
    }

    @PostMapping("/periods/{id}/pay")
    public PeriodView pay(@PathVariable Long id) {
        return payouts.pay(id);
    }
}
