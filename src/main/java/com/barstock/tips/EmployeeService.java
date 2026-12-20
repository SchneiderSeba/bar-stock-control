package com.barstock.tips;

import com.barstock.model.TipEmployee;
import com.barstock.model.TipPeriod;
import com.barstock.repository.TipEmployeeRepository;
import com.barstock.repository.TipHoursRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;

@Service
public class EmployeeService {
    public record Profile(TipEmployee.Sector sector, String position, String email, String phone, BigDecimal hourlyCost) {}

    private static final List<TipPeriod.Status> CLOSED = List.of(TipPeriod.Status.CONFIRMED, TipPeriod.Status.PAID);
    private final TipEmployeeRepository employees;
    private final TipHoursRepository tipHours;

    public EmployeeService(TipEmployeeRepository employees, TipHoursRepository tipHours) {
        this.employees = employees;
        this.tipHours = tipHours;
    }

    public List<TipEmployee> list() {
        return employees.findAllByOrderByNameAsc();
    }

    public TipEmployee get(Long id) {
        return employees.findById(id).orElseThrow(EmployeeService::missing);
    }

    @Transactional
    public TipEmployee create(String name, TipEmployee.Team team, boolean active, Profile profile) {
        return employees.save(apply(new TipEmployee(), name, team, active, profile));
    }

    @Transactional
    public TipEmployee update(Long id, String name, TipEmployee.Team team, boolean active, Profile profile) {
        TipEmployee employee = employees.findLockedById(id).orElseThrow(EmployeeService::missing);
        if ((!employee.getName().equals(name.trim()) || employee.getTeam() != team)
                && tipHours.existsByEmployeeIdAndPeriodStatusIn(id, CLOSED)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "No se puede cambiar el nombre o equipo de un empleado con repartos confirmados");
        }
        return apply(employee, name, team, active, profile);
    }

    private static TipEmployee apply(TipEmployee employee, String name, TipEmployee.Team team, boolean active, Profile profile) {
        employee.setName(name.trim());
        employee.setTeam(team);
        employee.setActive(active);
        // The narrow tips contract edits only the shared fields; it must not clear the staff record.
        if (profile != null) {
            employee.setSector(profile.sector());
            employee.setPosition(profile.position());
            employee.setEmail(profile.email());
            employee.setPhone(profile.phone());
            employee.setHourlyCost(profile.hourlyCost());
        }
        return employee;
    }

    private static ResponseStatusException missing() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Empleado inexistente");
    }
}
