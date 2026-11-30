package com.barstock.repository;
import com.barstock.model.TipHours;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.EntityGraph;
import java.util.List;
import java.util.Optional;
import java.time.LocalDate;
public interface TipHoursRepository extends JpaRepository<TipHours, Long> {
    @EntityGraph(attributePaths = "employee") List<TipHours> findByPeriodId(Long periodId);
    Optional<TipHours> findByPeriodIdAndEmployeeIdAndDay(Long periodId, Long employeeId, LocalDate day);
}
