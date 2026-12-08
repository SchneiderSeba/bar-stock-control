package com.barstock.repository;

import com.barstock.model.ShiftEntry;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.EntityGraph;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface ShiftEntryRepository extends JpaRepository<ShiftEntry,Long> {
    @EntityGraph(attributePaths="employee") List<ShiftEntry> findByDayBetweenOrderByDayAscEmployeeNameAsc(LocalDate start,LocalDate end);
    Optional<ShiftEntry> findByEmployeeIdAndDay(Long employeeId,LocalDate day);
}
