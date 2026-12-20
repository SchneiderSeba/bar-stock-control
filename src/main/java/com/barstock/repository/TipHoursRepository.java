package com.barstock.repository;
import com.barstock.model.TipHours;
import com.barstock.model.TipPeriod;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.EntityGraph;
import java.util.List;
import java.util.Optional;
import java.time.LocalDate;
public interface TipHoursRepository extends JpaRepository<TipHours, Long> {
    boolean existsByEmployeeIdAndPeriodStatusIn(Long employeeId, List<TipPeriod.Status> statuses);

    @Query("select distinct h.employee.id from TipHours h where h.period.id = :periodId order by h.employee.id")
    List<Long> findEmployeeIdsForClosing(Long periodId);

    @EntityGraph(attributePaths = "employee") List<TipHours> findByPeriodId(Long periodId);
    Optional<TipHours> findByPeriodIdAndEmployeeIdAndDay(Long periodId, Long employeeId, LocalDate day);
}
