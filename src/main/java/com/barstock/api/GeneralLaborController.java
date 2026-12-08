package com.barstock.api;

import com.barstock.model.*;
import com.barstock.repository.*;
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
    private final TipEmployeeRepository employees; private final LaborTargetRepository targets; private final TipPeriodRepository periods; private final TipHoursRepository tipHours;
    public GeneralLaborController(TipEmployeeRepository employees,LaborTargetRepository targets,TipPeriodRepository periods,TipHoursRepository tipHours){this.employees=employees;this.targets=targets;this.periods=periods;this.tipHours=tipHours;}
    public record EmployeeInput(@NotBlank @Size(max=140) String name,@NotNull TipEmployee.Team team,@NotNull TipEmployee.Sector sector,@Size(max=120) String position,@Email @Size(max=180) String email,@Size(max=60) String phone,@DecimalMin("0") @Digits(integer=8,fraction=2) BigDecimal hourlyCost,boolean active){}
    @GetMapping("/employees") public List<TipEmployee> employees(){return employees.findAllByOrderByNameAsc();}
    @GetMapping("/employees/{id}") public TipEmployee employee(@PathVariable Long id){return employees.findById(id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Empleado inexistente"));}
    @PostMapping("/employees") @ResponseStatus(HttpStatus.CREATED) public TipEmployee create(@Valid @RequestBody EmployeeInput input){return employees.save(copy(new TipEmployee(),input));}
    @PutMapping("/employees/{id}") @Transactional public TipEmployee update(@PathVariable Long id,@Valid @RequestBody EmployeeInput input){
        TipEmployee employee=employees.findById(id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Empleado inexistente"));
        boolean usedInClosedPeriod=periods.findAll().stream().filter(p->p.getStatus()!=TipPeriod.Status.DRAFT).anyMatch(p->tipHours.findByPeriodId(p.getId()).stream().anyMatch(h->h.getEmployee().getId().equals(id)));
        if(usedInClosedPeriod&&(!employee.getName().equals(input.name().trim())||employee.getTeam()!=input.team()))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"No se puede cambiar el nombre o equipo de un empleado con repartos confirmados");
        return employees.save(copy(employee,input));
    }
    private TipEmployee copy(TipEmployee e,EmployeeInput i){e.setName(i.name().trim());e.setTeam(i.team());e.setSector(i.sector());e.setPosition(i.position());e.setEmail(i.email());e.setPhone(i.phone());e.setHourlyCost(i.hourlyCost());e.setActive(i.active());return e;}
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
