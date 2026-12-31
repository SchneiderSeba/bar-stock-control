package com.barstock.tips;

import com.barstock.model.TipEmployee;
import com.barstock.model.EmployeePosition;
import com.barstock.tenant.EmployeeAccounts;
import com.barstock.model.TipPeriod;
import com.barstock.repository.TipEmployeeRepository;
import com.barstock.repository.TipHoursRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

@Service
public class EmployeeService {
    public record Profile(TipEmployee.Sector sector, String position, String email, String phone, BigDecimal hourlyCost, Long homeLocationId) {}
    public record Creation(TipEmployee employee,EmployeeAccounts.TemporaryCredentials temporaryCredentials){}

    private static final List<TipPeriod.Status> CLOSED = List.of(TipPeriod.Status.CONFIRMED, TipPeriod.Status.PAID);
    private final TipEmployeeRepository employees;
    private final TipHoursRepository tipHours;
    private final EmployeeAccounts accounts;

    public EmployeeService(TipEmployeeRepository employees, TipHoursRepository tipHours,EmployeeAccounts accounts) {
        this.employees = employees;
        this.tipHours = tipHours; this.accounts=accounts;
    }

    public List<TipEmployee> list() {
        return employees.findAllByOrderByNameAsc();
    }

    public TipEmployee get(Long id) {
        return employees.findById(id).orElseThrow(EmployeeService::missing);
    }

    @Transactional
    public Creation create(String name, TipEmployee.Team team, boolean active, Profile profile) {
        accounts.lockCompany();
        if(profile!=null)accounts.validateLocation(profile.homeLocationId());
        TipEmployee employee=new TipEmployee();
        if(profile!=null)applyPosition(employee,profile.position(),true);
        apply(employee,name,team,active,profile);
        EmployeeAccounts.TemporaryCredentials credential=null;
        if(profile!=null&&profile.email()!=null&&!profile.email().isBlank()&&accounts.emailProvisioningEnabled()){
            credential=accounts.provisionEmail(employee.getName(),profile.email(),profile.sector(),active);
            employee.setEmail(credential.login());employee.setUserId(credential.accountId());
        }else employee.setUserId(accounts.provisionPlaceholder(employee.getName()));
        // Insert both rows or neither; credentials are returned only after transaction commit.
        return new Creation(employees.saveAndFlush(employee),credential);
    }

    @Transactional
    public TipEmployee update(Long id, String name, TipEmployee.Team team, boolean active, Profile profile) {
        accounts.lockCompany();
        if(profile!=null)accounts.validateLocation(profile.homeLocationId());
        TipEmployee employee = employees.findLockedById(id).orElseThrow(EmployeeService::missing);
        if ((!employee.getName().equals(name.trim()) || employee.getTeam() != team)
                && tipHours.existsByEmployeeIdAndPeriodStatusIn(id, CLOSED)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "No se puede cambiar el nombre o equipo de un empleado con repartos confirmados");
        }
        if(profile!=null)applyPosition(employee,profile.position(),false);
        accounts.beforeUpdate(employee,team,profile==null?employee.getSector():profile.sector(),active);
        if(employee.getUserId()==null)employee.setUserId(accounts.provisionPlaceholder(employee.getName()));
        return apply(employee, name, team, active, profile);
    }

    private static TipEmployee apply(TipEmployee employee, String name, TipEmployee.Team team, boolean active, Profile profile) {
        employee.setName(name.trim());
        employee.setTeam(team);
        employee.setActive(active);
        // The narrow tips contract edits only the shared fields; it must not clear the staff record.
        if (profile != null) {
            employee.setSector(profile.sector());
            employee.setEmail(profile.email());
            employee.setPhone(profile.phone());
            employee.setHourlyCost(profile.hourlyCost());
            employee.setHomeLocationId(profile.homeLocationId());
        }
        return employee;
    }

    private static void applyPosition(TipEmployee employee,String requested,boolean creating){
        var canonical=EmployeePosition.fromLabel(requested);
        if(canonical.isPresent()){employee.setPosition(canonical.get());return;}
        // A legacy profile can be edited without losing the exact original label. It cannot be
        // assigned elsewhere, changed to another arbitrary label, or recovered after conversion.
        if(!creating&&(Objects.equals(employee.getPosition(),requested)||
                employee.getPosition()==null&&(requested==null||requested.isEmpty())))return;
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Selecciona un puesto válido del catálogo.");
    }

    private static ResponseStatusException missing() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Empleado inexistente");
    }
}
