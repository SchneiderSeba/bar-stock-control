package com.barstock.repository;
import com.barstock.model.TipPeriod;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.time.LocalDate;
import java.util.List;
public interface TipPeriodRepository extends JpaRepository<TipPeriod, Long> {
    List<TipPeriod> findAllByOrderByStartDateDesc();
    interface PeriodHeader {
        Long getId();
        LocalDate getStartDate();
        TipPeriod.Status getStatus();
    }

    @Query("select p.id as id, p.startDate as startDate, p.status as status from TipPeriod p order by p.startDate desc")
    List<PeriodHeader> findHeaders();

    boolean existsByStartDate(LocalDate startDate);
    boolean existsByStartDateBetween(LocalDate earliest, LocalDate latest);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from TipPeriod p where p.id = :id")
    Optional<TipPeriod> findLockedById(Long id);
}
