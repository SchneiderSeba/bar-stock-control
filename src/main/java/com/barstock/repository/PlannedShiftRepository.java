package com.barstock.repository;

import com.barstock.model.PlannedShift;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.EntityGraph;
import java.time.LocalDateTime;
import java.util.List;

public interface PlannedShiftRepository extends JpaRepository<PlannedShift,Long> {
    @EntityGraph(attributePaths="employee")
    List<PlannedShift> findByStartsAtGreaterThanEqualAndStartsAtLessThanOrderByStartsAtAscIdAsc(LocalDateTime start, LocalDateTime end);
    List<PlannedShift> findByEmployeeIdAndStartsAtLessThanAndEndsAtGreaterThan(Long employeeId, LocalDateTime end, LocalDateTime start);
}
