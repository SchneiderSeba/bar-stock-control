package com.barstock.api;

import com.barstock.model.PlannedShift;
import com.barstock.model.TipEmployee;
import com.barstock.repository.PlannedShiftRepository;
import com.barstock.repository.TipEmployeeRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.time.*;
import java.util.List;
import java.util.Objects;

@RestController
@RequestMapping("/api/general/planned-shifts")
public class PlannedShiftController {
    private static final ZoneId ZONE=ZoneId.of("Europe/Dublin");
    private final PlannedShiftRepository plans;
    private final TipEmployeeRepository employees;
    public PlannedShiftController(PlannedShiftRepository plans, TipEmployeeRepository employees){
        this.plans=plans; this.employees=employees;
    }
    public record Input(@NotNull @Positive Long employeeId,@NotNull LocalDateTime startsAt,@NotNull LocalDateTime endsAt,
                        @Size(max=250) String note,@PositiveOrZero Long version) {}
    public record View(Long id,Long version,Long employeeId,String employeeName,LocalDateTime startsAt,LocalDateTime endsAt,long plannedMinutes,String note) {}
    private View view(PlannedShift p){
        return new View(p.getId(),p.getVersion(),p.getEmployee().getId(),p.getEmployee().getName(),p.getStartsAt(),p.getEndsAt(),Duration.between(p.getStartsAt(),p.getEndsAt()).toMinutes(),p.getNote());
    }
    @GetMapping @Transactional(readOnly=true)
    public List<View> list(@RequestParam LocalDate startDate,@RequestParam LocalDate endDate){
        if(endDate.isBefore(startDate)||endDate.isAfter(startDate.plusDays(90)))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Selecciona un rango de hasta 91 días");
        return plans.findByStartsAtGreaterThanEqualAndStartsAtLessThanOrderByStartsAtAscIdAsc(startDate.atStartOfDay(),endDate.plusDays(1).atStartOfDay()).stream().map(this::view).toList();
    }
    @PostMapping @ResponseStatus(HttpStatus.CREATED) @Transactional
    public View create(@Valid @RequestBody Input input){
        return write(null,input);
    }
    @PutMapping("/{id}") @Transactional
    public View update(@PathVariable Long id,@Valid @RequestBody Input input){
        return write(id,input);
    }
    private TipEmployee lock(Long employeeId){
        return employees.findLockedById(employeeId).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Empleado inexistente"));
    }
    private PlannedShift existing(Long id,Long employeeId,Long version){
        PlannedShift plan=plans.findById(id).filter(p->p.getEmployee().getId().equals(employeeId))
            .orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Turno planificado inexistente"));
        if(!Objects.equals(plan.getVersion(),version))
            throw new ResponseStatusException(HttpStatus.CONFLICT,"El turno cambió; recarga antes de editarlo");
        return plan;
    }
    private View write(Long id,Input input){
        LocalDateTime start=input.startsAt(), end=input.endsAt();
        if(!end.isAfter(start)||end.isAfter(start.plusDays(1))||start.getSecond()!=0||end.getSecond()!=0||start.getNano()!=0||end.getNano()!=0)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"El intervalo debe durar entre 1 minuto y 24 horas");
        if(ZONE.getRules().getValidOffsets(start).isEmpty()||ZONE.getRules().getValidOffsets(end).isEmpty())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Hora local inexistente por el cambio de horario de Dublín");
        TipEmployee employee=lock(input.employeeId());
        if(!employee.isActive())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Empleado inactivo; solo se puede retirar su planificación existente");
        PlannedShift plan=id==null?new PlannedShift():existing(id,input.employeeId(),input.version());
        // Lock the employee row before checking overlap: concurrent writes for this employee serialize.
        if(plans.findByEmployeeIdAndStartsAtLessThanAndEndsAtGreaterThan(input.employeeId(),end,start).stream().anyMatch(other->!other.getId().equals(id)))
            throw new ResponseStatusException(HttpStatus.CONFLICT,"El intervalo se solapa con otro turno planificado");
        plan.setEmployee(employee); plan.setStartsAt(start); plan.setEndsAt(end); plan.setNote(input.note()==null?null:input.note().trim());
        return view(plans.saveAndFlush(plan));
    }
    @DeleteMapping("/{id}") @Transactional
    public View delete(@PathVariable Long id,@RequestParam Long employeeId,@RequestParam Long version){
        lock(employeeId);
        PlannedShift plan=existing(id,employeeId,version);
        View result=view(plan);
        plans.delete(plan);
        return result;
    }
}
