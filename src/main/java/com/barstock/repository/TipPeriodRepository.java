package com.barstock.repository;
import com.barstock.model.TipPeriod;
import org.springframework.data.jpa.repository.JpaRepository;
import java.time.LocalDate;
import java.util.List;
public interface TipPeriodRepository extends JpaRepository<TipPeriod, Long> {
    List<TipPeriod> findAllByOrderByStartDateDesc();
    boolean existsByStartDate(LocalDate startDate);
}
