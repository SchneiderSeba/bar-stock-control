package com.barstock.api;

import com.barstock.model.*;
import com.barstock.repository.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.math.*;
import java.time.LocalDate;
import java.util.List;

@RestController @RequestMapping("/api/general/shifts")
public class ShiftController {
    private final ShiftEntryRepository shifts;
    private final TipEmployeeRepository employees;
    public ShiftController(ShiftEntryRepository shifts,TipEmployeeRepository employees){this.shifts=shifts;this.employees=employees;}
    public record Input(@NotNull Long employeeId,@NotNull LocalDate day,@NotNull @DecimalMin("0") @DecimalMax("24") @Digits(integer=2,fraction=2) BigDecimal hours,@Size(max=250) String note) {}
    public record View(Long id,Long employeeId,String employeeName,LocalDate day,BigDecimal hours,String note) {}
    private View view(ShiftEntry shift){return new View(shift.getId(),shift.getEmployee().getId(),shift.getEmployee().getName(),shift.getDay(),shift.getHours(),shift.getNote());}
    @GetMapping public List<View> list(@RequestParam LocalDate startDate,@RequestParam LocalDate endDate){
        if(endDate.isBefore(startDate)||endDate.isAfter(startDate.plusDays(90)))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Selecciona un rango de hasta 91 días");
        return shifts.findByDayBetweenOrderByDayAscEmployeeNameAsc(startDate,endDate).stream().map(this::view).toList();
    }
    @PutMapping @Transactional public View upsert(@Valid @RequestBody Input input){
        TipEmployee employee=employees.findById(input.employeeId()).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Empleado inexistente"));
        ShiftEntry entry=shifts.findByEmployeeIdAndDay(input.employeeId(),input.day()).orElseGet(ShiftEntry::new);
        if(!employee.isActive()&&entry.getId()==null)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Empleado inactivo");
        entry.setEmployee(employee);entry.setDay(input.day());entry.setHours(input.hours().setScale(2,RoundingMode.UNNECESSARY));entry.setNote(input.note()==null?null:input.note().trim());
        return view(shifts.save(entry));
    }
}
