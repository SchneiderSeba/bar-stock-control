package com.barstock.service;

import com.barstock.model.Product;
import com.barstock.repository.ProductRepository;
import com.barstock.repository.StockMovementRepository;
import java.math.BigDecimal;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class StockReconciliation {
    private final ProductRepository products;
    private final StockMovementRepository movements;

    public StockReconciliation(ProductRepository products, StockMovementRepository movements) {
        this.products = products;
        this.movements = movements;
    }

    public enum Status { VERIFIED, MISMATCH, UNKNOWN }
    public enum Reason { MISSING_OPENING, INCOMPATIBLE_UNIT, UNDOCUMENTED_MOVEMENT_UNIT }

    public record Result(Status status, Reason reason, String unit, BigDecimal openingQuantity,
                         BigDecimal movementTotal, BigDecimal expectedQuantity, BigDecimal currentQuantity) {}

    /** Read the balance and its ledger from the same snapshot. Never sums unlike/undocumented units. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Result read(long id) {
        var product = products.stockBalance(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found"));
        String unit = Product.stockQuantityUnit(product.getUnit());
        BigDecimal current = product.getStock();
        BigDecimal opening = product.getStockOpeningQuantity();
        if (opening == null || product.getStockOpeningUnit() == null)
            return new Result(Status.UNKNOWN, Reason.MISSING_OPENING, unit, null, null, null, current);
        if (!Objects.equals(product.getStockOpeningUnit(), unit))
            return new Result(Status.UNKNOWN, Reason.INCOMPATIBLE_UNIT, unit, null, null, null, current);
        var history = movements.balance(id, unit);
        if (history.getUnknownUnits() != null && history.getUnknownUnits() > 0)
            return new Result(Status.UNKNOWN, Reason.UNDOCUMENTED_MOVEMENT_UNIT, unit, opening, null, null, current);
        if (history.getIncompatibleUnits() != null && history.getIncompatibleUnits() > 0)
            return new Result(Status.UNKNOWN, Reason.INCOMPATIBLE_UNIT, unit, opening, null, null, current);
        BigDecimal total = Objects.requireNonNullElse(history.getQuantity(), BigDecimal.ZERO);
        BigDecimal expected = opening.add(total);
        return new Result(expected.compareTo(current) == 0 ? Status.VERIFIED : Status.MISMATCH, null,
                          unit, opening, total, expected, current);
    }
}
