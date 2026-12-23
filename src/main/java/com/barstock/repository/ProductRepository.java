package com.barstock.repository;
import com.barstock.model.Product;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.math.BigDecimal;
import java.util.Optional;
import java.util.List;
public interface ProductRepository extends JpaRepository<Product, Long> {
    List<Product> findAllByOrderByNameAsc();
    boolean existsBySku(String sku);

    // Fetch only matching identifiers; never hydrate products, photos or supplier collections.
    @Query("select p.sku from Product p where p.sku in :skus")
    List<String> findExistingSkus(@Param("skus") java.util.Collection<String> skus);

    interface StockBalance {
        BigDecimal getStock();
        String getUnit();
        BigDecimal getStockOpeningQuantity();
        String getStockOpeningUnit();
    }

    @Query("""
        select p.stock as stock, p.unit as unit, p.stockOpeningQuantity as stockOpeningQuantity,
            p.stockOpeningUnit as stockOpeningUnit
        from Product p where p.id = :id
        """)
    Optional<StockBalance> stockBalance(@Param("id") long productId);
}
