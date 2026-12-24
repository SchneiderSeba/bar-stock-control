package com.barstock.repository;
import com.barstock.model.SupplierInvoice;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
public interface InvoiceRepository extends JpaRepository<SupplierInvoice, Long> {
    interface DailyPurchases {
        LocalDate getDate();
        BigDecimal getAmount();
    }

    @Query("select sum(i.total) from SupplierInvoice i")
    BigDecimal totalPurchases();

    @Query("""
            select i.invoiceDate as date, sum(i.total) as amount from SupplierInvoice i
            where i.invoiceDate between :start and :end group by i.invoiceDate
            """)
    List<DailyPurchases> dailyPurchasesBetween(@Param("start") LocalDate start, @Param("end") LocalDate end);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from SupplierInvoice i where i.id = :id")
    Optional<SupplierInvoice> findForSettlement(@Param("id") Long id);

    boolean existsBySupplierIdAndInvoiceNumber(Long supplierId, String invoiceNumber);
    @EntityGraph(attributePaths = {"supplier", "items", "items.product", "items.product.supplier"})
    List<SupplierInvoice> findAllByOrderByInvoiceDateDescIdDesc();
}
