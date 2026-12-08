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
import java.time.*;
import java.util.*;

@RestController @RequestMapping("/api/tips")
public class TipController {
    private static final BigDecimal FIVE = new BigDecimal("5.00");
    private static final BigDecimal KITCHEN_SHARE = new BigDecimal("0.15");
    private final TipEmployeeRepository employees;
    private final TipPeriodRepository periods;
    private final TipDayRepository days;
    private final TipHoursRepository shifts;
    private final ShiftEntryRepository actualShifts;
    public TipController(TipEmployeeRepository employees, TipPeriodRepository periods, TipDayRepository days, TipHoursRepository shifts,ShiftEntryRepository actualShifts) {
        this.employees=employees;this.periods=periods;this.days=days;this.shifts=shifts;this.actualShifts=actualShifts;
    }
    public record EmployeeInput(@NotBlank @Size(max=140) String name, @NotNull TipEmployee.Team team, boolean active) {}
    public record PeriodInput(@NotNull LocalDate startDate) {}
    public record DayInput(@NotNull LocalDate day, @NotNull @DecimalMin("0") @Digits(integer=10,fraction=2) BigDecimal cash) {}
    public record HoursInput(@NotNull LocalDate day, @NotNull Long employeeId, @NotNull @DecimalMin("0") @DecimalMax("24") @Digits(integer=4,fraction=2) BigDecimal hours) {}
    public record DayView(LocalDate day, BigDecimal cash) {}
    public record HoursView(LocalDate day, Long employeeId, BigDecimal hours) {}
    public record Payout(Long employeeId, String name, TipEmployee.Team team, BigDecimal week1Hours, BigDecimal week2Hours,
                         BigDecimal week1Exact, BigDecimal week2Exact, BigDecimal week1Cash, BigDecimal week2Cash) {}
    public record Week(BigDecimal cash, BigDecimal floorPool, BigDecimal kitchenPool, BigDecimal rounded, BigDecimal remainder) {}
    public record PeriodView(Long id, LocalDate startDate, TipPeriod.Status status, List<DayView> days, List<HoursView> hours,
                             Week week1, Week week2, List<Payout> payouts, List<String> errors) {}
    @GetMapping("/employees") public List<TipEmployee> employees(){return employees.findAllByOrderByNameAsc();}
    @PostMapping("/employees") @ResponseStatus(HttpStatus.CREATED) public TipEmployee createEmployee(@Valid @RequestBody EmployeeInput input){
        TipEmployee e=new TipEmployee();e.setName(input.name().trim());e.setTeam(input.team());e.setActive(input.active());return employees.save(e);
    }
    @PutMapping("/employees/{id}") public TipEmployee updateEmployee(@PathVariable Long id,@Valid @RequestBody EmployeeInput input){
        TipEmployee e=employees.findById(id).orElseThrow(()->missing("Empleado"));
        boolean usedInClosedPeriod=periods.findAll().stream().filter(p->p.getStatus()!=TipPeriod.Status.DRAFT).anyMatch(p->shifts.findByPeriodId(p.getId()).stream().anyMatch(h->h.getEmployee().getId().equals(id)));
        if(usedInClosedPeriod&&(!e.getName().equals(input.name().trim())||e.getTeam()!=input.team()))throw bad("No se puede cambiar el nombre o equipo de un empleado con repartos confirmados");
        e.setName(input.name().trim());e.setTeam(input.team());e.setActive(input.active());return employees.save(e);
    }
    @GetMapping("/periods") public List<PeriodView> periods(){return periods.findAllByOrderByStartDateDesc().stream().map(this::view).toList();}
    @PostMapping("/periods") @ResponseStatus(HttpStatus.CREATED) public PeriodView createPeriod(@Valid @RequestBody PeriodInput input){
        if(input.startDate().getDayOfWeek()!=DayOfWeek.MONDAY)throw bad("El período debe comenzar un lunes");
        if(periods.findAll().stream().anyMatch(p->!p.getStartDate().plusDays(13).isBefore(input.startDate())&&!input.startDate().plusDays(13).isBefore(p.getStartDate())))throw bad("El período se superpone con otro");
        TipPeriod p=new TipPeriod();p.setStartDate(input.startDate());return view(periods.save(p));
    }
    @PutMapping("/periods/{id}/days") @Transactional public PeriodView setDay(@PathVariable Long id,@Valid @RequestBody DayInput input){
        TipPeriod p=draft(id);checkDay(p,input.day());TipDay d=days.findByPeriodIdAndDay(id,input.day()).orElseGet(TipDay::new);
        d.setPeriod(p);d.setDay(input.day());d.setCash(input.cash().setScale(2,RoundingMode.UNNECESSARY));days.save(d);return view(p);
    }
    @PutMapping("/periods/{id}/hours") @Transactional public PeriodView setHours(@PathVariable Long id,@Valid @RequestBody HoursInput input){
        TipPeriod p=draft(id);checkDay(p,input.day());TipEmployee e=employees.findById(input.employeeId()).orElseThrow(()->missing("Empleado"));
        TipHours h=shifts.findByPeriodIdAndEmployeeIdAndDay(id,e.getId(),input.day()).orElseGet(TipHours::new);
        h.setPeriod(p);h.setDay(input.day());h.setEmployee(e);h.setHours(input.hours().setScale(2,RoundingMode.UNNECESSARY));shifts.save(h);return view(p);
    }
    @PostMapping("/periods/{id}/import-shifts") @Transactional public PeriodView importShifts(@PathVariable Long id){
        TipPeriod p=draft(id);
        for(ShiftEntry entry:actualShifts.findByDayBetweenOrderByDayAscEmployeeNameAsc(p.getStartDate(),p.getStartDate().plusDays(13))){
            if(entry.getHours().signum()==0||shifts.findByPeriodIdAndEmployeeIdAndDay(id,entry.getEmployee().getId(),entry.getDay()).isPresent())continue;
            TipHours hours=new TipHours();hours.setPeriod(p);hours.setEmployee(entry.getEmployee());hours.setDay(entry.getDay());hours.setHours(entry.getHours());shifts.save(hours);
        }
        return view(p);
    }
    @PostMapping("/periods/{id}/confirm") @Transactional public PeriodView confirm(@PathVariable Long id){
        TipPeriod p=draft(id);PeriodView result=view(p);if(!result.errors().isEmpty())throw bad(String.join("; ",result.errors()));
        p.setStatus(TipPeriod.Status.CONFIRMED);periods.save(p);return view(p);
    }
    @PostMapping("/periods/{id}/pay") @Transactional public PeriodView pay(@PathVariable Long id){
        TipPeriod p=periods.findById(id).orElseThrow(()->missing("Período"));if(p.getStatus()!=TipPeriod.Status.CONFIRMED)throw bad("Confirma el reparto antes de marcarlo como pagado");
        p.setStatus(TipPeriod.Status.PAID);periods.save(p);return view(p);
    }
    private TipPeriod draft(Long id){TipPeriod p=periods.findById(id).orElseThrow(()->missing("Período"));if(p.getStatus()!=TipPeriod.Status.DRAFT)throw bad("El período confirmado no se puede editar");return p;}
    private void checkDay(TipPeriod p,LocalDate day){if(day.isBefore(p.getStartDate())||day.isAfter(p.getStartDate().plusDays(13)))throw bad("La fecha debe pertenecer al período");}
    private ResponseStatusException bad(String reason){return new ResponseStatusException(HttpStatus.BAD_REQUEST,reason);}
    private ResponseStatusException missing(String what){return new ResponseStatusException(HttpStatus.NOT_FOUND,what+" inexistente");}
    private PeriodView view(TipPeriod p){
        List<TipDay> ds=days.findByPeriodId(p.getId());List<TipHours> hs=shifts.findByPeriodId(p.getId());
        Map<Long,TipEmployee> people=new TreeMap<>();for(TipHours h:hs)people.put(h.getEmployee().getId(),h.getEmployee());
        List<String> errors=new ArrayList<>();Week[] weeks=new Week[2];Map<Long,BigDecimal[]> exact=new HashMap<>(),rounded=new HashMap<>(),hours=new HashMap<>();
        for(int w=0;w<2;w++){
            final int week=w;LocalDate first=p.getStartDate().plusDays(w*7);
            BigDecimal cash=ds.stream().filter(d->!d.getDay().isBefore(first)&&d.getDay().isBefore(first.plusDays(7))).map(TipDay::getCash).reduce(BigDecimal.ZERO,BigDecimal::add);
            BigDecimal kitchen=cash.multiply(KITCHEN_SHARE).setScale(2,RoundingMode.HALF_UP),floor=cash.subtract(kitchen);
            Map<Long,BigDecimal> staffHours=new HashMap<>();for(TipHours h:hs)if(!h.getDay().isBefore(first)&&h.getDay().isBefore(first.plusDays(7)))staffHours.merge(h.getEmployee().getId(),h.getHours(),BigDecimal::add);
            BigDecimal floorHours=BigDecimal.ZERO,kitchenHours=BigDecimal.ZERO;
            for(var entry:staffHours.entrySet()){TipEmployee.Team team=people.get(entry.getKey()).getTeam();if(team==TipEmployee.Team.FLOOR)floorHours=floorHours.add(entry.getValue());if(team==TipEmployee.Team.KITCHEN)kitchenHours=kitchenHours.add(entry.getValue());hours.computeIfAbsent(entry.getKey(),k->new BigDecimal[]{BigDecimal.ZERO,BigDecimal.ZERO})[w]=entry.getValue();}
            if(floor.signum()>0&&floorHours.signum()==0)errors.add("Semana "+(w+1)+": faltan horas de sala");
            if(kitchen.signum()>0&&kitchenHours.signum()==0)errors.add("Semana "+(w+1)+": faltan horas de cocina");
            for(var entry:staffHours.entrySet()){
                TipEmployee.Team team=people.get(entry.getKey()).getTeam();BigDecimal pool=team==TipEmployee.Team.FLOOR?floor:team==TipEmployee.Team.KITCHEN?kitchen:BigDecimal.ZERO;
                BigDecimal totalHours=team==TipEmployee.Team.FLOOR?floorHours:kitchenHours;
                BigDecimal amount=totalHours.signum()==0?BigDecimal.ZERO:pool.multiply(entry.getValue()).divide(totalHours,2,RoundingMode.HALF_UP);
                exact.computeIfAbsent(entry.getKey(),k->new BigDecimal[]{BigDecimal.ZERO,BigDecimal.ZERO})[w]=amount;
            }
            // Round down to notes, then assign remaining notes by fractional remainder and hours.
            BigDecimal paid=BigDecimal.ZERO;List<Long> eligible=new ArrayList<>();
            for(var entry:staffHours.entrySet())if(people.get(entry.getKey()).getTeam()!=TipEmployee.Team.MANAGER&&entry.getValue().signum()>0){
                Long employeeId=entry.getKey();BigDecimal amount=exact.get(employeeId)[w];BigDecimal base=amount.divideToIntegralValue(FIVE).multiply(FIVE);
                rounded.computeIfAbsent(employeeId,k->new BigDecimal[]{BigDecimal.ZERO,BigDecimal.ZERO})[w]=base;paid=paid.add(base);eligible.add(employeeId);
            }
            eligible.sort(Comparator.<Long,BigDecimal>comparing(id->exact.get(id)[week].remainder(FIVE)).reversed().thenComparing((a,b)->staffHours.get(b).compareTo(staffHours.get(a))).thenComparingLong(Long::longValue));
            BigDecimal budget=cash.divideToIntegralValue(FIVE).multiply(FIVE);
            for(Long employeeId:eligible)if(paid.add(FIVE).compareTo(budget)<=0){rounded.get(employeeId)[w]=rounded.get(employeeId)[w].add(FIVE);paid=paid.add(FIVE);}
            weeks[w]=new Week(cash,floor,kitchen,paid,cash.subtract(paid));
        }
        List<Payout> payouts=people.entrySet().stream().map(e->{Long id=e.getKey();BigDecimal[] h=hours.getOrDefault(id,new BigDecimal[]{BigDecimal.ZERO,BigDecimal.ZERO});BigDecimal[] x=exact.getOrDefault(id,new BigDecimal[]{BigDecimal.ZERO,BigDecimal.ZERO});BigDecimal[] r=rounded.getOrDefault(id,new BigDecimal[]{BigDecimal.ZERO,BigDecimal.ZERO});return new Payout(id,e.getValue().getName(),e.getValue().getTeam(),h[0],h[1],x[0],x[1],r[0],r[1]);}).toList();
        return new PeriodView(p.getId(),p.getStartDate(),p.getStatus(),ds.stream().map(d->new DayView(d.getDay(),d.getCash())).toList(),hs.stream().map(h->new HoursView(h.getDay(),h.getEmployee().getId(),h.getHours())).toList(),weeks[0],weeks[1],payouts,errors);
    }
}
