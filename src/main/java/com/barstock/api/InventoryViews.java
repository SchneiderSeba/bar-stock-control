package com.barstock.api;

import com.barstock.model.SupplierInvoice;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.Instant;
import java.util.List;
import org.springframework.data.domain.Slice;

public final class InventoryViews {
    private InventoryViews() {}

    public record Page<T>(List<T> items, boolean hasNext) {
        static <T> Page<T> from(Slice<T> slice) {
            return new Page<>(slice.getContent(), slice.hasNext());
        }
    }

    public record ProductSummary(Long id, String sku, String name, String category, String unit,
                                 Integer kegSizeLitres, Integer volumeMl, BigDecimal stock, BigDecimal minimumStock,
                                 BigDecimal costPrice, BigDecimal sellingPrice, boolean active, String imageVersion) {}

    public record InvoiceHeader(Long id, String invoiceNumber, String supplierName, LocalDate invoiceDate,
                                SupplierInvoice.Status status, BigDecimal total, long lineCount, LocalDate paymentDate,
                                Instant paymentRecordedAt, String paymentRecordedBy, String paymentReference) {}

    public record InvoiceLine(Long id, Long productId, String name, String internalSku, String unit,
                              Integer kegSizeLitres, String supplierSku, BigDecimal quantity, BigDecimal unitCost,
                              BigDecimal lineTotal) {}

    public record Purchase(Long id, Long invoiceId, String invoiceNumber, LocalDate invoiceDate,
                           Long supplierId, String supplierName, String supplierSku, BigDecimal quantity,
                           BigDecimal unitCost, BigDecimal lineTotal) {}

    public record InvoiceOption(Long productId, String internalSku, String name, String unit,
                                Integer kegSizeLitres, String supplierSku) {}
}
