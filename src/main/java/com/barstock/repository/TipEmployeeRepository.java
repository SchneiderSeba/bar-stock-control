package com.barstock.repository;
import com.barstock.model.TipEmployee;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.List;
public interface TipEmployeeRepository extends JpaRepository<TipEmployee, Long> {
    List<TipEmployee> findAllByOrderByNameAsc();
    List<TipEmployee> findAllBySectorAndActiveTrueOrderByNameAscIdAsc(TipEmployee.Sector sector);
    Optional<TipEmployee> findByUserId(Long userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from TipEmployee e where e.id = :id")
    Optional<TipEmployee> findLockedById(Long id);
}
