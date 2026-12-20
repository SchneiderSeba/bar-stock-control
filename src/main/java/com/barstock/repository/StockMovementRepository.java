package com.barstock.repository;
import com.barstock.model.StockMovement;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.math.BigDecimal;
public interface StockMovementRepository extends JpaRepository<StockMovement, Long> {
    java.util.List<StockMovement> findAllByProductIdOrderByCreatedAtDescIdDesc(Long productId);
    interface Balance {
        BigDecimal getQuantity();
        Long getUnknownUnits();
        Long getIncompatibleUnits();
    }

    @Query("""
        select sum(m.quantityChange) as quantity,
            sum(case when m.quantityUnit is null then 1L else 0L end) as unknownUnits,
            sum(case when m.quantityUnit <> :unit then 1L else 0L end) as incompatibleUnits
        from StockMovement m where m.product.id = :id
        """)
    Balance balance(@Param("id") long productId, @Param("unit") String unit);
}
