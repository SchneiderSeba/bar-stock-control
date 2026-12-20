package com.barstock.service.sales;

import com.barstock.model.Product;
import com.barstock.model.SalesReport;
import com.barstock.model.StockMovement;
import com.barstock.repository.ProductRepository;
import com.barstock.repository.SalesReportRepository;
import com.barstock.repository.StockMovementRepository;
import com.barstock.service.BusinessCalendar;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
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

        // Preserve the existing cross-report stock/overlap synchronization by locking in ID order.
        List<Product> all = products.findAll();
        all.sort(Comparator.comparing(Product::getId));
        Map<Long, Product> catalog = new HashMap<>();
        for (Product product : all) {
            em.lock(product, LockModeType.PESSIMISTIC_WRITE);
            em.refresh(product);
            catalog.put(product.getId(), product);
        }
        if (reports.existsByStatusAndStartDateLessThanEqualAndEndDateGreaterThanEqual(SalesReport.Status.APPLIED, report.endDate, report.startDate))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "El período se superpone con un reporte aplicado");

        Map<Long, BigDecimal> totals = new TreeMap<>();
        List<StockConsumption.Line> snapshots = new ArrayList<>();
        for (StockConsumption.Line line : codec.view(report).lines()) {
            Product product = catalog.get(line.productId());
            if (line.stockDecrease() == null || line.stockDecrease().signum() < 0)
                throw bad("Cantidad inválida en el reporte guardado");
            if (line.stockDecrease().signum() == 0) continue;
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
            totals.merge(line.productId(), line.stockDecrease(), BigDecimal::add);
        }
        for (var entry : totals.entrySet()) {
            Product product = catalog.get(entry.getKey());
            if (product.getStock().compareTo(entry.getValue()) < 0) throw bad("Stock insuficiente: " + product.getName());
        }
        for (var entry : totals.entrySet()) {
            Product product = catalog.get(entry.getKey());
            BigDecimal decrease = entry.getValue();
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
        report.productCount = totals.size();
        report.status = SalesReport.Status.APPLIED;
        report.appliedAt = calendar.now();
        return codec.view(reports.save(report));
    }
}
