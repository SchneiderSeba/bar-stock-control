package com.barstock.repository;
import com.barstock.model.PurchaseOrder;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import java.util.Optional;
public interface PurchaseOrderRepository extends JpaRepository<PurchaseOrder,String> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from PurchaseOrder o where o.id = :id")
    Optional<PurchaseOrder> lockById(@Param("id") String id);
    @Query("select new com.barstock.orders.PurchaseOrders$StoredSummary(o.id,o.createdAt,o.createdBy,o.status,o.snapshot,o.deliveryStatus) from PurchaseOrder o order by o.createdAt desc,o.id desc")
    Slice<com.barstock.orders.PurchaseOrders.StoredSummary> recent(Pageable page);
}
