package com.barstock.repository;
import com.barstock.model.BarLocation;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import java.util.*;

public interface BarLocationRepository extends JpaRepository<BarLocation,Long> {
    List<BarLocation> findAllByOrderByNameAscIdAsc();
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select l from BarLocation l where l.id = :id")
    Optional<BarLocation> lockById(@Param("id") Long id);
}
