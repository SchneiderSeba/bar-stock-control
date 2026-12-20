package com.barstock.service.sales;

import com.barstock.model.Product;
import com.barstock.model.SalesReport;
import com.barstock.model.StockMovement;
import com.barstock.repository.ProductRepository;
import com.barstock.repository.SalesReportRepository;
import com.barstock.repository.StockMovementRepository;
import com.barstock.service.BusinessCalendar;
import jakarta.persistence.EntityManager;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.*;

import static com.barstock.service.sales.SalesFileSupport.bad;

@Service
public class SalesReportApplication {
    private final SalesReportRepository reports;
    private final ProductRepository products;
    private final StockMovementRepository movements;
    private final ReportView.Codec codec;
    private final EntityManager em;
    private final BusinessCalendar calendar;

    public SalesReportApplication(SalesReportRepository reports, ProductRepository products, StockMovementRepository movements,
                                  ReportView.Codec codec, EntityManager em, BusinessCalendar calendar) {
        this.reports = reports;
        this.products = products;
        this.movements = movements;
        this.codec = codec;
        this.em = em;
        this.calendar = calendar;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ReportView apply(Long id) {
        SalesReport report = reports.locked(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Reporte inexistente"));
        if (report.status != SalesReport.Status.READY)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Solo puedes aplicar un reporte listo, una vez");

        // Keep the existing overlap synchronization on the entire catalog in ID order.
        // Lock IDs before loading Product versions. Loading pre-lock versions instead can cause
        // a stale-version failure when another report commits while this one waits.
        Set<Long> lockedProductIds = new HashSet<>();
        for (Object idValue : em.createNativeQuery("select id from products order by id for update").getResultList())
            lockedProductIds.add(((Number) idValue).longValue());
        if (reports.existsByStatusAndStartDateLessThanEqualAndEndDateGreaterThanEqual(SalesReport.Status.APPLIED, report.endDate, report.startDate))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "El período se superpone con un reporte aplicado");

        ReportView pending = codec.view(report);
        Set<Long> affectedIds = new HashSet<>();
        for (StockConsumption.Line line : pending.lines()) {
            if (line.stockDecrease() == null || line.stockDecrease().signum() < 0)
                throw bad("Cantidad inválida en el reporte guardado");
            if (line.stockDecrease().signum() > 0 && lockedProductIds.contains(line.productId()))
                affectedIds.add(line.productId());
        }
        Map<Long, Product> catalog = new HashMap<>();
        for (Product product : products.findAllById(affectedIds))
            catalog.put(product.getId(), product);

        Map<Long, ProductDeduction> deductions = new TreeMap<>();
        List<StockConsumption.Line> snapshots = new ArrayList<>();
        for (StockConsumption.Line line : pending.lines()) {
            if (line.stockDecrease().signum() == 0) continue;
            Product product = catalog.get(line.productId());
            if (product == null || !product.isActive())
                throw bad("Producto inexistente o inactivo: " + line.productName());
            if (!Objects.equals(line.stockUnit(), StockConsumption.unit(product)))
                throw bad("Cambió el formato de " + product.getName() + "; carga un nuevo reporte");
            if (!Objects.equals(line.volumeMl(), StockConsumption.stockMeasure(product)) ||
                (line.recipeUnitVolumeMl() != null && line.recipeUnitVolumeMl() != StockConsumption.recipeUnitVolume(product)))
                throw bad("Cambió la capacidad de " + product.getName() + "; revisa el reporte");
            if (line.revenuePricePerStockUnit() != null && line.revenuePricePerStockUnit().signum() < 0)
                throw bad("Precio de venta inválido en el reporte guardado");
            // Only a still-pending legacy report can get its first price now. Never rewrite an applied report.
            snapshots.add(line.revenuePricePerStockUnit() == null ? line.withPrice(StockConsumption.price(product)) : line);
            deductions.merge(line.productId(), new ProductDeduction(product, line.stockDecrease()), ProductDeduction::plus);
        }
        for (ProductDeduction deduction : deductions.values()) {
            Product product = deduction.product();
            if (product.getStock().compareTo(deduction.quantity()) < 0) throw bad("Stock insuficiente: " + product.getName());
        }
        for (ProductDeduction deduction : deductions.values()) {
            Product product = deduction.product();
            BigDecimal decrease = deduction.quantity();
            product.setStock(product.getStock().subtract(decrease));
            StockMovement movement = new StockMovement();
            movement.setProduct(product);
            movement.setMovementType(StockMovement.Type.SALE);
            movement.setQuantityChange(decrease.negate());
            movement.setReferenceType("SALES_REPORT");
            movement.setReferenceId(report.id);
            movement.setReason("Ventas " + report.startDate + " / " + report.endDate);
            movements.save(movement);
        }

        codec.saveLines(report, snapshots);
        report.productCount = deductions.size();
        report.status = SalesReport.Status.APPLIED;
        report.appliedAt = calendar.now();
        return codec.view(reports.save(report), List.copyOf(snapshots), pending.errors());
    }

    private record ProductDeduction(Product product, BigDecimal quantity) {
        ProductDeduction plus(ProductDeduction other) {
            return new ProductDeduction(product, quantity.add(other.quantity));
        }
    }
}
