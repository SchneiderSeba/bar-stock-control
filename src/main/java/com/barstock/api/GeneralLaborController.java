package com.barstock.api;

import com.barstock.model.*;
import com.barstock.repository.LaborTargetRepository;
import com.barstock.tips.EmployeeService;
import com.barstock.tenant.EmployeeAccounts;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.fasterxml.jackson.annotation.JsonInclude;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.math.BigDecimal;
import java.time.*;
import java.util.List;

@RestController @RequestMapping("/api/general")
public class GeneralLaborController {
    private final EmployeeService employees;
    private final LaborTargetRepository targets;

    public GeneralLaborController(EmployeeService employees, LaborTargetRepository targets) {
        this.employees = employees;
        this.targets = targets;
    }

    public record EmployeeInput(@NotBlank @Size(max = 140) String name, @NotNull TipEmployee.Team team,
            @NotNull TipEmployee.Sector sector, @Size(max = 120) String position, @Email @Size(max = 180) String email,
            @Size(max = 60) String phone, @DecimalMin("0") @Digits(integer = 8, fraction = 2) BigDecimal hourlyCost,
            boolean active, @Positive Long homeLocationId) {
        public EmployeeInput{email=email==null?null:email.strip();}
        public EmployeeInput(String name, TipEmployee.Team team, TipEmployee.Sector sector, String position, String email,
                             String phone, BigDecimal hourlyCost, boolean active){this(name,team,sector,position,email,phone,hourlyCost,active,null);}
        EmployeeService.Profile profile() {
            return new EmployeeService.Profile(sector, position, email, phone, hourlyCost, homeLocationId);
        }
    }

    @GetMapping("/employees/positions")
    public List<String> employeePositions(){return EmployeePosition.labels();}

    @GetMapping("/employees")
    public List<TipEmployee> employees() {
        return employees.list();
    }

    @GetMapping("/employees/{id}")
    public TipEmployee employee(@PathVariable Long id) {
        return employees.get(id);
    }

    public record EmployeeCreated(@JsonUnwrapped TipEmployee employee,
        @JsonInclude(JsonInclude.Include.NON_NULL) EmployeeAccounts.TemporaryCredentials temporaryCredentials){}
    @PostMapping("/employees")
    public ResponseEntity<EmployeeCreated> create(@Valid @RequestBody EmployeeInput input) {
        var result=employees.create(input.name(),input.team(),input.active(),input.profile());
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(new EmployeeCreated(result.employee(),result.temporaryCredentials()));
    }

    @PutMapping("/employees/{id}")
    public TipEmployee update(@PathVariable Long id, @Valid @RequestBody EmployeeInput input) {
        return employees.update(id, input.name(), input.team(), input.active(), input.profile());
    }

    public record TargetInput(@NotNull LaborTarget.PeriodType periodType,@NotNull LocalDate startDate,@NotNull @DecimalMin("0") @Digits(integer=8,fraction=2) BigDecimal expectedHours){}
    @GetMapping("/labor-targets") public List<LaborTarget> targets(@RequestParam LocalDate startDate,@RequestParam LocalDate endDate){
        if(endDate.isBefore(startDate)||endDate.isAfter(startDate.plusMonths(13)))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Rango inválido");
        return targets.findByStartDateBetweenOrderByStartDateAsc(startDate,endDate);
    }
    @PutMapping("/labor-targets") @Transactional public LaborTarget target(@Valid @RequestBody TargetInput input){
        LocalDate start=input.startDate();
        if(input.periodType()==LaborTarget.PeriodType.WEEK&&start.getDayOfWeek()!=DayOfWeek.MONDAY || input.periodType()==LaborTarget.PeriodType.MONTH&&start.getDayOfMonth()!=1)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"La semana comienza el lunes y el mes el día 1");
        LaborTarget value=targets.findByPeriodTypeAndStartDate(input.periodType(),start).orElseGet(LaborTarget::new);
        value.setPeriodType(input.periodType());value.setStartDate(start);value.setExpectedHours(input.expectedHours());return targets.save(value);
    }
}
