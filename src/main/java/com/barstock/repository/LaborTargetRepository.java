package com.barstock.repository;
import com.barstock.model.LaborTarget;
import org.springframework.data.jpa.repository.JpaRepository;
import java.time.LocalDate;
import java.util.*;
public interface LaborTargetRepository extends JpaRepository<LaborTarget,Long> {
    Optional<LaborTarget> findByPeriodTypeAndStartDate(LaborTarget.PeriodType type,LocalDate startDate);
    List<LaborTarget> findByStartDateBetweenOrderByStartDateAsc(LocalDate startDate,LocalDate endDate);
}
