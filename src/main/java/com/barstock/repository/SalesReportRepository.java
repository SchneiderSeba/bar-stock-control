package com.barstock.repository;
import com.barstock.model.SalesReport;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;
import java.util.*;
import java.time.LocalDate;
public interface SalesReportRepository extends JpaRepository<SalesReport,Long> {
    List<SalesReport> findAllByOrderByUploadedAtDescIdDesc();
    interface DashboardReport {
        Long getId();
        LocalDate getStartDate();
        LocalDate getEndDate();
        String getLinesJson();
    }

    @Query("""
            select r.id as id, r.startDate as startDate, r.endDate as endDate, r.linesJson as linesJson
            from SalesReport r
            where r.status = :status and r.startDate <= :end and r.endDate >= :start and r.startDate <= r.endDate
            """)
    List<DashboardReport> findForDashboard(@Param("status") SalesReport.Status status,
                                           @Param("start") LocalDate start, @Param("end") LocalDate end);
    Optional<SalesReport> findByImportKey(String key);
    @Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select r from SalesReport r where r.id=:id")
    Optional<SalesReport> locked(@Param("id") Long id);
    boolean existsByStatusAndStartDateLessThanEqualAndEndDateGreaterThanEqual(SalesReport.Status status,LocalDate end,LocalDate start);
}
