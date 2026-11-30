package com.barstock.repository;
import com.barstock.model.TipDay;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.time.LocalDate;
public interface TipDayRepository extends JpaRepository<TipDay, Long> {
    List<TipDay> findByPeriodId(Long periodId);
    Optional<TipDay> findByPeriodIdAndDay(Long periodId, LocalDate day);
}
